package com.buildledger.core.calculations

import java.math.BigDecimal

private const val MM = "mm"

/**
 * Screen 111 — wall plastering. Net = (L × H) − Openings (IS 1200: openings deducted), mortar per the approved
 * plaster rule Dry = Net × T × 1.30 × 1.25, cement bag = 1.226 cu ft.
 *
 * Design discrepancy: the design shows "12mm Cement (1:5) 58 bags" and "River Sand 215 CFT" for 2,809 sq ft. The
 * mandated formula gives 179.71 cu ft dry mortar → 25 bags cement and 150 CFT sand at 1:5. The design's pair
 * (58 bags ≈ 71 cu ft cement + 215 CFT sand) corresponds to roughly 1:3 on a ~286 cu ft dry volume, which no stated
 * rule produces, so the formula is followed. Area (2,809 sq ft), caption and labour (₹1,82,585) match the design.
 */
internal object WallPlasterCalculator : BaseCalculator(
    key = "wall_plaster",
    title = "Wall plastering",
    screen = "111_wall_plastering_calculator",
    category = CalculatorCategory.PLASTER_MASONRY,
    description = "Net plaster area after door and window deductions, mortar and labour cost",
    formula = "Net = (L × H) − Openings; Dry mortar = Net × T × 1.30 × 1.25",
    resultUnit = "sq ft",
) {
    override val fields = listOf(
        lengthField("length", "Total length", "312.0", group = "size"),
        lengthField("height", "Wall height", "10.0", group = "size"),
        numberField("openings", "Openings", "sq ft", "311.0", positive = false, required = false, help = "Doors, windows and ventilators to deduct", group = "deduct"),
        moneyField("rate", "Rate", "₹/sq ft", "65", group = "deduct"),
        numberField("thickness", "Plaster thickness", MM, "12", max = bd(50), group = "mix"),
        choiceField("mix", "Mortar mix", mixOptions(3, 4, 5, 6), "1:5", "ratio", group = "mix"),
    )

    override fun compute(p: Params): CalcOutcome {
        val gross = p.dec("length") * p.dec("height")
        val openings = p.decOr("openings", ZERO)
        if (openings >= gross) return deductionsError(openings, gross)
        val net = gross - openings
        val t = p.dec("thickness")
        val mix = p.choice("mix")
        val m = MortarMaterials.plaster(net, t, sandPartsOf(mix))
        val rate = p.money("rate")
        val labour = rate?.let { cost(it, net) }
        val lines = buildList {
            if (rate != null) add(line("Labour cost (${Fmt.ratePer(rate, "sq ft")})", Fmt.rupees(labour!!), emphasis = true))
            add(line("Cement for ${Fmt.n(t)} mm plaster ($mix)", Fmt.bags(m.cementBags)))
            add(line("River sand", Fmt.cft(m.sandCft, 0)))
            add(line("Dry mortar volume", Fmt.cuft(m.dryCft)))
        }
        return ok(
            CalcResult(
                primaryValue = Fmt.n(net),
                primaryUnit = "sq ft",
                caption = "Gross ${Fmt.sqft(gross)} − ${Fmt.sqft(openings)} deductions",
                lines = lines,
                breakdown = listOf(
                    "Gross = ${Fmt.ft(p.dec("length"))} × ${Fmt.ft(p.dec("height"))} = ${Fmt.sqft(gross)}",
                    "Net = ${Fmt.sqft(gross)} − ${Fmt.sqft(openings)} = ${Fmt.sqft(net)}",
                    "Dry mortar = ${Fmt.n(net)} × (${Fmt.n(t)} ÷ 304.8) ft × 1.30 × 1.25 = ${Fmt.cuft(m.dryCft)}",
                    "Cement = ${Fmt.n(m.dryCft)} ÷ ${Fmt.n(ONE + sandPartsOf(mix))} ÷ 1.226 = ${Fmt.n(m.cementCft over Rules.CEMENT_BAG_CFT)} → ${Fmt.bags(m.cementBags)}",
                    "Sand = ${Fmt.n(m.dryCft)} × ${Fmt.n(sandPartsOf(mix))} ÷ ${Fmt.n(ONE + sandPartsOf(mix))} → ${Fmt.cft(m.sandCft, 0)}",
                ) + listOfNotNull(rate?.let { "Labour = ${Fmt.n(net)} × ${Fmt.rupees(it)} = ${Fmt.rupees(labour!!)}" }),
                cost = labour,
                quantity = net,
            ),
        )
    }
}

/**
 * Screen 113 — room plastering. A room's four walls: Wall area = 2 × (L + W) × H − openings, optionally plus the
 * ceiling (L × W). Defaults are the living & dining hall (22 × 16 × 10 ft, screen 153) with 18 sq ft of openings,
 * which gives the 742 sq ft shown for that room on the design.
 */
internal object RoomPlasterCalculator : BaseCalculator(
    key = "room_plaster",
    title = "Room plastering",
    screen = "113_room_plastering_breakdown",
    category = CalculatorCategory.PLASTER_MASONRY,
    description = "Plaster area of a room from its length, width and height, less openings",
    formula = "Area = 2 × (L + W) × H − Openings (+ L × W ceiling)",
    resultUnit = "sq ft",
) {
    override val fields = listOf(
        lengthField("length", "Room length", "22", group = "plan"),
        lengthField("width", "Room width", "16", group = "plan"),
        lengthField("height", "Wall height", "10", group = "h"),
        numberField("openings", "Openings", "sq ft", "18", positive = false, required = false, group = "h"),
        choiceField("ceiling", "Include ceiling", options("no" to "No", "yes" to "Yes"), "no"),
        moneyField("rate", "Rate", "₹/sq ft", null),
    )

    override fun compute(p: Params): CalcOutcome {
        val l = p.dec("length"); val w = p.dec("width"); val h = p.dec("height")
        val perimeter = bd(2) * (l + w)
        val gross = perimeter * h
        val openings = p.decOr("openings", ZERO)
        if (openings >= gross) return deductionsError(openings, gross)
        val walls = gross - openings
        val ceiling = if (p.choice("ceiling") == "yes") l * w else ZERO
        val total = walls + ceiling
        val rate = p.money("rate")
        val amount = rate?.let { cost(it, total) }
        return ok(
            CalcResult(
                primaryValue = Fmt.n(total),
                primaryUnit = "sq ft",
                caption = "Perimeter ${Fmt.ft(perimeter)} × ${Fmt.ft(h)} height",
                lines = buildList {
                    add(line("Gross wall area", Fmt.sqft(gross)))
                    add(line("Openings deducted", Fmt.sqft(openings)))
                    add(line("Net wall area", Fmt.sqft(walls)))
                    if (ceiling.signum() > 0) add(line("Ceiling", Fmt.sqft(ceiling)))
                    if (rate != null) add(line("Cost (${Fmt.ratePer(rate, "sq ft")})", Fmt.rupees(amount!!), true))
                },
                breakdown = listOfNotNull(
                    "Perimeter = 2 × (${Fmt.n(l)} + ${Fmt.n(w)}) = ${Fmt.ft(perimeter)}",
                    "Walls = ${Fmt.n(perimeter)} × ${Fmt.n(h)} − ${Fmt.n(openings)} = ${Fmt.sqft(walls)}",
                    if (ceiling.signum() > 0) "Ceiling = ${Fmt.n(l)} × ${Fmt.n(w)} = ${Fmt.sqft(ceiling)}" else null,
                ),
                cost = amount,
                quantity = total,
            ),
        )
    }
}

/**
 * Screen 114 — plastering mortar from a net area. Same rule as screen 111 (Dry = Area × T × 1.30 × 1.25).
 * Material costs use the rounded quantities you would buy (whole bags, whole CFT).
 *
 * Design discrepancy: the design shows 58 bags / 215 CFT (₹22,620 + ₹14,620 = ₹37,240) for 2,809 sq ft at 12 mm 1:5;
 * the formula gives 25 bags / 150 CFT (₹9,750 + ₹10,200 = ₹19,950). See [WallPlasterCalculator].
 */
internal object PlasterMortarCalculator : BaseCalculator(
    key = "plaster_mortar",
    title = "Plastering mortar",
    screen = "114_plastering_mortar_result",
    category = CalculatorCategory.PLASTER_MASONRY,
    description = "Cement bags and sand for plaster of a given area and thickness",
    formula = "Dry vol = Area × T × 1.30 × 1.25",
    resultUnit = "bags",
) {
    override val fields = listOf(
        numberField("area", "Net area", "sq ft", "2,809", group = "a"),
        numberField("thickness", "Thickness", MM, "12", max = bd(50), group = "a"),
        choiceField("mix", "Mortar mix", mixOptions(3, 4, 5, 6), "1:5", "ratio"),
        moneyField("cementRate", "Cement rate", "₹/bag", "390", group = "r"),
        moneyField("sandRate", "Sand rate", "₹/CFT", "68", group = "r"),
    )

    override fun compute(p: Params): CalcOutcome {
        val area = p.dec("area"); val t = p.dec("thickness"); val mix = p.choice("mix")
        val m = MortarMaterials.plaster(area, t, sandPartsOf(mix))
        val cementRate = p.money("cementRate"); val sandRate = p.money("sandRate")
        val cementCost = cementRate?.let { cost(it, m.cementBags) }
        val sandCost = sandRate?.let { cost(it, m.sandCft) }
        val total = listOfNotNull(cementCost, sandCost).takeIf { it.isNotEmpty() }?.reduce { a, b -> a + b }
        return ok(
            CalcResult(
                primaryValue = Fmt.whole(m.cementBags),
                primaryUnit = "bags",
                caption = "50 kg cement + ${Fmt.cft(m.sandCft, 0)} river sand",
                lines = buildList {
                    add(line("Dry mortar volume", Fmt.cuft(m.dryCft)))
                    if (cementCost != null) add(line("Cement (${Fmt.ratePer(cementRate, "bag")})", Fmt.rupees(cementCost)))
                    if (sandCost != null) add(line("River sand (${Fmt.ratePer(sandRate, "CFT")})", Fmt.rupees(sandCost)))
                    if (total != null) add(line("Total material estimate", Fmt.rupees(total), true))
                },
                breakdown = listOf(
                    "Wet volume = ${Fmt.n(area)} × (${Fmt.n(t)} ÷ 304.8) = ${Fmt.cuft(area * Units.mmToFeet(t))}",
                    "Dry volume = wet × 1.30 × 1.25 = ${Fmt.cuft(m.dryCft)}",
                    "Cement = ${Fmt.n(m.dryCft)} ÷ ${Fmt.n(ONE + sandPartsOf(mix))} ÷ 1.226 → ${Fmt.bags(m.cementBags)}",
                    "Sand = ${Fmt.n(m.dryCft)} × ${Fmt.n(sandPartsOf(mix))} ÷ ${Fmt.n(ONE + sandPartsOf(mix))} → ${Fmt.cft(m.sandCft, 0)}",
                ),
                cost = total,
                quantity = m.cementBags,
            ),
        )
    }
}

/**
 * Screen 115 — ceiling plaster & POP. Area = L × W (slab soffit).
 * POP: 25 kg bag covers 22 sq ft (design value). Ceiling plaster: 6 mm cement plaster in 1:3 (IS 1661 / CPWD
 * ceiling plaster spec) using the plaster mortar rule.
 *
 * Design discrepancy: the design shows 14 cement bags for 1,239 sq ft at 6 mm; the plaster rule gives 9 bags at 1:3.
 * Its ₹18,450 cost implies a POP rate of about ₹228/bag; the default POP rate is ₹230/bag.
 */
internal object CeilingPopCalculator : BaseCalculator(
    key = "ceiling_pop",
    title = "Ceiling plaster & POP",
    screen = "115_ceiling_plaster_pop",
    category = CalculatorCategory.PLASTER_MASONRY,
    description = "Slab soffit area, POP bags and cement for 6 mm ceiling plaster",
    formula = "Area = L × W (slab soffit); POP bags = Area ÷ coverage",
    resultUnit = "sq ft",
) {
    override val fields = listOf(
        lengthField("length", "Length", "42.0", group = "plan"),
        lengthField("width", "Width", "29.5", group = "plan"),
        numberField("popCoverage", "POP coverage", "sq ft/bag", "22", help = "Area one 25 kg POP bag covers", group = "pop"),
        numberField("thickness", "Plaster thickness", MM, "6", max = bd(20), group = "pop"),
        choiceField("mix", "Mortar mix", mixOptions(3, 4), "1:3", "ratio"),
        moneyField("popRate", "POP rate", "₹/bag", "230", group = "r"),
        moneyField("cementRate", "Cement rate", "₹/bag", "390", group = "r"),
    )

    override fun compute(p: Params): CalcOutcome {
        val l = p.dec("length"); val w = p.dec("width")
        val area = l * w
        val popBags = (area over p.dec("popCoverage")).ceilWhole()
        val m = MortarMaterials.plaster(area, p.dec("thickness"), sandPartsOf(p.choice("mix")))
        val costs = listOfNotNull(p.money("popRate")?.let { cost(it, popBags) }, p.money("cementRate")?.let { cost(it, m.cementBags) })
        val total = costs.takeIf { it.isNotEmpty() }?.reduce { a, b -> a + b }
        return ok(
            CalcResult(
                primaryValue = Fmt.n(area),
                primaryUnit = "sq ft",
                caption = "Ceiling soffit ${Fmt.ft(l)} × ${Fmt.ft(w)}",
                lines = listOfNotNull(
                    line("POP bags (25 kg @ ${Fmt.n(p.dec("popCoverage"))} sq ft/bag)", Fmt.bags(popBags)),
                    line("Cement (${Fmt.n(p.dec("thickness"))} mm, ${p.choice("mix")})", Fmt.bags(m.cementBags)),
                    line("Sand", Fmt.cft(m.sandCft, 0)),
                    total?.let { line("Estimated material cost", Fmt.rupees(it), true) },
                ),
                breakdown = listOf(
                    "Area = ${Fmt.n(l)} × ${Fmt.n(w)} = ${Fmt.sqft(area)}",
                    "POP = ${Fmt.n(area)} ÷ ${Fmt.n(p.dec("popCoverage"))} → ${Fmt.bags(popBags)}",
                    "Dry mortar = ${Fmt.n(area)} × (${Fmt.n(p.dec("thickness"))} ÷ 304.8) × 1.30 × 1.25 = ${Fmt.cuft(m.dryCft)}",
                ),
                cost = total,
                quantity = area,
            ),
        )
    }
}

/**
 * Screen 116 — brickwork. Volume = (L × H − openings) × T. Bricks: 500 per m³ + wastage (5%, screen 154).
 * Mortar: 25% of masonry wet, × 1.33 dry (screen 117/148).
 *
 * Design discrepancy: for 855 CFT the design shows 10,850 bricks, 41 bags and 245 CFT. 855 CFT = 24.21 m³ → 12,711
 * bricks with 5% wastage at 500/m³. Its "41 bags" equals the cement volume in CFT (284.4 ÷ 7 = 40.6 CFT), which is
 * 34 bags at 1.226 CFT/bag; sand 244 CFT matches.
 */
internal object BrickworkCalculator : BaseCalculator(
    key = "brickwork",
    title = "Brickwork",
    screen = "116_brickwork_calculator",
    category = CalculatorCategory.PLASTER_MASONRY,
    description = "Bricks, cement and sand for 9-inch and 4.5-inch walls",
    formula = "Vol = L × H × T; Bricks = Vol(m³) × 500 × (1 + wastage)",
    resultUnit = "bricks",
) {
    override val fields = listOf(
        lengthField("length", "Wall length", "114.0", group = "size"),
        lengthField("height", "Wall height", "10.0", group = "size"),
        choiceField("thickness", "Thickness", options("9" to "9 inch", "4.5" to "4.5 inch"), "9", "inch", group = "mix"),
        choiceField("mix", "Mortar mix", mixOptions(4, 5, 6), "1:6", "ratio", group = "mix"),
        numberField("openings", "Openings", "sq ft", "0", positive = false, required = false, group = "w"),
        percentField("wastage", "Brick wastage", Rules.BRICK_WASTAGE_PERCENT, group = "w"),
        moneyField("brickRate", "Brick rate", "₹/brick", "8.50"),
    )

    override fun compute(p: Params): CalcOutcome {
        val l = p.dec("length"); val h = p.dec("height")
        val gross = l * h
        val openings = p.decOr("openings", ZERO)
        if (openings >= gross) return deductionsError(openings, gross)
        val tIn = bd(p.choice("thickness"))
        val volume = (gross - openings) * tIn over TWELVE
        val bricks = bricksFor(volume, p.dec("wastage"))
        val mix = p.choice("mix")
        val m = MortarMaterials.brickwork(volume, sandPartsOf(mix))
        val rate = p.money("brickRate")
        val brickCost = rate?.let { cost(it, bricks) }
        return ok(
            CalcResult(
                primaryValue = Fmt.whole(bricks),
                primaryUnit = "bricks",
                caption = "${Fmt.cft(volume)} masonry • ${Fmt.n(p.dec("wastage"))}% wastage included",
                lines = listOfNotNull(
                    line("Cement ($mix mortar)", Fmt.bags(m.cementBags)),
                    line("Coarse sand", Fmt.cft(m.sandCft, 0)),
                    brickCost?.let { line("Brick cost (@ ${Fmt.rupees(rate)})", Fmt.rupees(it), true) },
                ),
                breakdown = listOf(
                    "Volume = (${Fmt.n(l)} × ${Fmt.n(h)} − ${Fmt.n(openings)}) × ${Fmt.n(tIn)}/12 = ${Fmt.cuft(volume)}",
                    "Bricks = ${Fmt.n(Units.cuftToCum(volume), 3)} m³ × 500 × ${Fmt.n(p.dec("wastage").plusPercent(), 4)} → ${Fmt.whole(bricks)}",
                    "Dry mortar = ${Fmt.n(volume)} × 25% × 1.33 = ${Fmt.cuft(m.dryCft)}",
                    "Cement = ${Fmt.n(m.dryCft)} ÷ ${Fmt.n(ONE + sandPartsOf(mix))} ÷ 1.226 → ${Fmt.bags(m.cementBags)}",
                ),
                cost = brickCost,
                quantity = bricks,
                // 117 takes the masonry volume (CFT) this wall needs.
                carry = mapOf("volume" to CalcValues.plain(volume)),
            ),
        )
    }
}

/**
 * Screen 117 — brickwork mortar from a masonry volume: brick 75%, wet mortar 25%, dry = wet × dry factor (1.33).
 * See [BrickworkCalculator] for the bags discrepancy (design 41 "bags" is cement CFT).
 */
internal object BrickMortarCalculator : BaseCalculator(
    key = "brick_mortar",
    title = "Brickwork mortar",
    screen = "117_brickwork_mortar_result",
    category = CalculatorCategory.PLASTER_MASONRY,
    description = "Mortar, cement and sand for a brick masonry volume",
    formula = "Mortar = 25% of masonry vol; Dry = Wet × 1.33",
    resultUnit = "bags",
) {
    override val fields = listOf(
        numberField("volume", "Masonry volume", "CFT", "855", group = "v"),
        numberField("dryFactor", "Dry factor", "×", "1.33", min = ONE, max = bd(2), group = "v"),
        choiceField("mix", "Mortar mix", mixOptions(3, 4, 5, 6), "1:6", "ratio", group = "w"),
        percentField("wastage", "Brick wastage", Rules.BRICK_WASTAGE_PERCENT, group = "w"),
    )

    override fun compute(p: Params): CalcOutcome {
        val volume = p.dec("volume")
        val wet = volume * Rules.BRICK_MORTAR_SHARE
        val m = MortarMaterials.brickwork(volume, sandPartsOf(p.choice("mix")), p.dec("dryFactor"))
        val bricks = bricksFor(volume, p.dec("wastage"))
        return ok(
            CalcResult(
                primaryValue = Fmt.whole(m.cementBags),
                primaryUnit = "bags",
                caption = "${Fmt.cft(m.sandCft, 0)} sand • ${Fmt.whole(bricks)} standard bricks",
                lines = listOf(
                    line("Brick volume (75%)", Fmt.cft(volume - wet, 0)),
                    line("Wet mortar (25%)", Fmt.cft(wet, 0)),
                    line("Dry mortar (×${Fmt.n(p.dec("dryFactor"))})", Fmt.cft(m.dryCft, 0)),
                    line("Cement (${p.choice("mix")})", Fmt.bags(m.cementBags), true),
                ),
                breakdown = listOf(
                    "Wet mortar = ${Fmt.n(volume)} × 0.25 = ${Fmt.cuft(wet)}",
                    "Dry mortar = ${Fmt.n(wet)} × ${Fmt.n(p.dec("dryFactor"))} = ${Fmt.cuft(m.dryCft)}",
                    "Cement = ${Fmt.n(m.cementCft)} cu ft ÷ 1.226 → ${Fmt.bags(m.cementBags)}",
                ),
                quantity = m.cementBags,
            ),
        )
    }
}

/**
 * Screen 118 — AAC blocks (600 × 200 mm face). Blocks = wall area (m²) ÷ 0.12 m² × (1 + wastage).
 * Thin-bed adhesive: 48 kg per m³ of blockwork (assumption matching the design's 11 × 40 kg bags for 8.92 m³;
 * manufacturers quote roughly 20–50 kg/m³ depending on joint thickness — editable).
 *
 * Design discrepancy: the design shows 495 blocks with no wastage (and 495.5 rounded down); the default 5% wastage
 * (screen 154) gives 521.
 */
internal object AacBlockCalculator : BaseCalculator(
    key = "aac_block",
    title = "AAC blockwork",
    screen = "118_aac_block_calculator",
    category = CalculatorCategory.PLASTER_MASONRY,
    description = "AAC blocks and polymer adhesive for a wall area",
    formula = "Blocks = Area ÷ (0.6 × 0.2 m); Vol = Area × T",
    resultUnit = "blocks",
) {
    private val BLOCK_FACE_SQM = bd("0.12")

    override val fields = listOf(
        numberField("area", "Wall area", "sq ft", "640", group = "a"),
        choiceField("thickness", "Block thickness", options("100" to "100 mm", "150" to "150 mm", "200" to "200 mm", "230" to "230 mm"), "150", MM, group = "a"),
        percentField("wastage", "Wastage", Rules.BRICK_WASTAGE_PERCENT, group = "w"),
        numberField("adhesiveKg", "Adhesive per m³", "kg", "48", group = "w"),
        moneyField("blockRate", "Block rate", "₹/block", "62", group = "r"),
        moneyField("adhesiveRate", "Adhesive rate", "₹/40 kg bag", "420", group = "r"),
    )

    override fun compute(p: Params): CalcOutcome {
        val areaSqm = Units.sqftToSqm(p.dec("area"))
        val tM = bd(p.choice("thickness")) over 1000
        val volume = areaSqm * tM
        val blocks = ((areaSqm over BLOCK_FACE_SQM) * p.dec("wastage").plusPercent()).ceilWhole()
        val bags = (volume * p.dec("adhesiveKg") over 40).ceilWhole()
        val blockCost = p.money("blockRate")?.let { cost(it, blocks) }
        val adhesiveCost = p.money("adhesiveRate")?.let { cost(it, bags) }
        return ok(
            CalcResult(
                primaryValue = Fmt.whole(blocks),
                primaryUnit = "blocks",
                caption = "${Fmt.fixed(volume, 2)} m³ • 3 mm polymer adhesive",
                lines = listOfNotNull(
                    line("Adhesive bags (40 kg)", Fmt.bags(bags)),
                    blockCost?.let { line("Block cost (@ ${Fmt.rupees(p.money("blockRate")!!)}/pc)", Fmt.rupees(it)) },
                    adhesiveCost?.let { line("Adhesive cost (@ ${Fmt.rupees(p.money("adhesiveRate")!!)})", Fmt.rupees(it)) },
                ),
                breakdown = listOf(
                    "Area = ${Fmt.n(p.dec("area"))} sq ft = ${Fmt.n(areaSqm, 3)} m²",
                    "Blocks = ${Fmt.n(areaSqm, 3)} ÷ 0.12 × ${Fmt.n(p.dec("wastage").plusPercent(), 4)} → ${Fmt.whole(blocks)}",
                    "Volume = ${Fmt.n(areaSqm, 3)} × ${Fmt.n(tM, 3)} m = ${Fmt.n(volume, 3)} m³",
                    "Adhesive = ${Fmt.n(volume, 3)} × ${Fmt.n(p.dec("adhesiveKg"))} kg ÷ 40 → ${Fmt.bags(bags)}",
                ),
                cost = listOfNotNull(blockCost, adhesiveCost).takeIf { it.isNotEmpty() }?.reduce { a, b -> a + b },
                quantity = blocks,
            ),
        )
    }
}

/**
 * Screen 119 — parapet & boundary wall. Face area = running length × height. Brick volume = area × thickness plus
 * 9 × 9 in pillars (extra over the wall thickness). Coping: 3 in thick, wall thickness + 1.5 in wide (6 in on a
 * 4.5 in wall, matching the design's 18 CFT for 144 RFT).
 *
 * Design discrepancy: the design shows 2,420 bricks and 12 bags; 500 bricks/m³ + 5% gives 2,986 bricks (incl. pillars) and the mortar
 * rule (1:5) gives 10 bags.
 */
internal object ParapetWallCalculator : BaseCalculator(
    key = "parapet_wall",
    title = "Parapet & boundary wall",
    screen = "119_parapet_boundary_wall",
    category = CalculatorCategory.PLASTER_MASONRY,
    description = "Running-feet walls with pillars and concrete coping",
    formula = "Area = RFT × Height",
    resultUnit = "sq ft",
) {
    override val fields = listOf(
        lengthField("length", "Running length", "144", group = "size"),
        lengthField("height", "Height", "3.5", group = "size"),
        choiceField("thickness", "Wall thickness", options("4.5" to "4.5 inch", "9" to "9 inch"), "4.5", "inch", group = "t"),
        countField("pillars", "Pillars (9 × 9 in)", "12", positive = false, required = false, group = "t"),
        choiceField("mix", "Mortar mix", mixOptions(4, 5, 6), "1:5", "ratio", group = "m"),
        percentField("wastage", "Brick wastage", Rules.BRICK_WASTAGE_PERCENT, group = "m"),
    )

    override fun compute(p: Params): CalcOutcome {
        val l = p.dec("length"); val h = p.dec("height")
        val area = l * h
        val tFt = bd(p.choice("thickness")) over TWELVE
        val pillars = bd(p.countOrNull("pillars") ?: 0)
        val pillarSide = bd("0.75")
        val pillarExtra = if (tFt < pillarSide) pillars * pillarSide * (pillarSide - tFt) * h else ZERO
        val volume = area * tFt + pillarExtra
        val bricks = bricksFor(volume, p.dec("wastage"))
        val m = MortarMaterials.brickwork(volume, sandPartsOf(p.choice("mix")))
        val copingWidthFt = (bd(p.choice("thickness")) + bd("1.5")) over TWELVE
        val coping = l * copingWidthFt * bd("0.25")
        val pillarText = if (pillars.signum() > 0) " + ${Fmt.whole(pillars)} pillars" else ""
        return ok(
            CalcResult(
                primaryValue = Fmt.n(area),
                primaryUnit = "sq ft",
                caption = "${p.choice("thickness")}-inch wall$pillarText",
                lines = listOf(
                    line("Bricks required", "${Fmt.whole(bricks)} pcs"),
                    line("Cement (${p.choice("mix")})", Fmt.bags(m.cementBags)),
                    line("Sand", Fmt.cft(m.sandCft, 0)),
                    line("Coping concrete", Fmt.cft(coping)),
                ),
                breakdown = listOf(
                    "Area = ${Fmt.n(l)} × ${Fmt.n(h)} = ${Fmt.sqft(area)}",
                    "Masonry = ${Fmt.n(area)} × ${Fmt.n(tFt, 4)} ft + pillars ${Fmt.n(pillarExtra)} = ${Fmt.cuft(volume)}",
                    "Coping = ${Fmt.n(l)} × ${Fmt.n(copingWidthFt, 4)} × 0.25 = ${Fmt.cuft(coping)}",
                ),
                quantity = area,
            ),
        )
    }
}

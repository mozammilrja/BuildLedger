package com.buildledger.core.calculations

/**
 * Screen 131 — excavation: Vol = N × L × W × D (in-situ). Brass = CFT ÷ 100. Loose volume = in-situ × (1 + bulking).
 * Tractor trips use the loose volume (that is what gets loaded; 100 CFT per trolley default).
 * Backfill = excavation − volume occupied by footings/columns.
 *
 * Design discrepancies: trips 28 on the design are in-situ brass; loose volume gives 35. Backfill 1,890 CFT on the
 * design has no stated basis; with the default 525 CFT of footings (screen 122) it is 2,247 CFT.
 */
internal object ExcavationCalculator : BaseCalculator(
    key = "excavation",
    title = "Excavation & earthwork",
    screen = "131_excavation_earthwork",
    category = CalculatorCategory.EARTHWORK,
    description = "Foundation pit and trench excavation, brass, trips and backfill",
    formula = "Vol = N × L × W × D",
    resultUnit = "cu ft",
) {
    override val fields = listOf(
        countField("count", "Pits count", "14", group = "n"),
        lengthField("depth", "Depth", "5.5", group = "n"),
        lengthField("length", "Pit length", "6", group = "lw"),
        lengthField("width", "Pit width", "6", group = "lw"),
        percentField("bulking", "Soil bulking", Rules.DEFAULT_SOIL_BULKING_PERCENT, group = "b"),
        numberField("tripCapacity", "Trip capacity", "CFT", "100", group = "b"),
        numberField("structure", "Footing volume in pits", "CFT", "525", positive = false, required = false, help = "Concrete placed in the pits; the rest can be backfilled"),
        moneyField("rate", "Excavation rate", "₹/CFT", "14"),
    )

    override fun compute(p: Params): CalcOutcome {
        val n = bd(p.count("count")); val l = p.dec("length"); val w = p.dec("width"); val d = p.dec("depth")
        val volume = n * l * w * d
        val structure = p.decOr("structure", ZERO)
        if (structure > volume) return invalid("structure", "Footing volume (${Fmt.cft(structure)}) can't be more than the excavation (${Fmt.cft(volume)})")
        val loose = volume * p.dec("bulking").plusPercent()
        val trips = (loose over p.dec("tripCapacity")).ceilWhole()
        val backfill = volume - structure
        val rate = p.money("rate")
        val amount = rate?.let { cost(it, volume) }
        return ok(
            CalcResult(
                primaryValue = Fmt.n(volume),
                primaryUnit = "CFT",
                caption = "${Fmt.n(volume over Units.BRASS_CUFT)} brass • ${Fmt.n(Units.cuftToCum(volume))} m³ in situ (~${Fmt.n(Units.cuftToCum(loose))} m³ loose)",
                lines = listOfNotNull(
                    amount?.let { line("Excavation (${Fmt.ratePer(rate, "CFT")})", Fmt.rupees(it), true) },
                    line("Tractor trips (${Fmt.n(p.dec("tripCapacity"))} CFT loose)", Fmt.count(trips, "trip", "trips")),
                    line("Backfill reusable", Fmt.cft(backfill)),
                ),
                breakdown = listOf(
                    "Volume = ${Fmt.whole(n)} × ${Fmt.n(l)} × ${Fmt.n(w)} × ${Fmt.n(d)} = ${Fmt.cuft(volume)}",
                    "Loose = ${Fmt.n(volume)} × ${Fmt.n(p.dec("bulking").plusPercent(), 4)} = ${Fmt.cuft(loose)}",
                    "Trips = ${Fmt.n(loose)} ÷ ${Fmt.n(p.dec("tripCapacity"))} → ${Fmt.whole(trips)}",
                    "Backfill = ${Fmt.n(volume)} − ${Fmt.n(structure)} = ${Fmt.cuft(backfill)}",
                ),
                cost = amount,
                quantity = volume,
            ),
        )
    }
}

/**
 * Screen 132 — plinth filling: Vol = Area × Depth × (1 + compaction), 15% compaction allowance (design value).
 * Sand to order is rounded up to whole CFT (2,137.28 → 2,138; the design rounds to 2,137 and bills ₹89,754).
 * Flat brick soling: 230 × 110 mm brick faces laid flat (1 ÷ 0.0253 m² ≈ 39.5 per m²) + 5% wastage.
 * Design discrepancy: the design shows 5,450 soling bricks for 1,239 sq ft; this rule gives 4,778.
 */
internal object SandFillingCalculator : BaseCalculator(
    key = "sand_filling",
    title = "Plinth filling",
    screen = "132_sand_filling_soling",
    category = CalculatorCategory.EARTHWORK,
    description = "Compacted sand filling and flat brick soling under the plinth",
    formula = "Vol = Area × Depth × 1.15",
    resultUnit = "cu ft",
) {
    override val fields = listOf(
        numberField("area", "Plinth area", "sq ft", "1,239", group = "a"),
        lengthField("depth", "Fill depth", "1.5", group = "a"),
        percentField("compaction", "Compaction allowance", "15", group = "c"),
        choiceField("soling", "Brick soling", options("yes" to "Yes", "no" to "No"), "yes", group = "c"),
        percentField("wastage", "Brick wastage", Rules.BRICK_WASTAGE_PERCENT, group = "r"),
        moneyField("rate", "Sand rate", "₹/CFT", "42", group = "r"),
    )

    override fun compute(p: Params): CalcOutcome {
        val area = p.dec("area"); val depth = p.dec("depth")
        val volume = area * depth * p.dec("compaction").plusPercent()
        val order = volume.ceilWhole()
        val soling = p.choice("soling") == "yes"
        val bricks = ((Units.sqftToSqm(area) over Rules.SOLING_BRICK_FACE_SQM) * p.dec("wastage").plusPercent()).ceilWhole()
        val rate = p.money("rate")
        val amount = rate?.let { cost(it, order) }
        return ok(
            CalcResult(
                primaryValue = Fmt.whole(order),
                primaryUnit = "CFT",
                caption = "${Fmt.n(order over Units.BRASS_CUFT)} brass filling sand",
                lines = listOfNotNull(
                    if (soling) line("Flat brick soling", "${Fmt.whole(bricks)} bricks") else null,
                    amount?.let { line("Sand cost (${Fmt.ratePer(rate, "CFT")})", Fmt.rupees(it), true) },
                    line("Compaction allowance", "${Fmt.n(p.dec("compaction"))}%"),
                ),
                breakdown = listOfNotNull(
                    "Volume = ${Fmt.n(area)} × ${Fmt.n(depth)} × ${Fmt.n(p.dec("compaction").plusPercent(), 4)} = ${Fmt.cuft(volume)} → ${Fmt.cft(order, 0)}",
                    if (soling) "Soling = ${Fmt.n(Units.sqftToSqm(area), 2)} m² ÷ 0.0253 × ${Fmt.n(p.dec("wastage").plusPercent(), 4)} → ${Fmt.whole(bricks)}" else null,
                ),
                cost = amount,
                quantity = order,
            ),
        )
    }
}

/**
 * Screen 133 — anti-termite pre-construction treatment (IS 6313 Part 2).
 * Solution: 5 L/m² on the plinth area + 2.25 L per running metre along the external perimeter (assumed rate for
 * perimeter rodding; editable). Concentrate: 1 : 19 dilution of chlorpyrifos 20% EC → solution ÷ 20.
 * Rate default ₹360/L of concentrate (design ₹11,160 ÷ 31 L).
 * Design discrepancy: the design shows 620 L solution / 31 L for the plinth alone; with the perimeter it is 674 L / 34 L.
 */
internal object AntiTermiteCalculator : BaseCalculator(
    key = "anti_termite",
    title = "Anti-termite",
    screen = "133_anti_termite_calculator",
    category = CalculatorCategory.EARTHWORK,
    description = "Chemical concentrate for IS 6313 soil treatment",
    formula = "Solution = Area × 5 L/m² + Perimeter × 2.25 L/m; Concentrate = Solution ÷ 20",
    resultUnit = "L",
) {
    override val fields = listOf(
        numberField("area", "Plinth area", "sq ft", "1,239", group = "a"),
        lengthField("perimeter", "Perimeter", "144", positive = false, required = false, group = "a"),
        numberField("perimeterRate", "Perimeter dose", "L per m", "2.25", positive = false, group = "r"),
        moneyField("rate", "Chemical rate", "₹/L", "360", group = "r"),
    )

    override fun compute(p: Params): CalcOutcome {
        val areaSqm = Units.sqftToSqm(p.dec("area"))
        val perimeterM = Units.feetToMetres(p.decOr("perimeter", ZERO))
        val solution = areaSqm * bd(5) + perimeterM * p.dec("perimeterRate")
        val concentrate = (solution over 20).ceilWhole()
        val rate = p.money("rate")
        val amount = rate?.let { cost(it, concentrate) }
        return ok(
            CalcResult(
                primaryValue = Fmt.whole(concentrate),
                primaryUnit = "L",
                caption = "Concentrate for ${Fmt.litres(solution)} of 1 : 19 solution",
                lines = listOfNotNull(
                    line("Chlorpyrifos 20% EC", Fmt.litres(concentrate), true),
                    line("Water to mix", Fmt.litres(solution - concentrate)),
                    amount?.let { line("Est. chemical cost (${Fmt.ratePer(rate, "L")})", Fmt.rupees(it)) },
                ),
                breakdown = listOf(
                    "Plinth = ${Fmt.n(areaSqm, 2)} m² × 5 L = ${Fmt.litres(areaSqm * bd(5), 2)}",
                    "Perimeter = ${Fmt.n(perimeterM, 2)} m × ${Fmt.n(p.dec("perimeterRate"))} L = ${Fmt.litres(perimeterM * p.dec("perimeterRate"), 2)}",
                    "Concentrate = ${Fmt.n(solution, 2)} ÷ 20 → ${Fmt.litres(concentrate)}",
                ),
                cost = amount,
                quantity = concentrate,
            ),
        )
    }
}

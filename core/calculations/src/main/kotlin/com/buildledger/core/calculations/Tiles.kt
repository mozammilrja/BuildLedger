package com.buildledger.core.calculations

import com.buildledger.core.model.Money
import java.math.BigDecimal

/**
 * Tile presets from screen 169 (trade coverage per box, nominal feet). [longIn]/[shortIn] are nominal inches used for
 * skirting strips; [lengthMm]/[widthMm] are used for the grout formula.
 */
internal enum class TileSize(
    val label: String, val tileSqFt: BigDecimal, val piecesPerBox: Int, val boxSqFt: BigDecimal,
    val longIn: BigDecimal, val shortIn: BigDecimal, val lengthMm: BigDecimal, val widthMm: BigDecimal,
) {
    T600X600("600 × 600 mm (2×2 ft)", bd(4), 4, bd(16), bd(24), bd(24), bd(600), bd(600)),
    T600X1200("600 × 1200 mm (2×4 ft)", bd(8), 2, bd(16), bd(48), bd(24), bd(600), bd(1200)),
    T800X1600("800 × 1600 mm", bd("13.75"), 2, bd("27.5"), bd(63), bd("31.5"), bd(800), bd(1600)),
    T300X450("300 × 450 mm (wall)", bd("1.5"), 6, bd(9), bd(18), bd(12), bd(300), bd(450)),
    ;

    companion object {
        val options = entries.map { Option(it.name, it.label) }
    }
}

private fun tileField(default: TileSize, group: String = "") = choiceField("tile", "Tile size", TileSize.options, default.name, group = group)

/** Boxes = ⌈Area × (1 + W%) ÷ BoxCoverage⌉ (approved spec). */
internal fun tileBoxes(area: BigDecimal, wastagePercent: BigDecimal, boxSqFt: BigDecimal): BigDecimal =
    (area * wastagePercent.plusPercent() over boxSqFt).ceilWhole()

/**
 * Tile adhesive & grout rules (screens 162, 168).
 * Adhesive: 20 kg bag covers 35 sq ft at a 6 mm notch (design); coverage scales inversely with notch depth.
 * Grout: kg/m² = (L + W) ÷ (L × W) × joint width × joint depth × density, sizes in mm, density 1.6 kg/L (epoxy).
 * Spacers: 4 per tile, packs of 200.
 */
internal object TileSetting {
    val BAG_COVERAGE_AT_6MM: BigDecimal = bd(35)
    val GROUT_DENSITY: BigDecimal = bd("1.6")
    const val SPACERS_PER_TILE = 4
    const val SPACERS_PER_PACK = 200

    fun adhesiveBags(area: BigDecimal, notchMm: BigDecimal): BigDecimal = (area over (BAG_COVERAGE_AT_6MM * bd(6) over notchMm)).ceilWhole()
    fun groutKgPerSqm(tile: TileSize, jointMm: BigDecimal, depthMm: BigDecimal): BigDecimal =
        ((tile.lengthMm + tile.widthMm) over (tile.lengthMm * tile.widthMm)) * jointMm * depthMm * GROUT_DENSITY
    fun groutKg(area: BigDecimal, tile: TileSize, jointMm: BigDecimal, depthMm: BigDecimal): BigDecimal =
        (Units.sqftToSqm(area) * groutKgPerSqm(tile, jointMm, depthMm)).ceilWhole()
}

private val notchOptions = options("6" to "6 mm", "8" to "8 mm", "10" to "10 mm", "12" to "12 mm")
private fun sumMoney(items: List<Money?>): Money = items.filterNotNull().fold(Money.ZERO) { a, b -> a + b }

/**
 * Screen 157 — floor tiles. Matches the design: 352 sq ft, 387.2 sq ft with 10%, 25 boxes, 97 tiles, ₹23,200
 * (cost = boxes × box coverage × rate, i.e. what you pay for).
 */
internal object FloorTileCalculator : BaseCalculator(
    key = "floor_tile",
    title = "Floor tile calculator",
    screen = "157_floor_tile_calculator",
    category = CalculatorCategory.TILES,
    description = "Tile boxes for a floor with wastage",
    formula = "Boxes = ⌈(Area × (1 + Wastage%)) / Box coverage⌉",
    resultUnit = "sq ft",
) {
    override val fields = listOf(
        lengthField("length", "Length", "22.0", group = "plan"),
        lengthField("width", "Width", "16.0", group = "plan"),
        tileField(TileSize.T600X600, "t"),
        percentField("wastage", "Wastage", Rules.TILE_WASTAGE_PERCENT, group = "t"),
        moneyField("rate", "Tile rate", "₹/sq ft", "58"),
    )

    override fun compute(p: Params): CalcOutcome {
        val l = p.dec("length"); val w = p.dec("width"); val tile = TileSize.valueOf(p.choice("tile"))
        val area = l * w
        val withWaste = area * p.dec("wastage").plusPercent()
        val boxes = tileBoxes(area, p.dec("wastage"), tile.boxSqFt)
        val tiles = (withWaste over tile.tileSqFt).ceilWhole()
        val rate = p.money("rate")
        val amount = rate?.let { cost(it, boxes * tile.boxSqFt) }
        return ok(
            CalcResult(
                primaryValue = Fmt.whole(boxes),
                primaryUnit = "boxes",
                caption = "${Fmt.whole(tiles)} tiles (${tile.piecesPerBox} pcs / ${Fmt.n(tile.boxSqFt)} sq ft per box)",
                lines = listOfNotNull(
                    line("Net floor area", Fmt.sqft(area)),
                    line("With ${Fmt.n(p.dec("wastage"))}% wastage", Fmt.sqft(withWaste)),
                    amount?.let { line("Tile cost (${Fmt.ratePer(rate, "sq ft")})", Fmt.rupees(it), true) },
                ),
                breakdown = listOf(
                    "Area = ${Fmt.n(l)} × ${Fmt.n(w)} = ${Fmt.sqft(area)}",
                    "Boxes = ⌈${Fmt.n(area)} × ${Fmt.n(p.dec("wastage").plusPercent(), 4)} ÷ ${Fmt.n(tile.boxSqFt)}⌉ = ${Fmt.whole(boxes)}",
                    "Tiles = ⌈${Fmt.n(withWaste)} ÷ ${Fmt.n(tile.tileSqFt)}⌉ = ${Fmt.whole(tiles)}",
                ),
                cost = amount,
                quantity = area,
            ),
        )
    }
}

/**
 * Screen 158 — wall/dado tiles: Area = (Perimeter × Height) − Door. Matches the design's 147 sq ft, 18 boxes and 108
 * tiles. Design discrepancy: its ₹8,100 cost doesn't follow from ₹48/sq ft; 18 boxes × 9 sq ft × ₹48 = ₹7,776.
 */
internal object WallTileCalculator : BaseCalculator(
    key = "wall_tile",
    title = "Wall & dado tiles",
    screen = "158_wall_tile_calculator",
    category = CalculatorCategory.TILES,
    description = "Dado tile boxes from room perimeter and height",
    formula = "Area = (Perim × Ht) − Door",
    resultUnit = "sq ft",
) {
    override val fields = listOf(
        lengthField("perimeter", "Perimeter", "24.0", group = "a"),
        lengthField("height", "Dado height", "7.0", group = "a"),
        numberField("door", "Door deduct", "sq ft", "21.0", positive = false, required = false, group = "b"),
        percentField("wastage", "Wastage", Rules.TILE_WASTAGE_PERCENT, group = "b"),
        tileField(TileSize.T300X450),
        moneyField("rate", "Tile rate", "₹/sq ft", "48"),
    )

    override fun compute(p: Params): CalcOutcome {
        val gross = p.dec("perimeter") * p.dec("height")
        val door = p.decOr("door", ZERO)
        if (door >= gross) return deductionsError(door, gross)
        val tile = TileSize.valueOf(p.choice("tile"))
        val net = gross - door
        val withWaste = net * p.dec("wastage").plusPercent()
        val boxes = tileBoxes(net, p.dec("wastage"), tile.boxSqFt)
        val tiles = (withWaste over tile.tileSqFt).ceilWhole()
        val rate = p.money("rate")
        val amount = rate?.let { cost(it, boxes * tile.boxSqFt) }
        return ok(
            CalcResult(
                primaryValue = Fmt.whole(boxes),
                primaryUnit = "boxes",
                caption = "${Fmt.whole(tiles)} tiles (${tile.label} • ${tile.piecesPerBox} pcs/box)",
                lines = listOfNotNull(
                    line("Net wall area", Fmt.sqft(net)),
                    line("With ${Fmt.n(p.dec("wastage"))}% wastage", Fmt.sqft(withWaste)),
                    amount?.let { line("Tile cost (${Fmt.ratePer(rate, "sq ft")})", Fmt.rupees(it), true) },
                ),
                breakdown = listOf(
                    "Net = ${Fmt.n(p.dec("perimeter"))} × ${Fmt.n(p.dec("height"))} − ${Fmt.n(door)} = ${Fmt.sqft(net)}",
                    "Boxes = ⌈${Fmt.n(withWaste)} ÷ ${Fmt.n(tile.boxSqFt)}⌉ = ${Fmt.whole(boxes)}",
                ),
                cost = amount,
                quantity = net,
            ),
        )
    }
}

/**
 * Screen 159 — skirting cut from floor tiles. Strips = ⌈RFT ÷ strip length⌉ (strip = tile's long side), strips per
 * tile = ⌊short side ÷ skirting height⌋, tiles = ⌈strips × (1 + cutting allowance) ÷ strips per tile⌉.
 * Design discrepancy: the design shows 6 tiles alongside a 10% cutting allowance; with the allowance applied it is 7.
 */
internal object SkirtingTileCalculator : BaseCalculator(
    key = "skirting_tile",
    title = "Skirting calculator",
    screen = "159_skirting_tile_calculator",
    category = CalculatorCategory.TILES,
    description = "Skirting strips and tiles for a room perimeter",
    formula = "Strips = RFT / Tile_W",
    resultUnit = "RFT",
) {
    override val fields = listOf(
        lengthField("perimeter", "Perimeter", "72.0", group = "a"),
        numberField("height", "Height", "inch", "4", max = bd(12), group = "a"),
        lengthField("doors", "Door widths to skip", "0", positive = false, required = false, group = "b"),
        percentField("allowance", "Cutting allowance", "10", group = "b"),
        tileField(TileSize.T600X600),
    )

    override fun compute(p: Params): CalcOutcome {
        val tile = TileSize.valueOf(p.choice("tile"))
        val h = p.dec("height")
        val perTile = (tile.shortIn over h).floorWhole()
        if (perTile.signum() == 0) return invalid("height", "Height can't be more than the tile width (${Fmt.n(tile.shortIn)} in)")
        val doors = p.decOr("doors", ZERO)
        if (doors >= p.dec("perimeter")) return invalid("doors", "Door widths must be less than the perimeter")
        val rft = p.dec("perimeter") - doors
        val stripFt = tile.longIn over TWELVE
        val strips = (rft over stripFt).ceilWhole()
        val tiles = (strips * p.dec("allowance").plusPercent() over perTile).ceilWhole()
        val area = rft * h over TWELVE
        return ok(
            CalcResult(
                primaryValue = Fmt.whole(strips),
                primaryUnit = "strips",
                caption = "${Fmt.sqft(area)} • ${Fmt.whole(perTile)} strips per ${tile.label} tile",
                lines = listOf(
                    line("Net skirting", "${Fmt.n(rft)} RFT"),
                    line("Tiles needed", Fmt.count(tiles, "tile", "tiles"), true),
                    line("Cutting allowance", "${Fmt.n(p.dec("allowance"))}%"),
                ),
                breakdown = listOf(
                    "Strips = ⌈${Fmt.n(rft)} ÷ ${Fmt.n(stripFt)} ft⌉ = ${Fmt.whole(strips)}",
                    "Per tile = ⌊${Fmt.n(tile.shortIn)} ÷ ${Fmt.n(h)}⌋ = ${Fmt.whole(perTile)}",
                    "Tiles = ⌈${Fmt.whole(strips)} × ${Fmt.n(p.dec("allowance").plusPercent(), 4)} ÷ ${Fmt.whole(perTile)}⌉ = ${Fmt.whole(tiles)}",
                ),
                quantity = rft,
            ),
        )
    }
}

/** Tile laying patterns with wastage (screen 160; herringbone 20% is a common site figure). */
internal enum class TilePattern(val label: String, val wastage: BigDecimal) {
    STRAIGHT("Straight grid", bd(8)),
    STAGGERED("Brick staggered", bd(10)),
    DIAGONAL("Diagonal 45°", bd(15)),
    HERRINGBONE("Herringbone", bd(20)),
}

/** Screen 160 — pattern wastage. Matches the design: 405 sq ft, 26 boxes diagonal, +2 vs straight (24/25/26). */
internal object TilePatternCalculator : BaseCalculator(
    key = "tile_pattern",
    title = "Pattern wastage",
    screen = "160_tile_wastage_pattern",
    category = CalculatorCategory.TILES,
    description = "Wastage and boxes for straight, staggered, diagonal and herringbone layouts",
    formula = "Area × (1 + Wastage%)",
    resultUnit = "sq ft",
) {
    override val fields = listOf(
        numberField("area", "Floor area", "sq ft", "352", group = "a"),
        choiceField("pattern", "Pattern", TilePattern.entries.map { Option(it.name, "${it.label} (${Fmt.n(it.wastage)}%)") }, TilePattern.DIAGONAL.name, group = "a"),
        tileField(TileSize.T600X600),
    )

    override fun compute(p: Params): CalcOutcome {
        val area = p.dec("area"); val tile = TileSize.valueOf(p.choice("tile")); val pattern = TilePattern.valueOf(p.choice("pattern"))
        val boxes = { pt: TilePattern -> tileBoxes(area, pt.wastage, tile.boxSqFt) }
        val withWaste = area * pattern.wastage.plusPercent()
        val extra = boxes(pattern) - boxes(TilePattern.STRAIGHT)
        val vs = if (pattern == TilePattern.STRAIGHT) "" else " (+${Fmt.whole(extra)} ${if (extra.compareTo(ONE) == 0) "box" else "boxes"} vs straight grid)"
        return ok(
            CalcResult(
                primaryValue = Fmt.whole(withWaste),
                primaryUnit = "sq ft",
                caption = "${Fmt.boxes(boxes(pattern))}$vs",
                lines = TilePattern.entries.map { line("${it.label} (${Fmt.n(it.wastage)}%)", Fmt.boxes(boxes(it)), it == pattern) },
                breakdown = listOf(
                    "Area = ${Fmt.n(area)} × ${Fmt.n(pattern.wastage.plusPercent(), 4)} = ${Fmt.sqft(withWaste)}",
                    "Boxes = ⌈${Fmt.n(withWaste)} ÷ ${Fmt.n(tile.boxSqFt)}⌉ = ${Fmt.whole(boxes(pattern))}",
                ),
                quantity = withWaste,
            ),
        )
    }
}

/**
 * Screen 161 — tile boxes. Matches the design's 75.25 exact boxes, 83 boxes and 1,328 sq ft ordered.
 * Design discrepancy: "Spare tiles left 4" — 83 boxes × 4 = 332 tiles and 1,324.4 sq ft ÷ 4 = 331.1 → 332 needed, so 0.
 */
internal object TileBoxCalculator : BaseCalculator(
    key = "tile_box",
    title = "Tile box estimator",
    screen = "161_tile_box_estimator",
    category = CalculatorCategory.TILES,
    description = "Boxes to order for a total tiling area",
    formula = "Boxes = ⌈(Area × (1 + Wastage%)) / Box coverage⌉",
    resultUnit = "boxes",
) {
    override val fields = listOf(
        numberField("area", "Total area", "sq ft", "1,204", group = "a"),
        numberField("boxCoverage", "Box coverage", "sq ft", "16.0", group = "a"),
        countField("pieces", "Pieces per box", "4", "pcs", group = "b"),
        percentField("wastage", "Wastage", Rules.TILE_WASTAGE_PERCENT, group = "b"),
    )

    override fun compute(p: Params): CalcOutcome {
        val area = p.dec("area"); val cov = p.dec("boxCoverage"); val pcs = bd(p.count("pieces"))
        val exact = area over cov
        val boxes = tileBoxes(area, p.dec("wastage"), cov)
        val ordered = boxes * cov
        val tileArea = cov over pcs
        val needed = (area * p.dec("wastage").plusPercent() over tileArea).ceilWhole()
        val spare = boxes * pcs - needed
        return ok(
            CalcResult(
                primaryValue = Fmt.whole(boxes),
                primaryUnit = "boxes",
                caption = "${Fmt.sqft(ordered)} ordered (incl. ${Fmt.n(p.dec("wastage"))}% wastage)",
                lines = listOf(
                    line("Exact boxes needed", Fmt.n(exact)),
                    line("With ${Fmt.n(p.dec("wastage"))}% wastage", Fmt.boxes(boxes), true),
                    line("Spare tiles left", Fmt.count(spare, "tile", "tiles")),
                ),
                breakdown = listOf(
                    "Exact = ${Fmt.n(area)} ÷ ${Fmt.n(cov)} = ${Fmt.n(exact, 4)}",
                    "Boxes = ⌈${Fmt.n(area)} × ${Fmt.n(p.dec("wastage").plusPercent(), 4)} ÷ ${Fmt.n(cov)}⌉ = ${Fmt.whole(boxes)}",
                ),
                quantity = boxes,
            ),
        )
    }
}

/** Screen 162 — adhesive & grout. Matches the design: 35 bags (₹16,800) and 12 kg epoxy grout (₹6,600). Spacers 7 packs (design 6). */
internal object TileAdhesiveCalculator : BaseCalculator(
    key = "tile_adhesive",
    title = "Adhesive & grout",
    screen = "162_tile_adhesive_grout",
    category = CalculatorCategory.TILES,
    description = "Polymer adhesive bags, epoxy grout and spacers",
    formula = "Bags = Area / 35 sq ft (6 mm notch)",
    resultUnit = "bags",
) {
    override val fields = listOf(
        numberField("area", "Tiling area", "sq ft", "1,204", group = "a"),
        choiceField("notch", "Trowel notch", notchOptions, "6", "mm", group = "a"),
        tileField(TileSize.T600X600),
        numberField("joint", "Joint width", "mm", "2", max = bd(15), group = "j"),
        numberField("depth", "Tile thickness", "mm", "10", max = bd(30), group = "j"),
        moneyField("adhesiveRate", "Adhesive rate", "₹/20 kg bag", "480", group = "r"),
        moneyField("groutRate", "Grout rate", "₹/kg", "550", group = "r"),
    )

    override fun compute(p: Params): CalcOutcome {
        val area = p.dec("area"); val tile = TileSize.valueOf(p.choice("tile")); val notch = bd(p.choice("notch"))
        val bags = TileSetting.adhesiveBags(area, notch)
        val grout = TileSetting.groutKg(area, tile, p.dec("joint"), p.dec("depth"))
        val tiles = (area over tile.tileSqFt).ceilWhole()
        val packs = (tiles * bd(TileSetting.SPACERS_PER_TILE) over TileSetting.SPACERS_PER_PACK).ceilWhole()
        val adhesiveCost = p.money("adhesiveRate")?.let { cost(it, bags) }
        val groutCost = p.money("groutRate")?.let { cost(it, grout) }
        return ok(
            CalcResult(
                primaryValue = Fmt.whole(bags),
                primaryUnit = "bags",
                caption = "20 kg polymer adhesive + ${Fmt.kg(grout, 0)} grout",
                lines = listOfNotNull(
                    adhesiveCost?.let { line("Adhesive (@ ${Fmt.rupees(p.money("adhesiveRate")!!)}/bag)", Fmt.rupees(it)) },
                    line("Epoxy grout (${Fmt.kg(grout, 0)})", groutCost?.let(Fmt::rupees) ?: Fmt.kg(grout, 0)),
                    line("${Fmt.n(p.dec("joint"))} mm tile spacers", "${Fmt.whole(packs)} packs"),
                ),
                breakdown = listOf(
                    "Coverage = 35 × 6 ÷ ${Fmt.whole(notch)} = ${Fmt.n(TileSetting.BAG_COVERAGE_AT_6MM * bd(6) over notch)} sq ft/bag",
                    "Bags = ⌈${Fmt.n(area)} ÷ ${Fmt.n(TileSetting.BAG_COVERAGE_AT_6MM * bd(6) over notch)}⌉ = ${Fmt.whole(bags)}",
                    "Grout = ${Fmt.n(Units.sqftToSqm(area))} m² × ${Fmt.n(TileSetting.groutKgPerSqm(tile, p.dec("joint"), p.dec("depth")), 4)} kg/m² → ${Fmt.kg(grout, 0)}",
                    "Spacers = ${Fmt.whole(tiles)} tiles × 4 ÷ 200 → ${Fmt.whole(packs)} packs",
                ),
                cost = listOfNotNull(adhesiveCost, groutCost).takeIf { it.isNotEmpty() }?.let { sumMoney(it) },
                quantity = bags,
            ),
        )
    }
}

/**
 * Screen 163 — granite/marble counter: Area = (L × D + L × backsplash) × (1 + wastage), billed in whole sq ft.
 * Edge moulding = front edge length. Defaults reproduce the design's 32.6 → 36 sq ft and 14.5 RFT.
 * Rates ₹380/sq ft and ₹185/RFT edge (design total ₹16,400 ≈ ₹16,363).
 */
internal object GraniteMarbleCalculator : BaseCalculator(
    key = "granite_marble",
    title = "Granite & marble",
    screen = "163_granite_marble",
    category = CalculatorCategory.TILES,
    description = "Kitchen counter slab, backsplash and edge moulding",
    formula = "Area = L × W + Skirting",
    resultUnit = "sq ft",
) {
    override val fields = listOf(
        lengthField("length", "Counter length", "14.5", group = "a"),
        lengthField("depth", "Depth", "2.25", group = "a"),
        numberField("backsplash", "Backsplash height", "inch", "0", positive = false, required = false, max = bd(48), group = "b"),
        percentField("wastage", "Cutting wastage", Rules.TILE_WASTAGE_PERCENT, group = "b"),
        moneyField("rate", "Stone rate", "₹/sq ft", "380", group = "r"),
        moneyField("edgeRate", "Edge moulding", "₹/RFT", "185", group = "r"),
    )

    override fun compute(p: Params): CalcOutcome {
        val l = p.dec("length"); val d = p.dec("depth")
        val counter = l * d
        val splash = l * p.decOr("backsplash", ZERO) over TWELVE
        val billed = ((counter + splash) * p.dec("wastage").plusPercent()).ceilWhole()
        val stone = p.money("rate")?.let { cost(it, billed) }
        val edge = p.money("edgeRate")?.let { cost(it, l) }
        val total = if (stone == null && edge == null) null else sumMoney(listOf(stone, edge))
        return ok(
            CalcResult(
                primaryValue = Fmt.whole(billed),
                primaryUnit = "sq ft",
                caption = "Counter + backsplash incl. ${Fmt.n(p.dec("wastage"))}% cutting",
                lines = listOfNotNull(
                    line("Counter slab", Fmt.sqft(counter, 1)),
                    if (splash.signum() > 0) line("Backsplash", Fmt.sqft(splash, 1)) else null,
                    line("Edge moulding", "${Fmt.n(l)} RFT"),
                    total?.let { line("Granite + polish est.", Fmt.rupees(it), true) },
                ),
                breakdown = listOf(
                    "Counter = ${Fmt.n(l)} × ${Fmt.n(d)} = ${Fmt.sqft(counter, 3)}",
                    "Billed = ⌈(${Fmt.n(counter, 3)} + ${Fmt.n(splash)}) × ${Fmt.n(p.dec("wastage").plusPercent(), 4)}⌉ = ${Fmt.sqft(billed)}",
                ),
                cost = total,
                quantity = billed,
            ),
        )
    }
}

/**
 * Screen 164 — laminate/SPC flooring. Boxes = ⌈area × (1 + wastage) ÷ box coverage⌉ (24 sq ft/box). Underlay =
 * area with wastage rounded up to 10 sq ft. Cost = area with wastage (whole sq ft) × installed rate. Matches the
 * design: 168 sq ft, 8 boxes, 190 sq ft underlay, ₹21,275.
 */
internal object LaminateFloorCalculator : BaseCalculator(
    key = "laminate_floor",
    title = "Wooden / SPC floor",
    screen = "164_wooden_laminate_floor",
    category = CalculatorCategory.TILES,
    description = "Laminate plank boxes and underlay for a room",
    formula = "Boxes = Area / 24 sq ft",
    resultUnit = "sq ft",
) {
    override val fields = listOf(
        lengthField("length", "Length", "14.0", group = "plan"),
        lengthField("width", "Width", "12.0", group = "plan"),
        numberField("boxCoverage", "Box coverage", "sq ft", "24", group = "b"),
        percentField("wastage", "Wastage", Rules.TILE_WASTAGE_PERCENT, group = "b"),
        moneyField("rate", "Installed rate", "₹/sq ft", "115"),
    )

    override fun compute(p: Params): CalcOutcome {
        val l = p.dec("length"); val w = p.dec("width")
        val area = l * w
        val withWaste = area * p.dec("wastage").plusPercent()
        val boxes = tileBoxes(area, p.dec("wastage"), p.dec("boxCoverage"))
        val underlay = ceilToMultiple(withWaste, bd(10))
        val rate = p.money("rate")
        val amount = rate?.let { cost(it, withWaste.ceilWhole()) }
        return ok(
            CalcResult(
                primaryValue = Fmt.whole(boxes),
                primaryUnit = "boxes",
                caption = "${Fmt.sqft(area)} + 2 mm IXPE underlayment",
                lines = listOfNotNull(
                    line("Laminate planks", Fmt.boxes(boxes)),
                    line("Foam underlay roll", Fmt.sqft(underlay)),
                    amount?.let { line("Est. cost (${Fmt.ratePer(rate, "sq ft")})", Fmt.rupees(it), true) },
                ),
                breakdown = listOf(
                    "Area = ${Fmt.n(l)} × ${Fmt.n(w)} = ${Fmt.sqft(area)}",
                    "Boxes = ⌈${Fmt.n(withWaste)} ÷ ${Fmt.n(p.dec("boxCoverage"))}⌉ = ${Fmt.whole(boxes)}",
                ),
                cost = amount,
                quantity = area,
            ),
        )
    }
}

/**
 * Screen 165 — interlocking pavers: Blocks = Area × 3.25 per sq ft (≈ 35 zig-zag blocks per m²) × (1 + wastage).
 * Bedding sand = area × bed thickness (2 in). Sand ₹68/CFT and labour ₹15/sq ft match the design.
 * Design discrepancy: the design shows 910 blocks "5% wastage"; 280 × 3.25 = 910 is before wastage, with 5% it is 956.
 * Block thickness (60/80/100 mm) doesn't change the block count per sq ft or the sand bed; it is recorded for the order
 * (caption and result line) only, and labelled so.
 */
internal object PaverBlockCalculator : BaseCalculator(
    key = "paver_block",
    title = "Parking pavers",
    screen = "165_parking_paver_blocks",
    category = CalculatorCategory.TILES,
    description = "Interlocking paver blocks, sand bed and laying labour",
    formula = "Blocks = Area × 3.25",
    resultUnit = "sq ft",
) {
    private val BLOCKS_PER_SQFT = bd("3.25")

    override val fields = listOf(
        numberField("area", "Parking area", "sq ft", "280", group = "a"),
        choiceField("thickness", "Thickness (order note)", options("60" to "60 mm", "80" to "80 mm", "100" to "100 mm"), "60", "mm", group = "a"),
        percentField("wastage", "Wastage", Rules.BRICK_WASTAGE_PERCENT, group = "b"),
        numberField("sandBed", "Sand bed", "inch", "2", max = bd(6), group = "b"),
        moneyField("blockRate", "Block rate", "₹/pc", "18", group = "r"),
        moneyField("sandRate", "Sand rate", "₹/CFT", "68", group = "r"),
        moneyField("labourRate", "Laying labour", "₹/sq ft", "15"),
    )

    override fun compute(p: Params): CalcOutcome {
        val area = p.dec("area")
        val blocks = (area * BLOCKS_PER_SQFT * p.dec("wastage").plusPercent()).ceilWhole()
        val sand = (area * p.dec("sandBed") over TWELVE).ceilWhole()
        val blockCost = p.money("blockRate")?.let { cost(it, blocks) }
        val sandCost = p.money("sandRate")?.let { cost(it, sand) }
        val labour = p.money("labourRate")?.let { cost(it, area) }
        val total = if (blockCost == null && sandCost == null && labour == null) null else sumMoney(listOf(blockCost, sandCost, labour))
        return ok(
            CalcResult(
                primaryValue = Fmt.whole(blocks),
                primaryUnit = "blocks",
                caption = "${Fmt.n(p.dec("wastage"))}% wastage • ${Fmt.n(p.dec("sandBed"))}-inch river sand bed • ${p.choice("thickness")} mm blocks",
                lines = listOfNotNull(
                    line("Block thickness (for the order)", "${p.choice("thickness")} mm"),
                    blockCost?.let { line("Paver blocks (@ ${Fmt.rupees(p.money("blockRate")!!)}/pc)", Fmt.rupees(it)) },
                    line("Bedding sand (${Fmt.cft(sand, 0)})", sandCost?.let(Fmt::rupees) ?: Fmt.cft(sand, 0)),
                    labour?.let { line("Laying labour", Fmt.rupees(it)) },
                    total?.let { line("Total", Fmt.rupees(it), true) },
                ),
                breakdown = listOf(
                    "Blocks = ${Fmt.n(area)} × 3.25 × ${Fmt.n(p.dec("wastage").plusPercent(), 4)} → ${Fmt.whole(blocks)}",
                    "Sand = ${Fmt.n(area)} × ${Fmt.n(p.dec("sandBed"))}/12 → ${Fmt.cft(sand, 0)}",
                ),
                cost = total,
                quantity = area,
            ),
        )
    }
}

/**
 * Screen 166 — staircase granite. Tread slab = tread + nosing allowance (2 in); risers = riser height; landing =
 * landing length × width. Bullnose = steps × width. Skirting = sides × steps × √(R² + T²) (along the flight).
 * Matches the design's 112 sq ft, 63 sq ft treads, 37 sq ft risers (36.75) and 63 RFT bullnose.
 * Design discrepancy: skirting 42 RFT on the design; along both sides of the flight it is 37 RFT.
 */
internal object StaircaseGraniteCalculator : BaseCalculator(
    key = "staircase_granite",
    title = "Staircase granite",
    screen = "166_staircase_granite",
    category = CalculatorCategory.TILES,
    description = "Granite for treads, risers, landing, bullnose and skirting",
    formula = "Tread + Riser + Landing",
    resultUnit = "sq ft",
) {
    override val fields = listOf(
        countField("steps", "Steps", "18", group = "a"),
        lengthField("width", "Width", "3.5", group = "a"),
        numberField("tread", "Tread", "inch", "10", max = bd(24), group = "b"),
        numberField("riser", "Riser", "inch", "7", max = bd(12), group = "b"),
        numberField("nosing", "Nosing allowance", "inch", "2", positive = false, max = bd(6), group = "c"),
        lengthField("landing", "Landing length", "3.5", positive = false, required = false, group = "c"),
        countField("skirtingSides", "Skirting sides", "2", positive = false, max = 2),
        moneyField("rate", "Granite rate", "₹/sq ft", "280", group = "r"),
        moneyField("bullnoseRate", "Bullnose polish", "₹/RFT", "80", group = "r"),
        moneyField("skirtingRate", "Skirting rate", "₹/RFT", "60"),
    )

    override fun compute(p: Params): CalcOutcome {
        val n = bd(p.count("steps")); val w = p.dec("width"); val t = p.dec("tread"); val r = p.dec("riser")
        val treads = n * w * (t + p.dec("nosing")) over TWELVE
        val risers = n * w * r over TWELVE
        val landing = p.decOr("landing", ZERO) * w
        val total = treads + risers + landing
        val bullnose = n * w
        val skirting = (bd(p.count("skirtingSides")) * n * BigMath.hypot(r, t) over TWELVE).ceilWhole()
        val granite = p.money("rate")?.let { cost(it, total) }
        val nose = p.money("bullnoseRate")?.let { cost(it, bullnose) }
        val skirt = p.money("skirtingRate")?.let { cost(it, skirting) }
        val amount = if (granite == null && nose == null && skirt == null) null else sumMoney(listOf(granite, nose, skirt))
        return ok(
            CalcResult(
                primaryValue = Fmt.whole(total),
                primaryUnit = "sq ft",
                caption = "${Fmt.sqft(treads, 0)} treads + ${Fmt.sqft(risers, 0)} risers",
                lines = listOfNotNull(
                    if (landing.signum() > 0) line("Landing", Fmt.sqft(landing)) else null,
                    line("Bullnose polishing", "${Fmt.n(bullnose)} RFT"),
                    line("Skirting", "${Fmt.whole(skirting)} RFT"),
                    amount?.let { line("Est. material & polish", Fmt.rupees(it), true) },
                ),
                breakdown = listOf(
                    "Treads = ${Fmt.whole(n)} × ${Fmt.n(w)} × (${Fmt.n(t)} + ${Fmt.n(p.dec("nosing"))})/12 = ${Fmt.sqft(treads)}",
                    "Risers = ${Fmt.whole(n)} × ${Fmt.n(w)} × ${Fmt.n(r)}/12 = ${Fmt.sqft(risers)}",
                    "Landing = ${Fmt.n(p.decOr("landing", ZERO))} × ${Fmt.n(w)} = ${Fmt.sqft(landing)}",
                    "Skirting = ${p.count("skirtingSides")} × ${Fmt.whole(n)} × √(${Fmt.n(r)}² + ${Fmt.n(t)}²)/12 → ${Fmt.whole(skirting)} RFT",
                ),
                cost = amount,
                quantity = total,
            ),
        )
    }
}

/**
 * Screen 168 — tiling budget: tiles (boxes × box coverage × rate) + adhesive & grout (screen 162 rules) + labour on
 * net area. Adhesive & grout ₹23,400 matches the design. Design discrepancies: tiles ₹64,200 and labour ₹30,850 don't
 * follow from its own rates; 83 boxes × 16 × ₹48 = ₹63,744 and 1,204 × ₹28 = ₹33,712.
 */
internal object TileCostCalculator : BaseCalculator(
    key = "tile_cost",
    title = "Tiling cost breakdown",
    screen = "168_tile_cost_breakdown",
    category = CalculatorCategory.TILES,
    description = "Total tiling budget: tiles, adhesive, grout and labour",
    formula = "Total = Tiles + Adhesive + Grout + Area × labour rate",
    resultUnit = "sq ft",
) {
    override val fields = listOf(
        numberField("area", "Tiling area", "sq ft", "1,204", group = "a"),
        percentField("wastage", "Wastage", Rules.TILE_WASTAGE_PERCENT, group = "a"),
        tileField(TileSize.T600X600, "t"),
        choiceField("notch", "Trowel notch", notchOptions, "6", "mm", group = "t"),
        numberField("joint", "Joint width", "mm", "2", max = bd(15), group = "j"),
        numberField("depth", "Tile thickness", "mm", "10", max = bd(30), group = "j"),
        moneyField("tileRate", "Tile rate", "₹/sq ft", "48", group = "r1"),
        moneyField("labourRate", "Labour rate", "₹/sq ft", "28", group = "r1"),
        moneyField("adhesiveRate", "Adhesive rate", "₹/20 kg bag", "480", group = "r2"),
        moneyField("groutRate", "Grout rate", "₹/kg", "550", group = "r2"),
    )

    override fun compute(p: Params): CalcOutcome {
        val area = p.dec("area"); val tile = TileSize.valueOf(p.choice("tile"))
        val boxes = tileBoxes(area, p.dec("wastage"), tile.boxSqFt)
        val bags = TileSetting.adhesiveBags(area, bd(p.choice("notch")))
        val grout = TileSetting.groutKg(area, tile, p.dec("joint"), p.dec("depth"))
        val tiles = cost(p.money("tileRate") ?: Money.ZERO, boxes * tile.boxSqFt)
        val setting = cost(p.money("adhesiveRate") ?: Money.ZERO, bags) + cost(p.money("groutRate") ?: Money.ZERO, grout)
        val labour = cost(p.money("labourRate") ?: Money.ZERO, area)
        val total = tiles + setting + labour
        return ok(
            CalcResult(
                primaryValue = Fmt.rupees(total),
                primaryUnit = "Total tiling budget",
                caption = "${Fmt.sqft(area)} • ${Fmt.boxes(boxes)}",
                lines = listOf(
                    line("Tiles (${Fmt.boxes(boxes)})", Fmt.rupees(tiles)),
                    line("Adhesive & epoxy grout (${Fmt.bags(bags)} + ${Fmt.kg(grout, 0)})", Fmt.rupees(setting)),
                    line("Tile laying labour (${Fmt.ratePer(p.money("labourRate") ?: Money.ZERO, "sq ft")})", Fmt.rupees(labour)),
                ),
                breakdown = listOf(
                    "Tiles = ${Fmt.whole(boxes)} × ${Fmt.n(tile.boxSqFt)} sq ft × ${Fmt.rupees(p.money("tileRate") ?: Money.ZERO)} = ${Fmt.rupees(tiles)}",
                    "Setting = ${Fmt.bags(bags)} + ${Fmt.kg(grout, 0)} grout = ${Fmt.rupees(setting)}",
                    "Labour = ${Fmt.n(area)} × ${Fmt.rupees(p.money("labourRate") ?: Money.ZERO)} = ${Fmt.rupees(labour)}",
                ),
                cost = total,
                quantity = area,
            ),
        )
    }
}

/** Public, read-only view of a standard tile size preset (screens 169, 170). */
data class TileSizeInfo(
    val key: String, val label: String, val lengthMm: Int, val widthMm: Int,
    val piecesPerBox: Int, val tileSqFt: BigDecimal, val boxSqFt: BigDecimal,
)

/** Public, read-only view of a laying pattern and its wastage allowance (screens 160, 170). */
data class TilePatternInfo(val key: String, val label: String, val wastagePercent: BigDecimal)

/** Standard tile presets and laying patterns used by the tile calculators, for reference screens and previews. */
object TileReference {
    val sizes: List<TileSizeInfo> = TileSize.entries.map {
        TileSizeInfo(it.name, it.label, it.lengthMm.toInt(), it.widthMm.toInt(), it.piecesPerBox, it.tileSqFt, it.boxSqFt)
    }
    val patterns: List<TilePatternInfo> = TilePattern.entries.map { TilePatternInfo(it.name, it.label, it.wastage) }
}

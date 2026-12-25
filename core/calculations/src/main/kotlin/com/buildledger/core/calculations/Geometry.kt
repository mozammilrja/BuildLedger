package com.buildledger.core.calculations

import java.math.BigDecimal

/**
 * Screen 144 — staircase geometry. Risers = ⌈floor height ÷ target riser⌉, exact riser = height ÷ risers,
 * treads = risers − 1 (single straight flight), run = treads × tread, pitch = atan(riser ÷ tread).
 * Checks (NBC 2016 Part 3 / IS 456 site practice): residential riser ≤ 190 mm (7.5 in), tread ≥ 250 mm (10 in),
 * comfort rule 2R + T between 600 and 650 mm.
 * Design deviation: the design's "Headroom 7'4\" OK" needs the stair layout (flight above, slab thickness) and is
 * replaced by the 2R + T comfort check. All other design figures (18 risers, 7.00 in, 17 treads, 14'2", 35.0°) match.
 */
internal object StaircaseGeometryCalculator : BaseCalculator(
    key = "staircase_geometry",
    title = "Staircase geometry",
    screen = "144_staircase_geometry",
    category = CalculatorCategory.GEOMETRY,
    description = "Risers, treads, run and pitch for a floor height",
    formula = "Risers = Floor ht / riser",
    resultUnit = "risers",
) {
    override val fields = listOf(
        lengthField("height", "Floor height", "10.5"),
        numberField("riser", "Target riser", "in", "7.0", max = bd(12), group = "rt"),
        numberField("tread", "Tread", "in", "10", max = bd(24), group = "rt"),
    )

    override fun compute(p: Params): CalcOutcome {
        val heightIn = p.dec("height") * TWELVE
        val tread = p.dec("tread")
        val risers = (heightIn over p.dec("riser")).ceilWhole()
        val riser = heightIn over risers
        val treads = risers - ONE
        val runFt = treads * tread over TWELVE
        val pitch = BigMath.toDegrees(BigMath.atan(riser over tread))
        val mm = Units.MM_PER_INCH
        val comfort = (bd(2) * riser + tread) * mm
        val warnings = buildList {
            if (riser * mm > bd(190)) add("Riser ${Fmt.n(riser * mm, 0)} mm is above the 190 mm residential limit. Add a step.")
            if (tread * mm < bd(250)) add("Tread ${Fmt.n(tread * mm, 0)} mm is below the 250 mm minimum.")
            if (comfort < bd(600) || comfort > bd(650)) add("2R + T is ${Fmt.n(comfort, 0)} mm; 600–650 mm is comfortable.")
        }
        return ok(
            CalcResult(
                primaryValue = Fmt.whole(risers),
                primaryUnit = "risers",
                caption = "${Fmt.whole(treads)} treads @ ${Fmt.n(tread)}\" • run = ${Fmt.feetInches(runFt)}",
                lines = listOf(
                    line("Exact riser height", "${Fmt.fixed(riser, 2)} in (${Fmt.n(riser * mm, 0)} mm)"),
                    line("Total going (run)", Fmt.feetInches(runFt)),
                    line("Pitch angle", "${Fmt.fixed(pitch, 1)}°"),
                    line("2R + T", "${Fmt.n(comfort, 0)} mm ${if (comfort >= bd(600) && comfort <= bd(650)) "OK" else "check"}"),
                ),
                breakdown = listOf(
                    "Risers = ⌈${Fmt.n(heightIn)} in ÷ ${Fmt.n(p.dec("riser"))}⌉ = ${Fmt.whole(risers)}",
                    "Exact riser = ${Fmt.n(heightIn)} ÷ ${Fmt.whole(risers)} = ${Fmt.n(riser, 3)} in",
                    "Run = ${Fmt.whole(treads)} × ${Fmt.n(tread)} in = ${Fmt.n(treads * tread)} in",
                    "Pitch = atan(${Fmt.n(riser, 3)} ÷ ${Fmt.n(tread)}) = ${Fmt.n(pitch, 2)}°",
                ),
                warnings = warnings,
                quantity = risers,
            ),
        )
    }
}

/**
 * Screen 145 — carpet vs built-up (RERA). Built-up = carpet ÷ (1 − wall share), where wall share is the % of built-up
 * area taken by walls; super built-up = built-up × (1 + loading).
 * Design discrepancy: the design shows 1,239 / 199 / 1,487; 1,040 ÷ 0.84 = 1,238.1 → 1,238 / 198 / 1,486.
 */
internal object CarpetBuiltUpCalculator : BaseCalculator(
    key = "carpet_builtup",
    title = "Carpet vs built-up",
    screen = "145_carpet_built_up_area",
    category = CalculatorCategory.GEOMETRY,
    description = "RERA carpet, built-up and super built-up areas",
    formula = "Built-up = Carpet + Walls",
    resultUnit = "sq ft",
) {
    override val fields = listOf(
        numberField("carpet", "Carpet area", "sq ft", "1,040", group = "a"),
        percentField("walls", "Wall area", "16", max = 60, help = "Share of built-up area taken by walls", group = "a"),
        percentField("loading", "Super built-up loading", "20", max = 100),
    )

    override fun compute(p: Params): CalcOutcome {
        val carpet = p.dec("carpet")
        val builtUp = carpet over (ONE - (p.dec("walls") over HUNDRED))
        val walls = builtUp - carpet
        val superBuiltUp = builtUp * p.dec("loading").plusPercent()
        return ok(
            CalcResult(
                primaryValue = Fmt.whole(builtUp),
                primaryUnit = "sq ft",
                caption = "Built-up area (${Fmt.sqft(walls, 0)} walls)",
                lines = listOf(
                    line("RERA carpet area", Fmt.sqft(carpet)),
                    line("Internal/ext walls", Fmt.sqft(walls, 0)),
                    line("Super built-up (+${Fmt.n(p.dec("loading"))}%)", Fmt.sqft(superBuiltUp, 0), true),
                ),
                breakdown = listOf(
                    "Built-up = ${Fmt.n(carpet)} ÷ (1 − ${Fmt.n(p.dec("walls"))}%) = ${Fmt.sqft(builtUp)}",
                    "Super built-up = ${Fmt.n(builtUp)} × ${Fmt.n(p.dec("loading").plusPercent(), 4)} = ${Fmt.sqft(superBuiltUp)}",
                ),
                quantity = builtUp,
            ),
        )
    }
}

/**
 * Screen 147 — quick dimension sheet. Up to [LINES] lines of L × B (area) or L × B × D (volume) × count.
 * A line is used when its length or breadth is entered; count defaults to 1.
 * Defaults reproduce the design: 42 × 10 + 29.5 × 10 = 715 sq ft.
 */
internal object DimensionSheetCalculator : BaseCalculator(
    key = "dimension_sheet",
    title = "Quick dimension pad",
    screen = "147_quick_dimension_sheet",
    category = CalculatorCategory.GEOMETRY,
    description = "Rapid site measurement lines totalled as area or volume",
    formula = "Total = Σ (L × B [× D] × count)",
    resultUnit = "sq ft",
) {
    const val LINES = 6
    private val defaults = mapOf(1 to ("42.0" to "10.0"), 2 to ("29.5" to "10.0"))

    override val fields = buildList {
        add(choiceField("mode", "Measure", options("area" to "Area (L × B)", "volume" to "Volume (L × B × D)"), "area"))
        for (i in 1..LINES) {
            add(lengthField("l$i", "Line $i length", defaults[i]?.first, required = false, group = "line$i"))
            add(lengthField("b$i", "Line $i height or width", defaults[i]?.second, required = false, group = "line$i"))
            add(lengthField("d$i", "Line $i depth", null, required = false, group = "line$i"))
            add(countField("n$i", "Line $i count", null, required = false, group = "line$i"))
        }
    }

    override fun compute(p: Params): CalcOutcome {
        val volume = p.choice("mode") == "volume"
        val unit = if (volume) "cu ft" else "sq ft"
        val errors = LinkedHashMap<String, String>()
        val rows = mutableListOf<Pair<String, BigDecimal>>()
        for (i in 1..LINES) {
            val l = p.decOrNull("l$i"); val b = p.decOrNull("b$i"); val d = p.decOrNull("d$i")
            if (l == null && b == null) continue
            if (l == null) { errors["l$i"] = "Enter line $i length"; continue }
            if (b == null) { errors["b$i"] = "Enter line $i height or width"; continue }
            if (volume && d == null) { errors["d$i"] = "Enter line $i depth"; continue }
            val n = bd(p.countOrNull("n$i") ?: 1)
            val qty = l * b * (if (volume) d!! else ONE) * n
            val dims = listOfNotNull(Fmt.n(l), Fmt.n(b), if (volume) Fmt.n(d!!) else null).joinToString(" × ")
            rows += "Line $i: $dims${if (n.compareTo(ONE) != 0) " × ${Fmt.whole(n)}" else ""}" to qty
        }
        if (errors.isNotEmpty()) return CalcOutcome.Invalid(errors)
        if (rows.isEmpty()) return invalid("_", "Enter at least one line with length and height")
        val total = rows.fold(ZERO) { acc, r -> acc + r.second }
        return ok(
            CalcResult(
                primaryValue = Fmt.n(total),
                primaryUnit = unit,
                caption = "Subtotal of ${rows.size} ${if (rows.size == 1) "line" else "lines"}",
                lines = rows.map { line(it.first.substringBefore(":"), "${Fmt.n(it.second)} $unit") },
                breakdown = rows.map { "${it.first} = ${Fmt.n(it.second)} $unit" },
                quantity = total,
                quantityUnit = unit,
            ),
        )
    }
}

/**
 * Screen 150 — bill vs measurement. Difference = claimed − measured; % of measured; flagged when beyond tolerance.
 * Matches the design: 141 sq ft, ₹1,91,750 vs ₹1,82,585, overcharge ₹9,165.
 */
internal object DiscrepancyCheckCalculator : BaseCalculator(
    key = "discrepancy_check",
    title = "Bill vs measurement",
    screen = "150_measurement_discrepancy_check",
    category = CalculatorCategory.GEOMETRY,
    description = "Compare a contractor's claimed quantity with the site measurement",
    formula = "Difference = Claimed − Measured; flag if > tolerance %",
    resultUnit = "sq ft",
) {
    override val fields = listOf(
        numberField("claimed", "Contractor claimed", "", "2,950", group = "q"),
        numberField("measured", "Site verified", "", "2,809", group = "q"),
        choiceField("unit", "Unit", options("sq ft" to "sq ft", "cu ft" to "cu ft", "RFT" to "RFT", "kg" to "kg", "nos" to "nos"), "sq ft", group = "u"),
        moneyField("rate", "Rate", "₹/unit", "65", group = "u"),
        percentField("tolerance", "Tolerance", "2", max = 50),
    )

    override fun compute(p: Params): CalcOutcome {
        val claimed = p.dec("claimed"); val measured = p.dec("measured"); val unit = p.choice("unit")
        val diff = claimed - measured
        val pct = diff.abs() * HUNDRED over measured
        val beyond = pct > p.dec("tolerance")
        val rate = p.money("rate")
        val claimedAmt = rate?.let { cost(it, claimed) }
        val measuredAmt = rate?.let { cost(it, measured) }
        val gap = if (claimedAmt != null && measuredAmt != null) claimedAmt - measuredAmt else null
        val direction = when (diff.signum()) { 1 -> "Over-claimed"; -1 -> "Under-claimed"; else -> "Matches" }
        val status = if (beyond) "Mismatch" else "Within tolerance"
        val q = { v: BigDecimal -> "${Fmt.n(v)} $unit" }
        return ok(
            CalcResult(
                primaryValue = Fmt.n(diff.abs()),
                primaryUnit = unit,
                caption = "$direction by ${Fmt.n(pct)}% (tolerance ${Fmt.n(p.dec("tolerance"))}%)",
                lines = listOfNotNull(
                    line("Contractor claimed", q(claimed) + (claimedAmt?.let { " (${Fmt.rupees(it)})" } ?: "")),
                    line("Site verified", q(measured) + (measuredAmt?.let { " (${Fmt.rupees(it)})" } ?: "")),
                    gap?.let { line(if (it.isNegative) "Under-billed amount" else "Potential overcharge", Fmt.rupees(it.abs()), true) },
                    line("Status", status),
                ),
                breakdown = listOfNotNull(
                    "Difference = ${Fmt.n(claimed)} − ${Fmt.n(measured)} = ${Fmt.n(diff)} $unit",
                    "Variation = ${Fmt.n(diff.abs())} ÷ ${Fmt.n(measured)} = ${Fmt.n(pct)}%",
                    gap?.let { "Amount = ${Fmt.n(diff.abs())} × ${Fmt.rupees(rate!!)} = ${Fmt.rupees(it.abs())}" },
                ),
                warnings = if (beyond) listOf("${q(diff.abs())} billing discrepancy is beyond the ${Fmt.n(p.dec("tolerance"))}% tolerance.") else emptyList(),
                cost = gap?.takeIf { it.isPositive },
                quantity = diff,
                quantityUnit = unit,
            ),
        )
    }
}

/** Screen 153 — room dimensions: floor area, perimeter, wall area and volume from L × W × H. */
internal object RoomDimensionsCalculator : BaseCalculator(
    key = "room_dimensions",
    title = "Room dimensions",
    screen = "153_pick_room_dimensions",
    category = CalculatorCategory.GEOMETRY,
    description = "Floor area, perimeter, wall area and volume of a room",
    formula = "Floor = L × W; Walls = 2(L + W) × H − openings",
    resultUnit = "sq ft",
) {
    override val fields = listOf(
        lengthField("length", "Length", "22'0\"", group = "plan"),
        lengthField("width", "Width", "16'0\"", group = "plan"),
        lengthField("height", "Height", "10'0\"", group = "h"),
        numberField("openings", "Openings", "sq ft", null, positive = false, required = false, group = "h"),
    )

    override fun compute(p: Params): CalcOutcome {
        val l = p.dec("length"); val w = p.dec("width"); val h = p.dec("height")
        val floor = l * w
        val perimeter = bd(2) * (l + w)
        val gross = perimeter * h
        val openings = p.decOr("openings", ZERO)
        if (openings >= gross) return deductionsError(openings, gross)
        val walls = gross - openings
        val volume = floor * h
        return ok(
            CalcResult(
                primaryValue = Fmt.n(floor),
                primaryUnit = "sq ft",
                caption = "${Fmt.feetInches(l)} × ${Fmt.feetInches(w)} × ${Fmt.feetInches(h)}",
                lines = listOf(
                    line("Floor / ceiling area", Fmt.sqft(floor)),
                    line("Perimeter", "${Fmt.n(perimeter)} RFT"),
                    line("Wall area", Fmt.sqft(walls), true),
                    line("Room volume", Fmt.cuft(volume)),
                ),
                breakdown = listOf(
                    "Floor = ${Fmt.n(l)} × ${Fmt.n(w)} = ${Fmt.sqft(floor)}",
                    "Walls = 2 × (${Fmt.n(l)} + ${Fmt.n(w)}) × ${Fmt.n(h)} − ${Fmt.n(openings)} = ${Fmt.sqft(walls)}",
                ),
                quantity = floor,
            ),
        )
    }
}

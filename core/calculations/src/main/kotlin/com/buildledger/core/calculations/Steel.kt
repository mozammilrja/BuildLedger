package com.buildledger.core.calculations

import java.math.BigDecimal

/** One row of the IS 1786 TMT weight table (screen 128). */
data class SteelRow(val diameterMm: Int, val kgPerMetre: BigDecimal, val kgPer12mRod: BigDecimal)

/**
 * TMT bar weights: kg/m = D² / 162.2 (D in mm). Values are exact to DECIMAL64; round only for display.
 *
 * Design discrepancy (screen 128): the design's 12 m rod weights for 8 mm (4.74) and 12 mm (10.66) multiply the
 * already-rounded kg/m by 12; the exact values are 4.73 and 10.65 kg. All other rows match.
 */
object SteelWeights {
    val DIAMETERS_MM: List<Int> = listOf(6, 8, 10, 12, 16, 20, 25, 32)

    fun kgPerMetre(diameterMm: BigDecimal): BigDecimal = diameterMm * diameterMm over Rules.STEEL_DIVISOR
    fun kgPerMetre(diameterMm: Int): BigDecimal = kgPerMetre(bd(diameterMm))

    fun table(): List<SteelRow> = DIAMETERS_MM.map { d ->
        val perM = kgPerMetre(d)
        SteelRow(d, perM, perM * Rules.STANDARD_ROD_M)
    }
}

private val diameterOptions = SteelWeights.DIAMETERS_MM.map { Option(it.toString(), "$it mm") }
private fun diameterField(key: String, label: String, default: String, group: String = "") = choiceField(key, label, diameterOptions, default, "mm", group = group)

/**
 * Screen 125 — steel & BBS: W = (D² / 162.2) × L, total length = cut length × bars, 12 m rods = ⌈length ÷ 12⌉.
 * Design discrepancy: the design shows 751.4 m / 667.4 kg / ₹45,383; 38.5 ft × 64 = 2,464 ft = 751.03 m exactly,
 * which gives 666.76 kg and ₹45,339. Unit weight 0.888 kg/m and 63 rods match.
 */
internal object SteelBbsCalculator : BaseCalculator(
    key = "steel_bbs",
    title = "Steel & BBS",
    screen = "125_steel_bbs_calculator",
    category = CalculatorCategory.STEEL,
    description = "TMT bar weight from cut length and number of bars",
    formula = "W = (D² / 162.2) × L",
    resultUnit = "kg",
) {
    override val fields = listOf(
        diameterField("diameter", "Bar dia (D)", "12", "a"),
        lengthField("cutLength", "Cut length", "38.5", group = "a"),
        countField("bars", "No. of bars", "64", group = "b"),
        moneyField("rate", "Rate", "₹/kg", "68", group = "b"),
    )

    override fun compute(p: Params): CalcOutcome {
        val d = bd(p.choice("diameter"))
        val bars = bd(p.count("bars"))
        val totalM = Units.feetToMetres(p.dec("cutLength") * bars)
        val unit = SteelWeights.kgPerMetre(d)
        val kg = totalM * unit
        val rods = (totalM over Rules.STANDARD_ROD_M).ceilWhole()
        val rate = p.money("rate")
        val amount = rate?.let { cost(it, kg) }
        return ok(
            CalcResult(
                primaryValue = Fmt.n(kg, 1),
                primaryUnit = "kg",
                caption = "${Fmt.fixed(kg over 1000, 3)} MT • ${Fmt.n(totalM, 1)} m total length",
                lines = listOfNotNull(
                    line("Unit weight (${Fmt.whole(d)} mm)", "${Fmt.fixed(unit, 3)} kg/m"),
                    line("12 m rods needed", Fmt.count(rods, "rod", "rods")),
                    amount?.let { line("Material cost (${Fmt.ratePer(rate, "kg")})", Fmt.rupees(it), true) },
                ),
                breakdown = listOf(
                    "Unit weight = ${Fmt.whole(d)}² ÷ 162.2 = ${Fmt.n(unit, 4)} kg/m",
                    "Length = ${Fmt.n(p.dec("cutLength"))} ft × ${Fmt.whole(bars)} × 0.3048 = ${Fmt.n(totalM, 2)} m",
                    "Weight = ${Fmt.n(totalM, 2)} × ${Fmt.n(unit, 4)} = ${Fmt.kg(kg)}",
                    "Rods = ${Fmt.n(totalM, 2)} ÷ 12 → ${Fmt.whole(rods)}",
                ),
                cost = amount,
                quantity = kg,
            ),
        )
    }
}

/**
 * Screen 126 — stirrups & rings: L = 2(a + b) + 20d − 3 × 2d, where a, b = beam width/depth − 2 × cover,
 * 20d = two 10d hooks, 2d = bend deduction per 90° bend (3 bends). Rings = ⌊run ÷ spacing⌋ + 1.
 *
 * Design discrepancy: the design shows 0.86 m per ring / 457 m / 181 kg for a 9 × 12 in beam, 25 mm cover; the stated
 * formula gives 0.979 m per ring → 519.74 m → 205.08 kg. 531 rings and 0.395 kg/m match.
 */
internal object StirrupsCalculator : BaseCalculator(
    key = "stirrups",
    title = "Stirrups & rings",
    screen = "126_stirrups_rings_calculator",
    category = CalculatorCategory.STEEL,
    description = "Number, cut length and weight of beam stirrups",
    formula = "L = 2(a + b) + 20d − 3 × 2d",
    resultUnit = "kg",
) {
    override val fields = listOf(
        numberField("width", "Beam width", "inch", "9", max = bd(60), group = "s"),
        numberField("depth", "Beam depth", "inch", "12", max = bd(72), group = "s"),
        numberField("cover", "Cover", "mm", "25", max = bd(75), group = "c"),
        numberField("spacing", "Spacing", "inch", "6", max = bd(24), group = "c"),
        lengthField("run", "Beam run", "265", group = "d"),
        diameterField("diameter", "Bar dia", "8", "d"),
        moneyField("rate", "Rate", "₹/kg", "70"),
    )

    override fun compute(p: Params): CalcOutcome {
        val cover2 = p.dec("cover") * bd(2)
        val widthMm = p.dec("width") * Units.MM_PER_INCH
        val depthMm = p.dec("depth") * Units.MM_PER_INCH
        if (cover2 >= widthMm) return invalid("cover", "Cover is too large for a ${Fmt.n(p.dec("width"))} inch wide beam")
        if (cover2 >= depthMm) return invalid("cover", "Cover is too large for a ${Fmt.n(p.dec("depth"))} inch deep beam")
        val d = bd(p.choice("diameter"))
        val a = widthMm - cover2
        val b = depthMm - cover2
        val cutMm = bd(2) * (a + b) + bd(20) * d - bd(3) * Rules.BEND_DEDUCTION_90_D * d
        val cutM = cutMm over 1000
        val rings = (p.dec("run") * TWELVE over p.dec("spacing")).floorWhole() + ONE
        val totalM = rings * cutM
        val unit = SteelWeights.kgPerMetre(d)
        val kg = totalM * unit
        val rate = p.money("rate")
        val amount = rate?.let { cost(it, kg) }
        return ok(
            CalcResult(
                primaryValue = Fmt.whole(rings),
                primaryUnit = "rings",
                caption = "${Fmt.n(totalM, 0)} m of ${Fmt.whole(d)} mm bar • ${Fmt.kg(kg, 0)}",
                lines = listOfNotNull(
                    line("Cut length per ring", "${Fmt.fixed(cutM, 3)} m"),
                    line("${Fmt.whole(d)} mm unit weight", "${Fmt.fixed(unit, 3)} kg/m"),
                    line("Total weight", Fmt.kg(kg)),
                    amount?.let { line("Est. cost (${Fmt.ratePer(rate, "kg")})", Fmt.rupees(it), true) },
                ),
                breakdown = listOf(
                    "a = ${Fmt.n(widthMm, 1)} − ${Fmt.n(cover2)} = ${Fmt.n(a, 1)} mm; b = ${Fmt.n(depthMm, 1)} − ${Fmt.n(cover2)} = ${Fmt.n(b, 1)} mm",
                    "L = 2(${Fmt.n(a, 1)} + ${Fmt.n(b, 1)}) + 20 × ${Fmt.whole(d)} − 3 × 2 × ${Fmt.whole(d)} = ${Fmt.n(cutMm, 1)} mm",
                    "Rings = ⌊${Fmt.n(p.dec("run"))} × 12 ÷ ${Fmt.n(p.dec("spacing"))}⌋ + 1 = ${Fmt.whole(rings)}",
                    "Weight = ${Fmt.whole(rings)} × ${Fmt.n(cutM, 4)} m × ${Fmt.n(unit, 4)} = ${Fmt.kg(kg)}",
                ),
                cost = amount,
                quantity = kg,
            ),
        )
    }
}

/**
 * Screen 127 — two-way slab mesh. Main bars run across the short span, spaced along the long span; distribution bars
 * run across the long span. Bars = ⌊span ÷ spacing⌋ + 1; bar length = span × (1 + allowance) for cranks, hooks and
 * laps (10% default, site rule). Binding wire = 1% of steel weight (design value).
 *
 * Design deviation: the design takes only slab area (1,239 sq ft); bar counts need both spans, so length and width
 * are inputs (defaults 42 × 29.5 ft = 1,239 sq ft). Its 940 + 540 kg can't be derived from the stated formula; the
 * defaults give 518.3 + 333.4 kg.
 */
internal object SlabMeshCalculator : BaseCalculator(
    key = "slab_mesh",
    title = "Slab steel mesh",
    screen = "127_slab_steel_mesh_calculator",
    category = CalculatorCategory.STEEL,
    description = "Main and distribution bars for a slab with binding wire",
    formula = "Bars = (Span / Spacing) + 1",
    resultUnit = "kg",
) {
    override val fields = listOf(
        lengthField("length", "Slab length", "42.0", group = "plan"),
        lengthField("width", "Slab width", "29.5", group = "plan"),
        diameterField("mainDia", "Main bar", "10", "m"),
        numberField("mainSpacing", "Main spacing", "inch", "6", max = bd(24), group = "m"),
        diameterField("distDia", "Distribution bar", "8", "d"),
        numberField("distSpacing", "Distribution spacing", "inch", "6", max = bd(24), group = "d"),
        percentField("allowance", "Crank & lap allowance", "10", max = 50),
        moneyField("rate", "Rate", "₹/kg", null),
    )

    override fun compute(p: Params): CalcOutcome {
        val l = p.dec("length"); val w = p.dec("width")
        val short = l.min(w); val long = l.max(w)
        val allowance = p.dec("allowance").plusPercent()
        val mainDia = bd(p.choice("mainDia")); val distDia = bd(p.choice("distDia"))
        val mainCount = (long * TWELVE over p.dec("mainSpacing")).floorWhole() + ONE
        val distCount = (short * TWELVE over p.dec("distSpacing")).floorWhole() + ONE
        val mainM = Units.feetToMetres(mainCount * short * allowance)
        val distM = Units.feetToMetres(distCount * long * allowance)
        val mainKg = mainM * SteelWeights.kgPerMetre(mainDia)
        val distKg = distM * SteelWeights.kgPerMetre(distDia)
        val total = mainKg + distKg
        val wire = (total over 100).ceilWhole()
        val rate = p.money("rate")
        val amount = rate?.let { cost(it, total) }
        return ok(
            CalcResult(
                primaryValue = Fmt.n(total, 1),
                primaryUnit = "kg",
                caption = "${Fmt.fixed(total over 1000, 2)} MT • includes ${Fmt.n(p.dec("allowance"))}% crank & overlap",
                lines = listOfNotNull(
                    line("${Fmt.whole(mainDia)} mm main bars (${Fmt.whole(mainCount)} nos)", Fmt.kg(mainKg, 1)),
                    line("${Fmt.whole(distDia)} mm distribution (${Fmt.whole(distCount)} nos)", Fmt.kg(distKg, 1)),
                    line("Binding wire (1%)", Fmt.kg(wire, 0)),
                    amount?.let { line("Steel cost (${Fmt.ratePer(rate, "kg")})", Fmt.rupees(it), true) },
                ),
                breakdown = listOf(
                    "Main bars = ⌊${Fmt.n(long)} × 12 ÷ ${Fmt.n(p.dec("mainSpacing"))}⌋ + 1 = ${Fmt.whole(mainCount)} × ${Fmt.n(short * allowance)} ft",
                    "Distribution = ⌊${Fmt.n(short)} × 12 ÷ ${Fmt.n(p.dec("distSpacing"))}⌋ + 1 = ${Fmt.whole(distCount)} × ${Fmt.n(long * allowance)} ft",
                    "Main = ${Fmt.n(mainM)} m × ${Fmt.n(SteelWeights.kgPerMetre(mainDia), 4)} = ${Fmt.kg(mainKg)}",
                    "Distribution = ${Fmt.n(distM)} m × ${Fmt.n(SteelWeights.kgPerMetre(distDia), 4)} = ${Fmt.kg(distKg)}",
                ),
                cost = amount,
                quantity = total,
            ),
        )
    }
}

/** Screen 128 — steel weight reference: kg/m for a diameter, and the weight of N bars of a given length. */
internal object SteelWeightTableCalculator : BaseCalculator(
    key = "steel_weight_table",
    title = "Steel weight table",
    screen = "128_steel_weight_reference_table",
    category = CalculatorCategory.STEEL,
    description = "IS 1786 unit weight of TMT bars by diameter",
    formula = "W (kg/m) = D² / 162.2",
    resultUnit = "kg",
) {
    override val fields = listOf(
        diameterField("diameter", "Bar dia", "12"),
        numberField("length", "Bar length", "m", "12", group = "n"),
        countField("bars", "Bars", "1", group = "n"),
    )

    override fun compute(p: Params): CalcOutcome {
        val d = bd(p.choice("diameter"))
        val unit = SteelWeights.kgPerMetre(d)
        val kg = unit * p.dec("length") * bd(p.count("bars"))
        return ok(
            CalcResult(
                primaryValue = Fmt.fixed(unit, 3),
                primaryUnit = "kg/m",
                caption = "${Fmt.whole(d)} mm TMT • ${Fmt.whole(bd(p.count("bars")))} × ${Fmt.n(p.dec("length"))} m = ${Fmt.kg(kg)}",
                lines = SteelWeights.table().map { row ->
                    line("${row.diameterMm} mm", "${Fmt.fixed(row.kgPerMetre, 3)} kg/m • ${Fmt.fixed(row.kgPer12mRod, 2)} kg per 12 m", row.diameterMm == d.toInt())
                },
                breakdown = listOf(
                    "W = ${Fmt.whole(d)}² ÷ 162.2 = ${Fmt.n(unit, 4)} kg/m",
                    "Total = ${Fmt.n(unit, 4)} × ${Fmt.n(p.dec("length"))} × ${p.count("bars")} = ${Fmt.kg(kg)}",
                ),
                quantity = kg,
            ),
        )
    }
}

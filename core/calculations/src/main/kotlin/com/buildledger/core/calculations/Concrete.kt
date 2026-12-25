package com.buildledger.core.calculations

import java.math.BigDecimal

private fun gradeField(default: String) = choiceField("grade", "Grade", ConcreteGrade.options, default, "mix")

/** Shared result for wet-volume concrete calculators (screens 120, 122, 123, 124). Dry = Wet × 1.54. */
private fun concreteResult(wetCft: BigDecimal, grade: ConcreteGrade, caption: String, geometry: List<String>): CalcOutcome {
    val m = ConcreteMaterials.ofWet(wetCft, grade)
    return ok(
        CalcResult(
            primaryValue = Fmt.n(wetCft),
            primaryUnit = "CFT",
            caption = caption,
            lines = listOf(
                line("Cement (50 kg, ${grade.name} ${grade.ratio})", Fmt.bags(m.cementBags), true),
                line("River sand", Fmt.cft(m.sandCft, 0)),
                line("20 mm aggregate", Fmt.cft(m.aggregateCft, 0)),
                line("Dry volume (× 1.54)", "${Fmt.cft(m.dryCft)} • ${Fmt.fixed(m.dryCum, 2)} m³"),
            ),
            breakdown = geometry + listOf(
                "Dry = ${Fmt.n(wetCft)} × 1.54 = ${Fmt.cuft(m.dryCft)}",
                "Cement = ${Fmt.n(m.dryCft)} × ${Fmt.n(grade.cement)}/${Fmt.n(grade.parts)} ÷ 1.226 = ${Fmt.n(m.cementCft over Rules.CEMENT_BAG_CFT)} → ${Fmt.bags(m.cementBags)}",
                "Sand = ${Fmt.n(m.dryCft)} × ${Fmt.n(grade.sand)}/${Fmt.n(grade.parts)} → ${Fmt.cft(m.sandCft, 0)}",
                "Aggregate = ${Fmt.n(m.dryCft)} × ${Fmt.n(grade.aggregate)}/${Fmt.n(grade.parts)} → ${Fmt.cft(m.aggregateCft, 0)}",
            ),
            quantity = wetCft,
            // 121 takes the dry volume (wet × 1.54).
            carry = mapOf("dryVolume" to CalcValues.plain(m.dryCft)),
        ),
    )
}

private fun wetDryCaption(wetCft: BigDecimal): String {
    val m = ConcreteMaterials.ofWet(wetCft, ConcreteGrade.M20)
    return "${Fmt.fixed(m.wetCum, 2)} m³ wet • ${Fmt.fixed(m.dryCum, 2)} m³ dry volume"
}

/**
 * Screen 120 — RCC slab. Wet = L × W × T; Dry = Wet × 1.54; cement bag 1.226 CFT.
 * Matches the design's 516 CFT, 14.61/14.62 m³ and 118 bags. Design discrepancy: sand 225 / aggregate 450 CFT on the
 * design vs 217 / 434 CFT from 795 CFT dry at 1 : 1.5 : 3.
 */
internal object ConcreteSlabCalculator : BaseCalculator(
    key = "concrete_slab",
    title = "RCC slab concrete",
    screen = "120_concrete_slab_calculator",
    category = CalculatorCategory.CONCRETE,
    description = "Slab concrete volume and cement, sand, aggregate by grade",
    formula = "Wet = L × W × T; Dry = Wet × 1.54",
    resultUnit = "cu ft",
) {
    override val fields = listOf(
        lengthField("length", "Slab length", "42.0", group = "plan"),
        lengthField("width", "Slab width", "29.5", group = "plan"),
        numberField("thickness", "Thickness", "inch", "5", max = bd(24), group = "t"),
        gradeField("M20").let { Field(it.input.copy(group = "t"), false) },
    )

    override fun compute(p: Params): CalcOutcome {
        val l = p.dec("length"); val w = p.dec("width"); val t = p.dec("thickness")
        val wet = l * w * t over TWELVE
        return concreteResult(wet, ConcreteGrade.valueOf(p.choice("grade")), wetDryCaption(wet), listOf("Wet = ${Fmt.n(l)} × ${Fmt.n(w)} × ${Fmt.n(t)}/12 = ${Fmt.cuft(wet)}"))
    }
}

/**
 * Screen 121 — concrete mix cost from a dry volume. Water = cement kg × w/c ratio.
 * Design discrepancy: the design's line items (₹46,020 + ₹15,300 + ₹23,400 = ₹84,720) don't add up to its
 * ₹1,06,400 headline. Cement 118 bags × ₹390 = ₹46,020 matches.
 */
internal object ConcreteMixCalculator : BaseCalculator(
    key = "concrete_mix",
    title = "Concrete mix result",
    screen = "121_concrete_mix_result",
    category = CalculatorCategory.CONCRETE,
    description = "Material quantities and cost from a dry concrete volume",
    formula = "Cement = Dry × c / (c + s + a) ÷ 1.226",
    resultUnit = "cu ft",
) {
    override val fields = listOf(
        numberField("dryVolume", "Dry volume", "CFT", "795", group = "v"),
        numberField("waterCement", "Water/cement", "ratio", "0.48", max = bd(1), group = "v"),
        gradeField("M20"),
        moneyField("cementRate", "Cement rate", "₹/bag", "390", group = "r1"),
        moneyField("sandRate", "Sand rate", "₹/CFT", "68", group = "r1"),
        moneyField("aggregateRate", "Aggregate rate", "₹/CFT", "52"),
    )

    override fun compute(p: Params): CalcOutcome {
        val dry = p.dec("dryVolume")
        val grade = ConcreteGrade.valueOf(p.choice("grade"))
        val m = ConcreteMaterials.ofDry(dry over Rules.CONCRETE_DRY_FACTOR, dry, grade)
        val water = m.cementBags * Rules.CEMENT_BAG_KG * p.dec("waterCement")
        val cementCost = p.money("cementRate")?.let { cost(it, m.cementBags) }
        val sandCost = p.money("sandRate")?.let { cost(it, m.sandCft) }
        val aggCost = p.money("aggregateRate")?.let { cost(it, m.aggregateCft) }
        val total = listOfNotNull(cementCost, sandCost, aggCost).fold(com.buildledger.core.model.Money.ZERO) { a, b -> a + b }
        return ok(
            CalcResult(
                primaryValue = Fmt.rupees(total),
                primaryUnit = "Est. material",
                caption = "Excludes shuttering & labour",
                lines = listOfNotNull(
                    line("${Fmt.whole(m.cementBags)} cement bags" + (p.money("cementRate")?.let { " @ ${Fmt.rupees(it)}" } ?: ""), cementCost?.let(Fmt::rupees) ?: Fmt.bags(m.cementBags)),
                    line("${Fmt.cft(m.sandCft, 0)} sand" + (p.money("sandRate")?.let { " @ ${Fmt.rupees(it)}" } ?: ""), sandCost?.let(Fmt::rupees) ?: Fmt.cft(m.sandCft, 0)),
                    line("${Fmt.cft(m.aggregateCft, 0)} aggregate" + (p.money("aggregateRate")?.let { " @ ${Fmt.rupees(it)}" } ?: ""), aggCost?.let(Fmt::rupees) ?: Fmt.cft(m.aggregateCft, 0)),
                    line("Mixing water (w/c ${Fmt.n(p.dec("waterCement"))})", Fmt.litres(water)),
                ),
                breakdown = listOf(
                    "${grade.ratio} = ${Fmt.n(grade.parts)} parts",
                    "Cement = ${Fmt.n(dry)} ÷ ${Fmt.n(grade.parts)} ÷ 1.226 → ${Fmt.bags(m.cementBags)}",
                    "Water = ${Fmt.whole(m.cementBags)} × 50 kg × ${Fmt.n(p.dec("waterCement"))} = ${Fmt.litres(water)}",
                ),
                cost = total,
                quantity = dry,
            ),
        )
    }
}

/**
 * Screen 122 — isolated footings / columns: V = N × L × W × D.
 * Matches the design's 525 CFT and 14.87 m³. Design 164 bags / 202 / 404 CFT are the formula values rounded down
 * (164.85 bags, 202.1 and 404.3 CFT); quantities to buy are rounded up here: 165 bags, 203 and 405 CFT.
 */
internal object ColumnFootingCalculator : BaseCalculator(
    key = "column_footing",
    title = "Columns & footings",
    screen = "122_column_footing_concrete",
    category = CalculatorCategory.CONCRETE,
    description = "Concrete for repeated footings or columns",
    formula = "V = N × (L × W × D)",
    resultUnit = "cu ft",
) {
    override val fields = listOf(
        countField("count", "Footing count", "14", group = "n"),
        gradeField("M25").let { Field(it.input.copy(group = "n"), false) },
        lengthField("length", "Length", "5", group = "lw"),
        lengthField("width", "Width", "5", group = "lw"),
        lengthField("depth", "Depth", "1.5"),
    )

    override fun compute(p: Params): CalcOutcome {
        val n = bd(p.count("count")); val l = p.dec("length"); val w = p.dec("width"); val d = p.dec("depth")
        val wet = n * l * w * d
        return concreteResult(
            wet, ConcreteGrade.valueOf(p.choice("grade")),
            "${Fmt.whole(n)} isolated footings (${Fmt.fixed(Units.cuftToCum(wet), 2)} m³)",
            listOf("V = ${Fmt.whole(n)} × ${Fmt.n(l)} × ${Fmt.n(w)} × ${Fmt.n(d)} = ${Fmt.cuft(wet)}"),
        )
    }
}

/** Screen 123 — beams & lintels: V = total RFT × B × D (section in inches). Design 45 bags / 86 / 172 CFT vs formula 45.4 → 46 bags, 84 / 167 CFT. */
internal object BeamLintelCalculator : BaseCalculator(
    key = "beam_lintel",
    title = "Beams & lintels",
    screen = "123_beam_lintel_concrete",
    category = CalculatorCategory.CONCRETE,
    description = "Concrete for plinth beams, roof beams and lintels",
    formula = "V = Total RFT × B × D",
    resultUnit = "cu ft",
) {
    override val fields = listOf(
        lengthField("length", "Total length", "265"),
        numberField("breadth", "Section width", "inch", "9", max = bd(48), group = "s"),
        numberField("depth", "Section depth", "inch", "12", max = bd(60), group = "s"),
        gradeField("M20"),
    )

    override fun compute(p: Params): CalcOutcome {
        val l = p.dec("length"); val b = p.dec("breadth"); val d = p.dec("depth")
        val wet = l * b * d over bd(144)
        val grade = ConcreteGrade.valueOf(p.choice("grade"))
        return concreteResult(
            wet, grade, "${Fmt.fixed(Units.cuftToCum(wet), 2)} m³ • ${grade.name} grade",
            listOf("V = ${Fmt.n(l)} × ${Fmt.n(b)}/12 × ${Fmt.n(d)}/12 = ${Fmt.cuft(wet)}"),
        )
    }
}

/**
 * Screen 124 — staircase: V = waist slab + N × (½ × R × T × W) + landing.
 * Waist slab length = N × √(R² + T²); landing = landing length × width × waist thickness.
 *
 * Design discrepancy: the design shows 68.5 CFT for 18 steps × 3.5 ft, 7/10 in, 6 in waist; the stated formula gives
 * 47.35 CFT without landing, 53.48 CFT with the default 3.5 ft square landing.
 */
internal object StaircaseConcreteCalculator : BaseCalculator(
    key = "staircase_concrete",
    title = "Staircase concrete",
    screen = "124_staircase_concrete",
    category = CalculatorCategory.CONCRETE,
    description = "Waist slab, steps and landing concrete for a flight",
    formula = "V = Waist + N × (½ × R × T × W)",
    resultUnit = "cu ft",
) {
    override val fields = listOf(
        countField("steps", "Steps", "18", group = "a"),
        lengthField("width", "Width", "3.5", group = "a"),
        numberField("waist", "Waist thickness", "inch", "6", max = bd(12), group = "b"),
        lengthField("landing", "Landing length", "3.5", positive = false, required = false, group = "b"),
        numberField("riser", "Riser", "inch", "7", max = bd(12), group = "c"),
        numberField("tread", "Tread", "inch", "10", max = bd(24), group = "c"),
        gradeField("M20"),
    )

    override fun compute(p: Params): CalcOutcome {
        val n = bd(p.count("steps")); val w = p.dec("width"); val waistFt = p.dec("waist") over TWELVE
        val r = p.dec("riser"); val t = p.dec("tread")
        val slopeFt = n * BigMath.hypot(r, t) over TWELVE
        val waist = slopeFt * w * waistFt
        val steps = n * bd("0.5") * r * t * w over bd(144)
        val landing = p.decOr("landing", ZERO) * w * waistFt
        val wet = waist + steps + landing
        val grade = ConcreteGrade.valueOf(p.choice("grade"))
        return concreteResult(
            wet, grade, "${Fmt.fixed(Units.cuftToCum(wet), 2)} m³ • ${grade.name} concrete",
            listOf(
                "Waist = ${Fmt.whole(n)} × √(${Fmt.n(r)}² + ${Fmt.n(t)}²)/12 = ${Fmt.ft(slopeFt)} × ${Fmt.n(w)} × ${Fmt.n(waistFt, 3)} = ${Fmt.cuft(waist)}",
                "Steps = ${Fmt.whole(n)} × ½ × ${Fmt.n(r)} × ${Fmt.n(t)} ÷ 144 × ${Fmt.n(w)} = ${Fmt.cuft(steps)}",
                "Landing = ${Fmt.n(p.decOr("landing", ZERO))} × ${Fmt.n(w)} × ${Fmt.n(waistFt, 3)} = ${Fmt.cuft(landing)}",
            ),
        )
    }
}

package com.buildledger.core.calculations

import com.buildledger.core.model.Money
import java.math.BigDecimal

/** Splits whole litres into the usual retail packs (20, 10, 4, 1 L), largest first: 65 → "3 × 20 L + 4 L + 1 L". */
internal fun paintPacks(litres: BigDecimal): String {
    var left = litres.ceilWhole().toInt()
    if (left == 0) return "0 L"
    val parts = mutableListOf<String>()
    for (size in listOf(20, 10, 4, 1)) {
        val n = left / size
        if (n > 0) parts += if (n == 1) "$size L" else "$n × $size L"
        left %= size
    }
    return parts.joinToString(" + ")
}

/**
 * Screen 129 — paint & putty. Litres = (Area × Coats) ÷ coverage.
 * Defaults: emulsion 125 sq ft/L per coat (design value; typical interior emulsion 110–140), primer 120 sq ft/L
 * (matches design's 34 L), putty 40 sq ft/kg per coat (matches the design's 202 kg for 2 coats on 4,048 sq ft; on
 * rough plaster manufacturers quote 15–25 — lower it there). Putty bags are 40 kg.
 * Quantities to buy are rounded up: 64.77 L emulsion → 65 L (design shows 64), 202.4 kg putty → 203 kg.
 */
internal object PaintPuttyCalculator : BaseCalculator(
    key = "paint_putty",
    title = "Paint & putty",
    screen = "129_paint_putty_calculator",
    category = CalculatorCategory.FINISHING,
    description = "Putty, primer and emulsion for a paintable area",
    formula = "Litres = (Area × Coats) / Coverage",
    resultUnit = "L",
) {
    override val fields = listOf(
        numberField("area", "Paintable area", "sq ft", "4,048", group = "a"),
        countField("coats", "Coats", "2", "coats", max = 5, group = "a"),
        numberField("coverage", "Emulsion coverage", "sq ft/L", "125", group = "c"),
        numberField("primerCoverage", "Primer coverage", "sq ft/L", "120", group = "c"),
        countField("puttyCoats", "Putty coats", "2", "coats", positive = false, max = 3, group = "p"),
        numberField("puttyCoverage", "Putty coverage", "sq ft/kg", "40", group = "p"),
    )

    override fun compute(p: Params): CalcOutcome {
        val area = p.dec("area"); val coats = bd(p.count("coats")); val puttyCoats = bd(p.count("puttyCoats"))
        val emulsion = (area * coats over p.dec("coverage")).ceilWhole()
        val primer = (area over p.dec("primerCoverage")).ceilWhole()
        val puttyKg = (area * puttyCoats over p.dec("puttyCoverage")).ceilWhole()
        val puttyBags = (puttyKg over 40).ceilWhole()
        return ok(
            CalcResult(
                primaryValue = Fmt.whole(emulsion),
                primaryUnit = "L",
                caption = "Emulsion • ${Fmt.n(p.dec("coverage"))} sq ft/L per coat (${p.count("coats")} coats)",
                lines = listOf(
                    line("Wall putty (${p.count("puttyCoats")} coats)", "${Fmt.kg(puttyKg, 0)} (${Fmt.bags(puttyBags)})"),
                    line("Interior primer (1 coat)", Fmt.litres(primer)),
                    line("Emulsion (${p.count("coats")} coats)", Fmt.litres(emulsion), true),
                    line("Emulsion packs", paintPacks(emulsion)),
                ),
                breakdown = listOf(
                    "Emulsion = ${Fmt.n(area)} × ${p.count("coats")} ÷ ${Fmt.n(p.dec("coverage"))} = ${Fmt.n(area * coats over p.dec("coverage"))} → ${Fmt.litres(emulsion)}",
                    "Primer = ${Fmt.n(area)} ÷ ${Fmt.n(p.dec("primerCoverage"))} → ${Fmt.litres(primer)}",
                    "Putty = ${Fmt.n(area)} × ${p.count("puttyCoats")} ÷ ${Fmt.n(p.dec("puttyCoverage"))} → ${Fmt.kg(puttyKg, 0)} ÷ 40 → ${Fmt.bags(puttyBags)}",
                ),
                quantity = emulsion,
                // 130 bills these quantities.
                carry = mapOf("emulsion" to CalcValues.plain(emulsion), "primer" to CalcValues.plain(primer), "puttyBags" to CalcValues.plain(puttyBags, 0)),
            ),
        )
    }
}

/**
 * Screen 130 — paint material + labour cost. Rates: putty ₹900/40 kg bag (design ₹5,400 for 6), primer ₹145/L,
 * emulsion ₹305/L, labour ₹4.50/sq ft (design ₹18,220 for 4,048 sq ft ≈ ₹4.50).
 * Design discrepancy: the design bills primer as 2 × 20 L (₹5,800) although screen 129 needs 34 L; here primer and
 * emulsion are billed per litre needed.
 */
internal object PaintCostCalculator : BaseCalculator(
    key = "paint_cost",
    title = "Paint & putty cost",
    screen = "130_paint_material_result",
    category = CalculatorCategory.FINISHING,
    description = "Material and labour estimate for painting",
    formula = "Total = Putty + Primer + Emulsion + Area × labour rate",
    resultUnit = "sq ft",
) {
    override val fields = listOf(
        numberField("area", "Paintable area", "sq ft", "4,048"),
        countField("puttyBags", "Putty bags", "6", "× 40 kg", positive = false, group = "q"),
        numberField("emulsion", "Emulsion", "L", "64", positive = false, group = "q"),
        numberField("primer", "Primer", "L", "34", positive = false, required = false),
        moneyField("puttyRate", "Putty rate", "₹/bag", "900", group = "r1"),
        moneyField("primerRate", "Primer rate", "₹/L", "145", group = "r1"),
        moneyField("emulsionRate", "Emulsion rate", "₹/L", "305", group = "r2"),
        moneyField("labourRate", "Labour rate", "₹/sq ft", "4.50", group = "r2"),
    )

    override fun compute(p: Params): CalcOutcome {
        val area = p.dec("area")
        val putty = cost(p.money("puttyRate") ?: Money.ZERO, bd(p.count("puttyBags")))
        val primerL = p.decOr("primer", ZERO)
        val primer = cost(p.money("primerRate") ?: Money.ZERO, primerL)
        val emulsion = cost(p.money("emulsionRate") ?: Money.ZERO, p.dec("emulsion"))
        val labour = cost(p.money("labourRate") ?: Money.ZERO, area)
        val material = putty + primer + emulsion
        val total = material + labour
        return ok(
            CalcResult(
                primaryValue = Fmt.rupees(total),
                primaryUnit = "Total est.",
                caption = "Material ${Fmt.rupees(material)} + labour ${Fmt.rupees(labour)}",
                lines = listOf(
                    line("Wall putty (${p.count("puttyBags")} × 40 kg)", Fmt.rupees(putty)),
                    line("Primer (${paintPacks(primerL)})", Fmt.rupees(primer)),
                    line("Emulsion (${paintPacks(p.dec("emulsion"))})", Fmt.rupees(emulsion)),
                    line("Labour (${Fmt.n(area)} sq ft)", Fmt.rupees(labour)),
                ),
                breakdown = listOf(
                    "Material = ${Fmt.rupees(putty)} + ${Fmt.rupees(primer)} + ${Fmt.rupees(emulsion)} = ${Fmt.rupees(material)}",
                    "Labour = ${Fmt.n(area)} × ${Fmt.rupees(p.money("labourRate") ?: Money.ZERO)} = ${Fmt.rupees(labour)}",
                ),
                cost = total,
                quantity = area,
            ),
        )
    }
}

/**
 * Screen 134 — 2-component cementitious waterproofing. Area = floor + perimeter × upturn height (1 ft default).
 * Consumption 0.45 kg/m² per coat (assumption reproducing the design's 118 kg for 1,410 sq ft, 2 coats; typical
 * product sheets give 0.4–0.75). Mix ratio liquid : powder = 1 : 1.5 by weight (common 2K products).
 * Rates: liquid ₹350/L, powder ₹110/kg (design total ₹24,600 ≈ ₹24,610).
 */
internal object WaterproofingCalculator : BaseCalculator(
    key = "waterproofing",
    title = "Waterproofing",
    screen = "134_waterproofing_calculator",
    category = CalculatorCategory.FINISHING,
    description = "Elastomeric coating for roofs and wet areas with upturns",
    formula = "Area = Floor + Perimeter × upturn",
    resultUnit = "sq ft",
) {
    override val fields = listOf(
        numberField("area", "Roof + bath", "sq ft", "1,410", group = "a"),
        countField("coats", "Coats", "2", "coats", max = 5, group = "a"),
        lengthField("perimeter", "Upturn perimeter", "0", positive = false, required = false, group = "u"),
        lengthField("upturn", "Upturn height", "1", positive = false, required = false, group = "u"),
        numberField("consumption", "Consumption", "kg/m² per coat", "0.45", max = bd(5)),
        moneyField("liquidRate", "Polymer liquid rate", "₹/L", "350", group = "r"),
        moneyField("powderRate", "Powder rate", "₹/kg", "110", group = "r"),
    )

    override fun compute(p: Params): CalcOutcome {
        val upturnArea = p.decOr("perimeter", ZERO) * p.decOr("upturn", ZERO)
        val area = p.dec("area") + upturnArea
        val total = Units.sqftToSqm(area) * bd(p.count("coats")) * p.dec("consumption")
        val liquid = (total over bd("2.5")).ceilWhole()
        val powder = (total * bd("1.5") over bd("2.5")).ceilWhole()
        val costs = listOfNotNull(p.money("liquidRate")?.let { cost(it, liquid) }, p.money("powderRate")?.let { cost(it, powder) })
        val amount = costs.takeIf { it.isNotEmpty() }?.reduce { a, b -> a + b }
        return ok(
            CalcResult(
                primaryValue = Fmt.whole(total.ceilWhole()),
                primaryUnit = "kg / L",
                caption = "2-component elastomeric coating on ${Fmt.sqft(area)}",
                lines = listOfNotNull(
                    line("Polymer liquid", Fmt.litres(liquid)),
                    line("Cementitious powder", Fmt.kg(powder, 0)),
                    amount?.let { line("Est. material cost", Fmt.rupees(it), true) },
                ),
                breakdown = listOf(
                    "Area = ${Fmt.n(p.dec("area"))} + ${Fmt.n(upturnArea)} upturn = ${Fmt.sqft(area)} = ${Fmt.n(Units.sqftToSqm(area), 2)} m²",
                    "Material = ${Fmt.n(Units.sqftToSqm(area), 2)} × ${p.count("coats")} × ${Fmt.n(p.dec("consumption"))} = ${Fmt.kg(total)}",
                    "Liquid : powder = 1 : 1.5 → ${Fmt.litres(liquid)} + ${Fmt.kg(powder, 0)}",
                ),
                cost = amount,
                quantity = area,
            ),
        )
    }
}

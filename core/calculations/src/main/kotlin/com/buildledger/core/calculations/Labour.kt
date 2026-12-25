package com.buildledger.core.calculations

import com.buildledger.core.model.Money

private const val HUB = "106_calculators_measurement_hub"

/**
 * Labour wages: Wages = workers × days × daily wage; overtime = OT hours × OT rate. When the OT rate is blank it is
 * the daily wage ÷ 8 hours (single rate; the Factories Act's double rate rarely applies to casual site labour —
 * enter it explicitly if it does). Advance paid is deducted to give the amount payable.
 */
internal object LabourWageCalculator : BaseCalculator(
    key = "labour_wage",
    title = "Labour wages",
    screen = HUB,
    category = CalculatorCategory.LABOUR,
    description = "Wages for a gang of workers with overtime and advances",
    formula = "Wages = Workers × Days × Rate + OT hours × OT rate",
    resultUnit = "days",
) {
    private val HOURS_PER_DAY = bd(8)

    override val fields = listOf(
        countField("workers", "Workers", "4", group = "a"),
        numberField("days", "Days", "days", "6", help = "Half days allowed, e.g. 5.5", group = "a"),
        moneyField("rate", "Daily wage", "₹/day", "650", required = true),
        numberField("otHours", "Overtime hours", "hrs", "0", positive = false, required = false, help = "Total for the gang", group = "ot"),
        moneyField("otRate", "Overtime rate", "₹/hr", null, help = "Blank = daily wage ÷ 8", group = "ot"),
        moneyField("advance", "Advance paid", "₹", null),
    )

    override fun compute(p: Params): CalcOutcome {
        val workers = bd(p.count("workers")); val days = p.dec("days"); val rate = p.money("rate")!!
        val manDays = workers * days
        val wages = cost(rate, manDays)
        val otHours = p.decOr("otHours", ZERO)
        val otRate = p.money("otRate") ?: Money.ofRupees(rate.toRupees() over HOURS_PER_DAY)
        val overtime = cost(otRate, otHours)
        val gross = wages + overtime
        val advance = p.money("advance") ?: Money.ZERO
        val payable = gross - advance
        val warnings = if (payable.isNegative) listOf("Advance is more than the wages earned; ${Fmt.rupees(payable.abs())} is still to be recovered.") else emptyList()
        return ok(
            CalcResult(
                primaryValue = Fmt.rupees(payable),
                primaryUnit = "payable",
                caption = "${Fmt.n(manDays)} man-days ${Fmt.ratePer(rate, "day")}",
                lines = listOfNotNull(
                    line("Wages", Fmt.rupees(wages)),
                    if (otHours.signum() > 0) line("Overtime (${Fmt.n(otHours)} hrs ${Fmt.ratePer(otRate, "hr")})", Fmt.rupees(overtime)) else null,
                    line("Gross", Fmt.rupees(gross), true),
                    if (!advance.isZero) line("Less advance", Fmt.rupees(advance)) else null,
                ),
                breakdown = listOfNotNull(
                    "Wages = ${Fmt.whole(workers)} × ${Fmt.n(days)} × ${Fmt.rupees(rate)} = ${Fmt.rupees(wages)}",
                    if (otHours.signum() > 0) "Overtime = ${Fmt.n(otHours)} × ${Fmt.rupees(otRate)} = ${Fmt.rupees(overtime)}" else null,
                    if (!advance.isZero) "Payable = ${Fmt.rupees(gross)} − ${Fmt.rupees(advance)} = ${Fmt.rupees(payable)}" else null,
                ),
                warnings = warnings,
                cost = gross,
                quantity = manDays,
            ),
        )
    }
}

/**
 * Equipment rental / transport: Cost = units × quantity (hours, days or trips) × rate + fixed charges
 * (mobilisation, driver bata, loading).
 */
internal object EquipmentRentalCalculator : BaseCalculator(
    key = "equipment_rental",
    title = "Equipment & transport",
    screen = HUB,
    category = CalculatorCategory.LABOUR,
    description = "JCB, mixer, tractor or truck hire by hours, days or trips",
    formula = "Cost = Units × Quantity × Rate + Fixed charges",
    resultUnit = "nos",
) {
    private val bases = options("hours" to "Hours", "days" to "Days", "trips" to "Trips")

    override val fields = listOf(
        choiceField("basis", "Charged by", bases, "hours", group = "a"),
        countField("units", "Machines / vehicles", "1", group = "a"),
        numberField("quantity", "Quantity", "", "8", help = "Hours, days or trips per machine", group = "b"),
        moneyField("rate", "Rate", "₹/unit", "1,200", required = true, group = "b"),
        moneyField("fixed", "Fixed charges", "₹", "1,500", help = "Mobilisation, driver bata, loading"),
    )

    override fun compute(p: Params): CalcOutcome {
        val basis = p.choice("basis"); val units = bd(p.count("units")); val qty = p.dec("quantity"); val rate = p.money("rate")!!
        val total = units * qty
        val hire = cost(rate, total)
        val fixed = p.money("fixed") ?: Money.ZERO
        val amount = hire + fixed
        val unitWord = basis.removeSuffix("s")
        return ok(
            CalcResult(
                primaryValue = Fmt.rupees(amount),
                primaryUnit = "total",
                caption = "${Fmt.n(total)} $basis ${Fmt.ratePer(rate, unitWord)}",
                lines = listOfNotNull(
                    line("Hire charges", Fmt.rupees(hire)),
                    if (!fixed.isZero) line("Fixed charges", Fmt.rupees(fixed)) else null,
                    line("Total", Fmt.rupees(amount), true),
                ),
                breakdown = listOf(
                    "Hire = ${Fmt.whole(units)} × ${Fmt.n(qty)} $basis × ${Fmt.rupees(rate)} = ${Fmt.rupees(hire)}",
                    "Total = ${Fmt.rupees(hire)} + ${Fmt.rupees(fixed)} = ${Fmt.rupees(amount)}",
                ),
                cost = amount,
                quantity = total,
            ),
        )
    }
}

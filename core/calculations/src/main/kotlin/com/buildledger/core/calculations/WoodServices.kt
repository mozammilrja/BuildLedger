package com.buildledger.core.calculations

import com.buildledger.core.model.Money
import java.math.BigDecimal

private fun sumOrNull(items: List<Money?>): Money? = items.filterNotNull().takeIf { it.isNotEmpty() }?.reduce { a, b -> a + b }

/**
 * Screen 135 — timber CFT: CFT = (L_ft × W_in × T_in) / 144 (approved spec).
 * Timber is billed on CFT rounded to 2 decimals (13.125 → 13.13 → ₹42,016, as on the design).
 * Holdfasts: 6 per door frame (3 per jamb), design ₹80 each.
 */
internal object WoodworkCftCalculator : BaseCalculator(
    key = "woodwork_cft",
    title = "Timber & chaukhat",
    screen = "135_woodwork_cft_calculator",
    category = CalculatorCategory.WOOD,
    description = "Door and window frame timber in cubic feet",
    formula = "CFT = (L_ft × W_in × T_in) / 144",
    resultUnit = "cu ft",
) {
    override val fields = listOf(
        lengthField("length", "Total length", "126"),
        numberField("width", "Section width", "inch", "5", max = bd(24), group = "s"),
        numberField("thickness", "Section thickness", "inch", "3", max = bd(24), group = "s"),
        moneyField("rate", "Timber rate", "₹/CFT", "3,200"),
        countField("frames", "Door frames", "6", positive = false, required = false, group = "h"),
        moneyField("holdfastRate", "Holdfast rate", "₹/nos", "80", group = "h"),
    )

    override fun compute(p: Params): CalcOutcome {
        val l = p.dec("length"); val w = p.dec("width"); val t = p.dec("thickness")
        val cft = l * w * t over bd(144)
        val billed = cft.roundTo(2)
        val rate = p.money("rate")
        val timber = rate?.let { cost(it, billed) }
        val frames = p.countOrNull("frames") ?: 0
        val holdfasts = bd(frames * 6)
        val holdfastCost = if (frames > 0) p.money("holdfastRate")?.let { cost(it, holdfasts) } else null
        val total = sumOrNull(listOf(timber, holdfastCost))
        return ok(
            CalcResult(
                primaryValue = Fmt.fixed(cft, 2),
                primaryUnit = "CFT",
                caption = if (frames > 0) "$frames door frames (chaukhat)" else "${Fmt.n(l)} RFT of ${Fmt.n(w)} × ${Fmt.n(t)} in",
                lines = listOfNotNull(
                    line("Net timber volume", Fmt.cft(billed)),
                    timber?.let { line("Timber cost (@ ${Fmt.rupees(rate)})", Fmt.rupees(it)) },
                    holdfastCost?.let { line("Holdfasts (${Fmt.whole(holdfasts)} nos)", Fmt.rupees(it)) },
                    if (holdfastCost != null && timber != null) line("Total", Fmt.rupees(total!!), true) else null,
                ),
                breakdown = listOf("CFT = ${Fmt.n(l)} × ${Fmt.n(w)} × ${Fmt.n(t)} ÷ 144 = ${Fmt.n(cft, 4)}"),
                cost = total,
                quantity = billed,
            ),
        )
    }
}

/** Screen 136 — door shutters & windows: Area = count × W × H; hardware sets = doors + windows. Matches the design. */
internal object DoorWindowCalculator : BaseCalculator(
    key = "door_window",
    title = "Shutters & glazing",
    screen = "136_door_window_shutter",
    category = CalculatorCategory.WOOD,
    description = "Flush door and UPVC window areas with cost",
    formula = "Area = W × H",
    resultUnit = "sq ft",
) {
    override val fields = listOf(
        countField("doors", "Door shutters", "6", positive = false, group = "n"),
        countField("windows", "Windows", "7", positive = false, group = "n"),
        lengthField("doorHeight", "Door height", "7", group = "d"),
        lengthField("doorWidth", "Door width", "3.5", group = "d"),
        lengthField("windowHeight", "Window height", "4", group = "w"),
        lengthField("windowWidth", "Window width", "5", group = "w"),
        moneyField("doorRate", "Flush door rate", "₹/sq ft", "240", group = "r"),
        moneyField("windowRate", "UPVC window rate", "₹/sq ft", "520", group = "r"),
        moneyField("hardwareRate", "Hardware set rate", "₹/set", "1,500"),
    )

    override fun compute(p: Params): CalcOutcome {
        val doors = bd(p.count("doors")); val windows = bd(p.count("windows"))
        if (doors.signum() == 0 && windows.signum() == 0) return invalid("_", "Enter at least one door or window")
        val doorArea = doors * p.dec("doorHeight") * p.dec("doorWidth")
        val windowArea = windows * p.dec("windowHeight") * p.dec("windowWidth")
        val total = doorArea + windowArea
        val sets = doors + windows
        val doorCost = p.money("doorRate")?.let { cost(it, doorArea) }
        val windowCost = p.money("windowRate")?.let { cost(it, windowArea) }
        val hardware = p.money("hardwareRate")?.let { cost(it, sets) }
        return ok(
            CalcResult(
                primaryValue = Fmt.n(total),
                primaryUnit = "sq ft",
                caption = "${Fmt.sqft(doorArea)} doors + ${Fmt.sqft(windowArea)} UPVC",
                lines = listOfNotNull(
                    doorCost?.let { line("Flush doors (${Fmt.ratePer(p.money("doorRate")!!, "sq ft")})", Fmt.rupees(it)) },
                    windowCost?.let { line("UPVC windows (${Fmt.ratePer(p.money("windowRate")!!, "sq ft")})", Fmt.rupees(it)) },
                    hardware?.let { line("Hardware sets (${Fmt.whole(sets)})", Fmt.rupees(it)) },
                    sumOrNull(listOf(doorCost, windowCost, hardware))?.let { line("Total", Fmt.rupees(it), true) },
                ),
                breakdown = listOf(
                    "Doors = ${Fmt.whole(doors)} × ${Fmt.n(p.dec("doorHeight"))} × ${Fmt.n(p.dec("doorWidth"))} = ${Fmt.sqft(doorArea)}",
                    "Windows = ${Fmt.whole(windows)} × ${Fmt.n(p.dec("windowHeight"))} × ${Fmt.n(p.dec("windowWidth"))} = ${Fmt.sqft(windowArea)}",
                ),
                cost = sumOrNull(listOf(doorCost, windowCost, hardware)),
                quantity = total,
            ),
        )
    }
}

/**
 * Screen 137 — plumbing pipes in 3 m lengths. Rules of thumb for a typical Indian bathroom (WC, basin, shower,
 * geyser point) and kitchen (sink, RO, washing point): CPVC 9 lengths per bathroom, 5 per kitchen; SWR (110/75 mm)
 * 8 per bathroom, 6 per kitchen. These reproduce the design's 32 + 30 pipes. Fittings allowance 40% of pipe cost.
 * Design discrepancy: 62 pipes × 3 m = 186 m (design shows 185 m).
 */
internal object PlumbingPipeCalculator : BaseCalculator(
    key = "plumbing_pipe",
    title = "Plumbing & SWR",
    screen = "137_plumbing_pipe_estimator",
    category = CalculatorCategory.SERVICES,
    description = "CPVC supply and SWR drainage pipe lengths by bathrooms and kitchens",
    formula = "Pipes = rooms × lengths per room (3 m standard pipe)",
    resultUnit = "m",
) {
    private val PIPE_M = bd(3)

    override val fields = listOf(
        countField("bathrooms", "Bathrooms", "3", positive = false, group = "n"),
        countField("kitchens", "Kitchen", "1", positive = false, group = "n"),
        moneyField("cpvcRate", "CPVC rate", "₹/3 m pipe", "420", group = "r"),
        moneyField("swrRate", "SWR rate", "₹/3 m pipe", "650", group = "r"),
        percentField("fittings", "Fittings allowance", "40", max = 200),
    )

    override fun compute(p: Params): CalcOutcome {
        val baths = p.count("bathrooms"); val kitchens = p.count("kitchens")
        if (baths == 0 && kitchens == 0) return invalid("_", "Enter at least one bathroom or kitchen")
        val cpvc = bd(baths * 9 + kitchens * 5)
        val swr = bd(baths * 8 + kitchens * 6)
        val pipes = cpvc + swr
        val metres = pipes * PIPE_M
        val pipeCost = sumOrNull(listOf(p.money("cpvcRate")?.let { cost(it, cpvc) }, p.money("swrRate")?.let { cost(it, swr) }))
        val total = pipeCost?.let { cost(it, p.dec("fittings").plusPercent()) }
        return ok(
            CalcResult(
                primaryValue = Fmt.whole(metres),
                primaryUnit = "m",
                caption = "${Fmt.whole(pipes)} pipes (CPVC + SWR 110 mm)",
                lines = listOfNotNull(
                    line("CPVC ¾\" & 1\" pipes", "${Fmt.whole(cpvc)} nos"),
                    line("SWR 110 mm & 75 mm", "${Fmt.whole(swr)} nos"),
                    total?.let { line("Est. pipe & fittings", Fmt.rupees(it), true) },
                ),
                breakdown = listOfNotNull(
                    "CPVC = $baths × 9 + $kitchens × 5 = ${Fmt.whole(cpvc)}",
                    "SWR = $baths × 8 + $kitchens × 6 = ${Fmt.whole(swr)}",
                    "Length = ${Fmt.whole(pipes)} × 3 m = ${Fmt.whole(metres)} m",
                    pipeCost?.let { "Cost = ${Fmt.rupees(it)} × ${Fmt.n(p.dec("fittings").plusPercent(), 4)} = ${Fmt.rupees(total!!)}" },
                ),
                cost = total,
                quantity = metres,
            ),
        )
    }
}

/**
 * Screen 138 — water tank: Litres = CFT × 28.3168 (exact 28.316846592). Daily demand 135 L/person (IS 1172 for
 * houses with full flushing). Overhead tank sized for 2 days' demand (intermittent municipal supply), rounded up to
 * a standard Indian plastic tank size. Wall area = perimeter × water depth.
 * Design discrepancy: 264 CFT = 7,475.65 L → displayed 7,476 (design truncates to 7,475).
 */
internal object WaterTankCalculator : BaseCalculator(
    key = "water_tank",
    title = "Water tank capacity",
    screen = "138_water_tank_capacity",
    category = CalculatorCategory.SERVICES,
    description = "Sump or tank capacity in litres and days of supply",
    formula = "Litres = CFT × 28.317",
    resultUnit = "L",
) {
    private val STANDARD_TANKS = listOf(500, 750, 1000, 1500, 2000, 3000, 5000, 10000).map { bd(it) }

    override val fields = listOf(
        lengthField("length", "Length", "8.0", group = "lw"),
        lengthField("width", "Width", "6.0", group = "lw"),
        lengthField("depth", "Water depth", "5.5"),
        countField("persons", "Persons", "5", group = "p"),
        numberField("lpcd", "Use per person", "L/day", "135", group = "p"),
    )

    override fun compute(p: Params): CalcOutcome {
        val l = p.dec("length"); val w = p.dec("width"); val d = p.dec("depth")
        val cft = l * w * d
        val litres = Units.cuftToLitres(cft)
        val gallons = Units.convert(cft, Units.Volume.CU_FT, Units.Volume.US_GALLON)
        val wallArea = bd(2) * (l + w) * d
        val daily = bd(p.count("persons")) * p.dec("lpcd")
        val days = (litres over daily).floorWhole()
        val overheadNeed = daily * bd(2)
        val overhead = STANDARD_TANKS.firstOrNull { it >= overheadNeed }
        return ok(
            CalcResult(
                primaryValue = Fmt.whole(litres),
                primaryUnit = "L",
                caption = "${Fmt.cft(cft)} • ~${Fmt.whole(gallons)} US gallons",
                lines = listOf(
                    line("Brickwork / RCC wall", Fmt.sqft(wallArea)),
                    line("Daily ${p.count("persons")}-person supply", Fmt.count(days, "day", "days")),
                    line("Overhead tank rec.", overhead?.let { Fmt.litres(it) } ?: "${Fmt.litres(overheadNeed)} (use several tanks)"),
                ),
                breakdown = listOf(
                    "Volume = ${Fmt.n(l)} × ${Fmt.n(w)} × ${Fmt.n(d)} = ${Fmt.cuft(cft)}",
                    "Litres = ${Fmt.n(cft)} × 28.3168 = ${Fmt.litres(litres, 2)}",
                    "Days = ${Fmt.n(litres, 0)} ÷ (${p.count("persons")} × ${Fmt.n(p.dec("lpcd"))}) → ${Fmt.whole(days)}",
                    "Overhead tank = 2 days × ${Fmt.litres(daily)} = ${Fmt.litres(overheadNeed)}",
                ),
                quantity = litres,
            ),
        )
    }
}

/**
 * Screen 139 — house wiring in 90 m FRLS coils. Rules of thumb (phase + neutral + earth runs included):
 * 90 m of 1.5 sq mm per room (lighting/fans), 75 m of 2.5 sq mm per room (5/6 A sockets), 30 m of 4 sq mm per AC or
 * power point. These reproduce the design's 6 + 5 + 3 = 14 coils.
 * Design discrepancy: the design shows 1,260 m (= 14 coils × 90 m); wire actually needed is 1,230 m.
 */
internal object ElectricalWireCalculator : BaseCalculator(
    key = "electrical_wire",
    title = "Electrical wiring",
    screen = "139_electrical_wire_estimator",
    category = CalculatorCategory.SERVICES,
    description = "FRLS wire coils by rooms and power points",
    formula = "Coils = Total m / 90 m",
    resultUnit = "coils",
) {
    private val COIL_M = bd(90)

    override val fields = listOf(
        countField("rooms", "Rooms", "6", positive = false, group = "n"),
        countField("powerPoints", "AC / power points", "8", "pts", positive = false, group = "n"),
        moneyField("coilRate", "Average coil rate", "₹/coil", null),
    )

    override fun compute(p: Params): CalcOutcome {
        val rooms = bd(p.count("rooms")); val points = bd(p.count("powerPoints"))
        if (rooms.signum() == 0 && points.signum() == 0) return invalid("_", "Enter at least one room or power point")
        val lightingM = rooms * bd(90); val socketM = rooms * bd(75); val powerM = points * bd(30)
        val lighting = (lightingM over COIL_M).ceilWhole()
        val sockets = (socketM over COIL_M).ceilWhole()
        val power = (powerM over COIL_M).ceilWhole()
        val coils = lighting + sockets + power
        val metres = lightingM + socketM + powerM
        val amount = p.money("coilRate")?.let { cost(it, coils) }
        val coil = { n: BigDecimal -> Fmt.count(n, "coil", "coils") }
        return ok(
            CalcResult(
                primaryValue = Fmt.whole(coils),
                primaryUnit = "coils",
                caption = "${Fmt.whole(metres)} m wire • 90 m coils",
                lines = listOfNotNull(
                    line("1.5 sq mm lighting", coil(lighting)),
                    line("2.5 sq mm sockets", coil(sockets)),
                    line("4.0 sq mm AC & mains", coil(power)),
                    amount?.let { line("Est. wire cost", Fmt.rupees(it), true) },
                ),
                breakdown = listOf(
                    "1.5 sq mm = ${Fmt.whole(rooms)} × 90 m = ${Fmt.whole(lightingM)} m → ${coil(lighting)}",
                    "2.5 sq mm = ${Fmt.whole(rooms)} × 75 m = ${Fmt.whole(socketM)} m → ${coil(sockets)}",
                    "4.0 sq mm = ${Fmt.whole(points)} × 30 m = ${Fmt.whole(powerM)} m → ${coil(power)}",
                ),
                cost = amount,
                quantity = coils,
            ),
        )
    }
}

/**
 * Screen 140 — inverter & battery sizing. VA = Watts ÷ 0.8 power factor, rounded up to a standard inverter rating.
 * Battery Ah = W × h ÷ (V × 0.8 inverter/battery efficiency); 12 V batteries in series to reach the bank voltage,
 * parallel strings to reach the Ah. Solar: daily backup energy ÷ (5 peak sun hours × 0.75 system derate), rounded up
 * to 0.5 kW (MNRE rooftop guidance).
 * Design discrepancy: the design recommends a dual 150 Ah 24 V bank (3.6 kWh) for 1,150 W × 4 h (4.6 kWh); the formula
 * needs 240 Ah → 4 × 12 V 150 Ah. Solar is 1.5 kW by the rule (design 2 kW). 1,500 VA matches.
 */
internal object InverterLoadCalculator : BaseCalculator(
    key = "inverter_load",
    title = "Inverter & backup",
    screen = "140_inverter_solar_load",
    category = CalculatorCategory.SERVICES,
    description = "Inverter VA, battery bank and solar size for a backup load",
    formula = "VA = Watts / 0.8 PF",
    resultUnit = "VA",
) {
    private val PF = bd("0.8")
    private val EFFICIENCY = bd("0.8")
    private val SUN_HOURS = bd(5)
    private val DERATE = bd("0.75")
    private val RATINGS = listOf(600, 800, 900, 1100, 1500, 2000, 2500, 3500, 5000, 7500, 10000).map { bd(it) }

    override val fields = listOf(
        numberField("load", "Running load", "Watts", "1,150", group = "a"),
        numberField("hours", "Backup hours", "hrs", "4", max = bd(24), group = "a"),
        choiceField("voltage", "Battery bank", options("12" to "12 V", "24" to "24 V", "48" to "48 V"), "24", "V", group = "b"),
        numberField("batteryAh", "Battery size", "Ah (12 V)", "150", group = "b"),
    )

    override fun compute(p: Params): CalcOutcome {
        val watts = p.dec("load"); val hours = p.dec("hours"); val volts = bd(p.choice("voltage"))
        val va = watts over PF
        val rating = RATINGS.firstOrNull { it >= va }
        val energyWh = watts * hours
        val ah = energyWh over (volts * EFFICIENCY)
        val strings = (ah over p.dec("batteryAh")).ceilWhole()
        val series = volts over 12
        val batteries = strings * series
        val solarKw = ceilToMultiple(energyWh over (SUN_HOURS * DERATE) over 1000, bd("0.5"))
        val warnings = if (rating == null) listOf("Load is above 10 kVA. Get a three-phase load study done.") else emptyList()
        return ok(
            CalcResult(
                primaryValue = Fmt.whole(rating ?: va.ceilWhole()),
                primaryUnit = "VA",
                caption = "${Fmt.whole(volts)} V bank: ${Fmt.whole(batteries)} × 12 V ${Fmt.n(p.dec("batteryAh"))} Ah batteries",
                lines = listOf(
                    line("Inverter load (÷ 0.8 PF)", "${Fmt.n(va, 1)} VA"),
                    line("Backup energy", "${Fmt.whole(energyWh)} Wh"),
                    line("Battery capacity needed", "${Fmt.n(ah, 1)} Ah at ${Fmt.whole(volts)} V"),
                    line("Recommended solar", "${Fmt.n(solarKw, 1)} kW", true),
                ),
                breakdown = listOf(
                    "VA = ${Fmt.n(watts)} ÷ 0.8 = ${Fmt.n(va, 1)} → ${rating?.let { Fmt.whole(it) } ?: "above 10,000"} VA",
                    "Ah = ${Fmt.n(watts)} × ${Fmt.n(hours)} ÷ (${Fmt.whole(volts)} × 0.8) = ${Fmt.n(ah, 1)}",
                    "Batteries = ⌈${Fmt.n(ah, 1)} ÷ ${Fmt.n(p.dec("batteryAh"))}⌉ × ${Fmt.whole(series)} in series = ${Fmt.whole(batteries)}",
                    "Solar = ${Fmt.whole(energyWh)} Wh ÷ (5 h × 0.75) = ${Fmt.n(energyWh over (SUN_HOURS * DERATE), 0)} W → ${Fmt.n(solarKw, 1)} kW",
                ),
                warnings = warnings,
                quantity = rating ?: va,
            ),
        )
    }
}

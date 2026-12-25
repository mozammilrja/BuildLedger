package com.buildledger.core.calculations

/** Display decimals per unit: small land units need more places (0.0645 acre). */
private fun areaDecimals(u: Units.Area) = when (u) { Units.Area.ACRE, Units.Area.HECTARE -> 4; else -> 2 }

/** Screen 141 — area converter (sq ft, m², gaj, guntha, cent, acre, hectare). Matches the design for 2,809 sq ft. */
internal object AreaConverterCalculator : BaseCalculator(
    key = "area_converter",
    title = "Area converter",
    screen = "141_area_unit_converter",
    category = CalculatorCategory.CONVERTERS,
    description = "Square feet, square metres, gaj, guntha, cent, acre and hectare",
    formula = "1 gaj = 9 sq ft; 1 sq ft = 0.09290304 m²",
    resultUnit = "sq ft",
) {
    override val fields = listOf(
        numberField("value", "Input value", "", "2,809", group = "v"),
        choiceField("from", "From unit", Units.Area.entries.map { Option(it.name, it.label) }, Units.Area.SQ_FT.name, group = "v"),
    )

    override fun compute(p: Params): CalcOutcome {
        val value = p.dec("value")
        val from = Units.Area.valueOf(p.choice("from"))
        val primary = if (from == Units.Area.SQ_M) Units.Area.SQ_FT else Units.Area.SQ_M
        val c = { to: Units.Area -> Units.convert(value, from, to) }
        val f = { to: Units.Area -> "${Fmt.n(c(to), areaDecimals(to))} ${to.symbol}" }
        return ok(
            CalcResult(
                primaryValue = Fmt.n(c(primary)),
                primaryUnit = primary.symbol,
                caption = "${f(Units.Area.SQ_YD)} • ${f(Units.Area.ACRE)}",
                lines = Units.Area.entries.filter { it != from }.map { line(it.label, f(it), it == primary) } +
                    line("Guntha / cent", "${Fmt.n(c(Units.Area.GUNTHA))} / ${Fmt.n(c(Units.Area.CENT))}"),
                breakdown = listOf(
                    "${Fmt.n(value, 4)} ${from.symbol} × ${from.squareMetres.toPlainString()} = ${Fmt.n(c(Units.Area.SQ_M), 4)} m²",
                    "Bigha varies by state (about 14,400–27,000 sq ft), so it is not converted.",
                ),
                quantity = c(Units.Area.SQ_FT),
            ),
        )
    }
}

/** Screen 142 — volume converter (CFT, brass, m³, litres). Tractor trips are whole trips of 100 CFT (design 2.15). */
internal object VolumeConverterCalculator : BaseCalculator(
    key = "volume_converter",
    title = "Volume converter",
    screen = "142_volume_unit_converter",
    category = CalculatorCategory.CONVERTERS,
    description = "CFT, brass, cubic metres and litres",
    formula = "1 brass = 100 CFT; 1 CFT = 28.3168 L",
    resultUnit = "cu ft",
) {
    override val fields = listOf(
        numberField("value", "Input value", "", "215", group = "v"),
        choiceField("from", "From unit", Units.Volume.entries.map { Option(it.name, it.label) }, Units.Volume.CU_FT.name, group = "v"),
    )

    override fun compute(p: Params): CalcOutcome {
        val value = p.dec("value")
        val from = Units.Volume.valueOf(p.choice("from"))
        val c = { to: Units.Volume -> Units.convert(value, from, to) }
        val primary = if (from == Units.Volume.BRASS) Units.Volume.CU_FT else Units.Volume.BRASS
        val cft = c(Units.Volume.CU_FT)
        val trips = (cft over Units.BRASS_CUFT).ceilWhole()
        val f = { to: Units.Volume -> "${Fmt.n(c(to), if (to == Units.Volume.LITRE) 0 else 2)} ${to.symbol}" }
        return ok(
            CalcResult(
                primaryValue = Fmt.n(c(primary)),
                primaryUnit = if (primary == Units.Volume.BRASS) "Brass" else primary.symbol,
                caption = "${f(Units.Volume.CU_M)} • ${Fmt.n(c(Units.Volume.LITRE), 0)} litres",
                lines = Units.Volume.entries.filter { it != from }.map { line(it.label, f(it), it == primary) } +
                    line("Tractor trips (100 CFT)", Fmt.count(trips, "trip", "trips")),
                breakdown = listOf("${Fmt.n(value, 4)} ${from.symbol} = ${Fmt.n(cft, 4)} CFT = ${Fmt.n(c(Units.Volume.CU_M), 4)} m³"),
                quantity = cft,
            ),
        )
    }
}

/**
 * Screen 143 — length converter from feet + inches. Soot (sut) = ⅛ inch, the carpenters' unit used across north and
 * west India. Matches the design for 10'6".
 */
internal object LengthConverterCalculator : BaseCalculator(
    key = "length_converter",
    title = "Length converter",
    screen = "143_length_unit_converter",
    category = CalculatorCategory.CONVERTERS,
    description = "Feet-inches to metres, millimetres, inches and soot",
    formula = "1 ft = 0.3048 m = 12 in",
    resultUnit = "ft",
) {
    override val fields = listOf(
        numberField("feet", "Feet", "ft", "10", positive = false, group = "l"),
        numberField("inches", "Inches", "in", "6", positive = false, required = false, group = "l"),
    )

    override fun compute(p: Params): CalcOutcome {
        val inches = p.decOr("inches", ZERO)
        if (inches >= TWELVE) return invalid("inches", "Inches must be less than 12")
        val feet = p.dec("feet") + (inches over TWELVE)
        if (feet.signum() == 0) return invalid("_", "Enter a length more than 0")
        val c = { to: Units.Length -> Units.convert(feet, Units.Length.FOOT, to) }
        val totalInches = c(Units.Length.INCH)
        return ok(
            CalcResult(
                primaryValue = Fmt.fixed(c(Units.Length.METRE), 2),
                primaryUnit = "m",
                caption = "${Fmt.fixed(feet, 2)} decimal ft • ${Fmt.whole(c(Units.Length.MILLIMETRE))} mm",
                lines = listOf(
                    line("Inches", "${Fmt.n(totalInches)} in"),
                    line("Millimetres", "${Fmt.whole(c(Units.Length.MILLIMETRE))} mm"),
                    line("Centimetres", "${Fmt.n(c(Units.Length.CENTIMETRE))} cm"),
                    line("Yards", "${Fmt.n(c(Units.Length.YARD), 3)} yd"),
                    line("Soot (⅛ inch)", "${Fmt.n(totalInches * bd(8))} soot"),
                ),
                breakdown = listOf(
                    "${Fmt.n(p.dec("feet"))} ft + ${Fmt.n(inches)} in = ${Fmt.n(feet, 4)} ft",
                    "${Fmt.n(feet, 4)} × 0.3048 = ${Fmt.n(c(Units.Length.METRE), 4)} m",
                ),
                quantity = feet,
            ),
        )
    }
}

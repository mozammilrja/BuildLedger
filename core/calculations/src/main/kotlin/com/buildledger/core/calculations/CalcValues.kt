package com.buildledger.core.calculations

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/**
 * Stored calculator values → engine values. Saved calculations keep the inputs exactly as typed plus meta keys (prefix
 * "_": room, length unit, openings list). Engines always work in feet, so lengths typed in metres are converted here.
 * Shared by the calculator screens (feature:calculators) and anything that re-runs saved calculations (e.g. 192 audit).
 */
object CalcValues {
    /** Meta keys start with this prefix and are never sent to the engine. */
    const val META = "_"
    const val LENGTH_UNIT = "_lengthUnit"
    /** Value of [LENGTH_UNIT] when lengths were typed in metres. */
    const val METRES = "m"

    private val FT_PER_M = BigDecimal("0.3048")
    private val MC = MathContext.DECIMAL64
    private val decimal = Regex("""^(\d+(\.\d*)?|\.\d+)$""")

    fun isMetres(values: Map<String, String>): Boolean = values[LENGTH_UNIT] == METRES

    /** Values as the engine expects them: meta keys removed, metre lengths converted to decimal feet. */
    fun engineValues(calc: Calculator, values: Map<String, String>): Map<String, String> {
        val metres = isMetres(values)
        val kinds = calc.inputs.associate { it.key to it.kind }
        return values.filterKeys { !it.startsWith(META) }.mapValues { (k, v) ->
            if (metres && kinds[k] == InputKind.LENGTH_FT && v.isNotBlank()) metresToFeetText(v) ?: v else v
        }
    }

    fun metresToFeetText(text: String): String? = parseDecimal(text)?.let { plain(it.divide(FT_PER_M, MC), 6) }

    fun parseDecimal(text: String): BigDecimal? = text.replace(",", "").trim().takeIf { decimal.matches(it) }?.let(::BigDecimal)

    /** Plain text of a quantity for handing to another calculator (no grouping, trailing zeros dropped). */
    internal fun plain(v: BigDecimal, maxDecimals: Int = 2): String =
        v.setScale(maxDecimals, RoundingMode.HALF_UP).stripTrailingZeros().let { if (it.signum() == 0) "0" else it.toPlainString() }
}

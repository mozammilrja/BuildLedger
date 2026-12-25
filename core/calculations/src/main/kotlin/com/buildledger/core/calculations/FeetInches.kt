package com.buildledger.core.calculations

import java.math.BigDecimal
import java.math.RoundingMode

/**
 * Parses site-style lengths into decimal feet (scale ≤ 4).
 *
 * Accepted: `10.5`, `10'`, `10'6"`, `10' 6`, `10'6`, `10'6.5"`, `10-6` (feet-inches), `6"` (inches only), and
 * `1,200` (thousands commas in plain feet). Curly quotes (’ ” ′ ″) and `''` for inches are normalised.
 * When feet and inches are combined the inches must be below 12. Negatives, blanks and anything else return null.
 */
object FeetInches {
    private const val NUM = """(\d+(?:\.\d+)?|\.\d+)"""
    private val plainFeet = Regex("""^$NUM$""")
    private val feetAndInches = Regex("""^$NUM\s*'\s*(?:$NUM\s*"?)?$""")
    private val dashed = Regex("""^(\d+)\s*-\s*$NUM$""")
    private val inchesOnly = Regex("""^$NUM\s*"$""")
    private val TWELVE = BigDecimal(12)

    fun parse(text: String): BigDecimal? {
        val s = text.trim()
            .replace('’', '\'').replace('‘', '\'').replace('′', '\'')
            .replace('”', '"').replace('“', '"').replace('″', '"')
            .replace("''", "\"")
        if (s.isEmpty()) return null

        plainFeet.matchEntire(s.replace(",", ""))?.let { return normalise(BigDecimal(it.groupValues[1])) }
        inchesOnly.matchEntire(s)?.let { return normalise(BigDecimal(it.groupValues[1]).divide(TWELVE, MC)) }
        val (feetText, inchText) = feetAndInches.matchEntire(s)?.destructured
            ?: dashed.matchEntire(s)?.destructured
            ?: return null
        val inches = if (inchText.isEmpty()) BigDecimal.ZERO else BigDecimal(inchText)
        if (inches >= TWELVE) return null
        return normalise(BigDecimal(feetText) + inches.divide(TWELVE, MC))
    }

    private fun normalise(feet: BigDecimal): BigDecimal {
        val v = feet.setScale(4, RoundingMode.HALF_UP).stripTrailingZeros()
        return if (v.scale() < 0) v.setScale(0) else v
    }
}

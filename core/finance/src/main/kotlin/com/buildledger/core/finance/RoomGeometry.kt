package com.buildledger.core.finance

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/**
 * Derived room geometry from length, width and height in feet (screens 023/024). Exact decimals only.
 * Wall area is the gross area of the four walls (openings are not deducted here; measurements handle deductions).
 */
object RoomGeometry {
    data class Derived(
        val floorArea: BigDecimal?,
        val perimeter: BigDecimal?,
        val wallArea: BigDecimal?,
        val volume: BigDecimal?,
    )

    fun floorArea(length: BigDecimal?, width: BigDecimal?): BigDecimal? = if (length == null || width == null) null else length * width
    fun perimeter(length: BigDecimal?, width: BigDecimal?): BigDecimal? = if (length == null || width == null) null else (length + width) * TWO
    fun wallArea(length: BigDecimal?, width: BigDecimal?, height: BigDecimal?): BigDecimal? =
        if (height == null) null else perimeter(length, width)?.multiply(height)
    fun volume(length: BigDecimal?, width: BigDecimal?, height: BigDecimal?): BigDecimal? =
        if (height == null) null else floorArea(length, width)?.multiply(height)

    fun derive(length: BigDecimal?, width: BigDecimal?, height: BigDecimal?) =
        Derived(floorArea(length, width), perimeter(length, width), wallArea(length, width, height), volume(length, width, height))

    private val TWO = BigDecimal(2)
    private val TWELVE = BigDecimal(12)
    private const val NUM = """(\d+(?:\.\d+)?|\.\d+)"""
    private val plain = Regex("""^$NUM$""")
    private val feetInches = Regex("""^$NUM\s*(?:ft|feet|foot|')\s*(?:$NUM\s*(?:in|inch|inches|")?)?$""")
    private val inchesOnly = Regex("""^$NUM\s*(?:in|inch|inches|")$""")

    /**
     * Parses a site length into decimal feet: `12.5`, `12 ft 6 in`, `12ft 6in`, `12'6"`, `12' 6`, `6 in`, `1,200`.
     * Inches must be below 12 when combined with feet. Returns null for blank, zero-or-negative or unreadable text.
     */
    fun parseFeet(text: String): BigDecimal? {
        val s = text.trim().lowercase()
            .replace('’', '\'').replace('′', '\'').replace('”', '"').replace('″', '"').replace("''", "\"")
        if (s.isEmpty()) return null
        val value = plain.matchEntire(s.replace(",", ""))?.let { BigDecimal(it.groupValues[1]) }
            ?: inchesOnly.matchEntire(s)?.let { BigDecimal(it.groupValues[1]).divide(TWELVE, MathContext.DECIMAL64) }
            ?: feetInches.matchEntire(s)?.let { m ->
                val inches = m.groupValues[2].takeIf { it.isNotEmpty() }?.let(::BigDecimal) ?: BigDecimal.ZERO
                if (inches >= TWELVE) return null
                BigDecimal(m.groupValues[1]) + inches.divide(TWELVE, MathContext.DECIMAL64)
            }
            ?: return null
        if (value.signum() <= 0) return null
        val v = value.setScale(4, RoundingMode.HALF_UP).stripTrailingZeros()
        return if (v.scale() < 0) v.setScale(0) else v
    }
}

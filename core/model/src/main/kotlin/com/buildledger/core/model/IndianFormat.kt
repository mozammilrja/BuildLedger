package com.buildledger.core.model

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Indian numbering-system formatting (₹2,81,835) and DD/MM/YYYY dates, as required by the design system. */
object IndianFormat {
    private val dateFormat = DateTimeFormatter.ofPattern("dd/MM/yyyy")
    private val shortDate = DateTimeFormatter.ofPattern("dd MMM", AppLocale.NAMES)
    private val monthYear = DateTimeFormatter.ofPattern("MMM yyyy", AppLocale.NAMES)
    private val time = DateTimeFormatter.ofPattern("hh:mm a", AppLocale.NAMES)

    /** Groups an integer string the Indian way: last three digits, then pairs. */
    fun groupDigits(digits: String): String {
        if (digits.length <= 3) return digits
        val last3 = digits.takeLast(3)
        val rest = digits.dropLast(3)
        val sb = StringBuilder()
        rest.reversed().chunked(2).reversed().forEach { sb.append(it.reversed()).append(',') }
        return sb.append(last3).toString()
    }

    /** ₹2,81,835 — paise are shown only when non-zero (₹650.50). */
    fun rupees(money: Money, symbol: Boolean = true, alwaysShowPaise: Boolean = false): String {
        val negative = money.paise < 0
        val abs = kotlin.math.abs(money.paise)
        val whole = groupDigits((abs / 100).toString())
        val fraction = abs % 100
        val body = if (fraction != 0L || alwaysShowPaise) "$whole.${fraction.toString().padStart(2, '0')}" else whole
        return (if (negative) "−" else "") + (if (symbol) "₹" else "") + body
    }

    /** Compact form for tight layouts: ₹2.82L, ₹1.2Cr, ₹45.5K. */
    fun rupeesCompact(money: Money): String {
        val r = BigDecimal.valueOf(kotlin.math.abs(money.paise), 2)
        val sign = if (money.paise < 0) "−" else ""
        return sign + when {
            r >= BigDecimal(10_000_000) -> "₹" + r.divide(BigDecimal(10_000_000), 2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString() + "Cr"
            r >= BigDecimal(100_000) -> "₹" + r.divide(BigDecimal(100_000), 2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString() + "L"
            else -> rupees(money.abs())
        }
    }

    /** Formats a decimal quantity with Indian grouping and at most [maxDecimals] fractional digits (2,809 / 4.5). */
    fun quantity(value: BigDecimal, maxDecimals: Int = 2): String {
        val scaled = value.setScale(maxDecimals, RoundingMode.HALF_UP).stripTrailingZeros()
        val plain = scaled.abs().toPlainString()
        val intPart = plain.substringBefore('.')
        val frac = plain.substringAfter('.', "")
        val sign = if (scaled.signum() < 0) "−" else ""
        return sign + groupDigits(intPart) + if (frac.isNotEmpty()) ".$frac" else ""
    }

    /** The unit after a price: "bags" are bought at ₹390 / bag. Abbreviations and units without a plural stay as they are. */
    fun perUnit(unit: String): String = when {
        unit.lowercase() in setOf("nos", "pcs", "cbs") || unit.endsWith("ss") -> unit
        unit.endsWith("xes") -> unit.dropLast(2)
        unit.endsWith("s") && unit.length > 3 -> unit.dropLast(1)
        else -> unit
    }

    fun date(date: LocalDate): String = date.format(dateFormat)
    fun date(epochDay: Long): String = date(LocalDate.ofEpochDay(epochDay))
    fun shortDate(date: LocalDate): String = date.format(shortDate)
    fun monthYear(date: LocalDate): String = date.format(monthYear)
    fun dateTime(millis: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val z = Instant.ofEpochMilli(millis).atZone(zone)
        return z.toLocalDate().format(dateFormat) + " · " + z.toLocalTime().format(time)
    }

    /** Parses DD/MM/YYYY; returns null if invalid. */
    fun parseDate(text: String): LocalDate? = runCatching { LocalDate.parse(text.trim(), dateFormat) }.getOrNull()
}

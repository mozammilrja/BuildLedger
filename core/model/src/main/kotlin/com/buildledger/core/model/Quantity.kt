package com.buildledger.core.model

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/** Decimal helpers for measurements and attendance fractions. Never use Float/Double for stored quantities. */
object Qty {
    val MC: MathContext = MathContext.DECIMAL64
    fun of(text: String): BigDecimal? = text.replace(",", "").trim().takeIf { it.isNotEmpty() }?.toBigDecimalOrNull()
    fun of(value: Long): BigDecimal = BigDecimal.valueOf(value)
    fun of(value: Int): BigDecimal = BigDecimal.valueOf(value.toLong())
    fun round(value: BigDecimal, scale: Int = 3): BigDecimal = value.setScale(scale, RoundingMode.HALF_UP).stripTrailingZeros()
    fun div(a: BigDecimal, b: BigDecimal, scale: Int = 6): BigDecimal = a.divide(b, scale, RoundingMode.HALF_UP)
    fun ceil(value: BigDecimal): BigDecimal = value.setScale(0, RoundingMode.CEILING)
}

fun Iterable<BigDecimal>.sumDecimal(): BigDecimal = fold(BigDecimal.ZERO) { a, b -> a + b }

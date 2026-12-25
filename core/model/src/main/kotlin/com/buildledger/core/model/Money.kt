package com.buildledger.core.model

import java.math.BigDecimal
import java.math.RoundingMode

/**
 * A monetary amount in Indian paise (1 rupee = 100 paise). All persisted amounts use this type;
 * floating point is never used for money.
 */
@JvmInline
value class Money(val paise: Long) : Comparable<Money> {
    operator fun plus(other: Money) = Money(Math.addExact(paise, other.paise))
    operator fun minus(other: Money) = Money(Math.subtractExact(paise, other.paise))
    operator fun unaryMinus() = Money(-paise)
    operator fun times(factor: Long) = Money(Math.multiplyExact(paise, factor))
    override fun compareTo(other: Money) = paise.compareTo(other.paise)

    val isZero get() = paise == 0L
    val isPositive get() = paise > 0L
    val isNegative get() = paise < 0L
    fun abs() = Money(kotlin.math.abs(paise))
    fun coerceAtLeastZero() = if (paise < 0) ZERO else this

    /** Exact rupee value as a decimal (two fractional digits). */
    fun toRupees(): BigDecimal = BigDecimal.valueOf(paise, 2)

    /** Multiplies by a decimal quantity (e.g. 4.5 days, 2,809 sq ft), rounding half-up to the nearest paisa. */
    fun times(quantity: BigDecimal): Money =
        Money(BigDecimal.valueOf(paise).multiply(quantity).setScale(0, RoundingMode.HALF_UP).longValueExact())

    override fun toString(): String = IndianFormat.rupees(this)

    companion object {
        val ZERO = Money(0)
        fun rupees(rupees: Long) = Money(Math.multiplyExact(rupees, 100L))
        fun ofRupees(rupees: BigDecimal): Money =
            Money(rupees.movePointRight(2).setScale(0, RoundingMode.HALF_UP).longValueExact())

        /** Parses user input such as "2,81,835", "₹ 650.50" or "8650". Returns null when not a valid amount. */
        fun parse(text: String): Money? {
            val cleaned = text.replace("₹", "").replace(",", "").replace(" ", "").trim()
            if (cleaned.isEmpty()) return null
            val value = cleaned.toBigDecimalOrNull() ?: return null
            if (value.scale() > 2 && value.stripTrailingZeros().scale() > 2) return null
            return runCatching { ofRupees(value) }.getOrNull()
        }
    }
}

fun Iterable<Money>.sum(): Money = fold(Money.ZERO) { acc, m -> acc + m }
inline fun <T> Iterable<T>.sumOfMoney(selector: (T) -> Money): Money = fold(Money.ZERO) { acc, t -> acc + selector(t) }

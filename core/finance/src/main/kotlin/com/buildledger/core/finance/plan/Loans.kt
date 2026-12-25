package com.buildledger.core.finance.plan

import com.buildledger.core.model.Money
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth

/** Equal monthly instalments on a reducing balance, as Indian banks do it: interest for a month is a twelfth of the yearly rate on what is still owed. */
object Emi {
    private val MC = MathContext.DECIMAL128

    /** Interest for one month, rounded to the paisa. [rateBasisPoints]: 850 = 8.5 % a year. */
    fun monthlyInterest(balance: Money, rateBasisPoints: Int): Money = Money(BigDecimal(balance.paise).multiply(BigDecimal(rateBasisPoints)).divide(BigDecimal(120_000), 0, RoundingMode.HALF_UP).toLong())

    /** The instalment in whole rupees, rounded up, so the loan is never left with a remainder after the last month. */
    fun instalment(principal: Money, rateBasisPoints: Int, months: Int): Money {
        require(principal.isPositive && months in 1..600 && rateBasisPoints in 0..10_000) { "Loan figures out of range" }
        val p = BigDecimal(principal.paise)
        val exact = if (rateBasisPoints == 0) p.divide(BigDecimal(months), MC) else { val r = BigDecimal(rateBasisPoints).divide(BigDecimal(120_000), MC); val g = (BigDecimal.ONE + r).pow(months, MC); p.multiply(r, MC).multiply(g, MC).divide(g - BigDecimal.ONE, MC) }
        return Money(exact.divide(BigDecimal(100), MC).setScale(0, RoundingMode.CEILING).multiply(BigDecimal(100)).toLong())
    }

    data class Row(val number: Int, val day: Long, val amount: Money, val interest: Money, val principal: Money, val balance: Money)

    /** Month by month until nothing is owed. The last instalment is only what is left. Throws when [emi] doesn't even cover the interest. */
    fun schedule(principal: Money, rateBasisPoints: Int, emi: Money, firstDay: LocalDate, firstNumber: Int = 1): List<Row> {
        require(emi > monthlyInterest(principal, rateBasisPoints)) { "The instalment doesn't cover the interest" }
        val out = ArrayList<Row>(); var left = principal; var n = 0
        while (left.isPositive) {
            check(n < 1_200) { "The loan would never be paid back" }
            val interest = monthlyInterest(left, rateBasisPoints); val amount = if (left + interest < emi) left + interest else emi; val part = amount - interest
            left -= part; out += Row(firstNumber + n, firstDay.plusMonths(n.toLong()).toEpochDay(), amount, interest, part, left); n++
        }
        return out
    }
}

enum class LoanPaymentKind { EMI, PREPAYMENT, CHARGE }
data class LoanPayment(val day: Long, val kind: LoanPaymentKind, val amount: Money, val interest: Money, val principal: Money)

/** A loan as it really runs: money received from the bank, and what was paid back. */
data class LoanAccount(val sanctioned: Money, val rateBasisPoints: Int, val months: Int, val firstDay: LocalDate, val agreedEmi: Money, val received: Money, val payments: List<LoanPayment>) {
    val emi: Money get() = if (agreedEmi.isPositive) agreedEmi else Emi.instalment(sanctioned, rateBasisPoints, months)
    val principalPaid: Money get() = payments.fold(Money.ZERO) { a, p -> a + p.principal }
    val interestPaid: Money get() = payments.fold(Money.ZERO) { a, p -> a + p.interest }
    val charges: Money get() = payments.filter { it.kind == LoanPaymentKind.CHARGE }.fold(Money.ZERO) { a, p -> a + p.amount }
    val owed: Money get() = received - principalPaid
    val notDrawn: Money get() = (sanctioned - received).coerceAtLeastZero()
    val instalmentsPaid: Int get() = payments.count { it.kind == LoanPaymentKind.EMI }

    /** How the next instalment divides; the owner can correct it to the bank's statement. */
    fun split(amount: Money, kind: LoanPaymentKind): Pair<Money, Money> = when (kind) {
        LoanPaymentKind.CHARGE -> Money.ZERO to Money.ZERO; LoanPaymentKind.PREPAYMENT -> Money.ZERO to amount
        LoanPaymentKind.EMI -> { val i = Emi.monthlyInterest(owed.coerceAtLeastZero(), rateBasisPoints); if (i > amount) amount to Money.ZERO else i to amount - i }
    }
    /** What is still to come if every instalment is paid on time. Null when the figures can't work out. */
    fun remaining(): List<Emi.Row>? = if (!owed.isPositive) emptyList() else runCatching { Emi.schedule(owed, rateBasisPoints, emi, firstDay.plusMonths(instalmentsPaid.toLong()), instalmentsPaid + 1) }.getOrNull()
}

data class CashMonth(val month: YearMonth, val moneyIn: Money, val building: Money, val loans: Money, val after: Money)

/**
 * Will the money last? Starts from what is left today: money received for the building, less what was paid for building and to the bank. Expected amounts
 * fall into the month of their date; what is overdue falls into this month. Never mixes with recorded costs: it only looks ahead.
 */
object CashFlow {
    data class Expected(val day: Long?, val amount: Money)
    fun plan(today: LocalDate, available: Money, moneyIn: List<Expected>, building: List<Expected>, loans: List<Expected>): List<CashMonth> {
        val now = YearMonth.from(today); fun month(e: Expected) = e.day?.let { YearMonth.from(LocalDate.ofEpochDay(it)) }?.coerceAtLeast(now) ?: now
        fun by(l: List<Expected>) = l.filter { it.amount.isPositive }.groupBy(::month).mapValues { (_, v) -> v.fold(Money.ZERO) { a, e -> a + e.amount } }
        val a = by(moneyIn); val b = by(building); val c = by(loans); val last = (a.keys + b.keys + c.keys).maxOrNull() ?: now
        var left = available; val out = ArrayList<CashMonth>(); var m = now
        while (m <= last && out.size < 600) { val i = a[m] ?: Money.ZERO; val o = b[m] ?: Money.ZERO; val l = c[m] ?: Money.ZERO; left = left + i - o - l; out += CashMonth(m, i, o, l, left); m = m.plusMonths(1) }
        return out
    }
}

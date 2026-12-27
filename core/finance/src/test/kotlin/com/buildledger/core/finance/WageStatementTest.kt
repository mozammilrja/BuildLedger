package com.buildledger.core.finance

import com.buildledger.core.model.Money
import com.buildledger.core.model.PaymentType
import com.buildledger.core.model.WageBasis
import com.buildledger.core.model.WorkerRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import kotlin.random.Random

/** One worker's account: the days, the payments with their dates, and what remained after each of them. */
class WageStatementTest {
    private fun r(v: Long) = Money.rupees(v)
    private fun day(id: Long, day: Long, fraction: String = "1", rate: Long = 800, worker: Long = 1, account: Long = 1, ot: String = "0", covered: Boolean = false) =
        AttendanceFact(id, account, day, AttendanceLine(worker, WorkerRole.MISTRI, BigDecimal(fraction), WageBasis.DAILY, BigDecimal.ZERO, BigDecimal(ot), r(rate), Money.ZERO, r(100), covered))
    private fun pay(id: Long, day: Long, amount: Long, type: PaymentType = PaymentType.PAYMENT, worker: Long = 1, account: Long? = 1, reverses: Long? = null, deleted: Boolean = false) =
        WorkerPayment(worker, account, PaymentLine(id, type, r(amount), day, reversesPaymentId = reverses, deleted = deleted))

    @Test fun everyLineSaysWhatRemained() {
        val days = listOf(day(1, 100), day(2, 101, "0.5"), day(3, 102, ot = "2"), day(4, 103, "0")); val pays = listOf(pay(1, 101, 500), pay(2, 103, 2_000, PaymentType.ADVANCE), pay(3, 104, 100, PaymentType.REFUND))
        val s = WorkforceMath.statement(1, 1, days.shuffled(), pays.shuffled())
        // 800; +400 −500; +1,000; absent; −2,000 paid ahead; 100 given back.
        assertEquals(listOf(100L to 800L, 101L to 1_200L, 101L to 700L, 102L to 1_700L, 103L to 1_700L, 103L to -300L, 104L to -200L), s.map { it.epochDay to it.remaining.paise / 100 })
        assertTrue("on one day the work comes before the money", s[1].attendance != null && s[2].payment != null)
        assertEquals(listOf(800L, 400, -500, 1_000, 0, -2_000, 100), s.map { it.change.paise / 100 })
    }

    @Test fun onlyThisPersonOnThisWork_andOnlyWhatCounts() {
        val days = listOf(day(1, 100), day(2, 100, worker = 2), day(3, 100, account = 2), day(4, 101, covered = true))
        val pays = listOf(pay(1, 100, 300), pay(2, 100, 300, worker = 2), pay(3, 100, 300, account = 2), pay(4, 100, 300, account = null), pay(5, 101, 200, deleted = true), pay(6, 101, 250), pay(7, 102, 250, PaymentType.REVERSAL, reverses = 6))
        val s = WorkforceMath.statement(1, 1, days, pays)
        assertEquals("a covered day is shown and costs nothing; a deleted or reversed payment is gone", listOf(800L, 500, 500), s.map { it.remaining.paise / 100 })
    }

    @Test fun theLastLine_isAlwaysTheBalanceShownElsewhere() = repeat(300) { seed ->
        val x = Random(seed); val days = List(x.nextInt(0, 25)) { day(it + 1L, 100L + x.nextInt(30), listOf("0", "0.5", "1", "0.75").random(x), listOf(500L, 800).random(x), x.nextLong(1, 4), x.nextLong(1, 3), listOf("0", "3").random(x), x.nextInt(8) == 0) }
        val pays = List(x.nextInt(0, 12)) { pay(it + 1L, 100L + x.nextInt(35), x.nextLong(1, 30) * 100, listOf(PaymentType.PAYMENT, PaymentType.ADVANCE, PaymentType.REFUND).random(x), x.nextLong(1, 4), listOf(1L, 2L, null).random(x), deleted = x.nextInt(9) == 0) }
        for (w in 1L..3) { val p = WorkforceMath.position(w, days, pays); for (a in 1L..2) {
            val s = WorkforceMath.statement(w, a, days, pays); val here = p.accounts.firstOrNull { it.accountId == a }
            assertEquals("ledger $seed", here?.difference ?: Money.ZERO, s.lastOrNull()?.remaining ?: Money.ZERO); assertEquals(s.map { it.epochDay }.sorted(), s.map { it.epochDay }) } }
    }

    /** An account cut into two periods anywhere: the second begins with what the first ended with, and both together are the whole. */
    @Test fun periodsFitTogether() = repeat(200) { seed ->
        val x = Random(seed); val days = List(x.nextInt(0, 25)) { day(it + 1L, 100L + x.nextInt(30), listOf("0", "0.5", "1").random(x), ot = listOf("0", "2").random(x), covered = x.nextInt(6) == 0) }; val pays = List(x.nextInt(0, 9)) { pay(it + 1L, 100L + x.nextInt(35), x.nextLong(1, 30) * 100, listOf(PaymentType.PAYMENT, PaymentType.ADVANCE, PaymentType.REFUND).random(x), deleted = x.nextInt(9) == 0) }
        val whole = WorkforceMath.period(1, 1, days, pays); val cut = 99L + x.nextInt(38); val a = WorkforceMath.period(1, 1, days, pays, to = cut); val b = WorkforceMath.period(1, 1, days, pays, from = cut + 1); val here = WorkforceMath.position(1, days, pays).accounts.firstOrNull()
        assertEquals("ledger $seed", here?.due ?: Money.ZERO, whole.due); assertEquals(here?.paidOver ?: Money.ZERO, whole.ahead); assertEquals(here?.earned ?: Money.ZERO, whole.earned); assertEquals(here?.paid ?: Money.ZERO, whole.paid); assertEquals(0, (here?.days ?: BigDecimal.ZERO).compareTo(whole.days))
        assertEquals("cut after day $cut", a.after, b.before); assertEquals(whole.after, b.after); assertEquals(whole.earned to whole.paid, a.earned + b.earned to a.paid + b.paid); assertEquals(whole.lines, a.lines + b.lines); assertEquals(a.lines.lastOrNull()?.remaining ?: Money.ZERO, a.after); assertEquals(b.lines.lastOrNull()?.remaining ?: b.before, b.after)
    }

    @Test fun whatIsMoreThanTheWages_isPaidAhead() {
        assertEquals(r(300) to r(0), WorkforceMath.split(r(300), r(500))); assertEquals(r(500) to r(0), WorkforceMath.split(r(500), r(500)))
        assertEquals(r(500) to r(200), WorkforceMath.split(r(700), r(500))); assertEquals(r(0) to r(700), WorkforceMath.split(r(700), r(0)))
    }

    /** Pay day: three workers get the same wage. That isn't one payment entered three times; the same worker twice may be. */
    @Test fun sameAmountForDifferentPeople_isNoDuplicate() {
        fun p(id: Long, day: Long, person: String?) = PaymentLine(id, PaymentType.PAYMENT, r(800), day, person = person)
        fun found(vararg p: PaymentLine) = ReconciliationDetector.duplicatePayments(1, p.toList()).map { it.paymentIds }
        assertEquals(emptyList<List<Long>>(), found(p(1, 100, "worker 1"), p(2, 100, "worker 2"), p(3, 101, "contractor 1")))
        assertEquals(listOf(listOf(1L, 3L)), found(p(1, 100, "worker 1"), p(2, 100, "worker 2"), p(3, 101, "worker 1")))
        assertEquals(listOf(listOf(1L, 3L), listOf(2L, 4L)), found(p(1, 100, "worker 1"), p(2, 100, "worker 2"), p(3, 101, "worker 1"), p(4, 102, "worker 2")))
        assertEquals("one without a name may be anybody's", listOf(listOf(1L, 2L)), found(p(1, 100, "worker 1"), p(2, 100, null)))
        assertEquals(emptyList<List<Long>>(), found(p(1, 100, "worker 1"), p(2, 108, "worker 1")))
    }
}

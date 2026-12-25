package com.buildledger.core.finance

import com.buildledger.core.model.Money
import com.buildledger.core.model.PaymentType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

class DuplicateCheckTest {
    private fun line(id: Long, day: Long, rupees: Long) = PaymentLine(id = id, type = PaymentType.PAYMENT, amount = Money.rupees(rupees), epochDay = day)

    /** The check as it was up to 1.2.0: every payment against every later one. */
    private fun before(payments: List<PaymentLine>): List<List<Long>> {
        val sorted = payments.sortedWith(compareBy({ it.epochDay }, { it.id })); val seen = HashSet<Long>(); val out = ArrayList<List<Long>>()
        for (i in sorted.indices) {
            if (sorted[i].id in seen) continue
            val group = sorted.drop(i).filter { it.amount == sorted[i].amount && abs(it.epochDay - sorted[i].epochDay) <= 7 }
            if (group.size > 1) { group.forEach { seen += it.id }; out += group.map { it.id } }
        }
        return out
    }

    @Test fun findsExactlyWhatItFoundBefore() = repeat(500) { seed ->
        val r = Random(seed); val p = List(r.nextInt(0, 60)) { line(it + 1L, r.nextLong(0, 60), r.nextLong(1, 5)) }.shuffled(r)
        assertEquals("ledger $seed", before(p), ReconciliationDetector.duplicatePayments(1, p).map { it.paymentIds })
    }
    @Test fun aVeryLongLedger_isQuick() {
        val p = List(50_000) { line(it + 1L, 20_000L + it / 50, it.toLong() + 1) }; val t = System.nanoTime()
        assertTrue(ReconciliationDetector.duplicatePayments(1, p).isEmpty()); val ms = (System.nanoTime() - t) / 1_000_000; assertTrue("$ms ms", ms < 2_000)
    }
}

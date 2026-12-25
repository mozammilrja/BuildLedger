package com.buildledger.core.finance

import com.buildledger.core.model.Money
import com.buildledger.core.model.PaymentType
import com.buildledger.core.model.PricingMethod
import com.buildledger.core.model.WorkerRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

/**
 * Measured timings for the financial engine on a large project (results printed and written to
 * build/perf/finance.txt; docs/PERFORMANCE.md records them). Bounds are generous so the test only fails on a regression
 * by an order of magnitude, not on a busy machine.
 */
class LargeDatasetPerformanceTest {
    private fun r(v: Long) = Money.rupees(v)

    /** 40 daily-wage accounts × 3 years × 25 workers/day ≈ 1.1 M attendance lines; 40 × 1,000 payments; allocations. */
    private fun project(accounts: Int, days: Int, workers: Int, paymentsPerAccount: Int) = (1..accounts).map { a ->
        AccountInputs(a.toLong(), "Account $a", PricingMethod.DAILY_WAGE,
            attendance = (0 until days).flatMap { d -> (1..workers).map { w -> AttendanceLine(w.toLong(), WorkerRole.LABOUR, if ((d + w) % 7 == 0) BigDecimal("0.5") else BigDecimal.ONE, dailyRate = r(500L + w)) } },
            payments = (1..paymentsPerAccount).map { i -> PaymentLine(a * 100_000L + i, if (i % 50 == 0) PaymentType.REFUND else PaymentType.PAYMENT, r(1_000L + i), i.toLong()) },
        )
    }

    private inline fun <T> timed(label: String, sink: StringBuilder, block: () -> T): T {
        val t0 = System.nanoTime(); val v = block(); val ms = (System.nanoTime() - t0) / 1_000_000
        sink.appendLine("$label: $ms ms"); println("PERF $label: $ms ms"); return v
    }

    @Test fun engineAndAllocations_onAThreeYearProject() {
        val out = StringBuilder()
        val inputs = timed("build 40 accounts × 1,095 days × 25 workers (1,095,000 attendance lines) + 40,000 payments", out) { project(40, 1_095, 25, 1_000) }
        timed("warm-up summarize", out) { inputs.take(2).map(FinancialEngine::summarize) }
        val summaries = timed("FinancialEngine.summarize all 40 accounts", out) { inputs.map(FinancialEngine::summarize) }
        val total = timed("summarizeProject", out) { FinancialEngine.summarizeProject(summaries) }
        assertEquals(summaries.fold(Money.ZERO) { a, s -> a + s.totalCost }, total.totalCost)

        val entries = (1..20_000L).map { AllocationEntry(it, it, Recipient.worker(it % 25 + 1), r(500), r(500), "op-$it") }
        val lines = (1..20_000L).map { PaymentLine(it, PaymentType.PAYMENT, r(1_000), 1) to 1L }
        val wp = timed("AllocationMath.workerPayments (20,000 payments / allocations)", out) { AllocationMath.workerPayments(lines, entries) }
        assertEquals(20_000, wp.size)
        val bal = timed("AllocationMath.balance (20,000 payments)", out) { AllocationMath.balance(lines.map { it.first }, entries) }
        assertEquals(bal.netRecorded, bal.allocated + bal.unallocated)

        java.io.File("build/perf").mkdirs(); java.io.File("build/perf/finance.txt").writeText(out.toString())
        val engineMs = out.lines().first { it.startsWith("FinancialEngine.summarize all") }.substringAfter(": ").substringBefore(" ms").toLong()
        assertTrue("engine took $engineMs ms", engineMs < 60_000)
    }
}

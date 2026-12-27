package com.buildledger.core.finance

import com.buildledger.core.model.Money
import com.buildledger.core.model.PaymentType
import com.buildledger.core.model.VerificationStatus
import com.buildledger.core.model.WageBasis
import com.buildledger.core.model.WorkerKind
import com.buildledger.core.model.WorkerRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate

class WorkforceMathTest {
    private fun r(v: Long) = Money.rupees(v)
    private val d18 = LocalDate.of(2026, 12, 18).toEpochDay()
    private var nextId = 1L

    private fun fact(worker: Long, account: Long, day: Long, fraction: String, rate: Long, role: WorkerRole = WorkerRole.LABOUR,
                     ot: String = "0", otRate: Long = 0, covered: Boolean = false, hours: String = "0", hourly: Long = 0) =
        AttendanceFact(nextId++, account, day, AttendanceLine(
            workerId = worker, role = role, fraction = BigDecimal(fraction),
            basis = if (hours != "0") WageBasis.HOURLY else WageBasis.DAILY, hours = BigDecimal(hours), overtimeHours = BigDecimal(ot),
            dailyRate = r(rate), hourlyRate = r(hourly), overtimeRatePerHour = r(otRate), includedInContract = covered,
        ))

    private fun pay(worker: Long, account: Long?, amount: Long, id: Long, type: PaymentType = PaymentType.PAYMENT, reverses: Long? = null,
                    deleted: Boolean = false, verification: VerificationStatus = VerificationStatus.VERIFIED) =
        WorkerPayment(worker, account, PaymentLine(id, type, r(amount), d18, verification, reverses, deleted))

    /** Sharma account A: Suresh 4.5 d × ₹500, Ramesh 12.5 d × ₹800 = ₹12,250 of wages. */
    private fun sharmaA(): List<AttendanceFact> =
        listOf("1", "1", "1", "1", "0.5").mapIndexed { i, f -> fact(1, 1, d18 - i, f, 500) } +
            (List(12) { "1" } + "0.5").mapIndexed { i, f -> fact(2, 1, d18 - i, f, 800, WorkerRole.MISTRI) }

    @Test fun position_earnedFromCapturedRates_matchesEngineWages() {
        val facts = sharmaA()
        val ramesh = WorkforceMath.position(2, facts, emptyList())
        assertEquals(BigDecimal("12.5"), ramesh.days)
        assertEquals(r(10_000), ramesh.earned)
        val suresh = WorkforceMath.position(1, facts, emptyList())
        assertEquals(r(2_250), suresh.earned)
        // Same total as the engine for the account.
        assertEquals(FinancialEngine.summarize(SharmaResidence.accountA).wages!!.total, WorkforceMath.wages(facts))
    }

    @Test fun position_neverNetsAcrossAccounts() {
        // Worker 3: earned ₹7,000 on account 2 with ₹4,500 paid (₹2,500 due); paid ₹3,000 on account 1 with ₹1,000 earned (₹2,000 over).
        val facts = List(10) { fact(3, 2, d18 - it, "1", 700) } + fact(3, 1, d18, "1", 1_000)
        val pays = listOf(pay(3, 2, 4_500, 1), pay(3, 1, 3_000, 2))
        val p = WorkforceMath.position(3, facts, pays)
        assertEquals(r(8_000), p.earned)
        assertEquals(r(7_500), p.paid)
        assertEquals(r(2_500), p.due)
        assertEquals(r(2_000), p.paidOver)
        assertEquals(Money.ZERO, p.unlinkedPaid)
    }

    @Test fun position_unlinkedPaymentsStaySeparate() {
        val p = WorkforceMath.position(1, listOf(fact(1, 1, d18, "1", 500)), listOf(pay(1, null, 800, 1)))
        assertEquals(r(500), p.due)
        assertEquals(Money.ZERO, p.paidOver)
        assertEquals(r(800), p.unlinkedPaid)
    }

    @Test fun paid_followsEngineRules_forReversalsRefundsAndDeletes() {
        val lines = listOf(
            pay(1, 1, 1_000, 1).line,
            pay(1, 1, 2_000, 2).line,
            pay(1, 1, 2_000, 3, PaymentType.REVERSAL, reverses = 2).line,
            pay(1, 1, 300, 4, PaymentType.REFUND).line,
            pay(1, 1, 5_000, 5, deleted = true).line,
            pay(1, 1, 400, 6, PaymentType.ADVANCE, verification = VerificationStatus.UNVERIFIED).line,
        )
        assertEquals(r(1_100), WorkforceMath.paid(lines))
        assertEquals(r(400), WorkforceMath.unverified(lines))
    }

    @Test fun contractCoveredDays_countAsManDaysButAddNoWage() {
        val facts = listOf(fact(1, 1, d18, "1", 500), fact(2, 1, d18, "1", 800, covered = true))
        assertEquals(BigDecimal("2"), WorkforceMath.loggedDays(facts))
        assertEquals(BigDecimal("1"), WorkforceMath.days(facts))
        assertEquals(r(500), WorkforceMath.wages(facts))
        val p = WorkforceMath.position(2, facts, emptyList())
        assertEquals(BigDecimal("1"), p.contractDays)
        assertEquals(Money.ZERO, p.earned)
    }

    @Test fun weeklyRollUp_coversSevenDaysEndingOnDate() {
        val facts = listOf(
            fact(1, 1, d18, "1", 500), fact(2, 1, d18, "0.5", 800, WorkerRole.MISTRI),
            fact(1, 1, d18 - 1, "1", 500, ot = "2", otRate = 100),
            fact(1, 1, d18 - 6, "1", 500),
            fact(1, 1, d18 - 7, "1", 500), // outside the week
            fact(2, 2, d18 - 3, "1", 800, covered = true),
        )
        val w = WorkforceMath.week(facts, d18)
        assertEquals(d18 - 6, w.from)
        assertEquals(7, w.days.size)
        assertEquals(d18, w.days.first().epochDay)
        assertEquals(BigDecimal("4.5"), w.manDays)
        // 500 + 400 + (500 + 2 × 100) + 500; the covered day adds none.
        assertEquals(r(2_100), w.wage)
        assertEquals(BigDecimal("1.5"), w.days[0].manDays)
        assertEquals(r(900), w.days[0].wage)
        assertEquals(2, w.days[0].headcount)
        assertEquals(r(700), w.days[1].wage)
        assertEquals(Money.ZERO, w.days[2].wage)
        assertEquals(0, w.days[2].entries)
    }

    @Test fun dayMark_fullPartialAbsent() {
        assertEquals(DayMark.NONE, WorkforceMath.mark(emptyList()))
        assertEquals(DayMark.FULL, WorkforceMath.mark(listOf(fact(1, 1, d18, "1", 500), fact(2, 1, d18, "0", 500))))
        assertEquals(DayMark.PARTIAL, WorkforceMath.mark(listOf(fact(1, 1, d18, "1", 500), fact(2, 1, d18, "0.5", 500))))
        assertEquals(DayMark.PARTIAL, WorkforceMath.mark(listOf(fact(1, 1, d18, "0", 0, hours = "6", hourly = 100))))
        assertEquals(DayMark.ABSENT, WorkforceMath.mark(listOf(fact(1, 1, d18, "0", 500))))
    }

    @Test fun skillSplit_andAverageRate() {
        val s = WorkforceMath.skillSplit(sharmaA() + List(10) { fact(3, 2, d18 - it, "1", 700, WorkerRole.MISTRI) })
        assertEquals(BigDecimal("22.5"), s.skilledDays)
        assertEquals(r(17_000), s.skilledWage)
        assertEquals(BigDecimal("4.5"), s.generalDays)
        assertEquals(r(2_250), s.generalWage)
        assertEquals(83, s.skilledPercent)
        assertEquals(r(756), WorkforceMath.averageDailyRate(s.skilledWage, s.skilledDays))
        assertNull(WorkforceMath.averageDailyRate(r(100), BigDecimal.ZERO))
    }

    @Test fun headcount_countsDistinctWorkersPerRole() {
        val roster = mapOf(1L to WorkerKind(WorkerRole.LABOUR), 2L to WorkerKind(WorkerRole.MISTRI), 4L to WorkerKind(WorkerRole.LABOUR))
        val day = listOf(fact(1, 1, d18, "1", 500), fact(2, 1, d18, "0.5", 800, WorkerRole.MISTRI), fact(2, 2, d18, "0.5", 800, WorkerRole.MISTRI),
            fact(5, 1, d18, "1", 600, WorkerRole.HELPER))
        val h = WorkforceMath.headcount(day, roster).associateBy { it.role }
        assertEquals(RoleHeadcount(WorkerKind(WorkerRole.MISTRI), 1, 1), h[WorkerRole.MISTRI])
        assertEquals(RoleHeadcount(WorkerKind(WorkerRole.LABOUR), 1, 2), h[WorkerRole.LABOUR])
        assertEquals(RoleHeadcount(WorkerKind(WorkerRole.HELPER), 1, 1), h[WorkerRole.HELPER])
    }

    @Test fun discrepancies_reportFactsOnly() {
        val accountA = FinancialEngine.summarize(SharmaResidence.accountA)
        val facts = sharmaA() + fact(2, 2, d18, "1", 800, WorkerRole.MISTRI) // Ramesh also on account 2 on the 18th
        val pays = listOf(
            pay(1, 1, 3_000, 1),   // Suresh: ₹3,000 paid on account 1 against ₹2,250 earned
            pay(9, 1, 1_500, 2),   // worker 9 has no attendance
            pay(2, 1, 9_000, 3),   // Ramesh: under his ₹10,000 on account 1
        )
        val found = WorkforceMath.discrepancies(facts, pays, listOf(accountA))
        val account = found.filterIsInstance<AttendanceDiscrepancy.AccountPaidOverWages>().single()
        assertEquals(r(12_250), account.wages); assertEquals(r(19_300), account.paid); assertEquals(r(7_050), account.difference)
        val worker = found.filterIsInstance<AttendanceDiscrepancy.WorkerPaidOverWages>().single()
        assertEquals(1L, worker.workerId); assertEquals(r(750), worker.difference)
        val noAttendance = found.filterIsInstance<AttendanceDiscrepancy.PaidWithoutAttendance>().single()
        assertEquals(9L, noAttendance.workerId); assertEquals(r(1_500), noAttendance.paid); assertEquals(1, noAttendance.payments)
        val double = found.filterIsInstance<AttendanceDiscrepancy.DoubleBooked>().single()
        assertEquals(2L, double.workerId); assertEquals(d18, double.epochDay); assertEquals(listOf(1L, 2L), double.accountIds)
        assertEquals(BigDecimal("2"), double.totalFraction)
        assertEquals(4, found.size)
    }

    @Test fun discrepancies_absentOnSecondAccountIsNotDoubleBooked() {
        val facts = listOf(fact(1, 1, d18, "1", 500), fact(1, 2, d18, "0", 500))
        assertTrue(WorkforceMath.discrepancies(facts, emptyList(), emptyList()).isEmpty())
    }
}

package com.buildledger.core.finance

import com.buildledger.core.model.AdjustmentKind
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import com.buildledger.core.model.PaymentType
import com.buildledger.core.model.PricingMethod
import com.buildledger.core.model.ReconciliationStatus
import com.buildledger.core.model.ReconciliationType
import com.buildledger.core.model.WageBasis
import com.buildledger.core.model.WorkerRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class FinancialEngineTest {
    private fun r(v: Long) = Money.rupees(v)

    @Test fun accountA_labourAndMistri_isPendingOverpayment() {
        val s = FinancialEngine.summarize(SharmaResidence.accountA)
        assertEquals(r(2_250), s.wages!!.byRole.getValue(WorkerRole.LABOUR).amount)
        assertEquals(BigDecimal("4.5"), s.wages!!.byRole.getValue(WorkerRole.LABOUR).days)
        assertEquals(r(10_000), s.wages!!.byRole.getValue(WorkerRole.MISTRI).amount)
        assertEquals(BigDecimal("12.5"), s.wages!!.byRole.getValue(WorkerRole.MISTRI).days)
        assertEquals(r(12_250), s.totalCost)
        assertEquals(r(19_300), s.totalPaid)
        assertEquals(r(7_050), s.overpayment)
        assertEquals(Money.ZERO, s.outstanding)
        assertEquals(BalanceStatus.OVERPAID_PENDING, s.status)
        assertEquals("Pending verification", s.status.label)
    }

    @Test fun accountB_due() {
        val s = FinancialEngine.summarize(SharmaResidence.accountB)
        assertEquals(r(7_000), s.totalCost); assertEquals(r(4_500), s.totalPaid); assertEquals(r(2_500), s.outstanding)
        assertEquals(BalanceStatus.DUE, s.status)
    }

    @Test fun accountC_fixedContract() {
        val s = FinancialEngine.summarize(SharmaResidence.accountC)
        assertEquals(r(50_000), s.totalCost); assertEquals(r(40_000), s.totalPaid); assertEquals(r(10_000), s.outstanding)
    }

    @Test fun accountD_areaBasedWithExtras() {
        val s = FinancialEngine.summarize(SharmaResidence.accountD)
        assertEquals(0, BigDecimal("2809").compareTo(SharmaResidence.accountD.measuredQuantity))
        assertEquals(r(182_585), s.baseCost)
        assertEquals(r(30_000), s.extras)
        assertEquals(r(212_585), s.totalCost)
        assertEquals(r(200_000), s.totalPaid)
        assertEquals(r(12_585), s.outstanding)
    }

    @Test fun projectTotals_keepOverpaymentSeparate() {
        val p = FinancialEngine.summarizeProject(SharmaResidence.accounts.map(FinancialEngine::summarize), SharmaResidence.BUDGET)
        assertEquals(r(281_835), p.totalCost)
        assertEquals(r(263_800), p.totalPaid)
        assertEquals(r(25_085), p.grossDues)
        assertEquals(r(7_050), p.unverifiedOverpayment)
        assertEquals(r(18_035), p.netDifference)
        assertEquals("₹2,81,835", IndianFormat.rupees(p.totalCost))
        assertEquals("₹18,035", IndianFormat.rupees(p.netDifference))
        assertEquals(62, p.budgetUsedPercent)
    }

    @Test fun overpayment_isNeverOffsetAgainstOtherAccountsDues() {
        val p = FinancialEngine.summarizeProject(SharmaResidence.accounts.map(FinancialEngine::summarize))
        // Account B still owes its full ₹2,500 even though Account A is overpaid by ₹7,050.
        assertEquals(r(2_500), p.accounts.first { it.accountId == 2L }.outstanding)
        assertEquals(r(25_085), p.grossDues)
    }

    @Test fun verifiedOverpayment_becomesCredit_notUnverified() {
        val s = FinancialEngine.summarize(SharmaResidence.accountA.copy(overpaymentReview = ReconciliationStatus.VERIFIED))
        assertEquals(BalanceStatus.OVERPAID_VERIFIED, s.status)
        val p = FinancialEngine.summarizeProject(listOf(s))
        assertEquals(Money.ZERO, p.unverifiedOverpayment); assertEquals(r(7_050), p.verifiedCredit)
    }

    /** Rule 6: whatever the owner decides with a note ends the question, "resolved" and "dismissed" as well; until 2.1.4 only "verified" did, and the warning stayed for ever. */
    @Test fun everyDecision_endsTheQuestion_forTheAmountItWasAbout() {
        for (decision in listOf(ReconciliationStatus.VERIFIED, ReconciliationStatus.RESOLVED, ReconciliationStatus.DISMISSED)) {
            fun status(about: Money?) = FinancialEngine.summarize(SharmaResidence.accountA.copy(overpaymentReview = decision, overpaymentDecided = about))
            assertEquals(BalanceStatus.OVERPAID_VERIFIED, status(r(7_050)).status); assertEquals("less than decided", BalanceStatus.OVERPAID_VERIFIED, status(r(8_000)).status)
            assertEquals("one paisa more is a new question", BalanceStatus.OVERPAID_PENDING, status(r(7_050) - Money(1)).status)
            val p = FinancialEngine.summarizeProject(listOf(status(r(7_050)))); assertEquals(Money.ZERO, p.unverifiedOverpayment); assertEquals(r(7_050), p.verifiedCredit); assertEquals("no amount changes", r(19_300), p.totalPaid); assertEquals(r(-7_050), p.netDifference)
        }
        assertEquals("nothing decided", BalanceStatus.OVERPAID_PENDING, FinancialEngine.summarize(SharmaResidence.accountA.copy(overpaymentDecided = r(7_050))).status)
    }

    @Test fun duplicate8650Payments_areDetected() {
        val f = ReconciliationDetector.detect(SharmaResidence.accountA)
        assertTrue(f.any { it.type == ReconciliationType.OVERPAYMENT && it.amount == r(7_050) })
        val dup = f.single { it.type == ReconciliationType.DUPLICATE_PAYMENT }
        assertEquals(r(8_650), dup.amount); assertEquals(listOf(1L, 2L), dup.paymentIds)
    }

    @Test fun paymentNeverIncreasesCost() {
        val before = FinancialEngine.summarize(SharmaResidence.accountB)
        val after = FinancialEngine.summarize(SharmaResidence.accountB.copy(
            payments = SharmaResidence.accountB.payments + PaymentLine(99, PaymentType.PAYMENT, r(1_000), 0)))
        assertEquals(before.totalCost, after.totalCost)
        assertEquals(before.outstanding - r(1_000), after.outstanding)
    }

    @Test fun reversalAndRefund_reducePaid_butKeepRecords() {
        val base = SharmaResidence.accountA
        val withReversal = base.copy(payments = base.payments + PaymentLine(10, PaymentType.REVERSAL, r(8_650), 0, reversesPaymentId = 2))
        val s = FinancialEngine.summarize(withReversal)
        assertEquals(r(10_650), s.totalPaid); assertEquals(r(8_650), s.reversed); assertEquals(r(1_600), s.outstanding)
        val withRefund = base.copy(payments = base.payments + PaymentLine(11, PaymentType.REFUND, r(7_050), 0))
        val s2 = FinancialEngine.summarize(withRefund)
        assertEquals(BalanceStatus.SETTLED, s2.status); assertEquals(r(7_050), s2.refunds)
    }

    @Test fun deletedPayment_isIgnored() {
        val a = SharmaResidence.accountB.copy(payments = SharmaResidence.accountB.payments.map { it.copy(deleted = true) })
        assertEquals(r(7_000), FinancialEngine.summarize(a).outstanding)
    }

    @Test fun attendanceInFixedContract_isNotAChargeOnTop() {
        val c = SharmaResidence.accountC.copy(attendance = List(5) {
            AttendanceLine(1, WorkerRole.LABOUR, BigDecimal.ONE, dailyRate = r(500), includedInContract = true) })
        val s = FinancialEngine.summarize(c)
        assertEquals(r(50_000), s.totalCost)
        assertEquals(BigDecimal(5), s.wages!!.excludedContractDays)
    }

    @Test fun attendanceOnAreaAccount_isInformationalOnly() {
        val d = SharmaResidence.accountD.copy(attendance = List(3) { AttendanceLine(1, WorkerRole.MISTRI, BigDecimal.ONE, dailyRate = r(800)) })
        assertEquals(r(212_585), FinancialEngine.summarize(d).totalCost)
    }

    @Test fun hourlyAndOvertimeWages() {
        val line = AttendanceLine(1, WorkerRole.LABOUR, BigDecimal.ZERO, WageBasis.HOURLY, hours = BigDecimal("6.5"),
            overtimeHours = BigDecimal("2"), dailyRate = r(500), hourlyRate = r(70), overtimeRatePerHour = r(90))
        assertEquals(r(455 + 180), FinancialEngine.wage(line))
        val daily = AttendanceLine(1, WorkerRole.MISTRI, BigDecimal("0.5"), dailyRate = r(800), overtimeHours = BigDecimal("1.5"), overtimeRatePerHour = r(100))
        assertEquals(r(400 + 150), FinancialEngine.wage(daily))
    }

    @Test fun adjustments_discountsDeductionsRetention() {
        val c = SharmaResidence.accountC.copy(adjustments = listOf(
            AdjustmentLine(AdjustmentKind.DISCOUNT, r(2_000)), AdjustmentLine(AdjustmentKind.BONUS, r(500)),
            AdjustmentLine(AdjustmentKind.RETENTION, r(2_500))))
        val s = FinancialEngine.summarize(c)
        assertEquals(r(48_500), s.totalCost); assertEquals(r(8_500), s.outstanding); assertEquals(r(6_000), s.payableNow)
    }

    @Test fun milestoneContract_costIsSumOfMilestones() {
        val m = AccountInputs(9, "M", PricingMethod.MILESTONE, milestones = listOf(
            MilestoneLine(1, "Plinth", r(20_000), true), MilestoneLine(2, "Slab", r(30_000), false)))
        val s = FinancialEngine.summarize(m)
        assertEquals(r(50_000), s.totalCost); assertEquals(r(20_000), s.milestonesEarned)
    }

    @Test fun allocator_isOldestFirstAndReportsUnallocated() {
        val res = PaymentAllocator.allocate(r(30_000), listOf(
            PaymentAllocator.Due(1, "Plinth", r(20_000), r(5_000)), PaymentAllocator.Due(2, "Slab", r(10_000), Money.ZERO)))
        assertEquals(listOf(PaymentAllocator.Allocation(1, r(15_000)), PaymentAllocator.Allocation(2, r(10_000))), res.allocations)
        assertEquals(r(5_000), res.unallocated)
    }

    @Test fun moneyParsingAndRounding() {
        assertEquals(r(281_835), Money.parse("₹2,81,835"))
        assertEquals(Money(65_050), Money.parse("650.50"))
        assertEquals(null, Money.parse("12.345"))
        assertEquals(null, Money.parse("abc"))
        assertEquals(Money(33), Money(100).times(BigDecimal("0.333")))
        assertEquals("₹650.50", IndianFormat.rupees(Money(65_050)))
        assertEquals("₹1,00,00,000", IndianFormat.rupees(r(10_000_000)))
        assertEquals("₹2.82L", IndianFormat.rupeesCompact(r(281_835)))
        assertEquals("2,809", IndianFormat.quantity(BigDecimal("2809.000")))
    }

    @Test fun inventoryAndBudget() {
        assertEquals(BigDecimal("35"), InventoryMath.stock(listOf(BigDecimal(50), BigDecimal(-12), BigDecimal(-3))))
        assertTrue(InventoryMath.isLow(BigDecimal(8), BigDecimal(10)))
        assertEquals(BigDecimal("6.0"), InventoryMath.wastagePercent(BigDecimal(3), BigDecimal(50)))
        val b = BudgetLine("Labour", r(10_000), r(12_000))
        assertTrue(b.isOverBudget); assertEquals(r(-2_000), b.variance); assertEquals(120, b.usedPercent)
    }
}

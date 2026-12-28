package com.buildledger.feature.ledger

import com.buildledger.core.data.repo.FinanceRepository
import com.buildledger.core.database.entity.AdditionalWorkEntity
import com.buildledger.core.database.entity.AdjustmentEntity
import com.buildledger.core.database.entity.AdvanceRecoveryEntity
import com.buildledger.core.database.entity.ExpenseEntity
import com.buildledger.core.database.entity.MeasurementEntity
import com.buildledger.core.database.entity.MeasurementSectionEntity
import com.buildledger.core.database.entity.PaymentEntity
import com.buildledger.core.database.entity.WorkAccountEntity
import com.buildledger.core.finance.AccountInputs
import com.buildledger.core.finance.FinancialEngine
import com.buildledger.core.finance.SharmaResidence
import com.buildledger.core.model.AdjustmentKind
import com.buildledger.core.model.ExpenseCategory
import com.buildledger.core.model.Money
import com.buildledger.core.model.PaymentMode
import com.buildledger.core.model.PaymentType
import com.buildledger.core.model.PricingMethod
import com.buildledger.core.model.VerificationStatus
import com.buildledger.core.model.sumOfMoney
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth

class LedgerLogicTest {
    private fun r(v: Long) = Money.rupees(v)
    private val d0 = LocalDate.of(2026, 10, 1).toEpochDay()

    private fun pay(id: Long, rupees: Long, day: Long, type: PaymentType = PaymentType.PAYMENT, mode: PaymentMode = PaymentMode.CASH, account: Long? = 3,
                    reverses: Long? = null, deleted: Boolean = false, verification: VerificationStatus = VerificationStatus.VERIFIED, payee: String = "") =
        PaymentEntity(id = id, projectId = 1, workAccountId = account, supplierId = if (account == null) 9 else null, type = type, amountPaise = r(rupees).paise,
            epochDay = d0 + day, mode = mode, payeeName = payee, verification = verification, reversesPaymentId = reverses,
            deletedAt = if (deleted) 1L else null, createdAt = 0, updatedAt = 0)

    // ---------------------------------------------------------------- filter + search

    @Test fun filter_roundTripsAndMatches() {
        val f = LedgerFilter(workAccountId = 3, mode = PaymentMode.CASH, type = PaymentType.PAYMENT, verification = VerificationFilter.UNVERIFIED, fromEpochDay = d0, toEpochDay = d0 + 30)
        assertEquals(f, LedgerFilter.decode(f.encode()))
        assertEquals(LedgerFilter(), LedgerFilter.decode(""))
        assertEquals(5, f.count)
        assertTrue(f.matches(pay(1, 8_650, 10, verification = VerificationStatus.UNVERIFIED)))
        assertFalse(f.matches(pay(2, 8_650, 10)))                                         // verified
        assertFalse(f.matches(pay(3, 8_650, 10, mode = PaymentMode.UPI, verification = VerificationStatus.UNVERIFIED)))
        assertFalse(f.matches(pay(4, 8_650, 40, verification = VerificationStatus.UNVERIFIED)))  // after range
        assertFalse(f.matches(pay(5, 8_650, 10, account = null, verification = VerificationStatus.UNVERIFIED)))
    }

    @Test fun search_matchesPayeeAccountAndAmount() {
        val p = pay(1, 8_650, 0, payee = "Ramesh Mistri")
        assertTrue(matchesQuery(p, "Account A — Brickwork", "Ramesh Mistri", "ramesh"))
        assertTrue(matchesQuery(p, "Account A — Brickwork", "Ramesh Mistri", "brick"))
        assertTrue(matchesQuery(p, "Account A — Brickwork", "Ramesh Mistri", "8,650"))
        assertTrue(matchesQuery(p, "Account A — Brickwork", "Ramesh Mistri", "₹8650"))
        assertFalse(matchesQuery(p, "Account A — Brickwork", "Ramesh Mistri", "75000"))
        assertTrue(matchesQuery(p, "x", "y", "  "))
    }

    // ---------------------------------------------------------------- running balance

    @Test fun runningBalance_ordersByDate_costsBeforePayments_andSkipsUncounted() {
        val rows = runningBalance(listOf(
            StatementLine(d0 + 5, "Payment", paid = r(4_000), kind = LineKind.PAYMENT),
            StatementLine(d0 + 5, "Attendance", cost = r(3_000)),
            StatementLine(d0, "Attendance", cost = r(2_000)),
            StatementLine(d0 + 6, "Deleted", paid = r(9_999), counted = false, kind = LineKind.PAYMENT),
        ))
        assertEquals(listOf(r(2_000), r(5_000), r(1_000), r(1_000)), rows.map { it.balance })
        assertEquals("Attendance", rows[1].line.label)
    }

    @Test fun dueSince_isOldestCostNotCoveredByPayments() {
        val lines = listOf(
            StatementLine(d0, "Week 1", cost = r(5_000)), StatementLine(d0 + 7, "Week 2", cost = r(5_000)), StatementLine(d0 + 14, "Week 3", cost = r(5_000)),
            StatementLine(d0 + 8, "Paid", paid = r(6_000), kind = LineKind.PAYMENT),
        )
        assertEquals(d0 + 7, dueSince(lines))                    // week 1 paid in full, week 2 partly
        assertNull(dueSince(lines + StatementLine(d0 + 20, "Paid", paid = r(9_000), kind = LineKind.PAYMENT)))
        // A later deduction can't make an earlier date "due since" again once covered.
        assertEquals(d0 + 14, dueSince(listOf(StatementLine(d0, "A", cost = r(10_000)), StatementLine(d0 + 1, "Paid", paid = r(9_000), kind = LineKind.PAYMENT),
            StatementLine(d0 + 2, "Deduction", cost = r(-2_000)), StatementLine(d0 + 14, "B", cost = r(3_000)))))
    }

    @Test fun paymentLines_matchEngineWithReversalRefundAndDelete() {
        val pays = listOf(
            pay(1, 20_000, 0), pay(2, 15_000, 3), pay(3, 15_000, 4, type = PaymentType.REVERSAL, reverses = 2),
            pay(4, 5_000, 5, deleted = true), pay(5, 1_000, 6, type = PaymentType.REFUND), pay(6, 2_000, 7, type = PaymentType.ADVANCE),
            pay(7, 3_000, 8, type = PaymentType.REVERSAL, reverses = 4),          // reversal of a deleted payment: no effect
        )
        val lines = paymentLines(pays) { "" }
        val engine = FinancialEngine.summarize(SharmaResidence.accountC.copy(payments = pays.map(FinanceRepository::line)))
        assertEquals(engine.totalPaid, lines.filter { it.counted }.sumOfMoney { it.paid })
        assertEquals(r(21_000), engine.totalPaid)
    }

    @Test fun workAccountStatement_closesOnTheEngineBalance_forSharmaAccountD() {
        val account = WorkAccountEntity(id = 4, projectId = 1, categoryId = 1, code = "D", name = "Plastering", pricing = PricingMethod.AREA,
            unitRatePaise = r(65).paise, unit = "sq ft", createdAt = 0, updatedAt = 0)
        val m = MeasurementEntity(id = 1, projectId = 1, workAccountId = 4, title = "Walls", unit = "sq ft", epochDay = d0, createdAt = 0, updatedAt = 0)
        val section = MeasurementSectionEntity(measurementId = 1, label = "Both faces", length = BigDecimal("26.5"), breadth = BigDecimal("53"), count = BigDecimal("2"))
        val extras = listOf(AdditionalWorkEntity(workAccountId = 4, title = "Front design plaster", amountPaise = r(15_000).paise, epochDay = d0 + 3, createdAt = 0),
            AdditionalWorkEntity(workAccountId = 4, title = "Stairs & rooms extra", amountPaise = r(15_000).paise, epochDay = d0 + 4, createdAt = 0),
            AdditionalWorkEntity(workAccountId = 4, title = "Not approved", amountPaise = r(9_000).paise, epochDay = d0 + 4, approved = false, createdAt = 0))
        val retention = AdjustmentEntity(workAccountId = 4, kind = AdjustmentKind.RETENTION, amountPaise = r(5_000).paise, reason = "Curing", epochDay = d0 + 5, createdAt = 0)
        val pays = listOf(pay(7, 100_000, 1, account = 4), pay(8, 100_000, 20, account = 4))
        val ledger = FinanceRepository.empty().ledger.copy(accounts = listOf(account), measurements = listOf(m), sections = listOf(section),
            extras = extras, adjustments = listOf(retention), payments = pays)
        val summary = FinancialEngine.summarize(SharmaResidence.accountD)
        val rows = runningBalance(workAccountStatement(account, summary, ledger, emptyList()) { "" })
        assertEquals(r(12_585), summary.balance)
        assertEquals(summary.balance, rows.last().balance)
        assertEquals(r(1_82_585), rows.first().line.cost)
        assertTrue(rows.none { it.line.label.startsWith("Rounding") })
        assertEquals(d0 + 4, dueSince(rows.map { it.line }))   // the second extra is the oldest cost not yet covered
    }

    /** A tender from summer, entered in December: the agreed price comes before the money that was paid for it, and nothing looks paid ahead. */
    @Test fun workAccountStatement_anAgreedPrice_isAsOldAsItsFirstPayment() {
        val entered = java.time.Instant.parse("2026-12-28T10:00:00Z").toEpochMilli(); val first = LocalDate.of(2026, 7, 6).toEpochDay() - d0
        fun rows(a: WorkAccountEntity, pays: List<PaymentEntity>, price: Long): List<StatementRow> { val l = FinanceRepository.empty().ledger.copy(accounts = listOf(a), payments = pays)
            return runningBalance(workAccountStatement(a, FinancialEngine.summarize(AccountInputs(a.id, a.name, a.pricing, contractAmount = r(price), payments = pays.map(FinanceRepository::line))), l, emptyList()) { "" }) }
        val a = WorkAccountEntity(id = 3, projectId = 1, categoryId = 1, code = "C", name = "Wiring", pricing = PricingMethod.FIXED, contractAmountPaise = r(9_000).paise, createdAt = entered, updatedAt = entered)
        val paid = rows(a, listOf(pay(2, 4_000, first + 9, account = 3), pay(1, 5_000, first, account = 3), pay(3, 700, first - 30, account = 3, deleted = true)), 9_000)
        assertEquals(listOf("Agreed amount", first + d0, r(9_000)), paid[1].line.let { listOf(it.label, it.epochDay, it.cost) }); assertEquals(listOf(r(0), r(9_000), r(4_000), r(0)), paid.map { it.balance })
        assertEquals("paid only in part: owed since it was agreed", first + d0, dueSince(rows(a, listOf(pay(1, 5_000, first, account = 3)), 9_000).map { it.line }))
        assertEquals("nothing paid yet: the day it was entered", epochDayOf(entered), rows(a, emptyList(), 9_000).single().line.epochDay); assertEquals("a day that was given stays", 20_000L, rows(a.copy(startEpochDay = 20_000L), listOf(pay(1, 5_000, first, account = 3)), 9_000).first { it.line.label == "Agreed amount" }.line.epochDay)
    }

    // ---------------------------------------------------------------- cash flow, methods, advances

    @Test fun cashFlow_groupsEffectivePaymentsByMonth_newestFirst() {
        val oct = LocalDate.of(2026, 10, 10).toEpochDay() - d0
        val nov = LocalDate.of(2026, 11, 5).toEpochDay() - d0
        val pays = listOf(pay(1, 35_000, oct), pay(2, 50_000, nov, account = 4), pay(3, 40_000, nov), pay(4, 5_000, nov, type = PaymentType.REFUND),
            pay(5, 9_000, nov, deleted = true), pay(6, 7_000, nov + 1), pay(7, 7_000, nov + 2, type = PaymentType.REVERSAL, reverses = 6))
        val months = cashFlow(pays) { if (it.workAccountId == 4L) "Plastering" else "Plumbing" }
        assertEquals(listOf(YearMonth.of(2026, 11), YearMonth.of(2026, 10)), months.map { it.month })
        assertEquals(r(85_000), months[0].net)
        assertEquals(3, months[0].count)
        assertEquals(listOf("Plastering", "Plumbing"), months[0].topAccounts)
        assertEquals(r(35_000), months[1].net)
    }

    @Test fun methodBreakdown_addsUpToEngineTotalPaid_includingSiteExpenses() {
        val pays = listOf(pay(1, 1_27_000, 0, mode = PaymentMode.UPI), pay(2, 1_15_000, 1, mode = PaymentMode.BANK_TRANSFER), pay(3, 21_800, 2),
            pay(4, 8_650, 3, deleted = true), pay(5, 800, 4, type = PaymentType.REFUND))
        val expense = ExpenseEntity(projectId = 1, category = ExpenseCategory.TRANSPORT, title = "Sand", amountPaise = r(4_500).paise, paidPaise = r(4_000).paise,
            mode = PaymentMode.CASH, epochDay = d0, createdAt = 0, updatedAt = 0)
        val linked = expense.copy(linkedPurchaseId = 5, paidPaise = r(9_000).paise, amountPaise = r(9_000).paise)
        val shares = methodBreakdown(pays, listOf(expense, linked))
        assertEquals(listOf(PaymentMode.UPI, PaymentMode.BANK_TRANSFER, PaymentMode.CASH), shares.map { it.mode })
        assertEquals(r(25_000), shares.first { it.mode == PaymentMode.CASH }.amount)   // 21,800 − 800 refund + 4,000 expense
        val enginePaid = FinancialEngine.summarize(SharmaResidence.accountC.copy(payments = pays.map(FinanceRepository::line))).totalPaid + r(4_000)
        assertEquals(enginePaid, shares.sumOfMoney { it.amount })
    }

    @Test fun advanceRows_openIsAmountMinusRecoveries() {
        val pays = listOf(pay(1, 50_000, 0, type = PaymentType.ADVANCE), pay(2, 2_000, 5, type = PaymentType.ADVANCE), pay(3, 1_000, 6, type = PaymentType.ADVANCE, deleted = true), pay(4, 9_000, 7))
        val rec = listOf(AdvanceRecoveryEntity(advancePaymentId = 1, amountPaise = r(20_000).paise, epochDay = d0 + 3, createdAt = 0),
            AdvanceRecoveryEntity(advancePaymentId = 1, amountPaise = r(30_000).paise, epochDay = d0 + 9, createdAt = 0))
        val rows = advanceRows(pays, rec).associateBy { it.payment.id }
        assertEquals(3, rows.size)
        assertEquals(Money.ZERO, rows.getValue(1).open); assertEquals(r(50_000), rows.getValue(1).recovered)
        assertEquals(r(2_000), rows.getValue(2).open)
        assertFalse(rows.getValue(3).counts); assertEquals(Money.ZERO, rows.getValue(3).open)
    }

    @Test fun percentHelpers_useExactArithmetic() {
        assertEquals("80.5%", percent1(r(2_81_835), r(3_50_000)))
        assertEquals(48, percentOf(r(1_27_000), r(2_63_800)))
        assertEquals("0%", percent1(r(5), Money.ZERO))
    }
}

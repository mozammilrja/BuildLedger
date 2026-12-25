package com.buildledger.feature.reports

import com.buildledger.core.data.repo.FinanceRepository
import com.buildledger.core.database.entity.ExpenseEntity
import com.buildledger.core.database.entity.PaymentEntity
import com.buildledger.core.model.ExpenseCategory
import com.buildledger.core.model.PaymentMode
import com.buildledger.core.model.PaymentType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class DataExportTest {
    private val day = LocalDate.of(2026, 12, 18).toEpochDay()
    private fun pay(id: Long, amount: Long, type: PaymentType = PaymentType.PAYMENT, reverses: Long? = null, deleted: Long? = null) = PaymentEntity(id = id, projectId = 1, workAccountId = null,
        type = type, amountPaise = amount, epochDay = day, mode = PaymentMode.UPI, payeeName = "Ramesh, Mistri", reversesPaymentId = reverses, deletedAt = deleted, createdAt = 0, updatedAt = 0)

    @Test fun cellsAreEscaped() {
        assertEquals("plain", DataExport.cell("plain"))
        assertEquals("\"a,b\"", DataExport.cell("a,b"))
        assertEquals("\"say \"\"hi\"\"\"", DataExport.cell("say \"hi\""))
    }

    @Test fun paymentsCsv_exactAmounts_andMarksReversedAndDeleted() {
        val l = FinanceRepository.empty().ledger.copy(payments = listOf(pay(1, 865_000), pay(2, 865_000, PaymentType.REVERSAL, reverses = 1), pay(3, 12_345, deleted = 5)))
        val lines = DataExport.paymentsCsv(l).trim().lines()
        assertEquals(4, lines.size)
        assertTrue(lines[1].startsWith("18/12/2026,Payment,8650.00,"))
        assertTrue(lines[1].contains("\"Ramesh, Mistri\"")); assertTrue(lines[1].contains(",Reversed,"))
        assertTrue(lines[3].contains("123.45")); assertTrue(lines[3].contains(",Deleted,"))
    }

    @Test fun expensesCsv_andJsonKeepExactRupees() {
        val e = ExpenseEntity(projectId = 1, category = ExpenseCategory.FOOD, title = "Tea", amountPaise = 24_050, paidPaise = 24_050, epochDay = day, createdAt = 0, updatedAt = 0)
        val l = FinanceRepository.empty().ledger.copy(expenses = listOf(e))
        assertTrue(DataExport.expensesCsv(l).lines()[1].startsWith("18/12/2026,Tea,Tea & food,,240.50,240.50,"))
        val json = DataExport.projectJson(l, "now")
        assertTrue(json, json.contains("\"amount\": 240.50")); assertTrue(json, json.contains("\"date\": \"2026-12-18\""))
    }
}

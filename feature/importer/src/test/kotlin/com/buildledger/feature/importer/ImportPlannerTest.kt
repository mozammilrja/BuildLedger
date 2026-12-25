package com.buildledger.feature.importer

import com.buildledger.core.database.entity.WorkAccountEntity
import com.buildledger.core.database.entity.WorkerEntity
import com.buildledger.core.model.AttendanceStatus
import com.buildledger.core.model.Money
import com.buildledger.core.model.PaymentMode
import com.buildledger.core.model.PricingMethod
import com.buildledger.core.model.WorkerRole
import com.buildledger.core.parsing.Csv
import com.buildledger.core.parsing.CsvImport
import com.buildledger.core.parsing.ImportDuplicates
import com.buildledger.core.parsing.ImportKind
import com.buildledger.core.parsing.TextImportParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ImportPlannerTest {
    private val a = WorkAccountEntity(id = 1, projectId = 9, categoryId = 1, code = "A", name = "Labour + Mistri", pricing = PricingMethod.DAILY_WAGE, createdAt = 0, updatedAt = 0)
    private val d = WorkAccountEntity(id = 4, projectId = 9, categoryId = 1, code = "D", name = "Plastering", pricing = PricingMethod.AREA, createdAt = 0, updatedAt = 0)
    private val ramesh = WorkerEntity(id = 7, name = "Ramesh Mistri", role = WorkerRole.MISTRI, createdAt = 0, updatedAt = 0)
    private val dec18 = LocalDate.of(2026, 12, 18)

    private fun plan(csv: String, kind: ImportKind, default: WorkAccountEntity? = a, existing: List<ImportDuplicates.Existing> = emptyList()): ImportPlan {
        val rows = Csv.parse(csv)
        val preview = CsvImport.preview(rows, CsvImport.suggestMapping(rows.first()), kind)
        return ImportPlanner.fromCsv(preview, kind, 9, listOf(a, d), default, listOf(ramesh), existing)
    }

    @Test fun payments_accountByCode_workerMatched_duplicatesSkipped() {
        val p = plan("Date,Paid to,Amount,Mode,Account\n18/12/2026,Ramesh Mistri,1500,UPI,D\n18/12/2026,Ramesh Mistri,1500,UPI,D\n19/12/2026,Shop,\"2,81,835\",cash,\nxx,Shop,10,cash,", ImportKind.PAYMENTS)
        // Row 4: quoted Indian-format amount, no account column value → default account.
        assertEquals(2, p.payments.size)
        val first = p.payments.first()
        assertEquals(4L, first.workAccountId); assertEquals(7L, first.workerId); assertEquals(PaymentMode.UPI, first.mode); assertEquals(150_000L, first.amountPaise)
        assertEquals(28_183_500L, p.payments[1].amountPaise); assertEquals(1L, p.payments[1].workAccountId)
        assertEquals(1, p.duplicates.size) // repeated within the file
        assertTrue(p.skipped.any { it.first == 5 }) // bad date
    }

    @Test fun payments_existingRecordIsDuplicate_andNoAccountSkips() {
        val existing = listOf(ImportDuplicates.Existing(1, dec18.plusDays(1).toEpochDay(), Money.rupees(1500), "Ramesh Mistri"))
        val p = plan("Date,Name,Amount\n18/12/2026,Ramesh Mistri,1500", ImportKind.PAYMENTS, existing = existing)
        assertEquals(0, p.payments.size); assertEquals(1, p.duplicates.size)
        val q = plan("Date,Name,Amount\n18/12/2026,Ramesh Mistri,900", ImportKind.PAYMENTS, default = null)
        assertEquals(0, q.payments.size); assertEquals(1, q.skipped.size)
    }

    @Test fun attendance_unknownWorkerSkipped_halfDayParsed() {
        val p = plan("Date,Worker,Status\n18/12/2026,Ramesh Mistri,half\n18/12/2026,Unknown Person,P", ImportKind.ATTENDANCE)
        assertEquals(1, p.attendance.size)
        assertEquals(AttendanceStatus.HALF_DAY, p.attendance.single().status); assertEquals(7L, p.attendance.single().workerId)
        assertEquals(1, p.skipped.size)
    }

    @Test fun expenses_noAccountAllowed() {
        val p = plan("Date,Vendor,Amount,Remarks\n18/12/2026,Tea stall,240,Tea for labour", ImportKind.EXPENSES, default = null)
        assertEquals(1, p.expenses.size)
        val e = p.expenses.single()
        assertNull(e.workAccountId); assertEquals("Tea for labour", e.title); assertEquals(24_000L, e.paidPaise)
    }

    @Test fun attendance_existingIsDuplicate_futureAndNoRateSkipped() {
        val rows = "Date,Worker,Status\n18/12/2026,Ramesh Mistri,P\n19/12/2026,Ramesh Mistri,P\n26/12/2026,Ramesh Mistri,P\n10/12/2026,Ramesh Mistri,P"
        val parsed = Csv.parse(rows)
        val preview = CsvImport.preview(parsed, CsvImport.suggestMapping(parsed.first()), ImportKind.ATTENDANCE)
        val checks = AttendanceChecks(setOf(AttendanceKey(7, 1, dec18.toEpochDay())), LocalDate.of(2026, 12, 24).toEpochDay()) { _, day -> day >= LocalDate.of(2026, 12, 15).toEpochDay() }
        val p = ImportPlanner.fromCsv(preview, ImportKind.ATTENDANCE, 9, listOf(a, d), a, listOf(ramesh), emptyList(), checks)
        assertEquals(1, p.attendance.size); assertEquals(dec18.plusDays(1).toEpochDay(), p.attendance.single().epochDay)
        assertEquals(1, p.duplicates.size) // 18/12 already recorded
        assertEquals(2, p.skipped.size) // future date, no wage rate on 10/12
    }

    @Test fun expenses_useDefaultAccount() {
        val p = plan("Date,Vendor,Amount\n18/12/2026,Tea stall,240", ImportKind.EXPENSES, default = d)
        assertEquals(4L, p.expenses.single().workAccountId)
    }

    @Test fun text_attendanceRepeatedInTextIsDuplicate() {
        val entries = TextImportParser.parse("18/12 Ramesh Mistri full day\n18/12 Ramesh Mistri full day", listOf("Ramesh Mistri"), LocalDate.of(2026, 12, 24))
        val p = ImportPlanner.fromText(entries, 9, a, listOf(ramesh), emptyList(), LocalDate.of(2026, 12, 24).toEpochDay())
        assertEquals(1, p.attendance.size); assertEquals(1, p.duplicates.size)
    }

    @Test fun text_attendanceAndPayment() {
        val entries = TextImportParser.parse("18/12 Ramesh Mistri full day\n18/12 Paid Ramesh Mistri 1500 UPI\nhello", listOf("Ramesh Mistri"), LocalDate.of(2026, 12, 24))
        val p = ImportPlanner.fromText(entries, 9, a, listOf(ramesh), emptyList(), LocalDate.of(2026, 12, 24).toEpochDay())
        assertEquals(1, p.attendance.size); assertEquals(1, p.payments.size)
        assertEquals(dec18.toEpochDay(), p.payments.single().epochDay); assertEquals(PaymentMode.UPI, p.payments.single().mode)
        assertEquals(1, p.skipped.size) // "hello"
        val none = ImportPlanner.fromText(entries, 9, null, listOf(ramesh), emptyList(), 0)
        assertEquals(0, none.size)
    }
}

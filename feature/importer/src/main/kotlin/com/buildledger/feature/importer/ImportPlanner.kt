package com.buildledger.feature.importer

import com.buildledger.core.data.repo.AttendanceDraft
import com.buildledger.core.database.entity.ContractorEntity
import com.buildledger.core.database.entity.ExpenseEntity
import com.buildledger.core.database.entity.PaymentEntity
import com.buildledger.core.database.entity.WorkAccountEntity
import com.buildledger.core.database.entity.WorkerEntity
import com.buildledger.core.model.ExpenseCategory
import com.buildledger.core.model.Money
import com.buildledger.core.model.PaymentMode
import com.buildledger.core.model.PaymentType
import com.buildledger.core.parsing.CsvImport
import com.buildledger.core.parsing.CsvPreview
import com.buildledger.core.parsing.DateParsing
import com.buildledger.core.parsing.ImportDuplicates
import com.buildledger.core.parsing.ImportField
import com.buildledger.core.parsing.ImportKind
import com.buildledger.core.parsing.ParsedEntry

/** What an import will create, and what it skips (with the reason). Nothing is written until the user confirms. */
data class ImportPlan(
    val payments: List<PaymentEntity> = emptyList(),
    val attendance: List<AttendanceDraft> = emptyList(),
    val expenses: List<ExpenseEntity> = emptyList(),
    val skipped: List<Pair<Int, String>> = emptyList(),
    val duplicates: List<Pair<Int, String>> = emptyList(),
    /** Payments and expenses that look like a repeat, with the reason, and are imported because the person said so. */
    val onPurpose: List<Pair<Int, String>> = emptyList(),
    /** Which of [payments] these are, by position. */
    val asked: Set<Int> = emptySet(),
) {
    val size: Int get() = payments.size + attendance.size + expenses.size
}

/** Worker / account / day of an attendance record (one record per key). */
data class AttendanceKey(val workerId: Long, val accountId: Long, val epochDay: Long)

/**
 * What attendance rows are checked against: records already saved ([existing]), today's date (no future attendance) and
 * whether the worker has a wage rate on the day ([hasRate]). Rows that fail are skipped with the reason, so one bad row
 * never blocks the rest of the import.
 */
data class AttendanceChecks(
    val existing: Set<AttendanceKey> = emptySet(),
    val todayEpochDay: Long = Long.MAX_VALUE,
    val hasRate: (workerId: Long, epochDay: Long) -> Boolean = { _, _ -> true },
)

/**
 * Turns parsed text (224) or validated CSV rows (227) into records for one project. Workers are matched by exact name
 * (case-insensitive); accounts by the ACCOUNT column (code or name) or the chosen default account (expenses too). Payments
 * and expenses already recorded (same amount, payee and dates within 3 days) are skipped as duplicates, including repeats
 * within the same import; so is attendance already recorded for the same worker, account and day. A payment or an expense
 * that is skipped like this is imported all the same when its line is in `sure`.
 */
object ImportPlanner {
    fun account(text: String, accounts: List<WorkAccountEntity>, default: WorkAccountEntity?): WorkAccountEntity? {
        val t = text.trim().removePrefix("Account").removePrefix("account").trim()
        if (t.isBlank()) return default
        return accounts.firstOrNull { it.code.equals(t, true) } ?: accounts.firstOrNull { it.name.equals(t, true) } ?: accounts.firstOrNull { t.contains(it.name, true) }
    }

    fun worker(name: String, workers: List<WorkerEntity>): WorkerEntity? = workers.firstOrNull { it.name.equals(name.trim(), true) }

    /** Somebody who works for an agreed price. A worker of the same name goes first. */
    fun contractor(name: String, workers: List<WorkerEntity>, contractors: List<ContractorEntity>): ContractorEntity? = if (worker(name, workers) != null) null else contractors.firstOrNull { it.name.equals(name.trim(), true) }

    /** Why an attendance row can't be imported, or null when it can (same limits as manual entry). */
    internal fun attendanceProblem(w: WorkerEntity, day: Long, fraction: java.math.BigDecimal, overtime: java.math.BigDecimal, checks: AttendanceChecks): String? = when {
        day > checks.todayEpochDay -> "attendance can't be marked for a future date"
        fraction < java.math.BigDecimal.ZERO || fraction > java.math.BigDecimal("1.5") -> "day fraction must be between 0 and 1.5"
        overtime < java.math.BigDecimal.ZERO || overtime > java.math.BigDecimal(12) -> "overtime must be between 0 and 12 hours"
        !checks.hasRate(w.id, day) -> "${w.name} has no wage rate on this date (add a rate first)"
        else -> null
    }

    fun fromCsv(
        preview: CsvPreview, kind: ImportKind, projectId: Long, accounts: List<WorkAccountEntity>, default: WorkAccountEntity?,
        workers: List<WorkerEntity>, existing: List<ImportDuplicates.Existing>, attendanceChecks: AttendanceChecks = AttendanceChecks(), sure: Set<Int> = emptySet(), contractors: List<ContractorEntity> = emptyList(),
    ): ImportPlan {
        val col = preview.mapping.entries.associate { it.value to it.key }
        val seen = existing.toMutableList()
        val payments = mutableListOf<PaymentEntity>(); val attendance = mutableListOf<AttendanceDraft>(); val expenses = mutableListOf<ExpenseEntity>()
        val skipped = preview.issues.filter { it.row > 0 }.map { it.row to it.message }.toMutableList(); val dups = mutableListOf<Pair<Int, String>>(); val meant = mutableListOf<Pair<Int, String>>(); val asked = mutableSetOf<Int>()
        fun repeated(row: Int, day: Long, amount: Money, name: String?): Boolean { val why = "already recorded: " + ImportDuplicates.describe(ImportDuplicates.matches(day, amount, name, seen).firstOrNull() ?: return false); return if (row in sure) { meant += row to why; false } else { dups += row to why; true } }
        preview.validRows.forEach { i ->
            val r = preview.rows[i]; val rowNo = i + 2
            fun cell(f: ImportField) = col[f]?.let { r.getOrNull(it) }.orEmpty().trim()
            val day = DateParsing.parse(cell(ImportField.DATE))!!.toEpochDay()
            val name = cell(ImportField.NAME)
            when (kind) {
                ImportKind.PAYMENTS -> {
                    val amount = Money.parse(cell(ImportField.AMOUNT))!!
                    val acc = account(cell(ImportField.ACCOUNT), accounts, default) ?: return@forEach run { skipped += rowNo to "no work account (choose a default or add an Account column)" }
                    if (repeated(rowNo, day, amount, name.ifBlank { null })) return@forEach; if (rowNo in sure) asked += payments.size
                    val w = worker(name, workers)
                    payments += PaymentEntity(projectId = projectId, workAccountId = acc.id, workerId = w?.id, contractorId = contractor(name, workers, contractors)?.id, type = PaymentType.PAYMENT, amountPaise = amount.paise, epochDay = day,
                        mode = CsvImport.mode(cell(ImportField.MODE)) ?: PaymentMode.CASH, reference = cell(ImportField.REFERENCE), payeeName = name,
                        notes = listOf(cell(ImportField.NOTE), "Imported from CSV row $rowNo").filter { it.isNotBlank() }.joinToString(" · "), createdAt = 0, updatedAt = 0)
                    seen += ImportDuplicates.Existing(-rowNo.toLong(), day, amount, name)
                }
                ImportKind.ATTENDANCE -> {
                    val w = worker(name, workers) ?: return@forEach run { skipped += rowNo to "no worker named '$name' (add the worker first)" }
                    val acc = account(cell(ImportField.ACCOUNT), accounts, default) ?: return@forEach run { skipped += rowNo to "no work account" }
                    val (status, fraction) = CsvImport.attendanceStatus(cell(ImportField.STATUS), cell(ImportField.DAYS))!!
                    if (attendance.any { it.workerId == w.id && it.workAccountId == acc.id && it.epochDay == day }) return@forEach run { dups += rowNo to "same worker and day twice in this file" }
                    if (AttendanceKey(w.id, acc.id, day) in attendanceChecks.existing) return@forEach run { dups += rowNo to "attendance already recorded for ${w.name} on this day" }
                    attendanceProblem(w, day, fraction, java.math.BigDecimal.ZERO, attendanceChecks)?.let { return@forEach run { skipped += rowNo to it } }
                    attendance += AttendanceDraft(w.id, acc.id, day, status, fraction, note = "Imported from CSV")
                }
                ImportKind.EXPENSES -> {
                    val amount = Money.parse(cell(ImportField.AMOUNT))!!
                    if (repeated(rowNo, day, amount, name.ifBlank { null })) return@forEach
                    expenses += ExpenseEntity(projectId = projectId, workAccountId = account(cell(ImportField.ACCOUNT), accounts, default)?.id, category = ExpenseCategory.MISCELLANEOUS,
                        title = cell(ImportField.NOTE).ifBlank { name.ifBlank { "Imported expense" } }, vendor = name, amountPaise = amount.paise, paidPaise = amount.paise,
                        mode = CsvImport.mode(cell(ImportField.MODE)) ?: PaymentMode.CASH, epochDay = day, billNumber = cell(ImportField.REFERENCE), notes = "Imported from CSV row $rowNo",
                        createdAt = 0, updatedAt = 0)
                    seen += ImportDuplicates.Existing(-rowNo.toLong(), day, amount, name)
                }
            }
        }
        return ImportPlan(payments, attendance, expenses, skipped, dups, meant, asked)
    }

    fun fromText(
        entries: List<ParsedEntry>, projectId: Long, account: WorkAccountEntity?, workers: List<WorkerEntity>, existing: List<ImportDuplicates.Existing>, todayEpochDay: Long,
        attendanceChecks: AttendanceChecks = AttendanceChecks(), sure: Set<Int> = emptySet(), contractors: List<ContractorEntity> = emptyList(),
    ): ImportPlan {
        val checks = attendanceChecks.copy(todayEpochDay = minOf(attendanceChecks.todayEpochDay, todayEpochDay))
        val seen = existing.toMutableList()
        val payments = mutableListOf<PaymentEntity>(); val attendance = mutableListOf<AttendanceDraft>()
        val skipped = mutableListOf<Pair<Int, String>>(); val dups = mutableListOf<Pair<Int, String>>(); val meant = mutableListOf<Pair<Int, String>>(); val asked = mutableSetOf<Int>()
        entries.forEach { e ->
            when (e) {
                is ParsedEntry.Attendance -> {
                    val w = e.workerName.value?.let { worker(it, workers) } ?: return@forEach run { skipped += e.lineNumber to "worker not recognised" }
                    val status = e.status.value ?: return@forEach run { skipped += e.lineNumber to "present / half / absent not stated" }
                    if (account == null) return@forEach run { skipped += e.lineNumber to "choose a work account" }
                    val day = e.date.value?.toEpochDay() ?: todayEpochDay
                    val fraction = e.fraction.value ?: java.math.BigDecimal(status.defaultFraction)
                    val overtime = e.overtimeHours.value ?: java.math.BigDecimal.ZERO
                    if (attendance.any { it.workerId == w.id && it.workAccountId == account.id && it.epochDay == day }) return@forEach run { dups += e.lineNumber to "same worker and day twice in this text" }
                    if (AttendanceKey(w.id, account.id, day) in checks.existing) return@forEach run { dups += e.lineNumber to "attendance already recorded for ${w.name} on this day" }
                    attendanceProblem(w, day, fraction, overtime, checks)?.let { return@forEach run { skipped += e.lineNumber to it } }
                    attendance += AttendanceDraft(w.id, account.id, day, status, fraction, overtimeHours = overtime, note = "Imported from text")
                }
                is ParsedEntry.Payment -> {
                    val amount = e.amount.value ?: return@forEach run { skipped += e.lineNumber to "no amount found" }
                    if (account == null) return@forEach run { skipped += e.lineNumber to "choose a work account" }
                    val day = e.date.value?.toEpochDay() ?: todayEpochDay
                    val name = e.payee.value
                    ImportDuplicates.matches(day, amount, name, seen).firstOrNull()?.let { val why = e.lineNumber to "already recorded: ${ImportDuplicates.describe(it)}"; if (e.lineNumber !in sure) return@forEach run { dups += why }; meant += why; asked += payments.size }
                    payments += PaymentEntity(projectId = projectId, workAccountId = account.id, workerId = name?.let { worker(it, workers) }?.id, contractorId = name?.let { contractor(it, workers, contractors) }?.id, type = PaymentType.PAYMENT,
                        amountPaise = amount.paise, epochDay = day, mode = e.mode.value ?: PaymentMode.CASH, reference = e.reference.value.orEmpty(), payeeName = name.orEmpty(),
                        notes = "Imported from text: ${e.line.take(120)}", createdAt = 0, updatedAt = 0)
                    seen += ImportDuplicates.Existing(-e.lineNumber.toLong(), day, amount, name.orEmpty())
                }
                is ParsedEntry.Measurement -> skipped += e.lineNumber to "measurements are added from a work account, not imported"
                is ParsedEntry.Unrecognised -> skipped += e.lineNumber to "not understood"
            }
        }
        return ImportPlan(payments, attendance, emptyList(), skipped, dups, meant, asked)
    }
}

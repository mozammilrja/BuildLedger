package com.buildledger.core.data.repo

import android.net.Uri
import androidx.room.withTransaction
import com.buildledger.core.common.Outcome
import com.buildledger.core.common.TimeSource
import com.buildledger.core.data.files.FileStore
import com.buildledger.core.data.reminders.ReminderScheduler
import com.buildledger.core.database.BuildLedgerDatabase
import com.buildledger.core.database.dao.SiteDao
import com.buildledger.core.database.entity.AttachmentEntity
import com.buildledger.core.database.entity.ChecklistItemEntity
import com.buildledger.core.database.entity.CuringScheduleEntity
import com.buildledger.core.database.entity.DocumentEntity
import com.buildledger.core.database.entity.ImportHistoryEntity
import com.buildledger.core.database.entity.MeasurementEntity
import com.buildledger.core.database.entity.MeasurementSectionEntity
import com.buildledger.core.database.entity.ReminderEntity
import com.buildledger.core.database.entity.SavedCalculationEntity
import com.buildledger.core.database.entity.SiteIssueEntity
import com.buildledger.core.database.entity.SiteLogEntity
import com.buildledger.core.database.entity.WorkProgressEntity
import com.buildledger.core.finance.MeasurementMath
import com.buildledger.core.model.AttachmentKind
import com.buildledger.core.model.AuditAction
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.OwnerType
import kotlinx.coroutines.flow.first
import java.io.File
import java.math.BigDecimal
import javax.inject.Inject
import javax.inject.Singleton

/** Default construction stages for the stage tracker (screen 197). */
val DEFAULT_STAGES = listOf("Excavation", "Foundation", "Plinth", "Ground floor walls", "First slab", "First floor walls", "Roof slab",
    "Plastering", "Electrical & plumbing", "Flooring & tiles", "Painting", "Finishing & handover")

@Singleton
class SiteRepository @Inject constructor(
    private val db: BuildLedgerDatabase,
    private val dao: SiteDao,
    private val ledger: LedgerRepository,
    private val rec: Recorder,
    private val time: TimeSource,
) {
    // Measurements
    fun observeMeasurements(projectId: Long) = dao.observeMeasurements(projectId)
    fun observeAccountMeasurements(accountId: Long) = dao.observeAccountMeasurements(accountId)
    fun observeMeasurement(id: Long) = dao.observeMeasurement(id)
    fun observeSections(id: Long) = dao.observeSections(id)
    fun observeProjectSections(projectId: Long) = dao.observeProjectSections(projectId)
    fun observeAccountSections(accountId: Long) = dao.observeAccountSections(accountId)

    fun quantity(sections: List<MeasurementSectionEntity>): BigDecimal = MeasurementMath.total(sections.map(FinanceRepository::section))

    suspend fun saveMeasurement(m: MeasurementEntity, sections: List<MeasurementSectionEntity>): Outcome<Long> {
        if (m.title.isBlank()) return Outcome.Invalid("title", "Name this measurement")
        if (sections.isEmpty()) return Outcome.Invalid("sections", "Add at least one dimension line")
        sections.forEach { s ->
            if (s.length.signum() <= 0 || (s.breadth?.signum() ?: 1) <= 0 || (s.height?.signum() ?: 1) <= 0 || s.count.signum() <= 0)
                return Outcome.Invalid("sections", "Dimensions and counts must be greater than 0")
        }
        val gross = MeasurementMath.gross(sections.map(FinanceRepository::section))
        val deductions = MeasurementMath.deductions(sections.map(FinanceRepository::section))
        if (deductions >= gross) return Outcome.Invalid("sections", "Deductions (${IndianFormat.quantity(deductions)}) can't exceed the gross quantity (${IndianFormat.quantity(gross)})")
        val now = time.nowMillis()
        val id = db.withTransaction {
            val id = if (m.id == 0L) dao.insertMeasurement(m.copy(createdAt = now, updatedAt = now)) else { dao.updateMeasurement(m.copy(updatedAt = now)); m.id }
            dao.clearSections(id)
            dao.insertSections(sections.mapIndexed { i, s -> s.copy(id = 0, measurementId = id, sortOrder = i) })
            rec.audit(m.projectId, Recorder.MEASUREMENT, id, if (m.id == 0L) AuditAction.CREATE else AuditAction.UPDATE,
                "Measurement ${m.title}: ${IndianFormat.quantity(gross - deductions)} ${m.unit}")
            rec.index(Recorder.MEASUREMENT, id, m.projectId, m.title, m.unit, m.notes)
            id
        }
        m.workAccountId?.let { ledger.detectDiscrepancies(m.projectId, it) }
        return Outcome.Success(id)
    }

    suspend fun deleteMeasurement(m: MeasurementEntity) {
        db.withTransaction { dao.deleteMeasurement(m); rec.unindex(Recorder.MEASUREMENT, m.id); rec.audit(m.projectId, Recorder.MEASUREMENT, m.id, AuditAction.DELETE, "Measurement ${m.title} deleted") }
        m.workAccountId?.let { ledger.detectDiscrepancies(m.projectId, it) }
    }

    // Saved calculations
    fun observeCalculations() = dao.observeCalculations()
    fun observeAccountCalculations(accountId: Long) = dao.observeAccountCalculations(accountId)
    fun observeCalculation(id: Long) = dao.observeCalculation(id)
    suspend fun calculation(id: Long) = dao.calculation(id)
    suspend fun saveCalculation(c: SavedCalculationEntity): Long {
        val now = time.nowMillis()
        val id = dao.upsertCalculation(c.copy(createdAt = if (c.id == 0L) now else c.createdAt, updatedAt = now))
        val realId = if (c.id == 0L) id else c.id
        rec.index(Recorder.CALCULATION, realId, c.projectId, c.title, c.calculatorKey, c.resultSummary)
        rec.audit(c.projectId, Recorder.CALCULATION, realId, if (c.id == 0L) AuditAction.CREATE else AuditAction.UPDATE, "Calculation saved: ${c.title}", c.resultSummary)
        return realId
    }
    suspend fun deleteCalculation(c: SavedCalculationEntity) { dao.deleteCalculation(c); rec.unindex(Recorder.CALCULATION, c.id) }

    // Progress
    fun observeProgress(projectId: Long) = dao.observeProgress(projectId)
    fun observeAccountProgress(accountId: Long) = dao.observeAccountProgress(accountId)
    suspend fun ensureStages(projectId: Long) {
        // The page of a project that was removed in the meantime must not bring stages for it, which the database would refuse.
        if (db.projectDao().observe(projectId).first() == null) return
        if (dao.progressCount(projectId) == 0) DEFAULT_STAGES.forEachIndexed { i, s ->
            dao.upsertProgress(WorkProgressEntity(projectId = projectId, stage = s, percent = 0, sortOrder = i, updatedAt = time.nowMillis()))
        }
    }
    suspend fun setProgress(p: WorkProgressEntity, percent: Int): Outcome<Unit> {
        if (percent !in 0..100) return Outcome.Invalid("percent", "Progress must be 0–100%")
        db.withTransaction {
            dao.upsertProgress(p.copy(percent = percent, completedEpochDay = if (percent == 100) time.today().toEpochDay() else null, updatedAt = time.nowMillis()))
            rec.audit(p.projectId, "progress", p.id, AuditAction.UPDATE, "${p.stage} progress set to $percent%")
        }
        return Outcome.Success(Unit)
    }
    suspend fun addStage(projectId: Long, name: String, order: Int): Outcome<Long> {
        if (name.isBlank()) return Outcome.Invalid("name", "Enter a stage name")
        return runCatching { dao.upsertProgress(WorkProgressEntity(projectId = projectId, stage = name.trim(), percent = 0, sortOrder = order, updatedAt = time.nowMillis())) }
            .fold({ Outcome.Success(it) }, { Outcome.Invalid("name", "This stage already exists") })
    }

    /** Adds a progress stage that belongs to one work account (screen 036). Stage names are unique per project. */
    suspend fun addAccountStage(projectId: Long, accountId: Long, name: String, order: Int): Outcome<Long> {
        if (name.isBlank()) return Outcome.Invalid("name", "Enter a stage name")
        if (dao.observeProgress(projectId).first().any { it.stage.equals(name.trim(), ignoreCase = true) })
            return Outcome.Invalid("name", "A stage with this name already exists in the project")
        return runCatching {
            db.withTransaction {
                val id = dao.upsertProgress(WorkProgressEntity(projectId = projectId, workAccountId = accountId, stage = name.trim(), percent = 0, sortOrder = order, updatedAt = time.nowMillis()))
                rec.audit(projectId, Recorder.ACCOUNT, accountId, AuditAction.UPDATE, "Progress stage added: ${name.trim()}")
                id
            }
        }.fold({ Outcome.Success(it) }, { Outcome.Invalid("name", "A stage with this name already exists in the project") })
    }

    // Site diary
    fun observeLogs(projectId: Long) = dao.observeLogs(projectId)
    fun observeLog(id: Long) = dao.observeLog(id)
    suspend fun saveLog(l: SiteLogEntity): Outcome<Long> {
        if (l.workDone.isBlank()) return Outcome.Invalid("workDone", "Describe the work done today")
        if (l.epochDay > time.today().toEpochDay()) return Outcome.Invalid("date", "Diary date can't be in the future")
        val duplicate = "There is already a diary entry for this date"
        // One entry per project and day (unique index): editing an entry onto another entry's date must not crash.
        dao.logOn(l.projectId, l.epochDay)?.let { other -> if (other.id != l.id) return Outcome.Invalid("date", duplicate) }
        val now = time.nowMillis()
        return try {
            Outcome.Success(db.withTransaction {
                val id = if (l.id == 0L) dao.insertLog(l.copy(createdAt = now, updatedAt = now)) else { dao.updateLog(l.copy(updatedAt = now)); l.id }
                rec.audit(l.projectId, Recorder.DIARY, id, if (l.id == 0L) AuditAction.CREATE else AuditAction.UPDATE, "Site diary ${IndianFormat.date(l.epochDay)}", l.workDone.take(80))
                rec.index(Recorder.DIARY, id, l.projectId, "Site diary ${IndianFormat.date(l.epochDay)}", l.weather, "${l.workDone} ${l.issues} ${l.materialsReceived}")
                id
            })
        } catch (e: RuntimeException) {
            // Unique (project, day) index: a concurrent save for the same date. SQLCipher may use its own exception class.
            if (e is android.database.sqlite.SQLiteConstraintException || e.javaClass.simpleName.contains("Constraint")) Outcome.Invalid("date", duplicate) else throw e
        }
    }
    suspend fun deleteLog(l: SiteLogEntity) { dao.deleteLog(l); rec.unindex(Recorder.DIARY, l.id) }

    // Snags / issues
    fun observeIssues(projectId: Long) = dao.observeIssues(projectId)
    suspend fun saveIssue(i: SiteIssueEntity): Outcome<Long> {
        if (i.title.isBlank()) return Outcome.Invalid("title", "Describe the issue")
        val now = time.nowMillis()
        return Outcome.Success(db.withTransaction {
            val id = if (i.id == 0L) dao.insertIssue(i.copy(createdAt = now, updatedAt = now)) else { dao.updateIssue(i.copy(updatedAt = now)); i.id }
            rec.audit(i.projectId, Recorder.ISSUE, id, if (i.id == 0L) AuditAction.CREATE else AuditAction.UPDATE, "Snag: ${i.title} (${i.status.label})")
            rec.index(Recorder.ISSUE, id, i.projectId, i.title, i.location, i.description)
            id
        })
    }

    // Checklists & curing
    fun observeChecklist(projectId: Long, checklist: String) = dao.observeChecklist(projectId, checklist)
    suspend fun ensureChecklist(projectId: Long, checklist: String, items: List<String>) =
        dao.insertChecklistItems(items.mapIndexed { i, s -> ChecklistItemEntity(projectId = projectId, checklist = checklist, item = s, sortOrder = i) })
    suspend fun toggleChecklist(i: ChecklistItemEntity, checked: Boolean) =
        dao.updateChecklistItem(i.copy(checked = checked, checkedEpochDay = if (checked) time.today().toEpochDay() else null))
    suspend fun addChecklistItem(projectId: Long, checklist: String, item: String, order: Int) =
        dao.insertChecklistItems(listOf(ChecklistItemEntity(projectId = projectId, checklist = checklist, item = item.trim(), sortOrder = order)))
    fun observeCuring(projectId: Long) = dao.observeCuring(projectId)
    suspend fun saveCuring(c: CuringScheduleEntity): Outcome<Long> {
        if (c.element.isBlank()) return Outcome.Invalid("element", "Name the element being cured")
        if (c.requiredDays !in 1..60) return Outcome.Invalid("days", "Curing days must be between 1 and 60")
        return Outcome.Success(if (c.id == 0L) dao.insertCuring(c) else { dao.updateCuring(c); c.id })
    }
    suspend fun markCured(c: CuringScheduleEntity, epochDay: Long) {
        val days = c.curedDays.split(',').filter { it.isNotBlank() }.map(String::toLong).toMutableSet()
        if (!days.add(epochDay)) days.remove(epochDay)
        dao.updateCuring(c.copy(curedDays = days.sorted().joinToString(",")))
    }

    // Audit / activity
    fun observeProjectAudit(projectId: Long, limit: Int = 200) = dao.observeProjectAudit(projectId, limit)
    fun observeEntityAudit(type: String, id: Long) = dao.observeEntityAudit(type, id)
    fun observeAccountHistory(accountId: Long) = dao.observeAccountHistory(accountId)
    fun observeImports() = dao.observeImports()
    suspend fun recordImport(i: ImportHistoryEntity): Long = dao.insertImport(i.copy(importedAt = time.nowMillis()))
}

@Singleton
class VaultRepository @Inject constructor(
    private val db: BuildLedgerDatabase,
    private val dao: SiteDao,
    private val files: FileStore,
    private val rec: Recorder,
    private val time: TimeSource,
) {
    fun observeAttachments(projectId: Long) = dao.observeAttachments(projectId)
    fun observeKind(projectId: Long, kind: AttachmentKind) = dao.observeAttachmentsOfKind(projectId, kind.name)
    fun observeOwned(type: OwnerType, id: Long) = dao.observeOwned(type.name, id)
    fun observeAttachment(id: Long) = dao.observeAttachment(id)
    fun observeDocuments(projectId: Long) = dao.observeDocuments(projectId)
    fun observeDocumentFor(attachmentId: Long) = dao.observeDocumentFor(attachmentId)
    fun observeBytes() = dao.observeAttachmentBytes()
    /** Where the encrypted file is; read its content with [open]. */
    fun file(a: AttachmentEntity): File = files.resolve(a.relativePath)
    fun open(a: AttachmentEntity): java.io.InputStream = files.open(file(a))

    /**
     * Copies a picked/captured file into private storage and records it. Returns the existing attachment
     * instead of a duplicate when the same file (by SHA-256) is already in the project.
     */
    suspend fun importUri(uri: Uri, projectId: Long, kind: AttachmentKind, caption: String = "", owner: Pair<OwnerType, Long>? = null, tags: String = "", group: String = ""): Outcome<Long> {
        val stored = runCatching { files.importUri(uri) }.getOrElse { return Outcome.Failure("Couldn't read the selected file: ${it.message}") }
        return record(stored, projectId, kind, caption, owner, tags, group)
    }

    suspend fun importFile(file: File, name: String, mime: String, projectId: Long, kind: AttachmentKind, caption: String = "", owner: Pair<OwnerType, Long>? = null, tags: String = "", group: String = ""): Outcome<Long> {
        val stored = runCatching { files.importFile(file, name, mime) }.getOrElse { return Outcome.Failure("Couldn't save the file: ${it.message}") }
        return record(stored, projectId, kind, caption, owner, tags, group)
    }

    private suspend fun record(stored: com.buildledger.core.data.files.StoredFile, projectId: Long, kind: AttachmentKind, caption: String, owner: Pair<OwnerType, Long>?, tags: String, group: String): Outcome<Long> {
        dao.attachmentByHash(stored.sha256, projectId)?.let { existing ->
            files.delete(stored.relativePath, stored.thumbnailPath)
            return Outcome.Success(existing.id)
        }
        val id = db.withTransaction {
            val id = dao.insertAttachment(AttachmentEntity(
                projectId = projectId, ownerType = owner?.first, ownerId = owner?.second, kind = kind,
                relativePath = stored.relativePath, thumbnailPath = stored.thumbnailPath, originalName = stored.originalName,
                mimeType = stored.mimeType, sizeBytes = stored.sizeBytes, sha256 = stored.sha256, width = stored.width, height = stored.height,
                caption = caption, tags = tags, comparisonGroup = group, takenAt = stored.takenAt ?: time.nowMillis(), createdAt = time.nowMillis(),
            ))
            rec.audit(projectId, Recorder.ATTACHMENT, id, AuditAction.CREATE, "${kind.label} added", caption)
            rec.index(Recorder.ATTACHMENT, id, projectId, caption.ifBlank { stored.originalName }, kind.label, tags)
            id
        }
        return Outcome.Success(id)
    }

    suspend fun update(a: AttachmentEntity) = db.withTransaction {
        dao.updateAttachment(a)
        rec.index(Recorder.ATTACHMENT, a.id, a.projectId, a.caption.ifBlank { a.originalName }, a.kind.label, a.tags)
    }

    suspend fun saveDocument(d: DocumentEntity): Outcome<Long> {
        if (d.title.isBlank()) return Outcome.Invalid("title", "Give the document a title")
        return Outcome.Success(db.withTransaction {
            val id = dao.upsertDocument(d.copy(createdAt = if (d.id == 0L) time.nowMillis() else d.createdAt))
            rec.index(Recorder.ATTACHMENT, d.attachmentId, d.projectId, d.title, d.partyName, d.documentNumber)
            id
        })
    }

    /** Deletes the record and its files (screen 219). */
    suspend fun delete(a: AttachmentEntity) {
        db.withTransaction {
            dao.deleteAttachment(a)
            rec.unindex(Recorder.ATTACHMENT, a.id)
            rec.audit(a.projectId, Recorder.ATTACHMENT, a.id, AuditAction.DELETE, "${a.kind.label} deleted", a.caption)
        }
        files.delete(a.relativePath, a.thumbnailPath)
    }
}

@Singleton
class ReminderRepository @Inject constructor(
    private val dao: SiteDao,
    private val scheduler: ReminderScheduler,
    private val rec: Recorder,
    private val time: TimeSource,
    private val prefs: com.buildledger.core.data.prefs.UserPreferencesRepository,
) {
    fun observeReminders() = dao.observeReminders()
    suspend fun reminder(id: Long) = dao.reminder(id)
    suspend fun save(r: ReminderEntity): Outcome<Long> {
        if (r.title.isBlank()) return Outcome.Invalid("title", "Enter what to remind you about")
        if (r.id == 0L && r.dueAt < time.nowMillis() - 60_000) return Outcome.Invalid("due", "Choose a time in the future")
        val id = if (r.id == 0L) dao.insertReminder(r.copy(createdAt = time.nowMillis())) else { dao.updateReminder(r); r.id }
        scheduler.ensureChannel()
        schedule(r.copy(id = id))
        rec.index(Recorder.REMINDER, id, r.projectId, r.title, r.category, r.notes)
        return Outcome.Success(id)
    }
    suspend fun setDone(r: ReminderEntity, done: Boolean) {
        // Schedule the updated entity: the stale one (isDone = true when reopening) would be skipped by the scheduler.
        val u = r.copy(isDone = done)
        dao.updateReminder(u)
        if (done) scheduler.cancel(u.id) else schedule(u)
    }
    suspend fun delete(r: ReminderEntity) { dao.deleteReminder(r); scheduler.cancel(r.id); rec.unindex(Recorder.REMINDER, r.id) }

    /** Schedules every pending reminder, or cancels them all while "Reminder alarms" (screen 251) is off. */
    suspend fun rescheduleAll() {
        val pending = dao.pendingReminders()
        if (prefs.current().notifyReminders) pending.forEach { scheduler.refresh(it) } else scheduler.cancelAll(pending)
    }

    /** Cancels every pending reminder alarm (before a restore swaps the database). */
    suspend fun cancelAll() = scheduler.cancelAll(dao.pendingReminders())

    private suspend fun schedule(r: ReminderEntity) { if (prefs.current().notifyReminders) scheduler.schedule(r) else scheduler.cancel(r.id) }
}

data class SearchResult(val type: String, val id: Long, val projectId: Long?, val title: String, val subtitle: String)

@Singleton
class SearchRepository @Inject constructor(private val dao: SiteDao) {
    /** Prefix full-text search over everything recorded on the device (screen 247/248). */
    suspend fun search(query: String): List<SearchResult> {
        val terms = query.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
            .map { t -> t.filter { it.isLetterOrDigit() || it == '₹' } }.filter { it.isNotEmpty() }
        if (terms.isEmpty()) return emptyList()
        val match = terms.joinToString(" ") { "$it*" }
        return runCatching { dao.search(match) }.getOrDefault(emptyList())
            .map { SearchResult(it.entityType, it.entityId.toLongOrNull() ?: 0, it.projectId.toLongOrNull(), it.title, it.subtitle) }
    }
}

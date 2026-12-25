package com.buildledger.core.database.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import com.buildledger.core.database.entity.AttachmentEntity
import com.buildledger.core.database.entity.AuditLogEntity
import com.buildledger.core.database.entity.ChecklistItemEntity
import com.buildledger.core.database.entity.CuringScheduleEntity
import com.buildledger.core.database.entity.DocumentEntity
import com.buildledger.core.database.entity.ImportHistoryEntity
import com.buildledger.core.database.entity.MeasurementEntity
import com.buildledger.core.database.entity.MeasurementSectionEntity
import com.buildledger.core.database.entity.ReminderEntity
import com.buildledger.core.database.entity.SavedCalculationEntity
import com.buildledger.core.database.entity.SearchIndexEntity
import com.buildledger.core.database.entity.SiteIssueEntity
import com.buildledger.core.database.entity.SiteLogEntity
import com.buildledger.core.database.entity.WorkProgressEntity
import kotlinx.coroutines.flow.Flow

data class SearchHit(val entityType: String, val entityId: String, val projectId: String, val title: String, val subtitle: String)

@Dao
interface SiteDao {
    // Measurements
    @Query("SELECT * FROM measurements WHERE projectId = :projectId ORDER BY epochDay DESC, id DESC") fun observeMeasurements(projectId: Long): Flow<List<MeasurementEntity>>
    @Query("SELECT * FROM measurements WHERE workAccountId = :accountId ORDER BY epochDay DESC") fun observeAccountMeasurements(accountId: Long): Flow<List<MeasurementEntity>>
    @Query("SELECT * FROM measurements WHERE workAccountId = :accountId") suspend fun accountMeasurements(accountId: Long): List<MeasurementEntity>
    @Query("SELECT * FROM measurements WHERE id = :id") fun observeMeasurement(id: Long): Flow<MeasurementEntity?>
    @Query("SELECT * FROM measurements WHERE id = :id") suspend fun measurement(id: Long): MeasurementEntity?
    @Insert suspend fun insertMeasurement(m: MeasurementEntity): Long
    @Update suspend fun updateMeasurement(m: MeasurementEntity)
    @Delete suspend fun deleteMeasurement(m: MeasurementEntity)
    @Query("SELECT * FROM measurement_sections WHERE measurementId = :id ORDER BY sortOrder, id") fun observeSections(id: Long): Flow<List<MeasurementSectionEntity>>
    @Query("SELECT * FROM measurement_sections WHERE measurementId = :id ORDER BY sortOrder, id") suspend fun sections(id: Long): List<MeasurementSectionEntity>
    @Query("SELECT s.* FROM measurement_sections s JOIN measurements m ON s.measurementId = m.id WHERE m.projectId = :projectId")
    fun observeProjectSections(projectId: Long): Flow<List<MeasurementSectionEntity>>
    @Query("SELECT s.* FROM measurement_sections s JOIN measurements m ON s.measurementId = m.id WHERE m.workAccountId = :accountId")
    fun observeAccountSections(accountId: Long): Flow<List<MeasurementSectionEntity>>
    @Insert suspend fun insertSections(s: List<MeasurementSectionEntity>)
    @Query("DELETE FROM measurement_sections WHERE measurementId = :id") suspend fun clearSections(id: Long)

    // Saved calculations
    @Query("SELECT * FROM saved_calculations ORDER BY updatedAt DESC") fun observeCalculations(): Flow<List<SavedCalculationEntity>>
    @Query("SELECT * FROM saved_calculations WHERE workAccountId = :accountId ORDER BY updatedAt DESC") fun observeAccountCalculations(accountId: Long): Flow<List<SavedCalculationEntity>>
    @Query("SELECT * FROM saved_calculations WHERE id = :id") suspend fun calculation(id: Long): SavedCalculationEntity?
    @Query("SELECT * FROM saved_calculations WHERE id = :id") fun observeCalculation(id: Long): Flow<SavedCalculationEntity?>
    @Upsert suspend fun upsertCalculation(c: SavedCalculationEntity): Long
    @Delete suspend fun deleteCalculation(c: SavedCalculationEntity)

    // Progress
    @Query("SELECT * FROM work_progress WHERE projectId = :projectId ORDER BY sortOrder, id") fun observeProgress(projectId: Long): Flow<List<WorkProgressEntity>>
    @Query("SELECT * FROM work_progress WHERE workAccountId = :accountId ORDER BY sortOrder") fun observeAccountProgress(accountId: Long): Flow<List<WorkProgressEntity>>
    @Upsert suspend fun upsertProgress(p: WorkProgressEntity): Long
    @Query("SELECT COUNT(*) FROM work_progress WHERE projectId = :projectId") suspend fun progressCount(projectId: Long): Int

    // Site diary & issues
    @Query("SELECT * FROM site_logs WHERE projectId = :projectId ORDER BY epochDay DESC") fun observeLogs(projectId: Long): Flow<List<SiteLogEntity>>
    @Query("SELECT * FROM site_logs WHERE id = :id") fun observeLog(id: Long): Flow<SiteLogEntity?>
    @Query("SELECT * FROM site_logs WHERE projectId = :projectId AND epochDay = :epochDay") suspend fun logOn(projectId: Long, epochDay: Long): SiteLogEntity?
    @Insert suspend fun insertLog(l: SiteLogEntity): Long
    @Update suspend fun updateLog(l: SiteLogEntity)
    @Delete suspend fun deleteLog(l: SiteLogEntity)
    @Query("SELECT * FROM site_issues WHERE projectId = :projectId ORDER BY status, severity DESC, reportedEpochDay DESC") fun observeIssues(projectId: Long): Flow<List<SiteIssueEntity>>
    @Query("SELECT * FROM site_issues WHERE id = :id") suspend fun siteIssue(id: Long): SiteIssueEntity?
    @Insert suspend fun insertIssue(i: SiteIssueEntity): Long
    @Update suspend fun updateIssue(i: SiteIssueEntity)
    @Query("SELECT * FROM checklist_items WHERE projectId = :projectId AND checklist = :checklist ORDER BY sortOrder, id")
    fun observeChecklist(projectId: Long, checklist: String): Flow<List<ChecklistItemEntity>>
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertChecklistItems(items: List<ChecklistItemEntity>)
    @Update suspend fun updateChecklistItem(i: ChecklistItemEntity)
    @Query("SELECT * FROM curing_schedules WHERE projectId = :projectId ORDER BY castEpochDay DESC") fun observeCuring(projectId: Long): Flow<List<CuringScheduleEntity>>
    @Insert suspend fun insertCuring(c: CuringScheduleEntity): Long
    @Update suspend fun updateCuring(c: CuringScheduleEntity)

    // Attachments & documents
    @Query("SELECT * FROM attachments WHERE projectId = :projectId ORDER BY COALESCE(takenAt, createdAt) DESC") fun observeAttachments(projectId: Long): Flow<List<AttachmentEntity>>
    @Query("SELECT * FROM attachments WHERE projectId = :projectId AND kind = :kind ORDER BY COALESCE(takenAt, createdAt) DESC")
    fun observeAttachmentsOfKind(projectId: Long, kind: String): Flow<List<AttachmentEntity>>
    @Query("SELECT * FROM attachments WHERE ownerType = :ownerType AND ownerId = :ownerId ORDER BY createdAt DESC")
    fun observeOwned(ownerType: String, ownerId: Long): Flow<List<AttachmentEntity>>
    @Query("SELECT * FROM attachments WHERE id = :id") fun observeAttachment(id: Long): Flow<AttachmentEntity?>
    @Query("SELECT * FROM attachments WHERE id = :id") suspend fun attachment(id: Long): AttachmentEntity?
    @Query("SELECT * FROM attachments") suspend fun allAttachments(): List<AttachmentEntity>
    @Query("SELECT * FROM attachments WHERE sha256 = :sha AND projectId = :projectId LIMIT 1") suspend fun attachmentByHash(sha: String, projectId: Long?): AttachmentEntity?
    @Query("SELECT COALESCE(SUM(sizeBytes), 0) FROM attachments") fun observeAttachmentBytes(): Flow<Long>
    @Insert suspend fun insertAttachment(a: AttachmentEntity): Long
    @Update suspend fun updateAttachment(a: AttachmentEntity)
    @Delete suspend fun deleteAttachment(a: AttachmentEntity)
    @Query("SELECT * FROM documents WHERE projectId = :projectId ORDER BY createdAt DESC") fun observeDocuments(projectId: Long): Flow<List<DocumentEntity>>
    @Query("SELECT * FROM documents WHERE attachmentId = :attachmentId") suspend fun documentFor(attachmentId: Long): DocumentEntity?
    @Query("SELECT * FROM documents WHERE attachmentId = :attachmentId") fun observeDocumentFor(attachmentId: Long): Flow<DocumentEntity?>
    @Upsert suspend fun upsertDocument(d: DocumentEntity): Long

    // Import history
    @Query("SELECT * FROM import_history ORDER BY importedAt DESC") fun observeImports(): Flow<List<ImportHistoryEntity>>
    @Insert suspend fun insertImport(i: ImportHistoryEntity): Long

    // Reminders
    @Query("SELECT * FROM reminders ORDER BY isDone, dueAt") fun observeReminders(): Flow<List<ReminderEntity>>
    @Query("SELECT * FROM reminders WHERE id = :id") suspend fun reminder(id: Long): ReminderEntity?
    @Query("SELECT * FROM reminders WHERE isDone = 0 AND notify = 1") suspend fun pendingReminders(): List<ReminderEntity>
    @Insert suspend fun insertReminder(r: ReminderEntity): Long
    @Update suspend fun updateReminder(r: ReminderEntity)
    @Delete suspend fun deleteReminder(r: ReminderEntity)

    // Audit
    @Insert suspend fun insertAudit(a: AuditLogEntity): Long
    @Query("SELECT * FROM audit_log WHERE projectId = :projectId OR projectId IS NULL ORDER BY timestamp DESC LIMIT :limit")
    fun observeProjectAudit(projectId: Long, limit: Int = 200): Flow<List<AuditLogEntity>>
    @Query("SELECT * FROM audit_log WHERE entityType = :type AND entityId = :id ORDER BY timestamp DESC") fun observeEntityAudit(type: String, id: Long): Flow<List<AuditLogEntity>>

    /** History of a work account: its own entries plus payments, measurements, attendance and contracts recorded against it. */
    @Query("""SELECT * FROM audit_log WHERE (entityType = 'work_account' AND entityId = :accountId)
        OR (entityType = 'payment' AND entityId IN (SELECT id FROM payments WHERE workAccountId = :accountId))
        OR (entityType = 'measurement' AND entityId IN (SELECT id FROM measurements WHERE workAccountId = :accountId))
        OR (entityType = 'attendance' AND entityId IN (SELECT id FROM attendance WHERE workAccountId = :accountId))
        OR (entityType = 'contract' AND entityId IN (SELECT id FROM contracts WHERE workAccountId = :accountId))
        ORDER BY timestamp DESC, id DESC""")
    fun observeAccountHistory(accountId: Long): Flow<List<AuditLogEntity>>
    @Query("SELECT * FROM audit_log ORDER BY timestamp DESC LIMIT :limit") fun observeRecentAudit(limit: Int = 200): Flow<List<AuditLogEntity>>

    // Full-text search
    @Insert suspend fun insertSearch(s: SearchIndexEntity)
    @Query("DELETE FROM search_index WHERE entityType = :type AND entityId = :id") suspend fun deleteSearch(type: String, id: String)
    @Query("""SELECT entityType, entityId, projectId, title, subtitle FROM search_index WHERE search_index MATCH :query LIMIT 200""")
    suspend fun search(query: String): List<SearchHit>
    @Query("DELETE FROM search_index") suspend fun clearSearch()
}

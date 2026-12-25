package com.buildledger.core.database.entity

import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.ForeignKey
import androidx.room.ForeignKey.Companion.CASCADE
import androidx.room.ForeignKey.Companion.SET_NULL
import androidx.room.Index
import androidx.room.PrimaryKey
import com.buildledger.core.model.AttachmentKind
import com.buildledger.core.model.AuditAction
import com.buildledger.core.model.ImportSource
import com.buildledger.core.model.ImportStatus
import com.buildledger.core.model.IssueSeverity
import com.buildledger.core.model.IssueStatus
import com.buildledger.core.model.OwnerType
import com.buildledger.core.model.ReminderRepeat
import java.math.BigDecimal

/**
 * A recorded measurement (e.g. Account D plaster area). Its quantity is the sum of its sections
 * (deductions subtract). A verified measurement on an area/volume/quantity account drives that account's cost.
 */
@Entity(
    tableName = "measurements",
    foreignKeys = [
        ForeignKey(ProjectEntity::class, ["id"], ["projectId"], onDelete = CASCADE),
        ForeignKey(WorkAccountEntity::class, ["id"], ["workAccountId"], onDelete = SET_NULL),
        ForeignKey(RoomEntity::class, ["id"], ["roomId"], onDelete = SET_NULL),
    ],
    indices = [Index("projectId", "epochDay"), Index("workAccountId"), Index("roomId")],
)
data class MeasurementEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: Long,
    val workAccountId: Long? = null,
    val roomId: Long? = null,
    val title: String,
    val unit: String,
    val epochDay: Long,
    /** Only verified measurements on the account count towards its cost. */
    val verified: Boolean = true,
    /** Quantity claimed by the contractor, for discrepancy checks (screen 150). */
    val claimedQuantity: BigDecimal? = null,
    val notes: String = "",
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(
    tableName = "measurement_sections",
    foreignKeys = [ForeignKey(MeasurementEntity::class, ["id"], ["measurementId"], onDelete = CASCADE)],
    indices = [Index("measurementId")],
)
data class MeasurementSectionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val measurementId: Long,
    val label: String,
    val length: BigDecimal,
    val breadth: BigDecimal? = null,
    val height: BigDecimal? = null,
    val count: BigDecimal = BigDecimal.ONE,
    /** Openings such as doors and windows; subtracted from the total. */
    val isDeduction: Boolean = false,
    val sortOrder: Int = 0,
)

@Entity(
    tableName = "saved_calculations",
    foreignKeys = [
        ForeignKey(ProjectEntity::class, ["id"], ["projectId"], onDelete = CASCADE),
        ForeignKey(WorkAccountEntity::class, ["id"], ["workAccountId"], onDelete = SET_NULL),
    ],
    indices = [Index("projectId"), Index("workAccountId"), Index("calculatorKey"), Index("updatedAt")],
)
data class SavedCalculationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: Long? = null,
    val workAccountId: Long? = null,
    val calculatorKey: String,
    val title: String,
    /** Calculator inputs as JSON (field key → exact decimal text). */
    val inputsJson: String,
    val resultSummary: String,
    val primaryResult: String = "",
    val createdAt: Long,
    val updatedAt: Long,
)

/** Stage-wise progress (Foundation, Plinth, Slab...) per project, optionally per work account. */
@Entity(
    tableName = "work_progress",
    foreignKeys = [
        ForeignKey(ProjectEntity::class, ["id"], ["projectId"], onDelete = CASCADE),
        ForeignKey(WorkAccountEntity::class, ["id"], ["workAccountId"], onDelete = CASCADE),
    ],
    indices = [Index("projectId"), Index("workAccountId"), Index(value = ["projectId", "stage"], unique = true)],
)
data class WorkProgressEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: Long,
    val workAccountId: Long? = null,
    val stage: String,
    val percent: Int,
    val plannedStartEpochDay: Long? = null,
    val plannedEndEpochDay: Long? = null,
    val completedEpochDay: Long? = null,
    val sortOrder: Int = 0,
    val notes: String = "",
    val updatedAt: Long,
    /** Not part of this house. It keeps its place and records but holds nobody up (schema v10). */
    @androidx.room.ColumnInfo(defaultValue = "0") val skipped: Boolean = false,
    val startedEpochDay: Long? = null,
    @androidx.room.ColumnInfo(defaultValue = "0") val budgetPaise: Long = 0,
    /** Usual length, for planning dates; 0 = not known. */
    @androidx.room.ColumnInfo(defaultValue = "0") val days: Int = 0,
)

@Entity(
    tableName = "site_logs",
    foreignKeys = [ForeignKey(ProjectEntity::class, ["id"], ["projectId"], onDelete = CASCADE)],
    indices = [Index(value = ["projectId", "epochDay"], unique = true)],
)
data class SiteLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: Long,
    val epochDay: Long,
    val weather: String = "",
    val headcount: Int = 0,
    val workDone: String,
    val materialsReceived: String = "",
    val visitors: String = "",
    val issues: String = "",
    val createdAt: Long,
    val updatedAt: Long,
    /** v7: work stage or account the entry is about (screen 199), free text; empty when not linked. */
    @androidx.room.ColumnInfo(defaultValue = "") val stage: String = "",
)

@Entity(
    tableName = "site_issues",
    foreignKeys = [
        ForeignKey(ProjectEntity::class, ["id"], ["projectId"], onDelete = CASCADE),
        ForeignKey(WorkAccountEntity::class, ["id"], ["workAccountId"], onDelete = SET_NULL),
    ],
    indices = [Index("projectId", "status"), Index("workAccountId")],
)
data class SiteIssueEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: Long,
    val workAccountId: Long? = null,
    val title: String,
    val description: String = "",
    val location: String = "",
    val severity: IssueSeverity = IssueSeverity.MEDIUM,
    val status: IssueStatus = IssueStatus.OPEN,
    val assignee: String = "",
    val reportedEpochDay: Long,
    val dueEpochDay: Long? = null,
    val resolvedEpochDay: Long? = null,
    val createdAt: Long,
    val updatedAt: Long,
    /** What is to be done, and who checked that it helped (schema v11). */
    @androidx.room.ColumnInfo(defaultValue = "") val correctiveAction: String = "",
    @androidx.room.ColumnInfo(defaultValue = "") val checkedBy: String = "",
)

/** Quality inspection and site checklist items (screens 171, 202). */
@Entity(
    tableName = "checklist_items",
    foreignKeys = [ForeignKey(ProjectEntity::class, ["id"], ["projectId"], onDelete = CASCADE)],
    indices = [Index("projectId", "checklist"), Index(value = ["projectId", "checklist", "item"], unique = true)],
)
data class ChecklistItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: Long,
    val checklist: String,
    val item: String,
    val checked: Boolean = false,
    val checkedEpochDay: Long? = null,
    val remark: String = "",
    val sortOrder: Int = 0,
)

/** Concrete/plaster curing tracker (screen 201). */
@Entity(
    tableName = "curing_schedules",
    foreignKeys = [ForeignKey(ProjectEntity::class, ["id"], ["projectId"], onDelete = CASCADE)],
    indices = [Index("projectId")],
)
data class CuringScheduleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: Long,
    val element: String,
    val castEpochDay: Long,
    val requiredDays: Int,
    /** Comma-separated epoch days on which curing was done. */
    val curedDays: String = "",
    val notes: String = "",
)

/**
 * A file stored in app-private storage. [relativePath] is under filesDir/attachments; the original content URI
 * is never kept, so files survive the source being deleted.
 */
@Entity(
    tableName = "attachments",
    foreignKeys = [ForeignKey(ProjectEntity::class, ["id"], ["projectId"], onDelete = CASCADE)],
    indices = [Index("projectId", "kind"), Index("ownerType", "ownerId"), Index("sha256")],
)
data class AttachmentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: Long? = null,
    val ownerType: OwnerType? = null,
    val ownerId: Long? = null,
    val kind: AttachmentKind,
    val relativePath: String,
    val thumbnailPath: String? = null,
    val originalName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val sha256: String,
    val width: Int? = null,
    val height: Int? = null,
    val caption: String = "",
    val tags: String = "",
    val location: String = "",
    /** "before" / "after" pairing key for comparisons (screen 210). */
    val comparisonGroup: String = "",
    val takenAt: Long? = null,
    val createdAt: Long,
)

/** Business metadata for bills, drawings and agreements stored as attachments. */
@Entity(
    tableName = "documents",
    foreignKeys = [
        ForeignKey(AttachmentEntity::class, ["id"], ["attachmentId"], onDelete = CASCADE),
        ForeignKey(ProjectEntity::class, ["id"], ["projectId"], onDelete = CASCADE),
    ],
    indices = [Index(value = ["attachmentId"], unique = true), Index("projectId")],
)
data class DocumentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val attachmentId: Long,
    val projectId: Long,
    val title: String,
    val documentNumber: String = "",
    val partyName: String = "",
    val amountPaise: Long? = null,
    val epochDay: Long? = null,
    val revision: String = "",
    val signed: Boolean = false,
    val notes: String = "",
    val createdAt: Long,
)

@Entity(
    tableName = "import_history",
    foreignKeys = [ForeignKey(ProjectEntity::class, ["id"], ["projectId"], onDelete = CASCADE)],
    indices = [Index("projectId"), Index("importedAt")],
)
data class ImportHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: Long,
    val source: ImportSource,
    val fileName: String = "",
    val status: ImportStatus,
    val recordsCreated: Int,
    val recordsSkipped: Int,
    val duplicatesFound: Int = 0,
    val summary: String = "",
    val importedAt: Long,
)

@Entity(
    tableName = "reminders",
    foreignKeys = [ForeignKey(ProjectEntity::class, ["id"], ["projectId"], onDelete = CASCADE)],
    indices = [Index("projectId"), Index("dueAt"), Index("isDone")],
)
data class ReminderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: Long? = null,
    val title: String,
    val notes: String = "",
    val category: String = "General",
    val dueAt: Long,
    val repeat: ReminderRepeat = ReminderRepeat.NONE,
    val notify: Boolean = true,
    val isDone: Boolean = false,
    val createdAt: Long,
)

/** Append-only history of user changes, shown on History tabs and the activity feed. */
@Entity(tableName = "audit_log", indices = [Index("entityType", "entityId"), Index("timestamp"), Index("projectId")])
data class AuditLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: Long? = null,
    val entityType: String,
    val entityId: Long,
    val action: AuditAction,
    val summary: String,
    val detail: String = "",
    val timestamp: Long,
)

/** Local full-text search index, maintained by repositories on every write. */
@Fts4
@Entity(tableName = "search_index")
data class SearchIndexEntity(
    val entityType: String,
    val entityId: String,
    val projectId: String,
    val title: String,
    val subtitle: String,
    val body: String,
)

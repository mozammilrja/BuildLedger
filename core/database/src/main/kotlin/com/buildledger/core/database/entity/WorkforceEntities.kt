package com.buildledger.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.ForeignKey.Companion.CASCADE
import androidx.room.ForeignKey.Companion.NO_ACTION
import androidx.room.ForeignKey.Companion.SET_NULL
import androidx.room.Index
import androidx.room.PrimaryKey
import com.buildledger.core.model.AttendanceStatus
import com.buildledger.core.model.PricingMethod
import com.buildledger.core.model.WageBasis
import com.buildledger.core.model.WorkerKind
import com.buildledger.core.model.WorkerRole
import java.math.BigDecimal

@Entity(tableName = "contractors", indices = [Index("isActive"), Index("name")])
data class ContractorEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val firmName: String = "",
    val phone: String = "",
    val trade: String = "",
    val address: String = "",
    val gstin: String = "",
    val isActive: Boolean = true,
    val notes: String = "",
    val createdAt: Long,
    val updatedAt: Long,
    /** v3: contact person at the contractor's firm (screens 048/049). */
    @ColumnInfo(defaultValue = "") val contactPerson: String = "",
    /** v3: usual pricing basis for this contractor's work (per sq ft, lump sum, item-wise); null = not set. */
    val defaultPricing: PricingMethod? = null,
)

@Entity(
    tableName = "worker_groups",
    foreignKeys = [ForeignKey(ContractorEntity::class, ["id"], ["contractorId"], onDelete = SET_NULL)],
    indices = [Index("contractorId"), Index(value = ["name"], unique = true)],
)
data class WorkerGroupEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val contractorId: Long? = null,
    val createdAt: Long,
)

@Entity(
    tableName = "workers",
    foreignKeys = [
        ForeignKey(ContractorEntity::class, ["id"], ["contractorId"], onDelete = SET_NULL),
        ForeignKey(WorkerGroupEntity::class, ["id"], ["groupId"], onDelete = SET_NULL),
    ],
    indices = [Index("contractorId"), Index("groupId"), Index("isActive"), Index("role"), Index("name")],
)
data class WorkerEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val phone: String = "",
    val role: WorkerRole,
    val wageBasis: WageBasis = WageBasis.DAILY,
    val contractorId: Long? = null,
    val groupId: Long? = null,
    val isActive: Boolean = true,
    val deactivatedReason: String = "",
    val joinedEpochDay: Long? = null,
    val notes: String = "",
    val createdAt: Long,
    val updatedAt: Long,
    /** What the user calls this kind of worker, when it is none of the known ones: "Putty mistri". Then [role] is LABOUR or OTHER and says what the wages count as. Added in schema v13. */
    @ColumnInfo(defaultValue = "") val trade: String = "",
)

/** What this worker does, as it is shown everywhere. */
val WorkerEntity.kind: WorkerKind get() = WorkerKind.of(role, trade)

/**
 * Wage rates over time. A new row is added whenever a rate changes; old rows are never edited,
 * and attendance captures the rate that applied on its date.
 */
@Entity(
    tableName = "rate_history",
    foreignKeys = [ForeignKey(WorkerEntity::class, ["id"], ["workerId"], onDelete = CASCADE)],
    indices = [Index(value = ["workerId", "effectiveFromEpochDay"], unique = true)],
)
data class RateHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val workerId: Long,
    val dailyRatePaise: Long,
    val hourlyRatePaise: Long = 0,
    val overtimeRatePerHourPaise: Long = 0,
    val effectiveFromEpochDay: Long,
    val reason: String = "",
    val createdAt: Long,
)

@Entity(
    tableName = "worker_assignments",
    foreignKeys = [
        ForeignKey(WorkerEntity::class, ["id"], ["workerId"], onDelete = CASCADE),
        ForeignKey(WorkAccountEntity::class, ["id"], ["workAccountId"], onDelete = CASCADE),
    ],
    indices = [Index("workAccountId"), Index(value = ["workerId", "workAccountId", "fromEpochDay"], unique = true)],
)
data class WorkerAssignmentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val workerId: Long,
    val workAccountId: Long,
    val fromEpochDay: Long,
    val toEpochDay: Long? = null,
)

/**
 * One worker's attendance on one day for one work account. Overtime lives on the same row
 * (overtimeHours + captured overtime rate). Rates are snapshots, so later rate changes don't alter history.
 */
@Entity(
    tableName = "attendance",
    foreignKeys = [
        ForeignKey(ProjectEntity::class, ["id"], ["projectId"], onDelete = CASCADE),
        ForeignKey(WorkerEntity::class, ["id"], ["workerId"], onDelete = NO_ACTION, deferred = true),
        ForeignKey(WorkAccountEntity::class, ["id"], ["workAccountId"], onDelete = NO_ACTION, deferred = true),
    ],
    indices = [
        Index("projectId", "epochDay"), Index("workAccountId", "epochDay"),
        Index(value = ["workerId", "workAccountId", "epochDay"], unique = true),
    ],
)
data class AttendanceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: Long,
    val workerId: Long,
    val workAccountId: Long,
    val epochDay: Long,
    val status: AttendanceStatus,
    val fraction: BigDecimal,
    val wageBasis: WageBasis = WageBasis.DAILY,
    val hours: BigDecimal = BigDecimal.ZERO,
    val overtimeHours: BigDecimal = BigDecimal.ZERO,
    val dailyRatePaise: Long,
    val hourlyRatePaise: Long = 0,
    val overtimeRatePerHourPaise: Long = 0,
    /** True when the day is already covered by a fixed contract and must not become an extra charge. */
    val includedInContract: Boolean = false,
    val note: String = "",
    val createdAt: Long,
    val updatedAt: Long,
)

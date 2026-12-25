package com.buildledger.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.ForeignKey.Companion.CASCADE
import androidx.room.ForeignKey.Companion.SET_NULL
import androidx.room.Index
import androidx.room.PrimaryKey
import com.buildledger.core.model.FundingKind
import com.buildledger.core.model.OwnerType
import java.math.BigDecimal

// Schema v10: construction journey, funding and loans. A stage itself is a row of work_progress.

/** Which stage a work account, purchase or expense belongs to. Each belongs to one at most, so the stages' costs can be added up. */
@Entity(
    tableName = "stage_links",
    foreignKeys = [ForeignKey(ProjectEntity::class, ["id"], ["projectId"], onDelete = CASCADE), ForeignKey(WorkProgressEntity::class, ["id"], ["stageId"], onDelete = CASCADE)],
    indices = [Index("stageId"), Index(value = ["projectId", "targetType", "targetId"], unique = true)],
)
data class StageLinkEntity(@PrimaryKey(autoGenerate = true) val id: Long = 0, val projectId: Long, val stageId: Long, val targetType: OwnerType, val targetId: Long, val createdAt: Long)

/** [stageId] can begin only when [dependsOnId] is finished. */
@Entity(
    tableName = "stage_dependencies",
    foreignKeys = [ForeignKey(WorkProgressEntity::class, ["id"], ["stageId"], onDelete = CASCADE), ForeignKey(WorkProgressEntity::class, ["id"], ["dependsOnId"], onDelete = CASCADE)],
    indices = [Index("dependsOnId"), Index(value = ["stageId", "dependsOnId"], unique = true)],
)
data class StageDependencyEntity(@PrimaryKey(autoGenerate = true) val id: Long = 0, val stageId: Long, val dependsOnId: Long)

@Entity(tableName = "stage_milestones", foreignKeys = [ForeignKey(WorkProgressEntity::class, ["id"], ["stageId"], onDelete = CASCADE)], indices = [Index("stageId")])
data class StageMilestoneEntity(@PrimaryKey(autoGenerate = true) val id: Long = 0, val stageId: Long, val title: String, val dueEpochDay: Long? = null, val doneEpochDay: Long? = null, val createdAt: Long)

/** Material a stage will need. A plan only: it changes neither stock nor money. */
@Entity(
    tableName = "stage_materials",
    foreignKeys = [ForeignKey(WorkProgressEntity::class, ["id"], ["stageId"], onDelete = CASCADE), ForeignKey(MaterialEntity::class, ["id"], ["materialId"], onDelete = SET_NULL)],
    indices = [Index("stageId"), Index("materialId")],
)
data class StageMaterialEntity(@PrimaryKey(autoGenerate = true) val id: Long = 0, val stageId: Long, val materialId: Long? = null, val name: String, val quantity: BigDecimal, val unit: String, val neededByEpochDay: Long? = null, val createdAt: Long)

/** Where the money for the house comes from. Money coming in is never income of a work account and never lowers a cost. */
@Entity(tableName = "funding_sources", foreignKeys = [ForeignKey(ProjectEntity::class, ["id"], ["projectId"], onDelete = CASCADE)], indices = [Index("projectId")])
data class FundingSourceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val projectId: Long, val kind: FundingKind, val name: String, val plannedPaise: Long, val expectedEpochDay: Long? = null, val notes: String = "", val createdAt: Long, val updatedAt: Long,
)

@Entity(tableName = "funding_receipts", foreignKeys = [ForeignKey(FundingSourceEntity::class, ["id"], ["sourceId"], onDelete = CASCADE)], indices = [Index("sourceId")])
data class FundingReceiptEntity(@PrimaryKey(autoGenerate = true) val id: Long = 0, val sourceId: Long, val amountPaise: Long, val epochDay: Long, val note: String = "", val createdAt: Long)

/** The terms of a loan; the money received from it are the receipts of its source. */
@Entity(tableName = "loans", foreignKeys = [ForeignKey(FundingSourceEntity::class, ["id"], ["sourceId"], onDelete = CASCADE)], indices = [Index("sourceId", unique = true)])
data class LoanEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val sourceId: Long, val sanctionedPaise: Long, val annualRateBp: Int, val months: Int, val firstEmiEpochDay: Long,
    /** As agreed with the bank; 0 = calculated. */
    @ColumnInfo(defaultValue = "0") val emiPaise: Long = 0, val createdAt: Long, val updatedAt: Long,
)

/** Paid to the bank. Never part of the building's cost: interest is shown on its own. */
@Entity(tableName = "loan_payments", foreignKeys = [ForeignKey(LoanEntity::class, ["id"], ["loanId"], onDelete = CASCADE)], indices = [Index("loanId")])
data class LoanPaymentEntity(@PrimaryKey(autoGenerate = true) val id: Long = 0, val loanId: Long, val kind: String, val epochDay: Long, val amountPaise: Long, val interestPaise: Long, val principalPaise: Long, val note: String = "", val createdAt: Long)

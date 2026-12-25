package com.buildledger.core.database.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.ForeignKey.Companion.CASCADE
import androidx.room.ForeignKey.Companion.NO_ACTION
import androidx.room.ForeignKey.Companion.SET_NULL
import androidx.room.Index
import androidx.room.PrimaryKey
import com.buildledger.core.model.AdjustmentKind
import com.buildledger.core.model.ChargeKind
import com.buildledger.core.model.ContractStatus
import com.buildledger.core.model.ContractType
import com.buildledger.core.model.ExpenseCategory
import com.buildledger.core.model.PaymentMode
import com.buildledger.core.model.PaymentType
import com.buildledger.core.model.ReconciliationStatus
import com.buildledger.core.model.ReconciliationType
import com.buildledger.core.model.VerificationStatus
import java.math.BigDecimal

@Entity(
    tableName = "contracts",
    foreignKeys = [
        ForeignKey(ProjectEntity::class, ["id"], ["projectId"], onDelete = CASCADE),
        ForeignKey(WorkAccountEntity::class, ["id"], ["workAccountId"], onDelete = SET_NULL),
        ForeignKey(ContractorEntity::class, ["id"], ["contractorId"], onDelete = SET_NULL),
    ],
    indices = [Index("projectId"), Index("workAccountId"), Index("contractorId"), Index("status")],
)
data class ContractEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: Long,
    val workAccountId: Long? = null,
    val contractorId: Long? = null,
    val title: String,
    val type: ContractType,
    val amountPaise: Long,
    val retentionPercentBp: Int = 0,
    val startEpochDay: Long? = null,
    val endEpochDay: Long? = null,
    val status: ContractStatus = ContractStatus.ACTIVE,
    /** When true, attendance on the linked work account is covered by this contract and creates no extra cost. */
    val coversLabourAttendance: Boolean = true,
    val scope: String = "",
    val terms: String = "",
    val terminationReason: String = "",
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(
    tableName = "contract_milestones",
    foreignKeys = [ForeignKey(ContractEntity::class, ["id"], ["contractId"], onDelete = CASCADE)],
    indices = [Index("contractId")],
)
data class ContractMilestoneEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val contractId: Long,
    val title: String,
    val amountPaise: Long,
    val dueEpochDay: Long? = null,
    val completedEpochDay: Long? = null,
    val sortOrder: Int = 0,
)

/** Extra work / variation orders on top of the agreed scope (e.g. "Front design plaster ₹15,000"). */
@Entity(
    tableName = "additional_work",
    foreignKeys = [
        ForeignKey(WorkAccountEntity::class, ["id"], ["workAccountId"], onDelete = CASCADE),
        ForeignKey(ContractEntity::class, ["id"], ["contractId"], onDelete = SET_NULL),
    ],
    indices = [Index("workAccountId"), Index("contractId")],
)
data class AdditionalWorkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val workAccountId: Long,
    val contractId: Long? = null,
    val title: String,
    val quantity: BigDecimal? = null,
    val unit: String = "",
    val ratePaise: Long = 0,
    val amountPaise: Long,
    val epochDay: Long,
    val approved: Boolean = true,
    val notes: String = "",
    val createdAt: Long,
)

/** Miscellaneous cost lines on a work account (transport, equipment rental...) that aren't attendance or measurement based. */
@Entity(
    tableName = "charges",
    foreignKeys = [ForeignKey(WorkAccountEntity::class, ["id"], ["workAccountId"], onDelete = CASCADE)],
    indices = [Index("workAccountId")],
)
data class ChargeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val workAccountId: Long,
    val kind: ChargeKind,
    val description: String,
    val amountPaise: Long,
    val epochDay: Long,
    val createdAt: Long,
)

/**
 * Discounts, deductions, penalties, bonuses and retention holdbacks on a work account.
 * v4: a RETENTION holdback may name the contract / milestone it was withheld from. Holdback rows are never changed by a
 * release; releases are separate rows in `retention_releases`. [releasedEpochDay] is legacy (pre-v4 full releases were
 * migrated into release rows) and is ignored by the engine.
 */
@Entity(
    tableName = "adjustments",
    foreignKeys = [
        ForeignKey(WorkAccountEntity::class, ["id"], ["workAccountId"], onDelete = CASCADE),
        ForeignKey(ContractEntity::class, ["id"], ["contractId"], onDelete = NO_ACTION, deferred = true),
        ForeignKey(ContractMilestoneEntity::class, ["id"], ["milestoneId"], onDelete = NO_ACTION, deferred = true),
    ],
    indices = [Index("workAccountId"), Index("contractId"), Index("milestoneId")],
)
data class AdjustmentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val workAccountId: Long,
    val kind: AdjustmentKind,
    val amountPaise: Long,
    val reason: String,
    val epochDay: Long,
    val releasedEpochDay: Long? = null,
    val createdAt: Long,
    val contractId: Long? = null,
    val milestoneId: Long? = null,
)

/**
 * v4: an append-only release of (part of) a retention holdback. Never updated or deleted on its own; deleting the
 * holdback or contract with releases is blocked (deferred NO ACTION); deleting the work account (only ever done as part
 * of deleting the whole project) cascades.
 * [operationId] is generated once per release request and is unique, so retries, double taps and restarts can't release twice.
 */
@Entity(
    tableName = "retention_releases",
    foreignKeys = [
        ForeignKey(AdjustmentEntity::class, ["id"], ["holdbackId"], onDelete = NO_ACTION, deferred = true),
        ForeignKey(WorkAccountEntity::class, ["id"], ["workAccountId"], onDelete = CASCADE),
        ForeignKey(ContractEntity::class, ["id"], ["contractId"], onDelete = NO_ACTION, deferred = true),
        ForeignKey(ContractMilestoneEntity::class, ["id"], ["milestoneId"], onDelete = NO_ACTION, deferred = true),
    ],
    indices = [Index(value = ["operationId"], unique = true), Index("holdbackId"), Index("workAccountId"), Index("contractId"), Index("milestoneId")],
)
data class RetentionReleaseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val holdbackId: Long,
    val workAccountId: Long,
    val contractId: Long? = null,
    val milestoneId: Long? = null,
    val amountPaise: Long,
    val epochDay: Long,
    val note: String = "",
    val operationId: String,
    val createdAt: Long,
)

/**
 * Every money movement: payments, advances, refunds and reversals. Rows are never hard-deleted once used;
 * deletion sets [deletedAt] and a reversal row references the payment it cancels, so history is preserved.
 * Exactly one of workAccountId / supplierId identifies the account (enforced by the repository).
 */
@Entity(
    tableName = "payments",
    foreignKeys = [
        ForeignKey(ProjectEntity::class, ["id"], ["projectId"], onDelete = CASCADE),
        ForeignKey(WorkAccountEntity::class, ["id"], ["workAccountId"], onDelete = NO_ACTION, deferred = true),
        ForeignKey(SupplierEntity::class, ["id"], ["supplierId"], onDelete = NO_ACTION, deferred = true),
        ForeignKey(WorkerEntity::class, ["id"], ["workerId"], onDelete = SET_NULL),
        ForeignKey(ContractorEntity::class, ["id"], ["contractorId"], onDelete = SET_NULL),
        ForeignKey(PaymentEntity::class, ["id"], ["reversesPaymentId"], onDelete = NO_ACTION, deferred = true),
    ],
    indices = [
        Index("projectId", "epochDay"), Index("workAccountId"), Index("supplierId"), Index("workerId"),
        Index("contractorId"), Index("reversesPaymentId"), Index("verification"),
    ],
)
data class PaymentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: Long,
    val workAccountId: Long? = null,
    val supplierId: Long? = null,
    val workerId: Long? = null,
    val contractorId: Long? = null,
    val type: PaymentType,
    val amountPaise: Long,
    val epochDay: Long,
    val mode: PaymentMode,
    val reference: String = "",
    val payeeName: String = "",
    val verification: VerificationStatus = VerificationStatus.VERIFIED,
    val reversesPaymentId: Long? = null,
    val notes: String = "",
    val receiptAttachmentId: Long? = null,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long? = null,
    val deleteReason: String = "",
)

/**
 * Schema v5: which worker or contractor received (part of) a payment. Append-only — rows are never updated or deleted;
 * a correction appends signed [deltaPaise] rows, and [targetPaise] records the recipient's amount after that operation.
 * [recipientKey] is "W:<workerId>" or "C:<contractorId>"; (operationId, recipientKey) is unique, so an operation can't be
 * applied twice. Allocations never create payments or costs (see core/finance PaymentAllocations.kt).
 */
@Entity(
    tableName = "payment_recipient_allocations",
    foreignKeys = [
        ForeignKey(PaymentEntity::class, ["id"], ["paymentId"], onDelete = CASCADE),
        ForeignKey(WorkerEntity::class, ["id"], ["workerId"], onDelete = NO_ACTION, deferred = true),
        ForeignKey(ContractorEntity::class, ["id"], ["contractorId"], onDelete = NO_ACTION, deferred = true),
    ],
    indices = [Index(value = ["operationId", "recipientKey"], unique = true), Index("paymentId"), Index("workAccountId"), Index("workerId"), Index("contractorId")],
)
data class PaymentRecipientAllocationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val paymentId: Long,
    /** Copy of the payment's account at allocation time, for account-level queries. */
    val workAccountId: Long? = null,
    val workerId: Long? = null,
    val contractorId: Long? = null,
    val recipientKey: String,
    val deltaPaise: Long,
    val targetPaise: Long,
    val operationId: String,
    val reason: String = "",
    val createdAt: Long,
)

/** How a payment is split across milestones or purchases within the same account. */
@Entity(
    tableName = "payment_allocations",
    foreignKeys = [
        ForeignKey(PaymentEntity::class, ["id"], ["paymentId"], onDelete = CASCADE),
        ForeignKey(ContractMilestoneEntity::class, ["id"], ["milestoneId"], onDelete = SET_NULL),
        ForeignKey(PurchaseEntity::class, ["id"], ["purchaseId"], onDelete = SET_NULL),
    ],
    indices = [Index("paymentId"), Index("milestoneId"), Index("purchaseId")],
)
data class PaymentAllocationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val paymentId: Long,
    val milestoneId: Long? = null,
    val purchaseId: Long? = null,
    val amountPaise: Long,
)

/** Recovery of an advance against later wages; keeps advance history auditable. */
@Entity(
    tableName = "advance_recoveries",
    foreignKeys = [ForeignKey(PaymentEntity::class, ["id"], ["advancePaymentId"], onDelete = CASCADE)],
    indices = [Index("advancePaymentId")],
)
data class AdvanceRecoveryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val advancePaymentId: Long,
    val amountPaise: Long,
    val epochDay: Long,
    val note: String = "",
    val createdAt: Long,
)

/**
 * Standalone project expenses (transport, permits, tea...). An expense linked to a purchase is informational only,
 * because the purchase already counts as cost (no double counting).
 */
@Entity(
    tableName = "expenses",
    foreignKeys = [
        ForeignKey(ProjectEntity::class, ["id"], ["projectId"], onDelete = CASCADE),
        ForeignKey(WorkAccountEntity::class, ["id"], ["workAccountId"], onDelete = SET_NULL),
        ForeignKey(PurchaseEntity::class, ["id"], ["linkedPurchaseId"], onDelete = SET_NULL),
    ],
    indices = [Index("projectId", "epochDay"), Index("workAccountId"), Index("linkedPurchaseId"), Index("category")],
)
data class ExpenseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: Long,
    val workAccountId: Long? = null,
    val category: ExpenseCategory,
    val title: String,
    val vendor: String = "",
    val amountPaise: Long,
    val paidPaise: Long,
    val mode: PaymentMode = PaymentMode.CASH,
    val epochDay: Long,
    val linkedPurchaseId: Long? = null,
    val billNumber: String = "",
    val notes: String = "",
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(
    tableName = "reconciliation_issues",
    foreignKeys = [
        ForeignKey(ProjectEntity::class, ["id"], ["projectId"], onDelete = CASCADE),
        ForeignKey(WorkAccountEntity::class, ["id"], ["workAccountId"], onDelete = CASCADE),
    ],
    indices = [Index("projectId", "status"), Index("workAccountId"), Index(value = ["workAccountId", "type", "fingerprint"], unique = true)],
)
data class ReconciliationIssueEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: Long,
    val workAccountId: Long? = null,
    val type: ReconciliationType,
    val status: ReconciliationStatus = ReconciliationStatus.OPEN,
    val amountPaise: Long,
    val description: String,
    /** Stable key of the finding (e.g. sorted payment ids) so re-detection doesn't duplicate rows. */
    val fingerprint: String,
    val relatedPaymentIds: String = "",
    val resolutionNote: String = "",
    val detectedAt: Long,
    val resolvedAt: Long? = null,
)

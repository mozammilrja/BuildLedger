package com.buildledger.core.data.repo

import androidx.room.withTransaction
import com.buildledger.core.common.Outcome
import com.buildledger.core.common.TimeSource
import com.buildledger.core.database.BuildLedgerDatabase
import com.buildledger.core.database.dao.AllocationDao
import com.buildledger.core.database.dao.LedgerDao
import com.buildledger.core.database.entity.PaymentEntity
import com.buildledger.core.database.entity.PaymentRecipientAllocationEntity
import com.buildledger.core.finance.AllocatablePayment
import com.buildledger.core.finance.AllocationEntry
import com.buildledger.core.finance.AllocationMath
import com.buildledger.core.finance.Recipient
import com.buildledger.core.finance.RecipientKind
import com.buildledger.core.model.AuditAction
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Explicit payment allocations (schema v5): which workers / contractor received a payment. Validation and the append
 * run in one Room write transaction (SQLite serialises writers), so two concurrent operations can never together exceed
 * the payment. Allocations never create payments or costs.
 */
@Singleton
class AllocationRepository @Inject constructor(
    private val db: BuildLedgerDatabase,
    private val dao: AllocationDao,
    private val ledger: LedgerDao,
    private val rec: Recorder,
    private val time: TimeSource,
) {
    fun observePayment(paymentId: Long) = dao.observePayment(paymentId)
    fun observeProject(projectId: Long) = dao.observeProject(projectId)

    /** A new id for one allocation request; callers keep it (SavedStateHandle) so a retry reuses it. */
    fun newOperationId(): String = UUID.randomUUID().toString()

    /** Who may receive (part of) [p]: people linked to its account, plus the worker / contractor named on it. */
    suspend fun eligible(p: PaymentEntity): Set<Recipient> = buildSet {
        p.workAccountId?.let { a ->
            dao.accountWorkers(a).forEach { add(Recipient.worker(it)) }
            dao.accountContractors(a).forEach { add(Recipient.contractor(it)) }
        }
        p.workerId?.let { add(Recipient.worker(it)) }
        p.contractorId?.let { add(Recipient.contractor(it)) }
    }

    /**
     * Sets the amounts of the listed recipients on a payment (0 removes one). Appends delta rows; never edits history.
     * The same [operationId] with the same details returns the existing rows; with different details it's rejected.
     */
    suspend fun allocate(paymentId: Long, targets: Map<Recipient, Money>, reason: String, operationId: String): Outcome<List<Long>> = db.withTransaction {
        val p = ledger.payment(paymentId)
        val all = dao.forPayment(paymentId).map(::entry)
        val sameOp = dao.byOperation(operationId).map(::entry)
        val payment = p?.let { AllocatablePayment(it.id, it.workAccountId, it.type, Money(it.amountPaise), it.deletedAt == null && dao.liveReversals(it.id) == 0) }
        when (val c = AllocationMath.validate(payment, p?.let { eligible(it) } ?: emptySet(), targets, reason, operationId, sameOp, all)) {
            is AllocationMath.Check.AlreadyApplied -> Outcome.Success(c.entryIds)
            is AllocationMath.Check.Rejected -> Outcome.Invalid("allocation", c.reason)
            is AllocationMath.Check.Ok -> {
                val ids = insert(p!!, c.changes, operationId, reason.trim())
                rec.audit(p.projectId, Recorder.PAYMENT, p.id, AuditAction.UPDATE, "Payment allocation " +
                    c.changes.joinToString { (r, _, t) -> "${r.key} → ${IndianFormat.rupees(t)}" }, reason.trim())
                Outcome.Success(ids)
            }
        }
    }

    private suspend fun insert(p: PaymentEntity, changes: List<Triple<Recipient, Money, Money>>, operationId: String, reason: String): List<Long> =
        dao.insert(changes.map { (r, delta, target) -> row(p, r, delta, target, operationId, reason, time.nowMillis()) })

    companion object {
        fun entry(e: PaymentRecipientAllocationEntity) = AllocationEntry(
            e.id, e.paymentId, Recipient.parse(e.recipientKey) ?: Recipient.worker(e.workerId ?: 0), Money(e.deltaPaise), Money(e.targetPaise), e.operationId, e.reason, e.createdAt)

        fun row(p: PaymentEntity, r: Recipient, delta: Money, target: Money, operationId: String, reason: String, now: Long) = PaymentRecipientAllocationEntity(
            paymentId = p.id, workAccountId = p.workAccountId,
            workerId = r.id.takeIf { r.kind == RecipientKind.WORKER }, contractorId = r.id.takeIf { r.kind == RecipientKind.CONTRACTOR },
            recipientKey = r.key, deltaPaise = delta.paise, targetPaise = target.paise, operationId = operationId, reason = reason, createdAt = now)

        /** The recipient named directly on a payment form (worker first, else contractor). */
        fun direct(p: PaymentEntity): Recipient? = p.workerId?.let { Recipient.worker(it) } ?: p.contractorId?.let { Recipient.contractor(it) }
    }
}

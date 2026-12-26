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
import com.buildledger.core.model.PaymentType
import com.buildledger.core.model.sumOfMoney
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

    /** The people linked to a work: who worked on it or is assigned to it, its contractor and their workers. */
    private suspend fun peopleOf(accountId: Long): Set<Recipient> = (dao.accountWorkers(accountId).map(Recipient::worker) + dao.accountContractors(accountId).map(Recipient::contractor)).toSet()
    /** The same with their names. */
    suspend fun named(accountId: Long): List<Pair<Recipient, String>> = peopleOf(accountId).map { it to name(it) }

    /** Who may receive (part of) [p]: people linked to its account, plus the worker / contractor named on it. */
    suspend fun eligible(p: PaymentEntity): Set<Recipient> = p.workAccountId?.let { peopleOf(it) }.orEmpty() + setOfNotNull(p.workerId?.let(Recipient::worker), p.contractorId?.let(Recipient::contractor))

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
                rec.audit(p.projectId, Recorder.PAYMENT, p.id, AuditAction.UPDATE, (if (p.type == PaymentType.REFUND) "Returned by " else "Received by ") +
                    c.changes.map { (r, _, t) -> "${name(r)} ${IndianFormat.rupees(t)}" }.joinToString(), reason.trim())
                Outcome.Success(ids)
            }
        }
    }

    private suspend fun name(r: Recipient): String = when (r.kind) { RecipientKind.WORKER -> db.workforceDao().worker(r.id)?.name; RecipientKind.CONTRACTOR -> db.workforceDao().contractor(r.id)?.name } ?: r.key

    /** What [give] did with one payment, so that it can be taken back. */
    data class Given(val paymentId: Long, val to: Recipient, val before: Money, val amount: Money)

    /** Gives what is still open of a payment to one person; what others have of it stays theirs. A second time there is nothing left to give. */
    suspend fun give(paymentId: Long, to: Recipient): Outcome<Given> = db.withTransaction {
        val p = ledger.payment(paymentId) ?: return@withTransaction Outcome.Failure("Payment not found")
        val now = AllocationMath.current(dao.forPayment(paymentId).map(::entry), paymentId); val before = now[to] ?: Money.ZERO; val open = Money(p.amountPaise) - now.values.sumOfMoney { it }
        if (!open.isPositive) return@withTransaction Outcome.Invalid("allocation", "Nothing of this payment is open any more")
        when (val r = allocate(paymentId, mapOf(to to before + open), if (before.isPositive) "The rest went to the same person" else "", newOperationId())) {
            is Outcome.Success -> Outcome.Success(Given(paymentId, to, before, open)); is Outcome.Invalid -> r; is Outcome.Failure -> r }
    }

    /** Undoes [give], unless the payment was changed since. The history keeps both. */
    suspend fun takeBack(g: Given): Outcome<List<Long>> = db.withTransaction {
        if (AllocationMath.current(dao.forPayment(g.paymentId).map(::entry), g.paymentId)[g.to] != g.before + g.amount) Outcome.Invalid("allocation", "This payment was changed meanwhile")
        else allocate(g.paymentId, mapOf(g.to to g.before), "Taken back", newOperationId())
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

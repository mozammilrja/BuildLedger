package com.buildledger.core.finance

import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import com.buildledger.core.model.PaymentType
import com.buildledger.core.model.sumOfMoney

/*
 * Explicit payment allocations (schema v5).
 *
 * A payment is recorded once against an account. Allocations say which worker(s) or contractor that money went to; they
 * never create a payment or a cost and never change an account balance. Worker-level "paid" figures come only from
 * allocations — an account-level payment is never spread across workers automatically. Whatever is not allocated stays
 * visible as unallocated.
 *
 * The allocation table is append-only: every operation adds signed delta rows (with the recipient's target amount after
 * the operation), so corrections keep the full history. A recipient's current amount on a payment is the sum of its
 * deltas. Allocations of a deleted or reversed payment stop counting together with the payment; they stay on record.
 */

enum class RecipientKind(val code: String) { WORKER("W"), CONTRACTOR("C") }

data class Recipient(val kind: RecipientKind, val id: Long) {
    /** Stored form ("W:12", "C:3"); unique together with the operation id. */
    val key: String get() = "${kind.code}:$id"

    companion object {
        fun worker(id: Long) = Recipient(RecipientKind.WORKER, id)
        fun contractor(id: Long) = Recipient(RecipientKind.CONTRACTOR, id)
        fun parse(key: String): Recipient? {
            val (k, v) = key.split(":").takeIf { it.size == 2 } ?: return null
            val kind = RecipientKind.entries.firstOrNull { it.code == k } ?: return null
            return v.toLongOrNull()?.let { Recipient(kind, it) }
        }
    }
}

/** One stored allocation row: [delta] changes the recipient's amount on the payment to [target]. */
data class AllocationEntry(
    val id: Long,
    val paymentId: Long,
    val recipient: Recipient,
    val delta: Money,
    val target: Money,
    val operationId: String,
    val reason: String = "",
    val createdAt: Long = 0,
)

/** The payment as allocation rules see it. [effective] is false once it is deleted or reversed. */
data class AllocatablePayment(val id: Long, val accountId: Long?, val type: PaymentType, val amount: Money, val effective: Boolean)

/** Allocated and unallocated money of one account, signed like the engine's "paid" (refunds negative). */
data class AllocationBalance(val netRecorded: Money, val allocated: Money, val unallocated: Money)

object AllocationMath {
    sealed interface Check {
        /** Rows to append: recipient → (delta, target). */
        data class Ok(val changes: List<Triple<Recipient, Money, Money>>) : Check
        data class AlreadyApplied(val entryIds: List<Long>) : Check
        data class Rejected(val reason: String) : Check
    }

    /** Current amount per recipient on one payment (zero amounts dropped). */
    fun current(entries: List<AllocationEntry>, paymentId: Long): Map<Recipient, Money> =
        entries.filter { it.paymentId == paymentId }.groupBy { it.recipient }
            .mapValues { (_, l) -> l.sumOfMoney { it.delta } }.filterValues { it.paise != 0L }

    /** The one who got all of a payment, or null when it is shared or something of it is open. */
    fun wholeTo(amount: Money, given: Map<Recipient, Money>): Recipient? = given.entries.singleOrNull { it.value == amount }?.key

    fun allocated(entries: List<AllocationEntry>, paymentId: Long): Money = current(entries, paymentId).values.sumOfMoney { it }

    fun unallocated(p: AllocatablePayment, entries: List<AllocationEntry>): Money = p.amount - allocated(entries, p.id)

    /** Payment types whose money can be attributed to a person: payments and advances (to them), refunds (from them). */
    fun allocatable(type: PaymentType) = type == PaymentType.PAYMENT || type == PaymentType.ADVANCE || type == PaymentType.REFUND

    /**
     * Validates one allocation operation. [targets] are the amounts the listed recipients should have on the payment
     * afterwards (others unchanged; 0 removes a recipient). Run inside the write transaction with fresh [entries].
     */
    fun validate(
        payment: AllocatablePayment?,
        eligible: Set<Recipient>,
        targets: Map<Recipient, Money>,
        reason: String,
        operationId: String,
        sameOperation: List<AllocationEntry>,
        entries: List<AllocationEntry>,
    ): Check {
        if (operationId.isBlank()) return Check.Rejected("Missing operation id")
        if (sameOperation.isNotEmpty()) {
            // A retry of an applied operation: same payment and the same resulting amounts for the recipients it changed.
            val before = if (payment == null) emptyMap() else current(entries.filterNot { it.operationId == operationId }, payment.id)
            val changedTargets = targets.filter { (r, t) -> (before[r] ?: Money.ZERO) != t }
            val same = payment != null && sameOperation.all { it.paymentId == payment.id } &&
                sameOperation.associate { it.recipient to it.target } == changedTargets
            return if (same) Check.AlreadyApplied(sameOperation.map { it.id }) else Check.Rejected("This allocation was already recorded with different details")
        }
        if (payment == null) return Check.Rejected("Payment not found")
        if (payment.type == PaymentType.REVERSAL) return Check.Rejected("A reversal entry can't be allocated")
        if (!allocatable(payment.type)) return Check.Rejected("${payment.type.label} entries can't be allocated to a person")
        if (!payment.effective) return Check.Rejected("This payment is deleted or reversed, so its allocations no longer count")
        if (targets.isEmpty()) return Check.Rejected("Choose who received the money")
        if (targets.values.any { it.isNegative }) return Check.Rejected("Amounts can't be negative")
        targets.keys.firstOrNull { it !in eligible }?.let { return Check.Rejected("That ${if (it.kind == RecipientKind.WORKER) "worker" else "contractor"} isn't linked to this payment's account") }
        val now = current(entries, payment.id)
        val after = (now + targets).filterValues { it.paise != 0L }
        val total = after.values.sumOfMoney { it }
        if (total > payment.amount) return Check.Rejected(
            "Allocations would total ${IndianFormat.rupees(total)}, more than the payment of ${IndianFormat.rupees(payment.amount)}. " +
                "Unallocated now: ${IndianFormat.rupees(payment.amount - now.values.sumOfMoney { it })}")
        val changes = targets.mapNotNull { (r, t) -> val cur = now[r] ?: Money.ZERO; if (cur == t) null else Triple(r, t - cur, t) }
        if (changes.isEmpty()) return Check.Rejected("Nothing to change")
        val correcting = changes.any { (r, _, _) -> (now[r] ?: Money.ZERO).isPositive }
        if (correcting && reason.isBlank()) return Check.Rejected("Give a reason for correcting an allocation")
        return Check.Ok(changes)
    }

    /**
     * Worker-level payment lines from allocations: one line per (payment, worker) with the worker's current amount and the
     * payment's type and status. Lines of payments that no longer count are marked deleted, so [WorkforceMath.paid]
     * ignores them while history screens can still show them.
     */
    fun workerPayments(payments: List<Pair<PaymentLine, Long?>>, entries: List<AllocationEntry>): List<WorkerPayment> {
        val effective = FinancialEngine.effectivePayments(payments.map { it.first }).map { it.id }.toSet()
        val byId = payments.associateBy { it.first.id }
        return entries.groupBy { it.paymentId to it.recipient }.mapNotNull { (key, l) ->
            val (pid, r) = key
            if (r.kind != RecipientKind.WORKER) return@mapNotNull null
            val (line, account) = byId[pid] ?: return@mapNotNull null
            val amount = l.sumOfMoney { it.delta }
            if (amount.paise == 0L) null
            else WorkerPayment(r.id, account, line.copy(amount = amount, deleted = line.deleted || pid !in effective))
        }.sortedWith(compareBy({ it.line.epochDay }, { it.line.id }))
    }

    /** Lines for one recipient (worker or contractor), same rules as [workerPayments]. */
    fun recipientLines(recipient: Recipient, payments: List<PaymentLine>, entries: List<AllocationEntry>): List<PaymentLine> {
        val effective = FinancialEngine.effectivePayments(payments).map { it.id }.toSet()
        val byId = payments.associateBy { it.id }
        return entries.filter { it.recipient == recipient }.groupBy { it.paymentId }.mapNotNull { (pid, l) ->
            val line = byId[pid] ?: return@mapNotNull null
            val amount = l.sumOfMoney { it.delta }
            if (amount.paise == 0L) null else line.copy(amount = amount, deleted = line.deleted || pid !in effective)
        }
    }

    /**
     * Allocated vs unallocated money of one account's payments, signed like the engine's total paid (payments and
     * advances positive, refunds negative; deleted and reversed payments excluded). allocated + unallocated == netRecorded.
     */
    fun balance(payments: List<PaymentLine>, entries: List<AllocationEntry>): AllocationBalance {
        val eff = FinancialEngine.effectivePayments(payments).filter { allocatable(it.type) }
        fun sign(t: PaymentType, m: Money) = if (t == PaymentType.REFUND) -m else m
        val net = eff.sumOfMoney { sign(it.type, it.amount) }
        // One pass over the entries (not one scan per payment): allocated amount per payment.
        val byPayment = HashMap<Long, Long>(entries.size)
        entries.forEach { e -> byPayment[e.paymentId] = (byPayment[e.paymentId] ?: 0L) + e.delta.paise }
        val alloc = eff.sumOfMoney { sign(it.type, Money(byPayment[it.id] ?: 0L)) }
        return AllocationBalance(net, alloc, net - alloc)
    }
}

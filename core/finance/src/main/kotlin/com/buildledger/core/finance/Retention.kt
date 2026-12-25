package com.buildledger.core.finance

import com.buildledger.core.model.Money
import com.buildledger.core.model.sumOfMoney

/*
 * Retention (holdback) accounting. A holdback is money the owner keeps back from a contractor until the defects period ends;
 * a release makes part or all of it payable again. Both are bookkeeping on what is *payable*, never on cost:
 *   - holdbacks and releases never change construction cost or contract value,
 *   - a release is not a payment (the actual payment is recorded separately when the money changes hands),
 *   - releases are append-only rows referencing their holdback; nothing is overwritten.
 */

/** One holdback on an account (from `adjustments`, kind RETENTION). */
data class Holdback(val id: Long, val amount: Money, val contractId: Long? = null, val milestoneId: Long? = null)

/** One append-only release of (part of) a holdback (from `retention_releases`). */
data class RetentionRelease(val id: Long, val holdbackId: Long, val amount: Money, val epochDay: Long, val operationId: String)

data class RetentionPosition(
    val contractValue: Money,
    val earnedValue: Money,
    val totalRetention: Money,
    val releasedRetention: Money,
    val actualPaid: Money,
) {
    /** Remaining held retention = total retention − released retention. */
    val heldRetention: Money get() = (totalRetention - releasedRetention).coerceAtLeastZero()
    /** Unearned contract value = contract value − earned value. */
    val unearnedValue: Money get() = (contractValue - earnedValue).coerceAtLeastZero()
    /** Cumulative payable = earned value − remaining held retention. */
    val cumulativePayable: Money get() = (earnedValue - heldRetention).coerceAtLeastZero()
    /** Payable-now outstanding = max(0, cumulative payable − actual payments). */
    val payableNowOutstanding: Money get() = (cumulativePayable - actualPaid).coerceAtLeastZero()
    /** Earned outstanding = max(0, earned value − actual payments). */
    val earnedOutstanding: Money get() = (earnedValue - actualPaid).coerceAtLeastZero()
    /** Paid beyond earned value: an advance (if more work is coming) or an overpayment to verify. */
    val paidBeyondEarned: Money get() = (actualPaid - earnedValue).coerceAtLeastZero()
    val isSettled: Boolean get() = earnedValue == contractValue && actualPaid == contractValue && heldRetention.isZero
}

object RetentionMath {
    fun releasedFor(holdbackId: Long, releases: List<RetentionRelease>): Money = releases.filter { it.holdbackId == holdbackId }.sumOfMoney { it.amount }

    fun remaining(holdback: Holdback, releases: List<RetentionRelease>): Money = (holdback.amount - releasedFor(holdback.id, releases)).coerceAtLeastZero()

    fun position(contractValue: Money, earnedValue: Money, holdbacks: List<Holdback>, releases: List<RetentionRelease>, actualPaid: Money): RetentionPosition {
        val ids = holdbacks.map { it.id }.toSet()
        val released = holdbacks.sumOfMoney { h -> minOf(releasedFor(h.id, releases), h.amount) } // never more than was held
        return RetentionPosition(contractValue, earnedValue, holdbacks.sumOfMoney { it.amount }, released, actualPaid)
            .also { require(releases.all { it.holdbackId in ids }) { "Release references an unknown holdback" } }
    }

    sealed interface Check {
        data object Ok : Check
        /** The same operation id was already applied with the same details: return the existing release. */
        data class AlreadyApplied(val existing: RetentionRelease) : Check
        data class Rejected(val reason: String) : Check
    }

    /**
     * Validates a release request against the current state (called inside the database transaction).
     * [holdback] null = the holdback doesn't exist; [expectedContractId] guards against releasing another contract's holdback.
     */
    fun validate(
        holdback: Holdback?,
        expectedContractId: Long?,
        amount: Money,
        operationId: String,
        existingForOperation: RetentionRelease?,
        releases: List<RetentionRelease>,
    ): Check {
        if (operationId.isBlank()) return Check.Rejected("Missing operation id")
        if (existingForOperation != null) {
            return if (holdback != null && existingForOperation.holdbackId == holdback.id && existingForOperation.amount == amount) Check.AlreadyApplied(existingForOperation)
            else Check.Rejected("This release request id was already used for a different release")
        }
        if (holdback == null) return Check.Rejected("The retention holdback doesn't exist")
        if (expectedContractId != null && holdback.contractId != null && holdback.contractId != expectedContractId)
            return Check.Rejected("This holdback belongs to a different contract")
        if (amount.isZero) return Check.Rejected("Enter an amount greater than ₹0")
        if (amount.isNegative) return Check.Rejected("Release amount can't be negative")
        val left = remaining(holdback, releases)
        if (left.isZero) return Check.Rejected("This holdback is already fully released")
        if (amount > left) return Check.Rejected("Only ${left} of this holdback is still held")
        return Check.Ok
    }
}

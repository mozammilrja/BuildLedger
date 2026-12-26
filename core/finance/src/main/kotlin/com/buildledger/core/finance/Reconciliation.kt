package com.buildledger.core.finance

import com.buildledger.core.model.Money
import com.buildledger.core.model.PaymentType
import com.buildledger.core.model.PricingMethod
import com.buildledger.core.model.ReconciliationType
import com.buildledger.core.model.sumOfMoney
import java.math.BigDecimal

/** A discrepancy found by the detector. The user resolves it explicitly; nothing is corrected silently. */
data class Finding(
    val type: ReconciliationType,
    val accountId: Long,
    val amount: Money,
    val description: String,
    val paymentIds: List<Long> = emptyList(),
)

object ReconciliationDetector {
    /** Payments of the same amount on the same account within this many days are flagged as possible duplicates, unless they name different people. */
    const val DUPLICATE_WINDOW_DAYS = 7L

    fun duplicatePayments(accountId: Long, payments: List<PaymentLine>): List<Finding> {
        val live = FinancialEngine.effectivePayments(payments).filter { it.type == PaymentType.PAYMENT || it.type == PaymentType.ADVANCE }
        val findings = mutableListOf<Finding>()
        val seen = mutableSetOf<Long>()
        val sorted = live.sortedWith(compareBy({ it.epochDay }, { it.id }))
        // Only equal amounts can match, and each list is in order of date: a ledger with thousands of payments is checked at once.
        val sameAmount = sorted.groupBy { it.amount }; val position = HashMap<Money, Int>()
        for (i in sorted.indices) {
            val list = sameAmount.getValue(sorted[i].amount); val at = position.merge(sorted[i].amount, 1, Int::plus)!! - 1
            if (sorted[i].id in seen) continue
            var group: List<PaymentLine> = ArrayList<PaymentLine>().also { g -> var k = at; while (k < list.size && list[k].epochDay - sorted[i].epochDay <= DUPLICATE_WINDOW_DAYS) g += list[k++] }
            // Two workers get the same wage on the same day. Only when everybody is named: a payment without a name may be anybody's.
            if (group.all { it.person != null }) group = group.filter { it.person == sorted[i].person }
            if (group.size > 1) {
                group.forEach { seen += it.id }
                findings += Finding(
                    type = ReconciliationType.DUPLICATE_PAYMENT,
                    accountId = accountId,
                    amount = sorted[i].amount,
                    description = "${group.size} payments of ${sorted[i].amount} within $DUPLICATE_WINDOW_DAYS days",
                    paymentIds = group.map { it.id },
                )
            }
        }
        return findings
    }

    fun detect(input: AccountInputs): List<Finding> {
        val summary = FinancialEngine.summarize(input)
        val findings = mutableListOf<Finding>()
        if (summary.overpayment.isPositive) {
            findings += Finding(
                ReconciliationType.OVERPAYMENT, input.accountId, summary.overpayment,
                "Recorded payments ${summary.totalPaid} exceed recorded cost ${summary.totalCost} by ${summary.overpayment}",
                FinancialEngine.effectivePayments(input.payments).map { it.id },
            )
        }
        findings += duplicatePayments(input.accountId, input.payments)
        return findings
    }
}

/** Splits one payment across the open dues of a single account, oldest first. Never crosses accounts. */
object PaymentAllocator {
    data class Due(val id: Long, val label: String, val amount: Money, val alreadyPaid: Money)
    data class Allocation(val dueId: Long, val amount: Money)
    data class Result(val allocations: List<Allocation>, val unallocated: Money)

    fun allocate(payment: Money, dues: List<Due>): Result {
        require(!payment.isNegative) { "Payment cannot be negative" }
        var remaining = payment
        val out = mutableListOf<Allocation>()
        for (due in dues) {
            if (!remaining.isPositive) break
            val open = (due.amount - due.alreadyPaid).coerceAtLeastZero()
            if (!open.isPositive) continue
            val take = if (remaining < open) remaining else open
            out += Allocation(due.id, take)
            remaining -= take
        }
        return Result(out, remaining)
    }
}

object SupplierAccounts {
    /** A supplier account behaves like a fixed account whose cost is the sum of its delivered purchases. */
    fun inputs(supplierId: Long, name: String, purchaseTotals: List<Money>, payments: List<PaymentLine>) = AccountInputs(
        accountId = supplierId, name = name, pricing = PricingMethod.FIXED,
        contractAmount = purchaseTotals.sumOfMoney { it }, payments = payments,
    )
}

/** [categoryId] is the work category the line belongs to (0 = not a category), so screens can edit its budget. */
data class BudgetLine(val label: String, val budget: Money, val actual: Money, val categoryId: Long = 0) {
    val variance: Money get() = budget - actual
    val usedPercent: Int get() = if (budget.paise <= 0) 0 else ((actual.paise * 100) / budget.paise).toInt()
    val isOverBudget: Boolean get() = actual > budget && budget.isPositive
}

/** Stock is always derived from movements; consumption never adds cost (rule 4). */
object InventoryMath {
    data class Movement(val signedQuantity: BigDecimal)
    fun stock(movements: List<BigDecimal>): BigDecimal = movements.fold(BigDecimal.ZERO) { a, b -> a + b }
    fun isLow(stock: BigDecimal, minimum: BigDecimal): Boolean = minimum.signum() > 0 && stock < minimum
    /** Wastage percent = damaged / received × 100, rounded to 1 decimal place. */
    fun wastagePercent(damaged: BigDecimal, received: BigDecimal): BigDecimal =
        if (received.signum() == 0) BigDecimal.ZERO
        else damaged.multiply(BigDecimal(100)).divide(received, 1, java.math.RoundingMode.HALF_UP)
    /** Purchase line cost: quantity × rate, rounded to the paisa. */
    fun lineCost(quantity: BigDecimal, rate: Money): Money = rate.times(quantity)
}

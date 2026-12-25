package com.buildledger.feature.expenses

import com.buildledger.core.database.entity.ContractMilestoneEntity
import com.buildledger.core.database.entity.ExpenseEntity
import com.buildledger.core.finance.PaymentAllocator
import com.buildledger.core.model.ExpenseCategory
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import com.buildledger.core.model.sumOfMoney
import java.math.BigDecimal
import java.math.RoundingMode

/*
 * Pure logic for the expense and contract screens (091–105): filters, category totals, milestone validation and
 * how much of each milestone the account's payments cover. Balances themselves always come from the FinancialEngine.
 */

// ------------------------------------------------------------------ 103 filter

/** Expense filter chosen on 103 and applied on 091 (stored in 091's saved state as one string). [accountId] −1 = general overhead. */
data class ExpenseFilter(
    val category: ExpenseCategory? = null,
    val accountId: Long = 0,
    val fromEpochDay: Long? = null,
    val toEpochDay: Long? = null,
) {
    val isActive: Boolean get() = this != ExpenseFilter()

    fun matches(e: ExpenseEntity): Boolean =
        (category == null || e.category == category) &&
            when { accountId == 0L -> true; accountId < 0 -> e.workAccountId == null; else -> e.workAccountId == accountId } &&
            (fromEpochDay == null || e.epochDay >= fromEpochDay) && (toEpochDay == null || e.epochDay <= toEpochDay)

    fun encode(): String = "c=${category?.name.orEmpty()};a=$accountId;f=${fromEpochDay ?: ""};u=${toEpochDay ?: ""}"

    companion object {
        const val KEY = "expenses.filter"
        fun decode(s: String?): ExpenseFilter {
            if (s.isNullOrBlank()) return ExpenseFilter()
            val m = s.split(';').mapNotNull { p -> p.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap()
            return ExpenseFilter(ExpenseCategory.entries.firstOrNull { it.name == m["c"] }, m["a"]?.toLongOrNull() ?: 0, m["f"]?.toLongOrNull(), m["u"]?.toLongOrNull())
        }
    }
}

// ------------------------------------------------------------------ 095 breakdown

data class CategoryShare(val category: ExpenseCategory, val amount: Money, val count: Int, val percent: Int)

/**
 * Standalone site expenses per category, biggest first. Expenses linked to a purchase are left out: the purchase
 * already counts as cost. Percentages are whole numbers that add up to 100 (largest remainder, integer arithmetic).
 */
fun categoryBreakdown(expenses: List<ExpenseEntity>): List<CategoryShare> {
    val standalone = expenses.filter { it.linkedPurchaseId == null }
    val total = standalone.sumOfMoney { Money(it.amountPaise) }
    val groups = standalone.groupBy { it.category }.map { (c, l) -> Triple(c, l.sumOfMoney { Money(it.amountPaise) }, l.size) }.sortedByDescending { it.second }
    if (!total.isPositive) return groups.map { CategoryShare(it.first, it.second, it.third, 0) }
    val scaled = groups.map { it.second.paise * 100 }
    val floors = scaled.map { (it / total.paise).toInt() }.toMutableList()
    var left = 100 - floors.sum()
    scaled.indices.sortedByDescending { scaled[it] % total.paise }.forEach { if (left > 0) { floors[it]++; left-- } }
    return groups.mapIndexed { i, g -> CategoryShare(g.first, g.second, g.third, floors[i]) }
}

// ------------------------------------------------------------------ 097/099 milestones

/** A milestone row being edited on 097/099. [amount] is the text the user typed. */
data class MilestoneDraft(val id: Long = 0, val title: String = "", val amount: String = "", val dueEpochDay: Long? = null, val completedEpochDay: Long? = null)

/** Per-row and overall milestone errors. Milestones must add up exactly to the contract value. */
fun milestoneErrors(value: Money?, drafts: List<MilestoneDraft>): Map<String, String> = buildMap {
    if (drafts.isEmpty()) { put("milestones", "Add at least one milestone"); return@buildMap }
    drafts.forEachIndexed { i, d ->
        if (d.title.isBlank()) put("m${i}_title", "Name this milestone")
        val a = Money.parse(d.amount)
        if (a == null || !a.isPositive) put("m${i}_amount", "Enter an amount greater than ₹0")
    }
    val sum = drafts.mapNotNull { Money.parse(it.amount) }.sumOfMoney { it }
    if (value != null && value.isPositive && sum != value) {
        val gap = if (sum < value) "${IndianFormat.rupees(value - sum)} short" else "${IndianFormat.rupees(sum - value)} over"
        put("milestones", "Milestones add up to ${IndianFormat.rupees(sum)}, not the contract value ${IndianFormat.rupees(value)} ($gap)")
    }
}

/** Share of the contract value, e.g. "40%" (one decimal when needed), using exact decimals. */
fun shareOf(part: Money, total: Money): String {
    if (total.paise <= 0) return "—"
    val p = BigDecimal.valueOf(part.paise * 100).divide(BigDecimal.valueOf(total.paise), 1, RoundingMode.HALF_UP).stripTrailingZeros()
    return p.toPlainString() + "%"
}

enum class CoverageStatus(val label: String) { PAID("Paid"), PART_PAID("Part paid"), PENDING("Pending") }

data class MilestoneCoverage(val milestone: ContractMilestoneEntity, val covered: Money) {
    val status: CoverageStatus get() = when {
        covered >= Money(milestone.amountPaise) -> CoverageStatus.PAID
        covered.isPositive -> CoverageStatus.PART_PAID
        else -> CoverageStatus.PENDING
    }
}

/**
 * How much of each milestone the account's total paid covers, filling milestones in their order with [PaymentAllocator]
 * (oldest first, inside this one account). Any overpayment beyond the last milestone is not spread anywhere else.
 */
fun milestoneCoverage(paid: Money, milestones: List<ContractMilestoneEntity>): List<MilestoneCoverage> {
    val ordered = milestones.sortedWith(compareBy({ it.sortOrder }, { it.id }))
    val res = PaymentAllocator.allocate(paid.coerceAtLeastZero(), ordered.map { PaymentAllocator.Due(it.id, it.title, Money(it.amountPaise), Money.ZERO) })
    val by = res.allocations.associate { it.dueId to it.amount }
    return ordered.map { MilestoneCoverage(it, by[it.id] ?: Money.ZERO) }
}

/** Holdback percent text ("5", "2.5") → basis points (500, 250); null when it isn't a number with at most 2 decimals. */
fun percentToBp(text: String): Int? {
    if (text.isBlank()) return 0
    val v = text.trim().removeSuffix("%").trim().toBigDecimalOrNull() ?: return null
    if (v.signum() < 0 || v.stripTrailingZeros().scale() > 2) return null
    return v.movePointRight(2).setScale(0, RoundingMode.UNNECESSARY).toInt()
}

fun bpToPercent(bp: Int): String = BigDecimal.valueOf(bp.toLong(), 2).stripTrailingZeros().toPlainString()

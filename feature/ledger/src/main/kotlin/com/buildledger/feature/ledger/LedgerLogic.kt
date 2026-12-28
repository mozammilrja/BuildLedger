package com.buildledger.feature.ledger

import com.buildledger.core.data.repo.FinanceRepository
import com.buildledger.core.data.repo.ProjectLedger
import com.buildledger.core.database.entity.AdvanceRecoveryEntity
import com.buildledger.core.database.entity.ExpenseEntity
import com.buildledger.core.database.entity.PaymentEntity
import com.buildledger.core.database.entity.SupplierEntity
import com.buildledger.core.database.entity.WorkAccountEntity
import com.buildledger.core.finance.AccountSummary
import com.buildledger.core.finance.AttendanceFact
import com.buildledger.core.finance.FinancialEngine
import com.buildledger.core.finance.MeasurementMath
import com.buildledger.core.model.AdjustmentKind
import com.buildledger.core.model.ContractStatus
import com.buildledger.core.model.ContractType
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import com.buildledger.core.model.PaymentMode
import com.buildledger.core.model.PaymentType
import com.buildledger.core.model.PricingMethod
import com.buildledger.core.model.VerificationStatus
import com.buildledger.core.model.sumOfMoney
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId

/*
 * Pure ledger logic for screens 071–088 (no Android, no database access). Every balance still comes from the
 * FinancialEngine: these helpers only order, group and filter records, and the account statement is reconciled
 * to the engine's summary so its closing balance always equals the engine balance.
 */

// ------------------------------------------------------------------ 085 filter

enum class VerificationFilter(val label: String) { VERIFIED("Verified"), UNVERIFIED("Unverified only") }

/** Transaction filter chosen on 085 and applied on 072. Stored in 072's saved state as one encoded string. */
data class LedgerFilter(
    val workAccountId: Long = 0,
    val supplierId: Long = 0,
    val mode: PaymentMode? = null,
    val type: PaymentType? = null,
    val verification: VerificationFilter? = null,
    val fromEpochDay: Long? = null,
    val toEpochDay: Long? = null,
) {
    val isActive: Boolean get() = this != LedgerFilter()
    val count: Int get() = listOf(workAccountId > 0 || supplierId > 0, mode != null, type != null, verification != null, fromEpochDay != null || toEpochDay != null).count { it }

    fun matches(p: PaymentEntity): Boolean =
        (workAccountId <= 0 || p.workAccountId == workAccountId) &&
            (supplierId <= 0 || p.supplierId == supplierId) &&
            (mode == null || p.mode == mode) &&
            (type == null || p.type == type) &&
            when (verification) {
                null -> true
                VerificationFilter.VERIFIED -> p.verification == VerificationStatus.VERIFIED
                VerificationFilter.UNVERIFIED -> p.verification != VerificationStatus.VERIFIED
            } &&
            (fromEpochDay == null || p.epochDay >= fromEpochDay) &&
            (toEpochDay == null || p.epochDay <= toEpochDay)

    fun encode(): String = listOf(
        "w=$workAccountId", "s=$supplierId", "m=${mode?.name.orEmpty()}", "t=${type?.name.orEmpty()}",
        "v=${verification?.name.orEmpty()}", "f=${fromEpochDay ?: ""}", "u=${toEpochDay ?: ""}",
    ).joinToString(";")

    companion object {
        const val KEY = "ledger.filter"

        fun decode(s: String?): LedgerFilter {
            if (s.isNullOrBlank()) return LedgerFilter()
            val m = s.split(';').mapNotNull { part -> part.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap()
            return LedgerFilter(
                workAccountId = m["w"]?.toLongOrNull() ?: 0, supplierId = m["s"]?.toLongOrNull() ?: 0,
                mode = PaymentMode.entries.firstOrNull { it.name == m["m"] }, type = PaymentType.entries.firstOrNull { it.name == m["t"] },
                verification = VerificationFilter.entries.firstOrNull { it.name == m["v"] },
                fromEpochDay = m["f"]?.toLongOrNull(), toEpochDay = m["u"]?.toLongOrNull(),
            )
        }
    }
}

/** Free-text search on 072: payee, account, reference, notes, or the amount ("8650", "8,650", "₹8,650"). */
fun matchesQuery(p: PaymentEntity, accountLabel: String, payee: String, query: String): Boolean {
    val q = query.trim().lowercase()
    if (q.isEmpty()) return true
    val number = q.filterNot { it == '₹' || it == ',' || it == ' ' }
    if (number.isNotEmpty() && number.all { it.isDigit() || it == '.' }) {
        val plain = IndianFormat.rupees(Money(p.amountPaise), symbol = false).replace(",", "")
        if (plain.startsWith(number.trimEnd('.'))) return true
    }
    return listOf(payee, accountLabel, p.reference, p.notes, p.mode.label, p.type.label).any { it.lowercase().contains(q) }
}

// ------------------------------------------------------------------ payment state

/** Ids of payments cancelled by a live (not deleted) reversal. */
fun reversedIds(payments: List<PaymentEntity>): Set<Long> =
    payments.filter { it.type == PaymentType.REVERSAL && it.deletedAt == null }.mapNotNull { it.reversesPaymentId }.toSet()

/** Payments that currently count as paid (engine rule: not deleted, not a reversal, not reversed). */
fun effective(payments: List<PaymentEntity>): List<PaymentEntity> {
    val ids = FinancialEngine.effectivePayments(payments.map(FinanceRepository::line)).map { it.id }.toSet()
    return payments.filter { it.id in ids }
}

/** Signed effect of a counted payment on "paid": payments and advances add, refunds subtract. */
fun paidEffect(p: PaymentEntity): Money = when (p.type) {
    PaymentType.PAYMENT, PaymentType.ADVANCE -> Money(p.amountPaise)
    PaymentType.REFUND -> -Money(p.amountPaise)
    PaymentType.REVERSAL -> Money.ZERO
}

// ------------------------------------------------------------------ 076 advances

data class AdvanceRow(val payment: PaymentEntity, val recovered: Money, val open: Money, val counts: Boolean)

/** Open advance = advance amount − recoveries (never below zero). Deleted or reversed advances have nothing open. */
fun advanceRows(payments: List<PaymentEntity>, recoveries: List<AdvanceRecoveryEntity>): List<AdvanceRow> {
    val live = effective(payments).map { it.id }.toSet()
    return payments.filter { it.type == PaymentType.ADVANCE }.sortedWith(compareByDescending<PaymentEntity> { it.epochDay }.thenByDescending { it.id }).map { p ->
        val recovered = recoveries.filter { it.advancePaymentId == p.id }.sumOfMoney { Money(it.amountPaise) }
        val counts = p.id in live
        AdvanceRow(p, recovered, if (counts) (Money(p.amountPaise) - recovered).coerceAtLeastZero() else Money.ZERO, counts)
    }
}

// ------------------------------------------------------------------ 080 payment methods

data class MethodShare(val mode: PaymentMode, val amount: Money, val count: Int)

/**
 * Money paid out per payment method: effective payments and advances minus refunds, plus what was paid on standalone
 * site expenses. The total equals the engine's project "total paid".
 */
fun methodBreakdown(payments: List<PaymentEntity>, expenses: List<ExpenseEntity>): List<MethodShare> {
    val counted = effective(payments)
    val standalone = expenses.filter { it.linkedPurchaseId == null && it.paidPaise > 0 }
    return PaymentMode.entries.map { mode ->
        val pays = counted.filter { it.mode == mode }
        val exp = standalone.filter { it.mode == mode }
        MethodShare(mode, pays.sumOfMoney(::paidEffect) + exp.sumOfMoney { Money(it.paidPaise) }, pays.size + exp.size)
    }.filter { it.count > 0 }.sortedByDescending { it.amount }
}

// ------------------------------------------------------------------ 081 cash flow

data class MonthFlow(val month: YearMonth, val net: Money, val payments: List<PaymentEntity>, val topAccounts: List<String>) {
    val count: Int get() = payments.size
}

/**
 * Effective payments grouped by calendar month, newest first. Net = payments + advances − refunds.
 * [accountName] names the account of a payment; the two biggest accounts of each month are listed.
 */
fun cashFlow(payments: List<PaymentEntity>, accountName: (PaymentEntity) -> String): List<MonthFlow> =
    effective(payments).groupBy { YearMonth.from(java.time.LocalDate.ofEpochDay(it.epochDay)) }.map { (month, list) ->
        val byAccount = list.groupBy(accountName).mapValues { (_, l) -> l.sumOfMoney(::paidEffect) }
        MonthFlow(month, list.sumOfMoney(::paidEffect), list.sortedWith(compareByDescending<PaymentEntity> { it.epochDay }.thenByDescending { it.id }),
            byAccount.entries.sortedByDescending { it.value }.take(2).map { it.key })
    }.sortedByDescending { it.month }

// ------------------------------------------------------------------ 082 account statement

enum class LineKind { COST, EXTRA, ADJUSTMENT, RETENTION, PAYMENT, NOTE }

/**
 * One dated line of an account statement. [cost] raises the balance, [paid] lowers it; lines with [counted] = false
 * (deleted payments, unapproved extras, retention) are shown for history but don't move the balance.
 */
data class StatementLine(
    val epochDay: Long,
    val label: String,
    val detail: String = "",
    val cost: Money = Money.ZERO,
    val paid: Money = Money.ZERO,
    val counted: Boolean = true,
    val kind: LineKind = LineKind.COST,
    val paymentId: Long? = null,
)

data class StatementRow(val line: StatementLine, val balance: Money)

private fun StatementLine.sortKey() = if (kind == LineKind.PAYMENT) 1 else 0

/** Date order (costs before payments on the same day) with the balance after each counted line. */
fun runningBalance(lines: List<StatementLine>): List<StatementRow> {
    var balance = Money.ZERO
    return lines.sortedWith(compareBy<StatementLine> { it.epochDay }.thenBy { it.sortKey() }).map { l ->
        if (l.counted) balance = balance + l.cost - l.paid
        StatementRow(l, balance)
    }
}

/**
 * The date since which the account has had unpaid dues: payments settle costs oldest first, so it is the date of the
 * earliest cost line from which cumulative cost stays above total paid. Null when nothing is due.
 */
fun dueSince(lines: List<StatementLine>): Long? {
    val counted = lines.filter { it.counted }
    val paid = counted.sumOfMoney { it.paid }
    val costs = counted.filter { !it.cost.isZero }.sortedBy { it.epochDay }
    var cumulative = Money.ZERO
    val totals = costs.map { cumulative += it.cost; cumulative }
    if (totals.isEmpty() || totals.last() <= paid) return null
    var i = totals.size - 1
    while (i > 0 && totals[i - 1] > paid) i--
    return costs[i].epochDay
}

fun epochDayOf(millis: Long, zone: ZoneId = ZoneId.systemDefault()): Long = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate().toEpochDay()

/** Payment lines of a statement: counted payments lower the balance; a live reversal undoes the original's effect. */
fun paymentLines(payments: List<PaymentEntity>, describe: (PaymentEntity) -> String): List<StatementLine> {
    val byId = payments.associateBy { it.id }
    return payments.map { p ->
        val original = p.reversesPaymentId?.let(byId::get)
        val deleted = p.deletedAt != null
        val counted = !deleted && (p.type != PaymentType.REVERSAL || (original != null && original.deletedAt == null))
        val paid = if (p.type == PaymentType.REVERSAL) -(original?.let(::paidEffect) ?: Money.ZERO) else paidEffect(p)
        val status = listOfNotNull(
            "deleted".takeIf { deleted },
            "unverified".takeIf { p.verification != VerificationStatus.VERIFIED && !deleted },
        ).joinToString(", ")
        StatementLine(p.epochDay, "${p.type.label} · ${p.mode.label}" + if (status.isNotEmpty()) " ($status)" else "", describe(p),
            paid = paid, counted = counted, kind = LineKind.PAYMENT, paymentId = p.id)
    }
}

/**
 * Every cost line and payment of one work account. Base cost lines come from the same records the engine uses
 * (attendance at captured rates, verified measurements, contract or milestones); any rounding difference against the
 * engine's base cost is shown as its own line, so the closing balance always equals [summary].balance.
 */
fun workAccountStatement(a: WorkAccountEntity, summary: AccountSummary, l: ProjectLedger, facts: List<AttendanceFact>, describe: (PaymentEntity) -> String): List<StatementLine> {
    // A work is often entered when it has been going on for months. What was agreed is at least as old as the first payment for it; otherwise every payment would look like one made ahead.
    val start = a.startEpochDay ?: minOf(epochDayOf(a.createdAt), l.payments.filter { it.workAccountId == a.id && it.deletedAt == null }.minOfOrNull { it.epochDay } ?: Long.MAX_VALUE)
    val contract = l.contracts.firstOrNull { it.workAccountId == a.id && it.status != ContractStatus.DRAFT }
    val base = mutableListOf<StatementLine>()
    when (a.pricing) {
        PricingMethod.DAILY_WAGE, PricingMethod.HOURLY -> facts.filter { it.accountId == a.id && !it.line.includedInContract }.groupBy { it.epochDay }.forEach { (day, list) ->
            base += StatementLine(day, "Attendance (${list.size} worker${if (list.size == 1) "" else "s"})",
                "${IndianFormat.quantity(list.fold(java.math.BigDecimal.ZERO) { s, f -> s + f.line.fraction })} man-days",
                cost = list.sumOfMoney { FinancialEngine.wage(it.line) })
        }
        PricingMethod.AREA, PricingMethod.VOLUME, PricingMethod.QUANTITY -> l.measurements.filter { it.workAccountId == a.id && it.verified }.forEach { m ->
            val q = MeasurementMath.total(l.sections.filter { it.measurementId == m.id }.map(FinanceRepository::section))
            base += StatementLine(m.epochDay, m.title, "${IndianFormat.quantity(q)} ${m.unit} × ${IndianFormat.rupees(Money(a.unitRatePaise))}", cost = Money(a.unitRatePaise).times(q))
        }
        PricingMethod.FIXED -> {
            val amount = contract?.takeIf { it.type != ContractType.MILESTONE }?.amountPaise ?: a.contractAmountPaise
            base += StatementLine(contract?.startEpochDay ?: start, contract?.let { "Contract: ${it.title}" } ?: "Agreed amount", cost = Money(amount))
        }
        PricingMethod.MILESTONE -> {
            val ms = contract?.takeIf { it.type == ContractType.MILESTONE }?.let { c -> l.milestones.filter { it.contractId == c.id }.sortedBy { it.sortOrder } }.orEmpty()
            if (ms.isEmpty()) base += StatementLine(contract?.startEpochDay ?: start, "Agreed amount", cost = Money(a.contractAmountPaise))
            else ms.forEach { m ->
                base += StatementLine(m.completedEpochDay ?: m.dueEpochDay ?: contract?.startEpochDay ?: start, "Milestone: ${m.title}",
                    if (m.completedEpochDay != null) "Completed" else "Not completed yet", cost = Money(m.amountPaise))
            }
        }
    }
    val diff = summary.baseCost - base.sumOfMoney { it.cost }
    if (!diff.isZero) base += StatementLine(base.maxOfOrNull { it.epochDay } ?: start, "Rounding / other base cost", "Difference to the engine's base cost", cost = diff)
    val extras = l.extras.filter { it.workAccountId == a.id }.map { e ->
        StatementLine(e.epochDay, "Extra: ${e.title}", if (e.approved) "Approved" else "Pending approval — not counted", cost = Money(e.amountPaise), counted = e.approved, kind = LineKind.EXTRA)
    }
    val adjustments = l.adjustments.filter { it.workAccountId == a.id }.map { adj ->
        when {
            adj.kind == AdjustmentKind.RETENTION -> StatementLine(adj.epochDay, "Retention held", adj.reason.ifBlank { "Not a cost; held back from payable now" },
                cost = Money(adj.amountPaise), counted = false, kind = LineKind.RETENTION)
            adj.kind.reducesCost -> StatementLine(adj.epochDay, adj.kind.label, adj.reason, cost = -Money(adj.amountPaise), kind = LineKind.ADJUSTMENT)
            else -> StatementLine(adj.epochDay, adj.kind.label, adj.reason, cost = Money(adj.amountPaise), kind = LineKind.ADJUSTMENT)
        }
    }
    // Releases (schema v4, append-only) are informational lines: not a cost and not a payment.
    val releases = l.retentionReleases.filter { it.workAccountId == a.id }.map { r ->
        StatementLine(r.epochDay, "Retention released", r.note.ifBlank { "Now payable; not a payment" }, cost = Money(r.amountPaise), counted = false, kind = LineKind.RETENTION)
    }
    return base + extras + adjustments + releases + paymentLines(l.payments.filter { it.workAccountId == a.id }, describe)
}

/** Supplier account: delivered bills (items × rate + transport) and supplier payments. */
fun supplierStatement(s: SupplierEntity, l: ProjectLedger, describe: (PaymentEntity) -> String): List<StatementLine> =
    l.purchases.filter { it.supplierId == s.id && FinanceRepository.countsAsCost(it) }.map { p ->
        StatementLine(p.epochDay, "Bill ${p.billNumber ?: "#${p.id}"}", "", cost = FinanceRepository.purchaseTotal(p, l.purchaseItems))
    } + paymentLines(l.payments.filter { it.supplierId == s.id }, describe)

/** Site expenses (standalone only): each expense is a cost and its paid part a payment on the same day. */
fun expenseStatement(expenses: List<ExpenseEntity>): List<StatementLine> =
    expenses.filter { it.linkedPurchaseId == null }.flatMap { e ->
        listOf(StatementLine(e.epochDay, e.title, e.category.label, cost = Money(e.amountPaise)), StatementLine(e.epochDay, "Paid", e.mode.label, paid = Money(e.paidPaise), kind = LineKind.PAYMENT))
    }

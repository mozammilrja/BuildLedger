package com.buildledger.core.finance

import com.buildledger.core.model.AdjustmentKind
import com.buildledger.core.model.Money
import com.buildledger.core.model.PaymentType
import com.buildledger.core.model.PricingMethod
import com.buildledger.core.model.ReconciliationStatus
import com.buildledger.core.model.VerificationStatus
import com.buildledger.core.model.WageBasis
import com.buildledger.core.model.WorkerKind
import com.buildledger.core.model.WorkerRole
import com.buildledger.core.model.sumOfMoney
import java.math.BigDecimal

/*
 * The financial engine is the single authority for every cost, payment and balance figure shown in the app.
 * It is pure Kotlin with no Android or database dependency, and works only on source records
 * (attendance, measurements, contracts, payments...). Totals are never stored; they are always derived.
 *
 * Core rules (docs/FINANCIAL_RULES.md):
 *  1. A payment never increases incurred cost.
 *  2. Each account is balanced on its own. An overpayment on one account is never offset against dues on another.
 *  3. Attendance only creates cost for daily-wage / hourly accounts, and only when not covered by a contract.
 *     On area, volume, quantity, fixed and milestone accounts attendance is informational.
 *  4. Material consumption never creates cost; the purchase already did.
 *  5. Reversed or deleted payments stay on record but no longer count as paid.
 */

/** One attendance entry with the wage rates captured when it was recorded (historical rate preservation). */
data class AttendanceLine(
    val workerId: Long,
    val role: WorkerRole,
    val fraction: BigDecimal,
    val basis: WageBasis = WageBasis.DAILY,
    val hours: BigDecimal = BigDecimal.ZERO,
    val overtimeHours: BigDecimal = BigDecimal.ZERO,
    val dailyRate: Money,
    val hourlyRate: Money = Money.ZERO,
    val overtimeRatePerHour: Money = Money.ZERO,
    val includedInContract: Boolean = false,
    /** What the user calls this kind of worker, when it is none of the known ones. It changes no amount. */
    val trade: String = "",
) {
    val kind: WorkerKind get() = WorkerKind.of(role, trade)
}

data class PaymentLine(
    val id: Long,
    val type: PaymentType,
    val amount: Money,
    val epochDay: Long,
    val verification: VerificationStatus = VerificationStatus.VERIFIED,
    val reversesPaymentId: Long? = null,
    val deleted: Boolean = false,
    /** Whom the payment names (a worker or a contractor), if anybody: money to two different people is never one payment entered twice. */
    val person: String? = null,
)

data class AdjustmentLine(val kind: AdjustmentKind, val amount: Money)
data class ExtraLine(val description: String, val amount: Money, val approved: Boolean = true)
data class MilestoneLine(val id: Long, val title: String, val amount: Money, val completed: Boolean)

/** Everything needed to compute one account's balance. */
data class AccountInputs(
    val accountId: Long,
    val name: String,
    val pricing: PricingMethod,
    /** Rate per unit for area, volume and quantity pricing (₹65 per sq ft). */
    val unitRate: Money = Money.ZERO,
    /** Verified measured quantity for area, volume and quantity pricing (2,809 sq ft). */
    val measuredQuantity: BigDecimal = BigDecimal.ZERO,
    val contractAmount: Money = Money.ZERO,
    val milestones: List<MilestoneLine> = emptyList(),
    val attendance: List<AttendanceLine> = emptyList(),
    val extras: List<ExtraLine> = emptyList(),
    val adjustments: List<AdjustmentLine> = emptyList(),
    val payments: List<PaymentLine> = emptyList(),
    /** What the owner has decided about the account's overpayment: OPEN until they verify, resolve or dismiss it with a note. */
    val overpaymentReview: ReconciliationStatus = ReconciliationStatus.OPEN,
    /** The amount that was decided about. A decision never covers more than that: if more is overpaid later, it is a new question. */
    val overpaymentDecided: Money? = null,
    /** Retention holdbacks on this account and their append-only releases (schema v4). */
    val holdbacks: List<Holdback> = emptyList(),
    val releases: List<RetentionRelease> = emptyList(),
)

enum class BalanceStatus(val label: String) {
    SETTLED("Settled"), DUE("Due"), OVERPAID_PENDING("Pending verification"), OVERPAID_VERIFIED("Verified credit")
}

data class WageBreakdown(
    /** One entry for each kind of worker, the typed ones too: "Painter", "Putty mistri". */
    val byKind: Map<WorkerKind, RoleWage>,
    val totalDays: BigDecimal,
    val total: Money,
    val excludedContractDays: BigDecimal,
) {
    val byRole: Map<WorkerRole, RoleWage> = byKind.entries.groupBy({ it.key.role }, { it.value }).mapValues { (_, l) -> l.reduce(RoleWage::plus) }
}

data class RoleWage(val days: BigDecimal, val hours: BigDecimal, val overtimeHours: BigDecimal, val amount: Money) {
    operator fun plus(o: RoleWage) = RoleWage(days + o.days, hours + o.hours, overtimeHours + o.overtimeHours, amount + o.amount)
}

data class AccountSummary(
    val accountId: Long,
    val name: String,
    val baseCost: Money,
    val extras: Money,
    val deductions: Money,
    val bonuses: Money,
    val retentionHeld: Money,
    val totalCost: Money,
    val grossPaid: Money,
    val refunds: Money,
    val reversed: Money,
    val totalPaid: Money,
    /** Total cost minus total paid. Positive = due, negative = overpaid. */
    val balance: Money,
    val wages: WageBreakdown?,
    val milestonesEarned: Money,
    val status: BalanceStatus,
    /** Contract value, earned value, retention held/released, payable-now and earned outstanding (see Retention.kt). */
    val retention: RetentionPosition,
) {
    val outstanding: Money get() = balance.coerceAtLeastZero()
    val overpayment: Money get() = (-balance).coerceAtLeastZero()
    /** Payable-now outstanding = max(0, earned value − remaining held retention − actual payments). */
    val payableNow: Money get() = retention.payableNowOutstanding
    val paidPercent: Int get() = if (totalCost.paise <= 0) 0 else ((totalPaid.paise * 100) / totalCost.paise).toInt()
}

data class ProjectSummary(
    val accounts: List<AccountSummary>,
    val totalCost: Money,
    val totalPaid: Money,
    /** Sum of positive balances only. */
    val grossDues: Money,
    /** Overpayments still awaiting the owner's verification. Never subtracted from another account's dues. */
    val unverifiedOverpayment: Money,
    val verifiedCredit: Money,
    /** Total cost minus total paid: an informational difference, never used to settle accounts. */
    val netDifference: Money,
    val budget: Money,
) {
    val budgetUsedPercent: Int get() = if (budget.paise <= 0) 0 else ((totalCost.paise * 100) / budget.paise).toInt()
    val budgetRemaining: Money get() = budget - totalCost
}

object FinancialEngine {

    fun wage(line: AttendanceLine): Money {
        val base = when (line.basis) {
            WageBasis.DAILY -> line.dailyRate.times(line.fraction)
            WageBasis.HOURLY -> line.hourlyRate.times(line.hours)
        }
        return base + line.overtimeRatePerHour.times(line.overtimeHours)
    }

    fun wageBreakdown(lines: List<AttendanceLine>): WageBreakdown {
        val counted = lines.filterNot { it.includedInContract }
        val byKind = counted.groupBy { it.kind }.mapValues { (_, l) ->
            RoleWage(
                days = l.fold(BigDecimal.ZERO) { a, x -> a + x.fraction },
                hours = l.fold(BigDecimal.ZERO) { a, x -> a + x.hours },
                overtimeHours = l.fold(BigDecimal.ZERO) { a, x -> a + x.overtimeHours },
                amount = l.sumOfMoney(::wage),
            )
        }
        return WageBreakdown(
            byKind = byKind,
            totalDays = counted.fold(BigDecimal.ZERO) { a, x -> a + x.fraction },
            total = byKind.values.sumOfMoney { it.amount },
            excludedContractDays = lines.filter { it.includedInContract }.fold(BigDecimal.ZERO) { a, x -> a + x.fraction },
        )
    }

    /** Payments that currently count, after removing deleted payments and those cancelled by a reversal. */
    fun effectivePayments(payments: List<PaymentLine>): List<PaymentLine> {
        val live = payments.filterNot { it.deleted }
        val reversedIds = live.filter { it.type == PaymentType.REVERSAL }.mapNotNull { it.reversesPaymentId }.toSet()
        return live.filter { it.type != PaymentType.REVERSAL && it.id !in reversedIds }
    }

    fun summarize(input: AccountInputs): AccountSummary {
        val wages = if (input.pricing == PricingMethod.DAILY_WAGE || input.pricing == PricingMethod.HOURLY || input.attendance.isNotEmpty())
            wageBreakdown(input.attendance) else null
        val base = when (input.pricing) {
            PricingMethod.DAILY_WAGE, PricingMethod.HOURLY -> wages?.total ?: Money.ZERO
            PricingMethod.AREA, PricingMethod.VOLUME, PricingMethod.QUANTITY -> input.unitRate.times(input.measuredQuantity)
            PricingMethod.FIXED -> input.contractAmount
            PricingMethod.MILESTONE -> if (input.milestones.isNotEmpty()) input.milestones.sumOfMoney { it.amount } else input.contractAmount
        }
        val extras = input.extras.filter { it.approved }.sumOfMoney { it.amount }
        val deductions = input.adjustments.filter { it.kind.reducesCost }.sumOfMoney { it.amount }
        val bonuses = input.adjustments.filter { it.kind == AdjustmentKind.BONUS }.sumOfMoney { it.amount }
        val totalCost = base + extras + bonuses - deductions

        val live = input.payments.filterNot { it.deleted }
        val effective = effectivePayments(input.payments)
        val gross = live.filter { it.type == PaymentType.PAYMENT || it.type == PaymentType.ADVANCE }.sumOfMoney { it.amount }
        val reversedIds = live.filter { it.type == PaymentType.REVERSAL }.mapNotNull { it.reversesPaymentId }.toSet()
        val reversed = live.filter { it.id in reversedIds }.sumOfMoney { it.amount }
        val refunds = effective.filter { it.type == PaymentType.REFUND }.sumOfMoney { it.amount }
        val paid = effective.filter { it.type == PaymentType.PAYMENT || it.type == PaymentType.ADVANCE }.sumOfMoney { it.amount } - refunds
        val balance = totalCost - paid
        val status = when {
            balance.isZero -> BalanceStatus.SETTLED
            balance.isPositive -> BalanceStatus.DUE
            input.overpaymentReview != ReconciliationStatus.OPEN && (input.overpaymentDecided == null || -balance <= input.overpaymentDecided) -> BalanceStatus.OVERPAID_VERIFIED
            else -> BalanceStatus.OVERPAID_PENDING
        }
        val milestonesEarned = input.milestones.filter { it.completed }.sumOfMoney { it.amount }
        // Earned value: completed milestones (+ extras − deductions) for milestone contracts; otherwise the recorded cost.
        val earned = if (input.pricing == PricingMethod.MILESTONE && input.milestones.isNotEmpty())
            minOf((milestonesEarned + extras + bonuses - deductions).coerceAtLeastZero(), totalCost) else totalCost
        // Retention never changes cost or contract value, and a release is never a payment.
        // Pre-v4 callers may still pass holdbacks as RETENTION adjustments; they're treated as holdbacks with no releases.
        val holdbacks = input.holdbacks.ifEmpty {
            input.adjustments.filter { it.kind == AdjustmentKind.RETENTION }.mapIndexed { i, a -> Holdback(-(i + 1L), a.amount) }
        }
        val retention = RetentionMath.position(totalCost, earned, holdbacks, input.releases.filter { r -> holdbacks.any { it.id == r.holdbackId } }, paid)
        return AccountSummary(
            accountId = input.accountId, name = input.name, baseCost = base, extras = extras, deductions = deductions,
            bonuses = bonuses, retentionHeld = retention.heldRetention, totalCost = totalCost, grossPaid = gross, refunds = refunds,
            reversed = reversed, totalPaid = paid, balance = balance, wages = wages,
            milestonesEarned = milestonesEarned, status = status, retention = retention,
        )
    }

    /**
     * Project totals across independent accounts (work accounts, supplier accounts, standalone expenses).
     * Dues and overpayments are summed separately; nothing is offset between accounts.
     */
    fun summarizeProject(accounts: List<AccountSummary>, budget: Money = Money.ZERO): ProjectSummary {
        val totalCost = accounts.sumOfMoney { it.totalCost }
        val totalPaid = accounts.sumOfMoney { it.totalPaid }
        return ProjectSummary(
            accounts = accounts,
            totalCost = totalCost,
            totalPaid = totalPaid,
            grossDues = accounts.sumOfMoney { it.outstanding },
            unverifiedOverpayment = accounts.filter { it.status == BalanceStatus.OVERPAID_PENDING }.sumOfMoney { it.overpayment },
            verifiedCredit = accounts.filter { it.status == BalanceStatus.OVERPAID_VERIFIED }.sumOfMoney { it.overpayment },
            netDifference = totalCost - totalPaid,
            budget = budget,
        )
    }
}

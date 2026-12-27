package com.buildledger.core.finance

import com.buildledger.core.model.Money
import com.buildledger.core.model.PaymentType
import com.buildledger.core.model.VerificationStatus
import com.buildledger.core.model.WorkerKind
import com.buildledger.core.model.WorkerRole
import com.buildledger.core.model.sumOfMoney
import java.math.BigDecimal
import java.math.RoundingMode

/*
 * Worker-level views of attendance and payments (screens 041–070).
 *
 * The financial engine balances each work account on its own; those account balances are authoritative. The figures here
 * describe one worker inside those accounts: wages earned from attendance (captured rate × days, using the engine's own
 * wage rule and contract coverage) and the payments recorded against that worker. Per-worker differences are kept per
 * account, so an overpayment on one account is never set against wages due on another.
 */

/** One attendance record as the engine sees it ([line] comes from FinanceRepository.inputsFor), plus where and when. */
data class AttendanceFact(val id: Long, val accountId: Long, val epochDay: Long, val line: AttendanceLine) {
    val workerId: Long get() = line.workerId
    val role: WorkerRole get() = line.role
    val kind: WorkerKind get() = line.kind
    val fraction: BigDecimal get() = line.fraction
    /** Wage this entry adds to its account: zero when the day is covered by a contract. */
    val wage: Money get() = if (line.includedInContract) Money.ZERO else FinancialEngine.wage(line)
    /** The overtime part of [wage]. */
    val overtimeWage: Money get() = if (line.includedInContract) Money.ZERO else line.overtimeRatePerHour.times(line.overtimeHours)
    /** Worker was on site (full, part or hourly day). */
    val present: Boolean get() = line.fraction.signum() > 0 || line.hours.signum() > 0
}

/** A payment recorded with a worker id (and usually the account it was paid from). */
data class WorkerPayment(val workerId: Long, val accountId: Long?, val line: PaymentLine)

/** One worker's figures on one account (or on no account when [accountId] is null). */
data class WorkerAccountPosition(
    val accountId: Long?,
    val days: BigDecimal,
    val contractDays: BigDecimal,
    val earned: Money,
    val paid: Money,
) {
    /** Wages earned minus payments recorded for this worker on this account. */
    val difference: Money get() = earned - paid
    val due: Money get() = difference.coerceAtLeastZero()
    val paidOver: Money get() = (-difference).coerceAtLeastZero()
}

data class WorkerPosition(val workerId: Long, val accounts: List<WorkerAccountPosition>) {
    private val linked get() = accounts.filter { it.accountId != null }
    /** Days that count for wages (contract-covered days excluded). */
    val days: BigDecimal get() = accounts.fold(BigDecimal.ZERO) { a, p -> a + p.days }
    val contractDays: BigDecimal get() = accounts.fold(BigDecimal.ZERO) { a, p -> a + p.contractDays }
    val earned: Money get() = accounts.sumOfMoney { it.earned }
    val paid: Money get() = accounts.sumOfMoney { it.paid }
    /** Sum of per-account amounts still owed to this worker. */
    val due: Money get() = linked.sumOfMoney { it.due }
    /** Sum of per-account amounts paid beyond wages; never offset against [due]. */
    val paidOver: Money get() = linked.sumOfMoney { it.paidOver }
    /** Payments for this worker that name no work account: they sit in no account balance. */
    val unlinkedPaid: Money get() = accounts.filter { it.accountId == null }.sumOfMoney { it.paid }
}

data class DayTotal(val epochDay: Long, val manDays: BigDecimal, val wage: Money, val headcount: Int, val entries: Int)

data class RollUp(val from: Long, val to: Long, val days: List<DayTotal>) {
    val manDays: BigDecimal get() = days.fold(BigDecimal.ZERO) { a, d -> a + d.manDays }
    val wage: Money get() = days.sumOfMoney { it.wage }
}

enum class DayMark(val symbol: String) { FULL("P"), PARTIAL("½"), ABSENT("A"), NONE("") }

data class RoleHeadcount(val kind: WorkerKind, val present: Int, val total: Int) { val role: WorkerRole get() = kind.role }

data class SkillSplit(val skilledDays: BigDecimal, val skilledWage: Money, val generalDays: BigDecimal, val generalWage: Money) {
    val totalDays: BigDecimal get() = skilledDays + generalDays
    /** Skilled share of man-days, 0–100. */
    val skilledPercent: Int get() = if (totalDays.signum() == 0) 0 else skilledDays.multiply(BigDecimal(100)).divide(totalDays, 0, RoundingMode.HALF_UP).toInt()
}

/** A fact the owner should look at. Nothing is corrected automatically. */
sealed interface AttendanceDiscrepancy {
    /** A daily-wage account where recorded payments exceed the wages from attendance (engine figures). */
    data class AccountPaidOverWages(val accountId: Long, val days: BigDecimal, val wages: Money, val paid: Money) : AttendanceDiscrepancy {
        val difference: Money get() = paid - wages
    }

    /** Payments recorded for a worker on one account exceed the wages from that worker's attendance on it. */
    data class WorkerPaidOverWages(val workerId: Long, val accountId: Long, val days: BigDecimal, val earned: Money, val paid: Money) : AttendanceDiscrepancy {
        val difference: Money get() = paid - earned
    }

    /** Payments recorded for a worker who has no attendance at all. */
    data class PaidWithoutAttendance(val workerId: Long, val paid: Money, val payments: Int) : AttendanceDiscrepancy

    /** The same worker marked present on two or more accounts on one day. */
    data class DoubleBooked(val workerId: Long, val epochDay: Long, val accountIds: List<Long>, val attendanceIds: List<Long>, val totalFraction: BigDecimal) : AttendanceDiscrepancy
}

/** One line of a worker's account: a day ([attendance]) or money ([payment]), what it changed, and what remains to be paid after it (negative: paid ahead). */
data class WageLine(val epochDay: Long, val change: Money, val remaining: Money, val attendance: AttendanceFact? = null, val payment: PaymentLine? = null)

/**
 * One worker on one work account in a period: what remained [before] it, every day and payment in it, and what remains [after] it. Below zero it is paid ahead. Two periods
 * that follow each other fit together, and without limits it is the worker's whole account.
 */
data class WagePeriod(val accountId: Long, val before: Money, val lines: List<WageLine>) {
    val earned: Money get() = lines.filter { it.attendance != null }.sumOfMoney { it.change }
    /** Payments and advances, less what was given back. */
    val paid: Money get() = -lines.filter { it.payment != null }.sumOfMoney { it.change }
    val after: Money get() = before + earned - paid
    val due: Money get() = after.coerceAtLeastZero()
    val ahead: Money get() = (-after).coerceAtLeastZero()
    private val worked get() = lines.mapNotNull { it.attendance }
    /** Days that count for wages; those in an agreed price are [agreedDays]. */
    val days: BigDecimal get() = worked.filterNot { it.line.includedInContract }.fold(BigDecimal.ZERO) { a, f -> a + f.fraction }
    val agreedDays: BigDecimal get() = worked.filter { it.line.includedInContract }.fold(BigDecimal.ZERO) { a, f -> a + f.fraction }
    val hours: BigDecimal get() = worked.fold(BigDecimal.ZERO) { a, f -> a + f.line.hours }
}

object WorkforceMath {
    /** Labourers and helpers; everybody else is a mistri or another trade. Somebody whose kind was typed is what the user chose with it. */
    fun isGeneral(role: WorkerRole): Boolean = role.isLabour

    /** Money that counts as paid, by the engine's rules: live payments and advances minus refunds; reversed/deleted ignored. */
    fun paid(payments: List<PaymentLine>): Money {
        val effective = FinancialEngine.effectivePayments(payments)
        return effective.filter { it.type == PaymentType.PAYMENT || it.type == PaymentType.ADVANCE }.sumOfMoney { it.amount } -
            effective.filter { it.type == PaymentType.REFUND }.sumOfMoney { it.amount }
    }

    /** Payments recorded for a worker that are still unverified (and count as paid). */
    fun unverified(payments: List<PaymentLine>): Money =
        FinancialEngine.effectivePayments(payments)
            .filter { (it.type == PaymentType.PAYMENT || it.type == PaymentType.ADVANCE) && it.verification != VerificationStatus.VERIFIED }
            .sumOfMoney { it.amount }

    private fun counted(facts: List<AttendanceFact>) = facts.filterNot { it.line.includedInContract }

    /** Wage days of [facts] that count (contract-covered days excluded). */
    fun days(facts: List<AttendanceFact>): BigDecimal = counted(facts).fold(BigDecimal.ZERO) { a, f -> a + f.fraction }

    /** All days logged, including contract-covered ones. */
    fun loggedDays(facts: List<AttendanceFact>): BigDecimal = facts.fold(BigDecimal.ZERO) { a, f -> a + f.fraction }

    fun wages(facts: List<AttendanceFact>): Money = facts.sumOfMoney { it.wage }

    /** A worker's earnings and payments, kept per account so nothing is netted across accounts. */
    fun position(workerId: Long, facts: List<AttendanceFact>, payments: List<WorkerPayment>): WorkerPosition {
        val mine = facts.filter { it.workerId == workerId }
        val pays = payments.filter { it.workerId == workerId }
        val accountIds: List<Long?> = (mine.map { it.accountId } + pays.map { it.accountId }).distinct().sortedBy { it ?: Long.MAX_VALUE }
        return WorkerPosition(workerId, accountIds.map { acc ->
            val f = if (acc == null) emptyList() else mine.filter { it.accountId == acc }
            WorkerAccountPosition(
                accountId = acc,
                days = days(f),
                contractDays = f.filter { it.line.includedInContract }.fold(BigDecimal.ZERO) { a, x -> a + x.fraction },
                earned = wages(f),
                paid = paid(pays.filter { it.accountId == acc }.map { it.line }),
            )
        })
    }

    /**
     * A worker's days and payments on one work account in the order they happened, each with what remained to be paid afterwards. On one day the work comes before
     * the money. The last line's remaining is the difference of [position] on this account. Deleted and reversed payments aren't in it.
     */
    fun statement(workerId: Long, accountId: Long, facts: List<AttendanceFact>, payments: List<WorkerPayment>): List<WageLine> {
        val days = facts.filter { it.workerId == workerId && it.accountId == accountId }.map { WageLine(it.epochDay, it.wage, Money.ZERO, attendance = it) }
        val money = FinancialEngine.effectivePayments(payments.filter { it.workerId == workerId && it.accountId == accountId }.map { it.line })
            .map { WageLine(it.epochDay, if (it.type == PaymentType.REFUND) it.amount else -it.amount, Money.ZERO, payment = it) }
        var remaining = Money.ZERO
        return (days + money).sortedWith(compareBy({ it.epochDay }, { if (it.attendance != null) 0 else 1 }, { it.attendance?.id ?: it.payment!!.id })).map { l -> remaining += l.change; l.copy(remaining = remaining) }
    }

    /** [statement] from [from] to [to], both days included; null is no limit. */
    fun period(workerId: Long, accountId: Long, facts: List<AttendanceFact>, payments: List<WorkerPayment>, from: Long? = null, to: Long? = null): WagePeriod {
        val all = statement(workerId, accountId, facts, payments)
        return WagePeriod(accountId, if (from == null) Money.ZERO else all.lastOrNull { it.epochDay < from }?.remaining ?: Money.ZERO, all.filter { (from == null || it.epochDay >= from) && (to == null || it.epochDay <= to) })
    }

    /** What of [amount] pays the [due] wages, and what is paid ahead. */
    fun split(amount: Money, due: Money): Pair<Money, Money> { val now = if (amount > due) due.coerceAtLeastZero() else amount; return now to amount - now }

    /** Per-day totals: man-days (every logged day, including contract-covered), wage cost, distinct workers present. */
    fun dayTotals(facts: List<AttendanceFact>): List<DayTotal> =
        facts.groupBy { it.epochDay }.map { (d, l) -> dayTotal(d, l) }.sortedByDescending { it.epochDay }

    private fun dayTotal(day: Long, l: List<AttendanceFact>) =
        DayTotal(day, loggedDays(l), wages(l), l.filter { it.present }.map { it.workerId }.distinct().size, l.size)

    /** Every day from [from] to [to] inclusive, newest first; days without attendance have zero totals. */
    fun rollUp(facts: List<AttendanceFact>, from: Long, to: Long): RollUp {
        require(from <= to) { "from must not be after to" }
        val byDay = facts.filter { it.epochDay in from..to }.groupBy { it.epochDay }
        return RollUp(from, to, (to downTo from).map { d -> dayTotal(d, byDay[d].orEmpty()) })
    }

    /** The seven days ending on [endDay] (screen 064: "12/12 — 18/12"). */
    fun week(facts: List<AttendanceFact>, endDay: Long): RollUp = rollUp(facts, endDay - 6, endDay)

    /** P when everyone marked was on a full day, ½ when any part day, A when everyone marked was absent. */
    fun mark(dayFacts: List<AttendanceFact>): DayMark = when {
        dayFacts.isEmpty() -> DayMark.NONE
        dayFacts.none { it.present } -> DayMark.ABSENT
        dayFacts.filter { it.present }.all { it.line.hours.signum() == 0 && it.fraction >= BigDecimal.ONE } -> DayMark.FULL
        else -> DayMark.PARTIAL
    }

    /** Wage per day, rounded to the rupee; null when there are no days. */
    fun averageDailyRate(amount: Money, days: BigDecimal): Money? =
        if (days.signum() <= 0) null else Money.ofRupees(amount.toRupees().divide(days, 0, RoundingMode.HALF_UP))

    /** Mistri and skilled trades against general labour (labour and helpers), by man-days and wage cost. */
    fun skillSplit(facts: List<AttendanceFact>): SkillSplit {
        val (general, skilled) = facts.partition { it.role.isLabour }
        return SkillSplit(loggedDays(skilled), wages(skilled), loggedDays(general), wages(general))
    }

    /** Workers present per kind on one day, against the roster (active workers plus anyone who was marked). */
    fun headcount(dayFacts: List<AttendanceFact>, roster: Map<Long, WorkerKind>): List<RoleHeadcount> {
        val present = dayFacts.filter { it.present }.associate { it.workerId to it.kind }
        val all = roster + dayFacts.associate { it.workerId to it.kind }
        return all.entries.groupBy({ it.value }, { it.key }).map { (kind, ids) -> RoleHeadcount(kind, ids.count { it in present }, ids.size) }
            .sortedWith(compareBy(WorkerKind.ORDER) { it.kind })
    }

    /**
     * Attendance discrepancies, facts only:
     *  - daily-wage accounts whose recorded payments exceed their attendance wages ([wageAccounts]: engine summaries);
     *  - workers paid more than their wages on one account (only where payments name the worker);
     *  - workers with payments but no attendance;
     *  - workers marked present on two accounts on the same day.
     */
    fun discrepancies(facts: List<AttendanceFact>, payments: List<WorkerPayment>, wageAccounts: List<AccountSummary>): List<AttendanceDiscrepancy> {
        val out = mutableListOf<AttendanceDiscrepancy>()
        wageAccounts.filter { it.overpayment.isPositive }.forEach { s ->
            out += AttendanceDiscrepancy.AccountPaidOverWages(s.accountId, s.wages?.totalDays ?: BigDecimal.ZERO, s.wages?.total ?: Money.ZERO, s.totalPaid)
        }
        val workerIds = (facts.map { it.workerId } + payments.map { it.workerId }).distinct().sorted()
        workerIds.forEach { w ->
            val pos = position(w, facts, payments)
            val hasAttendance = facts.any { it.workerId == w && it.present }
            if (!hasAttendance) {
                val pays = payments.filter { it.workerId == w }
                val total = paid(pays.map { it.line })
                if (total.isPositive) out += AttendanceDiscrepancy.PaidWithoutAttendance(w, total, FinancialEngine.effectivePayments(pays.map { it.line }).size)
            } else {
                pos.accounts.filter { it.accountId != null && it.paidOver.isPositive }.forEach { p ->
                    out += AttendanceDiscrepancy.WorkerPaidOverWages(w, p.accountId!!, p.days, p.earned, p.paid)
                }
            }
        }
        facts.filter { it.present }.groupBy { it.workerId to it.epochDay }.forEach { (key, l) ->
            if (l.map { it.accountId }.distinct().size > 1) {
                out += AttendanceDiscrepancy.DoubleBooked(key.first, key.second, l.map { it.accountId }.distinct().sorted(), l.map { it.id }.sorted(), loggedDays(l))
            }
        }
        return out
    }
}

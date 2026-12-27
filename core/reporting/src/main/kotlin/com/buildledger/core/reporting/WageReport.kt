package com.buildledger.core.reporting

import com.buildledger.core.data.repo.FinanceRepository
import com.buildledger.core.data.repo.ProjectFinance
import com.buildledger.core.database.entity.PaymentEntity
import com.buildledger.core.database.entity.RateHistoryEntity
import com.buildledger.core.database.entity.WorkAccountEntity
import com.buildledger.core.database.entity.WorkerEntity
import com.buildledger.core.database.entity.kind
import com.buildledger.core.finance.AttendanceFact
import com.buildledger.core.finance.AttendanceLine
import com.buildledger.core.finance.FinancialEngine
import com.buildledger.core.finance.WagePeriod
import com.buildledger.core.finance.WorkerPayment
import com.buildledger.core.finance.WorkforceMath
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import com.buildledger.core.model.PaymentType
import com.buildledger.core.model.PricingMethod
import com.buildledger.core.model.WageBasis
import com.buildledger.core.model.sumOfMoney
import java.math.BigDecimal

/**
 * Wages and payments to print or to send. For one worker: the days, every payment with its date, and what remained after each. For everybody: who got what, and what each
 * still gets. The figures are those of pages 293 and 295. Every work stands on its own line, so money paid ahead never lowers what is owed elsewhere.
 */
internal class WageReport(private val pf: ProjectFinance, private val facts: List<AttendanceFact>, private val workers: List<WorkerEntity>, private val range: DateRange, /** What applies now, by worker. */ private val rates: Map<Long, RateHistoryEntity> = emptyMap(), /** Only these works, for example those of one category; null: all of them, and payments that name none. */ private val only: Set<Long>? = null) {
    private val payments: List<WorkerPayment> = FinanceRepository.workerPayments(pf).filter { only == null || it.accountId in only }
    private val works = pf.ledger.accounts.filter { only == null || it.id in only }.associateBy { it.id }
    private val entries = pf.ledger.attendance.associateBy { it.id }
    private val paid = pf.ledger.payments.associateBy { it.id }
    private val from = range.from?.toEpochDay(); private val to = range.to?.toEpochDay()

    private val WorkAccountEntity.byDay get() = pricing == PricingMethod.DAILY_WAGE || pricing == PricingMethod.HOURLY
    private val WorkAccountEntity.title get() = "Account $code — $name"
    private fun Money.f() = IndianFormat.rupees(this)
    private fun n(v: BigDecimal) = IndianFormat.quantity(v)

    /** A worker's payment that counts: when, for which work, how much, and what [remained] of the wages for this work after it. What was given back is negative. */
    private inner class Pay(val payment: PaymentEntity, val amount: Money, val work: WorkAccountEntity?, val remained: Money?)

    private inner class Person(val worker: WorkerEntity) {
        val mine = payments.filter { it.workerId == worker.id }
        private val periods = (facts.filter { it.workerId == worker.id }.map { it.accountId } + mine.mapNotNull { it.accountId }).distinct().mapNotNull { works[it] }.sortedBy { it.code }
            .map { it to WorkforceMath.period(worker.id, it.id, facts, payments, from, to) }.filter { (_, p) -> p.lines.isNotEmpty() || !p.before.isZero }
        /** Paid by the day or hour: here wages are owed. */
        val wages = periods.filter { it.first.byDay }
        /** An agreed price: the days are for reference, and money paid here has nothing to do with wages. */
        val agreed = periods.filterNot { it.first.byDay }
        private val remained = wages.flatMap { (_, p) -> p.lines.mapNotNull { l -> l.payment?.let { it.id to l.remaining } } }.toMap()
        val pays: List<Pay> = mine.groupBy { it.accountId }.flatMap { (a, l) -> FinancialEngine.effectivePayments(l.map { it.line }).filter { range.contains(it.epochDay) }.mapNotNull { x -> paid[x.id]?.let { p -> Pay(p, if (x.type == PaymentType.REFUND) -x.amount else x.amount, works[a], remained[x.id].takeIf { a != null }) } } }
            .sortedWith(compareBy({ it.payment.epochDay }, { it.payment.id }))
        val earned = wages.sumOfMoney { it.second.earned }; val got = wages.sumOfMoney { it.second.paid }; val due = wages.sumOfMoney { it.second.due }; val ahead = wages.sumOfMoney { it.second.ahead }
        val days = wages.fold(BigDecimal.ZERO) { a, p -> a + p.second.days }; val hours = wages.fold(BigDecimal.ZERO) { a, p -> a + p.second.hours }
        val isEmpty get() = wages.isEmpty() && agreed.isEmpty() && pays.isEmpty()
    }

    /** What a day (or an hour) was paid in these [lines], "₹650 to ₹700 per day" if it changed; without any of them the rate that applies now. [short]: for a narrow column headed "Per day". */
    private fun rate(w: WorkerEntity, lines: List<AttendanceLine>, short: Boolean = false): String { val there = lines.filter { it.fraction.signum() > 0 || it.hours.signum() > 0 }; val now = rates[w.id]
        fun one(m: List<Money>, unit: String) = m.distinct().sorted().filter { it.isPositive }.let { l -> if (l.isEmpty()) null else (if (l.size == 1) l[0].f() else if (short) "${l.first().f()}–${l.last().f().removePrefix("₹")}" else "${l.first().f()} to ${l.last().f()}") + unit }
        val (hour, day) = (if (short) "/h" else " per hour") to (if (short) "" else " per day")
        return if (there.isEmpty()) now?.let { if (w.wageBasis == WageBasis.HOURLY) one(listOf(Money(it.hourlyRatePaise)), hour) else one(listOf(Money(it.dailyRatePaise)), day) }.orEmpty()
            else listOfNotNull(one(there.filter { it.basis == WageBasis.DAILY }.map { it.dailyRate }, day), one(there.filter { it.basis == WageBasis.HOURLY }.map { it.hourlyRate }, hour)).joinToString(", ") }
    private fun rate(l: AttendanceLine) = if (l.basis == WageBasis.HOURLY) "${l.hourlyRate.f()}/h" else l.dailyRate.f()

    /** One line of the list of all workers. */
    private class Line(val worker: WorkerEntity, val name: String, val rate: String, val days: BigDecimal, val hours: BigDecimal, val before: Money, val earned: Money, val paid: Money, val ahead: Money, val due: Money)

    private fun much(days: BigDecimal, hours: BigDecimal): String { val d = if (days.compareTo(BigDecimal.ONE) == 0) "1 day" else "${n(days)} days"
        return if (hours.signum() <= 0) d else if (days.signum() == 0) "${n(hours)} h" else "$d, ${n(hours)} h" }

    private fun day(f: AttendanceFact): String { val l = f.line
        val worked = when { !f.present -> "Absent"; l.hours.signum() > 0 -> "${n(l.hours)} h"; l.fraction.compareTo(BigDecimal.ONE) == 0 -> "Full day"; l.fraction.compareTo(BigDecimal("0.5")) == 0 -> "Half day"; else -> "${n(l.fraction)} day" }
        return listOfNotNull(worked + if (l.overtimeHours.signum() > 0) " + ${n(l.overtimeHours)} h overtime at ${l.overtimeRatePerHour.f()}" else "", if (l.includedInContract) "in the agreed price" else null, entries[f.id]?.note?.trim()?.ifEmpty { null }).joinToString(", ") }

    private fun how(p: PaymentEntity) = when (p.type) { PaymentType.ADVANCE -> "Advance, ${p.mode.label}"; PaymentType.REFUND -> "Given back, ${p.mode.label}"; else -> p.mode.label }
    private fun note(p: PaymentEntity) = listOf(p.reference.trim(), p.notes.trim()).filter { it.isNotEmpty() }.joinToString(", ")

    /** Every day and payment in the order they happened, and what remained after it. */
    private fun dayByDay(heading: String, p: WagePeriod) = ReportSection.Table(heading, listOf("Date", "Attendance or payment", "Rate", "Wage", "Paid", "Remaining"),
        listOfNotNull(if (p.before.isZero) null else listOf(IndianFormat.date(from ?: 0), "Carried over from before", "", "", "", p.before.f())) + p.lines.map { l -> val pay = l.payment?.let { paid[it.id] }
            listOf(IndianFormat.date(l.epochDay), l.attendance?.let(::day) ?: pay?.let { x -> (if (x.type == PaymentType.PAYMENT) "Paid, " else "") + listOf(how(x), note(x)).filter { it.isNotEmpty() }.joinToString(", ") }.orEmpty(), l.attendance?.takeIf { it.present }?.let { rate(it.line) }.orEmpty(), if (l.attendance != null) l.change.f() else "", if (l.payment != null) (-l.change).f() else "", l.remaining.f()) },
        numeric = setOf(2, 3, 4, 5), totals = listOf("Total", much(p.days, p.hours), "", p.earned.f(), p.paid.f(), p.after.f()), widths = listOf(1.1f, 2.7f, .9f, 1.1f, 1.1f, 1.3f))

    fun ofOne(w: WorkerEntity): List<ReportSection> { val x = Person(w); val until = to?.let { " on ${IndianFormat.date(it)}" }.orEmpty()
        val before = x.wages.sumOfMoney { it.second.before.coerceAtLeastZero() }; val aheadBefore = x.wages.sumOfMoney { (-it.second.before).coerceAtLeastZero() }
        val rows = listOfNotNull(from?.let { "Remaining before ${IndianFormat.date(it)}" to before.f() }, if (aheadBefore.isPositive) "Paid ahead before ${IndianFormat.date(from ?: 0)}" to aheadBefore.f() else null,
            rate(w, x.wages.flatMap { it.second.lines }.mapNotNull { it.attendance?.line }).let { if (it.isEmpty()) null else "Wage rate" to it }, "Days worked" to much(x.days, x.hours), "Wages earned" to x.earned.f(), "Paid" to x.got.f(), "Remaining to pay$until" to x.due.f(), if (x.ahead.isPositive) "Paid ahead, kept apart" to x.ahead.f() else null,
            x.agreed.sumOfMoney { it.second.paid }.let { if (it.isZero) null else "Paid for work with an agreed price" to it.f() }, x.pays.filter { it.work == null }.sumOfMoney { it.amount }.let { if (it.isZero) null else "Paid without naming a work" to it.f() },
            WorkforceMath.unverified(x.mine.filter { range.contains(it.line.epochDay) }.map { it.line }).let { if (it.isPositive) "Still to be verified, of all that was paid" to it.f() else null })
        return listOfNotNull(ReportSection.KeyValues("Summary", rows, highlight = setOf(rows.indexOfFirst { it.first.startsWith("Remaining to pay") })),
            if (x.wages.size < 2) null else ReportSection.Table("By work", listOf("Work", "Days", "Earned", "Paid", "Ahead", "To pay"), x.wages.map { (a, p) -> listOf(a.title, n(p.days), p.earned.f(), p.paid.f(), p.ahead.f(), p.due.f()) }, numeric = (1..5).toSet(), totals = listOf("Total", n(x.days), x.earned.f(), x.got.f(), x.ahead.f(), x.due.f()), widths = listOf(2.6f, .8f, 1.2f, 1.2f, 1.1f, 1.2f)),
            ReportSection.Table("Payments", listOf("Date", "How", "Work", "Note", "Paid", "Remaining"), x.pays.map { listOf(IndianFormat.date(it.payment.epochDay), how(it.payment), it.work?.title ?: "No work named", note(it.payment), it.amount.f(), it.remained?.f().orEmpty()) }, numeric = setOf(4, 5), totals = listOf("Total", "", "", "", x.pays.sumOfMoney { it.amount }.f(), ""), widths = listOf(1.1f, 1.3f, 2f, 1.8f, 1.2f, 1.3f))) +
            x.wages.map { (a, p) -> dayByDay("${a.title}: day by day", p) } +
            x.agreed.filter { it.second.lines.any { l -> l.attendance != null } }.map { (a, p) -> ReportSection.Table("${a.title}: attendance, for reference (agreed price)", listOf("Date", "Attendance"), p.lines.mapNotNull { it.attendance }.map { listOf(IndianFormat.date(it.epochDay), day(it)) }, widths = listOf(1.1f, 6.9f)) } +
            listOfNotNull(if (x.wages.any { (_, p) -> p.before.isNegative || p.lines.any { it.remaining.isNegative } }) ReportSection.Paragraph("Note", "“Remaining” is what was still to be paid for that work after the day or payment. A minus means paid ahead.") else null,
                if (x.pays.isEmpty()) null else ReportSection.Paragraph("Received", "I have received the payments listed above.\n\nSignature or thumb print of ${w.name}: ______________________________   Date: ________________"))
    }

    /** [everyDay]: also the attendance of each worker, with what remained after every day. */
    fun ofAll(everyDay: Boolean): List<ReportSection> { val all = workers.map { Person(it) }.filterNot { it.isEmpty }.sortedBy { it.worker.name.lowercase() }
        // One line for each of them. In a period one for each work, so that every line adds up with what remained before; money paid ahead on one work is never set against another.
        val before = from != null; val lines = if (before) all.flatMap { x -> x.wages.map { (a, p) -> Line(x.worker, if (x.wages.size > 1) "${x.worker.name}, Account ${a.code}" else x.worker.name, rate(x.worker, p.lines.mapNotNull { it.attendance?.line }, short = true), p.days, p.hours, p.before, p.earned, p.paid, p.ahead, p.due) } }
            else all.filter { it.wages.isNotEmpty() }.map { x -> Line(x.worker, x.worker.name, rate(x.worker, x.wages.flatMap { it.second.lines }.mapNotNull { it.attendance?.line }, short = true), x.days, x.hours, Money.ZERO, x.earned, x.got, x.ahead, x.due) }
        val pays = all.flatMap { x -> x.pays.map { x.worker to it } }.sortedWith(compareBy({ it.second.payment.epochDay }, { it.second.payment.id }))
        val open = FinanceRepository.openPayments(pf, works.values.filter { it.byDay }.map { it.id }.toSet()).filter { (p, m) -> m.isPositive && p.type != PaymentType.REFUND && range.contains(p.epochDay) }.sortedBy { it.first.epochDay }
        val due = all.sumOfMoney { it.due }; val ahead = all.sumOfMoney { it.ahead }; val earned = all.sumOfMoney { it.earned }; val got = all.sumOfMoney { it.got }; val days = all.fold(BigDecimal.ZERO) { a, x -> a + x.days }
        val rows = listOfNotNull("Workers" to all.size.toString(), "Days worked" to much(days, all.fold(BigDecimal.ZERO) { a, x -> a + x.hours }), "Wages earned" to earned.f(), "Paid" to got.f(), "Remaining to pay, everybody together${to?.let { " on ${IndianFormat.date(it)}" }.orEmpty()}" to due.f(),
            if (ahead.isPositive) "Paid ahead, kept apart" to ahead.f() else null, open.sumOfMoney { it.second }.let { if (it.isPositive) "Paid for wages without saying to whom, not counted above" to it.f() else null })
        return listOfNotNull(ReportSection.KeyValues("Summary", rows, highlight = setOf(4)),
            ReportSection.Table("What remains for each", listOfNotNull("Name", "Role", "Per day", "Days", if (before) "Before" else null, "Earned", "Paid", "Ahead", "To pay"),
                lines.map { l -> listOfNotNull(l.name, l.worker.kind.label, l.rate, if (l.hours.signum() > 0 && l.days.signum() == 0) "${n(l.hours)} h" else n(l.days), if (before) l.before.f() else null, l.earned.f(), l.paid.f(), l.ahead.f(), l.due.f()) }, numeric = (2..if (before) 8 else 7).toSet(),
                totals = listOfNotNull("Total", "", "", n(days), if (before) "" else null, earned.f(), got.f(), ahead.f(), due.f()), widths = listOfNotNull(2f, 1.5f, .9f, .7f, if (before) 1.1f else null, 1.2f, 1.2f, 1.1f, 1.2f)),
            ReportSection.Table("Payments", listOf("Date", "Name", "How", "Work", "Paid", "Remaining"), pays.map { (w, p) -> listOf(IndianFormat.date(p.payment.epochDay), w.name, how(p.payment), p.work?.title ?: "No work named", p.amount.f(), p.remained?.f().orEmpty()) }, numeric = setOf(4, 5), totals = listOf("Total", "", "", "", pays.sumOfMoney { it.second.amount }.f(), ""), widths = listOf(1.1f, 1.8f, 1.3f, 2f, 1.2f, 1.3f)),
            if (open.isEmpty()) null else ReportSection.Table("Paid without saying to whom", listOf("Date", "Written on it", "How", "Work", "Amount"), open.map { (p, m) -> listOf(IndianFormat.date(p.epochDay), listOf(p.payeeName.trim(), note(p)).filter { it.isNotEmpty() }.joinToString(", "), how(p), works[p.workAccountId]?.title.orEmpty(), m.f()) }, numeric = setOf(4), totals = listOf("Total", "", "", "", open.sumOfMoney { it.second }.f()), widths = listOf(1.1f, 2f, 1.4f, 2.2f, 1.3f))) +
            (if (everyDay) all.flatMap { x -> x.wages.map { (a, p) -> dayByDay("${x.worker.name}, ${a.title}: day by day", p) } } else emptyList()) +
            ReportSection.Paragraph("Note", "What is paid ahead to one worker, or for one work, is not taken off what is still to be paid elsewhere. “Remaining” in the list of payments is what this worker still got for that work afterwards; a minus means paid ahead.")
    }
}

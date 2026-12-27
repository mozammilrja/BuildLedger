package com.buildledger.feature.workforce

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.buildledger.core.database.entity.WorkerEntity
import com.buildledger.core.database.entity.kind
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BadgeTone
import com.buildledger.core.designsystem.component.BlBadge
import com.buildledger.core.designsystem.component.BlButton
import com.buildledger.core.designsystem.component.BlButtonStyle
import com.buildledger.core.designsystem.component.BlCalendarGrid
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlDivider
import com.buildledger.core.designsystem.component.BlDropdown
import com.buildledger.core.designsystem.component.BlEmptyState
import com.buildledger.core.designsystem.component.BlIconButton
import com.buildledger.core.designsystem.component.BlInfoNote
import com.buildledger.core.designsystem.component.BlKeyValue
import com.buildledger.core.designsystem.component.BlLegend
import com.buildledger.core.designsystem.component.BlListScreen
import com.buildledger.core.designsystem.component.BlProgressBar
import com.buildledger.core.designsystem.component.BlScreen
import com.buildledger.core.designsystem.component.BlSectionHeader
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.designsystem.component.CalendarDay
import com.buildledger.core.finance.AttendanceDiscrepancy
import com.buildledger.core.finance.AttendanceFact
import com.buildledger.core.finance.DayMark
import com.buildledger.core.finance.WorkforceMath
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import com.buildledger.core.model.WorkerKind
import com.buildledger.core.model.WorkerRole
import com.buildledger.core.navigation.S032WorkAttendanceTab
import com.buildledger.core.navigation.S035WorkPaymentsTab
import com.buildledger.core.navigation.S045WorkerAttendanceHistory
import com.buildledger.core.navigation.S046WorkerPaymentHistory
import com.buildledger.core.navigation.S056DailyAttendanceSheet
import com.buildledger.core.navigation.S057MarkSingleAttendance
import com.buildledger.core.navigation.S059AttendanceCalendarView
import com.buildledger.core.navigation.S061AttendanceSummaryByWorker
import com.buildledger.core.navigation.S065EditAttendanceEntry
import com.buildledger.core.navigation.S069AttendanceEmptyState
import com.buildledger.core.ui.inr
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth

/** "4.5d Labour (₹500) + 12.5d Mistri (₹800)": days for each kind of worker, with the rate when all of them get the same. */
fun roleBreakdown(facts: List<AttendanceFact>): String = facts.groupBy { it.kind }.entries.sortedWith(compareBy(WorkerKind.ORDER) { it.key }).joinToString(" + ") { (kind, l) ->
    val rates = l.filterNot { it.line.includedInContract }.map { it.line.dailyRate }.distinct()
    "${days(WorkforceMath.loggedDays(l))} ${kind.label}" + (rates.singleOrNull()?.let { " (${it.inr()})" } ?: "")
}

// ---------------------------------------------------------------- 059 Calendar

/** 059 — Attendance calendar: P / ½ / A per day for one worker or everyone; tap a day, then open it in 056. */
@Composable
fun AttendanceCalendarScreen(nav: NavController, workerId: Long, vm: WorkforceViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val c = BlTheme.colors
    var month by rememberSaveable { mutableStateOf(YearMonth.from(vm.today)) }
    var selected by rememberSaveable { mutableLongStateOf(vm.today.toEpochDay()) }
    var who by rememberSaveable { mutableLongStateOf(workerId) }
    LaunchedEffect(s.loaded, s.project?.id, s.finance.ledger.attendance.isEmpty()) {
        if (s.loaded && s.project != null && s.finance.ledger.attendance.isEmpty()) {
            nav.navigate(S069AttendanceEmptyState(vm.today.toEpochDay())) { popUpTo<S059AttendanceCalendarView> { inclusive = true } }
        }
    }
    val facts = if (who > 0) s.factsOf(who) else s.facts
    val byDay = remember(facts) { facts.groupBy { it.epochDay } }
    val worker = s.worker(who)
    BlScreen(
        title = monthTitle(month.atDay(1)), loading = !s.loaded, subtitle = worker?.name ?: "Monthly attendance log", onBack = { nav.popBackStack() },
        actions = {
            BlIconButton("chevron_left", "Previous month") { month = month.minusMonths(1) }
            BlIconButton("chevron_right", "Next month", enabled = month < YearMonth.from(vm.today)) { month = month.plusMonths(1) }
        },
    ) {
        val people = listOf<WorkerEntity?>(null) + s.workers.filter { w -> w.isActive || s.facts.any { it.workerId == w.id } }
        BlDropdown(people, worker, { it?.name ?: "All workers" }, { who = it?.id ?: 0L }, fieldLabel = "Show", placeholder = "All workers")
        BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(BlSpace.md)) {
            BlCalendarGrid(monthCells(month) { d ->
                val mark = WorkforceMath.mark(byDay[d.toEpochDay()].orEmpty())
                CalendarDay(d.dayOfMonth, mark.symbol, when (mark) { DayMark.FULL -> BadgeTone.SUCCESS; DayMark.PARTIAL -> BadgeTone.WARNING; DayMark.ABSENT -> BadgeTone.ERROR; DayMark.NONE -> BadgeTone.NEUTRAL },
                    isToday = d.toEpochDay() == selected, says = IndianFormat.date(d.toEpochDay()) + when (mark) { DayMark.FULL -> ", full day"; DayMark.PARTIAL -> ", part of the day"; DayMark.ABSENT -> ", absent"; DayMark.NONE -> "" })
            }, onDay = { dom -> month.atDay(dom).takeIf { !it.isAfter(vm.today) }?.let { selected = it.toEpochDay() } })
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(BlSpace.md), verticalArrangement = Arrangement.spacedBy(BlSpace.xs)) {
                BlLegend(c.success, "P Full"); BlLegend(c.warning, "½ Part / hourly"); BlLegend(c.primary, "A Absent")
            }
        }
        val dayFacts = byDay[selected].orEmpty()
        BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(BlSpace.md)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    BlText("${IndianFormat.date(selected)} Selected", BlTheme.type.titleSm)
                    BlText(if (dayFacts.isEmpty()) "No attendance recorded" else "${IndianFormat.quantity(WorkforceMath.loggedDays(dayFacts))} man-days • ${WorkforceMath.wages(dayFacts).inr()} total",
                        BlTheme.type.bodySm, color = c.onSurfaceSecondary)
                }
                BlButton("Open", style = BlButtonStyle.SECONDARY, height = 36.dp) { nav.navigate(S056DailyAttendanceSheet(selected)) }
            }
        }
        val inMonth = facts.filter { YearMonth.from(LocalDate.ofEpochDay(it.epochDay)) == month }
        if (inMonth.isNotEmpty()) BlCard(Modifier.fillMaxWidth(), verticalSpacing = BlSpace.xs) {
            BlKeyValue("Man-days in ${monthTitle(month.atDay(1))}", IndianFormat.quantity(WorkforceMath.loggedDays(inMonth)))
            BlKeyValue("Wages from attendance", WorkforceMath.wages(inMonth).inr())
            if (who > 0) BlKeyValue("Days absent", inMonth.groupBy { it.epochDay }.count { (_, l) -> l.none { it.present } }.toString())
        }
    }
}

// ---------------------------------------------------------------- 060 By work

/** 060 — Attendance summary by work account: man-days by role and the engine's wage total per account. */
@Composable
fun AttendanceByWorkScreen(nav: NavController, accountId: Long, vm: WorkforceViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val c = BlTheme.colors
    val groups = s.facts.groupBy { it.accountId }.filterKeys { accountId <= 0 || it == accountId }.mapNotNull { (id, l) -> s.account(id)?.let { it to l } }
    BlListScreen("Attendance by work", loading = !s.loaded, subtitle = "${IndianFormat.quantity(WorkforceMath.loggedDays(groups.flatMap { it.second }))} total man-days", onBack = { nav.popBackStack() }) {
        if (s.loaded && groups.isEmpty()) item { BlEmptyState("work", "No attendance yet", "Attendance marked against work accounts is summarised here.") }
        items(groups, key = { it.first.id }) { (a, l) ->
            val sum = s.summary(a.id)
            val covered = WorkforceMath.loggedDays(l.filter { it.line.includedInContract })
            LineCard(a.label(), subtitle = listOfNotNull(roleBreakdown(l),
                if (covered.signum() > 0) "${days(covered)} in contract" else null,
                if (!a.pricing.isWage) "${a.pricing.label}: no wage cost" else null).joinToString(" • "),
                onClick = { nav.navigate(S032WorkAttendanceTab(a.id)) }) {
                MonoValue(if (a.pricing.isWage) (sum?.wages?.total ?: WorkforceMath.wages(l)).inr() else "—")
            }
        }
        if (groups.isNotEmpty()) item { BlInfoNote("Wage totals are the engine's figures for daily-wage and hourly accounts. On fixed, area and milestone work, attendance is kept for reference only.", icon = "info") }
    }
}

// ---------------------------------------------------------------- 061 By worker

/** 061 — Attendance summary by worker: days × rate and wages earned. */
@Composable
fun AttendanceByWorkerScreen(nav: NavController, workerId: Long, vm: WorkforceViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val groups = s.facts.groupBy { it.workerId }.filterKeys { workerId <= 0 || it == workerId }.toList()
        .sortedByDescending { WorkforceMath.wages(it.second) }
    BlListScreen("Attendance by worker", loading = !s.loaded, subtitle = "${WorkforceMath.wages(groups.flatMap { it.second }).inr()} total earned", onBack = { nav.popBackStack() },
        actions = { if (workerId > 0) BlIconButton("groups", "All workers") { nav.navigate(S061AttendanceSummaryByWorker()) } }) {
        if (s.loaded && groups.isEmpty()) item { BlEmptyState("person", "No attendance yet", "Each worker's days and wages appear here once attendance is marked.") }
        items(groups, key = { it.first }) { (wid, l) ->
            val rates = l.filterNot { it.line.includedInContract }.map { it.line.dailyRate }.distinct()
            val d = WorkforceMath.loggedDays(l)
            LineCard(s.worker(wid)?.name ?: "Worker", subtitle = "${IndianFormat.quantity(d.setScale(1, java.math.RoundingMode.HALF_UP))} days" +
                (rates.singleOrNull()?.let { " × ${it.inr()}/day" } ?: if (rates.size > 1) " • ${rates.size} rates" else ""),
                onClick = { nav.navigate(S045WorkerAttendanceHistory(wid)) }) { MonoValue(WorkforceMath.wages(l).inr()) }
        }
    }
}

// ---------------------------------------------------------------- 062 Mistri vs labour

/** 062 — Mistri vs labour: skilled share of man-days, with days, average daily wage and cost per group. */
@Composable
fun MistriVsLabourScreen(nav: NavController, vm: WorkforceViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val split = WorkforceMath.skillSplit(s.facts)
    BlScreen("Mistri vs Labour", loading = !s.loaded, subtitle = "Skilled vs general labour ratio", onBack = { nav.popBackStack() }) {
        if (s.loaded && s.facts.isEmpty()) { BlEmptyState("pie_chart", "No attendance yet", "The skilled/general split appears once attendance is marked."); return@BlScreen }
        HeroCard("Skilled Mistri share", "${split.skilledPercent}%",
            caption = "${IndianFormat.quantity(split.skilledDays)} Mistri & skilled days vs ${IndianFormat.quantity(split.generalDays)} labour & helper days") {
            BlProgressBar(split.skilledPercent / 100f, height = 6.dp)
        }
        fun avg(m: Money, d: BigDecimal) = WorkforceMath.averageDailyRate(m, d)?.let { " • Avg ${it.inr()}/day" } ?: ""
        LineCard("Mistri & Skilled", subtitle = "${IndianFormat.quantity(split.skilledDays)} man-days${avg(split.skilledWage, split.skilledDays)}") { MonoValue(split.skilledWage.inr()) }
        LineCard("General Labour", subtitle = "${IndianFormat.quantity(split.generalDays)} man-days${avg(split.generalWage, split.generalDays)}") { MonoValue(split.generalWage.inr()) }
        BlSectionHeader("By role")
        s.facts.groupBy { it.kind }.entries.sortedWith(compareBy(WorkerKind.ORDER) { it.key }).forEach { (kind, l) ->
            LineCard(kind.label, subtitle = "${IndianFormat.quantity(WorkforceMath.loggedDays(l))} man-days${avg(WorkforceMath.wages(l), WorkforceMath.days(l))}") { MonoValue(WorkforceMath.wages(l).inr()) }
        }
        BlInfoNote("General labour = Labour and Helper roles; every other role counts as skilled. A role you named yourself counts as you chose. Wages exclude days covered by a contract.", icon = "info")
    }
}

// ---------------------------------------------------------------- 063 Overtime & half-day log

private data class ShiftLog(val fact: AttendanceFact, val overtime: Boolean)

/** 063 — Overtime & half-day log: part days and overtime, newest first; tap to edit (065). */
@Composable
fun OvertimeHalfDayScreen(nav: NavController, vm: WorkforceViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val c = BlTheme.colors
    val log = s.facts.flatMap { f ->
        listOfNotNull(
            ShiftLog(f, false).takeIf { f.present && (f.line.hours.signum() > 0 || f.fraction < BigDecimal.ONE) },
            ShiftLog(f, true).takeIf { f.line.overtimeHours.signum() > 0 },
        )
    }.sortedWith(compareByDescending<ShiftLog> { it.fact.epochDay }.thenBy { it.overtime })
    BlListScreen("Overtime & half-days", loading = !s.loaded, subtitle = "Shift adjustments log", onBack = { nav.popBackStack() }) {
        if (s.loaded && log.isEmpty()) item { BlEmptyState("more_time", "No adjustments", "Half days, part days and overtime will be listed here.") }
        items(log, key = { "${it.fact.id}-${it.overtime}" }) { (f, ot) ->
            val e = s.entry(f.id)
            val name = s.worker(f.workerId)?.name ?: "Worker"
            val title = if (ot) "$name — Overtime (+${IndianFormat.quantity(f.line.overtimeHours)}h)" else "$name — ${e?.let { if (it.status.name == "HALF_DAY") "Half Day" else shiftLabel(it) } ?: "Part day"}"
            LineCard(title, subtitle = listOfNotNull(IndianFormat.date(f.epochDay), e?.note?.ifBlank { null }).joinToString(" • "),
                onClick = { nav.navigate(S065EditAttendanceEntry(f.id)) }) {
                when {
                    f.line.includedInContract -> MonoValue("In contract", c.onSurfaceSecondary)
                    ot -> MonoValue("+" + f.overtimeWage.inr(), c.success)
                    f.line.hours.signum() > 0 -> MonoValue("${IndianFormat.quantity(f.line.hours)} h (${(f.wage - f.overtimeWage).inr()})", c.warning)
                    else -> MonoValue("${IndianFormat.quantity(f.fraction)} d (${(f.wage - f.overtimeWage).inr()})", c.warning)
                }
            }
        }
    }
}

// ---------------------------------------------------------------- 064 Weekly roll-up

/** 064 — Weekly roll-up: seven days ending on the chosen date, man-days and wage bill per day. */
@Composable
fun WeeklyRollUpScreen(nav: NavController, epochDay: Long, vm: WorkforceViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val c = BlTheme.colors
    var end by rememberSaveable { mutableLongStateOf(if (epochDay < 0) vm.today.toEpochDay() else epochDay) }
    val week = WorkforceMath.week(s.facts, end)
    BlListScreen(
        "Weekly roll-up", loading = !s.loaded, subtitle = "${LocalDate.ofEpochDay(week.from).format(java.time.format.DateTimeFormatter.ofPattern("dd/MM"))} — ${IndianFormat.date(week.to)}",
        onBack = { nav.popBackStack() },
        actions = {
            BlIconButton("chevron_left", "Previous week") { end -= 7 }
            BlIconButton("chevron_right", "Next week", enabled = end < vm.today.toEpochDay()) { end = minOf(end + 7, vm.today.toEpochDay()) }
        },
    ) {
        item { HeroCard("Weekly wage bill", week.wage.inr(), trailingValue = "${IndianFormat.quantity(week.manDays)} man-days") }
        items(week.days, key = { it.epochDay }) { d ->
            BlCard(Modifier.fillMaxWidth(), onClick = { nav.navigate(S056DailyAttendanceSheet(d.epochDay)) }, padding = PaddingValues(BlSpace.md)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BlText(dayMonth(d.epochDay), BlTheme.type.titleSm, Modifier.weight(1f).padding(end = BlSpace.sm))
                    BlText(if (d.entries == 0) "—" else "${IndianFormat.quantity(d.manDays.setScale(1, java.math.RoundingMode.HALF_UP))} d", BlTheme.type.monoSm, Modifier.weight(1f).padding(end = BlSpace.sm), color = c.onSurfaceSecondary)
                    MonoValue(if (d.entries == 0) "—" else d.wage.inr(), if (d.entries == 0) c.onSurfaceMuted else c.onSurface)
                }
            }
        }
    }
}

// ---------------------------------------------------------------- 066 Discrepancy audit

/** 066 — Attendance discrepancy alert: recorded days against payments, double bookings, payments with no attendance. Facts only. */
@Composable
fun DiscrepancyScreen(nav: NavController, accountId: Long, vm: WorkforceViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val c = BlTheme.colors
    val all = s.discrepancies
    val list = if (accountId > 0) all.filter { d ->
        when (d) {
            is AttendanceDiscrepancy.AccountPaidOverWages -> d.accountId == accountId
            is AttendanceDiscrepancy.WorkerPaidOverWages -> d.accountId == accountId
            is AttendanceDiscrepancy.DoubleBooked -> accountId in d.accountIds
            is AttendanceDiscrepancy.PaidWithoutAttendance -> false
        }
    } else all
    val lead = list.filterIsInstance<AttendanceDiscrepancy.AccountPaidOverWages>().firstOrNull()
    val leadWorker = list.firstNotNullOfOrNull { it.workerId() }
    BlScreen(
        "Discrepancy audit", loading = !s.loaded, subtitle = s.account(accountId.takeIf { it > 0 })?.label(), onBack = { nav.popBackStack() },
        bottomBar = if (list.isEmpty()) null else ({
            BlButton("Review Payments", Modifier.weight(1f), style = BlButtonStyle.SECONDARY) {
                when {
                    lead != null -> nav.navigate(S035WorkPaymentsTab(lead.accountId))
                    leadWorker != null -> nav.navigate(S046WorkerPaymentHistory(leadWorker))
                }
            }
            BlButton("Add Missing Days", Modifier.weight(1f)) {
                // The worker must come from a finding on the same account, so 057 never opens a worker on an account they aren't on.
                val missingAccount = lead?.accountId ?: 0L
                val missingWorker = if (missingAccount <= 0L) leadWorker ?: 0L else list.firstNotNullOfOrNull { d ->
                    when (d) {
                        is AttendanceDiscrepancy.WorkerPaidOverWages -> d.workerId.takeIf { d.accountId == missingAccount }
                        is AttendanceDiscrepancy.DoubleBooked -> d.workerId.takeIf { missingAccount in d.accountIds }
                        else -> null
                    }
                } ?: 0L
                nav.navigate(S057MarkSingleAttendance(workerId = missingWorker, accountId = missingAccount))
            }
        }),
    ) {
        if (s.loaded && list.isEmpty()) {
            BlEmptyState("verified", "No discrepancies", "Recorded attendance and payments line up${if (accountId > 0) " on this account" else ""}: no account is paid beyond its wages, and no worker is marked on two accounts the same day.")
            return@BlScreen
        }
        if (lead != null) {
            val acc = s.account(lead.accountId)
            HeroCard("Unverified overpayment", lead.difference.inr(), borderColor = c.warning,
                caption = "${acc?.let { "Account ${it.code}" } ?: "Account"} payments (${lead.paid.inr()}) exceed logged attendance wages (${lead.wages.inr()}).")
            BlCard(Modifier.fillMaxWidth(), verticalSpacing = BlSpace.sm) {
                BlKeyValue("Logged Attendance (${IndianFormat.quantity(lead.days)} d)", lead.wages.inr())
                BlKeyValue("Total Payments Logged", lead.paid.inr())
                BlDivider()
                BlKeyValue("Difference", "+" + lead.difference.inr(), emphasis = true, valueColor = c.warning)
            }
        }
        val rest = list.filter { it !== lead }
        if (rest.isNotEmpty()) BlSectionHeader(if (lead != null) "Other findings" else "${rest.size} finding${if (rest.size == 1) "" else "s"}")
        rest.forEach { d -> Finding(d, s, nav) }
        BlInfoNote("These are facts from your records. Nothing is changed automatically: correct attendance, verify or reverse a payment, or mark the overpayment as verified on the account.", icon = "info")
    }
}

@Composable
private fun Finding(d: AttendanceDiscrepancy, s: WorkforceSnapshot, nav: NavController) {
    val c = BlTheme.colors
    fun acct(id: Long) = s.account(id)?.let { "Account ${it.code}" } ?: "an account"
    fun who(id: Long) = s.worker(id)?.name ?: "Worker"
    when (d) {
        is AttendanceDiscrepancy.AccountPaidOverWages -> LineCard("${acct(d.accountId)} paid beyond wages", monoSubtitle = false,
            subtitle = "Payments ${d.paid.inr()} vs ${IndianFormat.quantity(d.days)} d of wages ${d.wages.inr()}",
            onClick = { nav.navigate(S035WorkPaymentsTab(d.accountId)) }) { MonoValue("+" + d.difference.inr(), c.warning) }
        is AttendanceDiscrepancy.WorkerPaidOverWages -> LineCard("${who(d.workerId)} paid beyond wages", monoSubtitle = false,
            subtitle = "${acct(d.accountId)}: paid ${d.paid.inr()} vs ${IndianFormat.quantity(d.days)} d earned ${d.earned.inr()}",
            onClick = { nav.navigate(S046WorkerPaymentHistory(d.workerId)) }) { MonoValue("+" + d.difference.inr(), c.warning) }
        is AttendanceDiscrepancy.PaidWithoutAttendance -> LineCard("${who(d.workerId)} paid with no attendance", monoSubtitle = false,
            subtitle = "${d.payments} payment${if (d.payments == 1) "" else "s"} recorded, no days marked",
            onClick = { nav.navigate(S046WorkerPaymentHistory(d.workerId)) }) { MonoValue(d.paid.inr(), c.warning) }
        is AttendanceDiscrepancy.DoubleBooked -> LineCard("${who(d.workerId)} on ${d.accountIds.size} accounts", monoSubtitle = false,
            subtitle = "${IndianFormat.date(d.epochDay)}: ${d.accountIds.joinToString(" & ") { acct(it) }}, ${IndianFormat.quantity(d.totalFraction)} days in total",
            onClick = { nav.navigate(S045WorkerAttendanceHistory(d.workerId)) }) { BlBadge("Same day", tone = BadgeTone.WARNING) }
    }
}

// ---------------------------------------------------------------- 067 Site headcount

/** 067 — Daily site headcount: workers present against the roster, by role. */
@Composable
fun SiteHeadcountScreen(nav: NavController, epochDay: Long, vm: WorkforceViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val c = BlTheme.colors
    var day by rememberSaveable { mutableLongStateOf(if (epochDay < 0) vm.today.toEpochDay() else epochDay) }
    val dayFacts = s.facts.filter { it.epochDay == day }
    val roster = s.activeWorkers.associate { it.id to it.kind }
    val rows = WorkforceMath.headcount(dayFacts, roster)
    val present = rows.sumOf { it.present }
    val total = rows.sumOf { it.total }
    BlListScreen(
        "Site headcount", loading = !s.loaded, subtitle = "${IndianFormat.date(day)} • ${weekday(day)}", onBack = { nav.popBackStack() },
        actions = {
            BlIconButton("chevron_left", "Previous day") { day -= 1 }
            BlIconButton("chevron_right", "Next day", enabled = day < vm.today.toEpochDay()) { day += 1 }
        },
    ) {
        item {
            HeroCard("Total on site", "$present / $total", trailingValue = if (total > 0) "${present * 100 / total}% Present" else null, trailingColor = c.success,
                caption = if (dayFacts.isEmpty()) "No attendance marked for this day yet." else null)
        }
        items(rows, key = { it.kind.key }) { r ->
            BlCard(Modifier.fillMaxWidth(), onClick = { nav.navigate(S056DailyAttendanceSheet(day)) }, padding = PaddingValues(BlSpace.md)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BlText(kindGroup(r.kind), BlTheme.type.titleSm, Modifier.weight(1f).padding(end = BlSpace.sm))
                    MonoValue("${r.present} / ${r.total}", if (r.present < r.total) c.onSurface else c.success)
                }
            }
        }
        if (s.loaded && rows.isEmpty()) item { BlEmptyState("badge", "No workers", "Add workers to see the daily headcount.") }
    }
}

private fun kindGroup(k: WorkerKind): String = if (k.own.isNotEmpty()) k.label else when (k.role) {
    WorkerRole.MISTRI -> "Mistri (Skilled Masons)"
    WorkerRole.LABOUR -> "General Labour"
    WorkerRole.HELPER -> "Site Helpers"
    else -> k.label
}

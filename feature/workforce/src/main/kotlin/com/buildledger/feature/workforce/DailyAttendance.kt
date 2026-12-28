package com.buildledger.feature.workforce

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.toRoute
import com.buildledger.core.common.Outcome
import com.buildledger.core.common.TimeSource
import com.buildledger.core.data.repo.AttendanceDraft
import com.buildledger.core.data.repo.WorkforceRepository
import com.buildledger.core.database.entity.AttendanceEntity
import com.buildledger.core.database.entity.RateHistoryEntity
import com.buildledger.core.database.entity.WorkAccountEntity
import com.buildledger.core.database.entity.WorkerEntity
import com.buildledger.core.database.entity.kind
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BlMessages
import com.buildledger.core.designsystem.component.BlAlertBanner
import com.buildledger.core.designsystem.component.BlAttendanceToggle
import com.buildledger.core.designsystem.component.BlBottomSheet
import com.buildledger.core.designsystem.component.BlButton
import com.buildledger.core.designsystem.component.BlButtonStyle
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlEmptyState
import com.buildledger.core.designsystem.component.BlIconButton
import com.buildledger.core.designsystem.component.BlListScreen
import com.buildledger.core.designsystem.component.BlNavRow
import com.buildledger.core.designsystem.component.BlPickerField
import com.buildledger.core.designsystem.component.BlScreen
import com.buildledger.core.designsystem.component.BlStatStrip
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.designsystem.component.blClickable
import com.buildledger.core.finance.AttendanceFact
import com.buildledger.core.finance.WorkforceMath
import com.buildledger.core.model.AttendanceStatus
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import com.buildledger.core.navigation.S012CreateProject
import com.buildledger.core.navigation.S041AllWorkersContractors
import com.buildledger.core.navigation.S042AddWorker
import com.buildledger.core.navigation.S047AllContractorsList
import com.buildledger.core.navigation.S056DailyAttendanceSheet
import com.buildledger.core.navigation.S057MarkSingleAttendance
import com.buildledger.core.navigation.S058BulkAttendanceEntry
import com.buildledger.core.navigation.S059AttendanceCalendarView
import com.buildledger.core.navigation.S060AttendanceSummaryByWork
import com.buildledger.core.navigation.S061AttendanceSummaryByWorker
import com.buildledger.core.navigation.S062MistriVsLabourBreakdown
import com.buildledger.core.navigation.S063OvertimeHalfDayLog
import com.buildledger.core.navigation.S064WeeklyAttendanceRollUp
import com.buildledger.core.navigation.S065EditAttendanceEntry
import com.buildledger.core.navigation.S066AttendanceDiscrepancyAlert
import com.buildledger.core.navigation.S067DailySiteHeadcountReport
import com.buildledger.core.navigation.S068AttendanceDatePickerSheet
import com.buildledger.core.navigation.S069AttendanceEmptyState
import com.buildledger.core.navigation.S070AttendanceExportSheet
import com.buildledger.core.navigation.S293WorkerAccount
import com.buildledger.core.navigation.S294PayWorker
import com.buildledger.core.navigation.S295WagesToPay
import com.buildledger.core.ui.inr
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.time.LocalDate
import javax.inject.Inject

/** Saved-state key through which the 068 date picker returns the chosen epoch day to 056 / 057 / 058. */
internal const val KEY_DAY = "attendance.day"

data class AttendanceRow(
    val worker: WorkerEntity,
    val account: WorkAccountEntity?,
    val rate: RateHistoryEntity?,
    val entry: AttendanceEntity?,
    /** The engine's view of [entry] (wage after contract coverage). */
    val fact: AttendanceFact?,
    /** Other accounts the worker is marked on the same day. */
    val alsoOn: List<WorkAccountEntity> = emptyList(),
)

data class DayState(val snapshot: WorkforceSnapshot = WorkforceSnapshot(), val date: LocalDate = LocalDate.now(), val rows: List<AttendanceRow> = emptyList()) {
    val dayFacts: List<AttendanceFact> get() = snapshot.facts.filter { it.epochDay == date.toEpochDay() }
    val presentDays: BigDecimal get() = WorkforceMath.loggedDays(dayFacts)
    /** Workers marked on this day who weren't present on any account. */
    val absent: Int get() = dayFacts.groupBy { it.workerId }.count { (_, l) -> l.none { it.present } }
    val wages: Money get() = WorkforceMath.wages(dayFacts)
}

/**
 * 056 — Daily attendance sheet. One row per active worker; each worker is marked against their current work
 * assignment (or the first daily-wage account when unassigned). The wage rate on that date is captured on save.
 */
@HiltViewModel
class DailyAttendanceViewModel @Inject constructor(
    handle: SavedStateHandle,
    data: WorkforceData,
    private val repo: WorkforceRepository,
    time: TimeSource,
) : ViewModel() {
    val today: LocalDate = time.today()
    private val initial = handle.toRoute<S056DailyAttendanceSheet>().epochDay.let { if (it < 0) today.toEpochDay() else it }
    private val day = MutableStateFlow(initial)
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)

    val state = combine(data.snapshot(), day) { s, d -> build(s, LocalDate.ofEpochDay(d)) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DayState(date = LocalDate.ofEpochDay(initial)))

    private fun build(s: WorkforceSnapshot, d: LocalDate): DayState {
        val day = d.toEpochDay()
        val entries = s.finance.ledger.attendance.filter { it.epochDay == day }
        val shown = s.workers.filter { w -> w.isActive || entries.any { it.workerId == w.id } }
        return DayState(s, d, shown.map { w ->
            val mine = entries.filter { it.workerId == w.id }.sortedByDescending { it.fraction }
            val entry = mine.firstOrNull()
            val account = entry?.let { s.account(it.workAccountId) } ?: s.defaultAccount(w.id, day)
            AttendanceRow(w, account, s.rateOn(w.id, day), entry, entry?.let { e -> s.facts.firstOrNull { it.id == e.id } },
                mine.drop(1).mapNotNull { s.account(it.workAccountId) })
        })
    }

    fun setDay(epochDay: Long) { day.value = epochDay }

    fun mark(row: AttendanceRow, status: AttendanceStatus) = viewModelScope.launch {
        val s = state.value
        val account = row.account ?: run { messages.tryEmit("Create a work account before marking attendance"); return@launch }
        val e = row.entry
        val result = repo.mark(s.snapshot.projectId, AttendanceDraft(row.worker.id, account.id, s.date.toEpochDay(), status,
            overtimeHours = e?.overtimeHours ?: BigDecimal.ZERO, includedInContract = e?.includedInContract ?: false, note = e?.note ?: ""))
        if (result is Outcome.Invalid) messages.tryEmit(result.errors.values.first())
    }
}

/** 056 — Daily attendance sheet (bottom nav: Work). */
@Composable
fun DailyAttendanceScreen(nav: NavController, entry: NavBackStackEntry, vm: DailyAttendanceViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    PickedDay(entry, vm::setDay)
    val snap = s.snapshot
    val snack = remember { SnackbarHostState() }
    var reports by remember { mutableStateOf(false) }
    BlMessages(vm.messages, snack)
    // A project with no attendance at all shows the 069 empty state instead.
    LaunchedEffect(snap.loaded, snap.project?.id, snap.finance.ledger.attendance.isEmpty()) {
        if (snap.loaded && snap.project != null && snap.finance.ledger.attendance.isEmpty()) {
            nav.navigate(S069AttendanceEmptyState(s.date.toEpochDay())) { popUpTo<S056DailyAttendanceSheet> { inclusive = true } }
        }
    }
    val c = BlTheme.colors
    BlListScreen(
        title = "Daily attendance", loading = !snap.loaded,
        subtitle = listOfNotNull(IndianFormat.date(s.date), snap.project?.name).joinToString(" • "),
        onBack = { nav.popBackStack() },
        snackbar = snack,
        actions = {
            BlIconButton("more_vert", "Attendance reports") { reports = true }
            BlIconButton("calendar_month", "Attendance calendar") { nav.navigate(S059AttendanceCalendarView()) }
            BlIconButton("checklist", "Bulk attendance", primary = true) { nav.navigate(S058BulkAttendanceEntry(epochDay = s.date.toEpochDay())) }
        },
        header = {
            Column(Modifier.padding(horizontal = BlSpace.page), verticalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
                BlPickerField(IndianFormat.date(s.date) + if (s.date == vm.today) " • Today" else " • ${weekday(s.date.toEpochDay())}", trailingIcon = "calendar_month", mono = true) {
                    nav.navigate(S068AttendanceDatePickerSheet(s.date.toEpochDay()))
                }
                BlStatStrip(listOf(
                    Triple("Present", IndianFormat.quantity(s.presentDays), null),
                    Triple("Absent", s.absent.toString(), null),
                    Triple(if (s.date == vm.today) "Today wage" else "Day wage", s.wages.inr(), null),
                ))
            }
        },
    ) {
        if (snap.loaded && snap.project == null) item {
            BlEmptyState("domain_add", "No project yet", "Create a project first; attendance is kept per project.",
                primaryAction = "Create project", onPrimary = { nav.navigate(S012CreateProject) })
        } else if (snap.loaded && s.rows.isEmpty()) item {
            BlEmptyState("groups", "No active workers", "Add your Mistri and labour first, then mark their attendance here every day.",
                primaryAction = "Add worker", onPrimary = { nav.navigate(S042AddWorker()) })
        }
        if (snap.discrepancies.isNotEmpty()) item {
            BlAlertBanner("${snap.discrepancies.size} attendance discrepanc${if (snap.discrepancies.size == 1) "y" else "ies"}",
                "Payments and recorded days don't line up. Tap to see the facts.", onClick = { nav.navigate(S066AttendanceDiscrepancyAlert()) })
        }
        items(s.rows, key = { it.worker.id }) { r ->
            BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(BlSpace.md)) {
                Row(Modifier.fillMaxWidth().blClickable(enabled = r.entry != null) { r.entry?.let { nav.navigate(S065EditAttendanceEntry(it.id)) } }, verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f).padding(end = BlSpace.sm)) {
                        BlText(r.worker.name, BlTheme.type.titleMd)
                        BlText(listOfNotNull(r.worker.kind.label, r.rate?.let { "${Money(it.dailyRatePaise).inr()}/day" } ?: "No rate", r.account?.let { "Account ${it.code}" }).joinToString(" • "),
                            BlTheme.type.monoSm, color = c.onSurfaceSecondary, maxLines = 1)
                    }
                    BlText(when {
                        r.fact == null -> "—"
                        r.fact.line.includedInContract -> "In contract"
                        else -> r.fact.wage.inr()
                    }, BlTheme.type.monoSm, color = if (r.fact?.line?.includedInContract == true) c.onSurfaceSecondary else c.onSurface)
                }
                BlAttendanceToggle(r.entry?.status?.let { if (it == AttendanceStatus.CUSTOM || it == AttendanceStatus.HOURLY) null else it }, { vm.mark(r, it) })
                val notes = listOfNotNull(
                    r.entry?.takeIf { it.status == AttendanceStatus.CUSTOM || it.status == AttendanceStatus.HOURLY }?.let { "${shiftLabel(it)} — tap the name to edit" },
                    r.entry?.takeIf { it.overtimeHours.signum() > 0 }?.let { "+ ${IndianFormat.quantity(it.overtimeHours)} h overtime" },
                    r.alsoOn.takeIf { it.isNotEmpty() }?.let { a -> "Also marked on ${a.joinToString { "Account ${it.code}" }}" },
                    if (!r.worker.isActive) "Inactive worker" else null,
                )
                if (notes.isNotEmpty()) BlText(notes.joinToString(" • "), BlTheme.type.monoSm, color = c.warning)
                // What this person still gets, and paying it, without leaving the list.
                val wages = snap.wages(r.worker.id)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).heightIn(min = 48.dp).blClickable(onClick = { nav.navigate(S293WorkerAccount(r.worker.id)) }), verticalArrangement = Arrangement.Center) {
                        BlText(wagesText(wages), BlTheme.type.bodyMd, color = if (wages.paidOver.isPositive && !wages.due.isPositive) c.warning else c.onSurfaceSecondary)
                        snap.notCounted(r.worker.id).let { if (it.isPositive) BlText(stringResource(R.string.wage_not_counted, it.inr()), BlTheme.type.bodySm, color = c.warning) }
                    }
                    val pay = stringResource(R.string.pay_title, r.worker.name)
                    if (wages.due.isPositive) BlButton(stringResource(R.string.wage_pay), Modifier.semantics { contentDescription = pay }, style = BlButtonStyle.SECONDARY, icon = "payments") { nav.navigate(S294PayWorker(r.worker.id)) }
                }
            }
        }
    }
    if (reports) BlBottomSheet("Attendance & crew", onDismiss = { reports = false }) {
        Column(Modifier.padding(horizontal = BlSpace.page)) {
            val day = s.date.toEpochDay()
            listOf<Triple<String, String, Any>>(
                Triple("payments", stringResource(R.string.wages_title), S295WagesToPay),
                Triple("groups", "Workers & crew", S041AllWorkersContractors),
                Triple("engineering", "Contractors", S047AllContractorsList),
                Triple("person_add", "Mark single attendance", S057MarkSingleAttendance(epochDay = day)),
                Triple("work", "Attendance by work", S060AttendanceSummaryByWork()),
                Triple("person", "Attendance by worker", S061AttendanceSummaryByWorker()),
                Triple("pie_chart", "Mistri vs labour", S062MistriVsLabourBreakdown),
                Triple("more_time", "Overtime & half-days", S063OvertimeHalfDayLog),
                Triple("date_range", "Weekly roll-up", S064WeeklyAttendanceRollUp(day)),
                Triple("badge", "Site headcount", S067DailySiteHeadcountReport(day)),
                Triple("warning", "Discrepancy audit", S066AttendanceDiscrepancyAlert()),
                Triple("ios_share", "Export attendance", S070AttendanceExportSheet),
            ).forEach { (icon, title, route) -> BlNavRow(title, icon = icon) { reports = false; nav.navigate(route) } }
        }
    }
}

// ---------------------------------------------------------------- 069 Empty state

/** 069 — Attendance empty state: the project has no attendance yet (reached from 056 / 059). */
@Composable
fun AttendanceEmptyScreen(nav: NavController, epochDay: Long, vm: WorkforceViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val day = if (epochDay < 0) vm.today.toEpochDay() else epochDay
    // Once attendance exists (e.g. marked from another screen), show the daily sheet instead.
    LaunchedEffect(s.loaded, s.finance.ledger.attendance.isEmpty()) {
        if (s.loaded && s.finance.ledger.attendance.isNotEmpty()) nav.navigate(S056DailyAttendanceSheet(day)) { popUpTo<S069AttendanceEmptyState> { inclusive = true } }
    }
    BlScreen("Daily attendance", subtitle = "${IndianFormat.date(day)} • ${weekday(day)}", onBack = { nav.popBackStack() },
        contentPadding = PaddingValues(BlSpace.page)) {
        Column(Modifier.fillMaxWidth().padding(top = BlSpace.xl * 4), horizontalAlignment = Alignment.CenterHorizontally) {
            val hasWorkers = s.activeWorkers.isNotEmpty()
            BlEmptyState("event_busy", "No attendance logged",
                if (hasWorkers) "No labour or Mistri shifts recorded for ${longDay(day)}." else "Add your Mistri and labour first, then mark their attendance.",
                primaryAction = if (hasWorkers) "Mark Attendance" else "Add worker",
                onPrimary = { if (hasWorkers) nav.navigate(S057MarkSingleAttendance(epochDay = day)) else nav.navigate(S042AddWorker()) },
                secondaryAction = if (hasWorkers) "Mark all workers" else null, onSecondary = { nav.navigate(S058BulkAttendanceEntry(epochDay = day)) })
        }
    }
}

/** Applies the day returned by the 068 picker through this entry's saved state, then clears it. */
@Composable
internal fun PickedDay(entry: NavBackStackEntry, onPicked: (Long) -> Unit) {
    val picked by entry.savedStateHandle.getStateFlow(KEY_DAY, -1L).collectAsStateWithLifecycle()
    LaunchedEffect(picked) { if (picked >= 0) { onPicked(picked); entry.savedStateHandle[KEY_DAY] = -1L } }
}

/** After saving attendance: if the flow started on the 069 empty state, go to the daily sheet in its place; else go back. */
fun NavController.afterAttendanceSaved(epochDay: Long) {
    if (previousBackStackEntry?.destination?.hasRoute(S069AttendanceEmptyState::class) == true) {
        navigate(S056DailyAttendanceSheet(epochDay)) { popUpTo<S069AttendanceEmptyState> { inclusive = true } }
    } else popBackStack()
}

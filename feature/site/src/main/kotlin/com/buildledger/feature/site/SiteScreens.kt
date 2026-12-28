package com.buildledger.feature.site

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.buildledger.core.common.Outcome
import com.buildledger.core.common.TimeSource
import com.buildledger.core.data.repo.FinanceRepository
import com.buildledger.core.data.repo.ProjectRepository
import com.buildledger.core.data.repo.SiteRepository
import com.buildledger.core.database.entity.AttendanceEntity
import com.buildledger.core.database.entity.ChecklistItemEntity
import com.buildledger.core.database.entity.CuringScheduleEntity
import com.buildledger.core.database.entity.ProjectEntity
import com.buildledger.core.database.entity.SiteIssueEntity
import com.buildledger.core.database.entity.SiteLogEntity
import com.buildledger.core.database.entity.WorkAccountEntity
import com.buildledger.core.database.entity.WorkProgressEntity
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BlMessages
import com.buildledger.core.designsystem.component.BadgeTone
import com.buildledger.core.designsystem.component.BlBadge
import com.buildledger.core.designsystem.component.BlBottomSheet
import com.buildledger.core.designsystem.component.BlButton
import com.buildledger.core.designsystem.component.BlButtonStyle
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlConfirmDialog
import com.buildledger.core.designsystem.component.BlDateField
import com.buildledger.core.designsystem.component.BlDropdown
import com.buildledger.core.designsystem.component.BlEmptyState
import com.buildledger.core.designsystem.component.BlIcon
import com.buildledger.core.designsystem.component.BlIconButton
import com.buildledger.core.designsystem.component.BlKeyValue
import com.buildledger.core.designsystem.component.BlListCard
import com.buildledger.core.designsystem.component.BlListScreen
import com.buildledger.core.designsystem.component.BlNavRow
import com.buildledger.core.designsystem.component.BlOverline
import com.buildledger.core.designsystem.component.BlProgressBar
import com.buildledger.core.designsystem.component.BlScreen
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.designsystem.component.BlTextField
import com.buildledger.core.designsystem.component.FieldStyle
import com.buildledger.core.designsystem.component.blClickable
import com.buildledger.core.designsystem.component.blToggleable
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.IssueSeverity
import com.buildledger.core.model.IssueStatus
import com.buildledger.core.model.WorkerKind
import com.buildledger.core.model.WorkerRole
import com.buildledger.core.navigation.S197StageProgressTracker
import com.buildledger.core.navigation.S198DailySiteDiary
import com.buildledger.core.navigation.S199AddSiteDiaryEntry
import com.buildledger.core.navigation.S200SiteDiaryDetail
import com.buildledger.core.navigation.S201CuringScheduleTracker
import com.buildledger.core.navigation.S202QualityInspection
import com.buildledger.core.navigation.S203OpenSnagList
import com.buildledger.core.navigation.S204ReportSnagIssue
import com.buildledger.core.ui.Storing
import com.buildledger.core.ui.rememberOpen
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.time.LocalDate
import javax.inject.Inject

data class SiteState(
    val loaded: Boolean = false,
    val project: ProjectEntity? = null,
    val stages: List<WorkProgressEntity> = emptyList(),
    val logs: List<SiteLogEntity> = emptyList(),
    val issues: List<SiteIssueEntity> = emptyList(),
    val curing: List<CuringScheduleEntity> = emptyList(),
    val quality: List<ChecklistItemEntity> = emptyList(),
    val accounts: List<WorkAccountEntity> = emptyList(),
    val attendance: List<AttendanceEntity> = emptyList(),
    val kinds: Map<Long, WorkerKind> = emptyMap(),
    val today: LocalDate = LocalDate.now(),
) {
    val projectId: Long get() = project?.id ?: 0L
    /** Overall completion: average of stage percentages (each stage weighs the same). */
    val overall: Int get() = if (stages.isEmpty()) 0 else stages.sumOf { it.percent } / stages.size
    /** First stage not yet complete (1-based), or the last one. */
    val currentStage: Int get() = (stages.indexOfFirst { it.percent < 100 }.takeIf { it >= 0 } ?: (stages.size - 1)) + 1
    val openIssues: List<SiteIssueEntity> get() = issues.filter { it.status != IssueStatus.RESOLVED }
    val activeCuring: List<CuringScheduleEntity> get() = curing.filter { CuringMath.state(it, today.toEpochDay()) != CuringMath.State.DONE }
    fun account(id: Long?) = accounts.firstOrNull { it.id == id }
    fun log(id: Long) = logs.firstOrNull { it.id == id }
    /** Workers present on a day, by role (from attendance), e.g. "1 Mistri • 3 Labour". */
    fun crewOn(day: Long): Map<WorkerKind, Int> = attendance.filter { it.epochDay == day && (it.fraction.signum() > 0 || it.hours.signum() > 0) }
        .map { it.workerId }.distinct().groupingBy { kinds[it] ?: WorkerKind(WorkerRole.LABOUR) }.eachCount()
}

/** Curing: days are counted from casting; watering is logged per day in [CuringScheduleEntity.curedDays]. */
object CuringMath {
    enum class State { DUE_TODAY, WATERED_TODAY, DONE }
    fun cured(c: CuringScheduleEntity): Set<Long> = c.curedDays.split(',').mapNotNull { it.trim().toLongOrNull() }.toSet()
    /** Day number since casting (day 1 = casting day), capped at the required days. */
    fun dayNumber(c: CuringScheduleEntity, today: Long): Int = ((today - c.castEpochDay) + 1).toInt().coerceIn(0, c.requiredDays)
    fun state(c: CuringScheduleEntity, today: Long): State = when {
        today - c.castEpochDay + 1 > c.requiredDays || cured(c).size >= c.requiredDays -> State.DONE
        today in cured(c) -> State.WATERED_TODAY
        else -> State.DUE_TODAY
    }
}

val QUALITY_CHECKS = listOf(
    "Wall plumb & straight-edge (6 ft patti) verified", "90° right-angle corners checked at door jambs", "Hollow sound tap test after 48h",
    "Plaster thickness within 12–15 mm", "No cracks or crazing at slab-wall junction", "Curing done for 7 days",
)

@HiltViewModel
class SiteViewModel @Inject constructor(
    projects: ProjectRepository,
    private val site: SiteRepository,
    finance: FinanceRepository,
    private val time: TimeSource,
) : ViewModel() {
    private val storing = Storing()
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val today: LocalDate get() = time.today()

    @OptIn(ExperimentalCoroutinesApi::class)
    val state = projects.observeActiveProject().flatMapLatest { p ->
        if (p == null) flowOf(SiteState(loaded = true, today = time.today()))
        else combine(
            combine(site.observeProgress(p.id), site.observeLogs(p.id), site.observeIssues(p.id)) { a, b, c -> Triple(a, b, c) },
            combine(site.observeCuring(p.id), site.observeChecklist(p.id, "quality")) { a, b -> a to b },
            finance.observeLedger(p.id),
        ) { (stages, logs, issues), (curing, quality), ledger ->
            SiteState(true, p, stages.sortedBy { it.sortOrder }, logs.sortedByDescending { it.epochDay }, issues, curing, quality,
                ledger.accounts.filter { it.archivedAt == null }, ledger.attendance, ledger.kinds, time.today())
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SiteState())

    private fun report(r: Outcome<*>, ok: String?, done: () -> Unit) = when (r) {
        is Outcome.Success -> { ok?.let { messages.tryEmit(it) }; done() }
        is Outcome.Invalid -> { messages.tryEmit(r.errors.values.first()); Unit }
        is Outcome.Failure -> { messages.tryEmit(r.message); Unit }
    }

    fun ensureStages() = viewModelScope.launch { state.value.projectId.takeIf { it > 0 }?.let { site.ensureStages(it) } }
    fun ensureQuality() = viewModelScope.launch { state.value.projectId.takeIf { it > 0 }?.let { if (state.value.quality.isEmpty()) site.ensureChecklist(it, "quality", QUALITY_CHECKS) } }
    fun setProgress(p: WorkProgressEntity, percent: Int) = viewModelScope.launch { report(site.setProgress(p, percent), null) {} }
    fun addStage(name: String) = viewModelScope.launch { storing.once("addStage") { report(site.addStage(state.value.projectId, name, state.value.stages.size), "Stage added") {} } }
    fun saveLog(l: SiteLogEntity, done: (Long) -> Unit) = viewModelScope.launch { storing.once("saveLog") {
        when (val r = site.saveLog(l.copy(projectId = state.value.projectId))) { is Outcome.Success -> done(r.value); else -> report(r, null) {} }
    } }
    fun deleteLog(l: SiteLogEntity, done: () -> Unit) = viewModelScope.launch { site.deleteLog(l); done() }
    fun saveIssue(i: SiteIssueEntity, done: () -> Unit) = viewModelScope.launch { storing.once("saveIssue") { report(site.saveIssue(i.copy(projectId = state.value.projectId)), "Snag saved", done) } }
    fun toggle(i: ChecklistItemEntity, checked: Boolean) = viewModelScope.launch { site.toggleChecklist(i, checked) }
    fun addCheck(text: String) = viewModelScope.launch { storing.once("addCheck") { if (text.isNotBlank()) site.addChecklistItem(state.value.projectId, "quality", text, state.value.quality.size) } }
    fun saveCuring(c: CuringScheduleEntity, done: () -> Unit) = viewModelScope.launch { storing.once("saveCuring") { report(site.saveCuring(c.copy(projectId = state.value.projectId)), "Curing schedule added", done) } }
    fun water(c: CuringScheduleEntity) = viewModelScope.launch { site.markCured(c, time.today().toEpochDay()) }
}

@Composable
private fun Messages(vm: SiteViewModel, snack: SnackbarHostState) { BlMessages(vm.messages, snack) }

private fun crewText(m: Map<WorkerKind, Int>): String = m.entries.sortedWith(compareBy(WorkerKind.ORDER) { it.key }).joinToString(" • ") { "${it.value} ${it.key.label}" }

// ---------------------------------------------------------------------------------------------------------------------
// 196 — Progress & diary hub

@Composable
fun SiteHubScreen(nav: NavController, vm: SiteViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val c = BlTheme.colors
    LaunchedEffect(s.projectId) { if (s.projectId > 0) vm.ensureStages() }
    BlScreen("Progress & diary", loading = !s.loaded, subtitle = s.project?.name, onBack = { nav.popBackStack() },
        actions = { BlIconButton("add", "New diary entry", primary = true) { nav.navigate(S199AddSiteDiaryEntry()) } }) {
        BlCard(Modifier.fillMaxWidth(), onClick = { nav.navigate(S197StageProgressTracker) }) {
            BlOverline("Overall completion")
            Row(verticalAlignment = Alignment.Bottom) {
                BlText("Stage ${s.currentStage} of ${s.stages.size}", BlTheme.type.titleMd, Modifier.weight(1f).padding(end = BlSpace.sm))
                BlText("${s.overall}%", BlTheme.type.displayMdMobile)
            }
            BlProgressBar(s.overall / 100f)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
            BlCard(Modifier.weight(1f), onClick = { nav.navigate(S201CuringScheduleTracker) }, padding = PaddingValues(BlSpace.md), verticalSpacing = 4.dp) {
                BlIcon("water_drop", size = 20.dp, tint = c.warning); BlText("Curing Alerts", BlTheme.type.titleSm)
                BlText("${s.activeCuring.size} active", BlTheme.type.monoSm, color = c.onSurfaceSecondary)
            }
            BlCard(Modifier.weight(1f), onClick = { nav.navigate(S203OpenSnagList) }, padding = PaddingValues(BlSpace.md), verticalSpacing = 4.dp) {
                BlIcon("bug_report", size = 20.dp, tint = c.primary); BlText("Open Snags", BlTheme.type.titleSm)
                BlText("${s.openIssues.size} issue${if (s.openIssues.size == 1) "" else "s"}", BlTheme.type.monoSm, color = c.onSurfaceSecondary)
            }
        }
        BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = BlSpace.md, vertical = 0.dp)) {
            BlNavRow("Daily Site Diary Logs (${s.logs.size})") { nav.navigate(S198DailySiteDiary) }
        }
        BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = BlSpace.md, vertical = 0.dp)) {
            BlNavRow("Quality Inspection Checklists") { nav.navigate(S202QualityInspection) }
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// 197 — Stage progress

@Composable
fun StageProgressScreen(nav: NavController, vm: SiteViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }; Messages(vm, snack)
    val c = BlTheme.colors
    LaunchedEffect(s.projectId) { if (s.projectId > 0) vm.ensureStages() }
    var editing by rememberOpen(s.stages) { it.id }
    var adding by rememberSaveable { mutableStateOf(false) }
    BlListScreen("Stage progress", loading = !s.loaded, subtitle = "Overall ${s.overall}%", onBack = { nav.popBackStack() }, snackbar = snack,
        actions = { BlIconButton("add", "Add stage") { adding = true } }) {
        items(s.stages, key = { it.id }) { st ->
            val i = s.stages.indexOf(st) + 1
            BlCard(Modifier.fillMaxWidth(), onClick = { editing = st }, padding = PaddingValues(BlSpace.md), verticalSpacing = 6.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BlText("$i. ${st.stage}", BlTheme.type.titleMd, Modifier.weight(1f).padding(end = BlSpace.sm))
                    BlText("${st.percent}%", BlTheme.type.monoMd, color = if (st.percent == 100) c.success else c.onSurface)
                }
                BlProgressBar(st.percent / 100f)
                st.completedEpochDay?.let { BlText("Completed ${IndianFormat.date(it)}", BlTheme.type.monoSm, color = c.onSurfaceSecondary) }
                s.account(st.workAccountId)?.let { BlText("Account ${it.code} — ${it.name}", BlTheme.type.bodySm, color = c.onSurfaceSecondary) }
            }
        }
        item { BlText("Overall completion is the average of the stages. Tap a stage to update its progress.", BlTheme.type.bodySm, color = c.onSurfaceMuted) }
    }
    editing?.let { st ->
        var v by rememberSaveable(st.id) { mutableStateOf(st.percent.toString()) }
        BlBottomSheet(st.stage, onDismiss = { editing = null }) {
            Column(Modifier.padding(horizontal = BlSpace.page), verticalArrangement = Arrangement.spacedBy(BlSpace.md)) {
                Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.xs)) {
                    listOf(0, 25, 50, 75, 100).forEach { p -> BlButton("$p%", Modifier.weight(1f), style = if (v == "$p") BlButtonStyle.PRIMARY else BlButtonStyle.SECONDARY, height = 40.dp, horizontalPadding = 4.dp) { v = "$p" } }
                }
                BlTextField(v, { v = it }, label = "Progress", suffix = "%", style = FieldStyle.MONO, keyboardType = KeyboardType.Number, error = if (v.isNotEmpty() && v.toIntOrNull() !in 0..100) "Enter 0 to 100" else null)
                BlButton("Save progress", Modifier.fillMaxWidth(), enabled = v.toIntOrNull() in 0..100) {
                    v.toIntOrNull()?.let { vm.setProgress(st, it); editing = null }
                }
            }
        }
    }
    if (adding) {
        var name by rememberSaveable { mutableStateOf("") }
        BlBottomSheet("Add stage", onDismiss = { adding = false }) {
            Column(Modifier.padding(horizontal = BlSpace.page), verticalArrangement = Arrangement.spacedBy(BlSpace.md)) {
                BlTextField(name, { name = it }, label = "Stage name", required = true, placeholder = "e.g. Boundary wall & gate")
                BlButton("Add stage", Modifier.fillMaxWidth()) { vm.addStage(name); adding = false }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// 198 — Diary list, 205 — empty, 199 — add/edit, 200 — detail

@Composable
fun SiteDiaryScreen(nav: NavController, vm: SiteViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val c = BlTheme.colors
    if (s.loaded && s.logs.isEmpty()) { SiteDiaryEmptyScreen(nav); return }
    val month = s.logs.firstOrNull()?.let { LocalDate.ofEpochDay(it.epochDay) } ?: s.today
    BlListScreen("Daily site diary", loading = !s.loaded, subtitle = "${month.month.name.lowercase().replaceFirstChar { it.uppercase() }} ${month.year}", onBack = { nav.popBackStack() },
        actions = { BlIconButton("add", "New diary entry", primary = true) { nav.navigate(S199AddSiteDiaryEntry()) } }) {
        items(s.logs, key = { it.id }) { l ->
            val crew = s.crewOn(l.epochDay).values.sum().takeIf { it > 0 } ?: l.headcount
            BlCard(Modifier.fillMaxWidth(), onClick = { nav.navigate(S200SiteDiaryDetail(l.id)) }, padding = PaddingValues(BlSpace.md), verticalSpacing = 4.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BlText("${IndianFormat.date(l.epochDay)}${stageOf(l)?.let { " • $it" } ?: ""}", BlTheme.type.titleSm, Modifier.weight(1f).padding(end = BlSpace.sm))
                    BlText("$crew worker${if (crew == 1) "" else "s"}", BlTheme.type.monoSm, color = c.onSurfaceSecondary)
                }
                BlText(l.workDone, BlTheme.type.bodyMd, color = c.onSurfaceSecondary, maxLines = 2)
            }
        }
    }
}

private fun stageOf(l: SiteLogEntity): String? = l.stage.ifBlank { null }

@Composable
fun SiteDiaryEmptyScreen(nav: NavController) = BlScreen("Daily site diary", subtitle = "0 entries", onBack = { nav.popBackStack() }) {
    BlEmptyState("event_note", "No diary entries yet", "Log daily site progress, weather, and material deliveries offline.",
        primaryAction = "Add First Entry", onPrimary = { nav.navigate(S199AddSiteDiaryEntry()) })
}

@Composable
fun AddDiaryEntryScreen(nav: NavController, logId: Long, vm: SiteViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }; Messages(vm, snack)
    val existing = if (logId > 0) s.log(logId) else null
    var loaded by rememberSaveable { mutableStateOf(logId == 0L) }
    var date by rememberSaveable { mutableStateOf(vm.today) }
    var stage by rememberSaveable { mutableStateOf("") }
    var summary by rememberSaveable { mutableStateOf("") }
    var weather by rememberSaveable { mutableStateOf("") }
    var headcount by rememberSaveable { mutableStateOf("") }
    var materials by rememberSaveable { mutableStateOf("") }
    var visitors by rememberSaveable { mutableStateOf("") }
    var issues by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(existing) {
        if (existing != null && !loaded) {
            date = LocalDate.ofEpochDay(existing.epochDay); stage = existing.stage; summary = existing.workDone; weather = existing.weather
            headcount = existing.headcount.takeIf { it > 0 }?.toString().orEmpty(); materials = existing.materialsReceived; visitors = existing.visitors; issues = existing.issues; loaded = true
        }
    }
    val fromAttendance = s.crewOn(date.toEpochDay()).values.sum()
    val stages = (s.accounts.map { "Account ${it.code} — ${it.name}" } + s.stages.map { it.stage }).distinct()
    BlScreen(if (existing == null) "New diary entry" else "Edit diary entry", subtitle = IndianFormat.date(date.toEpochDay()), onBack = { nav.popBackStack() }, snackbar = snack, bottomBar = {
        // Editing: wait until the entry has loaded, or Save would insert a new entry instead of updating it.
        BlButton("Save Diary Entry", Modifier.weight(1f), enabled = logId == 0L || (existing != null && loaded)) {
            val hc = headcount.toIntOrNull() ?: fromAttendance
            val base = existing ?: SiteLogEntity(projectId = 0, epochDay = 0, workDone = "", createdAt = 0, updatedAt = 0)
            vm.saveLog(base.copy(epochDay = date.toEpochDay(), workDone = summary.trim(), weather = weather.trim(), headcount = hc, materialsReceived = materials.trim(),
                stage = stage, visitors = visitors.trim(), issues = issues.trim())) { id ->
                nav.popBackStack(); if (existing == null) nav.navigate(S200SiteDiaryDetail(id))
            }
        }
    }) {
        BlDateField(date, { date = it }, label = "Date", maxDate = vm.today)
        BlDropdown(listOf("") + stages, stage, { it.ifBlank { "Not linked to a stage" } }, { stage = it }, fieldLabel = "Work Stage", required = false)
        BlTextField(summary, { summary = it }, label = "Work Summary", required = true, placeholder = "Describe work completed today...", singleLine = false, minLines = 3)
        Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
            BlTextField(weather, { weather = it }, Modifier.weight(1f), label = "Weather", placeholder = "Clear • 26°C")
            BlTextField(headcount, { headcount = it }, Modifier.weight(1f), label = "Workers", style = FieldStyle.MONO, keyboardType = KeyboardType.Number,
                placeholder = if (fromAttendance > 0) "$fromAttendance (attendance)" else "0")
        }
        BlTextField(materials, { materials = it }, label = "Materials received", placeholder = "e.g. 50 bags cement (CH-408)")
        BlTextField(visitors, { visitors = it }, label = "Visitors / instructions", placeholder = "Engineer visit, client instructions")
        BlTextField(issues, { issues = it }, label = "Problems / delays", placeholder = "Optional")
    }
}

@Composable
fun DiaryDetailScreen(nav: NavController, logId: Long, vm: SiteViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val c = BlTheme.colors
    val l = s.log(logId)
    var confirmDelete by remember { mutableStateOf(false) }
    BlScreen(l?.let { "${IndianFormat.date(it.epochDay)} Log" } ?: "Diary entry", loading = !s.loaded, subtitle = l?.weather?.ifBlank { null }, onBack = { nav.popBackStack() },
        actions = { if (l != null) { BlIconButton("edit", "Edit entry") { nav.navigate(S199AddSiteDiaryEntry(l.id)) }; BlIconButton("delete", "Delete entry") { confirmDelete = true } } }) {
        if (l == null) { if (s.loaded) BlEmptyState("search_off", "Entry not found", ""); return@BlScreen }
        BlCard(Modifier.fillMaxWidth()) {
            BlOverline("Work completed")
            stageOf(l)?.let { BlBadge(it, tone = BadgeTone.NEUTRAL) }
            BlText(l.workDone, BlTheme.type.bodyMd)
        }
        val crew = s.crewOn(l.epochDay)
        BlCard(Modifier.fillMaxWidth(), verticalSpacing = 4.dp) {
            BlKeyValue("Site Workforce", if (crew.isNotEmpty()) crewText(crew) else if (l.headcount > 0) "${l.headcount} workers" else "Not recorded", mono = false)
            if (crew.isNotEmpty()) BlText("From attendance marked for this day.", BlTheme.type.bodySm, color = c.onSurfaceMuted)
            if (l.materialsReceived.isNotBlank()) BlKeyValue("Materials received", l.materialsReceived, mono = false)
            l.visitors.ifBlank { null }?.let { BlKeyValue("Visitors / instructions", it, mono = false) }
            if (l.issues.isNotBlank()) BlKeyValue("Problems / delays", l.issues, mono = false, valueColor = c.warning)
        }
    }
    if (confirmDelete && l != null) BlConfirmDialog("Delete this diary entry?", "The ${IndianFormat.date(l.epochDay)} entry is removed. Attendance and payments are not affected.", "Delete",
        onConfirm = { confirmDelete = false; vm.deleteLog(l) { nav.popBackStack() } }, onDismiss = { confirmDelete = false })
}

// ---------------------------------------------------------------------------------------------------------------------
// 201 — Curing tracker

@Composable
fun CuringTrackerScreen(nav: NavController, vm: SiteViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }; Messages(vm, snack)
    val c = BlTheme.colors
    val today = s.today.toEpochDay()
    var adding by rememberSaveable { mutableStateOf(false) }
    val sorted = s.curing.sortedWith(compareBy({ CuringMath.state(it, today) == CuringMath.State.DONE }, { -it.castEpochDay }))
    BlListScreen("Curing tracker", loading = !s.loaded, subtitle = "Watering reminders", onBack = { nav.popBackStack() }, snackbar = snack,
        actions = { BlIconButton("add", "Add curing schedule", primary = true) { adding = true } }) {
        if (s.loaded && s.curing.isEmpty()) item { BlEmptyState("water_drop", "No curing schedules", "Add a slab, plaster or column after casting to track daily watering.", primaryAction = "Add schedule", onPrimary = { adding = true }) }
        items(sorted, key = { it.id }) { cu ->
            val st = CuringMath.state(cu, today)
            val cured = CuringMath.cured(cu).size
            BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(BlSpace.md), verticalSpacing = 4.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        BlText(cu.element, BlTheme.type.titleMd)
                        BlText(if (st == CuringMath.State.DONE) "$cured/${cu.requiredDays} days completed"
                            else "Day ${CuringMath.dayNumber(cu, today)} of ${cu.requiredDays}${if (cu.notes.isNotBlank()) " • ${cu.notes}" else ""}", BlTheme.type.monoSm, color = c.onSurfaceSecondary)
                    }
                    when (st) {
                        CuringMath.State.DUE_TODAY -> BlBadge("Due Today", tone = BadgeTone.WARNING)
                        CuringMath.State.WATERED_TODAY -> BlBadge("Watered", tone = BadgeTone.SUCCESS)
                        CuringMath.State.DONE -> BlBadge("Done", tone = BadgeTone.SUCCESS)
                    }
                }
                if (st != CuringMath.State.DONE) BlButton(if (st == CuringMath.State.WATERED_TODAY) "Undo today's watering" else "Mark watered today", Modifier.fillMaxWidth(),
                    style = BlButtonStyle.SECONDARY, height = 40.dp) { vm.water(cu) }
            }
        }
    }
    if (adding) {
        var element by rememberSaveable { mutableStateOf("") }; var cast by rememberSaveable { mutableStateOf(vm.today) }; var days by rememberSaveable { mutableStateOf("7") }; var notes by rememberSaveable { mutableStateOf("Morning + Evening") }
        BlBottomSheet("Add curing schedule", onDismiss = { adding = false }) {
            Column(Modifier.padding(horizontal = BlSpace.page), verticalArrangement = Arrangement.spacedBy(BlSpace.md)) {
                BlTextField(element, { element = it }, label = "Element", required = true, placeholder = "e.g. North Corridor Plaster")
                BlDateField(cast, { cast = it }, label = "Cast / plastered on", maxDate = vm.today)
                Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
                    BlTextField(days, { days = it }, Modifier.weight(1f), label = "Curing days", style = FieldStyle.MONO, keyboardType = KeyboardType.Number)
                    BlTextField(notes, { notes = it }, Modifier.weight(1.5f), label = "Watering", placeholder = "Morning + Evening")
                }
                BlText("IS 456: at least 7 days for OPC concrete, 10 days with blended cements; plaster usually 7 days.", BlTheme.type.bodySm, color = BlTheme.colors.onSurfaceSecondary)
                BlButton("Add schedule", Modifier.fillMaxWidth()) {
                    vm.saveCuring(CuringScheduleEntity(projectId = 0, element = element.trim(), castEpochDay = cast.toEpochDay(), requiredDays = days.toIntOrNull() ?: 0, notes = notes.trim())) { adding = false }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// 202 — Quality inspection checklist

@Composable
fun QualityChecklistScreen(nav: NavController, vm: SiteViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val c = BlTheme.colors
    LaunchedEffect(s.projectId, s.loaded) { if (s.loaded && s.projectId > 0) vm.ensureQuality() }
    var newItem by rememberSaveable { mutableStateOf("") }
    BlListScreen("Quality checklist", loading = !s.loaded, subtitle = "Plastering Stage • ${s.quality.count { it.checked }}/${s.quality.size} checked", onBack = { nav.popBackStack() }) {
        items(s.quality, key = { it.id }) { item ->
            BlCard(Modifier.fillMaxWidth().blToggleable(item.checked) { vm.toggle(item, it) }, padding = PaddingValues(BlSpace.md)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BlIcon(if (item.checked) "check_box" else "check_box_outline_blank", size = 22.dp, tint = if (item.checked) c.success else c.onSurfaceSecondary, filled = item.checked)
                    Spacer(Modifier.width(BlSpace.md))
                    Column(Modifier.weight(1f)) {
                        BlText(item.item, BlTheme.type.bodyMd)
                        item.checkedEpochDay?.let { BlText("Checked ${IndianFormat.date(it)}", BlTheme.type.monoSm, color = c.onSurfaceSecondary) }
                    }
                }
            }
        }
        item {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
                BlTextField(newItem, { newItem = it }, Modifier.weight(1f), label = "Add check", placeholder = "e.g. Electrical chases filled before plaster")
                BlIconButton("add", "Add check", primary = true, enabled = newItem.isNotBlank()) { vm.addCheck(newItem); newItem = "" }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// 203 — Snag list, 204 — report / edit snag

@Composable
fun SnagListScreen(nav: NavController, vm: SiteViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val c = BlTheme.colors
    var showResolved by rememberSaveable { mutableStateOf(false) }
    val list = (if (showResolved) s.issues else s.openIssues).sortedWith(compareBy({ it.status == IssueStatus.RESOLVED }, { -it.severity.ordinal }, { -it.reportedEpochDay }))
    BlListScreen("Snag & defect list", loading = !s.loaded, subtitle = "${s.openIssues.size} open item${if (s.openIssues.size == 1) "" else "s"}", onBack = { nav.popBackStack() },
        actions = { BlIconButton("add", "Report snag", primary = true) { nav.navigate(S204ReportSnagIssue()) } }) {
        if (s.loaded && list.isEmpty()) item { BlEmptyState("bug_report", if (showResolved) "No snags recorded" else "No open snags", "Report cracks, leaks and finishing defects to track them until fixed.",
            primaryAction = "Report snag", onPrimary = { nav.navigate(S204ReportSnagIssue()) }) }
        items(list, key = { it.id }) { i ->
            val who = s.account(i.workAccountId)?.let { "Account ${it.code}" } ?: i.assignee.ifBlank { null }
            BlListCard(i.title, subtitle = listOfNotNull(who?.let { "Assigned to $it" }, i.description.ifBlank { null }, i.dueEpochDay?.let { "Due ${IndianFormat.date(it)}" }).joinToString(" • "),
                badge = { BlBadge(if (i.status == IssueStatus.OPEN) i.severity.label else i.status.label,
                    tone = when { i.status == IssueStatus.RESOLVED -> BadgeTone.SUCCESS; i.severity >= IssueSeverity.HIGH -> BadgeTone.ERROR; else -> BadgeTone.WARNING }) },
                onClick = { nav.navigate(S204ReportSnagIssue(i.id)) })
        }
        if (s.issues.any { it.status == IssueStatus.RESOLVED }) item {
            BlButton(if (showResolved) "Hide resolved" else "Show resolved (${s.issues.count { it.status == IssueStatus.RESOLVED }})", Modifier.fillMaxWidth(), style = BlButtonStyle.GHOST) { showResolved = !showResolved }
        }
    }
}

@Composable
fun ReportSnagScreen(nav: NavController, issueId: Long, vm: SiteViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }; Messages(vm, snack)
    val existing = if (issueId > 0) s.issues.firstOrNull { it.id == issueId } else null
    var loaded by rememberSaveable { mutableStateOf(issueId == 0L) }
    var title by rememberSaveable { mutableStateOf("") }
    var account by rememberSaveable { mutableStateOf<Long?>(null) }
    var assignee by rememberSaveable { mutableStateOf("") }
    var location by rememberSaveable { mutableStateOf("") }
    var description by rememberSaveable { mutableStateOf("") }
    var severity by rememberSaveable { mutableStateOf(IssueSeverity.MEDIUM) }
    var status by rememberSaveable { mutableStateOf(IssueStatus.OPEN) }
    var due by rememberSaveable { mutableStateOf<LocalDate?>(null) }
    LaunchedEffect(existing) {
        if (existing != null && !loaded) {
            title = existing.title; account = existing.workAccountId; assignee = existing.assignee; location = existing.location; description = existing.description
            severity = existing.severity; status = existing.status; due = existing.dueEpochDay?.let(LocalDate::ofEpochDay); loaded = true
        }
    }
    BlScreen(if (existing == null) "Report snag" else "Edit snag", subtitle = "Quality defect", onBack = { nav.popBackStack() }, snackbar = snack, bottomBar = {
        BlButton("Save Snag", Modifier.weight(1f), enabled = issueId == 0L || (existing != null && loaded)) {
            val today = vm.today.toEpochDay()
            val base = existing ?: SiteIssueEntity(projectId = 0, title = "", reportedEpochDay = today, createdAt = 0, updatedAt = 0)
            vm.saveIssue(base.copy(title = title.trim(), workAccountId = account, assignee = assignee.trim(), location = location.trim(), description = description.trim(),
                severity = severity, status = status, dueEpochDay = due?.toEpochDay(), resolvedEpochDay = if (status == IssueStatus.RESOLVED) (base.resolvedEpochDay ?: today) else null)) { nav.popBackStack() }
        }
    }) {
        BlTextField(title, { title = it }, label = "Issue Title", required = true, placeholder = "e.g. Hairline crack near beam")
        BlDropdown(listOf<Long?>(null) + s.accounts.map { it.id }, account, { id -> s.account(id)?.let { "Account ${it.code} — ${it.name}" } ?: "Not assigned to an account" }, { account = it },
            fieldLabel = "Assigned Account")
        BlTextField(assignee, { assignee = it }, label = "Assigned person", placeholder = "e.g. Plumber (optional)")
        BlTextField(location, { location = it }, label = "Location", placeholder = "e.g. Kitchen window sill")
        BlTextField(description, { description = it }, label = "Details", placeholder = "e.g. Fix before painting", singleLine = false, minLines = 2)
        Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
            BlDropdown(IssueSeverity.entries, severity, { it.label }, { severity = it }, Modifier.weight(1f), fieldLabel = "Severity")
            BlDropdown(IssueStatus.entries, status, { it.label }, { status = it }, Modifier.weight(1f), fieldLabel = "Status")
        }
        BlDateField(due, { due = it }, label = "Fix by")
    }
}

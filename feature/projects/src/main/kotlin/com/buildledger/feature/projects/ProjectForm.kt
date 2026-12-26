package com.buildledger.feature.projects

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import androidx.navigation.toRoute
import com.buildledger.core.common.Outcome
import com.buildledger.core.common.TimeSource
import com.buildledger.core.data.repo.FinanceRepository
import com.buildledger.core.data.repo.ProjectRepository
import com.buildledger.core.database.entity.ProjectEntity
import com.buildledger.core.designsystem.BlRadius
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BlWindow
import com.buildledger.core.designsystem.component.BlScrim
import com.buildledger.core.designsystem.component.blConsumeTaps
import com.buildledger.core.designsystem.component.BlButton
import com.buildledger.core.designsystem.component.BlButtonStyle
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlConfirmDialog
import com.buildledger.core.designsystem.component.BlDateField
import com.buildledger.core.designsystem.component.BlDropdown
import com.buildledger.core.designsystem.component.BlIcon
import com.buildledger.core.designsystem.component.BlIconButton
import com.buildledger.core.designsystem.component.BlOverline
import com.buildledger.core.designsystem.component.BlScreen
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.designsystem.component.BlTextField
import com.buildledger.core.designsystem.component.FieldStyle
import com.buildledger.core.designsystem.component.blClickable
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import com.buildledger.core.model.ProjectStatus
import com.buildledger.core.navigation.S006HomeDashboardDark
import com.buildledger.core.navigation.S011AllProjects
import com.buildledger.core.navigation.S012CreateProject
import com.buildledger.core.navigation.S013EditProject
import com.buildledger.core.navigation.S014ProjectOverview
import com.buildledger.core.navigation.S025ArchivedProjects
import com.buildledger.core.ui.KeptForm
import com.buildledger.core.ui.Storing
import com.buildledger.core.ui.inr
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.time.LocalDate
import javax.inject.Inject

data class ProjectFormState(
    val id: Long = 0,
    val name: String = "",
    val location: String = "",
    val client: String = "",
    val status: ProjectStatus = ProjectStatus.PLANNING,
    val budget: String = "",
    val area: String = "",
    val start: LocalDate? = null,
    val end: LocalDate? = null,
    val notes: String = "",
    val errors: Map<String, String> = emptyMap(),
    val saving: Boolean = false,
    val original: ProjectEntity? = null,
)

/** Shared by 012 Create project and 013 Edit project. */
@HiltViewModel
class ProjectFormViewModel @Inject constructor(
    handle: SavedStateHandle,
    private val repo: ProjectRepository,
    private val time: TimeSource,
) : ViewModel() {
    private val storing = Storing()
    private val kept = KeptForm(handle)
    private val editId: Long = runCatching { handle.toRoute<S013EditProject>().projectId }.getOrDefault(0L)
    private val _s = MutableStateFlow(ProjectFormState(start = time.today()))
    val state = _s.asStateFlow()

    init {
        viewModelScope.launch {
            if (editId > 0) repo.project(editId)?.let { p ->
                _s.value = ProjectFormState(p.id, p.name, p.location, p.clientName, p.status, if (p.budgetPaise > 0) IndianFormat.rupees(Money(p.budgetPaise), symbol = false) else "",
                    p.builtUpAreaSqFt?.toPlainString() ?: "", LocalDate.ofEpochDay(p.startEpochDay), p.targetEndEpochDay?.let(LocalDate::ofEpochDay), p.notes, original = p)
            }
            kept.entries?.let { e -> _s.update { it.copy(name = e.text("name", it.name), location = e.text("location", it.location), client = e.text("client", it.client), status = e.choice("status", it.status), budget = e.text("budget", it.budget), area = e.text("area", it.area), start = e.date("start"), end = e.date("end"), notes = e.text("notes", it.notes)) } }
            kept.keep(viewModelScope, _s) { mapOf("name" to it.name, "location" to it.location, "client" to it.client, "status" to it.status.name, "budget" to it.budget, "area" to it.area, "start" to it.start, "end" to it.end, "notes" to it.notes) }
        }
    }

    fun edit(f: (ProjectFormState) -> ProjectFormState) = _s.update(f)

    /** Archive action on 013: moves the project to 025 Archived projects (restorable). */
    fun archive(onDone: () -> Unit) = viewModelScope.launch { if (editId > 0) { repo.archive(editId, archived = true); onDone() } }

    fun save(onSaved: (Long) -> Unit) = viewModelScope.launch { storing.once("save") {
        val s = _s.value
        val budget = if (s.budget.isBlank()) Money.ZERO else Money.parse(s.budget)
        val area = s.area.takeIf { it.isNotBlank() }?.replace(",", "")?.toBigDecimalOrNull()
        val errs = buildMap {
            if (budget == null || budget.isNegative) put("budget", "Enter a valid amount, e.g. 5,00,000")
            if (s.area.isNotBlank() && (area == null || area.signum() <= 0)) put("area", "Enter the built-up area in sq ft")
        }
        if (errs.isNotEmpty()) { _s.update { it.copy(errors = errs) }; return@launch }
        _s.update { it.copy(saving = true) }
        val base = s.original ?: ProjectEntity(name = "", startEpochDay = 0, createdAt = 0, updatedAt = 0)
        val result = repo.saveProject(base.copy(
            name = s.name, location = s.location, clientName = s.client, status = s.status, budgetPaise = budget!!.paise, builtUpAreaSqFt = area,
            startEpochDay = (s.start ?: time.today()).toEpochDay(), targetEndEpochDay = s.end?.toEpochDay(), notes = s.notes,
        ))
        when (result) {
            // Keep the saved row as the form's original: a second tap (or a retry after a navigation failure)
            // updates this project instead of inserting a duplicate. The name's unique index is the final guard.
            is Outcome.Success -> { repo.project(result.value)?.let { saved -> _s.update { it.copy(id = saved.id, original = saved) } }; onSaved(result.value) }
            is Outcome.Invalid -> _s.update { it.copy(errors = result.errors, saving = false) }
            is Outcome.Failure -> _s.update { it.copy(errors = mapOf("name" to result.message), saving = false) }
        }
    } }
}

/** 012 Create project / 013 Edit project form (same design layout). */
@Composable
fun ProjectFormScreen(nav: NavController, editing: Boolean, vm: ProjectFormViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    var confirmArchive by remember { mutableStateOf(false) }
    if (confirmArchive) BlConfirmDialog(
        "Archive ${s.name.ifBlank { "this project" }}?",
        "The project moves to Archived projects with all its records. You can restore it at any time.",
        "Archive", icon = "archive", destructive = false,
        onConfirm = {
            confirmArchive = false
            vm.archive {
                if (!nav.popBackStack<S014ProjectOverview>(inclusive = true)) nav.popBackStack()
                nav.navigate(S025ArchivedProjects)
            }
        },
        onDismiss = { confirmArchive = false },
    )
    BlScreen(
        title = if (editing) "Edit project" else "Create project",
        onBack = { nav.popBackStack() },
        actions = { if (editing && s.original != null) PillAction("Archive", icon = null, primary = false) { confirmArchive = true } },
        bottomBar = {
            BlButton(if (s.saving) "Saving…" else "Save Project", Modifier.fillMaxWidth(), enabled = !s.saving) {
                // An edit returns to the overview it came from; a new project opens its own overview.
                vm.save { id -> if (editing) nav.popBackStack() else nav.navigate(S014ProjectOverview(id)) { popUpTo<S012CreateProject> { inclusive = true } } }
            }
        },
    ) {
        BlTextField(s.name, { v -> vm.edit { it.copy(name = v, errors = it.errors - "name") } }, label = "Project name", required = true, placeholder = "e.g. Patel Duplex Construction", error = s.errors["name"])
        BlTextField(s.location, { v -> vm.edit { it.copy(location = v) } }, label = "Site address", placeholder = "Plot number, area, city")
        BlDropdown(ProjectStatus.entries.filter { it != ProjectStatus.ARCHIVED }, s.status, { it.label }, { v -> vm.edit { it.copy(status = v) } }, fieldLabel = "Status")
        BlTextField(s.budget, { v -> vm.edit { it.copy(budget = v, errors = it.errors - "budget") } }, label = "Estimated budget (₹)", placeholder = "5,00,000",
            style = FieldStyle.MONO, keyboardType = KeyboardType.Decimal, error = s.errors["budget"])
        Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
            BlDateField(s.start, { d -> vm.edit { it.copy(start = d, errors = it.errors - "start") } }, Modifier.weight(1f), label = "Start date", error = s.errors["start"])
            BlDateField(s.end, { d -> vm.edit { it.copy(end = d, errors = it.errors - "end") } }, Modifier.weight(1f), label = "Expected completion", error = s.errors["end"])
        }
        BlTextField(s.area, { v -> vm.edit { it.copy(area = v, errors = it.errors - "area") } }, label = "Built-up area", placeholder = "2,400", suffix = "sq ft",
            style = FieldStyle.MONO, keyboardType = KeyboardType.Decimal, error = s.errors["area"])
        BlTextField(s.client, { v -> vm.edit { it.copy(client = v) } }, label = "Owner / client name", placeholder = "Optional")
        BlTextField(s.notes, { v -> vm.edit { it.copy(notes = v) } }, label = "Description / Notes", placeholder = "Scope of civil, finishing, electrical, and plumbing work", singleLine = false, minLines = 3)
    }
}

data class SwitcherRow(val project: ProjectEntity, val spent: Money)

@HiltViewModel
class SwitcherViewModel @Inject constructor(private val repo: ProjectRepository, finance: FinanceRepository) : ViewModel() {
    @OptIn(ExperimentalCoroutinesApi::class)
    val rows = repo.observeProjects().flatMapLatest { list ->
        if (list.isEmpty()) flowOf(emptyList())
        else combine(list.map { p -> finance.observeFinance(p.id) }) { arr -> list.mapIndexed { i, p -> SwitcherRow(p, arr[i].summary.totalCost) } }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val active = repo.observeActiveProject().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val archivedCount = repo.observeArchived().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    fun select(id: Long, then: () -> Unit) = viewModelScope.launch { repo.setActive(id); then() }
}

/** 008 — Project switcher sheet. */
@Composable
fun ProjectSwitcher(nav: NavController, vm: SwitcherViewModel = hiltViewModel()) {
    val rows by vm.rows.collectAsStateWithLifecycle()
    val active by vm.active.collectAsStateWithLifecycle()
    val c = BlTheme.colors
    Box(Modifier.fillMaxSize()) {
        BlScrim { nav.popBackStack() }
        Column(Modifier.align(Alignment.BottomCenter).widthIn(max = BlWindow.READING).fillMaxWidth().clip(RoundedCornerShape(topStart = BlRadius.xl, topEnd = BlRadius.xl))
            .background(c.surfaceElevated).blConsumeTaps().windowInsetsPadding(WindowInsets.navigationBars).padding(BlSpace.page),
            verticalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BlText("Switch project", BlTheme.type.headlineMd, Modifier.weight(1f))
                BlIconButton("close", "Close") { nav.popBackStack() }
            }
            rows.forEach { r ->
                val isActive = r.project.id == active?.id
                BlCard(Modifier.fillMaxWidth(), selected = isActive, borderColor = if (isActive) c.primary else c.border, padding = androidx.compose.foundation.layout.PaddingValues(BlSpace.md),
                    onClick = { if (isActive) nav.popBackStack() else vm.select(r.project.id) { nav.navigate(S006HomeDashboardDark) { popUpTo(0) } } }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BlIcon(if (r.project.projectType == "Renovation") "home_repair_service" else "house", size = 22.dp)
                        Spacer(Modifier.width(BlSpace.md))
                        Column(Modifier.weight(1f)) {
                            BlText(r.project.name, BlTheme.type.titleMd)
                            BlText("${r.spent.inr()} spent · ${r.project.status.label}", BlTheme.type.monoSm, color = c.onSurfaceSecondary)
                        }
                        BlIcon(if (isActive) "check_circle" else "chevron_right", size = 20.dp, tint = if (isActive) c.primary else c.onSurfaceSecondary, filled = isActive)
                    }
                }
            }
            BlCard(Modifier.fillMaxWidth(), padding = androidx.compose.foundation.layout.PaddingValues(BlSpace.md), onClick = { nav.navigate(S011AllProjects) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BlIcon("grid_view", size = 22.dp); Spacer(Modifier.width(BlSpace.md))
                    Column(Modifier.weight(1f)) {
                        BlText("All projects combined", BlTheme.type.titleMd)
                        BlText("${rows.count { it.project.status != ProjectStatus.COMPLETED }} active · ${rows.count { it.project.status == ProjectStatus.COMPLETED }} completed", BlTheme.type.monoSm, color = c.onSurfaceSecondary)
                    }
                    BlIcon("chevron_right", size = 20.dp, tint = c.onSurfaceSecondary)
                }
            }
            BlButton("New Project", Modifier.fillMaxWidth(), icon = "add") { nav.navigate(S012CreateProject) }
        }
    }
}

package com.buildledger.feature.projects

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import androidx.navigation.toRoute
import com.buildledger.core.data.repo.FinanceRepository
import com.buildledger.core.data.repo.ProjectFinance
import com.buildledger.core.data.repo.ProjectRepository
import com.buildledger.core.data.repo.SiteRepository
import com.buildledger.core.data.repo.VaultRepository
import com.buildledger.core.database.dao.BuildingWithCounts
import com.buildledger.core.database.entity.AttachmentEntity
import com.buildledger.core.database.entity.AuditLogEntity
import com.buildledger.core.database.entity.FloorEntity
import com.buildledger.core.database.entity.ProjectEntity
import com.buildledger.core.database.entity.RoomEntity
import com.buildledger.core.database.entity.WorkProgressEntity
import com.buildledger.core.designsystem.BlRadius
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlDivider
import com.buildledger.core.designsystem.component.BlEmptyState
import com.buildledger.core.designsystem.component.BlIcon
import com.buildledger.core.designsystem.component.BlIconButton
import com.buildledger.core.designsystem.component.BlInfoNote
import com.buildledger.core.designsystem.component.BlKeyValue
import com.buildledger.core.designsystem.component.BlOverline
import com.buildledger.core.designsystem.component.BlProgressBar
import com.buildledger.core.designsystem.component.BlScreen
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.designsystem.component.blClickable
import com.buildledger.core.finance.AccountSummary
import com.buildledger.core.finance.BalanceStatus
import com.buildledger.core.model.AuditAction
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.navigation.S011AllProjects
import com.buildledger.core.navigation.S013EditProject
import com.buildledger.core.navigation.S014ProjectOverview
import com.buildledger.core.navigation.S015ProjectFinancialSummary
import com.buildledger.core.navigation.S016ProjectTimeline
import com.buildledger.core.navigation.S017BuildingList
import com.buildledger.core.navigation.S019FloorList
import com.buildledger.core.navigation.S022RoomList
import com.buildledger.core.navigation.S031WorkOverview
import com.buildledger.core.navigation.S184SupplierDetail
import com.buildledger.core.navigation.S197StageProgressTracker
import com.buildledger.core.ui.LocalImage
import com.buildledger.core.ui.inr
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import javax.inject.Inject

data class ProjectOverviewState(
    val project: ProjectEntity,
    val finance: ProjectFinance,
    val buildings: List<BuildingWithCounts>,
    val floors: List<FloorEntity>,
    val rooms: List<RoomEntity>,
    val cover: AttachmentEntity?,
)

data class TimelineState(val project: ProjectEntity, val stages: List<WorkProgressEntity>, val events: List<AuditLogEntity>) {
    /** Simple average of stage completion, shown as overall progress. */
    val overall: Int get() = if (stages.isEmpty()) 0 else stages.sumOf { it.percent } / stages.size
}

/** Shared by 014 Project overview, 015 Financial summary and 016 Timeline (all keyed by projectId). */
@HiltViewModel
class ProjectDetailViewModel @Inject constructor(
    handle: SavedStateHandle,
    private val projects: ProjectRepository,
    finance: FinanceRepository,
    vault: VaultRepository,
    private val site: SiteRepository,
) : ViewModel() {
    val projectId: Long = runCatching { handle.toRoute<S014ProjectOverview>().projectId }.getOrNull()
        ?: runCatching { handle.toRoute<S015ProjectFinancialSummary>().projectId }.getOrNull()
        ?: runCatching { handle.toRoute<S016ProjectTimeline>().projectId }.getOrDefault(0L)

    val overview: StateFlow<ProjectOverviewState?> = combine(
        projects.observeProject(projectId), finance.observeFinance(projectId), projects.observeBuildings(projectId),
        projects.observeProjectFloors(projectId), projects.observeProjectRooms(projectId),
    ) { p, f, b, fl, r -> p?.let { Triple(it, f, Triple(b, fl, r)) } }
        .combine(vault.observeKind(projectId, com.buildledger.core.model.AttachmentKind.PHOTO)) { t, photos ->
            t?.let { (p, f, h) -> ProjectOverviewState(p, f, h.first, h.second, h.third, photos.firstOrNull { it.id == p.coverAttachmentId } ?: photos.firstOrNull()) }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val timeline: StateFlow<TimelineState?> = combine(projects.observeProject(projectId), site.observeProgress(projectId), site.observeProjectAudit(projectId, 300)) { p, st, ev ->
        p?.let { TimelineState(it, st, ev.filter(::isKeyEvent).take(8)) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun ensureStages() = viewModelScope.launch { if (projectId > 0) site.ensureStages(projectId) }

    /** 197 edits the active project's stages, so this project becomes active before it opens. */
    fun openStages(open: () -> Unit) = viewModelScope.launch { if (projectId > 0) projects.setActive(projectId); open() }

    /** Key milestones for the timeline: project lifecycle, new work accounts, completed stages, contracts. */
    private fun isKeyEvent(e: AuditLogEntity) = when (e.entityType) {
        "project", "contract" -> true
        "work_account" -> e.action == AuditAction.CREATE || e.action == AuditAction.ARCHIVE || e.summary.contains("marked", ignoreCase = true)
        "progress" -> e.summary.endsWith("100%")
        else -> false
    }
}

private val monthFmt = DateTimeFormatter.ofPattern("MMM", com.buildledger.core.model.AppLocale.NAMES)
private fun range(start: Long, end: Long?): String {
    val s = LocalDate.ofEpochDay(start)
    val e = end?.let(LocalDate::ofEpochDay) ?: return "From ${IndianFormat.monthYear(s)}"
    return if (s.year == e.year) "${s.format(monthFmt)}–${e.format(monthFmt)} ${s.year}" else "${IndianFormat.monthYear(s)}–${IndianFormat.monthYear(e)}"
}

/** 014 — Project overview: cover, financial summary and the building/floor/room hierarchy. */
@Composable
fun ProjectOverviewScreen(nav: NavController, vm: ProjectDetailViewModel = hiltViewModel()) {
    val state by vm.overview.collectAsStateWithLifecycle()
    val c = BlTheme.colors
    val s = state
    BlScreen(
        s?.project?.name ?: "Project", loading = s == null, mayBeGone = true,
        subtitle = s?.project?.location?.ifBlank { s.project.status.label },
        onBack = { if (!nav.popBackStack()) nav.navigate(S011AllProjects) },
        actions = { if (s != null) BlIconButton("edit", "Edit project") { nav.navigate(S013EditProject(s.project.id)) } },
    ) {
        if (s == null) return@BlScreen
        val p = s.project
        val sum = s.finance.summary
        if (s.cover != null) LocalImage(s.cover.thumbnailPath ?: s.cover.relativePath, p.name,
            Modifier.fillMaxWidth().aspectRatio(2.45f).clip(RoundedCornerShape(BlRadius.md)))
        BlCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BlOverline("Financial summary", Modifier.weight(1f))
                LinkText("Full breakdown") { nav.navigate(S015ProjectFinancialSummary(p.id)) }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                BlText(sum.totalCost.inr(), BlTheme.type.displayLgMobile, Modifier.weight(1f).padding(end = BlSpace.sm), maxLines = 1)
                if (sum.budget.isPositive) BlText("${sum.budgetUsedPercent}% of ${sum.budget.inr()}", BlTheme.type.bodySm, color = c.onSurfaceSecondary, maxLines = 1)
            }
            if (sum.budget.isPositive) BlProgressBar(sum.budgetUsedPercent / 100f, color = if (sum.totalCost > sum.budget) c.warning else c.primary)
        }
        BlText("Project hierarchy", BlTheme.type.titleSm, color = c.onSurfaceSecondary)
        val buildings = s.buildings
        val floorsText = when {
            s.floors.isEmpty() -> "None yet"
            s.floors.size <= 3 -> s.floors.joinToString(" + ") { shortFloor(it.name) }
            else -> "${s.floors.size} floors"
        }
        Column(verticalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
                HierarchyTile("Buildings", when (buildings.size) { 0 -> "None yet"; 1 -> "1 ${buildings[0].name}"; else -> "${buildings.size} structures" }, Modifier.weight(1f)) {
                    nav.navigate(S017BuildingList(p.id))
                }
                HierarchyTile("Floors", floorsText, Modifier.weight(1f)) {
                    if (buildings.size == 1) nav.navigate(S019FloorList(buildings[0].id)) else nav.navigate(S017BuildingList(p.id))
                }
            }
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
                HierarchyTile("Rooms", "${s.rooms.size} Area${if (s.rooms.size == 1) "" else "s"}", Modifier.weight(1f)) { nav.navigate(S022RoomList(projectId = p.id)) }
                HierarchyTile("Timeline", range(p.startEpochDay, p.targetEndEpochDay), Modifier.weight(1f)) { nav.navigate(S016ProjectTimeline(p.id)) }
            }
        }
    }
}

@Composable
private fun HierarchyTile(title: String, subtitle: String, modifier: Modifier, onClick: () -> Unit) {
    BlCard(modifier.fillMaxHeight(), onClick = onClick, padding = PaddingValues(horizontal = BlSpace.md, vertical = BlSpace.md)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                BlText(title, BlTheme.type.titleSm)
                BlText(subtitle, BlTheme.type.bodySm, color = BlTheme.colors.onSurfaceSecondary, maxLines = 2)
            }
            BlIcon("chevron_right", size = 18.dp)
        }
    }
}

/** 015 — Project financial summary: full reconciliation with unverified overpayment shown separately. */
@Composable
fun ProjectFinancialSummaryScreen(nav: NavController, vm: ProjectDetailViewModel = hiltViewModel()) {
    val state by vm.overview.collectAsStateWithLifecycle()
    val c = BlTheme.colors
    val s = state
    BlScreen("Financial summary", loading = s == null, mayBeGone = true, subtitle = s?.project?.name, onBack = { nav.popBackStack() }) {
        if (s == null) return@BlScreen
        val f = s.finance
        val sum = f.summary
        val pending = f.workAccounts.filter { it.second.status == BalanceStatus.OVERPAID_PENDING }
        BlCard(Modifier.fillMaxWidth(), verticalSpacing = BlSpace.sm) {
            BlKeyValue("Estimated budget", if (sum.budget.isPositive) sum.budget.inr() else "Not set")
            BlKeyValue("Total recorded cost", sum.totalCost.inr())
            BlKeyValue("Total recorded payments", sum.totalPaid.inr())
            BlDivider()
            Row(verticalAlignment = Alignment.CenterVertically) {
                BlText("Outstanding dues", BlTheme.type.titleSm, Modifier.weight(1f).padding(end = BlSpace.sm))
                BlText(sum.grossDues.inr(), BlTheme.type.displayMdMobile)
            }
            if (sum.unverifiedOverpayment.isPositive) BlKeyValue(
                "Unverified overpayment" + if (pending.isNotEmpty()) " (${pending.joinToString { "Account ${it.first.code}" }})" else "",
                sum.unverifiedOverpayment.inr(), valueColor = c.warning,
            )
            if (sum.verifiedCredit.isPositive) BlKeyValue("Verified credit with payees", sum.verifiedCredit.inr(), valueColor = c.success)
            BlKeyValue("Net financial difference", sum.netDifference.inr())
        }
        BlInfoNote("Each account is balanced on its own. An overpayment on one account is never offset against dues on another.", icon = "info")
        BlCard(Modifier.fillMaxWidth(), verticalSpacing = 0.dp) {
            BlText("Account-wise ledger", BlTheme.type.titleSm, Modifier.padding(bottom = BlSpace.sm), color = c.onSurfaceSecondary)
            val rows = f.workAccounts.map { (a, sm) -> Triple("Account ${a.code} (${a.name})", sm, { nav.navigate(S031WorkOverview(a.id)) }) } +
                f.supplierAccounts.map { (sup, sm) -> Triple("${sup.name} (Materials)", sm, { nav.navigate(S184SupplierDetail(sup.id)) }) } +
                listOfNotNull(f.expenseAccount?.let { Triple("Site expenses", it, null) })
            if (rows.isEmpty()) BlText("No accounts yet. Costs appear here once work, purchases or expenses are recorded.", BlTheme.type.bodySm, color = c.onSurfaceSecondary)
            rows.forEachIndexed { i, (label, sm, onClick) ->
                if (i > 0) BlDivider()
                LedgerRow(label, sm, onClick)
            }
        }
    }
}

@Composable
private fun LedgerRow(label: String, s: AccountSummary, onClick: (() -> Unit)?) {
    val c = BlTheme.colors
    val (tail, color) = when (s.status) {
        BalanceStatus.DUE -> "${s.outstanding.inr()} due" to c.onSurface
        BalanceStatus.SETTLED -> "settled" to c.success
        BalanceStatus.OVERPAID_PENDING -> "+${s.overpayment.inr()}" to c.warning
        BalanceStatus.OVERPAID_VERIFIED -> "+${s.overpayment.inr()} credit" to c.success
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).then(if (onClick != null) Modifier.blClickable(onClick = onClick) else Modifier).padding(vertical = BlSpace.sm),
        verticalAlignment = Alignment.CenterVertically) {
        BlText(label, BlTheme.type.bodySm, Modifier.weight(1f).padding(end = BlSpace.sm), maxLines = 2)
        // On small phones and with large text the two amounts stand below each other, so that the name keeps its room.
        if (com.buildledger.core.designsystem.component.BlWindow.tight) Column(horizontalAlignment = Alignment.End) { BlText(s.totalCost.inr(), BlTheme.type.monoSm, maxLines = 1); BlText(tail, BlTheme.type.monoSm, color = color, maxLines = 1) }
        else { BlText("${s.totalCost.inr()} · ", BlTheme.type.monoSm, maxLines = 1); BlText(tail, BlTheme.type.monoSm, color = color, maxLines = 1) }
    }
}

/** 016 — Project timeline: dates, stage progress and key recorded events. */
@Composable
fun ProjectTimelineScreen(nav: NavController, vm: ProjectDetailViewModel = hiltViewModel()) {
    LaunchedEffect(Unit) { vm.ensureStages() }
    val state by vm.timeline.collectAsStateWithLifecycle()
    val c = BlTheme.colors
    val s = state
    val year = s?.project?.let { LocalDate.ofEpochDay(it.startEpochDay).year }
    BlScreen("Project timeline", loading = s == null, mayBeGone = true, subtitle = s?.let { "${it.project.name} · $year" }, onBack = { nav.popBackStack() }) {
        if (s == null) return@BlScreen
        val p = s.project
        val short = DateTimeFormatter.ofPattern("dd/MM/yy")
        BlCard(Modifier.fillMaxWidth(), onClick = { vm.openStages { nav.navigate(S197StageProgressTracker) } }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = BlSpace.sm)) {
                    BlOverline("Overall progress")
                    BlText("${s.overall}%", BlTheme.type.displayLgMobile)
                }
                BlText("${LocalDate.ofEpochDay(p.startEpochDay).format(short)} → ${p.targetEndEpochDay?.let { LocalDate.ofEpochDay(it).format(short) } ?: "—"}",
                    BlTheme.type.monoSm, color = c.onSurfaceSecondary)
            }
            BlProgressBar(s.overall / 100f)
        }
        if (s.stages.isEmpty()) BlEmptyState("timeline", "No stages yet", "Construction stages appear here once they are set up.")
        Column {
            s.stages.forEachIndexed { i, st -> TimelineStage(st, first = i == 0, last = i == s.stages.lastIndex) { vm.openStages { nav.navigate(S197StageProgressTracker) } } }
        }
        if (s.events.isNotEmpty()) {
            BlText("Key events", BlTheme.type.titleSm, color = c.onSurfaceSecondary)
            BlCard(Modifier.fillMaxWidth(), verticalSpacing = 0.dp) {
                s.events.forEachIndexed { i, e ->
                    if (i > 0) BlDivider()
                    Row(Modifier.fillMaxWidth().padding(vertical = BlSpace.sm), verticalAlignment = Alignment.Top) {
                        BlText(e.summary, BlTheme.type.bodySm, Modifier.weight(1f).padding(end = BlSpace.sm), maxLines = 2)
                        BlText(IndianFormat.dateTime(e.timestamp).substringBefore(" ·"), BlTheme.type.monoSm, color = c.onSurfaceSecondary)
                    }
                }
            }
        }
    }
}

@Composable
private fun TimelineStage(st: WorkProgressEntity, first: Boolean, last: Boolean, onClick: () -> Unit) {
    val c = BlTheme.colors
    val (label, dot, labelColor) = when {
        st.percent >= 100 -> Triple("Completed", c.success, c.success)
        st.percent > 0 -> Triple("In progress · ${st.percent}%", c.primary, c.onSurface)
        else -> Triple("Planned", c.border, c.onSurfaceSecondary)
    }
    val dates = when {
        st.plannedStartEpochDay != null || st.plannedEndEpochDay != null ->
            "${st.plannedStartEpochDay?.let(IndianFormat::date) ?: "—"} – ${st.completedEpochDay?.let(IndianFormat::date) ?: st.plannedEndEpochDay?.let(IndianFormat::date) ?: "—"}"
        st.completedEpochDay != null -> "Completed ${IndianFormat.date(st.completedEpochDay!!)}"
        else -> "Updated ${IndianFormat.dateTime(st.updatedAt).substringBefore(" ·")}"
    }
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        Box(Modifier.width(28.dp).fillMaxHeight()) {
            if (!(first && last)) Box(Modifier.align(Alignment.TopCenter).padding(top = if (first) 18.dp else 0.dp).width(1.dp)
                .then(if (last) Modifier.height(18.dp) else Modifier.fillMaxHeight()).background(c.border))
            Box(Modifier.align(Alignment.TopCenter).padding(top = 14.dp).size(10.dp).clip(CircleShape).background(dot))
        }
        BlCard(Modifier.weight(1f).padding(bottom = BlSpace.sm), onClick = onClick, borderColor = if (st.percent in 1..99) c.primary else c.border,
            padding = PaddingValues(BlSpace.md), verticalSpacing = 2.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BlText(st.stage, BlTheme.type.titleSm, Modifier.weight(1f), maxLines = 1)
                Spacer(Modifier.width(BlSpace.sm))
                BlText(label, BlTheme.type.labelMd, color = labelColor)
            }
            BlText(dates, BlTheme.type.monoSm, color = c.onSurfaceSecondary, maxLines = 1)
        }
    }
}

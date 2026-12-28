package com.buildledger.feature.dashboard

import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.CoroutineDispatcher
import com.buildledger.core.ui.BoughtLine
import com.buildledger.core.ui.BoughtCard
import com.buildledger.core.navigation.S178MaterialDetail
import com.buildledger.core.data.repo.materialByWork
import com.buildledger.core.data.repo.MaterialRepository
import com.buildledger.core.data.repo.CostParts
import com.buildledger.core.data.repo.Bought
import com.buildledger.core.common.DefaultDispatcher
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.buildledger.core.common.TimeSource
import com.buildledger.core.data.repo.FinanceRepository
import com.buildledger.core.data.repo.ProjectFinance
import com.buildledger.core.data.repo.ProjectRepository
import com.buildledger.core.data.repo.SiteRepository
import com.buildledger.core.data.repo.VaultRepository
import com.buildledger.core.data.repo.WorkforceRepository
import com.buildledger.core.database.entity.AttachmentEntity
import com.buildledger.core.database.entity.AttendanceEntity
import com.buildledger.core.database.entity.AuditLogEntity
import com.buildledger.core.database.entity.ProjectEntity
import com.buildledger.core.database.entity.WorkerEntity
import com.buildledger.core.database.entity.kind
import com.buildledger.core.designsystem.BlRadius
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.BuildLedgerTheme
import com.buildledger.core.designsystem.component.BlSkeletonHome
import com.buildledger.core.designsystem.component.BlTabPage
import com.buildledger.core.designsystem.component.BlWindow
import com.buildledger.core.designsystem.component.BlActionTile
import com.buildledger.core.designsystem.component.BlAlertBanner
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlTwoPane
import com.buildledger.core.designsystem.component.BlChipRow
import com.buildledger.core.designsystem.component.BlDivider
import com.buildledger.core.designsystem.component.BlEmptyState
import com.buildledger.core.designsystem.component.BlIcon
import com.buildledger.core.designsystem.component.BlIconButton
import com.buildledger.core.designsystem.component.BlListScreen
import com.buildledger.core.designsystem.component.BlLoading
import com.buildledger.core.designsystem.component.BlOverline
import com.buildledger.core.designsystem.component.BlSectionHeader
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.designsystem.component.blClickable
import com.buildledger.core.finance.AttendanceFact
import com.buildledger.core.finance.BalanceStatus
import com.buildledger.core.model.AttachmentKind
import com.buildledger.core.model.AuditAction
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import com.buildledger.core.model.WorkerKind
import com.buildledger.core.model.WorkerRole
import com.buildledger.core.ui.BlSheetFrame
import com.buildledger.core.ui.lockAwareDialog
import com.buildledger.core.navigation.S006HomeDashboardDark
import com.buildledger.core.navigation.S006HomeDashboardLight
import com.buildledger.core.navigation.S007EmptyDashboard
import com.buildledger.core.navigation.S008ProjectSwitcher
import com.buildledger.core.navigation.S009GlobalQuickAddMenu
import com.buildledger.core.navigation.S010GlobalActivityFeed
import com.buildledger.core.navigation.S012CreateProject
import com.buildledger.core.navigation.S026AllConstructionWork
import com.buildledger.core.navigation.S027WorkCategoryGrid
import com.buildledger.core.navigation.S031WorkOverview
import com.buildledger.core.navigation.S042AddWorker
import com.buildledger.core.navigation.S056DailyAttendanceSheet
import com.buildledger.core.navigation.S072AllTransactionsList
import com.buildledger.core.navigation.S079UnverifiedPaymentsAudit
import com.buildledger.core.navigation.S092AddExpense
import com.buildledger.core.navigation.S106CalculatorsMeasurementHub
import com.buildledger.core.navigation.S107SavedMeasurements
import com.buildledger.core.navigation.S177AllMaterialsCatalog
import com.buildledger.core.navigation.S197StageProgressTracker
import com.buildledger.core.navigation.S207SitePhotosGallery
import com.buildledger.core.navigation.S208PhotoDetailViewer
import com.buildledger.core.navigation.S221SmartImportOfflineOcr
import com.buildledger.core.navigation.S254LocalBackupRestore
import com.buildledger.core.ui.LocalImage
import com.buildledger.core.ui.inr
import com.buildledger.core.ui.FinancialSummaryCard
import com.buildledger.core.ui.statusAmount
import com.buildledger.core.ui.statusColor
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.math.BigDecimal
import javax.inject.Inject

fun NavGraphBuilder.dashboardGraph(nav: NavController) {
    composable<S006HomeDashboardDark> { BlTabPage { HomeOrSimple(nav) } }
    composable<com.buildledger.core.navigation.S269GuidedEntry> { GuidedEntryScreen(nav, it.arguments?.getString("kind") ?: "payment") }
    composable<com.buildledger.core.navigation.S270SimpleMoney> { BlTabPage { SimpleMoneyScreen(nav) } }
    composable<com.buildledger.core.navigation.S271SimpleMore> { BlTabPage { SimpleMoreScreen(nav) } }
    // The light design is the same screen rendered in the light theme.
    composable<S006HomeDashboardLight> { BuildLedgerTheme(darkTheme = false) { BlTabPage { HomeDashboard(nav) } } }
    composable<S007EmptyDashboard> { BlTabPage { EmptyDashboard(nav) } }
    lockAwareDialog<S009GlobalQuickAddMenu> { QuickAddMenu(nav) }
    composable<S010GlobalActivityFeed> { ActivityFeed(nav) }
}

data class TodayLabour(val workers: Int, val byKind: Map<WorkerKind, Int>, val cost: Money, val costByKind: Map<WorkerKind, Money>)

data class DashboardState(
    val loading: Boolean = true,
    val project: ProjectEntity? = null,
    val finance: ProjectFinance? = null,
    val today: TodayLabour = TodayLabour(0, emptyMap(), Money.ZERO, emptyMap()),
    val photos: List<AttachmentEntity> = emptyList(),
    val cover: AttachmentEntity? = null,
    /** What was bought, what it cost for each work, and what the total consists of. */
    val bought: List<Bought> = emptyList(), val materialOf: Map<Long, Money> = emptyMap(), val parts: CostParts? = null,
)

@HiltViewModel
class DashboardViewModel @Inject constructor(
    projects: ProjectRepository,
    finance: FinanceRepository,
    workforce: WorkforceRepository,
    vault: VaultRepository,
    private val site: SiteRepository,
    materials: MaterialRepository,
    time: TimeSource,
    @DefaultDispatcher compute: CoroutineDispatcher,
) : ViewModel() {
    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<DashboardState> = projects.observeActiveProject().flatMapLatest { p ->
        if (p == null) flowOf(DashboardState(loading = false))
        else {
            val day = time.today().toEpochDay()
            combine(combine(
                finance.observeFinance(p.id),
                workforce.observeDay(p.id, day),
                workforce.observeWorkers(),
                vault.observeKind(p.id, AttachmentKind.PHOTO),
            ) { f, att, workers, photos ->
                // Cost uses the engine's wage per entry (contract-covered days add ₹0), the same figure the account totals use.
                val facts = finance.attendanceFacts(f).filter { it.epochDay == day }
                DashboardState(false, p, f, today(att, workers, facts), photos.take(2), photos.firstOrNull { it.id == p.coverAttachmentId } ?: photos.lastOrNull()) to f
            }, materials.observeMaterials(p.id), materials.observeProjectMovements(p.id)) { (d, f), m, moves ->
                d.copy(bought = Bought.of(m, f.ledger.purchaseItems, f.ledger.purchases, moves), materialOf = materialByWork(f, m, moves), parts = CostParts.of(f))
            }.flowOn(compute)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DashboardState())

    private fun today(att: List<AttendanceEntity>, workers: List<WorkerEntity>, facts: List<AttendanceFact>): TodayLabour {
        val kinds = workers.associate { it.id to it.kind }
        val present = att.filter { it.fraction.signum() > 0 || it.hours.signum() > 0 }
        val grouped = present.groupBy { kinds[it.workerId] ?: WorkerKind(WorkerRole.LABOUR) }
        val paidFacts = facts.filter { it.wage.isPositive }
        val costByKind = paidFacts.groupBy { it.kind }.mapValues { (_, l) -> l.fold(Money.ZERO) { a, x -> a + x.wage } }
        return TodayLabour(present.map { it.workerId }.distinct().size, grouped.mapValues { (_, l) -> l.map { it.workerId }.distinct().size },
            paidFacts.fold(Money.ZERO) { a, x -> a + x.wage }, costByKind)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    val activity: Flow<List<AuditLogEntity>> = projects.observeActiveProject().flatMapLatest { p -> if (p == null) flowOf(emptyList()) else site.observeProjectAudit(p.id, 300) }
}

/** 006 — Home dashboard. Shows 007 (empty dashboard) content when there is no project yet. */
@Composable
fun HomeDashboard(nav: NavController, vm: DashboardViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val c = BlTheme.colors
    // Android then knows when the figures are there ("Fully drawn" in its log, see docs/PERFORMANCE.md).
    androidx.activity.compose.ReportDrawnWhen { !s.loading }
    if (s.loading) { BlSkeletonHome(); return }
    val project = s.project
    val f = s.finance
    if (project == null || f == null) { EmptyDashboard(nav); return }
    Column(Modifier.fillMaxSize().background(c.background).windowInsetsPadding(WindowInsets.statusBars)) {
        // Header: project selector (opens switcher 008) + quick add (009).
        Column {
            Row(Modifier.fillMaxWidth().padding(horizontal = BlSpace.page, vertical = BlSpace.md), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { Row(Modifier.widthIn(max = BlWindow.DIALOG).fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(BlRadius.sm)).blClickable { nav.navigate(S008ProjectSwitcher) }, verticalAlignment = Alignment.CenterVertically) {
                    if (s.cover != null) LocalImage(s.cover?.thumbnailPath ?: s.cover?.relativePath, project.name, Modifier.size(40.dp).clip(RoundedCornerShape(BlRadius.sm)).border(1.dp, c.border, RoundedCornerShape(BlRadius.sm)))
                    else Box(Modifier.size(40.dp).clip(RoundedCornerShape(BlRadius.sm)).background(c.surfaceElevated), contentAlignment = Alignment.Center) { BlIcon("house", tint = c.onSurfaceSecondary) }
                    Spacer(Modifier.width(BlSpace.md))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            BlText(project.name, BlTheme.type.titleMd, maxLines = 1)
                            Spacer(Modifier.width(4.dp)); BlIcon("expand_more", size = 18.dp, tint = c.onSurfaceSecondary)
                        }
                        BlText(listOf(project.location, project.status.label).filter { it.isNotBlank() }.joinToString(" · "), BlTheme.type.bodySm, color = c.onSurfaceSecondary, maxLines = 1)
                    }
                } }
                BlIconButton("add", "Quick add", primary = true) { nav.navigate(S009GlobalQuickAddMenu) }
            }
            BlDivider()
        }
        Box(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), contentAlignment = Alignment.TopCenter) { Column(Modifier.widthIn(max = BlWindow.WIDE).fillMaxWidth().padding(horizontal = BlSpace.page, vertical = BlSpace.lg)) { BlTwoPane({
            // As soon as material was bought: how much of the total are people, and how much is material.
            val parts = s.parts?.takeIf { it.material.isPositive }?.let { p -> listOf(R.string.home_people to p.people, R.string.home_agreed to p.agreed, R.string.home_material to p.material, R.string.home_other to p.other).filterNot { it.second.isZero }.map { (l, m) -> stringResource(l) to m } }
            FinancialSummaryCard(f.summary, f.activeWorkAccounts.size, parts = parts.orEmpty()) { nav.navigate(com.buildledger.core.navigation.S015ProjectFinancialSummary(project.id)) }
            if (f.summary.unverifiedOverpayment.isPositive) {
                val over = f.workAccounts.filter { it.second.status == BalanceStatus.OVERPAID_PENDING }
                val overSuppliers = f.supplierAccounts.filter { it.second.status == BalanceStatus.OVERPAID_PENDING }
                val names = over.map { "Account ${it.first.code}" } + overSuppliers.map { it.first.name }.filter { it.isNotBlank() }
                // Only a possible duplicate on one of the overpaid accounts explains the overpayment.
                val overIds = over.map { it.first.id }.toSet()
                val dupNote = f.ledger.issues.firstOrNull { it.type.name == "DUPLICATE_PAYMENT" && it.status.name == "OPEN" && it.workAccountId?.let { id -> id in overIds } == true }
                val dupAccount = dupNote?.let { d -> over.firstOrNull { it.first.id == d.workAccountId }?.first?.code }
                val body = buildString {
                    if (names.isEmpty()) append("A payment is more than what was due")
                    else append(names.joinToString() + if (names.size == 1) " is overpaid" else " are overpaid")
                    if (dupNote != null && dupAccount != null) append(" (Account $dupAccount has two ${Money(dupNote.amountPaise).inr()} payments)")
                    append(". Kept separate from ${f.summary.grossDues.inr()} dues.")
                }
                BlAlertBanner("Unverified overpayment: ${f.summary.unverifiedOverpayment.inr()}", body) { nav.navigate(S079UnverifiedPaymentsAudit) }
            }
            Column(verticalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
                BlText("Quick actions", BlTheme.type.titleSm, color = c.onSurfaceSecondary)
                val actions = listOf(
                    Triple("how_to_reg", "Attendance", S056DailyAttendanceSheet()), Triple("payments", "Pay", S072AllTransactionsList),
                    Triple("receipt_long", "Expense", S092AddExpense), Triple("calculate", "Calculator", S106CalculatorsMeasurementHub),
                    Triple("inventory_2", "Material", S177AllMaterialsCatalog), Triple("edit_note", "Work log", S197StageProgressTracker),
                    Triple("photo_camera", "Camera", S207SitePhotosGallery), Triple("add_business", "New work", S027WorkCategoryGrid),
                )
                val across = BlWindow.columns(4, 58.dp)
                actions.chunked(across).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
                        row.forEachIndexed { i, (icon, label, route) -> BlActionTile(icon, label, Modifier.weight(1f), accent = icon == "how_to_reg") { nav.navigate(route) } }
                        repeat(across - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
            }, {
            Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
                val t = s.today
                BlCard(Modifier.weight(1f).blClickable { nav.navigate(S056DailyAttendanceSheet()) }, padding = PaddingValues(BlSpace.md), verticalSpacing = 4.dp) {
                    BlText("Today's attendance", BlTheme.type.bodySm, color = c.onSurfaceSecondary)
                    BlText("${t.workers} Worker${if (t.workers == 1) "" else "s"}", BlTheme.type.displayMdMobile)
                    BlText(t.byKind.entries.sortedWith(compareBy(WorkerKind.ORDER) { it.key }).joinToString(" · ") { "${it.value} ${it.key.label}" }.ifEmpty { "Not marked yet" }, BlTheme.type.monoSm, color = c.onSurfaceSecondary, maxLines = 1)
                }
                BlCard(Modifier.weight(1f), padding = PaddingValues(BlSpace.md), verticalSpacing = 4.dp) {
                    BlText("Today's labour cost", BlTheme.type.bodySm, color = c.onSurfaceSecondary)
                    BlText(t.cost.inr(), BlTheme.type.displayMdMobile)
                    BlText(t.costByKind.entries.sortedWith(compareBy(WorkerKind.ORDER) { it.key }).map { it.value }.joinToString(" + ") { it.inr() }.ifEmpty { "₹0" }, BlTheme.type.monoSm, color = c.onSurfaceSecondary, maxLines = 1)
                }
            }
            if (s.bought.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
                BlSectionHeader(stringResource(R.string.home_materials), action = stringResource(R.string.home_all, s.bought.size)) { nav.navigate(S177AllMaterialsCatalog) }
                BoughtCard(s.bought.take(SOME).map { b -> BoughtLine(b.material.id, b.material.name, b.quantity, b.material.unit, b.rate, b.amount, b.works.mapNotNull { w -> f.workAccounts.firstOrNull { it.first.id == w }?.first?.name }) }) { nav.navigate(S178MaterialDetail(it)) }
            }
            Column(verticalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
                BlSectionHeader("Active work accounts", action = "View all") { nav.navigate(S026AllConstructionWork) }
                if (f.activeWorkAccounts.isEmpty()) BlEmptyState("construction", "No work accounts yet", "Add a work account for each contractor, crew or job to track its cost.", primaryAction = "Add work") { nav.navigate(S027WorkCategoryGrid) }
                f.activeWorkAccounts.sortedByDescending { it.second.outstanding }.take(5).forEach { (a, sum) ->
                    BlCard(Modifier.fillMaxWidth(), onClick = { nav.navigate(S031WorkOverview(a.id)) }, padding = PaddingValues(BlSpace.md)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).padding(end = BlSpace.sm)) {
                                BlText("Account ${a.code} — ${a.name}", BlTheme.type.titleMd, maxLines = 1)
                                BlText(accountLine(a.pricing, sum, f, a.id), BlTheme.type.bodySm, color = c.onSurfaceSecondary, maxLines = 1)
                                s.materialOf[a.id]?.let { BlText(stringResource(R.string.home_work_material, it.inr()), BlTheme.type.bodySm, color = c.onSurfaceSecondary, maxLines = 1) }
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                BlText(sum.statusAmount(), BlTheme.type.monoSm, color = sum.statusColor())
                                BlText(if (sum.status == BalanceStatus.DUE) "Due" else sum.status.label, BlTheme.type.bodySm, color = c.onSurfaceSecondary)
                            }
                        }
                    }
                }
            }
            if (s.photos.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
                BlSectionHeader("Recent site photos", action = "View all") { nav.navigate(S207SitePhotosGallery) }
                Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
                    s.photos.forEach { p ->
                        BlCard(Modifier.weight(1f), onClick = { nav.navigate(S208PhotoDetailViewer(p.id)) }, padding = PaddingValues(0.dp), verticalSpacing = 0.dp) {
                            LocalImage(p.thumbnailPath ?: p.relativePath, p.caption, Modifier.fillMaxWidth().aspectRatio(1.8f))
                            Column(Modifier.padding(BlSpace.sm)) {
                                BlText(p.caption.ifBlank { "Site photo" }, BlTheme.type.titleSm, maxLines = 1)
                                BlText(IndianFormat.dateTime(p.takenAt ?: p.createdAt).substringBefore(" ·"), BlTheme.type.bodySm, color = c.onSurfaceSecondary)
                            }
                        }
                    }
                    if (s.photos.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }) } }
    }
}

/** So many materials stand on Home; the others are one tap away. */
private const val SOME = 5

private fun accountLine(pricing: com.buildledger.core.model.PricingMethod, s: com.buildledger.core.finance.AccountSummary, f: ProjectFinance, id: Long): String {
    val paid = "Paid ${s.totalPaid.inr()} / ${s.totalCost.inr()}"
    return when (pricing) {
        com.buildledger.core.model.PricingMethod.AREA, com.buildledger.core.model.PricingMethod.VOLUME, com.buildledger.core.model.PricingMethod.QUANTITY -> {
            val a = f.ledger.accounts.first { it.id == id }
            val qty = if (a.unitRatePaise > 0) s.baseCost.toRupees().divide(Money(a.unitRatePaise).toRupees(), 2, java.math.RoundingMode.HALF_UP) else BigDecimal.ZERO
            "${IndianFormat.quantity(qty)} ${a.unit.ifBlank { pricing.unitHint }} · $paid"
        }
        com.buildledger.core.model.PricingMethod.DAILY_WAGE, com.buildledger.core.model.PricingMethod.HOURLY ->
            "${IndianFormat.quantity(s.wages?.totalDays ?: BigDecimal.ZERO)} days · Paid ${s.totalPaid.inr()}"
        else -> paid
    }
}

/** 007 — Empty dashboard (no active project). */
@Composable
fun EmptyDashboard(nav: NavController) {
    val c = BlTheme.colors
    Column(Modifier.fillMaxSize().background(c.background).windowInsetsPadding(WindowInsets.statusBars)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = BlSpace.page, vertical = BlSpace.md), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                BlText("BuildLedger", BlTheme.type.titleMd)
                BlText("No active project", BlTheme.type.bodySm, color = c.onSurfaceSecondary)
            }
            BlIconButton("add", "Create project", primary = true) { nav.navigate(S012CreateProject) }
        }
        BlDivider()
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(BlSpace.page), verticalArrangement = Arrangement.Center) {
            BlCard(Modifier.fillMaxWidth()) {
                BlEmptyState("architecture", "Start your first construction ledger",
                    "Create a house or renovation project to track labour attendance, Mistri wages, materials, and every rupee paid.",
                    primaryAction = "Create Project", onPrimary = { nav.navigate(S012CreateProject) },
                    secondaryAction = "Restore Local Backup", onSecondary = { nav.navigate(S254LocalBackupRestore) })
            }
        }
    }
}

/** 009 — Global quick-add sheet over the dashboard. */
@Composable
fun QuickAddMenu(nav: NavController, vm: DashboardViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val c = BlTheme.colors
    BlSheetFrame({ nav.popBackStack() }, handle = false, maxHeight = Dp.Unspecified) { close ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                BlText("Quick add", BlTheme.type.headlineMd)
                BlText("${s.project?.name ?: "No project"} · Offline", BlTheme.type.bodySm, color = c.onSurfaceSecondary)
            }
            BlIconButton("close", "Close", onClick = close)
        }
        val items = listOf(
            Triple("how_to_reg", "Add attendance", S056DailyAttendanceSheet()), Triple("payments", "Add payment", S072AllTransactionsList),
            Triple("receipt_long", "Add expense", S092AddExpense), Triple("person_add", "Add worker", S042AddWorker()),
            Triple("inventory_2", "Add material", S177AllMaterialsCatalog), Triple("straighten", "Add measure", S107SavedMeasurements),
            Triple("add_business", "Add work", S027WorkCategoryGrid), Triple("photo_camera", "Add photo", S207SitePhotosGallery),
            Triple("document_scanner", "Import data", S221SmartImportOfflineOcr),
        )
        val across = BlWindow.columns(3, 78.dp)
        items.chunked(across).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
                row.forEach { (icon, label, route) ->
                    BlActionTile(icon, label, Modifier.weight(1f), accent = icon == "how_to_reg") {
                        if (s.project == null && route !is S042AddWorker) nav.navigate(S012CreateProject) { popUpTo<S009GlobalQuickAddMenu> { inclusive = true } }
                        else nav.navigate(route) { popUpTo<S009GlobalQuickAddMenu> { inclusive = true } }
                    }
                }
                repeat(across - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** 010 — Global activity feed from the local audit history. */
@Composable
fun ActivityFeed(nav: NavController, vm: DashboardViewModel = hiltViewModel()) {
    val read by vm.activity.collectAsStateWithLifecycle<List<AuditLogEntity>?>(null); val all = read.orEmpty()
    var filter by rememberSaveable { mutableIntStateOf(0) }
    val filters = listOf("All", "Payments", "Attendance", "Materials")
    val types = listOf(emptySet(), setOf("payment", "expense", "reconciliation"), setOf("attendance", "worker"), setOf("material", "purchase", "supplier"))
    val items = all.filter { filter == 0 || it.entityType in types[filter] }
    val c = BlTheme.colors
    BlListScreen("Activity feed", loading = read == null, subtitle = "All local site entries", onBack = { nav.popBackStack() },
        header = { BlChipRow(filters, filter, { filter = it }) }) {
        if (items.isEmpty()) item { BlEmptyState("history", "No activity yet", "Entries you record appear here, newest first.") }
        items.groupBy { IndianFormat.dateTime(it.timestamp).substringBefore(" ·") }.forEach { (day, entries) ->
            item(key = "h$day") { BlOverline(day, Modifier.padding(top = BlSpace.sm)) }
            items(entries, key = { it.id }) { e ->
                BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(BlSpace.md)) {
                    Row(verticalAlignment = Alignment.Top) {
                        BlIcon(iconFor(e), size = 20.dp, tint = if (e.action == AuditAction.DELETE) c.primary else c.onSurfaceSecondary)
                        Spacer(Modifier.width(BlSpace.md))
                        Column(Modifier.weight(1f)) {
                            BlText(e.summary, BlTheme.type.titleSm)
                            if (e.detail.isNotBlank()) BlText(e.detail, BlTheme.type.bodySm, color = c.onSurfaceSecondary, maxLines = 2)
                            BlText(IndianFormat.dateTime(e.timestamp).substringAfter("· "), BlTheme.type.monoSm, color = c.onSurfaceMuted)
                        }
                    }
                }
            }
        }
    }
}

private fun iconFor(e: AuditLogEntity) = when (e.entityType) {
    "payment" -> "payments"; "attendance" -> "how_to_reg"; "expense" -> "receipt_long"; "attachment" -> "photo_camera"
    "material", "purchase" -> "inventory_2"; "worker", "contractor" -> "person"; "measurement", "calculation" -> "straighten"
    "reconciliation" -> "warning"; "project", "building", "floor", "room" -> "apartment"; "site_log" -> "edit_note"; else -> "history"
}

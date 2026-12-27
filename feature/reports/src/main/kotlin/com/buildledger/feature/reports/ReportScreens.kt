package com.buildledger.feature.reports

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import com.buildledger.core.common.TimeSource
import com.buildledger.core.data.repo.FinanceRepository
import com.buildledger.core.data.repo.ProjectFinance
import com.buildledger.core.data.repo.ProjectRepository
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BlBarChart
import com.buildledger.core.designsystem.component.BlButton
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlDateField
import com.buildledger.core.designsystem.component.BlDivider
import com.buildledger.core.designsystem.component.BlEmptyState
import com.buildledger.core.designsystem.component.BlIcon
import com.buildledger.core.designsystem.component.BlIconButton
import com.buildledger.core.designsystem.component.BlInfoNote
import com.buildledger.core.designsystem.component.BlKeyValue
import com.buildledger.core.designsystem.component.BlLoading
import com.buildledger.core.designsystem.component.BlNavRow
import com.buildledger.core.designsystem.component.BlOutline
import com.buildledger.core.designsystem.component.BlOverline
import com.buildledger.core.designsystem.component.BlProgressBar
import com.buildledger.core.designsystem.component.BlScreen
import com.buildledger.core.designsystem.component.BlShareBars
import com.buildledger.core.designsystem.component.BlSkeleton
import com.buildledger.core.designsystem.component.BlStatStrip
import com.buildledger.core.designsystem.component.BlSwitchRow
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.designsystem.component.ChartBar
import com.buildledger.core.designsystem.component.blClickable
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import com.buildledger.core.navigation.S012CreateProject
import com.buildledger.core.navigation.S232CostBreakdownByCategory
import com.buildledger.core.navigation.S233MonthlySpendTrend
import com.buildledger.core.navigation.S234BudgetVsActual
import com.buildledger.core.navigation.S235AccountWiseStatement
import com.buildledger.core.navigation.S236AttendancePayrollReport
import com.buildledger.core.navigation.S237MaterialConsumptionReport
import com.buildledger.core.navigation.S238OverpaymentDiscrepancyAudit
import com.buildledger.core.navigation.S239CostPerSqFtAnalytics
import com.buildledger.core.navigation.S240ContractorSettlement
import com.buildledger.core.navigation.S241CustomReportBuilder
import com.buildledger.core.navigation.S242PdfReportPreview
import com.buildledger.core.navigation.S243ExportCsvJson
import com.buildledger.core.navigation.S244ReportDateRange
import com.buildledger.core.navigation.S300PaymentPdf
import com.buildledger.core.reporting.DateRange
import com.buildledger.core.reporting.Report
import com.buildledger.core.reporting.ReportKind
import com.buildledger.core.reporting.ReportRepository
import com.buildledger.core.reporting.ReportSection
import com.buildledger.core.finance.BudgetLine
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import javax.inject.Inject

/** Back-stack key for the date range chosen on 244 ("fromEpochDay|toEpochDay", either part may be empty). */
const val REPORT_RANGE = "report.range"

internal fun decodeRange(s: String?): DateRange = s?.split("|")?.let { p ->
    DateRange(p.getOrNull(0)?.toLongOrNull()?.let(LocalDate::ofEpochDay), p.getOrNull(1)?.toLongOrNull()?.let(LocalDate::ofEpochDay))
} ?: DateRange.ALL

@HiltViewModel
class ReportsViewModel @Inject constructor(
    private val projects: ProjectRepository,
    private val finance: FinanceRepository,
    private val reports: ReportRepository,
    private val time: TimeSource,
) : ViewModel() {
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val today: LocalDate get() = time.today()

    @OptIn(ExperimentalCoroutinesApi::class)
    /** Without a project there is nothing to report, and nothing to wait for. */
    val noProject = projects.observeActiveProject().map { it == null }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
    val projectFinance = projects.observeActiveProject().flatMapLatest { p -> if (p == null) flowOf(null) else finance.observeFinance(p.id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val report = MutableStateFlow<Report?>(null)
    val categories = MutableStateFlow<List<Pair<String, Money>>>(emptyList())
    val budget = MutableStateFlow<List<BudgetLine>>(emptyList())

    fun load(kind: ReportKind, range: DateRange, accountId: Long = 0) = viewModelScope.launch {
        val p = projects.observeActiveProject().first() ?: return@launch
        report.value = withContext(Dispatchers.Default) { reports.build(kind, p.id, range, accountId) }
        val pf = finance.observeFinance(p.id).first()
        if (kind == ReportKind.COST_BY_CATEGORY) categories.value = reports.categoryTotals(pf)
        if (kind == ReportKind.BUDGET_VS_ACTUAL) budget.value = reports.budgetLines(pf, p.id)
    }
    fun monthly(pf: ProjectFinance, range: DateRange) = reports.monthlyTotals(pf, range)
}

/** Renders report sections natively (the same content the PDF contains). */
@Composable
fun ReportSections(sections: List<ReportSection>) {
    val c = BlTheme.colors
    sections.forEach { s ->
        when (s) {
            is ReportSection.KeyValues -> BlCard(Modifier.fillMaxWidth(), verticalSpacing = 2.dp) {
                BlOverline(s.heading)
                s.rows.forEachIndexed { i, (k, v) -> BlKeyValue(k, v, emphasis = i in s.highlight) }
            }
            is ReportSection.Table -> BlCard(Modifier.fillMaxWidth(), verticalSpacing = 4.dp) {
                BlOverline(s.heading)
                if (s.rows.isEmpty()) BlText("No records in this period", BlTheme.type.bodySm, color = c.onSurfaceSecondary)
                s.rows.forEachIndexed { i, row ->
                    if (i > 0) BlDivider()
                    val lastNum = s.numeric.maxOrNull()
                    Row(verticalAlignment = Alignment.Top) {
                        Column(Modifier.weight(1f)) {
                            BlText(row.firstOrNull().orEmpty(), BlTheme.type.bodyMd)
                            val rest = row.indices.filter { it != 0 && it != lastNum && row[it].isNotBlank() }.joinToString(" • ") { "${s.columns.getOrNull(it) ?: ""}: ${row[it]}" }
                            if (rest.isNotBlank()) BlText(rest, BlTheme.type.monoSm, color = c.onSurfaceSecondary)
                        }
                        lastNum?.let { BlText(row.getOrNull(it).orEmpty(), BlTheme.type.monoMd) }
                    }
                }
                s.totals?.let { t -> BlDivider(); Row { BlText(t.firstOrNull().orEmpty(), BlTheme.type.titleSm, Modifier.weight(1f).padding(end = BlSpace.sm)); BlText(t.lastOrNull().orEmpty(), BlTheme.type.monoMd) } }
            }
            is ReportSection.Paragraph -> BlCard(Modifier.fillMaxWidth()) { BlOverline(s.heading); BlText(s.text, BlTheme.type.bodyMd) }
            is ReportSection.Photos -> BlCard(Modifier.fillMaxWidth(), verticalSpacing = 2.dp) {
                BlOverline(s.heading)
                s.items.forEach { BlKeyValue(it.caption.ifBlank { "Site photo" }, it.date, mono = false) }
            }
        }
    }
}

/**
 * Shared frame for 232–240: loads [kind] for the date range chosen on 244, shows an optional [hero], the report sections
 * and a PDF action (242 with the same report).
 */
@Composable
fun ReportScreen(nav: NavController, kind: ReportKind, title: String, subtitle: (Report?) -> String?, accountId: Long = 0, vm: ReportsViewModel = hiltViewModel(),
                 hero: @Composable (ProjectFinance, DateRange) -> Unit = { _, _ -> }) {
    val entry = LocalViewModelStoreOwner.current as? NavBackStackEntry
    val rangeText by (entry?.savedStateHandle?.getStateFlow(REPORT_RANGE, "") ?: MutableStateFlow("")).collectAsStateWithLifecycle()
    val range = decodeRange(rangeText)
    val report by vm.report.collectAsStateWithLifecycle()
    val pf by vm.projectFinance.collectAsStateWithLifecycle(); val none by vm.noProject.collectAsStateWithLifecycle()
    LaunchedEffect(kind, rangeText, accountId, pf) { if (pf != null) vm.load(kind, range, accountId) }
    BlScreen(title, subtitle = subtitle(report), onBack = { nav.popBackStack() }, actions = {
        BlIconButton("date_range", "Date range") { nav.navigate(S244ReportDateRange) }
        BlIconButton("picture_as_pdf", "PDF report") {
            nav.navigate(S242PdfReportPreview(kind.key, from = range.from?.toEpochDay() ?: -1L, to = range.to?.toEpochDay() ?: -1L, accountId = accountId))
        }
    }) {
        val f = pf
        if (f == null) { if (none) NoProject(nav) else BlSkeleton(BlOutline.PAPER); return@BlScreen }
        if (range != DateRange.ALL) BlInfoNote("Period: ${range.label}", icon = "date_range")
        hero(f, range)
        report?.let { ReportSections(it.sections) } ?: BlSkeleton(BlOutline.PAPER, atOnce = true, says = "Building report on this device…")
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// 231 — Hub, 245 — empty

@Composable
internal fun NoProject(nav: NavController) = BlEmptyState("home", stringResource(R.string.report_no_project), stringResource(R.string.report_no_project_body), primaryAction = stringResource(R.string.report_no_project_button), onPrimary = { nav.navigate(S012CreateProject) })

@Composable
fun ReportsHubScreen(nav: NavController, vm: ReportsViewModel = hiltViewModel()) {
    val pf by vm.projectFinance.collectAsStateWithLifecycle(); val none by vm.noProject.collectAsStateWithLifecycle()
    val f = pf
    val c = BlTheme.colors
    if (f != null && f.workAccounts.isEmpty() && f.supplierAccounts.isEmpty() && f.expenseAccount == null) { ReportsEmptyScreen(nav); return }
    BlScreen("Reports & analytics", subtitle = f?.ledger?.project?.name, onBack = { nav.popBackStack() },
        actions = { BlIconButton("picture_as_pdf", "Project summary PDF") { nav.navigate(S242PdfReportPreview(ReportKind.PROJECT_SUMMARY.key)) } }) {
        if (f == null) { if (none) NoProject(nav) else BlSkeleton(BlOutline.PAGE); return@BlScreen }
        val s = f.summary
        BlCard(Modifier.fillMaxWidth()) {
            BlOverline("Net construction cost")
            BlText(IndianFormat.rupees(s.totalCost), BlTheme.type.displayLgMobile)
        }
        BlStatStrip(listOf(Triple("Paid", IndianFormat.rupees(s.totalPaid), c.success), Triple("Dues", IndianFormat.rupees(s.grossDues), null),
            Triple("Overpaid", IndianFormat.rupees(s.unverifiedOverpayment), c.warning)))
        BlCard(Modifier.fillMaxWidth()) {
            BlKeyValue("Net Difference (Dues − Overpaid)", IndianFormat.rupees(s.netDifference), emphasis = true)
            BlText("Overpayment on one account is never set against dues on another; it is shown separately until verified.", BlTheme.type.bodySm, color = c.onSurfaceSecondary)
        }
        val codes = f.workAccounts.joinToString(", ") { it.first.code }
        BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = BlSpace.md, vertical = 0.dp), verticalSpacing = 0.dp) {
            BlNavRow("Account-Wise Statement${if (codes.isNotBlank()) " ($codes)" else ""}") { nav.navigate(S235AccountWiseStatement()) }
            BlNavRow("Cost Breakdown by Category") { nav.navigate(S232CostBreakdownByCategory) }
            BlNavRow("Monthly Spend Trend") { nav.navigate(S233MonthlySpendTrend) }
            BlNavRow("Budget vs Actual Variance") { nav.navigate(S234BudgetVsActual) }
            BlNavRow("Attendance & Payroll") { nav.navigate(S236AttendancePayrollReport) }
            BlNavRow(androidx.compose.ui.res.stringResource(R.string.pdf_hub)) { nav.navigate(S300PaymentPdf()) }
            BlNavRow("Material Consumption") { nav.navigate(S237MaterialConsumptionReport) }
            BlNavRow("Overpayment & Discrepancy Audit") { nav.navigate(S238OverpaymentDiscrepancyAudit) }
            BlNavRow("Cost per Sq Ft") { nav.navigate(S239CostPerSqFtAnalytics) }
            BlNavRow("Contractor Settlement") { nav.navigate(S240ContractorSettlement) }
            ReportKind.entries.filter { it.isPlan }.forEach { k -> BlNavRow(k.title) { nav.navigate(S242PdfReportPreview(k.key)) } }
            BlNavRow("Build Custom PDF Report") { nav.navigate(S241CustomReportBuilder) }
            BlNavRow("Export CSV / JSON") { nav.navigate(S243ExportCsvJson) }
        }
    }
}

@Composable
fun ReportsEmptyScreen(nav: NavController) = BlScreen("Reports & analytics", subtitle = "No data", onBack = { nav.popBackStack() }) {
    BlEmptyState("bar_chart", "No financial data yet", "Log work, attendance, or expenses to generate offline reports.")
}

// ---------------------------------------------------------------------------------------------------------------------
// 232–240

@Composable
fun CategoryBreakdownScreen(nav: NavController, vm: ReportsViewModel = hiltViewModel()) {
    val cats by vm.categories.collectAsStateWithLifecycle()
    ReportScreen(nav, ReportKind.COST_BY_CATEGORY, "Category breakdown", { null }, vm = vm) { f, _ ->
        val total = f.summary.totalCost
        BlText("Total ${IndianFormat.rupees(total)}", BlTheme.type.titleMd)
        if (cats.isNotEmpty() && total.isPositive) BlCard(Modifier.fillMaxWidth()) {
            BlShareBars(cats.map { (n, m) ->
                val pct = java.math.BigDecimal(m.paise * 100).divide(java.math.BigDecimal(total.paise), 1, java.math.RoundingMode.HALF_UP)
                Triple(n, "${IndianFormat.rupees(m)} ($pct%)", m.paise.toFloat() / total.paise)
            })
        }
    }
}

@Composable
fun MonthlyTrendScreen(nav: NavController, vm: ReportsViewModel = hiltViewModel()) {
    ReportScreen(nav, ReportKind.MONTHLY_SPEND, "Monthly spend trend", { null }, vm = vm) { f, range ->
        val months = vm.monthly(f, range).takeLast(6)
        if (months.isNotEmpty()) BlCard(Modifier.fillMaxWidth()) {
            BlBarChart(months.mapIndexed { i, (m, v) -> ChartBar(m.month.name.take(3).lowercase().replaceFirstChar { it.uppercase() }, v.paise, IndianFormat.rupees(v), highlight = i == months.lastIndex) },
                description = "Monthly spend")
            val (m, v) = months.last()
            BlText("${m.month.name.lowercase().replaceFirstChar { it.uppercase() }} ${m.year} Spend", BlTheme.type.bodySm, color = BlTheme.colors.onSurfaceSecondary)
            BlText(IndianFormat.rupees(v), BlTheme.type.headlineSm)
        }
    }
}

@Composable
fun BudgetVsActualReportScreen(nav: NavController, vm: ReportsViewModel = hiltViewModel()) {
    ReportScreen(nav, ReportKind.BUDGET_VS_ACTUAL, "Budget vs actual", { null }, vm = vm) { f, _ ->
        val s = f.summary
        BlCard(Modifier.fillMaxWidth()) {
            if (s.budget.isPositive) {
                val left = s.budget - s.totalCost
                BlOverline(if (left.isNegative) "Over budget" else "Remaining budget")
                BlText(IndianFormat.rupees(left.abs()), BlTheme.type.displayLgMobile, color = if (left.isNegative) BlTheme.colors.primary else BlTheme.colors.onSurface)
                val pct = java.math.BigDecimal(s.totalCost.paise * 100).divide(java.math.BigDecimal(s.budget.paise), 1, java.math.RoundingMode.HALF_UP)
                BlText("Budget ${IndianFormat.rupees(s.budget)} • Actual ${IndianFormat.rupees(s.totalCost)} ($pct%)", BlTheme.type.monoSm, color = BlTheme.colors.onSurfaceSecondary)
                BlProgressBar((s.totalCost.paise.toFloat() / s.budget.paise).coerceIn(0f, 1f))
            } else BlText("No project budget set. Add one in project settings to see the variance.", BlTheme.type.bodyMd)
        }
    }
}

@Composable
fun AccountStatementReportScreen(nav: NavController, accountId: Long, vm: ReportsViewModel = hiltViewModel()) =
    ReportScreen(nav, ReportKind.ACCOUNT_STATEMENT, "Account statement", { r -> r?.subtitle?.substringBefore(" ·") }, accountId, vm) { f, _ ->
        if (accountId == 0L) f.workAccounts.forEach { (a, sum) ->
            BlCard(Modifier.fillMaxWidth().blClickable { nav.navigate(S235AccountWiseStatement(a.id)) }, verticalSpacing = 2.dp) {
                Row { BlText("Account ${a.code} (${a.name})", BlTheme.type.titleSm, Modifier.weight(1f).padding(end = BlSpace.sm))
                    BlText(when { sum.overpayment.isPositive -> "+${IndianFormat.rupees(sum.overpayment)} Overpaid"; sum.outstanding.isPositive -> "${IndianFormat.rupees(sum.outstanding)} Due"; else -> "Settled" },
                        BlTheme.type.monoSm, color = if (sum.overpayment.isPositive) BlTheme.colors.warning else BlTheme.colors.onSurface) }
                BlText("Work: ${IndianFormat.rupees(sum.totalCost)} • Paid: ${IndianFormat.rupees(sum.totalPaid)}", BlTheme.type.monoSm, color = BlTheme.colors.onSurfaceSecondary)
            }
        }
    }

@Composable
fun PayrollReportScreen(nav: NavController, vm: ReportsViewModel = hiltViewModel()) =
    ReportScreen(nav, ReportKind.ATTENDANCE_PAYROLL, "Attendance & payroll", { null }, vm = vm) { f, range ->
        val days = f.ledger.attendance.filter { range.contains(it.epochDay) }.fold(java.math.BigDecimal.ZERO) { a, x -> a + x.fraction }
        BlText("${IndianFormat.quantity(days, 1)} Total Man-Days", BlTheme.type.titleMd)
    }

@Composable
fun MaterialReportScreen(nav: NavController, vm: ReportsViewModel = hiltViewModel()) = ReportScreen(nav, ReportKind.MATERIAL_CONSUMPTION, "Material consumption", { "On-site usage" }, vm = vm)

@Composable
fun AuditReportScreen(nav: NavController, vm: ReportsViewModel = hiltViewModel()) =
    ReportScreen(nav, ReportKind.OVERPAYMENT_AUDIT, "Audit & discrepancies", { null }, vm = vm) { f, _ ->
        val open = f.ledger.issues.count { it.status == com.buildledger.core.model.ReconciliationStatus.OPEN }
        BlText("$open item${if (open == 1) "" else "s"} flagged", BlTheme.type.titleMd)
    }

@Composable
fun CostPerSqFtScreen(nav: NavController, vm: ReportsViewModel = hiltViewModel()) =
    ReportScreen(nav, ReportKind.COST_PER_SQFT, "Cost per sq ft", { null }, vm = vm) { f, _ ->
        val area = f.ledger.project?.builtUpAreaSqFt
        if (area != null && area.signum() > 0) BlCard(Modifier.fillMaxWidth()) {
            BlOverline("Current tracked rate")
            Row(verticalAlignment = Alignment.Bottom) {
                BlText(IndianFormat.rupees(Money.ofRupees(f.summary.totalCost.toRupees().divide(area, 2, java.math.RoundingMode.HALF_UP))), BlTheme.type.displayLgMobile)
                BlText(" / sq ft", BlTheme.type.bodyMd, color = BlTheme.colors.onSurfaceSecondary)
            }
            BlText("${IndianFormat.rupees(f.summary.totalCost)} ÷ ${IndianFormat.quantity(area)} sq ft", BlTheme.type.monoSm, color = BlTheme.colors.onSurfaceSecondary)
        } else BlInfoNote("Set the project's built-up area to calculate cost per sq ft.", icon = "info")
    }

@Composable
fun SettlementReportScreen(nav: NavController, vm: ReportsViewModel = hiltViewModel()) = ReportScreen(nav, ReportKind.CONTRACTOR_SETTLEMENT, "Settlement statement", { null }, vm = vm)

// ---------------------------------------------------------------------------------------------------------------------
// 241 — Custom report builder, 244 — date range

@Composable
fun CustomReportScreen(nav: NavController) {
    val chosen = rememberSaveable(saver = listSaver(save = { l -> l.map { it.name } }, restore = { l -> l.map(ReportKind::valueOf).toMutableStateList() })) { mutableStateListOf(ReportKind.PROJECT_SUMMARY, ReportKind.ACCOUNT_STATEMENT) }
    var photos by rememberSaveable { mutableStateOf(false) }
    var photoCount by rememberSaveable { mutableStateOf(12) }
    BlScreen("Build PDF report", subtitle = "Offline generator", onBack = { nav.popBackStack() }, bottomBar = {
        BlButton("Generate Offline PDF", Modifier.weight(1f), enabled = chosen.isNotEmpty() || photos) {
            val kinds = ReportKind.entries.filter { it in chosen }.joinToString(",") { it.key }
            nav.navigate(S242PdfReportPreview(CUSTOM_PREFIX + kinds + if (photos) "|photos=$photoCount" else ""))
        }
    }) {
        ReportKind.entries.forEach { k ->
            BlSwitchRow(k.title, k in chosen, { on -> if (on) chosen.add(k) else chosen.remove(k) }, subtitle = k.description)
        }
        BlSwitchRow("Include Site Photos", photos, { photos = it }, subtitle = "Newest first, with caption and date; resized to 150 dpi and correctly rotated")
        if (photos) com.buildledger.core.designsystem.component.BlDropdown(listOf(6, 12, 24, 48, Int.MAX_VALUE), photoCount, { if (it == Int.MAX_VALUE) "All photos" else "Latest $it photos" },
            { photoCount = it }, fieldLabel = "Photos to include")
    }
}

/** 242 key prefix for a custom report: "custom:kind1,kind2". */
const val CUSTOM_PREFIX = "custom:"

@Composable
fun ReportDateRangeScreen(nav: NavController, vm: ReportsViewModel = hiltViewModel()) {
    val prev = nav.previousBackStackEntry?.savedStateHandle
    val cur = decodeRange(prev?.get<String>(REPORT_RANGE))
    var from by rememberSaveable { mutableStateOf(cur.from ?: vm.today.minusMonths(3).withDayOfMonth(1)) }
    var to by rememberSaveable { mutableStateOf(cur.to ?: vm.today) }
    BlScreen("Report date range", subtitle = "Filter statement", onBack = { nav.popBackStack() }, bottomBar = {
        BlButton("All dates", Modifier.weight(1f), style = com.buildledger.core.designsystem.component.BlButtonStyle.SECONDARY) { prev?.set(REPORT_RANGE, ""); nav.popBackStack() }
        BlButton("Apply Range", Modifier.weight(1.4f)) {
            if (from.isAfter(to)) vm.messages.tryEmit("From date must be on or before To date")
            else { prev?.set(REPORT_RANGE, "${from.toEpochDay()}|${to.toEpochDay()}"); nav.popBackStack() }
        }
    }) {
        BlDateField(from, { from = it }, label = "From Date", maxDate = vm.today)
        BlDateField(to, { to = it }, label = "To Date", maxDate = vm.today)
        BlText("Balances (cost, paid, dues) always use every record; the period limits the lines and monthly figures shown.", BlTheme.type.bodySm, color = BlTheme.colors.onSurfaceSecondary)
    }
}

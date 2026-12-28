package com.buildledger.feature.calculators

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
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import androidx.navigation.toRoute
import com.buildledger.core.calculations.CalcOutcome
import com.buildledger.core.calculations.CalculatorCategory
import com.buildledger.core.calculations.CalculatorRegistry
import com.buildledger.core.calculations.InputKind
import com.buildledger.core.common.IoDispatcher
import com.buildledger.core.common.Outcome
import com.buildledger.core.common.TimeSource
import com.buildledger.core.data.files.FileStore
import com.buildledger.core.data.prefs.UserPreferencesRepository
import com.buildledger.core.data.repo.FinanceRepository
import com.buildledger.core.data.repo.ProjectRepository
import com.buildledger.core.data.repo.SiteRepository
import com.buildledger.core.database.entity.MeasurementEntity
import com.buildledger.core.database.entity.MeasurementSectionEntity
import com.buildledger.core.database.entity.RoomEntity
import com.buildledger.core.database.entity.SavedCalculationEntity
import com.buildledger.core.database.entity.WorkAccountEntity
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BlMessages
import com.buildledger.core.designsystem.component.BadgeTone
import com.buildledger.core.designsystem.component.BlActionTile
import com.buildledger.core.designsystem.component.BlAlertBanner
import com.buildledger.core.designsystem.component.BlBadge
import com.buildledger.core.designsystem.component.BlBottomSheet
import com.buildledger.core.designsystem.component.BlButton
import com.buildledger.core.designsystem.component.BlButtonStyle
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlConfirmDialog
import com.buildledger.core.designsystem.component.BlDivider
import com.buildledger.core.designsystem.component.BlDropdown
import com.buildledger.core.designsystem.component.BlEmptyState
import com.buildledger.core.designsystem.component.BlIcon
import com.buildledger.core.designsystem.component.BlIconButton
import com.buildledger.core.designsystem.component.BlKeyValue
import com.buildledger.core.designsystem.component.BlListCard
import com.buildledger.core.designsystem.component.BlListScreen
import com.buildledger.core.designsystem.component.BlNavRow
import com.buildledger.core.designsystem.component.BlOverline
import com.buildledger.core.designsystem.component.BlScreen
import com.buildledger.core.designsystem.component.BlSearchField
import com.buildledger.core.designsystem.component.BlSwitchRow
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.designsystem.component.BlTextField
import com.buildledger.core.designsystem.component.FieldStyle
import com.buildledger.core.designsystem.component.blClickable
import com.buildledger.core.finance.MeasurementMath
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import com.buildledger.core.navigation.S029CreateWorkAccount
import com.buildledger.core.navigation.S106CalculatorsMeasurementHub
import com.buildledger.core.navigation.S107SavedMeasurements
import com.buildledger.core.navigation.S108MeasurementDetail
import com.buildledger.core.navigation.S109CalculationHistory
import com.buildledger.core.navigation.S110UnitSettings
import com.buildledger.core.navigation.S113RoomPlasteringBreakdown
import com.buildledger.core.navigation.S146RatePresetsManager
import com.buildledger.core.navigation.S148EngineeringFormulaReference
import com.buildledger.core.navigation.S149SaveToWorkAccount
import com.buildledger.core.navigation.S150MeasurementDiscrepancyCheck
import com.buildledger.core.navigation.S152SavedMeasurementsEmptyState
import com.buildledger.core.navigation.S154MaterialWastageDefaults
import com.buildledger.core.navigation.S155MeasurementExportSummary
import com.buildledger.core.reporting.ExportFormat
import com.buildledger.core.reporting.Report
import com.buildledger.core.reporting.ReportExporter
import com.buildledger.core.reporting.ReportSection
import com.buildledger.core.ui.CalculatorForm
import com.buildledger.core.ui.inr
import com.buildledger.core.ui.rememberOpen
import com.buildledger.core.ui.shareFile
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.util.UUID
import javax.inject.Inject

// ---------------------------------------------------------------------------------------------------------------------
// Shared data for the tool screens

data class MeasurementView(val m: MeasurementEntity, val sections: List<MeasurementSectionEntity>, val account: WorkAccountEntity?) {
    private val s = sections.map { MeasurementMath.Section(it.length, it.breadth, it.height, it.count, it.isDeduction) }
    val gross: BigDecimal get() = MeasurementMath.gross(s)
    val deductions: BigDecimal get() = MeasurementMath.deductions(s)
    val net: BigDecimal get() = MeasurementMath.total(s)
    /** Claimed quantity differs from the measured one by more than 2% (screen 150 rule). */
    val mismatch: Boolean get() = m.claimedQuantity?.let { !MeasurementMath.discrepancy(it, net).withinTolerance } ?: false
}

data class ToolsState(
    val loaded: Boolean = false,
    val projectId: Long = 0,
    val projectName: String = "",
    val measurements: List<MeasurementView> = emptyList(),
    val calculations: List<SavedCalculationEntity> = emptyList(),
    val accounts: List<WorkAccountEntity> = emptyList(),
    val rooms: List<RoomEntity> = emptyList(),
    val presets: List<RatePreset> = emptyList(),
    val wastage: WastageDefaults = WastageDefaults(),
    val lengthUnit: LengthUnit = LengthUnit.FEET_INCHES,
    val bulkUnit: BulkUnit = BulkUnit.CFT,
)

@HiltViewModel
class CalcToolsViewModel @Inject constructor(
    val handle: SavedStateHandle,
    private val projects: ProjectRepository,
    private val site: SiteRepository,
    val finance: FinanceRepository,
    private val prefs: UserPreferencesRepository,
    private val files: FileStore,
    private val time: TimeSource,
    @IoDispatcher private val io: CoroutineDispatcher,
) : ViewModel() {
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val today get() = time.today()

    @OptIn(ExperimentalCoroutinesApi::class)
    val state = projects.observeActiveProject().flatMapLatest { p ->
        val pid = p?.id ?: 0L
        combine(
            if (pid > 0) site.observeMeasurements(pid) else flowOf(emptyList()),
            if (pid > 0) site.observeProjectSections(pid) else flowOf(emptyList()),
            site.observeCalculations(),
            if (pid > 0) projects.observeAccounts(pid) else flowOf(emptyList()),
            combine(if (pid > 0) projects.observeProjectRooms(pid) else flowOf(emptyList()), prefs.preferences) { r, pr -> r to pr },
        ) { ms, secs, calcs, accounts, (rooms, pr) ->
            ToolsState(true, pid, p?.name.orEmpty(),
                ms.map { m -> MeasurementView(m, secs.filter { it.measurementId == m.id }.sortedBy { it.sortOrder }, accounts.firstOrNull { it.id == m.workAccountId }) },
                calcs.filter { it.projectId == null || it.projectId == pid }, accounts, rooms,
                RatePresets.decode(pr.ratePresetsJson), WastageDefaults.decode(pr.wastageDefaultsJson), LengthUnit.of(pr.lengthUnit), BulkUnit.of(pr.bulkUnit))
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ToolsState())

    fun deleteCalculation(c: SavedCalculationEntity) = viewModelScope.launch { site.deleteCalculation(c); messages.tryEmit("Calculation deleted") }
    fun duplicateCalculation(c: SavedCalculationEntity) = viewModelScope.launch {
        site.saveCalculation(c.copy(id = 0, workAccountId = null, title = if (c.title.endsWith("(copy)")) c.title else "${c.title} (copy)", createdAt = 0, updatedAt = 0))
        messages.tryEmit("Calculation duplicated")
    }
    fun deleteMeasurement(m: MeasurementEntity, then: () -> Unit) = viewModelScope.launch { site.deleteMeasurement(m); then() }
    fun setVerified(v: MeasurementView, verified: Boolean) = viewModelScope.launch {
        site.saveMeasurement(v.m.copy(verified = verified), v.sections).let { if (it is Outcome.Invalid) messages.tryEmit(it.errors.values.first()) }
    }
    fun setLengthUnit(u: LengthUnit) = viewModelScope.launch { prefs.setLengthUnit(u.key) }
    fun setBulkUnit(u: BulkUnit) = viewModelScope.launch { prefs.setBulkUnit(u.key) }
    fun savePresets(list: List<RatePreset>) = viewModelScope.launch { prefs.setRatePresets(RatePresets.encode(list)) }
    fun saveWastage(w: WastageDefaults) = viewModelScope.launch { prefs.setWastageDefaults(WastageDefaults.encode(w)); messages.tryEmit("Defaults saved") }

    /** 149: creates the verified measurement for the account (no expense, purchase or payment is created). */
    fun saveToAccount(calcId: Long, account: WorkAccountEntity, roomId: Long?, title: String, note: String, done: (Outcome<Long>) -> Unit) = viewModelScope.launch {
        val c = site.calculation(calcId) ?: return@launch done(Outcome.Failure("Calculation not found"))
        val calc = CalculatorRegistry.byKey(c.calculatorKey) ?: return@launch done(Outcome.Failure("Unknown calculator"))
        val values = CalcInputs.decode(c.inputsJson)
        val result = (calc.calculate(CalcInputs.engineValues(calc, values)) as? CalcOutcome.Success)?.result
            ?: return@launch done(Outcome.Invalid("calc", "This calculation has errors; reopen and fix it first"))
        val pair = measurementFor(calc, result, account.projectId, account.id, roomId, title, note, time.today().toEpochDay())
            ?: return@launch done(Outcome.Invalid("calc", "This result has no quantity to add to a work account"))
        val r = site.saveMeasurement(pair.first, pair.second)
        if (r is Outcome.Success) site.saveCalculation(c.copy(workAccountId = account.id))
        done(r)
    }

    fun exportMeasurement(v: MeasurementView, format: ExportFormat, share: (java.io.File) -> Unit) = viewModelScope.launch {
        val report = measurementReport(v, state.value.projectName, IndianFormat.dateTime(time.nowMillis()))
        runCatching { withContext(io) { ReportExporter.writeFile(report, format, files.cacheDir()) } }
            .onSuccess(share).onFailure { messages.tryEmit("Couldn't create the file: ${it.message}") }
    }
}

/** Printable measurement sheet (155): sections, gross, deductions, net and the account rate as an estimate. */
fun measurementReport(v: MeasurementView, project: String, generatedAt: String): Report {
    val unit = v.m.unit
    val rate = v.account?.unitRatePaise?.takeIf { it > 0 }?.let(::Money)
    return Report(
        title = "Measurement sheet — ${v.m.title}", subtitle = listOfNotNull(project, v.account?.let { "Account ${it.code} (${it.name})" }).joinToString(" — "), generatedAt = generatedAt,
        sections = listOfNotNull(
            ReportSection.Table("Dimension lines", listOf("Line", "L", "B", "H", "Nos", "Qty"),
                v.sections.map { s ->
                    val q = MeasurementMath.quantity(MeasurementMath.Section(s.length, s.breadth, s.height, s.count, s.isDeduction))
                    listOf((if (s.isDeduction) "Less: " else "") + s.label, IndianFormat.quantity(s.length), s.breadth?.let(IndianFormat::quantity) ?: "—",
                        s.height?.let(IndianFormat::quantity) ?: "—", IndianFormat.quantity(s.count), IndianFormat.quantity(q))
                }, numeric = setOf(1, 2, 3, 4, 5)),
            ReportSection.KeyValues("Summary", listOfNotNull(
                "Gross" to "${IndianFormat.quantity(v.gross)} $unit", "Deductions" to "−${IndianFormat.quantity(v.deductions)} $unit",
                "Net measured" to "${IndianFormat.quantity(v.net)} $unit",
                rate?.let { "Amount (@ ${it.inr()}/$unit)" to it.times(v.net).inr() },
                v.m.claimedQuantity?.let { "Contractor's claim" to "${IndianFormat.quantity(it)} $unit" },
                "Status" to if (v.m.verified) "Verified" else "Not verified",
            ), highlight = setOf(2)),
            ReportSection.Paragraph("Note", "Generated offline by BuildLedger from recorded measurements."),
        ),
    )
}

@Composable
private fun ToolsMessages(vm: CalcToolsViewModel, snack: SnackbarHostState) { BlMessages(vm.messages, snack) }

// ---------------------------------------------------------------------------------------------------------------------
// 106 — Calculators & measurement hub (bottom nav: Tools)

private data class HubTile(val icon: String, val title: String, val sub: String, val key: String)

private val HUB_AREA = listOf(HubTile("layers", "Wall Plastering", "Area, mortar & cost", "wall_plaster"), HubTile("roofing", "Ceiling & POP", "Punning & gypsum", "ceiling_pop"),
    HubTile("format_paint", "Paint & Putty", "Primer & emulsion", "paint_putty"), HubTile("grid_on", "Tiles & Flooring", "Boxes, skirting, adhesive", "tiles"))
private val HUB_STRUCTURE = listOf(HubTile("wall_art", "Brickwork", "9\" / 4.5\" & mortar", "brickwork"), HubTile("view_module", "AAC Blocks", "Blocks & adhesive", "aac_block"),
    HubTile("foundation", "RCC Concrete", "M15/M20/M25 mix", "concrete_slab"), HubTile("straighten", "Steel & BBS", "D²/162 weight & rings", "steel_bbs"))

/** 106 — Hub. The top card shows the most recent measurement or saved calculation; stats are live counts. */
@Composable
fun CalculatorsHubScreen(nav: NavController, vm: CalcToolsViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val c = BlTheme.colors
    var labourKey by rememberSaveable { mutableStateOf<String?>(null) }
    var labourId by rememberSaveable { mutableStateOf(0L) }
    var labourPrefill by rememberSaveable { mutableStateOf<String?>(null) }
    // Labour calculators live in this hub; other screens ask for them through the hub entry (CalcKeys.OPEN_CALCULATION).
    // CalcNav writes the request to this screen's back-stack entry (not the ViewModel's own saved state).
    val entryHandle = (androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner.current as? androidx.navigation.NavBackStackEntry)?.savedStateHandle ?: vm.handle
    val open by entryHandle.getStateFlow<String?>(CalcKeys.OPEN_CALCULATION, null).collectAsStateWithLifecycle()
    // "key|id|prefill JSON" (the JSON may itself contain "|", so split at most twice).
    LaunchedEffect(open) {
        open?.split("|", limit = 3)?.let { labourKey = it[0]; labourId = it.getOrNull(1)?.toLongOrNull() ?: 0L; labourPrefill = it.getOrNull(2)?.takeIf { p -> p.isNotBlank() } }
        if (open != null) entryHandle[CalcKeys.OPEN_CALCULATION] = null
    }
    BlScreen("Calculators", subtitle = "Offline tools", actions = {
        BlIconButton("history", "Calculation history") { nav.navigate(S109CalculationHistory) }
        BlIconButton("tune", "Measurement units") { nav.navigate(S110UnitSettings) }
    }) {
        val latestMeasurement = s.measurements.maxByOrNull { it.m.updatedAt }
        val latestCalc = s.calculations.maxByOrNull { it.updatedAt }
        if (latestMeasurement != null && (latestCalc == null || latestMeasurement.m.updatedAt >= latestCalc.updatedAt)) {
            val v = latestMeasurement
            BlCard(Modifier.fillMaxWidth(), onClick = { nav.navigate(S108MeasurementDetail(v.m.id)) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BlOverline("Active site measurement${v.account?.let { " • Account ${it.code}" } ?: ""}", Modifier.weight(1f).padding(end = BlSpace.sm))
                    BlBadge(if (v.m.verified) "SAVED" else "UNVERIFIED", tone = if (v.m.verified) BadgeTone.NEUTRAL else BadgeTone.WARNING)
                }
                Row(verticalAlignment = Alignment.Bottom) {
                    BlText(IndianFormat.quantity(v.net), BlTheme.type.displayLgMobile); Spacer(Modifier.width(BlSpace.sm))
                    BlText(v.m.unit, BlTheme.type.bodyMd, color = c.onSurfaceSecondary, modifier = Modifier.weight(1f))
                    v.account?.unitRatePaise?.takeIf { it > 0 }?.let { BlText(Money(it).times(v.net).inr(), BlTheme.type.monoMd) }
                }
                BlText(listOfNotNull(v.m.title, v.account?.unitRatePaise?.takeIf { it > 0 }?.let { "@ ${Money(it).inr()}/${v.m.unit}" }).joinToString(" "), BlTheme.type.bodySm, color = c.onSurfaceSecondary)
            }
        } else if (latestCalc != null) {
            BlCard(Modifier.fillMaxWidth(), onClick = { CalcNav.open(nav, latestCalc.calculatorKey, latestCalc.id) }) {
                Row(verticalAlignment = Alignment.CenterVertically) { BlOverline("Last saved calculation", Modifier.weight(1f).padding(end = BlSpace.sm)); BlBadge("SAVED") }
                BlText(latestCalc.primaryResult.ifBlank { latestCalc.title }, BlTheme.type.displayMdMobile)
                BlText(latestCalc.title, BlTheme.type.bodySm, color = c.onSurfaceSecondary)
            }
        } else BlCard(Modifier.fillMaxWidth()) {
            BlOverline("Site measurements")
            BlText("No measurements yet. Calculate below, then save the result to a work account.", BlTheme.type.bodySm, color = c.onSurfaceSecondary)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
            StatTile("bookmark", s.calculations.size + s.measurements.size, "Saved", Modifier.weight(1f)) { nav.navigate(if (s.measurements.isEmpty()) S109CalculationHistory else S107SavedMeasurements) }
            StatTile("difference", s.measurements.count { it.mismatch }, "Mismatch", Modifier.weight(1f)) { nav.navigate(S107SavedMeasurements) }
            StatTile("currency_rupee", s.presets.size, "Rates", Modifier.weight(1f)) { nav.navigate(S146RatePresetsManager) }
        }
        HubGroup("Area & Plastering", HUB_AREA, nav)
        HubGroup("Structure, Masonry & Steel", HUB_STRUCTURE, nav)
        BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = BlSpace.md, vertical = 0.dp), verticalSpacing = 0.dp) {
            BlNavRow("Excavation & Earthwork Volume") { CalcNav.open(nav, "excavation") }; BlDivider()
            BlNavRow("Woodwork & Timber CFT") { CalcNav.open(nav, "woodwork_cft") }; BlDivider()
            BlNavRow("Plumbing & Electrical Estimators") { CalcNav.open(nav, "plumbing_pipe") }; BlDivider()
            BlNavRow("Area, Volume & Length Converters") { CalcNav.open(nav, "area_converter") }; BlDivider()
            BlNavRow("Labour wages") { labourKey = "labour_wage"; labourId = 0 }; BlDivider()
            BlNavRow("Equipment rental & transport") { labourKey = "equipment_rental"; labourId = 0 }; BlDivider()
            BlNavRow("Saved measurements") { nav.navigate(if (s.measurements.isEmpty()) S152SavedMeasurementsEmptyState else S107SavedMeasurements) }; BlDivider()
            BlNavRow("IS-1200 & Engineering Formulas") { nav.navigate(S148EngineeringFormulaReference) }
        }
    }
    labourKey?.let { key ->
        BlBottomSheet(CalculatorRegistry.byKey(key)?.title ?: "Calculator", onDismiss = { labourKey = null }) {
            Column(Modifier.padding(horizontal = BlSpace.page), verticalArrangement = Arrangement.spacedBy(BlSpace.lg)) {
                val cvm = hiltViewModel<CalculatorViewModel, CalculatorViewModel.Factory>(key = "calc:$key:$labourId", creationCallback = { it.create(key, labourId) })
                val cs by cvm.collectState()
                LaunchedEffect(cvm, labourPrefill) { labourPrefill?.let { cvm.deliver(CalcKeys.PREFILL, it); labourPrefill = null } }
                val ui = rememberCalcUi(cvm, null)
                CalculatorBody(nav, cvm, cs, ui, inSheet = true, onNavigateAway = { labourKey = null })
                CalcSheets(nav, cvm, cs, ui, onDeleted = { labourKey = null })
            }
        }
    }
}

@Composable
private fun StatTile(icon: String, count: Int, label: String, modifier: Modifier, onClick: () -> Unit) {
    BlCard(modifier, onClick = onClick, padding = PaddingValues(BlSpace.md), verticalSpacing = 4.dp) {
        BlIcon(icon, size = 20.dp)
        BlText(count.toString(), BlTheme.type.displayMdMobile)
        BlText(label, BlTheme.type.labelMd, color = BlTheme.colors.onSurfaceSecondary)
    }
}

@Composable
private fun HubGroup(title: String, tiles: List<HubTile>, nav: NavController) {
    BlText(title, BlTheme.type.titleSm, color = BlTheme.colors.onSurfaceSecondary)
    tiles.chunked(com.buildledger.core.designsystem.component.BlWindow.columns(2, 128.dp)).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
            row.forEach { t ->
                BlCard(Modifier.weight(1f), onClick = {
                    if (t.key == "tiles") nav.navigate(com.buildledger.core.navigation.S156TilesFlooringHub) else CalcNav.open(nav, t.key)
                }, padding = PaddingValues(BlSpace.md), verticalSpacing = 4.dp) {
                    BlIcon(t.icon, size = 20.dp)
                    Spacer(Modifier.width(BlSpace.sm))
                    BlText(t.title, BlTheme.type.titleSm)
                    BlText(t.sub, BlTheme.type.bodySm, color = BlTheme.colors.onSurfaceSecondary)
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// 107 — Saved measurements / 152 — empty state

@Composable
fun SavedMeasurementsScreen(nav: NavController, vm: CalcToolsViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val c = BlTheme.colors
    BlListScreen("Saved measurements", loading = !s.loaded, subtitle = "${s.measurements.size} record${if (s.measurements.size == 1) "" else "s"} • ${s.projectName}", onBack = { nav.popBackStack() },
        actions = { BlIconButton("add", "New measurement", primary = true) { CalcNav.open(nav, "dimension_sheet") } }) {
        if (s.loaded && s.measurements.isEmpty()) item { MeasurementsEmpty(nav) }
        items(s.measurements, key = { it.m.id }) { v ->
            BlCard(Modifier.fillMaxWidth(), onClick = { nav.navigate(S108MeasurementDetail(v.m.id)) }, padding = PaddingValues(BlSpace.md)) {
                Row(verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f).padding(end = BlSpace.sm)) {
                        BlText(v.m.title, BlTheme.type.titleMd)
                        BlText(listOfNotNull(v.account?.let { "Account ${it.code}" }, "${v.sections.size} line${if (v.sections.size == 1) "" else "s"}", IndianFormat.date(v.m.epochDay)).joinToString(" • "),
                            BlTheme.type.monoSm, color = c.onSurfaceSecondary)
                        if (v.mismatch) BlBadge("Claim mismatch", tone = BadgeTone.WARNING) else if (!v.m.verified) BlBadge("Not verified", tone = BadgeTone.WARNING)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        BlText("${IndianFormat.quantity(v.net)} ${v.m.unit}", BlTheme.type.monoMd)
                        v.account?.unitRatePaise?.takeIf { it > 0 }?.let { BlText(Money(it).times(v.net).inr(), BlTheme.type.monoSm, color = c.onSurfaceSecondary) }
                    }
                }
            }
        }
    }
}

@Composable
private fun MeasurementsEmpty(nav: NavController) = BlEmptyState("straighten", "No saved measurements",
    "Measure walls, slabs or rooms with a calculator, then save the result to a work account. Measurements drive area and volume based billing.",
    primaryAction = "Open calculators", onPrimary = { nav.navigate(S106CalculatorsMeasurementHub) { launchSingleTop = true } },
    secondaryAction = "Quick dimension sheet", onSecondary = { CalcNav.open(nav, "dimension_sheet") })

/** 152 — Saved measurements empty state. */
@Composable
fun MeasurementsEmptyScreen(nav: NavController) = BlScreen("Saved measurements", onBack = { nav.popBackStack() }) { MeasurementsEmpty(nav) }

// ---------------------------------------------------------------------------------------------------------------------
// 108 — Measurement detail

@Composable
fun MeasurementDetailScreen(nav: NavController, measurementId: Long, vm: CalcToolsViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }; ToolsMessages(vm, snack)
    var confirmDelete by remember { mutableStateOf(false) }
    val v = s.measurements.firstOrNull { it.m.id == measurementId }
    val finance by vm.finance.observeFinance(s.projectId).collectAsStateWithLifecycle(null)
    val c = BlTheme.colors
    BlScreen("Measurement detail", loading = !s.loaded, subtitle = v?.account?.let { "Account ${it.code} • ${it.name}" } ?: v?.m?.title, onBack = { nav.popBackStack() }, snackbar = snack,
        actions = { if (v != null) BlIconButton("description", "Measurement sheet") { nav.navigate(S155MeasurementExportSummary(measurementId)) } }) {
        if (v == null) { if (s.loaded) BlEmptyState("straighten", "Measurement not found", "It may have been deleted."); return@BlScreen }
        BlCard(Modifier.fillMaxWidth()) {
            BlOverline("Net measured ${if (v.m.unit.contains("sq")) "area" else "quantity"}")
            Row(verticalAlignment = Alignment.Bottom) { BlText(IndianFormat.quantity(v.net), BlTheme.type.displayLgMobile); Spacer(Modifier.width(BlSpace.sm)); BlText(v.m.unit, BlTheme.type.bodyMd, color = c.onSurfaceSecondary) }
            BlText("Gross ${IndianFormat.quantity(v.gross)} ${v.m.unit}${if (v.deductions.signum() > 0) " − Openings ${IndianFormat.quantity(v.deductions)} ${v.m.unit}" else ""}", BlTheme.type.monoSm, color = c.onSurfaceSecondary)
        }
        v.account?.let { a ->
            val sum = finance?.account(a.id)
            BlCard(Modifier.fillMaxWidth()) {
                if (a.unitRatePaise > 0) {
                    BlKeyValue("Rate per ${v.m.unit}", Money(a.unitRatePaise).inr())
                    BlKeyValue("Measured labour cost", Money(a.unitRatePaise).times(v.net).inr())
                }
                sum?.let {
                    if (it.extras.isPositive) BlKeyValue("Approved extra work", it.extras.inr())
                    BlKeyValue("Account ${a.code} total", it.totalCost.inr(), emphasis = true)
                }
                BlText("Only verified measurements count towards the account's cost.", BlTheme.type.bodySm, color = c.onSurfaceSecondary)
            }
        }
        BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(BlSpace.md)) {
            BlText("Dimension lines", BlTheme.type.titleSm)
            v.sections.forEach { sec ->
                val q = MeasurementMath.quantity(MeasurementMath.Section(sec.length, sec.breadth, sec.height, sec.count, sec.isDeduction))
                BlKeyValue((if (sec.isDeduction) "Less: " else "") + sec.label + " · " + listOfNotNull(IndianFormat.quantity(sec.length), sec.breadth?.let(IndianFormat::quantity), sec.height?.let(IndianFormat::quantity)).joinToString(" × ") +
                    if (sec.count.compareTo(BigDecimal.ONE) != 0) " × ${IndianFormat.quantity(sec.count)}" else "", IndianFormat.quantity(q))
            }
        }
        BlSwitchRow("Verified on site", v.m.verified, { vm.setVerified(v, it) }, subtitle = "Unverified measurements are kept but not billed")
        Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
            // 113: room-wise split of this measurement's work account.
            BlButton("Room Breakdown", Modifier.weight(1f), style = BlButtonStyle.SECONDARY) {
                CalcNav.navigateWithPrefill(nav, S113RoomPlasteringBreakdown(), v.account?.let { mapOf(BREAKDOWN_ACCOUNT to it.id.toString()) } ?: emptyMap())
            }
            BlButton("Check Bill Diff", Modifier.weight(1f), style = BlButtonStyle.SECONDARY) {
                CalcNav.open(nav, "discrepancy_check", prefill = discrepancyPrefill(v))
            }
        }
        BlButton("Delete measurement", Modifier.fillMaxWidth(), style = BlButtonStyle.OUTLINED, icon = "delete") { confirmDelete = true }
    }
    if (confirmDelete && v != null) BlConfirmDialog("Delete this measurement?", "The account's measured quantity drops by ${IndianFormat.quantity(v.net)} ${v.m.unit}. The deletion is kept in history.", "Delete",
        onConfirm = { confirmDelete = false; vm.deleteMeasurement(v.m) { nav.popBackStack() } }, onDismiss = { confirmDelete = false })
}

/** Values handed from 108 to 150: measured and claimed quantities, the unit (when 150 offers it) and the account rate. */
internal fun discrepancyPrefill(v: MeasurementView): Map<String, String> = buildMap {
    put("measured", v.net.plain(2))
    v.m.claimedQuantity?.let { put("claimed", it.plain(2)) }
    val unitField = CalculatorRegistry.byKey("discrepancy_check")?.inputs?.firstOrNull { it.key == "unit" }
    unitField?.options?.firstOrNull { RatePresets.norm(it.key) == RatePresets.norm(v.m.unit) }?.let { put("unit", it.key) }
    v.account?.unitRatePaise?.takeIf { it > 0 }?.let { put("rate", Money(it).toRupees().plain(2)) }
}

// ---------------------------------------------------------------------------------------------------------------------
// 109 — Calculation history

@Composable
fun CalculationHistoryScreen(nav: NavController, vm: CalcToolsViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }; ToolsMessages(vm, snack)
    var toDelete by remember { mutableStateOf<SavedCalculationEntity?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    val c = BlTheme.colors
    val list = s.calculations.filter { query.isBlank() || it.title.contains(query, true) || it.resultSummary.contains(query, true) }
    BlListScreen("Calculation history", loading = !s.loaded, subtitle = "Recent offline runs", onBack = { nav.popBackStack() }, snackbar = snack,
        header = { BlSearchField(query, { query = it }, Modifier.padding(horizontal = BlSpace.page), placeholder = "Search saved calculations") }) {
        if (s.loaded && list.isEmpty()) item {
            BlEmptyState("history", if (query.isBlank()) "No saved calculations" else "No matches", "Saved calculations appear here so you can reopen, duplicate or delete them.",
                primaryAction = "Open calculators", onPrimary = { nav.navigate(S106CalculatorsMeasurementHub) { launchSingleTop = true } })
        }
        items(list, key = { it.id }) { calc ->
            BlCard(Modifier.fillMaxWidth(), onClick = { CalcNav.open(nav, calc.calculatorKey, calc.id) }, padding = PaddingValues(BlSpace.md)) {
                Row(verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f).padding(end = BlSpace.sm)) {
                        BlText(calc.title, BlTheme.type.titleMd)
                        BlText("${IndianFormat.dateTime(calc.updatedAt)}${CalculatorRegistry.byKey(calc.calculatorKey)?.let { " • ${it.title}" } ?: ""}", BlTheme.type.monoSm, color = c.onSurfaceSecondary)
                        if (calc.workAccountId != null) BlBadge("Saved to work account", tone = BadgeTone.SUCCESS)
                    }
                    BlText(calc.primaryResult, BlTheme.type.monoMd)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
                    BlButton("Duplicate", Modifier.weight(1f), style = BlButtonStyle.SECONDARY, height = 40.dp) { vm.duplicateCalculation(calc) }
                    BlButton("Delete", Modifier.weight(1f), style = BlButtonStyle.OUTLINED, height = 40.dp) { toDelete = calc }
                }
            }
        }
    }
    toDelete?.let { d -> BlConfirmDialog("Delete “${d.title}”?", "It is removed from history. Measurements already saved to a work account stay.", "Delete",
        onConfirm = { toDelete = null; vm.deleteCalculation(d) }, onDismiss = { toDelete = null }) }
}

// ---------------------------------------------------------------------------------------------------------------------
// 110 — Unit settings, 154 — wastage defaults, 146 — rate presets

@Composable
fun UnitSettingsScreen(nav: NavController, vm: CalcToolsViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    BlScreen("Measurement units", subtitle = "Defaults & standards", onBack = { nav.popBackStack() }) {
        BlDropdown(LengthUnit.entries, s.lengthUnit, { it.label }, vm::setLengthUnit, fieldLabel = "Primary length input")
        BlDropdown(BulkUnit.entries, s.bulkUnit, { it.label }, vm::setBulkUnit, fieldLabel = "Bulk sand / aggregate unit")
        BlTextField("50 kg (1.226 CFT)", {}, label = "Standard cement bag", enabled = false, style = FieldStyle.MONO)
        BlText("Calculators always compute in feet internally; metric inputs are converted exactly (1 ft = 0.3048 m).", BlTheme.type.bodySm, color = BlTheme.colors.onSurfaceSecondary)
        BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = BlSpace.md, vertical = 0.dp), verticalSpacing = 0.dp) {
            BlNavRow("Wastage % & mix ratio defaults") { nav.navigate(S154MaterialWastageDefaults) }; BlDivider()
            BlNavRow("Rate presets") { nav.navigate(S146RatePresetsManager) }
        }
    }
}

@Composable
fun WastageDefaultsScreen(nav: NavController, vm: CalcToolsViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }; ToolsMessages(vm, snack)
    // Only what was typed is kept; the rest is what is stored.
    var typed by rememberSaveable { mutableStateOf(mapOf<String, String>()) }; val draft = WastageKind.entries.fold(s.wastage) { w, k -> typed[k.name]?.let { w.with(k, it) } ?: w }
    var error by remember { mutableStateOf<String?>(null) }
    BlScreen("Wastage & mix defaults", subtitle = "Offline presets", onBack = { nav.popBackStack() }, snackbar = snack, bottomBar = {
        BlButton("Save defaults", Modifier.fillMaxWidth()) {
            error = WastageKind.entries.firstOrNull { k -> (CalcInputs.parseDecimal(draft.get(k)) ?: BigDecimal(-1)).let { it < BigDecimal.ZERO || it > BigDecimal(30) } }?.let { "${it.label} must be between 0% and 30%" }
            if (error == null) vm.saveWastage(draft)
        }
    }) {
        WastageKind.entries.forEach { k ->
            BlTextField(draft.get(k), { typed = typed + (k.name to it) }, label = k.label, suffix = "%", style = FieldStyle.MONO, keyboardType = KeyboardType.Decimal)
        }
        error?.let { BlText(it, BlTheme.type.bodySm, color = BlTheme.colors.error) }
        BlText("These prefill wastage inputs in the calculators. You can still change them per calculation.", BlTheme.type.bodySm, color = BlTheme.colors.onSurfaceSecondary)
    }
}

@Composable
fun RatePresetsScreen(nav: NavController, vm: CalcToolsViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }; val editing = editingId?.let { id -> s.presets.firstOrNull { it.id == id } ?: RatePreset(id, "", "", "sq ft", 0) }.takeIf { s.loaded }
    var toDelete by remember { mutableStateOf<RatePreset?>(null) }
    BlListScreen("Rate presets", loading = !s.loaded, subtitle = "Local contractor & material rates", onBack = { nav.popBackStack() },
        actions = { BlIconButton("add", "Add rate preset", primary = true) { editingId = UUID.randomUUID().toString() } }) {
        if (s.loaded && s.presets.isEmpty()) item {
            BlEmptyState("currency_rupee", "No rate presets", "Save the rates you use often (labour per sq ft, cement per bag). Calculators offer them as one-tap fills.",
                primaryAction = "Add rate preset", onPrimary = { editingId = UUID.randomUUID().toString() })
        }
        items(s.presets, key = { it.id }) { p ->
            BlListCard(p.name, subtitle = p.note.ifBlank { null }, trailing = "${Money(p.ratePaise).inr()} / ${p.unit}", onClick = { editingId = p.id })
        }
    }
    editing?.let { p ->
        var name by rememberSaveable(p.id) { mutableStateOf(p.name) }
        var note by rememberSaveable(p.id) { mutableStateOf(p.note) }
        var unit by rememberSaveable(p.id) { mutableStateOf(p.unit) }
        var rate by rememberSaveable(p.id) { mutableStateOf(if (p.ratePaise > 0) RatePresets.rateText(p) else "") }
        var boundCalc by rememberSaveable(p.id) { mutableStateOf(p.calculatorKey) }
        var boundField by rememberSaveable(p.id) { mutableStateOf(p.fieldKey) }
        var err by remember(p.id) { mutableStateOf<String?>(null) }
        BlBottomSheet(if (p.name.isBlank()) "Add rate preset" else "Edit rate preset", onDismiss = { editingId = null }) {
            Column(Modifier.padding(horizontal = BlSpace.page), verticalArrangement = Arrangement.spacedBy(BlSpace.md)) {
                BlTextField(name, { name = it }, label = "Name", required = true, placeholder = "e.g. Wall plastering labour")
                BlTextField(note, { note = it }, label = "Note", placeholder = "e.g. Account D standard")
                Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
                    BlTextField(rate, { rate = it }, Modifier.weight(1f), label = "Rate (₹)", required = true, style = FieldStyle.MONO, keyboardType = KeyboardType.Decimal)
                    BlDropdown(listOf("sq ft", "cu ft", "running ft", "bag", "kg", "brick", "box", "L", "day", "hour", "trip", "piece", "point"), unit, { it }, { unit = it }, Modifier.weight(1f), fieldLabel = "Per")
                }
                // Optional binding: the preset prefills this money field on new calculations.
                val bindable = remember { CalculatorRegistry.all.filter { calc -> calc.inputs.any { it.kind == InputKind.MONEY } } }
                val moneyFields = bindable.firstOrNull { it.key == boundCalc }?.inputs?.filter { it.kind == InputKind.MONEY }.orEmpty()
                BlDropdown(listOf("") + bindable.map { it.key }, boundCalc, { k -> if (k.isBlank()) "Not bound" else CalculatorRegistry.byKey(k)?.title ?: k },
                    { k -> boundCalc = k; boundField = CalculatorRegistry.byKey(k)?.inputs?.firstOrNull { it.kind == InputKind.MONEY }?.key.orEmpty() },
                    fieldLabel = "Use for calculator", placeholder = "Not bound")
                if (boundCalc.isNotBlank()) BlDropdown(moneyFields.map { it.key }, boundField.takeIf { it.isNotBlank() }, { k -> moneyFields.firstOrNull { it.key == k }?.let { "${it.label} (${it.unit})" } ?: k },
                    { boundField = it }, fieldLabel = "Field", placeholder = "Choose field")
                err?.let { BlText(it, BlTheme.type.bodySm, color = BlTheme.colors.error) }
                Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
                    if (s.presets.any { it.id == p.id }) BlButton("Delete", Modifier.weight(1f), style = BlButtonStyle.OUTLINED) { toDelete = p; editingId = null }
                    BlButton("Save", Modifier.weight(1f)) {
                        val m = Money.parse(rate)
                        err = when { name.isBlank() -> "Enter a name"; m == null || !m.isPositive -> "Enter a rate greater than ₹0"; boundCalc.isNotBlank() && boundField.isBlank() -> "Choose the calculator field"; else -> null }
                        if (err == null) {
                            vm.savePresets(s.presets.filterNot { it.id == p.id } + p.copy(name = name.trim(), note = note.trim(), unit = unit, ratePaise = m!!.paise,
                                calculatorKey = boundCalc, fieldKey = if (boundCalc.isBlank()) "" else boundField))
                            editingId = null
                        }
                    }
                }
            }
        }
    }
    toDelete?.let { d -> BlConfirmDialog("Delete “${d.name}”?", "Calculations that already used this rate keep their values.", "Delete",
        onConfirm = { vm.savePresets(s.presets.filterNot { it.id == d.id }); toDelete = null }, onDismiss = { toDelete = null }) }
}

// ---------------------------------------------------------------------------------------------------------------------
// 148 — Formula reference

@Composable
fun FormulaReferenceScreen(nav: NavController) {
    var query by rememberSaveable { mutableStateOf("") }
    val c = BlTheme.colors
    val groups = CalculatorCategory.entries.map { cat -> cat to CalculatorRegistry.byCategory(cat).filter { query.isBlank() || it.title.contains(query, true) || it.formula.contains(query, true) } }
        .filter { it.second.isNotEmpty() }
    BlListScreen("Formula reference", subtitle = "Offline IS-1200 & site rules", onBack = { nav.popBackStack() },
        header = { BlSearchField(query, { query = it }, Modifier.padding(horizontal = BlSpace.page), placeholder = "Search formulas") }) {
        item {
            BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(BlSpace.md)) {
                BlText("Steel bar unit weight", BlTheme.type.titleMd); BlText("W (kg/m) = D² / 162.2", BlTheme.type.monoMd); BlText("D is the bar diameter in mm.", BlTheme.type.bodySm, color = c.onSurfaceSecondary)
                BlDivider()
                BlText("Dry concrete volume", BlTheme.type.titleMd); BlText("V_dry = V_wet × 1.54", BlTheme.type.monoMd); BlText("Accounts for voids between coarse aggregate and sand. 1 cement bag (50 kg) = 1.226 CFT.", BlTheme.type.bodySm, color = c.onSurfaceSecondary)
            }
        }
        groups.forEach { (cat, calcs) ->
            item(key = "h${cat.name}") { BlOverline(cat.label, Modifier.padding(top = BlSpace.sm)) }
            items(calcs, key = { it.key }) { calc ->
                BlCard(Modifier.fillMaxWidth(), onClick = { CalcNav.open(nav, calc) }, padding = PaddingValues(BlSpace.md), verticalSpacing = 4.dp) {
                    BlText(calc.title, BlTheme.type.titleMd)
                    BlText(calc.formula, BlTheme.type.monoSm)
                    BlText(calc.description, BlTheme.type.bodySm, color = c.onSurfaceSecondary, maxLines = 3)
                }
            }
        }
        item { BlText("Quantity estimates for planning and billing checks — not structural design approvals.", BlTheme.type.bodySm, color = c.onSurfaceMuted) }
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// 149 — Save to work account

@Composable
fun SaveToWorkAccountScreen(nav: NavController, calculationId: Long, vm: CalcToolsViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val calc = s.calculations.firstOrNull { it.id == calculationId }
    val calculator = calc?.let { CalculatorRegistry.byKey(it.calculatorKey) }
    val result = remember(calc?.inputsJson) { calculator?.let { (it.calculate(CalcInputs.engineValues(it, CalcInputs.decode(calc.inputsJson))) as? CalcOutcome.Success)?.result } }
    var account by rememberOpen(s.accounts) { it.id }
    var room by rememberOpen(s.rooms) { it.id }
    var title by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var confirmAgain by remember { mutableStateOf(false) }
    var loaded by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(calc?.id) { if (calc == null || loaded) return@LaunchedEffect; loaded = true   // what was changed on this screen meanwhile stays
        title = calc.title; CalcInputs.decode(calc.inputsJson)[CalcInputs.ROOM_ID]?.toLongOrNull()?.let { id -> room = s.rooms.firstOrNull { it.id == id } } }
    val c = BlTheme.colors
    val measuredUnit = result?.quantityUnit ?: calculator?.resultUnit.orEmpty()
    fun save(a: WorkAccountEntity) {
        saving = true
        vm.saveToAccount(calculationId, a, room?.id, title, note) { r ->
            saving = false
            when (r) { is Outcome.Success -> nav.navigate(S108MeasurementDetail(r.value)) { popUpTo<S149SaveToWorkAccount> { inclusive = true } }; is Outcome.Invalid -> error = r.errors.values.first(); is Outcome.Failure -> error = r.message }
        }
    }
    BlScreen("Save to work account", loading = !s.loaded, subtitle = listOfNotNull(result?.let { "${it.primaryValue} ${it.primaryUnit}" }, result?.cost?.inr()).joinToString(" • "), onBack = { nav.popBackStack() }, bottomBar = {
        BlButton(if (saving) "Saving…" else account?.let { "Confirm & Update Account ${it.code}" } ?: "Choose a work account", Modifier.fillMaxWidth(), enabled = account != null && result != null && !saving) {
            val a = account!!
            // Saving the same calculation to the same account again would count its quantity twice: ask first.
            if (calc?.workAccountId == a.id) confirmAgain = true else save(a)
        }
    }) {
        if (calc == null || calculator == null || result == null) { if (s.loaded) BlEmptyState("error", "Calculation unavailable", "Reopen the calculator and save it again."); return@BlScreen }
        BlCard(Modifier.fillMaxWidth()) {
            BlOverline("Measured quantity")
            BlText("${result.primaryValue} ${result.primaryUnit}", BlTheme.type.displayMdMobile)
            account?.takeIf { it.unitRatePaise > 0 }?.let { a -> result.quantity?.let { q -> BlText("Rate: ${Money(a.unitRatePaise).inr()}/${a.unit.ifBlank { measuredUnit }} → ${Money(a.unitRatePaise).times(q).inr()}", BlTheme.type.monoSm, color = c.onSurfaceSecondary) } }
        }
        BlDropdown(s.accounts, account, { "Account ${it.code} — ${it.name} (${it.pricing.label})" }, { account = it; error = null }, fieldLabel = "Target work account", required = true, placeholder = "Choose account")
        BlButton("+ Create New Work Account", Modifier.fillMaxWidth(), style = BlButtonStyle.OUTLINED) { nav.navigate(S029CreateWorkAccount()) }
        account?.let { a -> if (unitMismatch(a.unit, measuredUnit)) BlAlertBanner("Unit differs", "Account ${a.code} is billed per ${a.unit}; this measurement is in $measuredUnit. It will be saved as-is.") }
        if (s.rooms.isNotEmpty()) BlDropdown(listOf<RoomEntity?>(null) + s.rooms, room, { it?.name ?: "No room" }, { room = it }, fieldLabel = "Room (optional)", placeholder = "No room")
        BlTextField(title, { title = it }, label = "Measurement title", required = true)
        BlTextField(note, { note = it }, label = "Measurement note", placeholder = "e.g. Verified tape measurement with mistri")
        error?.let { BlText(it, BlTheme.type.bodySm, color = c.error) }
        BlText("This adds a verified measurement. Area / volume / quantity accounts bill from measurements. No expense, purchase or payment is created.", BlTheme.type.bodySm, color = c.onSurfaceSecondary)
    }
    val again = account
    if (confirmAgain && again != null) {
        // The measurement saved earlier from this calculation (same account and title), for its date.
        val earlier = s.measurements.filter { it.m.workAccountId == again.id && it.m.title == calc?.title }.maxByOrNull { it.m.createdAt }
        BlConfirmDialog("Add again?", "Already added to Account ${again.code}${earlier?.let { " on ${IndianFormat.date(it.m.epochDay)}" } ?: ""}. Adding again creates a second measurement and counts the quantity twice.",
            "Add again", icon = "add", destructive = false,
            onConfirm = { confirmAgain = false; save(again) }, onDismiss = { confirmAgain = false })
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// 151 — Calculator validation state

/** Back-stack key: "calculatorKey|values JSON" of the calculator opening 151. */
const val VALIDATION_SOURCE = "calc.validationSource"

/** 151 — Shows the calculator that opened it in its invalid state; "Fix" returns to it. */
@Composable
fun CalculatorValidationScreen(nav: NavController) {
    val prev = nav.previousBackStackEntry?.savedStateHandle
    // The calculator hands over "key|values" (VALIDATION_SOURCE); opened on its own, the design's example is shown:
    // an opening deduction larger than the wall it is deducted from.
    val source = prev?.get<String>(VALIDATION_SOURCE)
    val key = source?.substringBefore("|") ?: "wall_plaster"
    val calc = CalculatorRegistry.byKey(key) ?: CalculatorRegistry.all.first()
    val values = if (source != null) CalcInputs.decode(source.substringAfter("|")) else mapOf("length" to "10", "height" to "10", "openings" to "150")
    val unit = CalcInputs.lengthUnit(values)
    val outcome = displayOutcome(calc, calc.calculate(CalcInputs.engineValues(calc, values)), unit)
    val errors = (outcome as? CalcOutcome.Invalid)?.errors.orEmpty()
    BlScreen(calc.title, subtitle = "Validation state", onBack = { nav.popBackStack() }, bottomBar = {
        BlButton("Fix & Return", Modifier.fillMaxWidth()) { nav.popBackStack() }
    }) {
        if (source == null) BlText("Example: what an invalid entry looks like.", BlTheme.type.bodySm, color = BlTheme.colors.onSurfaceSecondary)
        if (errors.isEmpty()) BlAlertBanner("No errors", "The calculation is valid now. Go back to continue.", tone = BadgeTone.SUCCESS, icon = "check_circle")
        else BlAlertBanner(errors["_"]?.let { "Invalid measurement" } ?: "Check the highlighted fields", errors["_"] ?: errors.values.joinToString("\n"), tone = BadgeTone.ERROR, icon = "error")
        CalculatorForm(DisplayCalculator(calc, unit), values, { _, _ -> }, outcome)
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// 155 — Measurement export summary

@Composable
fun MeasurementExportScreen(nav: NavController, measurementId: Long, vm: CalcToolsViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snack = remember { SnackbarHostState() }; ToolsMessages(vm, snack)
    // Only the requested measurement: never fall back to another one (that would export the wrong sheet). Opened without
    // an id (0), the most recent measurement is shown and the dropdown switches between them.
    val v = if (measurementId > 0) s.measurements.firstOrNull { it.m.id == measurementId } else s.measurements.firstOrNull()
    val c = BlTheme.colors
    BlScreen("Measurement summary", loading = !s.loaded, subtitle = v?.account?.let { "Account ${it.code} • Printable sheet" } ?: "Printable sheet", onBack = { nav.popBackStack() }, snackbar = snack, bottomBar = {
        if (v != null) {
            BlButton("Share CSV", Modifier.weight(1f), style = BlButtonStyle.SECONDARY) { vm.exportMeasurement(v, ExportFormat.CSV) { shareFile(context, it, ExportFormat.CSV.mime) } }
            BlButton("Share PDF", Modifier.weight(1f)) { vm.exportMeasurement(v, ExportFormat.PDF) { shareFile(context, it, ExportFormat.PDF.mime) } }
        }
    }) {
        if (v == null) {
            if (s.loaded) { if (s.measurements.isEmpty()) MeasurementsEmpty(nav) else BlEmptyState("straighten", "Measurement not found", "It may have been deleted.") }
            return@BlScreen
        }
        BlCard(Modifier.fillMaxWidth()) {
            Row { BlText("BuildLedger Sheet", BlTheme.type.titleMd, Modifier.weight(1f).padding(end = BlSpace.sm)); BlText(IndianFormat.date(vm.today), BlTheme.type.monoSm, color = c.onSurfaceSecondary) }
            BlText("${s.projectName}${v.account?.let { " — Account ${it.code} (${it.name})" } ?: ""}", BlTheme.type.bodySm, color = c.onSurfaceSecondary)
            BlDivider()
            BlKeyValue("Gross measured", "${IndianFormat.quantity(v.gross)} ${v.m.unit}")
            if (v.deductions.signum() > 0) BlKeyValue("Openings deducted", "−${IndianFormat.quantity(v.deductions)} ${v.m.unit}")
            BlKeyValue("Net measured", "${IndianFormat.quantity(v.net)} ${v.m.unit}", emphasis = true)
            v.account?.unitRatePaise?.takeIf { it > 0 }?.let { BlKeyValue("Amount (@ ${Money(it).inr()}/${v.m.unit})", Money(it).times(v.net).inr(), emphasis = true) }
        }
        if (s.measurements.size > 1) BlDropdown(s.measurements, v, { it.m.title }, { nav.navigate(S155MeasurementExportSummary(it.m.id)) { popUpTo<S155MeasurementExportSummary> { inclusive = true } } }, fieldLabel = "Measurement")
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// 112 — Plastering opening deductions

/** Back-stack key: the wall-plastering calculator's current values, handed to 112 when it is opened. */
const val DEDUCTIONS_SOURCE = "calc.deductionsSource"

/**
 * 112 — Openings (doors, windows, ventilators) for the wall-plastering calculator that opened this screen, listed as in the
 * design (label, nos × H × W, area) with the total. Tap a row to edit it; "Apply" returns the total in sq ft to the
 * calculator's "Openings" input and keeps the list with the calculation so it can be edited later.
 */
@Composable
fun PlasteringDeductionsScreen(nav: NavController) {
    val prev = nav.previousBackStackEntry?.savedStateHandle
    val values = remember { CalcInputs.decode(prev?.get<String>(DEDUCTIONS_SOURCE)) }
    val unit = CalcInputs.lengthUnit(values)
    val initial = remember { Openings.decode(values[CalcInputs.OPENINGS]) }
    var list by rememberSaveable(stateSaver = Saver(save = { Openings.encode(it) }, restore = { Openings.decode(it) })) { mutableStateOf(initial) }
    var editing by rememberSaveable { mutableStateOf<Int?>(null) }
    val total = Openings.total(list, unit)
    val c = BlTheme.colors
    fun dimText(v: String) = if (unit == LengthUnit.METRES) "$v m" else v
    BlScreen("Opening deductions", subtitle = "IS-1200 Plaster Rules", onBack = { nav.popBackStack() }, bottomBar = {
        // With no openings listed (and none listed before), Apply would replace a typed openings value with 0.
        BlButton("Apply ${IndianFormat.quantity(total)} sq ft", Modifier.fillMaxWidth(), enabled = list.isNotEmpty() || initial.isNotEmpty()) {
            prev?.set(CalcKeys.PREFILL, CalcInputs.encode(mapOf("openings" to total.plain(2), CalcInputs.OPENINGS to Openings.encode(list))))
            nav.popBackStack()
        }
    }) {
        if (list.isEmpty()) BlEmptyState("door_front", "No openings yet", "Add the doors, windows and ventilators to deduct from the plastered wall area.")
        list.forEachIndexed { i, o ->
            val a = Openings.area(o, unit)
            BlCard(Modifier.fillMaxWidth(), onClick = { editing = i }, padding = PaddingValues(BlSpace.md)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end = BlSpace.sm)) {
                        BlText(o.label.ifBlank { "Opening ${i + 1}" }, BlTheme.type.titleSm)
                        BlText("${o.count.ifBlank { "?" }} nos × ${dimText(o.height.ifBlank { "?" })} × ${dimText(o.width.ifBlank { "?" })}", BlTheme.type.monoSm, color = c.onSurfaceSecondary)
                    }
                    BlText(a?.let { "${IndianFormat.quantity(it)} sq ft" } ?: "Incomplete", BlTheme.type.monoMd, color = if (a == null) c.warning else c.onSurface)
                }
            }
        }
        BlCard(Modifier.fillMaxWidth()) {
            Row { BlText("Total Deducted Area", BlTheme.type.titleMd, Modifier.weight(1f).padding(end = BlSpace.sm)); BlText("${IndianFormat.quantity(total)} sq ft", BlTheme.type.monoMd) }
        }
        BlButton("Add opening", Modifier.fillMaxWidth(), style = BlButtonStyle.SECONDARY, icon = "add") { list = list + Opening("", "", "", ""); editing = list.lastIndex }
        BlText("IS-1200 practice deducts openings over 0.5 m² (about 5.4 sq ft); smaller ones are usually not deducted. Feet-inches like 7'0\" are accepted.",
            BlTheme.type.bodySm, color = c.onSurfaceMuted)
    }
    editing?.let { i ->
        val o = list.getOrNull(i) ?: run { editing = null; return@let }
        var label by rememberSaveable(i) { mutableStateOf(o.label) }; var count by rememberSaveable(i) { mutableStateOf(o.count) }
        var height by rememberSaveable(i) { mutableStateOf(o.height) }; var width by rememberSaveable(i) { mutableStateOf(o.width) }
        val dim = if (unit == LengthUnit.METRES) "m" else "ft"
        BlBottomSheet(if (o.label.isBlank()) "Add opening" else "Edit ${o.label}", onDismiss = { editing = null }) {
            Column(Modifier.padding(horizontal = BlSpace.page), verticalArrangement = Arrangement.spacedBy(BlSpace.md)) {
                BlTextField(label, { label = it }, label = "Opening", placeholder = "e.g. Sliding Windows (W1)")
                Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
                    BlTextField(count, { count = it }, Modifier.weight(1f), label = "Nos", style = FieldStyle.MONO, keyboardType = KeyboardType.Number)
                    BlTextField(height, { height = it }, Modifier.weight(1f), label = "Height", suffix = dim, style = FieldStyle.MONO)
                    BlTextField(width, { width = it }, Modifier.weight(1f), label = "Width", suffix = dim, style = FieldStyle.MONO)
                }
                Openings.area(Opening(label, count, height, width), unit)?.let { BlText("= ${IndianFormat.quantity(it)} sq ft", BlTheme.type.monoSm, color = c.onSurfaceSecondary) }
                Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
                    BlButton("Remove", Modifier.weight(1f), style = BlButtonStyle.OUTLINED) { list = list.filterIndexed { j, _ -> j != i }; editing = null }
                    BlButton("Done", Modifier.weight(1.4f)) { list = list.toMutableList().also { it[i] = Opening(label.trim(), count.trim(), height.trim(), width.trim()) }; editing = null }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// 113 — Room breakdown, 153 — Pick from rooms

/** Prefill key: the work account 113 opens on. */
private const val BREAKDOWN_ACCOUNT = "accountId"

/** Feet as 22'0" (inches rounded to the nearest inch). */
internal fun feetInches(feet: java.math.BigDecimal): String {
    val totalInches = feet.multiply(java.math.BigDecimal(12)).setScale(0, java.math.RoundingMode.HALF_UP).toInt()
    return "${totalInches / 12}'${totalInches % 12}\""
}

/**
 * 113 — Plastered (or other sq ft) area per room from verified measurements of one work account; the total matches the
 * account's measured quantity. Measurements without a room are listed together.
 */
@Composable
fun RoomBreakdownScreen(nav: NavController, vm: CalcToolsViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val areaAccounts = s.measurements.filter { it.m.verified && it.m.unit.replace(" ", "").equals("sqft", true) }.mapNotNull { it.account }.distinctBy { it.id }
    var accountId by rememberSaveable { mutableStateOf(0L) }
    // Opened from 108: start on that measurement's account.
    val entryHandle = (androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner.current as? androidx.navigation.NavBackStackEntry)?.savedStateHandle
    LaunchedEffect(entryHandle) {
        val handed = entryHandle?.get<String>(CalcKeys.PREFILL) ?: return@LaunchedEffect
        CalcInputs.decode(handed)[BREAKDOWN_ACCOUNT]?.toLongOrNull()?.let { accountId = it }
        entryHandle[CalcKeys.PREFILL] = null
    }
    val account = areaAccounts.firstOrNull { it.id == accountId } ?: areaAccounts.firstOrNull()
    val rows = s.measurements.filter { it.m.verified && it.account?.id == account?.id }.groupBy { it.m.roomId }
        .map { (roomId, l) -> Triple(roomId, s.rooms.firstOrNull { it.id == roomId }?.name ?: if (l.size == 1) l.single().m.title else "Not linked to a room", l) }
    val total = rows.fold(java.math.BigDecimal.ZERO) { a, r -> a + r.third.fold(java.math.BigDecimal.ZERO) { b, v -> b + v.net } }
    BlListScreen("Room breakdown", loading = !s.loaded, subtitle = "Total: ${IndianFormat.quantity(total)} sq ft", onBack = { nav.popBackStack() }) {
        if (areaAccounts.size > 1) item {
            BlDropdown(areaAccounts, account, { "Account ${it.code} — ${it.name}" }, { accountId = it.id }, fieldLabel = "Work account")
        }
        if (s.loaded && rows.isEmpty()) item {
            BlEmptyState("square_foot", "No measured rooms yet", "Save a calculator result or a measurement to a work account with its room to see the room-wise split.")
        }
        items(rows, key = { it.first ?: -it.third.first().m.id }) { (_, name, list) ->
            BlListCard(name, subtitle = if (list.size > 1) "${list.size} measurements" else list.single().m.title.takeIf { it != name },
                trailing = "${IndianFormat.quantity(list.fold(java.math.BigDecimal.ZERO) { a, v -> a + v.net })} sq ft",
                onClick = { nav.navigate(S108MeasurementDetail(list.first().m.id)) })
        }
    }
}

/**
 * 153 — Project rooms with their dimensions. Opened from a calculator ("Pick room"), + returns the room to it; opened on
 * its own, + opens the room dimensions calculator for that room.
 */
@Composable
fun RoomPickerScreen(nav: NavController, vm: CalcToolsViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val caller = nav.previousBackStackEntry?.savedStateHandle
    val forCalculator = caller?.get<Boolean>(CalcKeys.ROOM_REQUEST) == true
    val rooms = s.rooms.filter { it.lengthFt != null && it.widthFt != null }
    BlListScreen("Pick from rooms", loading = !s.loaded, subtitle = s.projectName, onBack = { nav.popBackStack() }) {
        if (s.loaded && rooms.isEmpty()) item {
            BlEmptyState("meeting_room", "No rooms with dimensions", "Add rooms with length and width under Projects → building → floor to pick them here.")
        }
        items(rooms, key = { it.id }) { r ->
            val dims = listOfNotNull(r.lengthFt, r.widthFt, r.heightFt).joinToString(" × ") { feetInches(it) }
            BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(start = BlSpace.md, end = BlSpace.xs, top = BlSpace.sm, bottom = BlSpace.sm)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        BlText(r.name, BlTheme.type.titleSm)
                        BlText(dims, BlTheme.type.monoSm, color = BlTheme.colors.onSurfaceSecondary)
                    }
                    BlIconButton("add_circle", "Use ${r.name}") {
                        val picked = RoomFill.encode(r.id, r.name, r.lengthFt!!, r.widthFt!!, r.heightFt)
                        if (forCalculator) { caller?.set(CalcKeys.ROOM_REQUEST, false); caller?.set(CalcKeys.PICKED_ROOM, picked); nav.popBackStack() }
                        else CalculatorRegistry.byKey("room_dimensions")?.let { calc ->
                            CalcNav.open(nav, calc, prefill = RoomFill.values(calc, r.lengthFt!!, r.widthFt!!, r.heightFt, s.lengthUnit) +
                                mapOf(CalcInputs.ROOM_ID to r.id.toString(), CalcInputs.ROOM_NAME to r.name))
                        }
                    }
                }
            }
        }
    }
}

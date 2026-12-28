package com.buildledger.feature.calculators

import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.navigation.NavBackStackEntry

import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.buildledger.core.calculations.CalcOutcome
import com.buildledger.core.calculations.CalcResult
import com.buildledger.core.calculations.Calculator
import com.buildledger.core.calculations.CalculatorCategory
import com.buildledger.core.calculations.CalculatorRegistry
import com.buildledger.core.common.IoDispatcher
import com.buildledger.core.common.TimeSource
import com.buildledger.core.data.files.FileStore
import com.buildledger.core.data.prefs.UserPreferencesRepository
import com.buildledger.core.data.repo.ProjectRepository
import com.buildledger.core.data.repo.SiteRepository
import com.buildledger.core.database.entity.SavedCalculationEntity
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BadgeTone
import com.buildledger.core.designsystem.component.BlBadge
import com.buildledger.core.designsystem.component.BlBottomSheet
import com.buildledger.core.designsystem.component.BlButton
import com.buildledger.core.designsystem.component.BlButtonStyle
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlChip
import com.buildledger.core.designsystem.component.BlConfirmDialog
import com.buildledger.core.designsystem.component.BlIconButton
import com.buildledger.core.designsystem.component.BlNavRow
import com.buildledger.core.designsystem.component.BlOverline
import com.buildledger.core.designsystem.component.BlScreen
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.designsystem.component.BlTextField
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.navigation.S112PlasteringDeductions
import com.buildledger.core.navigation.S148EngineeringFormulaReference
import com.buildledger.core.navigation.S149SaveToWorkAccount
import com.buildledger.core.navigation.S151CalculatorValidationError
import com.buildledger.core.navigation.S153PickRoomDimensions
import com.buildledger.core.navigation.S172AddTileRoomEntry
import com.buildledger.core.reporting.ExportFormat
import com.buildledger.core.reporting.ReportExporter
import com.buildledger.core.ui.CalculatorForm
import com.buildledger.core.ui.Storing
import com.buildledger.core.ui.inr
import com.buildledger.core.ui.shareFile
import com.buildledger.core.ui.shareText
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Saved-calculation identity of the screen (0 = not saved yet). */
data class SavedRef(val id: Long = 0, val title: String = "", val accountId: Long? = null, val projectId: Long? = null, val createdAt: Long = 0)

data class CalcScreenState(
    val loaded: Boolean = false,
    val calculator: Calculator,
    val display: Calculator,
    val values: Map<String, String> = emptyMap(),
    val outcome: CalcOutcome? = null,
    /** Result as shown: estimated-cost labels, bulk-unit equivalents and 154 allowances. */
    val shown: CalcResult? = null,
    val saved: SavedRef = SavedRef(),
    val projectName: String = "",
    val presets: List<RatePreset> = emptyList(),
) {
    val result: CalcResult? get() = (outcome as? CalcOutcome.Success)?.result
    val formError: String? get() = (outcome as? CalcOutcome.Invalid)?.errors?.get("_")
    val roomName: String? get() = values[CalcInputs.ROOM_NAME]?.takeIf { it.isNotBlank() }
    val unit: LengthUnit get() = CalcInputs.lengthUnit(values)
}

sealed interface CalcEvent {
    data class Message(val text: String) : CalcEvent
    data class ShareText(val text: String) : CalcEvent
    data class ShareFile(val file: File, val mime: String) : CalcEvent
}

/**
 * One ViewModel for every calculator route (111, 113–145, 147, 150, 153, 157–166, 168) and the hub's labour sheet.
 * Values live in the entry's SavedStateHandle ([CalcKeys.VALUES]) and are recalculated by the engine on every change.
 */
@HiltViewModel(assistedFactory = CalculatorViewModel.Factory::class)
class CalculatorViewModel @AssistedInject constructor(
    @Assisted val calculatorKey: String,
    @Assisted private val calculationId: Long,
    private val handle: SavedStateHandle,
    private val site: SiteRepository,
    private val projects: ProjectRepository,
    private val prefs: UserPreferencesRepository,
    private val files: FileStore,
    private val time: TimeSource,
    @IoDispatcher private val io: CoroutineDispatcher,
) : ViewModel() {
    private val storing = Storing()
    @AssistedFactory interface Factory { fun create(calculatorKey: String, calculationId: Long): CalculatorViewModel }

    val calculator: Calculator = CalculatorRegistry.byKey(calculatorKey) ?: CalculatorRegistry.all.first()
    private val loaded = MutableStateFlow(false)
    private val savedRef = MutableStateFlow(SavedRef())
    val events = MutableSharedFlow<CalcEvent>(extraBufferCapacity = 4)

    private val valuesFlow = handle.getStateFlow(CalcKeys.VALUES, "")

    val state = combine(valuesFlow, savedRef, loaded, prefs.preferences, projects.observeActiveProject()) { json, saved, ready, p, project ->
        val values = CalcInputs.decode(json)
        val unit = CalcInputs.lengthUnit(values)
        val outcome = displayOutcome(calculator, calculator.calculate(CalcInputs.engineValues(calculator, values)), unit)
        val shown = (outcome as? CalcOutcome.Success)?.result?.let { presentResult(calculator, it, WastageDefaults.decode(p.wastageDefaultsJson), BulkUnit.of(p.bulkUnit)) }
        CalcScreenState(ready, calculator, DisplayCalculator(calculator, unit), values, if (ready) outcome else null, shown, saved, project?.name.orEmpty(),
            RatePresets.decode(p.ratePresetsJson))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CalcScreenState(calculator = calculator, display = calculator))

    init {
        handle[CALC_KEY] = calculatorKey
        viewModelScope.launch {
            val restoredId = handle.get<Long>(SAVED_ID) ?: 0L
            if (handle.get<String>(CalcKeys.VALUES).isNullOrEmpty()) {
                val p = prefs.current()
                val existing = if (calculationId > 0) site.calculation(calculationId)?.takeIf { it.calculatorKey == calculatorKey } else null
                if (existing != null) {
                    setValues(CalcInputs.decode(existing.inputsJson))
                    savedRef.value = existing.ref()
                } else {
                    setValues(initialValues(calculator, RatePresets.decode(p.ratePresetsJson), WastageDefaults.decode(p.wastageDefaultsJson), LengthUnit.of(p.lengthUnit)))
                }
            } else if (restoredId > 0) {
                site.calculation(restoredId)?.let { savedRef.value = it.ref() }
            }
            handle[SAVED_ID] = savedRef.value.id
            loaded.value = true
            // Values handed over by other screens (112 deductions, 151 fix, 108 → 113/150, linked results) and rooms from 153.
            launch { handle.getStateFlow<String?>(CalcKeys.PREFILL, null).filterNotNull().collect { merge(CalcInputs.decode(it)); handle[CalcKeys.PREFILL] = null } }
            launch { handle.getStateFlow<String?>(CalcKeys.PICKED_ROOM, null).filterNotNull().collect { RoomFill.decode(it)?.let(::applyRoom); handle[CalcKeys.PICKED_ROOM] = null } }
        }
    }

    private fun SavedCalculationEntity.ref() = SavedRef(id, title, workAccountId, projectId, createdAt)
    private fun current(): Map<String, String> = CalcInputs.decode(handle[CalcKeys.VALUES])
    private fun setValues(v: Map<String, String>) { handle[CalcKeys.VALUES] = CalcInputs.encode(v) }

    /**
     * Hands a value from another screen ([CalcKeys.PREFILL] / [CalcKeys.PICKED_ROOM]) to this ViewModel's own saved state.
     * It is applied only after the initial values are loaded (see init), so it can't be overwritten by them.
     * Prefills that arrive before then are combined.
     */
    fun deliver(key: String, value: String) {
        val pending = handle.get<String>(key)
        handle[key] = if (key == CalcKeys.PREFILL && !pending.isNullOrBlank()) CalcInputs.encode(CalcInputs.decode(pending) + CalcInputs.decode(value)) else value
    }

    fun set(key: String, value: String) = setValues(current() + (key to value))
    fun merge(values: Map<String, String>) = setValues(current() + values)

    fun applyRoom(r: RoomFill.Picked) {
        val unit = CalcInputs.lengthUnit(current())
        merge(RoomFill.values(calculator, r.length, r.width, r.height, unit) + mapOf(CalcInputs.ROOM_ID to r.roomId.toString(), CalcInputs.ROOM_NAME to r.name))
    }

    fun clearRoom() = setValues(current() - CalcInputs.ROOM_ID - CalcInputs.ROOM_NAME)

    fun defaultTitle(s: CalcScreenState): String = listOfNotNull(calculator.title, s.roomName, s.result?.let(::primaryText)).joinToString(" — ")

    /** Saves (or updates the same row). [copy] writes a new row titled "… (copy)" and switches the screen to it. */
    fun save(title: String, copy: Boolean = false, onSaved: (Long) -> Unit = {}) = viewModelScope.launch { storing.once("save") {
        val s = state.value
        val r = s.result ?: run { events.tryEmit(CalcEvent.Message("Fix the highlighted values before saving")); return@launch }
        val ref = savedRef.value
        val projectId = ref.projectId ?: projects.observeActiveProject().first()?.id
        val name = title.trim().ifBlank { defaultTitle(s) }.let { if (copy && !it.endsWith("(copy)")) "$it (copy)" else it }
        val entity = SavedCalculationEntity(
            id = if (copy) 0 else ref.id, projectId = projectId, workAccountId = if (copy) null else ref.accountId, calculatorKey = calculatorKey,
            title = name, inputsJson = CalcInputs.encode(s.values), resultSummary = resultSummary(r), primaryResult = primaryText(r),
            createdAt = if (copy) 0 else ref.createdAt, updatedAt = 0,
        )
        val id = site.saveCalculation(entity)
        savedRef.value = SavedRef(id, name, entity.workAccountId, projectId, site.calculation(id)?.createdAt ?: 0)
        handle[SAVED_ID] = id
        events.tryEmit(CalcEvent.Message(if (copy) "Copied as “$name”" else if (ref.id == 0L) "Calculation saved" else "Calculation updated"))
        onSaved(id)
    } }

    /** Saves silently when needed (keeping the title) and returns the row id, for "Save to work account". */
    fun ensureSaved(onSaved: (Long) -> Unit) = save(savedRef.value.title, copy = false, onSaved = onSaved)

    fun delete(onDeleted: () -> Unit) = viewModelScope.launch {
        val id = savedRef.value.id.takeIf { it > 0 } ?: return@launch
        site.calculation(id)?.let { site.deleteCalculation(it) }
        savedRef.value = SavedRef()
        handle[SAVED_ID] = 0L
        onDeleted()
    }

    fun share(format: ExportFormat) = viewModelScope.launch {
        val s = state.value
        val r = s.shown ?: run { events.tryEmit(CalcEvent.Message("Fix the highlighted values before sharing")); return@launch }
        val report = calculationReport(calculator, s.saved.title.ifBlank { defaultTitle(s) }, s.values, r, s.projectName, IndianFormat.dateTime(time.nowMillis()))
        if (format == ExportFormat.TEXT) { events.tryEmit(CalcEvent.ShareText(ReportExporter.text(report))); return@launch }
        runCatching { withContext(io) { ReportExporter.writeFile(report, format, files.cacheDir()) } }
            .onSuccess { events.tryEmit(CalcEvent.ShareFile(it, format.mime)) }
            .onFailure { events.tryEmit(CalcEvent.Message("Couldn't create the file: ${it.message}")) }
    }

    companion object {
        const val CALC_KEY = "calc.key"
        private const val SAVED_ID = "calc.savedId"
    }
}

/** Generic calculator route: the screen for every calculator folder (see [CalcRoutes]). */
@Composable
fun CalculatorRouteScreen(nav: NavController, calculatorKey: String, calculationId: Long, extraTop: (@Composable ColumnScope.(CalculatorViewModel, CalcScreenState) -> Unit)? = null,
    bottomOverride: (@Composable (CalculatorViewModel, CalcScreenState) -> Unit)? = null) {
    val vm = hiltViewModel<CalculatorViewModel, CalculatorViewModel.Factory>(key = "calc:$calculatorKey:$calculationId", creationCallback = { it.create(calculatorKey, calculationId) })
    val s by vm.state.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    val ui = rememberCalcUi(vm, snack)
    val calc = s.calculator
    BridgeEntryValues(vm)
    BlScreen(
        title = calc.title, subtitle = s.saved.title.ifBlank { listOf(s.roomName, s.projectName.ifBlank { null }).filterNotNull().joinToString(" • ").ifBlank { "Offline calculator" } },
        onBack = { nav.popBackStack() }, snackbar = snack, loading = !s.loaded,
        actions = {
            BlIconButton("share", "Share calculation") { ui.sheet = CalcSheet.SHARE }
            BlIconButton("functions", "Formula reference") { nav.navigate(S148EngineeringFormulaReference) }
        },
        bottomBar = { if (bottomOverride != null) bottomOverride(vm, s) else CalcBottomAction(nav, vm, s, ui) },
    ) {
        extraTop?.invoke(this, vm, s)
        CalculatorBody(nav, vm, s, ui)
    }
    CalcSheets(nav, vm, s, ui, onDeleted = { nav.popBackStack() })
}

/**
 * Other screens hand values to a calculator through its back-stack entry's saved state (prefill from 112 / 151 / linked
 * results / tiles, rooms from 153). The ViewModel's own SavedStateHandle is a different store, so forward them here.
 */
@Composable
fun BridgeEntryValues(vm: CalculatorViewModel) {
    val entry = LocalViewModelStoreOwner.current as? NavBackStackEntry ?: return
    // Read while composing: in the effect the screen may already be gone, and a destroyed entry throws on first access.
    val handed = remember(entry) { entry.savedStateHandle }
    LaunchedEffect(handed, vm) {
        // Forwarded into the ViewModel's own handle: it applies them after its initial values load (no race with init).
        launch { handed.getStateFlow<String?>(CalcKeys.PREFILL, null).filterNotNull().collect { vm.deliver(CalcKeys.PREFILL, it); handed[CalcKeys.PREFILL] = null } }
        launch { handed.getStateFlow<String?>(CalcKeys.PICKED_ROOM, null).filterNotNull().collect { vm.deliver(CalcKeys.PICKED_ROOM, it); handed[CalcKeys.PICKED_ROOM] = null } }
    }
}

enum class CalcSheet { NONE, SHARE, SAVE, DELETE }

class CalcUi { var sheet by mutableStateOf(CalcSheet.NONE); var title by mutableStateOf(""); var copy by mutableStateOf(false) }

@Composable
fun rememberCalcUi(vm: CalculatorViewModel, snack: SnackbarHostState?): CalcUi {
    val context = LocalContext.current
    val ui = rememberSaveable(saver = listSaver<CalcUi, Any>(save = { listOf(it.sheet.name, it.title, it.copy) }, restore = { CalcUi().apply { sheet = CalcSheet.valueOf(it[0] as String); title = it[1] as String; copy = it[2] as Boolean } })) { CalcUi() }
    LaunchedEffect(vm) {
        var said: Job? = null   // a message on the screen never holds up what is asked for next
        vm.events.collect { e ->
            when (e) {
                is CalcEvent.Message -> { said?.cancel(); said = launch { snack?.showSnackbar(e.text) } }
                is CalcEvent.ShareText -> shareText(context, e.text, "Share calculation")
                is CalcEvent.ShareFile -> shareFile(context, e.file, e.mime, "Share calculation")
            }
        }
    }
    return ui
}

/**
 * Design footer per calculator: deductions (111), linked result (116, 120, 125, 129), add to tile schedule (tiles), save
 * measurement (147), otherwise "Save to Work Account" (149). Saving, duplicating and sharing stay in the Calculation card.
 */
@Composable
fun CalcBottomAction(nav: NavController, vm: CalculatorViewModel, s: CalcScreenState, ui: CalcUi) {
    val calc = s.calculator
    when {
        calc.key == "wall_plaster" -> BlButton("Edit Door & Window Deductions", Modifier.fillMaxWidth(), icon = "door_front") {
            nav.currentBackStackEntry?.savedStateHandle?.set(DEDUCTIONS_SOURCE, CalcInputs.encode(s.values)); nav.navigate(S112PlasteringDeductions)
        }
        calc.category == CalculatorCategory.TILES -> BlButton("Add to Tile Schedule", Modifier.fillMaxWidth(), icon = "playlist_add") {
            CalcNav.navigateWithPrefill(nav, S172AddTileRoomEntry(0), tileSchedulePrefill(calc, s.values, s.result))
        }
        calc.key == "dimension_sheet" -> BlButton("Save Measurement", Modifier.fillMaxWidth(), icon = "bookmark") { saveToAccount(nav, vm, s) }
        // Calculators whose design footer opens the linked result screen, carrying the values across.
        calc.key in LINKED_ACTIONS -> {
            val target = LINKED_RESULTS[calc.key]?.let(CalculatorRegistry::byKey)
            BlButton(LINKED_ACTIONS.getValue(calc.key), Modifier.fillMaxWidth()) {
                target?.let { CalcNav.open(nav, it, prefill = carryOver(calc, it, s.values, s.result)) }
            }
        }
        // Reference tables have no footer action in the design.
        calc.key == "steel_weight_table" -> BlButton(if (s.saved.id > 0) "Update calculation" else "Save calculation", Modifier.fillMaxWidth(), style = BlButtonStyle.SECONDARY, icon = "bookmark") { openSave(vm, s, ui) }
        else -> BlButton("Save to Work Account", Modifier.fillMaxWidth()) { saveToAccount(nav, vm, s) }
    }
}

internal fun openSave(vm: CalculatorViewModel, s: CalcScreenState, ui: CalcUi, copy: Boolean = false) {
    if (s.result == null) { vm.events.tryEmit(CalcEvent.Message("Fix the highlighted values before saving")); return }
    ui.title = s.saved.title.ifBlank { vm.defaultTitle(s) }
    ui.copy = copy
    ui.sheet = CalcSheet.SAVE
}

/** Opens 151 with this calculator's key and values (its ViewModel state is not visible to other screens). */
fun openValidation(nav: NavController, s: CalcScreenState) {
    nav.currentBackStackEntry?.savedStateHandle?.set(VALIDATION_SOURCE, "${s.calculator.key}|${CalcInputs.encode(s.values)}")
    nav.navigate(S151CalculatorValidationError)
}

/** Saves (or updates) the calculation, then opens 149 for it. Invalid forms go to the 151 validation state instead. */
fun saveToAccount(nav: NavController, vm: CalculatorViewModel, s: CalcScreenState) {
    if (s.formError != null) { openValidation(nav, s); return }
    if (s.result == null) { vm.events.tryEmit(CalcEvent.Message("Fix the highlighted values first")); return }
    if (s.result?.quantity?.signum() != 1) { vm.events.tryEmit(CalcEvent.Message("This result has no quantity to add to a work account")); return }
    vm.ensureSaved { id -> nav.navigate(S149SaveToWorkAccount(calculationId = id)) }
}

/** Values handed to 172 (add tile room entry): area, wastage, surface and room from the tile calculator. */
fun tileSchedulePrefill(calc: Calculator, values: Map<String, String>, r: CalcResult?): Map<String, String> = buildMap {
    val areaInput = calc.inputs.firstOrNull { it.key == "area" && it.unit == "sq ft" }
    val area = areaInput?.let { values[it.key]?.takeIf(String::isNotBlank) ?: it.default } ?: r?.quantity?.takeIf { calc.resultUnit == "sq ft" }?.plain(2)
    area?.let { put("area", it) }
    // Granite / marble hands over its billed area, which already includes the cutting wastage: don't add it twice.
    if (calc.key == "granite_marble") put("wastage", "0")
    else (values["wastage"]?.takeIf(String::isNotBlank) ?: calc.inputs.firstOrNull { it.key == "wastage" }?.default)?.let { put("wastage", it) }
    put("surface", when (calc.key) { "wall_tile" -> "WALL"; "skirting_tile" -> "SKIRTING"; "staircase_granite" -> "STAIRCASE"; else -> "FLOOR" })
    values[CalcInputs.ROOM_ID]?.let { put("roomId", it) }
    values[CalcInputs.ROOM_NAME]?.let { put("roomName", it) }
}

/** Form, presets, linked screens, actions and related calculators — shared by routes and the hub's labour sheet. */
@Composable
fun CalculatorBody(nav: NavController, vm: CalculatorViewModel, s: CalcScreenState, ui: CalcUi, inSheet: Boolean = false, onNavigateAway: () -> Unit = {}) {
    val c = BlTheme.colors
    val calc = s.calculator
    if (!s.loaded) return
    if (s.saved.id > 0) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
        BlBadge("SAVED", tone = BadgeTone.SUCCESS, icon = "bookmark")
        BlText("Editing “${s.saved.title}”. Saving updates this record.", BlTheme.type.bodySm, Modifier.weight(1f), color = c.onSurfaceSecondary, maxLines = 2)
    }
    if (RoomFill.supports(calc) && !inSheet) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
        BlButton(if (s.roomName == null) "Pick room" else "Room: ${s.roomName}", Modifier.weight(1f), style = BlButtonStyle.SECONDARY, icon = "meeting_room") {
            nav.currentBackStackEntry?.savedStateHandle?.set(CalcKeys.ROOM_REQUEST, true)
            nav.navigate(S153PickRoomDimensions())
        }
        if (s.roomName != null) BlIconButton("close", "Clear room") { vm.clearRoom() }
    }
    CalculatorForm(s.display, s.values, vm::set, s.outcome?.let { o -> if (o is CalcOutcome.Success) CalcOutcome.Success(s.shown ?: o.result) else o })
    if (s.formError != null && !inSheet) BlButton("Review the error", Modifier.fillMaxWidth(), style = BlButtonStyle.OUTLINED, icon = "error") { openValidation(nav, s) }
    s.result?.cost?.let { cost ->
        BlText("Estimated cost ${cost.inr()} — a planning estimate. It is not recorded as an expense, purchase or payment.", BlTheme.type.bodySm, color = c.onSurfaceSecondary)
    }
    PresetChips(calc, s, vm)
    LINKED_RESULTS[calc.key]?.let(CalculatorRegistry::byKey)?.let { target ->
        BlNavRow(target.title, icon = "calculate", subtitle = "Carry these values to the ${target.title.lowercase()} result") {
            onNavigateAway(); CalcNav.open(nav, target, prefill = carryOver(calc, target, s.values, s.result))
        }
    }
    // Actions
    BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(BlSpace.md), verticalSpacing = BlSpace.sm) {
        BlOverline("Calculation")
        Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
            BlButton(if (s.saved.id > 0) "Update" else "Save", Modifier.weight(1f), style = BlButtonStyle.SECONDARY, icon = "bookmark") { openSave(vm, s, ui) }
            BlButton("Share", Modifier.weight(1f), style = BlButtonStyle.SECONDARY, icon = "share") { ui.sheet = CalcSheet.SHARE }
        }
        if (inSheet || calc.key in LINKED_ACTIONS || calc.category == CalculatorCategory.TILES || calc.key == "wall_plaster")
            BlButton("Save to work account", Modifier.fillMaxWidth(), style = BlButtonStyle.SECONDARY, icon = "account_balance_wallet") { onNavigateAway(); saveToAccount(nav, vm, s) }
        if (s.saved.id > 0) Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
            BlButton("Duplicate", Modifier.weight(1f), style = BlButtonStyle.OUTLINED, icon = "content_copy") { openSave(vm, s, ui, copy = true) }
            BlButton("Delete", Modifier.weight(1f), style = BlButtonStyle.OUTLINED, icon = "delete") { ui.sheet = CalcSheet.DELETE }
        }
    }
    // Related calculators (same category) so every calculator is reachable from the hub's entry points.
    val related = CalculatorRegistry.byCategory(calc.category).filter { it.key != calc.key }
    if (related.isNotEmpty()) {
        BlOverline("Related calculators")
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(BlSpace.xs)) {
            related.forEach { r -> BlChip(r.title, false) { onNavigateAway(); CalcNav.open(nav, r) } }
        }
    }
}

/** Rate presets (146) offered for each money input; tapping one fills the field (still editable). */
@Composable
private fun PresetChips(calc: Calculator, s: CalcScreenState, vm: CalculatorViewModel) {
    val rows = calc.inputs.mapNotNull { f -> RatePresets.forField(s.presets, calc.key, f).takeIf { it.isNotEmpty() }?.let { f to it } }
    if (rows.isEmpty()) return
    BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(BlSpace.md), verticalSpacing = BlSpace.sm) {
        BlOverline("Rate presets")
        rows.forEach { (f, presets) ->
            BlText(f.label, BlTheme.type.labelMd, color = BlTheme.colors.onSurfaceSecondary)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(BlSpace.xs)) {
                presets.forEach { p ->
                    val text = RatePresets.rateText(p)
                    BlChip("${p.name} · ₹$text/${p.unit}", s.values[f.key] == text, icon = "currency_rupee") { vm.set(f.key, text) }
                }
            }
        }
    }
}

/** Save / share / delete sheets for a calculator screen. */
@Composable
fun CalcSheets(nav: NavController, vm: CalculatorViewModel, s: CalcScreenState, ui: CalcUi, onDeleted: () -> Unit) {
    when (ui.sheet) {
        CalcSheet.NONE -> Unit
        CalcSheet.SHARE -> BlBottomSheet("Share calculation", onDismiss = { ui.sheet = CalcSheet.NONE }) {
            Column(Modifier.fillMaxWidth().padding(horizontal = BlSpace.page), verticalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
                BlText("Inputs, result and working, generated on this device.", BlTheme.type.bodySm, color = BlTheme.colors.onSurfaceSecondary)
                BlButton("Share as PDF", Modifier.fillMaxWidth(), icon = "picture_as_pdf") { ui.sheet = CalcSheet.NONE; vm.share(ExportFormat.PDF) }
                BlButton("Share as text", Modifier.fillMaxWidth(), style = BlButtonStyle.SECONDARY, icon = "description") { ui.sheet = CalcSheet.NONE; vm.share(ExportFormat.TEXT) }
            }
        }
        CalcSheet.SAVE -> BlConfirmDialog(
            title = if (ui.copy) "Duplicate calculation" else if (s.saved.id > 0) "Update calculation" else "Save calculation",
            body = if (ui.copy) "A new saved calculation is created; the original stays unchanged." else "Saved calculations appear in history (109) and can be reopened and edited.",
            confirmText = if (ui.copy) "Duplicate" else "Save", icon = if (ui.copy) "content_copy" else "bookmark", destructive = false,
            confirmEnabled = ui.title.isNotBlank(),
            onConfirm = { ui.sheet = CalcSheet.NONE; vm.save(ui.title, ui.copy) },
            onDismiss = { ui.sheet = CalcSheet.NONE },
            extraContent = { BlTextField(ui.title, { ui.title = it }, label = "Title", required = true) },
        )
        CalcSheet.DELETE -> BlConfirmDialog(
            title = "Delete saved calculation?", body = "“${s.saved.title}” will be removed from calculation history. Measurements already saved to a work account are not affected.",
            confirmText = "Delete", onConfirm = { ui.sheet = CalcSheet.NONE; vm.delete(onDeleted) }, onDismiss = { ui.sheet = CalcSheet.NONE },
        )
    }
}

/** Collects screen state for composables outside this file (e.g. the labour sheet). */
@Composable
fun CalculatorViewModel.collectState() = state.collectAsStateWithLifecycle()

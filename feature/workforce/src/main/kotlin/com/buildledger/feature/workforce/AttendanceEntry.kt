package com.buildledger.feature.workforce

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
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
import com.buildledger.core.designsystem.component.BadgeTone
import com.buildledger.core.designsystem.component.BlAttendanceToggle
import com.buildledger.core.designsystem.component.BlButton
import com.buildledger.core.designsystem.component.BlButtonStyle
import com.buildledger.core.designsystem.component.BlCalendarGrid
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlChip
import com.buildledger.core.designsystem.component.BlConfirmDialog
import com.buildledger.core.designsystem.component.BlDivider
import com.buildledger.core.designsystem.component.BlDropdown
import com.buildledger.core.designsystem.component.BlEmptyState
import com.buildledger.core.designsystem.component.BlIcon
import com.buildledger.core.designsystem.component.BlIconButton
import com.buildledger.core.designsystem.component.BlInfoNote
import com.buildledger.core.designsystem.component.BlListScreen
import com.buildledger.core.designsystem.component.BlOverline
import com.buildledger.core.designsystem.component.BlPickerField
import com.buildledger.core.designsystem.component.BlScreen
import com.buildledger.core.designsystem.component.BlSwitchRow
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.designsystem.component.BlTextField
import com.buildledger.core.designsystem.component.CalendarDay
import com.buildledger.core.designsystem.component.FieldStyle
import com.buildledger.core.designsystem.component.blClickable
import com.buildledger.core.finance.AttendanceLine
import com.buildledger.core.finance.FinancialEngine
import com.buildledger.core.navigation.S042AddWorker
import com.buildledger.core.model.AttendanceStatus
import com.buildledger.core.model.ContractStatus
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import com.buildledger.core.model.WageBasis
import com.buildledger.core.navigation.S057MarkSingleAttendance
import com.buildledger.core.navigation.S058BulkAttendanceEntry
import com.buildledger.core.navigation.S065EditAttendanceEntry
import com.buildledger.core.navigation.S068AttendanceDatePickerSheet
import com.buildledger.core.ui.KeptForm
import com.buildledger.core.ui.inr
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth
import javax.inject.Inject

// ---------------------------------------------------------------- shared shift form

/** Shift entered on 057 / 065: status, custom fraction or hours, overtime, contract coverage and note. */
data class ShiftForm(
    val status: AttendanceStatus = AttendanceStatus.PRESENT,
    val fraction: String = "1",
    val hours: String = "",
    val overtime: String = "0",
    val covered: Boolean = false,
    val note: String = "",
    val errors: Map<String, String> = emptyMap(),
    val saving: Boolean = false,
) {
    fun entries(): Map<String, Any?> = mapOf("status" to status.name, "fraction" to fraction, "hours" to hours, "overtime" to overtime, "covered" to covered, "note" to note)
    fun with(e: KeptForm.Entries) = copy(status = e.choice("status", status), fraction = e.text("fraction", fraction), hours = e.text("hours", hours), overtime = e.text("overtime", overtime), covered = e.yes("covered", covered), note = e.text("note", note))
    fun parsedFraction(): BigDecimal? = when (status) {
        AttendanceStatus.CUSTOM -> fraction.trim().toBigDecimalOrNull()
        AttendanceStatus.HOURLY -> BigDecimal.ZERO
        else -> BigDecimal(status.defaultFraction)
    }
    fun parsedHours(): BigDecimal? = if (status == AttendanceStatus.HOURLY) hours.trim().toBigDecimalOrNull() else BigDecimal.ZERO
    fun parsedOvertime(): BigDecimal? = if (status == AttendanceStatus.ABSENT) BigDecimal.ZERO else overtime.trim().ifBlank { "0" }.toBigDecimalOrNull()

    fun errors(rate: RateHistoryEntity?): Map<String, String> = buildMap {
        if (rate == null) put("rate", "No wage rate on this date. Add one in the worker's rate history.")
        if (parsedFraction() == null) put("fraction", "Enter the day fraction, e.g. 0.75")
        if (parsedHours() == null || (status == AttendanceStatus.HOURLY && parsedHours()!!.signum() <= 0)) put("hours", "Enter hours worked")
        if (status == AttendanceStatus.HOURLY && rate != null && rate.hourlyRatePaise <= 0) put("hours", "This worker has no hourly rate. Add one in rate history.")
        if (parsedOvertime() == null) put("overtime", "Enter overtime hours")
    }

    /** The engine line this shift would become, using the worker's rate on the date. */
    fun line(workerId: Long, worker: WorkerEntity?, rate: RateHistoryEntity?, coveredByContract: Boolean): AttendanceLine? {
        rate ?: return null
        return AttendanceLine(
            workerId = workerId, role = worker?.role ?: com.buildledger.core.model.WorkerRole.LABOUR, trade = worker?.trade.orEmpty(),
            fraction = parsedFraction() ?: return null, basis = if (status == AttendanceStatus.HOURLY) WageBasis.HOURLY else WageBasis.DAILY,
            hours = parsedHours() ?: return null, overtimeHours = parsedOvertime() ?: return null,
            dailyRate = Money(rate.dailyRatePaise), hourlyRate = Money(rate.hourlyRatePaise), overtimeRatePerHour = Money(rate.overtimeRatePerHourPaise),
            includedInContract = covered || coveredByContract,
        )
    }

    fun draft(workerId: Long, accountId: Long, epochDay: Long) = AttendanceDraft(
        workerId, accountId, epochDay, status, fraction = parsedFraction()!!, hours = parsedHours()!!, overtimeHours = parsedOvertime()!!,
        includedInContract = covered, note = note.trim(),
    )

    companion object {
        fun of(e: AttendanceEntity) = ShiftForm(e.status, IndianFormat.quantity(e.fraction), if (e.hours.signum() > 0) IndianFormat.quantity(e.hours) else "",
            IndianFormat.quantity(e.overtimeHours), e.includedInContract, e.note)
    }
}

/** True when an active contract on the account covers labour attendance (the engine then adds no wage). */
fun WorkforceSnapshot.contractCovers(account: WorkAccountEntity?): Boolean = account != null &&
    (account.pricing == com.buildledger.core.model.PricingMethod.FIXED || account.pricing == com.buildledger.core.model.PricingMethod.MILESTONE) &&
    finance.ledger.contracts.any { it.workAccountId == account.id && it.status != ContractStatus.DRAFT && it.coversLabourAttendance }

@Composable
private fun ShiftEditor(f: ShiftForm, onChange: ((ShiftForm) -> ShiftForm) -> Unit, wage: String, account: WorkAccountEntity?, contractCovers: Boolean, label: String = "Attendance status") {
    val c = BlTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
        com.buildledger.core.designsystem.component.BlFieldLabel(label, required = true)
        BlAttendanceToggle(f.status.takeIf { it != AttendanceStatus.CUSTOM && it != AttendanceStatus.HOURLY }, { st -> onChange { it.copy(status = st, fraction = st.defaultFraction, errors = emptyMap()) } })
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(BlSpace.xs), verticalArrangement = Arrangement.spacedBy(BlSpace.xs)) {
            BlChip("Custom fraction", f.status == AttendanceStatus.CUSTOM, icon = "tune") { onChange { it.copy(status = AttendanceStatus.CUSTOM, errors = emptyMap()) } }
            BlChip("Hourly", f.status == AttendanceStatus.HOURLY, icon = "schedule") { onChange { it.copy(status = AttendanceStatus.HOURLY, errors = emptyMap()) } }
        }
    }
    if (f.status == AttendanceStatus.CUSTOM) BlTextField(f.fraction, { v -> onChange { it.copy(fraction = v, errors = it.errors - "fraction") } }, label = "Day fraction",
        required = true, placeholder = "0.75", style = FieldStyle.MONO, keyboardType = KeyboardType.Decimal, suffix = "day", error = f.errors["fraction"])
    if (f.status == AttendanceStatus.HOURLY) BlTextField(f.hours, { v -> onChange { it.copy(hours = v, errors = it.errors - "hours") } }, label = "Hours worked",
        required = true, placeholder = "6", style = FieldStyle.MONO, keyboardType = KeyboardType.Decimal, suffix = "h", error = f.errors["hours"])
    Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
        BlTextField(f.overtime, { v -> onChange { it.copy(overtime = v, errors = it.errors - "overtime") } }, Modifier.weight(1f), label = "Overtime (hrs)",
            style = FieldStyle.MONO, keyboardType = KeyboardType.Decimal, enabled = f.status != AttendanceStatus.ABSENT, error = f.errors["overtime"])
        BlTextField(wage, {}, Modifier.weight(1f), label = "Computed wage (₹)", style = FieldStyle.MONO, enabled = false)
    }
    f.errors["rate"]?.let { BlText(it, BlTheme.type.bodySm, color = c.error) }
    BlSwitchRow("Covered by contract", f.covered, { v -> onChange { it.copy(covered = v) } },
        subtitle = if (contractCovers) "This account's contract already covers attendance: no wage is added." else "Covered days are kept for reference and add no wage.")
    if (account != null && !account.pricing.isWage) BlInfoNote("${account.label()} is priced ${account.pricing.label.lowercase()}: attendance is recorded but adds no cost to it.", icon = "info")
}

private fun wageText(line: AttendanceLine?): String = when {
    line == null -> "—"
    line.includedInContract -> "0 (in contract)"
    else -> IndianFormat.rupees(FinancialEngine.wage(line), symbol = false)
}

// ---------------------------------------------------------------- 057 Mark single attendance

@HiltViewModel
class MarkAttendanceViewModel @Inject constructor(
    handle: SavedStateHandle,
    data: WorkforceData,
    private val repo: WorkforceRepository,
    time: TimeSource,
) : ViewModel() {
    private val route = handle.toRoute<S057MarkSingleAttendance>()
    private val kept = KeptForm(handle)
    val today: LocalDate = time.today()
    private val _day = MutableStateFlow(kept.entries?.id("day") ?: if (route.epochDay < 0) today.toEpochDay() else route.epochDay)
    val day = _day.asStateFlow()
    fun setDay(epochDay: Long) { _day.value = epochDay }
    val snapshot = data.snapshot().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), WorkforceSnapshot(today = today))
    private val _form = MutableStateFlow(ShiftForm())
    val form = _form.asStateFlow()
    private val _worker = MutableStateFlow(kept.entries?.id("worker") ?: route.workerId.takeIf { it > 0 })
    val workerId = _worker.asStateFlow()
    private val _account = MutableStateFlow(kept.entries?.id("account") ?: route.accountId.takeIf { it > 0 })
    val accountId = _account.asStateFlow()
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    private var prefilledFor: Triple<Long?, Long?, Long>? = null

    fun setWorker(id: Long) { _worker.value = id; if (route.accountId <= 0) _account.value = null }
    fun setAccount(id: Long) { _account.value = id }
    fun edit(f: (ShiftForm) -> ShiftForm) = _form.update(f)

    /** Account used: chosen, else the worker's default for the day. */
    fun account(s: WorkforceSnapshot): WorkAccountEntity? = _account.value?.let { s.account(it) } ?: _worker.value?.let { s.defaultAccount(it, day.value) }

    /** Loads an existing entry for the same worker, account and day, so saving updates it. */
    fun prefill(s: WorkforceSnapshot) {
        val key = Triple(_worker.value, account(s)?.id, day.value)
        if (!s.loaded || key == prefilledFor) return
        val first = prefilledFor == null; prefilledFor = key
        val existing = s.finance.ledger.attendance.firstOrNull { it.workerId == key.first && it.workAccountId == key.second && it.epochDay == key.third }
        _form.value = (existing?.let(ShiftForm::of) ?: ShiftForm()).let { f -> kept.entries?.takeIf { first }?.let(f::with) ?: f }
        if (first) kept.keep(viewModelScope, combine(_day, _worker, _account, _form) { d, w, a, f -> mapOf("day" to d, "worker" to w, "account" to a) + f.entries() }.stateIn(viewModelScope, SharingStarted.Eagerly, _form.value.entries() + mapOf("day" to day.value, "worker" to _worker.value, "account" to _account.value))) { it }
    }

    private var waiting = false
    /** On a slow phone Save can be tapped before the people are there. It waits for them, and for an entry of this day that exists already, instead of losing the tap or replacing that entry. */
    fun save(onSaved: (Long) -> Unit) = viewModelScope.launch {
        if (waiting) return@launch; waiting = true; val s = try { snapshot.first { it.loaded } } finally { waiting = false }; prefill(s); if (_form.value.saving) return@launch
        val w = _worker.value ?: run { _form.update { it.copy(errors = mapOf("worker" to "Choose a worker")) }; return@launch }
        val acc = account(s) ?: run { _form.update { it.copy(errors = mapOf("account" to "Create a work account first")) }; return@launch }
        val f = _form.value
        val errors = f.errors(s.rateOn(w, day.value))
        if (errors.isNotEmpty()) { _form.update { it.copy(errors = errors) }; return@launch }
        _form.update { it.copy(saving = true) }
        when (val r = repo.mark(s.projectId, f.draft(w, acc.id, day.value))) {
            is Outcome.Success -> onSaved(day.value)
            is Outcome.Invalid -> _form.update { it.copy(errors = r.errors, saving = false) }
            is Outcome.Failure -> { messages.tryEmit(r.message); _form.update { it.copy(saving = false) } }
        }
    }
}

/** 057 — Mark single attendance: full / half / custom fraction / hourly, overtime, note, covered-by-contract. */
@Composable
fun MarkAttendanceScreen(nav: NavController, entry: NavBackStackEntry, vm: MarkAttendanceViewModel = hiltViewModel()) {
    PickedDay(entry, vm::setDay)
    val s by vm.snapshot.collectAsStateWithLifecycle()
    val f by vm.form.collectAsStateWithLifecycle()
    val day by vm.day.collectAsStateWithLifecycle()
    val workerId by vm.workerId.collectAsStateWithLifecycle()
    val accountId by vm.accountId.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { vm.messages.collect { snack.showSnackbar(it) } }
    val account = remember(s, workerId, accountId, day) { vm.account(s) }
    LaunchedEffect(s.loaded, workerId, account?.id, day) { vm.prefill(s) }
    val worker = workerId?.let { s.worker(it) }
    val rate = workerId?.let { s.rateOn(it, day) }
    val existing = s.finance.ledger.attendance.any { it.workerId == workerId && it.workAccountId == account?.id && it.epochDay == day }
    BlScreen(
        title = if (existing) "Update attendance" else "Mark attendance", onBack = { nav.popBackStack() }, snackbar = snack,
        bottomBar = { BlButton(if (f.saving) "Saving…" else "Save Attendance", Modifier.fillMaxWidth(), enabled = !f.saving) { vm.save { nav.afterAttendanceSaved(it) } } },
    ) {
        val workers = s.workers.filter { it.isActive || it.id == workerId }
        BlDropdown(workers, worker, { w -> "${w.name} (${rateText(s.rateOn(w.id, day))})" }, { vm.setWorker(it.id) }, fieldLabel = "Worker", required = true,
            placeholder = if (s.loaded && workers.isEmpty()) "Add a worker first" else "Choose worker", error = f.errors["worker"])
        BlPickerField(IndianFormat.date(day), label = "Date", required = true, trailingIcon = "calendar_today", mono = true, error = f.errors["date"]) {
            nav.navigate(S068AttendanceDatePickerSheet(day))
        }
        ShiftEditor(f, vm::edit, wageText(workerId?.let { f.line(it, worker, rate, s.contractCovers(account)) }), account, s.contractCovers(account))
        BlDropdown(s.accounts, account, { it.label() }, { vm.setAccount(it.id) }, fieldLabel = "Work account",
            placeholder = if (s.loaded && s.accounts.isEmpty()) "Create a work account first" else "Choose account", error = f.errors["account"])
        BlTextField(f.note, { v -> vm.edit { it.copy(note = v) } }, label = "Note", placeholder = "e.g. Left at 1:00 PM, rain halt", singleLine = false, minLines = 2)
        if (existing) BlInfoNote("${worker?.name ?: "This worker"} is already marked on this account for ${IndianFormat.date(day)}. Saving updates that entry.", icon = "info")
    }
}

// ---------------------------------------------------------------- 058 Bulk attendance

/** [usual]: ticked from the start. For one work these are the people who work there; whoever is new on it, or is at another work today, is ticked by hand. */
data class BulkRow(val worker: WorkerEntity, val account: WorkAccountEntity?, val rate: RateHistoryEntity?, val existing: AttendanceEntity?, val usual: Boolean = true)

@HiltViewModel
class BulkAttendanceViewModel @Inject constructor(
    handle: SavedStateHandle,
    data: WorkforceData,
    private val repo: WorkforceRepository,
    time: TimeSource,
) : ViewModel() {
    private val route = handle.toRoute<S058BulkAttendanceEntry>()
    val accountId = route.accountId; val forOneWork = accountId > 0
    val today: LocalDate = time.today()
    private val _day = MutableStateFlow(if (route.epochDay < 0) today.toEpochDay() else route.epochDay)
    val day = _day.asStateFlow()
    val snapshot = data.snapshot().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), WorkforceSnapshot(today = today))
    /** Worker id → selected; absent = default (selected when the worker has a rate). */
    private val _selected = MutableStateFlow<Map<Long, Boolean>>(emptyMap())
    val selected = _selected.asStateFlow()
    /** Worker id → chosen status; absent = existing entry's status, else Full. */
    private val _status = MutableStateFlow<Map<Long, AttendanceStatus>>(emptyMap())
    val status = _status.asStateFlow()
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val saving = MutableStateFlow(false)

    /** A new date starts a fresh sheet: choices made for the previous date don't carry over. */
    fun setDay(epochDay: Long) {
        if (_day.value == epochDay) return
        _day.value = epochDay
        _selected.value = emptyMap()
        _status.value = emptyMap()
    }

    fun rows(s: WorkforceSnapshot, day: Long): List<BulkRow> = s.activeWorkers.map { w ->
        // Without a fixed account, a worker already marked that day keeps that entry's account (Apply updates it, not a second entry).
        val acc = if (route.accountId > 0) s.account(route.accountId)
            else s.finance.ledger.attendance.firstOrNull { it.workerId == w.id && it.epochDay == day }?.let { s.account(it.workAccountId) }
                ?: s.defaultAccount(w.id, day)
        val existing = s.finance.ledger.attendance.firstOrNull { it.workerId == w.id && it.workAccountId == acc?.id && it.epochDay == day }
        BulkRow(w, acc, s.rateOn(w.id, day), existing, route.accountId <= 0 || existing != null || s.primaryAccount(w.id, day)?.id == route.accountId)
    }.let { l -> if (forOneWork) l.sortedByDescending { it.usual } else l } // who usually works here comes first

    fun isSelected(r: BulkRow, sel: Map<Long, Boolean>) = r.rate != null && r.account != null && (sel[r.worker.id] ?: r.usual)
    fun statusOf(r: BulkRow, st: Map<Long, AttendanceStatus>) = st[r.worker.id] ?: r.existing?.status ?: AttendanceStatus.PRESENT

    fun toggle(id: Long, now: Boolean) = _selected.update { it + (id to !now) }
    fun cycle(r: BulkRow) = _status.update {
        val next = when (statusOf(r, it)) { AttendanceStatus.PRESENT -> AttendanceStatus.HALF_DAY; AttendanceStatus.HALF_DAY -> AttendanceStatus.ABSENT; else -> AttendanceStatus.PRESENT }
        it + (r.worker.id to next)
    }
    /** For everybody who is ticked. On a work that is new to all of them nobody is: then "all" are all. */
    fun markAll(rows: List<BulkRow>, st: AttendanceStatus) {
        val ticked = rows.filter { isSelected(it, _selected.value) }; val all = ticked.ifEmpty { rows.filter { it.rate != null && it.account != null } }
        if (ticked.isEmpty()) _selected.update { it + all.associate { r -> r.worker.id to true } }; _status.update { cur -> cur + all.associate { it.worker.id to st } }
    }

    /** The draft for a row: a chosen status uses its standard fraction; an untouched custom/hourly entry keeps its own. */
    fun draft(r: BulkRow, st: Map<Long, AttendanceStatus>, day: Long): AttendanceDraft {
        val e = r.existing
        val status = statusOf(r, st)
        val kept = e?.takeIf { st[r.worker.id] == null }
        return AttendanceDraft(r.worker.id, r.account!!.id, day, status,
            fraction = kept?.fraction ?: BigDecimal(status.defaultFraction), hours = kept?.hours ?: BigDecimal.ZERO,
            overtimeHours = if (status == AttendanceStatus.ABSENT) BigDecimal.ZERO else e?.overtimeHours ?: BigDecimal.ZERO,
            includedInContract = e?.includedInContract ?: false, note = e?.note ?: "")
    }

    fun wage(s: WorkforceSnapshot, r: BulkRow, st: Map<Long, AttendanceStatus>, day: Long): Money {
        val rate = r.rate ?: return Money.ZERO
        val d = draft(r, st, day)
        return FinancialEngine.wage(AttendanceLine(r.worker.id, r.worker.role, d.fraction, if (d.status == AttendanceStatus.HOURLY) WageBasis.HOURLY else WageBasis.DAILY,
            d.hours, d.overtimeHours, Money(rate.dailyRatePaise), Money(rate.hourlyRatePaise), Money(rate.overtimeRatePerHourPaise),
            d.includedInContract || s.contractCovers(r.account))).let { if (d.includedInContract || s.contractCovers(r.account)) Money.ZERO else it }
    }

    fun apply(onDone: (Long) -> Unit) = viewModelScope.launch {
        val s = snapshot.value
        val d = day.value
        val chosen = rows(s, d).filter { isSelected(it, _selected.value) }
        if (chosen.isEmpty()) { messages.tryEmit("Select at least one worker"); return@launch }
        saving.value = true
        when (val r = repo.markAll(s.projectId, chosen.map { draft(it, _status.value, d) })) {
            is Outcome.Success -> onDone(d)
            is Outcome.Invalid -> messages.tryEmit(r.errors.values.first())
            is Outcome.Failure -> messages.tryEmit(r.message)
        }
        saving.value = false
    }
}

/** 058 — Bulk attendance entry: mark many workers at once (markAll). */
@Composable
fun BulkAttendanceScreen(nav: NavController, entry: NavBackStackEntry, vm: BulkAttendanceViewModel = hiltViewModel()) {
    PickedDay(entry, vm::setDay)
    val s by vm.snapshot.collectAsStateWithLifecycle()
    val day by vm.day.collectAsStateWithLifecycle()
    val sel by vm.selected.collectAsStateWithLifecycle()
    val st by vm.status.collectAsStateWithLifecycle()
    val saving by vm.saving.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { vm.messages.collect { snack.showSnackbar(it) } }
    val c = BlTheme.colors
    val rows = remember(s, day) { vm.rows(s, day) }
    val chosen = rows.filter { vm.isSelected(it, sel) }
    val total = chosen.fold(Money.ZERO) { a, r -> a + vm.wage(s, r, st, day) }
    BlListScreen(
        title = "Bulk attendance", loading = !s.loaded, subtitle = "${IndianFormat.date(day)} • ${chosen.size} selected", onBack = { nav.popBackStack() }, snackbar = snack,
        actions = { BlIconButton("person_add", "Add worker") { nav.navigate(S042AddWorker(accountId = vm.accountId)) }; BlIconButton("calendar_today", "Change date") { nav.navigate(S068AttendanceDatePickerSheet(day)) } },
        header = {
            androidx.compose.foundation.layout.FlowRow(Modifier.padding(horizontal = BlSpace.page), horizontalArrangement = Arrangement.spacedBy(BlSpace.xs), verticalArrangement = Arrangement.spacedBy(BlSpace.xs)) {
                val allFull = chosen.isNotEmpty() && chosen.all { vm.statusOf(it, st) == AttendanceStatus.PRESENT }
                val allHalf = chosen.isNotEmpty() && chosen.all { vm.statusOf(it, st) == AttendanceStatus.HALF_DAY }
                BlChip("Mark All Full", allFull) { vm.markAll(rows, AttendanceStatus.PRESENT) }
                BlChip("Half Day", allHalf) { vm.markAll(rows, AttendanceStatus.HALF_DAY) }
                BlChip("Absent", chosen.isNotEmpty() && chosen.all { vm.statusOf(it, st) == AttendanceStatus.ABSENT }) { vm.markAll(rows, AttendanceStatus.ABSENT) }
            }
        },
        bottomBar = {
            BlButton(if (saving) "Saving…" else "Apply to ${chosen.size} Worker${if (chosen.size == 1) "" else "s"} (${total.inr()})", Modifier.fillMaxWidth(),
                enabled = !saving && chosen.isNotEmpty()) { vm.apply { nav.afterAttendanceSaved(it) } }
        },
    ) {
        if (s.loaded && rows.isEmpty()) item { BlEmptyState("groups", "No active workers", "Add workers first, then mark them all here in one go.", primaryAction = "Add worker", onPrimary = { nav.navigate(S042AddWorker(accountId = vm.accountId)) }) }
        if (vm.forOneWork && rows.isNotEmpty()) item { BlText(stringResource(R.string.bulk_tick, rows.firstNotNullOfOrNull { it.account }?.label().orEmpty()), BlTheme.type.bodyMd, color = c.onSurfaceSecondary) }
        items(rows, key = { it.worker.id }) { r ->
            val on = vm.isSelected(r, sel)
            val status = vm.statusOf(r, st)
            val usable = r.rate != null && r.account != null
            BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = BlSpace.sm, vertical = BlSpace.xs)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(on, { vm.toggle(r.worker.id, on) }, Modifier.semantics { contentDescription = r.worker.name }, enabled = usable,
                        colors = CheckboxDefaults.colors(checkedColor = c.primary, uncheckedColor = c.onSurfaceSecondary, checkmarkColor = c.onPrimary))
                    Column(Modifier.weight(1f)) {
                        BlText(r.worker.name, BlTheme.type.titleSm)
                        BlText(when {
                            r.account == null -> "No work account"
                            r.rate == null -> "Account ${r.account.code} • No rate on this date"
                            // For one work the account is the same for all of them; what they do is what tells them apart.
                            vm.forOneWork -> "${r.worker.kind.label} • ${Money(r.rate.dailyRatePaise).inr()}"
                            else -> "Account ${r.account.code} • ${Money(r.rate.dailyRatePaise).inr()}"
                        } + if (r.existing != null) " • marked" else "", BlTheme.type.monoSm, color = c.onSurfaceSecondary, maxLines = if (vm.forOneWork) Int.MAX_VALUE else 1)
                    }
                    val label = r.existing?.takeIf { st[r.worker.id] == null && (it.status == AttendanceStatus.CUSTOM || it.status == AttendanceStatus.HOURLY) }?.let(::shiftLabel)
                        ?: when (status) { AttendanceStatus.PRESENT -> "Full (1.0)"; AttendanceStatus.HALF_DAY -> "Half (0.5)"; else -> "Absent" }
                    BlText(label, BlTheme.type.labelMd, Modifier.blClickable(enabled = on, role = Role.Button) { vm.cycle(r) }.padding(BlSpace.sm),
                        color = when { !on -> c.onSurfaceMuted; status == AttendanceStatus.PRESENT -> c.success; status == AttendanceStatus.HALF_DAY -> c.warning; else -> c.onSurfaceSecondary })
                }
            }
        }
        if (rows.isNotEmpty()) item { BlText("Tap a status to switch Full → Half → Absent. Existing entries are updated, keeping their overtime and notes.",
            BlTheme.type.bodySm, Modifier.padding(top = BlSpace.sm), color = c.onSurfaceSecondary) }
    }
}

// ---------------------------------------------------------------- 065 Edit attendance

@HiltViewModel
class EditAttendanceViewModel @Inject constructor(
    handle: SavedStateHandle,
    data: WorkforceData,
    private val repo: WorkforceRepository,
) : ViewModel() {
    val id = handle.toRoute<S065EditAttendanceEntry>().attendanceId
    val snapshot = data.snapshot().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), WorkforceSnapshot())
    private val _form = MutableStateFlow<ShiftForm?>(null)
    val form = _form.asStateFlow()
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)

    private val kept = KeptForm(handle)
    init { viewModelScope.launch { repo.attendance(id)?.let { a -> _form.value = ShiftForm.of(a).let { f -> kept.entries?.let(f::with) ?: f }; kept.keep(viewModelScope, _form) { it?.entries().orEmpty() } } } }

    fun edit(f: (ShiftForm) -> ShiftForm) = _form.update { it?.let(f) }

    fun update(done: () -> Unit) = viewModelScope.launch {
        val e = repo.attendance(id) ?: run { messages.tryEmit("This entry no longer exists"); return@launch }
        val f = _form.value ?: return@launch
        val errors = f.errors(snapshot.value.rateOn(e.workerId, e.epochDay).takeIf { snapshot.value.loaded } ?: repo.rateOn(e.workerId, e.epochDay))
        if (errors.isNotEmpty()) { _form.update { it?.copy(errors = errors) }; return@launch }
        _form.update { it?.copy(saving = true) }
        when (val r = repo.mark(e.projectId, f.draft(e.workerId, e.workAccountId, e.epochDay))) {
            is Outcome.Success -> done()
            is Outcome.Invalid -> _form.update { it?.copy(errors = r.errors, saving = false) }
            is Outcome.Failure -> { messages.tryEmit(r.message); _form.update { it?.copy(saving = false) } }
        }
    }

    fun delete(done: () -> Unit) = viewModelScope.launch { repo.attendance(id)?.let { repo.deleteAttendance(it) }; done() }
}

/** 065 — Edit attendance entry: change the shift or delete the entry (with confirmation). */
@Composable
fun EditAttendanceScreen(nav: NavController, vm: EditAttendanceViewModel = hiltViewModel()) {
    val s by vm.snapshot.collectAsStateWithLifecycle()
    val form by vm.form.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    var confirm by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { vm.messages.collect { snack.showSnackbar(it) } }
    val e = s.entry(vm.id)
    val w = e?.let { s.worker(it.workerId) }
    val acc = e?.let { s.account(it.workAccountId) }
    val rate = e?.let { s.rateOn(it.workerId, it.epochDay) }
    BlScreen(
        title = "Edit attendance", loading = !s.loaded, subtitle = listOfNotNull(w?.name, e?.let { IndianFormat.date(it.epochDay) }).joinToString(" • "),
        onBack = { nav.popBackStack() }, snackbar = snack,
        actions = { if (e != null) BlIconButton("delete", "Delete entry") { confirm = true } },
        bottomBar = {
            BlButton("Cancel", Modifier.weight(1f), style = BlButtonStyle.SECONDARY) { nav.popBackStack() }
            BlButton(if (form?.saving == true) "Saving…" else "Update", Modifier.weight(1f), enabled = form != null && e != null && form?.saving != true) { vm.update { nav.popBackStack() } }
        },
    ) {
        val f = form
        if (e == null || f == null) { if (s.loaded) BlEmptyState("event_busy", "Entry not found", "This attendance entry may have been deleted."); return@BlScreen }
        BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(BlSpace.md), verticalSpacing = 2.dp) {
            BlText(acc?.label() ?: "Work account", BlTheme.type.titleSm)
            BlText("Rate on ${IndianFormat.date(e.epochDay)}: ${rateText(rate)}" + (rate?.overtimeRatePerHourPaise?.takeIf { it > 0 }?.let { " • OT ${Money(it).inr()}/hr" } ?: ""),
                BlTheme.type.monoSm, color = BlTheme.colors.onSurfaceSecondary)
        }
        ShiftEditor(f, vm::edit, wageText(f.line(e.workerId, w, rate, s.contractCovers(acc))), acc, s.contractCovers(acc), label = "Shift status")
        BlTextField(f.note, { v -> vm.edit { it.copy(note = v) } }, label = "Reason / Site note", placeholder = "e.g. Left at 1:00 PM for personal errand.", singleLine = false, minLines = 3)
        BlInfoNote("Wages follow the worker's rate on this date (rate history). To pay a different amount, change the shift or the rate; the day is never priced by hand.", icon = "info")
    }
    if (confirm && e != null) BlConfirmDialog(
        title = "Delete this entry?",
        body = "${w?.name ?: "This worker"}'s ${shiftLabel(e)} on ${IndianFormat.date(e.epochDay)} will be removed and its wage taken off ${acc?.let { "Account ${it.code}" } ?: "the account"}. This is recorded in the history.",
        confirmText = "Delete", onConfirm = { confirm = false; vm.delete { nav.popBackStack() } }, onDismiss = { confirm = false },
    )
}

// ---------------------------------------------------------------- 068 Date picker

/** Cells for a Monday-first month grid, with leading blanks. */
fun monthCells(month: YearMonth, cell: (LocalDate) -> CalendarDay): List<CalendarDay> =
    List(month.atDay(1).dayOfWeek.value - 1) { CalendarDay(0, inMonth = false) } + (1..month.lengthOfMonth()).map { cell(month.atDay(it)) }

/** 068 — Attendance date picker sheet: returns the chosen day to the screen that opened it (056 / 057 / 058). */
@Composable
fun AttendanceDatePicker(nav: NavController, epochDay: Long, vm: WorkforceViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val today = vm.today
    var picked by rememberSaveable { mutableStateOf(if (epochDay < 0) today else LocalDate.ofEpochDay(epochDay).coerceAtMost(today)) }
    var month by rememberSaveable { mutableStateOf(YearMonth.from(picked)) }
    val c = BlTheme.colors
    val marked = remember(s.facts) { s.facts.map { it.epochDay }.toSet() }
    DialogFrame(onDismiss = { nav.popBackStack() }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                BlOverline("Select date")
                BlText(picked.format(java.time.format.DateTimeFormatter.ofPattern("EEE, d MMM yyyy", com.buildledger.core.model.AppLocale.NAMES)), BlTheme.type.headlineSm)
            }
            BlIcon("calendar_today", tint = c.onSurface)
        }
        BlDivider()
        Row(verticalAlignment = Alignment.CenterVertically) {
            BlIconButton("chevron_left", "Previous month") { month = month.minusMonths(1) }
            BlText(monthTitle(month.atDay(1)), BlTheme.type.titleSm, Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            BlIconButton("chevron_right", "Next month", enabled = month < YearMonth.from(today)) { month = month.plusMonths(1) }
        }
        BlCalendarGrid(monthCells(month) { d ->
            CalendarDay(d.dayOfMonth, mark = if (d == picked) "●" else if (d.toEpochDay() in marked) "•" else "",
                tone = if (d == picked) BadgeTone.PRIMARY else BadgeTone.SUCCESS, isToday = d == picked, says = IndianFormat.date(d.toEpochDay()) + if (d.toEpochDay() in marked) ", attendance marked" else "")
        }, onDay = { dom -> month.atDay(dom).takeIf { it <= today }?.let { picked = it } })
        BlText("Days with a dot already have attendance. Future dates can't be marked.", BlTheme.type.bodySm, color = c.onSurfaceSecondary)
        Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.weight(1f))
            BlButton("Cancel", style = BlButtonStyle.GHOST) { nav.popBackStack() }
            Spacer(Modifier.width(BlSpace.xs))
            BlButton("Confirm") {
                nav.previousBackStackEntry?.savedStateHandle?.set(KEY_DAY, picked.toEpochDay())
                nav.popBackStack()
            }
        }
    }
}

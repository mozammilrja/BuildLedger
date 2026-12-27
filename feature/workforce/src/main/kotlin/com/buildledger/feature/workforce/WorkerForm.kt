package com.buildledger.feature.workforce

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import androidx.navigation.toRoute
import com.buildledger.core.common.Outcome
import com.buildledger.core.common.TimeSource
import com.buildledger.core.data.repo.ProjectRepository
import com.buildledger.core.data.repo.WorkforceRepository
import com.buildledger.core.database.entity.ContractorEntity
import com.buildledger.core.database.entity.RateHistoryEntity
import com.buildledger.core.database.entity.WorkAccountEntity
import com.buildledger.core.database.entity.WorkerEntity
import com.buildledger.core.data.repo.FinanceRepository
import com.buildledger.core.database.entity.kind
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BlButton
import com.buildledger.core.designsystem.component.BlButtonStyle
import com.buildledger.core.designsystem.component.BlChip
import com.buildledger.core.designsystem.component.BlDateField
import com.buildledger.core.designsystem.component.BlFieldLabel
import com.buildledger.core.designsystem.component.BlIconButton
import com.buildledger.core.designsystem.component.BlSkeletonLine
import com.buildledger.core.designsystem.component.BlSwitchRow
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.designsystem.component.BlDropdown
import com.buildledger.core.designsystem.component.BlScreen
import com.buildledger.core.designsystem.component.BlSegmented
import com.buildledger.core.designsystem.component.BlTextField
import com.buildledger.core.designsystem.component.FieldStyle
import com.buildledger.core.finance.WorkforceMath
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import com.buildledger.core.model.Trades
import com.buildledger.core.model.WageBasis
import com.buildledger.core.model.WorkerKind
import com.buildledger.core.model.WorkerRole
import com.buildledger.core.navigation.S042AddWorker
import com.buildledger.core.navigation.S043EditWorker
import com.buildledger.core.navigation.S041AllWorkersContractors
import com.buildledger.core.navigation.S044WorkerProfile
import com.buildledger.core.navigation.S055WorkerDeactivateDialog
import com.buildledger.core.navigation.navigateReplacing
import com.buildledger.core.ui.KeptForm
import com.buildledger.core.ui.Storing
import com.buildledger.core.ui.inr
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

data class WorkerFormState(
    val name: String = "",
    /** Chosen from the list; null while a name of their own is typed for it. */
    val kind: WorkerKind? = WorkerKind(WorkerRole.MISTRI),
    val basis: WageBasis = WageBasis.DAILY,
    /** What the user calls it, and what that counts as once they said so. */
    val own: String = "", val ownLabour: Boolean? = null,
    /** The corrected name also for the others who have the old one. */
    val ownForAll: Boolean = false,
    val dailyRate: String = "", val hourlyRate: String = "", val overtimeRate: String = "",
    val phone: String = "", val accountId: Long? = null, val contractorId: Long? = null, val notes: String = "",
    val errors: Map<String, String> = emptyMap(), val saving: Boolean = false, val original: WorkerEntity? = null,
    /** Primary account when the form opened (edit), so saving only reassigns when it changed. */
    val originalAccountId: Long? = null,
    /** New worker only: the date the first wage rate applies from, so back-dated attendance can be marked. Null = not set yet. */
    val rateFrom: LocalDate? = null,
) {
    /** What this worker will be. [others]: everybody else, so that a name is written in one way only. */
    fun meant(others: List<WorkerEntity>): WorkerKind = kind ?: WorkerKind.typed(own, ownLabour, others.typed())
    /** The own name this worker had when the form opened, if it is changed now. */
    fun renamed(others: List<WorkerEntity>): WorkerKind? = original?.kind?.takeIf { it.own.isNotEmpty() && kind == null && own.isNotBlank() }?.takeIf { old -> meant(others).let { it.label != old.label || it.role != old.role } }
}

/** The kinds the user has named, by name. */
internal fun List<WorkerEntity>.typed(): List<WorkerKind> = map { it.kind }.filter { it.own.isNotEmpty() }.distinct().sortedWith(WorkerKind.ORDER)

/** ViewModel for 042 Add worker / 043 Edit worker. Rate changes on edit go to rate history (053) instead of overwriting. */
@HiltViewModel
class WorkerFormViewModel @Inject constructor(
    handle: SavedStateHandle,
    private val repo: WorkforceRepository,
    private val projects: ProjectRepository,
    private val time: TimeSource,
) : ViewModel() {
    private val storing = Storing()
    private val kept = KeptForm(handle)
    private val editId = runCatching { handle.toRoute<S043EditWorker>().workerId }.getOrDefault(0L)
    private val presetContractor = runCatching { handle.toRoute<S042AddWorker>().contractorId }.getOrDefault(0L)
    private val presetAccount = runCatching { handle.toRoute<S042AddWorker>().accountId }.getOrDefault(0L)
    /** Added for one work: saving goes back to it. */
    val forWork = presetAccount > 0
    private val _s = MutableStateFlow(WorkerFormState(contractorId = presetContractor.takeIf { it > 0 }, accountId = presetAccount.takeIf { it > 0 }))
    val state = _s.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    val accounts = projects.observeActiveProject().flatMapLatest { p -> if (p == null) flowOf(emptyList()) else projects.observeAccounts(p.id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList<WorkAccountEntity>())
    /** The categories, to know who usually does the work that is chosen. */
    private val categories = projects.observeCategories().map { l -> l.associate { it.id to it.name } }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())
    /** Who usually does this work: "Tile mistri", "Tile helper" for tiles. Nobody in particular as long as no work is chosen. */
    val usual: StateFlow<List<WorkerKind>> = combine(_s, accounts, categories) { s, works, names -> works.firstOrNull { it.id == s.accountId }?.let { Trades.of(names[it.categoryId].orEmpty(), it.name) }.orEmpty() }.distinctUntilChanged().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val contractors = repo.observeContractors().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList<ContractorEntity>())
    val others = repo.observeWorkers().map { l -> l.filter { it.id != editId } }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList<WorkerEntity>())
    val today: LocalDate = time.today()
    init { viewModelScope.launch {
        load()
        kept.entries?.let { e -> _s.update { it.copy(name = e.text("name", it.name), kind = e["role"]?.takeIf { r -> r.isNotEmpty() }?.let { _ -> WorkerKind(e.choice("role", WorkerRole.MISTRI), e.text("trade", "")) }, own = e.text("own", it.own), ownLabour = e["ownLabour"]?.toBooleanStrictOrNull(), ownForAll = e.yes("ownForAll", it.ownForAll), basis = e.choice("basis", it.basis), dailyRate = e.text("dailyRate", it.dailyRate), hourlyRate = e.text("hourlyRate", it.hourlyRate), overtimeRate = e.text("overtimeRate", it.overtimeRate), phone = e.text("phone", it.phone),
            accountId = e.id("account"), contractorId = e.id("contractor"), notes = e.text("notes", it.notes), rateFrom = e.date("rateFrom") ?: it.rateFrom) } }
        kept.keep(viewModelScope, _s) { mapOf("name" to it.name, "role" to it.kind?.role?.name.orEmpty(), "trade" to it.kind?.own, "own" to it.own, "ownLabour" to it.ownLabour, "ownForAll" to it.ownForAll, "basis" to it.basis.name, "dailyRate" to it.dailyRate, "hourlyRate" to it.hourlyRate, "overtimeRate" to it.overtimeRate, "phone" to it.phone, "account" to it.accountId, "contractor" to it.contractorId, "notes" to it.notes, "rateFrom" to it.rateFrom) }
    } }

    private suspend fun load() {
        // New worker: the first rate defaults to the active project's start date (never in the future), else today.
        if (editId == 0L) {
            val start = projects.observeActiveProject().first()?.startEpochDay?.let(LocalDate::ofEpochDay)
            val from = start?.takeIf { !it.isAfter(today) } ?: today
            // For tiles a tile mistri is proposed, for plumbing a plumber.
            val first = if (!forWork) null else projects.account(presetAccount)?.let { a -> Trades.of(projects.category(a.categoryId)?.name.orEmpty(), a.name).first() }
            _s.update { (if (it.rateFrom == null) it.copy(rateFrom = from) else it).let { s -> if (first == null) s else s.copy(kind = first) } }
        }
        if (editId > 0) {
            val w = repo.worker(editId) ?: return
            val r = repo.rateOn(editId, time.today().toEpochDay())
            fun m(p: Long?) = if (p == null || p == 0L) "" else IndianFormat.rupees(Money(p), symbol = false)
            val today = time.today().toEpochDay()
            val primary = repo.observeWorkerAssignments(editId).first()
                .filter { it.fromEpochDay <= today && (it.toEpochDay ?: Long.MAX_VALUE) >= today }.maxByOrNull { it.fromEpochDay }?.workAccountId
            _s.value = WorkerFormState(w.name, w.kind.takeUnless { it == WorkerKind(WorkerRole.OTHER) }, w.wageBasis, dailyRate = m(r?.dailyRatePaise), hourlyRate = m(r?.hourlyRatePaise), overtimeRate = m(r?.overtimeRatePerHourPaise), phone = w.phone,
                accountId = primary, contractorId = w.contractorId, notes = w.notes, original = w, originalAccountId = primary)
        }
    }

    fun edit(f: (WorkerFormState) -> WorkerFormState) = _s.update(f)

    /** null: a name of their own. One that was typed before can then be corrected. */
    fun choose(k: WorkerKind?) = edit { s -> val old = s.kind?.takeIf { it.own.isNotEmpty() }; s.copy(kind = k, own = if (k == null && old != null) old.own else s.own, ownLabour = if (k == null && old != null) old.role.isLabour else s.ownLabour, errors = s.errors - "role") }

    fun save(onSaved: (Long) -> Unit) = viewModelScope.launch { storing.once("save") {
        val s = _s.value
        val daily = Money.parse(s.dailyRate); val hourly = if (s.hourlyRate.isBlank()) Money.ZERO else Money.parse(s.hourlyRate)
        val ot = if (s.overtimeRate.isBlank()) null else Money.parse(s.overtimeRate)
        val others = repo.observeWorkers().first().filter { it.id != editId }; val kind = s.meant(others); val renamed = s.renamed(others)?.takeIf { s.ownForAll }
        val errors = buildMap {
            if (s.kind == null && s.own.isBlank() && s.original?.kind != WorkerKind(WorkerRole.OTHER)) put("role", "Enter what they are called, e.g. Putty mistri")
            if (daily == null || !daily.isPositive) put("rate", "Enter a daily wage greater than ₹0")
            if (hourly == null || hourly.isNegative) put("hourly", "Enter a valid hourly rate")
            if (s.overtimeRate.isNotBlank() && (ot == null || ot.isNegative)) put("ot", "Enter a valid overtime rate")
            if (s.original == null && s.rateFrom != null && s.rateFrom.toEpochDay() > time.today().toEpochDay()) put("rateFrom", "The rate can't start in the future")
            if (s.basis == WageBasis.HOURLY && (hourly == null || !hourly.isPositive)) put("hourly", "Hourly workers need an hourly rate")
        }
        if (errors.isNotEmpty()) { _s.update { it.copy(errors = errors) }; return@launch }
        _s.update { it.copy(saving = true) }
        val today = time.today().toEpochDay()
        // Default overtime: daily wage / 8 per hour (a common site convention); editable.
        val otPaise = ot?.paise ?: (daily!!.paise / 8)
        val base = s.original ?: WorkerEntity(name = "", role = kind.role, createdAt = 0, updatedAt = 0)
        val result = repo.saveWorker(
            base.copy(name = s.name, role = kind.role, trade = kind.own, wageBasis = s.basis, phone = s.phone.trim(), contractorId = s.contractorId, notes = s.notes,
                joinedEpochDay = base.joinedEpochDay ?: today),
            RateHistoryEntity(workerId = 0, dailyRatePaise = daily!!.paise, hourlyRatePaise = hourly!!.paise, overtimeRatePerHourPaise = otPaise,
                effectiveFromEpochDay = (s.rateFrom?.toEpochDay() ?: today).coerceAtMost(today), reason = "Joining rate", createdAt = 0),
        )
        when (result) {
            is Outcome.Success -> {
                val id = result.value
                if (renamed != null) repo.renameKind(renamed, kind)
                if (s.original != null) {
                    val current = repo.rateOn(id, today)
                    if (current == null || current.dailyRatePaise != daily.paise || current.hourlyRatePaise != hourly.paise || current.overtimeRatePerHourPaise != otPaise) {
                        val r = repo.changeRate(id, daily.paise, hourly.paise, otPaise, today, "Edited from worker profile")
                        if (r is Outcome.Invalid) { _s.update { it.copy(errors = r.errors, saving = false) }; return@launch }
                    }
                }
                if (s.original == null) s.accountId?.let { repo.setPrimaryAccount(id, it, today) }
                else if (s.accountId != s.originalAccountId) repo.setPrimaryAccount(id, s.accountId, today)
                onSaved(id)
            }
            is Outcome.Invalid -> _s.update { it.copy(errors = result.errors, saving = false) }
            is Outcome.Failure -> _s.update { it.copy(errors = mapOf("name" to result.message), saving = false) }
        }
    } }
}


/** 042 — Add worker / 043 — Edit worker. */
@Composable
fun WorkerFormScreen(nav: NavController, editing: Boolean, vm: WorkerFormViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val accounts by vm.accounts.collectAsStateWithLifecycle()
    val contractors by vm.contractors.collectAsStateWithLifecycle(); val others by vm.others.collectAsStateWithLifecycle(); val usual by vm.usual.collectAsStateWithLifecycle(); val otherName = stringResource(R.string.kind_other)
    fun save() = vm.save { id -> if (editing || vm.forWork) nav.popBackStack() else nav.navigateReplacing(S044WorkerProfile(id)) }
    BlScreen(
        title = if (editing) "Edit worker" else "Add worker", onBack = { nav.popBackStack() },
        actions = { if (editing && s.original != null) BlIconButton("person_off", if (s.original?.isActive == false) "Reactivate worker" else "Deactivate worker") {
            s.original?.let { nav.navigate(S055WorkerDeactivateDialog(it.id)) }
        } },
        bottomBar = {
            if (editing) {
                BlButton("Cancel", Modifier.weight(1f), style = BlButtonStyle.SECONDARY) { nav.popBackStack() }
                BlButton(if (s.saving) "Saving…" else "Update", Modifier.weight(1f), enabled = !s.saving && s.original != null) { save() }
            } else BlButton(if (s.saving) "Saving…" else "Save Worker", Modifier.fillMaxWidth(), enabled = !s.saving) { save() }
        },
    ) {
        BlTextField(s.name, { v -> vm.edit { it.copy(name = v, errors = it.errors - "name") } }, label = "Full name", required = true, placeholder = "e.g. Ramesh Mistri", error = s.errors["name"])
        Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
            BlDropdown(listOf(null) + (usual + others.typed() + Trades.ALL + listOfNotNull(s.original?.kind?.takeIf { it.own.isNotEmpty() })).distinct(), s.kind, { if (it == null) otherName else if (it.key == WorkerRole.MISTRI.name) "Mistri (Mason)" else it.label }, vm::choose,
                Modifier.weight(1f), fieldLabel = "Role", placeholder = otherName, required = !editing)
            BlTextField(s.dailyRate, { v -> vm.edit { it.copy(dailyRate = v, errors = it.errors - "rate") } }, Modifier.weight(1f), label = "Daily wage (₹)", required = !editing,
                placeholder = "800", style = FieldStyle.MONO, keyboardType = KeyboardType.Decimal, error = s.errors["rate"])
        }
        if (usual.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(BlSpace.xs), verticalArrangement = Arrangement.spacedBy(BlSpace.xs)) { usual.forEach { k -> BlChip(k.label, s.kind == k) { vm.choose(k) } }; BlChip(otherName, s.kind == null) { vm.choose(null) } }
        if (s.kind == null) {
            BlTextField(s.own, { v -> vm.edit { it.copy(own = v.take(WorkerKind.LONGEST), errors = it.errors - "role") } }, label = stringResource(R.string.kind_name), required = true, placeholder = stringResource(R.string.kind_name_hint), error = s.errors["role"])
            Column(verticalArrangement = Arrangement.spacedBy(BlSpace.xs)) { BlFieldLabel(stringResource(R.string.kind_counts)); BlSegmented(listOf(true to stringResource(R.string.kind_labour), false to stringResource(R.string.kind_trade)), s.meant(others).role.isLabour, { v -> vm.edit { it.copy(ownLabour = v) } }) }
            s.renamed(others)?.let { old -> val same = others.count { it.kind == old }; if (same > 0) BlSwitchRow(stringResource(R.string.kind_all, old.label), s.ownForAll, { v -> vm.edit { it.copy(ownForAll = v) } }, subtitle = pluralStringResource(R.plurals.kind_all_hint, same, same)) }
        }
        BlSegmented(listOf(WageBasis.DAILY to "Daily wage", WageBasis.HOURLY to "Hourly"), s.basis, { v -> vm.edit { it.copy(basis = v) } })
        if (s.basis == WageBasis.HOURLY) BlTextField(s.hourlyRate, { v -> vm.edit { it.copy(hourlyRate = v, errors = it.errors - "hourly") } }, label = "Hourly rate (₹)", required = true,
            placeholder = "100", style = FieldStyle.MONO, keyboardType = KeyboardType.Decimal, suffix = "/hr", error = s.errors["hourly"])
        BlTextField(s.overtimeRate, { v -> vm.edit { it.copy(overtimeRate = v, errors = it.errors - "ot") } }, label = "Overtime rate (₹ per hour)",
            placeholder = Money.parse(s.dailyRate)?.let { IndianFormat.rupees(Money(it.paise / 8), symbol = false) } ?: "100",
            style = FieldStyle.MONO, keyboardType = KeyboardType.Decimal, suffix = "/hr", error = s.errors["ot"])
        if (!editing) BlDateField(s.rateFrom, { d -> vm.edit { it.copy(rateFrom = d, errors = it.errors - "rateFrom") } }, label = "Rate effective from",
            required = true, maxDate = vm.today, error = s.errors["rateFrom"])
        if (editing) BlText("A changed wage applies from today. Attendance already marked keeps the rate it captured; see rate history for past rates.",
            BlTheme.type.bodySm, color = BlTheme.colors.onSurfaceSecondary)
        BlTextField(s.phone, { v -> vm.edit { it.copy(phone = v, errors = it.errors - "phone") } }, label = "Phone number", placeholder = "+91 98765 43210", style = FieldStyle.MONO,
            keyboardType = KeyboardType.Phone, error = s.errors["phone"])
        BlDropdown(listOf<WorkAccountEntity?>(null) + accounts, accounts.firstOrNull { it.id == s.accountId }, { it?.label() ?: "Not assigned" },
            { v -> vm.edit { it.copy(accountId = v?.id) } }, fieldLabel = if (editing) "Primary work account" else "Assign to work account", placeholder = "Not assigned")
        BlDropdown(listOf<ContractorEntity?>(null) + contractors, contractors.firstOrNull { it.id == s.contractorId }, { it?.name ?: "Independent" },
            { v -> vm.edit { it.copy(contractorId = v?.id) } }, fieldLabel = "Contractor team", placeholder = "Independent")
        BlTextField(s.notes, { v -> vm.edit { it.copy(notes = v) } }, label = "Notes (offline only)", placeholder = "Skill notes, shift preference, emergency contact...", singleLine = false, minLines = 3)
    }
}

/** 055 — Worker deactivate dialog (or reactivate, for an inactive worker). Records stay in the ledger. */
@Composable
fun WorkerDeactivateDialog(nav: NavController, workerId: Long, vm: WorkforceViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val w = s.worker(workerId)
    var reason by rememberSaveable { mutableStateOf("") }
    val c = BlTheme.colors
    DialogFrame(onDismiss = { nav.popBackStack() }, icon = if (w?.isActive == false) "person_add" else "person_off") {
        if (w == null) { if (s.loaded) BlText("Worker not found", BlTheme.type.headlineSm) else BlSkeletonLine(); return@DialogFrame }
        val logged = WorkforceMath.loggedDays(s.factsOf(w.id))
        val paid = WorkforceMath.paid(s.payLinesOf(w.id))
        if (w.isActive) {
            BlText("Deactivate ${w.name}?", BlTheme.type.headlineSm)
            BlText("${w.name} will be hidden from daily attendance sheets. All ${IndianFormat.quantity(logged)} logged workdays and ${paid.inr()} payment records remain intact in the ledger.",
                BlTheme.type.bodyMd, color = c.onSurfaceSecondary)
            BlTextField(reason, { reason = it }, label = "Reason (optional)", placeholder = "e.g. Work finished, left site")
        } else {
            BlText("Reactivate ${w.name}?", BlTheme.type.headlineSm)
            BlText(listOfNotNull("${w.name} will appear on daily attendance sheets again.", w.deactivatedReason.takeIf { it.isNotBlank() }?.let { "Deactivated: $it" }).joinToString(" "),
                BlTheme.type.bodyMd, color = c.onSurfaceSecondary)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
            BlButton("Cancel", Modifier.weight(1f), style = BlButtonStyle.SECONDARY) { nav.popBackStack() }
            BlButton(if (w.isActive) "Deactivate" else "Reactivate", Modifier.weight(1f), style = if (w.isActive) BlButtonStyle.DANGER else BlButtonStyle.PRIMARY) {
                val deactivating = w.isActive
                vm.setActive(w.id, !deactivating, reason) {
                    if (!deactivating) nav.popBackStack()
                    else if (!nav.popBackStack<S041AllWorkersContractors>(inclusive = false)) {
                        nav.navigate(S041AllWorkersContractors) { popUpTo<S055WorkerDeactivateDialog> { inclusive = true } }
                    }
                }
            }
        }
    }
}

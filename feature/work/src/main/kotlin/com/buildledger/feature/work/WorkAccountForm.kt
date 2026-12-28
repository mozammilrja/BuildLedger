package com.buildledger.feature.work

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import com.buildledger.core.common.Outcome
import com.buildledger.core.data.repo.FinanceRepository
import com.buildledger.core.data.repo.ProjectRepository
import com.buildledger.core.data.repo.WorkforceRepository
import com.buildledger.core.database.entity.ContractorEntity
import com.buildledger.core.database.entity.WorkAccountEntity
import com.buildledger.core.database.entity.WorkCategoryEntity
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BlButton
import com.buildledger.core.designsystem.component.BlButtonStyle
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlConfirmDialog
import com.buildledger.core.designsystem.component.BlDropdown
import com.buildledger.core.designsystem.component.BlEmptyState
import com.buildledger.core.designsystem.component.BlIcon
import com.buildledger.core.designsystem.component.BlIconButton
import com.buildledger.core.designsystem.component.BlPickerField
import com.buildledger.core.designsystem.component.BlScreen
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.designsystem.component.BlTextField
import com.buildledger.core.designsystem.component.FieldStyle
import com.buildledger.core.finance.AccountSummary
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import com.buildledger.core.model.PricingMethod
import com.buildledger.core.model.Qty
import com.buildledger.core.model.WorkAccountStatus
import com.buildledger.core.navigation.NEW_CATEGORY
import com.buildledger.core.navigation.NEW_CONTRACTOR
import com.buildledger.core.navigation.S012CreateProject
import com.buildledger.core.navigation.S026AllConstructionWork
import com.buildledger.core.navigation.S028CustomWorkCategory
import com.buildledger.core.navigation.S029CreateWorkAccount
import com.buildledger.core.navigation.S030PricingMethodSelection
import com.buildledger.core.navigation.S031WorkOverview
import com.buildledger.core.navigation.S040EditWorkAccount
import com.buildledger.core.navigation.S048AddContractor
import com.buildledger.core.ui.KeptForm
import com.buildledger.core.ui.Storing
import com.buildledger.core.ui.inr
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Where the work happens: the whole project, a building, or one floor. */
data class ScopeOption(val buildingId: Long?, val floorId: Long?, val label: String)

data class AccountFormState(
    val loaded: Boolean = false,
    val noProject: Boolean = false,
    val projectId: Long = 0,
    val code: String = "",
    val name: String = "",
    val category: WorkCategoryEntity? = null,
    val pricing: PricingMethod = PricingMethod.AREA,
    val pricingChosen: Boolean = false,
    val rate: String = "",
    val unit: String = "",
    val amount: String = "",
    val quantity: String = "",
    val scope: ScopeOption? = null,
    val contractor: ContractorEntity? = null,
    val status: WorkAccountStatus = WorkAccountStatus.ACTIVE,
    val progress: String = "0",
    val notes: String = "",
    val errors: Map<String, String> = emptyMap(),
    val saving: Boolean = false,
    val original: WorkAccountEntity? = null,
)

/** The five pricing choices on 030. Volume and hourly accounts are shown under their nearest choice. */
enum class PricingChoice(val title: String, val subtitle: String, val pricing: PricingMethod) {
    AREA("Per square foot (sq ft)", "Area-based rate · e.g. ₹65/sq ft", PricingMethod.AREA),
    DAILY("Daily wages", "Attendance billable separately", PricingMethod.DAILY_WAGE),
    FIXED("Fixed-price contract", "Attendance included in contract", PricingMethod.FIXED),
    MILESTONE("Milestone-based contract", "Stage-wise payment schedule", PricingMethod.MILESTONE),
    UNIT("Running feet / Per point / Per kg", "Skirting, electrical, steel, plumbing", PricingMethod.QUANTITY);

    companion object {
        fun of(p: PricingMethod) = when (p) {
            PricingMethod.AREA -> AREA; PricingMethod.DAILY_WAGE, PricingMethod.HOURLY -> DAILY; PricingMethod.FIXED -> FIXED
            PricingMethod.MILESTONE -> MILESTONE; PricingMethod.QUANTITY, PricingMethod.VOLUME -> UNIT
        }
    }
}

internal val PricingMethod.isRateBased get() = this == PricingMethod.AREA || this == PricingMethod.VOLUME || this == PricingMethod.QUANTITY
internal val PricingMethod.isContract get() = this == PricingMethod.FIXED || this == PricingMethod.MILESTONE
internal fun defaultUnit(p: PricingMethod, current: String) = when (p) {
    PricingMethod.AREA -> "sq ft"; PricingMethod.VOLUME -> "cu ft"; PricingMethod.DAILY_WAGE -> "day"; PricingMethod.HOURLY -> "hour"
    PricingMethod.QUANTITY -> current.takeIf { it.isNotBlank() && it !in setOf("sq ft", "cu ft", "day", "hour", "lump sum", "milestone") } ?: "rft"
    else -> current
}

/**
 * Shared by 029 Create work account, 030 Pricing method selection (scoped to the 029/040 back-stack entry) and 040 Edit work account.
 */
@HiltViewModel
class WorkAccountFormViewModel @Inject constructor(
    handle: SavedStateHandle,
    private val projects: ProjectRepository,
    private val finance: FinanceRepository,
    private val workforce: WorkforceRepository,
) : ViewModel() {
    private val storing = Storing()
    private val kept = KeptForm(handle)
    private val editId: Long = handle.get<Long>("accountId") ?: 0L
    private val presetCategory: Long = handle.get<Long>("categoryId") ?: 0L
    val editing = editId > 0
    private val _s = MutableStateFlow(AccountFormState())
    val state: StateFlow<AccountFormState> = _s.asStateFlow()

    val categories = projects.observeCategories().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val contractors = workforce.observeContractors().map { l -> l.filter { it.isActive } }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    private val _scopes = MutableStateFlow<List<ScopeOption>>(emptyList())
    val scopes: StateFlow<List<ScopeOption>> = _scopes.asStateFlow()
    private val _summary = MutableStateFlow<AccountSummary?>(null)
    /** Live balance for the account being edited (040); null when creating. */
    val summary: StateFlow<AccountSummary?> = _summary.asStateFlow()

    private val ready: Job
    init {
        ready = viewModelScope.launch {
            projects.ensureDefaultCategories()
            val original = if (editing) projects.account(editId) else null
            val projectId = original?.projectId ?: projects.observeActiveProject().first()?.id
            if (projectId == null) { _s.update { it.copy(loaded = true, noProject = true) }; return@launch }
            val buildings = projects.observeProjectBuildings(projectId).first()
            val floors = projects.observeProjectFloors(projectId).first()
            val options = listOf(ScopeOption(null, null, "Entire project")) +
                buildings.flatMap { b ->
                    val bf = floors.filter { it.buildingId == b.id }
                    val prefix = if (buildings.size > 1) "${b.name} · " else ""
                    listOfNotNull(
                        if (bf.size > 1 || buildings.size > 1) ScopeOption(b.id, null, "$prefix${bf.joinToString(" + ") { it.name.removeSuffix(" Floor") }.ifBlank { b.name }}${if (bf.size > 1) " (${bf.size})" else ""}") else null,
                    ) + bf.map { f -> ScopeOption(b.id, f.id, "$prefix${f.name}") }
                }
            val original0 = original
            // Keep a free-text scope recorded earlier (e.g. "Ground + First") instead of silently replacing it on edit.
            val legacy = original0?.takeIf { it.buildingId == null && it.floorId == null && it.scopeLabel.isNotBlank() && options.none { o -> o.label == it.scopeLabel } }
                ?.let { ScopeOption(null, null, it.scopeLabel) }
            val allOptions = if (legacy != null) listOf(options.first(), legacy) + options.drop(1) else options
            _scopes.value = allOptions
            val contractorList = contractors.value.ifEmpty { workforce.observeContractors().first() }
            if (original != null) {
                val cat = projects.category(original.categoryId)
                _s.value = AccountFormState(
                    loaded = true, projectId = projectId, code = original.code, name = original.name, category = cat, pricing = original.pricing, pricingChosen = true,
                    rate = if (original.unitRatePaise > 0) IndianFormat.rupees(Money(original.unitRatePaise), symbol = false) else "",
                    unit = original.unit, amount = if (original.contractAmountPaise > 0) IndianFormat.rupees(Money(original.contractAmountPaise), symbol = false) else "",
                    quantity = original.estimatedQuantity?.stripTrailingZeros()?.toPlainString() ?: "",
                    scope = legacy ?: allOptions.firstOrNull { it.floorId == original.floorId && it.buildingId == original.buildingId }
                        ?: allOptions.firstOrNull { it.floorId == null && it.buildingId == original.buildingId } ?: allOptions.first(),
                    contractor = contractorList.firstOrNull { it.id == original.contractorId }, status = original.status,
                    progress = original.progressPercent.toString(), notes = original.notes, original = original,
                )
                viewModelScope.launch { finance.observeAccount(projectId, editId).collect { _summary.value = it } }
            } else {
                val cat = if (presetCategory > 0) projects.category(presetCategory) else null
                _s.value = AccountFormState(loaded = true, projectId = projectId, code = projects.nextAccountCode(projectId), scope = options.first())
                cat?.let(::setCategory)
            }
            kept.entries?.let { e ->
                val category = e.id("category")?.let { projects.category(it) }
                _s.update { it.copy(name = e.text("name", it.name), category = category, pricing = e.choice("pricing", it.pricing), pricingChosen = e.yes("pricingChosen", it.pricingChosen), rate = e.text("rate", it.rate), unit = e.text("unit", it.unit), amount = e.text("amount", it.amount), quantity = e.text("quantity", it.quantity),
                    scope = allOptions.firstOrNull { o -> o.buildingId == e.id("building") && o.floorId == e.id("floor") && o.label == e["scope"] } ?: it.scope, contractor = e.id("contractor")?.let { id -> contractorList.firstOrNull { c -> c.id == id } }, status = e.choice("status", it.status), progress = e.text("progress", it.progress), notes = e.text("notes", it.notes)) }
            }
            kept.keep(viewModelScope, _s) { mapOf("name" to it.name, "category" to it.category?.id, "pricing" to it.pricing.name, "pricingChosen" to it.pricingChosen, "rate" to it.rate, "unit" to it.unit, "amount" to it.amount, "quantity" to it.quantity, "building" to it.scope?.buildingId, "floor" to it.scope?.floorId, "scope" to it.scope?.label,
                "contractor" to it.contractor?.id, "status" to it.status.name, "progress" to it.progress, "notes" to it.notes) }
        }
    }

    fun edit(f: (AccountFormState) -> AccountFormState) = _s.update(f)

    fun setCategory(c: WorkCategoryEntity) = _s.update { s ->
        if (s.pricingChosen) s.copy(category = c, errors = s.errors - "category")
        else s.copy(category = c, pricing = c.defaultPricing, unit = c.defaultUnit.ifBlank { defaultUnit(c.defaultPricing, s.unit) }, errors = s.errors - "category")
    }

    /** A category the user has just added for this work. */
    fun takeCategory(id: Long) = viewModelScope.launch { ready.join(); projects.category(id)?.let(::setCategory) }
    /** The same for a contractor added from here. */
    fun takeContractor(id: Long) = viewModelScope.launch { ready.join(); workforce.contractor(id)?.let { k -> _s.update { it.copy(contractor = k) } } }

    fun setPricing(choice: PricingChoice) = _s.update { s ->
        val p = when {
            choice == PricingChoice.UNIT && s.pricing == PricingMethod.VOLUME -> PricingMethod.VOLUME
            choice == PricingChoice.DAILY && s.pricing == PricingMethod.HOURLY -> PricingMethod.HOURLY
            else -> choice.pricing
        }
        s.copy(pricing = p, pricingChosen = true, unit = defaultUnit(p, s.unit), errors = s.errors - "rate" - "amount")
    }

    fun save(onSaved: (Long) -> Unit) = viewModelScope.launch { storing.once("save") {
        val s = _s.value
        val errs = mutableMapOf<String, String>()
        if (s.name.isBlank()) errs["name"] = "Enter a work name, e.g. Plastering"
        val cat = s.category ?: run { errs["category"] = "Choose a category"; null }
        val rate = if (s.pricing.isRateBased) Money.parse(s.rate).also { if (it == null || !it.isPositive) errs["rate"] = "Enter the rate per ${s.unit.ifBlank { s.pricing.unitHint }}" } else null
        val amount = if (s.pricing.isContract && s.amount.isNotBlank()) Money.parse(s.amount).also { if (it == null || it.isNegative) errs["amount"] = "Enter a valid amount, e.g. 50,000" } else null
        if (s.pricing == PricingMethod.FIXED && (amount == null || !amount.isPositive)) errs["amount"] = "Enter the agreed contract amount"
        val qty = s.quantity.takeIf { it.isNotBlank() && s.pricing.isRateBased }?.let { t -> Qty.of(t).also { if (it == null || it.signum() <= 0) errs["quantity"] = "Enter a quantity greater than 0" } }
        if (s.pricing == PricingMethod.QUANTITY && s.unit.isBlank()) errs["unit"] = "Enter the unit, e.g. rft, point, kg"
        val progress = s.progress.toIntOrNull()
        if (progress == null || progress !in 0..100) errs["progress"] = "Enter 0–100"
        if (errs.isNotEmpty() || cat == null) { _s.update { it.copy(errors = errs) }; return@launch }
        _s.update { it.copy(saving = true) }
        val base = s.original ?: WorkAccountEntity(projectId = s.projectId, categoryId = cat.id, code = s.code, name = "", pricing = s.pricing, createdAt = 0, updatedAt = 0)
        val r = projects.saveAccount(base.copy(
            categoryId = cat.id, name = s.name.trim(), pricing = s.pricing,
            unitRatePaise = rate?.paise ?: 0, unit = if (s.pricing.isRateBased) s.unit.trim() else defaultUnit(s.pricing, s.unit),
            contractAmountPaise = amount?.paise ?: 0, estimatedQuantity = qty,
            buildingId = s.scope?.buildingId, floorId = s.scope?.floorId, scopeLabel = s.scope?.label ?: "",
            contractorId = s.contractor?.id, status = s.status, progressPercent = progress ?: 0, notes = s.notes.trim(),
        ))
        when (r) {
            is Outcome.Success -> onSaved(r.value)
            is Outcome.Invalid -> _s.update { it.copy(errors = r.errors, saving = false) }
            is Outcome.Failure -> _s.update { it.copy(errors = mapOf("name" to r.message), saving = false) }
        }
    } }

    fun archive(onDone: () -> Unit) = viewModelScope.launch { projects.setAccountStatus(editId, WorkAccountStatus.ARCHIVED); onDone() }
}

private fun pricingSummary(s: AccountFormState): String {
    val choice = PricingChoice.of(s.pricing)
    val rate = Money.parse(s.rate)?.takeIf { it.isPositive }
    val unit = s.unit.ifBlank { s.pricing.unitHint }
    return when {
        s.pricing.isRateBased && rate != null -> "${choice.title.substringBefore(" (")} (${rate.inr()}/$unit)"
        s.pricing == PricingMethod.VOLUME -> "Per cu ft"
        s.pricing == PricingMethod.HOURLY -> "Hourly wages"
        else -> choice.title
    }
}

/** The category made on 028, or the contractor added on 048, is taken at once. */
@Composable
private fun JustAdded(entry: NavBackStackEntry, vm: WorkAccountFormViewModel) {
    val contractor by entry.savedStateHandle.getStateFlow(NEW_CONTRACTOR, 0L).collectAsStateWithLifecycle()
    LaunchedEffect(contractor) { if (contractor > 0) { vm.takeContractor(contractor); entry.savedStateHandle[NEW_CONTRACTOR] = 0L } }
    val id by entry.savedStateHandle.getStateFlow(NEW_CATEGORY, 0L).collectAsStateWithLifecycle()
    LaunchedEffect(id) { if (id > 0) { vm.takeCategory(id); entry.savedStateHandle[NEW_CATEGORY] = 0L } }
}

/** The last line of the list of contractors: somebody who isn't in it yet. */
private val ANOTHER = ContractorEntity(id = -1, name = "", createdAt = 0, updatedAt = 0)

/** Fields common to 029 and 040. */
@Composable
private fun AccountFields(nav: NavController, vm: WorkAccountFormViewModel, s: AccountFormState, editing: Boolean) {
    val categories by vm.categories.collectAsStateWithLifecycle()
    val scopes by vm.scopes.collectAsStateWithLifecycle()
    val contractors by vm.contractors.collectAsStateWithLifecycle()
    val c = BlTheme.colors
    BlTextField(s.name, { v -> vm.edit { it.copy(name = v, errors = it.errors - "name") } }, label = "Work name", required = true, placeholder = "e.g. Plastering",
        error = s.errors["name"])
    if (s.code.isNotBlank()) BlText("Ledger code ${s.code} — shown as “Account ${s.code} — ${s.name.ifBlank { "…" }}”", BlTheme.type.bodySm, color = c.onSurfaceSecondary)
    val own = stringResource(R.string.cat_own_add)
    BlDropdown(listOf(null) + categories, s.category, { if (it == null) own else "${it.name} (${groupShort(it.groupName)})" }, { if (it == null) nav.navigate(S028CustomWorkCategory) else vm.setCategory(it) }, fieldLabel = "Category", error = s.errors["category"])
    BlPickerField(pricingSummary(s), label = "Pricing method", trailingIcon = "chevron_right") {
        nav.navigate(S030PricingMethodSelection(s.category?.id ?: 0))
    }
    when {
        s.pricing.isRateBased -> {
            Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
                BlTextField(s.rate, { v -> vm.edit { it.copy(rate = v, errors = it.errors - "rate") } }, Modifier.weight(1f),
                    label = "Rate per ${s.unit.ifBlank { s.pricing.unitHint }} (₹)", placeholder = "65", style = FieldStyle.MONO, keyboardType = KeyboardType.Decimal, error = s.errors["rate"])
                if (s.pricing == PricingMethod.QUANTITY) BlTextField(s.unit, { v -> vm.edit { it.copy(unit = v, errors = it.errors - "unit") } }, Modifier.weight(1f),
                    label = "Unit", placeholder = "rft / point / kg", error = s.errors["unit"])
            }
            Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
                BlDropdown(scopes, s.scope, { it.label }, { v -> vm.edit { it.copy(scope = v) } }, Modifier.weight(1f), fieldLabel = "Floor / Scope")
                BlTextField(s.quantity, { v -> vm.edit { it.copy(quantity = v, errors = it.errors - "quantity") } }, Modifier.weight(1f),
                    label = "Estimated qty (${s.unit.ifBlank { s.pricing.unitHint }})", placeholder = "2,809", style = FieldStyle.MONO, keyboardType = KeyboardType.Decimal,
                    error = s.errors["quantity"])
            }
            val rate = Money.parse(s.rate)
            val qty = Qty.of(s.quantity)
            if (rate != null && rate.isPositive && qty != null && qty.signum() > 0)
                BlText("Estimated amount ${rate.times(qty).inr()} · the actual cost follows verified measurements", BlTheme.type.bodySm, color = c.onSurfaceSecondary)
        }
        s.pricing.isContract -> Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
            BlDropdown(scopes, s.scope, { it.label }, { v -> vm.edit { it.copy(scope = v) } }, Modifier.weight(1f), fieldLabel = "Floor / Scope")
            BlTextField(s.amount, { v -> vm.edit { it.copy(amount = v, errors = it.errors - "amount") } }, Modifier.weight(1f),
                label = if (s.pricing == PricingMethod.FIXED) "Contract amount (₹)" else "Estimated amount (₹)", placeholder = "50,000", style = FieldStyle.MONO,
                keyboardType = KeyboardType.Decimal, error = s.errors["amount"])
        }
        else -> {
            BlDropdown(scopes, s.scope, { it.label }, { v -> vm.edit { it.copy(scope = v) } }, fieldLabel = "Floor / Scope")
            BlText("Cost comes from attendance at each worker's wage rate on the day.", BlTheme.type.bodySm, color = c.onSurfaceSecondary)
        }
    }
    val another = stringResource(R.string.work_add_contractor)
    BlDropdown(listOf<ContractorEntity?>(null) + contractors + ANOTHER, s.contractor, { k -> if (k === ANOTHER) another else k?.let { listOf(it.name, it.firmName).filter(String::isNotBlank).joinToString(" · ") } ?: "No contractor" },
        { v -> if (v === ANOTHER) nav.navigate(S048AddContractor) else vm.edit { it.copy(contractor = v) } }, fieldLabel = "Contractor (optional)", placeholder = "No contractor")
    if (editing) Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm), verticalAlignment = Alignment.Top) {
        BlDropdown(listOf(WorkAccountStatus.ACTIVE, WorkAccountStatus.PAUSED, WorkAccountStatus.COMPLETED), s.status,
            { if (it == WorkAccountStatus.ACTIVE) "In progress" else if (it == WorkAccountStatus.PAUSED) "On hold" else it.label },
            { v -> vm.edit { it.copy(status = v, progress = if (v == WorkAccountStatus.COMPLETED) "100" else it.progress) } }, Modifier.weight(1f), fieldLabel = "Status")
        BlTextField(s.progress, { v -> vm.edit { it.copy(progress = v.filter(Char::isDigit).take(3), errors = it.errors - "progress") } }, Modifier.weight(1f),
            label = "Work done", style = FieldStyle.MONO, keyboardType = KeyboardType.Number, suffix = "%", error = s.errors["progress"])
    }
    BlTextField(s.notes, { v -> vm.edit { it.copy(notes = v) } }, label = "Notes", placeholder = "Scope, terms or site remarks", singleLine = false, minLines = 2)
}

/** 029 — Create work account. */
@Composable
fun CreateWorkAccountScreen(nav: NavController, entry: NavBackStackEntry, vm: WorkAccountFormViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle(); JustAdded(entry, vm)
    BlScreen("Create work account", loading = !s.loaded, onBack = { nav.popBackStack() },
        bottomBar = if (s.noProject) null else ({
            BlButton(if (s.saving) "Creating…" else "Create Work Account", Modifier.fillMaxWidth(), enabled = s.loaded && !s.saving) {
                vm.save { id -> nav.navigate(S031WorkOverview(id)) { popUpTo<S029CreateWorkAccount> { inclusive = true } } }
            }
        })) {
        if (s.noProject) {
            BlEmptyState("architecture", "Create a project first", "Work accounts belong to a project.", primaryAction = "Create Project",
                onPrimary = { nav.navigate(S012CreateProject) })
            return@BlScreen
        }
        if (s.loaded) AccountFields(nav, vm, s, editing = false)
    }
}

/** 030 — Pricing method selection (returns to 029/040 with the choice applied). */
@Composable
fun PricingMethodSelectionScreen(nav: NavController, vm: WorkAccountFormViewModel) {
    val s by vm.state.collectAsStateWithLifecycle()
    val c = BlTheme.colors
    val selected = PricingChoice.of(s.pricing)
    BlScreen("Select pricing method", onBack = { nav.popBackStack() }) {
        Column(verticalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
            PricingChoice.entries.forEach { choice ->
                val sel = choice == selected
                BlCard(Modifier.fillMaxWidth(), onClick = { vm.setPricing(choice); nav.popBackStack() }, selected = sel, borderColor = if (sel) c.primary else c.border,
                    padding = PaddingValues(BlSpace.md)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            BlText(choice.title, BlTheme.type.titleSm)
                            BlText(choice.subtitle, BlTheme.type.bodySm, color = c.onSurfaceSecondary)
                        }
                        Spacer(Modifier.width(BlSpace.sm))
                        BlIcon(if (sel) "radio_button_checked" else "radio_button_unchecked", size = 22.dp, tint = if (sel) c.primary else c.onSurfaceSecondary)
                    }
                }
            }
        }
        if (s.pricing == PricingMethod.VOLUME || s.pricing == PricingMethod.HOURLY)
            BlText("This account is priced ${s.pricing.label.lowercase()}; it stays that way unless you pick another method.", BlTheme.type.bodySm, color = c.onSurfaceSecondary)
    }
}

/** 040 — Edit work account (archive from the top bar; archived accounts stay in all financial totals). */
@Composable
fun EditWorkAccountScreen(nav: NavController, entry: NavBackStackEntry, vm: WorkAccountFormViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle(); JustAdded(entry, vm)
    val summary by vm.summary.collectAsStateWithLifecycle()
    var archiveDialog by remember { mutableStateOf(false) }
    val c = BlTheme.colors
    BlScreen("Edit work account", loading = !s.loaded, onBack = { nav.popBackStack() },
        actions = { if (s.original != null) BlIconButton("archive", "Archive work account") { archiveDialog = true } },
        bottomBar = {
            BlButton("Cancel", Modifier.weight(1f), style = BlButtonStyle.SECONDARY) { nav.popBackStack() }
            BlButton(if (s.saving) "Saving…" else "Save Changes", Modifier.weight(1f), enabled = s.loaded && !s.saving) { vm.save { nav.popBackStack() } }
        }) {
        if (!s.loaded || s.original == null) return@BlScreen
        AccountFields(nav, vm, s, editing = true)
        summary?.let { sum ->
            BlTextField(sum.extras.inr(), {}, label = "Additional extras (₹)", style = FieldStyle.MONO, enabled = false)
            BlText("Approved extras are added from the Overview tab, so each one keeps its own date and description.", BlTheme.type.bodySm, color = c.onSurfaceSecondary)
        }
    }
    if (archiveDialog) {
        // Archiving only hides the account from day-to-day lists. Its costs, payments, dues and any overpayment stay in
        // every project total, report and reconciliation, so an open balance is shown as a reminder, not a blocker.
        val openNote = summary?.takeIf { !it.balance.isZero }?.let {
            if (it.balance.isPositive) " ${it.outstanding.inr()} is still due and stays in the project's dues." else " Its ${it.overpayment.inr()} overpayment stays flagged for verification."
        } ?: ""
        BlConfirmDialog(
            "Archive Account ${s.code}?",
            "It moves to the Archived filter on Construction work with all its history and remains in project totals.$openNote You can restore it at any time.",
            "Archive", icon = "archive", destructive = false,
            onConfirm = {
                archiveDialog = false
                vm.archive { if (!nav.popBackStack<S026AllConstructionWork>(inclusive = false)) nav.navigate(S026AllConstructionWork) { popUpTo<S040EditWorkAccount> { inclusive = true } } }
            },
            onDismiss = { archiveDialog = false },
        )
    }
}

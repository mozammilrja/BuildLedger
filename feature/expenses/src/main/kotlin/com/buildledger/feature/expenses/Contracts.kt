package com.buildledger.feature.expenses

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import androidx.navigation.toRoute
import com.buildledger.core.common.Outcome
import com.buildledger.core.common.TimeSource
import com.buildledger.core.data.repo.LedgerRepository
import com.buildledger.core.database.entity.ContractEntity
import com.buildledger.core.database.entity.ContractMilestoneEntity
import com.buildledger.core.database.entity.ContractorEntity
import com.buildledger.core.database.entity.WorkAccountEntity
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BadgeTone
import com.buildledger.core.designsystem.component.BlAlertBanner
import com.buildledger.core.designsystem.component.BlBadge
import com.buildledger.core.designsystem.component.BlBottomSheet
import com.buildledger.core.designsystem.component.BlButton
import com.buildledger.core.designsystem.component.BlButtonStyle
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlConfirmDialog
import com.buildledger.core.designsystem.component.BlDateField
import com.buildledger.core.designsystem.component.BlDivider
import com.buildledger.core.designsystem.component.BlDropdown
import com.buildledger.core.designsystem.component.BlEmptyState
import com.buildledger.core.designsystem.component.BlFieldLabel
import com.buildledger.core.designsystem.component.BlIconButton
import com.buildledger.core.designsystem.component.BlInfoNote
import com.buildledger.core.designsystem.component.BlKeyValue
import com.buildledger.core.designsystem.component.BlListScreen
import com.buildledger.core.designsystem.component.BlNavRow
import com.buildledger.core.designsystem.component.BlOverline
import com.buildledger.core.designsystem.component.BlScreen
import com.buildledger.core.designsystem.component.BlSectionHeader
import com.buildledger.core.designsystem.component.BlSegmented
import com.buildledger.core.designsystem.component.BlSkeletonLine
import com.buildledger.core.designsystem.component.BlSwitchRow
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.designsystem.component.BlTextField
import com.buildledger.core.designsystem.component.FieldStyle
import com.buildledger.core.finance.BalanceStatus
import com.buildledger.core.model.ContractStatus
import com.buildledger.core.model.ContractType
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import com.buildledger.core.model.OwnerType
import com.buildledger.core.model.PricingMethod
import com.buildledger.core.model.sumOfMoney
import com.buildledger.core.navigation.S048AddContractor
import com.buildledger.core.navigation.S073AddPayment
import com.buildledger.core.navigation.S096FixedContractsList
import com.buildledger.core.navigation.S097AddFixedContract
import com.buildledger.core.navigation.S098ContractDetail
import com.buildledger.core.navigation.S099EditContract
import com.buildledger.core.navigation.S100ContractMilestonesList
import com.buildledger.core.navigation.S101ExtraWorkVariationOrder
import com.buildledger.core.navigation.S104ContractTerminationDialog
import com.buildledger.core.ui.BlDialogFrame
import com.buildledger.core.ui.KeptForm
import com.buildledger.core.ui.Storing
import com.buildledger.core.ui.inr
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

private fun ContractType.short(): String = when (this) { ContractType.FIXED -> "Fixed Lump Sum"; ContractType.MILESTONE -> "Milestone Contract"; ContractType.ITEM_RATE -> "Rate Contract" }

/** "₹40,000 Paid • ₹10,000 Due" from the linked account's engine summary. */
private fun paidDue(c: ContractEntity, s: ExpensesSnapshot): String {
    val sum = s.summary(c.workAccountId) ?: return "Not linked to a work account"
    val tail = when (sum.status) {
        BalanceStatus.DUE -> "${sum.outstanding.inr()} Due"
        BalanceStatus.SETTLED -> "Settled"
        BalanceStatus.OVERPAID_PENDING -> "${sum.overpayment.inr()} overpaid (unverified)"
        BalanceStatus.OVERPAID_VERIFIED -> "${sum.overpayment.inr()} credit"
    }
    return "${sum.totalPaid.inr()} Paid • $tail"
}

// ------------------------------------------------------------------ 096

/** 096 — Contracts: each contract with the linked account's total (engine), paid and due; status badges. */
@Composable
fun ContractsListScreen(nav: NavController, vm: ExpensesViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val c = BlTheme.colors
    val list = s.contracts.sortedWith(compareBy<ContractEntity> { it.status == ContractStatus.TERMINATED || it.status == ContractStatus.COMPLETED }.thenBy { s.account(it.workAccountId)?.code ?: "~" })
    BlListScreen("Contracts", loading = !s.loaded, onBack = { nav.popBackStack() }, actions = { BlIconButton("add", "New contract", primary = true) { nav.navigate(S097AddFixedContract()) } }) {
        if (s.loaded && list.isEmpty()) item {
            BlEmptyState("handshake", "No contracts yet", "Record fixed-price or milestone contracts with your contractors and link them to a work account.",
                primaryAction = "New contract", onPrimary = { nav.navigate(S097AddFixedContract()) })
        }
        items(list, key = { it.id }) { ct ->
            val sum = s.summary(ct.workAccountId)
            val extras = sum?.extras ?: Money.ZERO
            val typeText = ct.type.short() + if (extras.isPositive) " + ${IndianFormat.rupeesCompact(extras)} Extras" else ""
            BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(BlSpace.md), onClick = { nav.navigate(S098ContractDetail(ct.id)) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end = BlSpace.sm)) {
                        BlText(contractTitle(ct, s), BlTheme.type.titleMd.copy(fontSize = BlTheme.type.titleSm.fontSize), maxLines = 1)
                        BlText("$typeText • ${paidDue(ct, s)}", BlTheme.type.bodySm, color = c.onSurfaceSecondary, maxLines = 2)
                    }
                    BlText((sum?.totalCost ?: Money(ct.amountPaise)).inr(), BlTheme.type.monoSm)
                }
                if (ct.status != ContractStatus.ACTIVE) BlBadge(ct.status.label, tone = if (ct.status == ContractStatus.TERMINATED) BadgeTone.ERROR else BadgeTone.NEUTRAL)
            }
        }
    }
}

// ------------------------------------------------------------------ 097 / 099

data class ContractFormState(
    val title: String = "",
    val contractor: ContractorEntity? = null,
    val type: ContractType = ContractType.FIXED,
    val value: String = "",
    val holdback: String = "",
    val account: WorkAccountEntity? = null,
    val start: LocalDate? = null,
    val end: LocalDate? = null,
    val scope: String = "",
    val terms: String = "",
    val coversLabour: Boolean = true,
    val status: ContractStatus = ContractStatus.ACTIVE,
    val milestones: List<MilestoneDraft> = emptyList(),
    val removed: List<ContractMilestoneEntity> = emptyList(),
    val errors: Map<String, String> = emptyMap(),
    val saving: Boolean = false,
    val original: ContractEntity? = null,
)

@HiltViewModel
class ContractFormViewModel @Inject constructor(
    handle: SavedStateHandle,
    data: ExpensesData,
    private val ledger: LedgerRepository,
    time: TimeSource,
) : ViewModel() {
    private val storing = Storing()
    private val kept = KeptForm(handle)
    private val presetAccount = runCatching { handle.toRoute<S097AddFixedContract>().accountId }.getOrDefault(0L)
    val contractId = runCatching { handle.toRoute<S099EditContract>().contractId }.getOrDefault(0L)
    val today: LocalDate = time.today()
    val snapshot = data.snapshot().stateIn(viewModelScope, SharingStarted.Eagerly, ExpensesSnapshot(today = today))
    private val _s = MutableStateFlow(ContractFormState())
    val state = _s.asStateFlow()

    init {
        viewModelScope.launch {
            val s = snapshot.first { it.loaded }; load(s)
            kept.entries?.let { e ->
                val rows = e.under("milestone.").entries.groupBy({ it.key.substringBefore('.').toInt() }, { it.key.substringAfter('.') to it.value }).toSortedMap().values.map { row -> val m = row.toMap(); MilestoneDraft(m["id"]?.toLongOrNull() ?: 0, m["title"].orEmpty(), m["amount"].orEmpty(), m["due"]?.toLongOrNull(), m["done"]?.toLongOrNull()) }
                val gone = e["removed"].orEmpty().split(',').mapNotNull { it.toLongOrNull() }.toSet()
                _s.update { it.copy(title = e.text("title", it.title), contractor = s.contractor(e.id("contractor")), type = e.choice("type", it.type), value = e.text("value", it.value), holdback = e.text("holdback", it.holdback), account = s.account(e.id("account")), start = e.date("start"), end = e.date("end"), scope = e.text("scope", it.scope), terms = e.text("terms", it.terms),
                    coversLabour = e.yes("coversLabour", it.coversLabour), status = e.choice("status", it.status), milestones = rows, removed = s.milestones(contractId).filter { m -> m.id in gone }) }
            }
            kept.keep(viewModelScope, _s) { f -> mapOf("title" to f.title, "contractor" to f.contractor?.id, "type" to f.type.name, "value" to f.value, "holdback" to f.holdback, "account" to f.account?.id, "start" to f.start, "end" to f.end, "scope" to f.scope, "terms" to f.terms, "coversLabour" to f.coversLabour, "status" to f.status.name, "removed" to f.removed.joinToString(",") { it.id.toString() }) +
                f.milestones.flatMapIndexed { i, m -> listOf("milestone.$i.id" to m.id, "milestone.$i.title" to m.title, "milestone.$i.amount" to m.amount, "milestone.$i.due" to m.dueEpochDay, "milestone.$i.done" to m.completedEpochDay) } }
        }
    }

    private fun load(s: ExpensesSnapshot) {
            if (contractId > 0) {
                val ct = s.contract(contractId) ?: return
                _s.value = ContractFormState(ct.title, s.contractor(ct.contractorId), ct.type, IndianFormat.rupees(Money(ct.amountPaise), symbol = false),
                    bpToPercent(ct.retentionPercentBp).takeIf { ct.retentionPercentBp > 0 } ?: "", s.account(ct.workAccountId),
                    ct.startEpochDay?.let(LocalDate::ofEpochDay), ct.endEpochDay?.let(LocalDate::ofEpochDay), ct.scope, ct.terms, ct.coversLabourAttendance, ct.status,
                    s.milestones(ct.id).map { MilestoneDraft(it.id, it.title, IndianFormat.rupees(Money(it.amountPaise), symbol = false), it.dueEpochDay, it.completedEpochDay) },
                    original = ct)
            } else if (presetAccount > 0) {
                val a = s.account(presetAccount)
                _s.update { it.copy(account = a, contractor = s.contractor(a?.contractorId), type = if (a?.pricing == PricingMethod.MILESTONE) ContractType.MILESTONE else ContractType.FIXED,
                    value = a?.contractAmountPaise?.takeIf { v -> v > 0 }?.let { v -> IndianFormat.rupees(Money(v), symbol = false) } ?: "") }
            }
    }

    fun edit(f: (ContractFormState) -> ContractFormState) = _s.update(f)
    fun addMilestone() = _s.update { it.copy(milestones = it.milestones + MilestoneDraft(), errors = it.errors - "milestones") }
    fun removeMilestone(i: Int) = _s.update { st ->
        val d = st.milestones[i]
        val orig = if (d.id > 0) snapshot.value.finance.ledger.milestones.firstOrNull { it.id == d.id } else null
        st.copy(milestones = st.milestones.filterIndexed { j, _ -> j != i }, removed = st.removed + listOfNotNull(orig), errors = emptyMap())
    }
    fun editMilestone(i: Int, f: (MilestoneDraft) -> MilestoneDraft) = _s.update { st -> st.copy(milestones = st.milestones.mapIndexed { j, d -> if (j == i) f(d) else d }, errors = st.errors - "m${i}_title" - "m${i}_amount" - "milestones") }

    fun save(onSaved: (Long) -> Unit) = viewModelScope.launch { storing.once("save") {
        val f = _s.value
        val value = Money.parse(f.value)
        val bp = percentToBp(f.holdback)
        val errors = buildMap {
            if (f.title.isBlank()) put("title", "Enter a contract title")
            if (f.contractor == null) put("contractor", "Choose the contractor")
            if (value == null || !value.isPositive) put("amount", "Enter the contract value")
            if (bp == null || bp !in 0..2000) put("retention", "Holdback must be between 0% and 20%")
            if (f.start != null && f.end != null && f.end < f.start) put("end", "End date must be after start")
            if (f.type == ContractType.MILESTONE) putAll(milestoneErrors(value, f.milestones))
        }
        if (errors.isNotEmpty()) { _s.update { it.copy(errors = errors) }; return@launch }
        val s = snapshot.value
        val c = (f.original ?: ContractEntity(projectId = s.projectId, title = "", type = f.type, amountPaise = 0, createdAt = 0, updatedAt = 0)).copy(
            workAccountId = f.account?.id, contractorId = f.contractor?.id, title = f.title.trim(), type = f.type, amountPaise = value!!.paise, retentionPercentBp = bp!!,
            startEpochDay = f.start?.toEpochDay(), endEpochDay = f.end?.toEpochDay(), coversLabourAttendance = f.coversLabour, scope = f.scope.trim(), terms = f.terms.trim(),
            status = if (f.original?.status == ContractStatus.TERMINATED) ContractStatus.TERMINATED else f.status,
        )
        val ms = if (f.type == ContractType.MILESTONE) f.milestones.map { d ->
            ContractMilestoneEntity(id = d.id, contractId = c.id, title = d.title.trim(), amountPaise = Money.parse(d.amount)!!.paise, dueEpochDay = d.dueEpochDay, completedEpochDay = d.completedEpochDay)
        } else null
        _s.update { it.copy(saving = true) }
        when (val r = ledger.saveContract(c, ms)) {
            is Outcome.Success -> { if (ms != null) f.removed.forEach { ledger.deleteMilestone(it) }; onSaved(r.value) }
            is Outcome.Invalid -> _s.update { it.copy(errors = r.errors, saving = false) }
            is Outcome.Failure -> _s.update { it.copy(errors = mapOf("title" to r.message), saving = false) }
        }
    } }
}

/** 097 — New contract / 099 — Edit contract: title, contractor, FIXED or MILESTONE, value, holdback, work account, dates, scope; milestones must sum to the value. */
@Composable
fun ContractFormScreen(nav: NavController, editing: Boolean, vm: ContractFormViewModel = hiltViewModel()) {
    val f by vm.state.collectAsStateWithLifecycle()
    val s by vm.snapshot.collectAsStateWithLifecycle()
    val c = BlTheme.colors
    val accounts: List<WorkAccountEntity?> = listOf<WorkAccountEntity?>(null) + (s.finance.activeWorkAccounts.map { it.first } + listOfNotNull(f.account)).distinctBy { it.id }
    val contractors = s.contractors.filter { it.isActive || it.id == f.contractor?.id }
    val onSaved: (Long) -> Unit = { id ->
        if (editing) nav.popBackStack() else nav.navigate(S098ContractDetail(id)) { popUpTo<S097AddFixedContract> { inclusive = true } }
    }
    BlScreen(
        title = if (editing) "Edit contract" else "New contract", onBack = { nav.popBackStack() },
        actions = { if (editing && f.original != null && f.original!!.status != ContractStatus.TERMINATED) BlIconButton("cancel", "Close contract") { nav.navigate(S104ContractTerminationDialog(vm.contractId)) } },
        bottomBar = {
            if (editing) {
                BlButton("Cancel", Modifier.weight(1f), style = BlButtonStyle.SECONDARY) { nav.popBackStack() }
                BlButton(if (f.saving) "Saving…" else "Update", Modifier.weight(1f), enabled = !f.saving) { vm.save(onSaved) }
            } else BlButton(if (f.saving) "Saving…" else "Create Contract", Modifier.fillMaxWidth(), enabled = !f.saving) { vm.save(onSaved) }
        },
    ) {
        if (f.original?.status == ContractStatus.TERMINATED) BlAlertBanner("Contract closed", "Reason: ${f.original!!.terminationReason.ifBlank { "—" }}. Payments stay on record.",
            tone = BadgeTone.NEUTRAL, icon = "gavel")
        BlTextField(f.title, { v -> vm.edit { it.copy(title = v, errors = it.errors - "title") } }, label = "Contract title", required = true,
            placeholder = "e.g. Main Electrical Wiring", error = f.errors["title"])
        BlDropdown(contractors, f.contractor, { it.name + if (it.firmName.isNotBlank()) " (${it.firmName})" else "" }, { v -> vm.edit { it.copy(contractor = v, errors = it.errors - "contractor") } },
            fieldLabel = "Contractor", required = true, error = f.errors["contractor"], placeholder = if (contractors.isEmpty()) "No contractors yet" else "Choose contractor")
        if (contractors.isEmpty()) BlButton("Add contractor", Modifier.fillMaxWidth(), style = BlButtonStyle.SECONDARY, icon = "person_add") { nav.navigate(S048AddContractor) }
        Column(verticalArrangement = Arrangement.spacedBy(BlSpace.xs)) {
            BlFieldLabel("Contract type")
            BlSegmented(listOf(ContractType.FIXED to "Fixed price", ContractType.MILESTONE to "Milestones"), if (f.type == ContractType.ITEM_RATE) ContractType.FIXED else f.type,
                { v -> vm.edit { it.copy(type = v, milestones = if (v == ContractType.MILESTONE && it.milestones.isEmpty()) listOf(MilestoneDraft()) else it.milestones, errors = emptyMap()) } })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
            BlTextField(f.value, { v -> vm.edit { it.copy(value = v, errors = it.errors - "amount" - "milestones") } }, Modifier.weight(1f), label = "Contract value (₹)", required = true,
                placeholder = "0", style = FieldStyle.MONO, keyboardType = KeyboardType.Decimal, error = f.errors["amount"])
            BlTextField(f.holdback, { v -> vm.edit { it.copy(holdback = v, errors = it.errors - "retention") } }, Modifier.weight(1f), label = "Holdback (%)", placeholder = "0",
                style = FieldStyle.MONO, keyboardType = KeyboardType.Decimal, error = f.errors["retention"])
        }
        if (f.type == ContractType.MILESTONE) MilestoneEditor(f, vm)
        BlDropdown(accounts, f.account, { it?.label() ?: "Not linked" }, { v -> vm.edit { it.copy(account = v) } }, fieldLabel = "Work account", placeholder = "Not linked")
        f.account?.let { a ->
            val other = s.contracts.firstOrNull { it.workAccountId == a.id && it.id != f.original?.id && it.status != ContractStatus.DRAFT }
            val priced = (a.pricing == PricingMethod.FIXED && f.type == ContractType.FIXED) || (a.pricing == PricingMethod.MILESTONE && f.type == ContractType.MILESTONE)
            when {
                other != null -> BlInfoNote("Account ${a.code} already has the contract \"${other.title}\". Its cost uses the first active contract.", icon = "warning")
                !priced -> BlInfoNote("Account ${a.code} is priced ${a.pricing.label.lowercase()}: its cost doesn't come from this contract's value. Change the account's pricing to use it.", icon = "info")
                else -> BlInfoNote("Account ${a.code}'s cost will be this contract's ${if (f.type == ContractType.MILESTONE) "milestones" else "value"}.", icon = "info")
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
            BlDateField(f.start, { d -> vm.edit { it.copy(start = d, errors = it.errors - "end") } }, Modifier.weight(1f), label = "Start date")
            BlDateField(f.end, { d -> vm.edit { it.copy(end = d, errors = it.errors - "end") } }, Modifier.weight(1f), label = "End date", error = f.errors["end"])
        }
        BlTextField(f.scope, { v -> vm.edit { it.copy(scope = v) } }, label = "Scope notes", singleLine = false, placeholder = "What's included")
        BlTextField(f.terms, { v -> vm.edit { it.copy(terms = v) } }, label = "Payment terms", singleLine = false, placeholder = "Optional")
        BlSwitchRow("Covers labour attendance", f.coversLabour, { v -> vm.edit { it.copy(coversLabour = v) } },
            subtitle = "Attendance on the linked account adds no wage cost (the contract price includes labour)")
        if (editing && f.original?.status != ContractStatus.TERMINATED) Column(verticalArrangement = Arrangement.spacedBy(BlSpace.xs)) {
            BlFieldLabel("Status")
            BlSegmented(listOf(ContractStatus.ACTIVE to "Active", ContractStatus.COMPLETED to "Completed"), if (f.status == ContractStatus.COMPLETED) ContractStatus.COMPLETED else ContractStatus.ACTIVE,
                { v -> vm.edit { it.copy(status = v) } })
        }
        f.errors.filterKeys { it !in setOf("title", "contractor", "amount", "retention", "end", "milestones") && !it.startsWith("m") }.values.firstOrNull()?.let {
            BlText(it, BlTheme.type.bodySm, color = c.error)
        }
    }
}

@Composable
private fun MilestoneEditor(f: ContractFormState, vm: ContractFormViewModel) {
    val c = BlTheme.colors
    val value = Money.parse(f.value)
    val sum = f.milestones.mapNotNull { Money.parse(it.amount) }.sumOfMoney { it }
    Column(verticalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
        BlSectionHeader("Milestones", action = "Add", onAction = vm::addMilestone)
        f.milestones.forEachIndexed { i, d ->
            BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(BlSpace.md), verticalSpacing = BlSpace.sm) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BlText("${i + 1}." + (Money.parse(d.amount)?.let { a -> if (value != null && value.isPositive) " ${shareOf(a, value)}" else "" } ?: ""), BlTheme.type.labelMd, Modifier.weight(1f).padding(end = BlSpace.sm))
                    if (d.completedEpochDay != null) BlBadge("Completed", tone = BadgeTone.SUCCESS)
                    else BlIconButton("delete", "Remove milestone") { vm.removeMilestone(i) }
                }
                BlTextField(d.title, { v -> vm.editMilestone(i) { it.copy(title = v) } }, placeholder = "e.g. Rough-in & sleeves", error = f.errors["m${i}_title"])
                BlTextField(d.amount, { v -> vm.editMilestone(i) { it.copy(amount = v) } }, placeholder = "Amount (₹)", style = FieldStyle.MONO,
                    keyboardType = KeyboardType.Decimal, error = f.errors["m${i}_amount"])
            }
        }
        BlKeyValue("Milestones total", "${sum.inr()} of ${(value ?: Money.ZERO).inr()}", valueColor = if (value != null && sum == value) c.success else c.warning)
        f.errors["milestones"]?.let { BlText(it, BlTheme.type.bodySm, color = c.error) }
    }
}

// ------------------------------------------------------------------ 098

/** 098 — Contract detail: value, paid and balance (engine), earned vs paid, milestones (→ 100), variations (→ 101), allocations, attachments. */
@Composable
fun ContractDetailScreen(nav: NavController, contractId: Long, vm: ExpensesViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val allocations by remember(contractId) { vm.allocations(contractId) }.collectAsStateWithLifecycle(emptyList())
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { vm.messages.collect { snack.showSnackbar(it) } }
    val c = BlTheme.colors
    val ct = s.contract(contractId)
    val a = s.account(ct?.workAccountId)
    val sum = s.summary(ct?.workAccountId)
    val subtitle = listOfNotNull(a?.let { acc -> s.categories.firstOrNull { it.id == acc.categoryId }?.name ?: acc.name }, s.contractor(ct?.contractorId)?.name).joinToString(" • ")
    BlScreen(
        title = a?.let { "Account ${it.code} contract" } ?: (ct?.title ?: "Contract"), loading = !s.loaded, subtitle = subtitle.ifBlank { null }, onBack = { nav.popBackStack() }, snackbar = snack,
        actions = { if (ct != null) BlIconButton("edit", "Edit contract") { nav.navigate(S099EditContract(ct.id)) } },
    ) {
        if (ct == null) {
            if (s.loaded) BlEmptyState("search_off", "Contract not found", "It may belong to another project.")
            return@BlScreen
        }
        if (ct.status == ContractStatus.TERMINATED) BlAlertBanner("Contract closed", "Reason: ${ct.terminationReason.ifBlank { "—" }}. Milestones are locked; payment records are kept.",
            tone = BadgeTone.NEUTRAL, icon = "gavel")
        val ms = s.milestones(ct.id)
        BlCard(Modifier.fillMaxWidth()) {
            BlOverline(if (ct.type == ContractType.MILESTONE) "Milestone contract value" else "Fixed contract value")
            BlText(Money(ct.amountPaise).inr(), BlTheme.type.displayLgMobile, maxLines = 1)
            BlDivider()
            if (sum != null) Row(Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f).padding(end = BlSpace.sm)) { BlOverline("Paid"); BlText(sum.totalPaid.inr(), BlTheme.type.monoMd, color = c.success) }
                Column(Modifier.weight(1f)) {
                    when (sum.status) {
                        BalanceStatus.OVERPAID_PENDING -> { BlOverline("Overpaid", color = c.warning); BlText(sum.overpayment.inr(), BlTheme.type.monoMd, color = c.warning) }
                        BalanceStatus.OVERPAID_VERIFIED -> { BlOverline("Credit"); BlText(sum.overpayment.inr(), BlTheme.type.monoMd, color = c.success) }
                        else -> { BlOverline("Balance due"); BlText(sum.outstanding.inr(), BlTheme.type.monoMd) }
                    }
                }
            } else BlText("Link a work account to track what has been paid against this contract.", BlTheme.type.bodySm, color = c.onSurfaceSecondary)
        }
        BlCard(Modifier.fillMaxWidth(), verticalSpacing = BlSpace.xs) {
            BlKeyValue("Type", ct.type.label, mono = false)
            BlKeyValue("Status", ct.status.label, mono = false)
            a?.let { BlKeyValue("Work account", it.label(), mono = false) }
            sum?.let {
                BlKeyValue("Account total (incl. extras)", it.totalCost.inr())
                if (ct.type == ContractType.MILESTONE) BlKeyValue("Earned (completed milestones)", it.milestonesEarned.inr())
                if (ct.type == ContractType.MILESTONE && it.milestonesEarned < it.totalPaid) BlText("Paid is ahead of completed work by ${(it.totalPaid - it.milestonesEarned).inr()}.", BlTheme.type.bodySm, color = c.warning)
            }
            if (ct.retentionPercentBp > 0) BlKeyValue("Holdback", "${bpToPercent(ct.retentionPercentBp)}% (${Money(ct.amountPaise).times(java.math.BigDecimal.valueOf(ct.retentionPercentBp.toLong(), 4)).inr()})")
            if (ct.startEpochDay != null || ct.endEpochDay != null) BlKeyValue("Dates", "${ct.startEpochDay?.let(IndianFormat::date) ?: "—"} – ${ct.endEpochDay?.let(IndianFormat::date) ?: "—"}")
            if (ct.scope.isNotBlank()) BlKeyValue("Scope", ct.scope, mono = false)
            if (ct.terms.isNotBlank()) BlKeyValue("Terms", ct.terms, mono = false)
        }
        val coverage = milestoneCoverage(sum?.totalPaid ?: Money.ZERO, ms)
        BlCard(Modifier.fillMaxWidth(), verticalSpacing = 0.dp) {
            BlNavRow(if (ms.isEmpty()) "Payment Milestones" else "Payment Milestones (${coverage.count { it.status == CoverageStatus.PAID }} / ${ms.size} Paid)",
                subtitle = if (ms.isEmpty()) "None yet" else "${ms.count { it.completedEpochDay != null }} of ${ms.size} complete") { nav.navigate(S100ContractMilestonesList(ct.id)) }
        }
        if (a != null) BlCard(Modifier.fillMaxWidth(), verticalSpacing = 0.dp) {
            val vos = s.extras(a.id)
            BlNavRow("Variation / Extra Work Orders", subtitle = if (vos.isEmpty()) "None yet" else "${vos.size} · ${(sum?.extras ?: Money.ZERO).inr()} approved") { nav.navigate(S101ExtraWorkVariationOrder(a.id)) }
        }
        if (allocations.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
            BlSectionHeader("Payment allocations")
            BlCard(Modifier.fillMaxWidth(), verticalSpacing = BlSpace.xs) {
                allocations.forEach { al ->
                    val p = s.finance.ledger.payments.firstOrNull { it.id == al.paymentId }
                    BlKeyValue("${ms.firstOrNull { it.id == al.milestoneId }?.title ?: "Milestone"} · ${p?.let { IndianFormat.date(it.epochDay) } ?: "#${al.paymentId}"}", Money(al.amountPaise).inr())
                }
            }
        }
        if (a != null && ct.status != ContractStatus.TERMINATED) BlButton("Record payment", Modifier.fillMaxWidth(), icon = "payments") { nav.navigate(S073AddPayment(accountId = a.id)) }
        AttachmentsSection(OwnerType.CONTRACT, ct.id, ct.projectId, nav, snack, ct.title)
    }
}

// ------------------------------------------------------------------ 100

/** 100 — Contract milestones: Paid / Part paid / Pending from the account's payments (oldest first), complete toggle, add or remove. */
@Composable
fun MilestonesScreen(nav: NavController, contractId: Long, vm: ExpensesViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { vm.messages.collect { snack.showSnackbar(it) } }
    val c = BlTheme.colors
    val ct = s.contract(contractId)
    val ms = s.milestones(contractId)
    val sum = s.summary(ct?.workAccountId)
    val locked = ct?.status == ContractStatus.TERMINATED
    var open by remember { mutableStateOf<ContractMilestoneEntity?>(null) }
    var adding by rememberSaveable { mutableStateOf(false) }
    val total = ms.sumOfMoney { Money(it.amountPaise) }
    BlListScreen(
        "Milestones", loading = !s.loaded, subtitle = ct?.let { "${s.account(it.workAccountId)?.let { a -> "Account ${a.code}" } ?: it.title} — ${Money(it.amountPaise).inr()}" },
        onBack = { nav.popBackStack() }, snackbar = snack,
        actions = { if (ct != null && !locked) BlIconButton("add", "Add milestone", primary = true) { adding = true } },
    ) {
        if (ct == null) { if (s.loaded) item { BlEmptyState("search_off", "Contract not found", "It may belong to another project.") }; return@BlListScreen }
        if (ms.isNotEmpty() && total != Money(ct.amountPaise)) item {
            BlAlertBanner("Milestones don't match the contract", "They add up to ${total.inr()}; the contract value is ${Money(ct.amountPaise).inr()}.", tone = BadgeTone.WARNING)
        }
        if (s.loaded && ms.isEmpty()) item {
            BlEmptyState("flag", "No milestones", "Split the contract into stages (for example rough-in, concealed piping, pressure test) to track completion and payment.",
                primaryAction = if (locked) null else "Add milestone", onPrimary = { adding = true })
        }
        val cov = milestoneCoverage(sum?.totalPaid ?: Money.ZERO, ms)
        items(cov, key = { it.milestone.id }) { mc ->
            val m = mc.milestone
            val n = ms.indexOf(m) + 1
            BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(BlSpace.md), onClick = { open = m }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end = BlSpace.sm), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.xs)) {
                            BlBadge(if (mc.status == CoverageStatus.PART_PAID) "Part paid ${mc.covered.inr()}" else mc.status.label,
                                tone = when (mc.status) { CoverageStatus.PAID -> BadgeTone.SUCCESS; CoverageStatus.PART_PAID, CoverageStatus.PENDING -> BadgeTone.WARNING })
                            if (m.completedEpochDay != null) BlBadge("Done ${IndianFormat.date(m.completedEpochDay!!)}")
                        }
                        BlText("$n. ${m.title} (${shareOf(Money(m.amountPaise), Money(ct.amountPaise))})", BlTheme.type.titleSm)
                        m.dueEpochDay?.let { BlText("Due ${IndianFormat.date(it)}", BlTheme.type.bodySm, color = c.onSurfaceSecondary) }
                    }
                    BlText(Money(m.amountPaise).inr(), BlTheme.type.monoSm)
                }
            }
        }
        if (ms.isNotEmpty()) item {
            BlInfoNote(if (sum == null) "Link the contract to a work account to see which milestones are paid." else
                "Paid status fills milestones in order from the account's total paid (${sum.totalPaid.inr()}). Completion is what you mark here.", icon = "info")
        }
    }
    open?.let { m ->
        var confirmRemove by remember(m) { mutableStateOf(false) }
        BlBottomSheet(m.title, { open = null }) {
            Column(Modifier.padding(horizontal = BlSpace.page), verticalArrangement = Arrangement.spacedBy(BlSpace.md)) {
                BlKeyValue("Amount", Money(m.amountPaise).inr())
                BlKeyValue("Completed", m.completedEpochDay?.let(IndianFormat::date) ?: "Not yet")
                if (locked) BlText("The contract is closed; milestones are locked.", BlTheme.type.bodyMd, color = c.onSurfaceSecondary)
                else {
                    BlButton(if (m.completedEpochDay == null) "Mark complete today" else "Mark not complete", Modifier.fillMaxWidth()) {
                        vm.setMilestoneComplete(m, m.completedEpochDay == null); open = null
                    }
                    if (m.completedEpochDay == null) BlButton("Remove milestone", Modifier.fillMaxWidth(), style = BlButtonStyle.OUTLINED, icon = "delete") { confirmRemove = true }
                }
            }
        }
        if (confirmRemove) BlConfirmDialog("Remove milestone?", "${m.title} (${Money(m.amountPaise).inr()}) is removed. For a milestone-priced account this lowers its cost.", "Remove",
            onConfirm = { vm.deleteMilestone(m) { confirmRemove = false; open = null } }, onDismiss = { confirmRemove = false })
    }
    if (adding && ct != null) {
        var title by rememberSaveable { mutableStateOf("") }
        var amount by rememberSaveable { mutableStateOf(IndianFormat.rupees((Money(ct.amountPaise) - total).coerceAtLeastZero(), symbol = false).takeIf { Money(ct.amountPaise) > total } ?: "") }
        var due by rememberSaveable { mutableStateOf<LocalDate?>(null) }
        BlBottomSheet("Add milestone", { adding = false }) {
            Column(Modifier.padding(horizontal = BlSpace.page), verticalArrangement = Arrangement.spacedBy(BlSpace.md)) {
                BlTextField(title, { title = it }, label = "Milestone", required = true, placeholder = "e.g. Pressure test & trim")
                BlTextField(amount, { amount = it }, label = "Amount (₹)", required = true, style = FieldStyle.MONO, keyboardType = KeyboardType.Decimal)
                BlDateField(due, { due = it }, label = "Due date")
                BlText("Unassigned: ${(Money(ct.amountPaise) - total).inr()}. Milestones should add up to the contract value.", BlTheme.type.bodySm, color = c.onSurfaceSecondary)
                BlButton("Add milestone", Modifier.fillMaxWidth()) {
                    val m = Money.parse(amount)
                    vm.addMilestone(ContractMilestoneEntity(contractId = ct.id, title = title.trim(), amountPaise = m?.paise ?: 0, dueEpochDay = due?.toEpochDay(), sortOrder = ms.size)) { adding = false }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ 104

/** 104 — Contract termination (dialog destination): reason required; `terminateContract` keeps every payment record. */
@Composable
fun ContractTerminationDialog(nav: NavController, contractId: Long, vm: ExpensesViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val c = BlTheme.colors
    val ct = s.contract(contractId)
    val sum = s.summary(ct?.workAccountId)
    var reason by rememberSaveable { mutableStateOf("") }
    BlDialogFrame(onDismiss = { nav.popBackStack() }, icon = "gavel", iconTint = c.warning) {
        if (ct == null) {
            if (s.loaded) BlText("Contract not found", BlTheme.type.headlineSm) else BlSkeletonLine()
            BlButton("Close", Modifier.fillMaxWidth(), style = BlButtonStyle.SECONDARY) { nav.popBackStack() }
            return@BlDialogFrame
        }
        val name = s.account(ct.workAccountId)?.let { "Account ${it.code}" } ?: ct.title
        BlText("Close $name contract?", BlTheme.type.headlineSm)
        BlText(buildString {
            if (sum != null && sum.outstanding.isPositive) append("${sum.outstanding.inr()} balance remains unpaid. ")
            append("Closing locks further milestones while preserving all ${(sum?.totalPaid ?: Money.ZERO).inr()} payment records.")
            if (sum != null && sum.outstanding.isPositive) append(" The balance stays due unless you record a deduction.")
        }, BlTheme.type.bodyMd, color = c.onSurfaceSecondary)
        BlTextField(reason, { reason = it }, label = "Reason", required = true, placeholder = "e.g. Work stopped; settled remaining scope separately")
        Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
            BlButton("Cancel", Modifier.weight(1f), style = BlButtonStyle.SECONDARY) { nav.popBackStack() }
            BlButton("Close", Modifier.weight(1f), style = BlButtonStyle.DANGER, enabled = reason.isNotBlank()) {
                vm.terminate(ct.id, reason) {
                    if (!nav.popBackStack<S096FixedContractsList>(inclusive = false)) {
                        nav.popBackStack<S098ContractDetail>(inclusive = true)
                        nav.navigate(S096FixedContractsList)
                    }
                }
            }
        }
    }
}

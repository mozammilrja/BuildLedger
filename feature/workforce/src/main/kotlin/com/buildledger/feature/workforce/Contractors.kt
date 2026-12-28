package com.buildledger.feature.workforce

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.toRoute
import com.buildledger.core.common.Outcome
import com.buildledger.core.data.repo.FinanceRepository
import com.buildledger.core.data.repo.WorkforceRepository
import com.buildledger.core.database.entity.ContractorEntity
import com.buildledger.core.database.entity.WorkAccountEntity
import com.buildledger.core.database.entity.kind
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BlAlertBanner
import com.buildledger.core.designsystem.component.BlBadge
import com.buildledger.core.designsystem.component.BlBottomSheet
import com.buildledger.core.designsystem.component.BlButton
import com.buildledger.core.designsystem.component.BlButtonStyle
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlDivider
import com.buildledger.core.designsystem.component.BlDropdown
import com.buildledger.core.designsystem.component.BlEmptyState
import com.buildledger.core.designsystem.component.BlIcon
import com.buildledger.core.designsystem.component.BlIconButton
import com.buildledger.core.designsystem.component.BlInfoNote
import com.buildledger.core.designsystem.component.BlKeyValue
import com.buildledger.core.designsystem.component.BlListCard
import com.buildledger.core.designsystem.component.BlListScreen
import com.buildledger.core.designsystem.component.BlNavRow
import com.buildledger.core.designsystem.component.BlOverline
import com.buildledger.core.designsystem.component.BlProgressBar
import com.buildledger.core.designsystem.component.BlScreen
import com.buildledger.core.designsystem.component.BlSectionHeader
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.designsystem.component.BlTextField
import com.buildledger.core.designsystem.component.FieldStyle
import com.buildledger.core.finance.AccountSummary
import com.buildledger.core.finance.FinancialEngine
import com.buildledger.core.finance.ProjectSummary
import com.buildledger.core.finance.WorkforceMath
import com.buildledger.core.model.ContractStatus
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import com.buildledger.core.model.PricingMethod
import com.buildledger.core.model.WorkAccountStatus
import com.buildledger.core.navigation.S031WorkOverview
import com.buildledger.core.navigation.S042AddWorker
import com.buildledger.core.navigation.S044WorkerProfile
import com.buildledger.core.navigation.NEW_CONTRACTOR
import com.buildledger.core.navigation.S029CreateWorkAccount
import com.buildledger.core.navigation.S040EditWorkAccount
import com.buildledger.core.navigation.S048AddContractor
import com.buildledger.core.navigation.S049EditContractor
import com.buildledger.core.navigation.S050ContractorProfile
import com.buildledger.core.navigation.S051ContractorWorkAssignments
import com.buildledger.core.navigation.S052ContractorSettlementSummary
import com.buildledger.core.navigation.S073AddPayment
import com.buildledger.core.navigation.S083SettleAccountBalance
import com.buildledger.core.navigation.navigateReplacing
import com.buildledger.core.ui.KeptForm
import com.buildledger.core.ui.Storing
import com.buildledger.core.ui.inr
import com.buildledger.core.ui.statusColor
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Trades offered on 048/049 (design options first). */
val TRADES = listOf("Plastering & Civil", "Tiles & Flooring", "Electrical", "Plumbing", "Painting", "Carpentry", "Fabrication", "Waterproofing", "Other")

/** Contract bases offered on 048 ("Per sq ft measurement", "Fixed lump sum", "Item-wise BOQ") plus the other pricing methods. */
val BASES: List<Pair<PricingMethod?, String>> = listOf(
    PricingMethod.AREA to "Per sq ft measurement", PricingMethod.FIXED to "Fixed lump sum", PricingMethod.QUANTITY to "Item-wise BOQ",
    PricingMethod.MILESTONE to "Milestone contract", PricingMethod.DAILY_WAGE to "Daily wage (labour supply)", null to "Not set",
)

fun basisLabel(p: PricingMethod?): String = BASES.firstOrNull { it.first == p }?.second ?: p?.label ?: "Not set"

/** Engine totals of a contractor's accounts: dues and overpayments summed separately, never offset. */
fun WorkforceSnapshot.contractorTotals(contractorId: Long): ProjectSummary = FinancialEngine.summarizeProject(contractorAccounts(contractorId).map { it.second })

/** "2,809 sq ft × ₹65 + ₹30,000 extras", "Fixed lump sum • Ground + First", "12.5 wage days". */
fun WorkforceSnapshot.basisText(a: WorkAccountEntity, sum: AccountSummary): String {
    val extras = if (sum.extras.isPositive) " + ${sum.extras.inr()} extras" else ""
    return when (a.pricing) {
        PricingMethod.AREA, PricingMethod.VOLUME, PricingMethod.QUANTITY ->
            "${IndianFormat.quantity(measured[a.id] ?: java.math.BigDecimal.ZERO)} ${a.unit.ifBlank { a.pricing.unitHint }} × ${Money(a.unitRatePaise).inr()}$extras"
        PricingMethod.FIXED -> listOf("Fixed lump sum", a.scopeLabel).filter(String::isNotBlank).joinToString(" • ") + extras
        PricingMethod.MILESTONE -> "Milestones • ${sum.milestonesEarned.inr()} earned$extras"
        PricingMethod.DAILY_WAGE, PricingMethod.HOURLY -> "${IndianFormat.quantity(sum.wages?.totalDays ?: java.math.BigDecimal.ZERO)} wage days$extras"
    }
}

// ---------------------------------------------------------------- 047 All contractors

/** 047 — All contractors list with engine totals per contractor (active project). */
@Composable
fun AllContractorsScreen(nav: NavController, vm: WorkforceViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val c = BlTheme.colors
    val accountsTotal = s.contractors.sumOf { s.contractorAccounts(it.id).size }
    BlListScreen(
        title = "Contractors", loading = !s.loaded,
        subtitle = "${s.contractors.count { it.isActive }} active • $accountsTotal work account${if (accountsTotal == 1) "" else "s"}",
        onBack = { nav.popBackStack() },
        actions = { BlIconButton("add", "Add contractor", primary = true) { nav.navigate(S048AddContractor) } },
    ) {
        if (s.loaded && s.contractors.isEmpty()) item {
            BlEmptyState("engineering", "No contractors yet", "Add plastering, tiling, plumbing or electrical contractors, then link them to work accounts.",
                primaryAction = "Add contractor", onPrimary = { nav.navigate(S048AddContractor) })
        }
        items(s.contractors, key = { it.id }) { k ->
            val accounts = s.contractorAccounts(k.id)
            val t = s.contractorTotals(k.id)
            BlCard(Modifier.fillMaxWidth(), onClick = { nav.navigate(S050ContractorProfile(k.id)) }, padding = PaddingValues(BlSpace.md), verticalSpacing = BlSpace.sm) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        BlText(k.name, BlTheme.type.titleMd, maxLines = 1)
                        BlText(listOfNotNull(k.trade.ifBlank { null }, if (accounts.isEmpty()) (k.contactPerson.ifBlank { null } ?: "No work assigned") else "${accounts.size} account${if (accounts.size == 1) "" else "s"}",
                            if (!k.isActive) "Inactive" else null).joinToString(" • "), BlTheme.type.bodySm, color = c.onSurfaceSecondary, maxLines = 1)
                    }
                    BlIcon("chevron_right", size = 18.dp, tint = c.onSurfaceSecondary)
                }
                BlDivider()
                if (accounts.isNotEmpty()) {
                    FigureRow(listOf(Triple("Total", t.totalCost.inr(), null), Triple("Paid", t.totalPaid.inr(), c.success), Triple("Due", t.grossDues.inr(), null)))
                    if (t.unverifiedOverpayment.isPositive) BlText("Overpaid ${t.unverifiedOverpayment.inr()} (unverified), shown separately", BlTheme.type.bodySm, color = c.warning)
                } else {
                    val draft = s.finance.ledger.contracts.firstOrNull { it.contractorId == k.id }
                    val paid = WorkforceMath.paid(FinanceRepository.recipientLines(s.finance, com.buildledger.core.finance.Recipient.contractor(k.id)))
                    FigureRow(listOf(Triple("Basis", basisLabel(k.defaultPricing), null), Triple("Paid", paid.inr(), null),
                        Triple("Status", if (draft?.status == ContractStatus.DRAFT) "Quoted" else draft?.status?.label ?: "No contract", null)))
                }
            }
        }
    }
}

// ---------------------------------------------------------------- 048 / 049 Contractor form

data class ContractorFormState(
    val name: String = "", val trade: String = "", val contact: String = "", val phone: String = "", val basis: PricingMethod? = PricingMethod.AREA,
    val errors: Map<String, String> = emptyMap(), val saving: Boolean = false, val original: ContractorEntity? = null,
)

@HiltViewModel
class ContractorFormViewModel @Inject constructor(handle: SavedStateHandle, private val repo: WorkforceRepository) : ViewModel() {
    private val storing = Storing()
    private val kept = KeptForm(handle)
    private val editId = runCatching { handle.toRoute<S049EditContractor>().contractorId }.getOrDefault(0L)
    private val _s = MutableStateFlow(ContractorFormState())
    val state = _s.asStateFlow()

    init {
        viewModelScope.launch {
            if (editId > 0) repo.contractor(editId)?.let { k -> _s.value = ContractorFormState(k.name, k.trade, k.contactPerson, k.phone, k.defaultPricing, original = k) }
            kept.entries?.let { e -> _s.update { it.copy(name = e.text("name", it.name), trade = e.text("trade", it.trade), contact = e.text("contact", it.contact), phone = e.text("phone", it.phone), basis = e["basis"]?.let { n -> PricingMethod.entries.firstOrNull { b -> b.name == n } }) } }
            kept.keep(viewModelScope, _s) { mapOf("name" to it.name, "trade" to it.trade, "contact" to it.contact, "phone" to it.phone, "basis" to it.basis?.name) }
        }
    }

    fun edit(f: (ContractorFormState) -> ContractorFormState) = _s.update(f)

    fun save(onSaved: (Long) -> Unit) = viewModelScope.launch { storing.once("save") {
        val s = _s.value
        val adding = s.original == null
        val errors = buildMap {
            if (s.name.isBlank()) put("name", "Enter the contractor or firm name")
            if (adding && s.trade.isBlank()) put("trade", "Choose a trade")
        }
        if (errors.isNotEmpty()) { _s.update { it.copy(errors = errors) }; return@launch }
        _s.update { it.copy(saving = true) }
        val base = s.original ?: ContractorEntity(name = "", createdAt = 0, updatedAt = 0)
        when (val r = repo.saveContractor(base.copy(name = s.name.trim(), trade = s.trade, contactPerson = s.contact.trim(), phone = s.phone.trim(), defaultPricing = s.basis))) {
            is Outcome.Success -> onSaved(r.value)
            is Outcome.Invalid -> _s.update { it.copy(errors = r.errors, saving = false) }
            is Outcome.Failure -> _s.update { it.copy(errors = mapOf("name" to r.message), saving = false) }
        }
    } }
}

/** 048 — Add contractor / 049 — Edit contractor. */
@Composable
fun ContractorFormScreen(nav: NavController, editing: Boolean, vm: ContractorFormViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    fun save() = vm.save { id ->
        val asked = nav.previousBackStackEntry?.takeIf { !editing && (it.destination.hasRoute(S029CreateWorkAccount::class) || it.destination.hasRoute(S040EditWorkAccount::class)) }
        asked?.savedStateHandle?.set(NEW_CONTRACTOR, id)
        if (editing || asked != null) nav.popBackStack() else nav.navigateReplacing(S050ContractorProfile(id))
    }
    BlScreen(
        title = if (editing) "Edit contractor" else "Add contractor", onBack = { nav.popBackStack() },
        bottomBar = {
            if (editing) {
                BlButton("Cancel", Modifier.weight(1f), style = BlButtonStyle.SECONDARY) { nav.popBackStack() }
                BlButton(if (s.saving) "Saving…" else "Save Changes", Modifier.weight(1f), enabled = !s.saving && s.original != null) { save() }
            } else BlButton(if (s.saving) "Saving…" else "Save Contractor", Modifier.fillMaxWidth(), enabled = !s.saving) { save() }
        },
    ) {
        BlTextField(s.name, { v -> vm.edit { it.copy(name = v, errors = it.errors - "name") } }, label = "Contractor / Firm name", required = true,
            placeholder = "e.g. Mohan Civil Contractors", error = s.errors["name"])
        val trades = (TRADES + listOfNotNull(s.trade.ifBlank { null })).distinct()
        BlDropdown(trades, s.trade.ifBlank { null }, { it }, { v -> vm.edit { it.copy(trade = v, errors = it.errors - "trade") } },
            fieldLabel = "Trade / Specialty", required = !editing, error = s.errors["trade"])
        BlTextField(s.contact, { v -> vm.edit { it.copy(contact = v) } }, label = "Contact person", placeholder = "e.g. Mohanlal Sharma")
        BlTextField(s.phone, { v -> vm.edit { it.copy(phone = v, errors = it.errors - "phone") } }, label = "Phone number",
            placeholder = "+91 98110 22334", style = FieldStyle.MONO, keyboardType = KeyboardType.Phone, error = s.errors["phone"])
        BlDropdown(BASES, BASES.firstOrNull { it.first == s.basis }, { it.second }, { v -> vm.edit { it.copy(basis = v.first) } }, fieldLabel = "Default contract basis")
        s.errors["gstin"]?.let { BlText(it, BlTheme.type.bodySm, color = BlTheme.colors.error) }
    }
}

// ---------------------------------------------------------------- 050 Contractor profile

/** 050 — Contractor profile: outstanding balance and totals across their accounts (engine), links to 051/052, team. */
@Composable
fun ContractorProfileScreen(nav: NavController, contractorId: Long, vm: WorkforceViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val c = BlTheme.colors
    val k = s.contractors.firstOrNull { it.id == contractorId }
    val accounts = s.contractorAccounts(contractorId)
    val t = s.contractorTotals(contractorId)
    val team = s.workers.filter { it.contractorId == contractorId }
    BlScreen(
        title = k?.name ?: "Contractor", loading = !s.loaded,
        subtitle = listOfNotNull(k?.trade?.ifBlank { null }, k?.contactPerson?.ifBlank { null }).joinToString(" • "),
        onBack = { nav.popBackStack() },
        actions = { if (k != null) BlIconButton("edit", "Edit contractor") { nav.navigate(S049EditContractor(contractorId)) } },
    ) {
        if (k == null) { if (s.loaded) BlEmptyState("engineering", "Contractor not found", "This contractor may have been removed."); return@BlScreen }
        BlCard(Modifier.fillMaxWidth()) {
            BlOverline("Outstanding balance")
            BlText(t.grossDues.inr(), BlTheme.type.displayLgMobile)
            BlDivider()
            FigureRow(listOf(Triple("Contract", t.totalCost.inr(), null), Triple("Paid", t.totalPaid.inr(), c.success),
                Triple("Accounts", "${accounts.count { it.first.status != WorkAccountStatus.COMPLETED }} Active", null)))
        }
        if (t.unverifiedOverpayment.isPositive) BlAlertBanner("Unverified overpayment: ${t.unverifiedOverpayment.inr()}",
            "Shown separately; it is not set against dues on this contractor's other accounts.", onClick = { nav.navigate(S052ContractorSettlementSummary(contractorId)) })
        BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = BlSpace.md, vertical = BlSpace.xs), verticalSpacing = 0.dp) {
            BlNavRow("Assigned Work Accounts", icon = "assignment",
                subtitle = accounts.joinToString(" & ") { (a, sum) -> "Account ${a.code} (${sum.totalCost.inr()})" }.ifBlank { "No work accounts linked yet" }) {
                nav.navigate(S051ContractorWorkAssignments(contractorId))
            }
        }
        BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = BlSpace.md, vertical = BlSpace.xs), verticalSpacing = 0.dp) {
            BlNavRow("Settlement & Balance Breakdown", icon = "account_balance", subtitle = "Itemized payables & final settlement") {
                nav.navigate(S052ContractorSettlementSummary(contractorId))
            }
        }
        BlCard(Modifier.fillMaxWidth(), verticalSpacing = BlSpace.xs) {
            BlKeyValue("Phone", k.phone.ifBlank { "—" })
            BlKeyValue("Default basis", basisLabel(k.defaultPricing), mono = false)
            if (k.gstin.isNotBlank()) BlKeyValue("GSTIN", k.gstin)
        }
        BlSectionHeader("Team (${team.size})", action = "Add", onAction = { nav.navigate(S042AddWorker(contractorId)) })
        if (team.isEmpty()) BlText("Workers you add under this contractor appear here.", BlTheme.type.bodySm, color = c.onSurfaceSecondary)
        team.forEach { w ->
            BlListCard(w.name, subtitle = listOf(w.kind.label, rateText(s.rateOn(w.id))).joinToString(" • "), avatarName = w.name,
                badge = if (!w.isActive) ({ BlBadge("Inactive") }) else null, onClick = { nav.navigate(S044WorkerProfile(w.id)) })
        }
    }
}

// ---------------------------------------------------------------- 051 Work assignments

/** 051 — Contractor work assignments: each linked account with its basis, progress, total and balance (engine). */
@Composable
fun ContractorAssignmentsScreen(nav: NavController, contractorId: Long, vm: WorkforceViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val c = BlTheme.colors
    val accounts = s.contractorAccounts(contractorId)
    BlListScreen("Work assignments", loading = !s.loaded, subtitle = s.contractors.firstOrNull { it.id == contractorId }?.name, onBack = { nav.popBackStack() }) {
        if (s.loaded && accounts.isEmpty()) item {
            BlEmptyState("assignment", "No work assigned", "Choose this contractor on a work account (create or edit work) to see it here.")
        }
        items(accounts, key = { it.first.id }) { (a, sum) ->
            BlCard(Modifier.fillMaxWidth(), onClick = { nav.navigate(S031WorkOverview(a.id)) }, padding = PaddingValues(BlSpace.md), verticalSpacing = BlSpace.sm) {
                Row(verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f).padding(end = BlSpace.sm)) {
                        BlText(a.label(), BlTheme.type.titleMd, maxLines = 2)
                        BlText(s.basisText(a, sum), BlTheme.type.monoSm, color = c.onSurfaceSecondary, maxLines = 2)
                    }
                    BlText("${a.progressPercent}%", BlTheme.type.monoSm)
                }
                BlProgressBar(a.progressPercent / 100f, height = 6.dp)
                Row {
                    BlText("Total: ${sum.totalCost.inr()}", BlTheme.type.monoSm, Modifier.weight(1f).padding(end = BlSpace.sm), color = c.onSurfaceSecondary)
                    BlText(if (sum.overpayment.isPositive) "Overpaid: ${sum.overpayment.inr()}" else "Due: ${sum.outstanding.inr()}", BlTheme.type.monoSm, color = sum.statusColor())
                }
            }
        }
    }
}

// ---------------------------------------------------------------- 052 Settlement summary

/** 052 — Contractor settlement summary: per-account cost, total paid, remaining due; overpayment shown apart, never netted. */
@Composable
fun ContractorSettlementScreen(nav: NavController, contractorId: Long, vm: WorkforceViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val c = BlTheme.colors
    val accounts = s.contractorAccounts(contractorId)
    val t = s.contractorTotals(contractorId)
    val due = accounts.filter { it.second.outstanding.isPositive }
    var pick by remember { mutableStateOf(false) }
    fun settle(accountId: Long) = nav.navigateOr(S083SettleAccountBalance(accountId), S073AddPayment(accountId = accountId))
    BlScreen(
        "Settlement summary", loading = !s.loaded, subtitle = s.contractors.firstOrNull { it.id == contractorId }?.name, onBack = { nav.popBackStack() },
        bottomBar = {
            BlButton(if (due.isEmpty()) "Nothing due" else "Log Settlement Payment", Modifier.fillMaxWidth(), enabled = due.isNotEmpty()) {
                if (due.size == 1) settle(due.first().first.id) else pick = true
            }
        },
    ) {
        HeroCard("Net payable balance", t.grossDues.inr(),
            caption = "Across ${accounts.count { it.first.status != WorkAccountStatus.COMPLETED }} active work account${if (accounts.size == 1) "" else "s"}")
        if (accounts.isEmpty()) { if (s.loaded) BlText("No work accounts are linked to this contractor yet.", BlTheme.type.bodyMd, color = c.onSurfaceSecondary); return@BlScreen }
        BlCard(Modifier.fillMaxWidth(), verticalSpacing = BlSpace.sm) {
            accounts.forEach { (a, sum) -> BlKeyValue("Account ${a.code} — ${a.name}", sum.totalCost.inr(), mono = true) }
            BlDivider()
            BlKeyValue("Total Paid to Date", "−" + t.totalPaid.inr(), valueColor = c.success)
            BlDivider()
            BlKeyValue("Remaining Due", t.grossDues.inr(), emphasis = true)
            if (t.unverifiedOverpayment.isPositive) BlKeyValue("Overpaid, pending verification", t.unverifiedOverpayment.inr(), valueColor = c.warning)
            if (t.verifiedCredit.isPositive) BlKeyValue("Verified credit", t.verifiedCredit.inr(), valueColor = c.success)
        }
        if (accounts.size > 1) {
            BlSectionHeader("Per account")
            accounts.forEach { (a, sum) ->
                BlListCard(a.label(), subtitle = "Paid ${sum.totalPaid.inr()} of ${sum.totalCost.inr()}",
                    trailing = if (sum.overpayment.isPositive) "−" + sum.overpayment.inr() else sum.outstanding.inr(), trailingCaption = sum.status.label,
                    trailingColor = sum.statusColor(), onClick = { nav.navigate(S031WorkOverview(a.id)) })
            }
        }
        val unlinked = WorkforceMath.paid(FinanceRepository.recipientLines(s.finance, com.buildledger.core.finance.Recipient.contractor(contractorId), onlyUnlinked = true))
        if (unlinked.isPositive) BlInfoNote("${unlinked.inr()} was paid to this contractor without a work account, so it is not in any balance above.", icon = "info")
        if (t.unverifiedOverpayment.isPositive) BlInfoNote("An overpayment on one account is never set against dues on another. Verify or recover it on that account.", icon = "info")
    }
    if (pick) BlBottomSheet("Settle which account?", onDismiss = { pick = false }) {
        Column(Modifier.padding(horizontal = BlSpace.page), verticalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
            due.forEach { (a, sum) -> BlListCard(a.label(), trailing = sum.outstanding.inr(), trailingCaption = "Due") { pick = false; settle(a.id) } }
        }
    }
}

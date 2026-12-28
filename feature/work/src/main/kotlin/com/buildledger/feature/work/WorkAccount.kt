package com.buildledger.feature.work

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.buildledger.core.common.Outcome
import com.buildledger.core.common.TimeSource
import com.buildledger.core.data.repo.MaterialUse
import com.buildledger.core.data.repo.FinanceRepository
import com.buildledger.core.data.repo.LedgerRepository
import com.buildledger.core.data.repo.MaterialRepository
import com.buildledger.core.data.repo.ProjectLedger
import com.buildledger.core.data.repo.ProjectRepository
import com.buildledger.core.data.repo.SiteRepository
import com.buildledger.core.data.repo.VaultRepository
import com.buildledger.core.data.repo.WorkforceRepository
import com.buildledger.core.database.entity.AdditionalWorkEntity
import com.buildledger.core.database.entity.ContractorEntity
import com.buildledger.core.database.entity.StockMovementEntity
import com.buildledger.core.database.entity.WorkAccountEntity
import com.buildledger.core.database.entity.WorkCategoryEntity
import com.buildledger.core.database.entity.WorkProgressEntity
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BadgeTone
import com.buildledger.core.designsystem.component.BlAlertBanner
import com.buildledger.core.designsystem.component.BlBottomSheet
import com.buildledger.core.designsystem.component.BlButton
import com.buildledger.core.designsystem.component.BlButtonStyle
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlDateField
import com.buildledger.core.designsystem.component.BlDivider
import com.buildledger.core.designsystem.component.BlIcon
import com.buildledger.core.designsystem.component.BlIconButton
import com.buildledger.core.designsystem.component.BlKeyValue
import com.buildledger.core.designsystem.component.BlNavRow
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.designsystem.component.BlTextField
import com.buildledger.core.designsystem.component.FieldStyle
import com.buildledger.core.designsystem.component.blClickable
import com.buildledger.core.finance.AccountInputs
import com.buildledger.core.finance.AccountSummary
import com.buildledger.core.finance.BalanceStatus
import com.buildledger.core.finance.FinancialEngine
import com.buildledger.core.model.AttachmentKind
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import com.buildledger.core.model.OwnerType
import com.buildledger.core.model.PricingMethod
import com.buildledger.core.model.StockMovementType
import com.buildledger.core.model.WorkAccountStatus
import com.buildledger.core.model.WorkerKind
import com.buildledger.core.navigation.S040EditWorkAccount
import com.buildledger.core.navigation.S050ContractorProfile
import com.buildledger.core.navigation.S073AddPayment
import com.buildledger.core.navigation.S079UnverifiedPaymentsAudit
import com.buildledger.core.ui.AccountBalanceCard
import com.buildledger.core.ui.Storing
import com.buildledger.core.ui.inr
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate
import javax.inject.Inject

/** Everything 031–039 need about one work account. Money comes from the financial engine via [FinanceRepository]. */
data class AccountState(
    val account: WorkAccountEntity,
    val category: WorkCategoryEntity?,
    val contractor: ContractorEntity?,
    val summary: AccountSummary,
    val inputs: AccountInputs,
    val ledger: ProjectLedger,
) {
    val title get() = "Account ${account.code} — ${account.name}"
}

/** Shared by 031–039; each tab only collects the flows it shows. */
@HiltViewModel
class AccountViewModel @Inject constructor(
    handle: SavedStateHandle,
    private val projects: ProjectRepository,
    private val finance: FinanceRepository,
    private val ledgerRepo: LedgerRepository,
    private val workforce: WorkforceRepository,
    private val site: SiteRepository,
    private val materials: MaterialRepository,
    private val vault: VaultRepository,
    private val time: TimeSource,
) : ViewModel() {
    private val storing = Storing()
    val accountId: Long = handle.get<Long>("accountId") ?: 0L
    val today: LocalDate get() = time.today()

    private fun <T> Flow<T>.held(initial: T): StateFlow<T> = stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), initial)

    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<AccountState?> = projects.observeAccount(accountId).flatMapLatest { a ->
        if (a == null) flowOf(null)
        else combine(finance.observeFinance(a.projectId), projects.observeCategories(), workforce.observeContractors()) { f, cats, contractors ->
            val inputs = finance.inputsFor(a, f.ledger)
            // Archived accounts stay in the project totals; the fallback covers an account missing from the finance snapshot.
            AccountState(a, cats.firstOrNull { it.id == a.categoryId }, contractors.firstOrNull { it.id == a.contractorId },
                f.account(a.id) ?: FinancialEngine.summarize(inputs), inputs, f.ledger)
        }
    }.held(null)

    val extras = ledgerRepo.observeExtras(accountId).held(emptyList())
    val measurements = combine(site.observeAccountMeasurements(accountId), site.observeAccountSections(accountId)) { m, s -> m to s }
        .held(emptyList<com.buildledger.core.database.entity.MeasurementEntity>() to emptyList())
    val payments = ledgerRepo.observeAccountPayments(accountId).held(emptyList())
    val stages = site.observeAccountProgress(accountId).held(emptyList())
    val attachments = vault.observeOwned(OwnerType.WORK_ACCOUNT, accountId).held(null)
    val history = site.observeAccountHistory(accountId).held(null)

    @OptIn(ExperimentalCoroutinesApi::class)
    val materialUse = projects.observeAccount(accountId).flatMapLatest { a ->
        if (a == null) flowOf(MaterialUse(emptyList(), emptyList()))
        else combine(materials.observeProjectMovements(a.projectId), materials.observeMaterials(a.projectId), materials.observeProjectItems(a.projectId),
            materials.observePurchases(a.projectId)) { all, mats, items, purchases -> MaterialUse.of(all.filter { it.workAccountId == accountId }, mats, items, purchases, all) }
    }.held(null)

    fun file(a: com.buildledger.core.database.entity.AttachmentEntity): File = vault.file(a)

    fun setStatus(status: WorkAccountStatus) = viewModelScope.launch { projects.setAccountStatus(accountId, status) }

    fun setCompletion(percent: Int, onDone: (String?) -> Unit) = viewModelScope.launch {
        val a = projects.account(accountId) ?: return@launch
        when (val r = projects.saveAccount(a.copy(progressPercent = percent))) {
            is Outcome.Success -> onDone(null)
            is Outcome.Invalid -> onDone(r.errors.values.first())
            is Outcome.Failure -> onDone(r.message)
        }
    }

    fun addExtra(title: String, amount: String, date: LocalDate?, onDone: (Map<String, String>) -> Unit) = viewModelScope.launch { storing.once("addExtra") {
        val a = projects.account(accountId) ?: return@launch
        val money = Money.parse(amount)
        if (money == null || !money.isPositive) return@launch onDone(mapOf("amount" to "Enter an amount greater than ₹0"))
        val day = date ?: time.today()
        if (day.isAfter(time.today())) return@launch onDone(mapOf("date" to "Date can't be in the future"))
        when (val r = ledgerRepo.saveExtra(AdditionalWorkEntity(workAccountId = a.id, title = title.trim(), amountPaise = money.paise, epochDay = day.toEpochDay(), createdAt = 0), a.projectId)) {
            is Outcome.Success -> onDone(emptyMap())
            is Outcome.Invalid -> onDone(r.errors)
            is Outcome.Failure -> onDone(mapOf("title" to r.message))
        }
    } }

    fun setStage(p: WorkProgressEntity, percent: Int, onDone: (String?) -> Unit) = viewModelScope.launch {
        when (val r = site.setProgress(p, percent)) {
            is Outcome.Success -> onDone(null)
            is Outcome.Invalid -> onDone(r.errors.values.first())
            is Outcome.Failure -> onDone(r.message)
        }
    }

    fun addStage(name: String, onDone: (String?) -> Unit) = viewModelScope.launch { storing.once("addStage") {
        val a = projects.account(accountId) ?: return@launch
        when (val r = site.addAccountStage(a.projectId, a.id, name, 100 + stages.value.size)) {
            is Outcome.Success -> onDone(null)
            is Outcome.Invalid -> onDone(r.errors.values.first())
            is Outcome.Failure -> onDone(r.message)
        }
    } }

    fun recordUse(materialId: Long?, quantity: String, date: LocalDate?, onDone: (Map<String, String>) -> Unit) = viewModelScope.launch { storing.once("recordUse") {
        val a = projects.account(accountId) ?: return@launch
        if (materialId == null) return@launch onDone(mapOf("material" to "Choose a material"))
        val qty = com.buildledger.core.model.Qty.of(quantity) ?: return@launch onDone(mapOf("quantity" to "Enter a quantity greater than 0"))
        val r = materials.recordMovement(StockMovementEntity(materialId = materialId, type = StockMovementType.OUT_CONSUMPTION, quantity = qty,
            epochDay = (date ?: time.today()).toEpochDay(), workAccountId = a.id, notes = "Used on Account ${a.code}", createdAt = 0), a.projectId)
        when (r) { is Outcome.Success -> onDone(emptyMap()); is Outcome.Invalid -> onDone(r.errors); is Outcome.Failure -> onDone(mapOf("quantity" to r.message)) }
    } }

    @OptIn(ExperimentalCoroutinesApi::class)
    val stock = projects.observeAccount(accountId).flatMapLatest { a -> if (a == null) flowOf(emptyList()) else materials.observeStock(a.projectId) }.held(emptyList())

    fun attach(uri: Uri?, file: File?, kind: AttachmentKind, caption: String, onDone: (String?) -> Unit) = viewModelScope.launch { storing.once("$uri $file") {
        val a = projects.account(accountId) ?: return@launch
        val owner = OwnerType.WORK_ACCOUNT to a.id
        val r = when {
            file != null -> vault.importFile(file, file.name, "image/jpeg", a.projectId, kind, caption.trim(), owner, "Account ${a.code}").also { file.delete() }
            uri != null -> vault.importUri(uri, a.projectId, kind, caption.trim(), owner, "Account ${a.code}")
            else -> Outcome.Invalid("file", "Choose a file first")
        }
        when (r) { is Outcome.Success -> onDone(null); is Outcome.Invalid -> onDone(r.errors.values.first()); is Outcome.Failure -> onDone(r.message) }
    } }
}

/** Cost breakdown line for 031. */
private data class Line(val label: String, val amount: Money, val sign: String = "", val muted: Boolean = false)

private fun breakdown(s: AccountState, extras: List<AdditionalWorkEntity>): List<Line> {
    val a = s.account
    val sum = s.summary
    val unit = a.unit.ifBlank { a.pricing.unitHint }
    val base = when (a.pricing) {
        PricingMethod.AREA, PricingMethod.VOLUME, PricingMethod.QUANTITY ->
            listOf(Line("Base (${IndianFormat.quantity(s.inputs.measuredQuantity)} $unit × ${Money(a.unitRatePaise).inr()})", sum.baseCost))
        PricingMethod.FIXED -> listOf(Line("Contract amount", sum.baseCost))
        PricingMethod.MILESTONE -> listOf(Line(if (s.inputs.milestones.isNotEmpty()) "Milestones (${s.inputs.milestones.size})" else "Contract amount", sum.baseCost))
        PricingMethod.DAILY_WAGE, PricingMethod.HOURLY -> sum.wages?.byKind?.entries?.sortedWith(compareBy(WorkerKind.ORDER) { it.key })?.map { (kind, w) ->
            Line("${kind.label} (${IndianFormat.quantity(w.days)} d)", w.amount)
        }?.ifEmpty { null } ?: listOf(Line("Wages (no attendance yet)", Money.ZERO))
    }
    return base +
        extras.filter { it.approved }.map { Line(it.title, Money(it.amountPaise), "+") } +
        extras.filterNot { it.approved }.map { Line("${it.title} (not approved, not counted)", Money(it.amountPaise), muted = true) } +
        listOfNotNull(
            sum.bonuses.takeIf { it.isPositive }?.let { Line("Bonus", it, "+") },
            sum.deductions.takeIf { it.isPositive }?.let { Line("Deductions & discounts", it, "−") },
        )
}

/** 031 — Work overview: total with extras, paid, remaining or possible overpayment, cost breakdown, status and extras. */
@Composable
fun WorkOverviewScreen(nav: NavController, vm: AccountViewModel = hiltViewModel()) {
    val st by vm.state.collectAsStateWithLifecycle()
    val extras by vm.extras.collectAsStateWithLifecycle()
    var statusSheet by rememberSaveable { mutableStateOf(false) }
    var extraSheet by rememberSaveable { mutableStateOf(false) }
    var completionSheet by rememberSaveable { mutableStateOf(false) }
    val c = BlTheme.colors
    val s = st
    AccountScaffold(s?.title ?: "Work account", s?.let { listOf(it.account.scopeLabel, it.account.pricing.label).filter(String::isNotBlank).joinToString(" · ") },
        0, vm.accountId, nav, loading = s == null, actions = { BlIconButton("edit", "Edit work account") { nav.navigate(S040EditWorkAccount(vm.accountId)) } }) {
        if (s == null) return@AccountScaffold
        val sum = s.summary
        item { AccountBalanceCard(sum, "Total cost (with extras)", badge = "Work: ${s.account.progressPercent}%") }
        if (sum.status == BalanceStatus.OVERPAID_PENDING) item {
            BlAlertBanner("Possible overpayment: ${sum.overpayment.inr()}",
                "Payments exceed the recorded work on this account. Verify it before treating it as credit; it is never offset against other accounts.") {
                nav.navigate(S079UnverifiedPaymentsAudit)
            }
        }
        if (s.account.archivedAt != null) item { BlAlertBanner("Archived account", "Archived — hidden from day-to-day lists; still counted in project totals. Change the status to restore it.", tone = BadgeTone.NEUTRAL, icon = "archive") }
        item {
            BlCard(Modifier.fillMaxWidth(), verticalSpacing = BlSpace.xs) {
                BlText("Cost breakdown", BlTheme.type.titleSm, Modifier.padding(bottom = BlSpace.xs), color = c.onSurfaceSecondary)
                breakdown(s, extras).forEachIndexed { i, l ->
                    if (i > 0) BlDivider()
                    BlKeyValue(l.label, (if (l.sign.isNotEmpty()) l.sign else "") + l.amount.inr(), Modifier.padding(vertical = 2.dp),
                        valueColor = if (l.muted) c.onSurfaceMuted else c.onSurface)
                }
                BlDivider()
                BlKeyValue("Total cost", sum.totalCost.inr(), emphasis = true)
                if (sum.retentionHeld.isPositive) BlKeyValue("Retention held back", sum.retentionHeld.inr())
                if (s.account.pricing !in listOf(PricingMethod.DAILY_WAGE, PricingMethod.HOURLY) && (sum.wages?.totalDays?.signum() ?: 0) > 0)
                    BlText("Attendance (${IndianFormat.quantity(sum.wages!!.totalDays)} days) is recorded for reference and adds no cost on this account.",
                        BlTheme.type.bodySm, color = c.onSurfaceSecondary)
            }
        }
        item {
            BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = BlSpace.lg, vertical = BlSpace.xs), verticalSpacing = 0.dp) {
                BlNavRow("Status", icon = "flag", value = if (s.account.archivedAt != null) "Archived" else s.account.status.label) { statusSheet = true }
                BlDivider()
                BlNavRow("Work completed", icon = "trending_up", value = "${s.account.progressPercent}%") { completionSheet = true }
                BlDivider()
                BlNavRow("Category", icon = "category", value = s.category?.name ?: "—") { nav.navigate(S040EditWorkAccount(vm.accountId)) }
                BlDivider()
                BlNavRow("Contractor", icon = "engineering", value = s.contractor?.name ?: "None") { val k = s.contractor; nav.navigate(if (k == null) S040EditWorkAccount(vm.accountId) else S050ContractorProfile(k.id)) }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
                BlButton("Extra work", Modifier.weight(1f), style = BlButtonStyle.SECONDARY, icon = "add") { extraSheet = true }
                BlButton("Record payment", Modifier.weight(1f), icon = "payments", horizontalPadding = BlSpace.md) { nav.navigate(S073AddPayment(accountId = vm.accountId)) }
            }
        }
    }
    if (statusSheet && s != null) BlBottomSheet("Account status", { statusSheet = false }) {
        Column {
            listOf(WorkAccountStatus.ACTIVE, WorkAccountStatus.PAUSED, WorkAccountStatus.COMPLETED).forEach { status ->
                val sel = s.account.archivedAt == null && s.account.status == status
                Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).blClickable(role = Role.RadioButton, selected = sel) { vm.setStatus(status); statusSheet = false }
                    .padding(horizontal = BlSpace.page), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        BlText(status.label, BlTheme.type.bodyMd)
                        BlText(when (status) { WorkAccountStatus.ACTIVE -> "Work is going on"; WorkAccountStatus.PAUSED -> "On hold for now"; else -> "Work finished; payments can still be recorded" },
                            BlTheme.type.bodySm, color = c.onSurfaceSecondary)
                    }
                    if (sel) BlIcon("check", size = 20.dp, tint = c.primary)
                }
            }
            BlText("To archive the account, use Edit work account. Any dues or overpayment stay visible and counted in project totals.", BlTheme.type.bodySm,
                Modifier.padding(horizontal = BlSpace.page, vertical = BlSpace.sm), color = c.onSurfaceSecondary)
        }
    }
    if (completionSheet && s != null) PercentSheet("Work completed", s.account.progressPercent, { completionSheet = false }) { v, fail ->
        vm.setCompletion(v) { err -> if (err == null) completionSheet = false else fail(err) }
    }
    if (extraSheet) ExtraWorkSheet(vm) { extraSheet = false }
}

@Composable
private fun ExtraWorkSheet(vm: AccountViewModel, onDismiss: () -> Unit) {
    var title by rememberSaveable { mutableStateOf("") }
    var amount by rememberSaveable { mutableStateOf("") }
    var date by rememberSaveable { mutableStateOf<LocalDate?>(vm.today) }
    var errors by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    BlBottomSheet("Add extra work", onDismiss) {
        SheetBody {
            BlTextField(title, { title = it; errors = errors - "title" }, label = "Description", required = true, placeholder = "e.g. Front design plaster", error = errors["title"])
            Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
                BlTextField(amount, { amount = it; errors = errors - "amount" }, Modifier.weight(1f), label = "Amount (₹)", placeholder = "15,000", style = FieldStyle.MONO,
                    keyboardType = KeyboardType.Decimal, error = errors["amount"])
                BlDateField(date, { date = it; errors = errors - "date" }, Modifier.weight(1f), label = "Date", maxDate = vm.today, error = errors["date"])
            }
            BlText("Approved extras add to this account's total cost.", BlTheme.type.bodySm, color = BlTheme.colors.onSurfaceSecondary)
            BlButton("Add Extra", Modifier.fillMaxWidth()) { vm.addExtra(title, amount, date) { e -> if (e.isEmpty()) onDismiss() else errors = e } }
        }
    }
}


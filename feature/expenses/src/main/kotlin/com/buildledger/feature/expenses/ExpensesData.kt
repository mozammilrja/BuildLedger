package com.buildledger.feature.expenses

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.buildledger.core.common.DefaultDispatcher
import com.buildledger.core.common.Outcome
import com.buildledger.core.common.TimeSource
import com.buildledger.core.data.repo.FinanceRepository
import com.buildledger.core.data.repo.LedgerRepository
import com.buildledger.core.data.repo.ProjectFinance
import com.buildledger.core.data.repo.ProjectRepository
import com.buildledger.core.data.repo.VaultRepository
import com.buildledger.core.data.repo.WorkforceRepository
import com.buildledger.core.database.entity.AdditionalWorkEntity
import com.buildledger.core.database.entity.AttachmentEntity
import com.buildledger.core.database.entity.ContractEntity
import com.buildledger.core.database.entity.ContractMilestoneEntity
import com.buildledger.core.database.entity.ContractorEntity
import com.buildledger.core.database.entity.ExpenseEntity
import com.buildledger.core.database.entity.ProjectEntity
import com.buildledger.core.database.entity.PurchaseEntity
import com.buildledger.core.database.entity.WorkAccountEntity
import com.buildledger.core.database.entity.WorkCategoryEntity
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlNavRow
import com.buildledger.core.designsystem.component.BlOverline
import com.buildledger.core.designsystem.component.BlSectionHeader
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.finance.AccountSummary
import com.buildledger.core.model.AttachmentKind
import com.buildledger.core.model.ContractStatus
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.OwnerType
import com.buildledger.core.navigation.S208PhotoDetailViewer
import com.buildledger.core.ui.Storing
import com.buildledger.core.ui.viewFile
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

/** Expenses, contracts and variation orders of the active project, with the engine's account summaries. */
data class ExpensesSnapshot(
    val loaded: Boolean = false,
    val project: ProjectEntity? = null,
    val finance: ProjectFinance = FinanceRepository.empty(),
    val contractors: List<ContractorEntity> = emptyList(),
    val categories: List<WorkCategoryEntity> = emptyList(),
    val today: LocalDate = LocalDate.now(),
) {
    val projectId: Long get() = project?.id ?: 0L
    val expenses: List<ExpenseEntity> get() = finance.ledger.expenses
    val contracts: List<ContractEntity> get() = finance.ledger.contracts
    private val accountById by lazy { finance.ledger.accounts.associateBy { it.id } }
    fun account(id: Long?): WorkAccountEntity? = id?.let(accountById::get)
    fun summary(id: Long?): AccountSummary? = id?.let(finance::account)
    fun contractor(id: Long?): ContractorEntity? = id?.let { i -> contractors.firstOrNull { it.id == i } }
    fun expense(id: Long): ExpenseEntity? = expenses.firstOrNull { it.id == id }
    fun contract(id: Long): ContractEntity? = contracts.firstOrNull { it.id == id }
    fun milestones(contractId: Long): List<ContractMilestoneEntity> = finance.ledger.milestones.filter { it.contractId == contractId }.sortedWith(compareBy({ it.sortOrder }, { it.id }))
    fun extras(accountId: Long): List<AdditionalWorkEntity> = finance.ledger.extras.filter { it.workAccountId == accountId }.sortedWith(compareBy({ it.epochDay }, { it.id }))
    fun purchase(id: Long?): PurchaseEntity? = id?.let { i -> finance.ledger.purchases.firstOrNull { it.id == i } }
    fun purchaseLabel(p: PurchaseEntity): String =
        "Bill ${p.billNumber?.takeIf { it.isNotBlank() } ?: "#${p.id}"} — ${finance.ledger.suppliers.firstOrNull { it.id == p.supplierId }?.name ?: "Supplier"} (${IndianFormat.date(p.epochDay)})"
    /** The contract that prices an account (first non-draft, as the engine uses). */
    fun accountContract(accountId: Long): ContractEntity? = contracts.firstOrNull { it.workAccountId == accountId && it.status != ContractStatus.DRAFT }
}

fun WorkAccountEntity.label(): String = "Account $code — $name"
fun epochDayOf(millis: Long): Long = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay()

/** Contract title as listed on 096: "Account C — Plumbing Contract" when linked. */
fun contractTitle(c: ContractEntity, s: ExpensesSnapshot): String = s.account(c.workAccountId)?.let { a ->
    if (c.title.contains("Account ${a.code}")) c.title else "Account ${a.code} — ${c.title}"
} ?: c.title

class ExpensesData @Inject constructor(
    private val projects: ProjectRepository,
    private val finance: FinanceRepository,
    private val workforce: WorkforceRepository,
    private val time: TimeSource,
    @DefaultDispatcher private val compute: CoroutineDispatcher,
) {
    @OptIn(ExperimentalCoroutinesApi::class)
    fun snapshot(): Flow<ExpensesSnapshot> = projects.observeActiveProject().flatMapLatest { p ->
        combine(if (p == null) flowOf(FinanceRepository.empty()) else finance.observeFinance(p.id), workforce.observeContractors(), projects.observeCategories()) { pf, cs, cats ->
            ExpensesSnapshot(true, p, pf, cs, cats, time.today())
        }
    }.flowOn(compute)
}

/** Shared ViewModel of the expense and contract screens: one live snapshot and the record actions. */
@HiltViewModel
class ExpensesViewModel @Inject constructor(
    data: ExpensesData,
    private val ledger: LedgerRepository,
    time: TimeSource,
) : ViewModel() {
    private val storing = Storing()
    val today: LocalDate = time.today()
    val state: StateFlow<ExpensesSnapshot> = data.snapshot().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ExpensesSnapshot(today = today))
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)

    fun report(o: Outcome<*>, ok: String?, then: () -> Unit = {}) {
        when (o) {
            is Outcome.Success -> { ok?.let(messages::tryEmit); then() }
            is Outcome.Invalid -> messages.tryEmit(o.errors.values.firstOrNull() ?: "Check the details")
            is Outcome.Failure -> messages.tryEmit(o.message)
        }
    }

    fun allocations(contractId: Long) = ledger.observeContractAllocations(contractId)

    fun deleteExpense(e: ExpenseEntity, then: () -> Unit) = viewModelScope.launch { ledger.deleteExpense(e); then() }

    fun setMilestoneComplete(m: ContractMilestoneEntity, done: Boolean) = viewModelScope.launch {
        ledger.setMilestoneComplete(m, if (done) today.toEpochDay() else null)
        messages.tryEmit(if (done) "Marked complete" else "Marked not complete")
    }

    fun addMilestone(m: ContractMilestoneEntity, then: () -> Unit) = viewModelScope.launch { storing.once("addMilestone") { report(ledger.addMilestone(m), "Milestone added", then) } }
    fun deleteMilestone(m: ContractMilestoneEntity, then: () -> Unit) = viewModelScope.launch { ledger.deleteMilestone(m); messages.tryEmit("Milestone removed"); then() }

    fun setExtraApproved(e: AdditionalWorkEntity, approved: Boolean, then: () -> Unit) = viewModelScope.launch {
        report(ledger.saveExtra(e.copy(approved = approved), state.value.projectId), if (approved) "Approved: now part of the account cost" else "Marked pending: not counted", then)
    }

    fun deleteExtra(e: AdditionalWorkEntity, then: () -> Unit) = viewModelScope.launch { ledger.deleteExtra(e, state.value.projectId); messages.tryEmit("Variation removed"); then() }

    fun terminate(id: Long, reason: String, then: () -> Unit) = viewModelScope.launch { report(ledger.terminateContract(id, reason.trim()), "Contract closed", then) }
}

// ------------------------------------------------------------------ shared UI

/** Overline + dot-matrix amount card (091, 094, 098). */
@Composable
fun HeroCard(overline: String, value: String, caption: String? = null, modifier: Modifier = Modifier, accent: Color? = null, onClick: (() -> Unit)? = null,
             content: @Composable () -> Unit = {}) {
    val c = BlTheme.colors
    BlCard(modifier.fillMaxWidth(), onClick = onClick, borderColor = accent ?: c.border, background = if (accent != null) accent.copy(alpha = 0.12f) else c.surface) {
        Column(verticalArrangement = Arrangement.spacedBy(BlSpace.xs)) {
            BlOverline(overline, color = accent ?: c.onSurfaceSecondary)
            BlText(value, BlTheme.type.displayLgMobile, maxLines = 1)
            if (caption != null) BlText(caption, BlTheme.type.titleSm)
            content()
        }
    }
}

@HiltViewModel
class ExpenseAttachmentsViewModel @Inject constructor(private val vault: VaultRepository) : ViewModel() {
    private val storing = Storing()
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 2)
    fun owned(type: OwnerType, id: Long): Flow<List<AttachmentEntity>> = vault.observeOwned(type, id)
    fun file(a: AttachmentEntity): File = vault.file(a)
    fun attach(uri: Uri, projectId: Long, owner: Pair<OwnerType, Long>, caption: String) = viewModelScope.launch { storing.once("attach") {
        when (val r = vault.importUri(uri, projectId, AttachmentKind.BILL, caption, owner)) {
            is Outcome.Success -> messages.tryEmit("Attached")
            is Outcome.Invalid -> messages.tryEmit(r.errors.values.firstOrNull() ?: "Couldn't attach the file")
            is Outcome.Failure -> messages.tryEmit(r.message)
        }
    } }
}

/** Bills and photos attached to an expense or contract: tap opens an image in 208 or a document in a viewer app. */
@Composable
fun AttachmentsSection(owner: OwnerType, ownerId: Long, projectId: Long, nav: NavController, snack: SnackbarHostState, caption: String, vm: ExpenseAttachmentsViewModel = hiltViewModel()) {
    val list by remember(owner, ownerId) { vm.owned(owner, ownerId) }.collectAsStateWithLifecycle(emptyList())
    val context = LocalContext.current
    LaunchedEffect(Unit) { vm.messages.collect { snack.showSnackbar(it) } }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? -> if (uri != null && projectId > 0) vm.attach(uri, projectId, owner to ownerId, caption) }
    Column(verticalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
        BlSectionHeader("Attachments (${list.size})", action = "Attach", onAction = { picker.launch(arrayOf("image/*", "application/pdf")) })
        if (list.isEmpty()) BlText("No bill or photo attached yet.", BlTheme.type.bodySm, color = BlTheme.colors.onSurfaceSecondary)
        list.forEach { a ->
            BlCard(Modifier.fillMaxWidth(), verticalSpacing = 0.dp) {
                BlNavRow(a.caption.ifBlank { a.originalName }, icon = if (a.mimeType.startsWith("image/")) "image" else "description",
                    subtitle = "${a.kind.label} · ${IndianFormat.date(epochDayOf(a.createdAt))}") {
                    if (a.mimeType.startsWith("image/")) nav.navigate(S208PhotoDetailViewer(a.id))
                    else if (!viewFile(context, vm.file(a), a.mimeType)) vm.messages.tryEmit("No app on this device can open ${a.mimeType}")
                }
            }
        }
    }
}

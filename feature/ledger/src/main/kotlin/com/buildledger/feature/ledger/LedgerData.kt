package com.buildledger.feature.ledger

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.buildledger.core.common.DefaultDispatcher
import com.buildledger.core.common.Outcome
import com.buildledger.core.common.TimeSource
import com.buildledger.core.data.repo.FinanceRepository
import com.buildledger.core.data.repo.LedgerRepository
import com.buildledger.core.data.repo.ProjectFinance
import com.buildledger.core.data.repo.ProjectRepository
import com.buildledger.core.data.repo.WorkforceRepository
import com.buildledger.core.database.entity.AdvanceRecoveryEntity
import com.buildledger.core.database.entity.ContractorEntity
import com.buildledger.core.database.entity.PaymentEntity
import com.buildledger.core.database.entity.ProjectEntity
import com.buildledger.core.database.entity.SupplierEntity
import com.buildledger.core.database.entity.WorkAccountEntity
import com.buildledger.core.database.entity.WorkCategoryEntity
import com.buildledger.core.database.entity.WorkerEntity
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BadgeTone
import com.buildledger.core.designsystem.component.BlBadge
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlOverline
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.finance.AccountSummary
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import com.buildledger.core.model.PaymentType
import com.buildledger.core.model.ReconciliationStatus
import com.buildledger.core.model.VerificationStatus
import com.buildledger.core.ui.Storing
import com.buildledger.core.ui.inr
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

/**
 * Everything the ledger screens show for the active project. All money figures come from [ProjectFinance]
 * (the FinancialEngine); this class only names and groups records.
 */
data class LedgerSnapshot(
    val loaded: Boolean = false,
    val project: ProjectEntity? = null,
    val finance: ProjectFinance = FinanceRepository.empty(),
    val recoveries: List<AdvanceRecoveryEntity> = emptyList(),
    val workers: List<WorkerEntity> = emptyList(),
    val contractors: List<ContractorEntity> = emptyList(),
    val categories: List<WorkCategoryEntity> = emptyList(),
    val today: LocalDate = LocalDate.now(),
) {
    val projectId: Long get() = project?.id ?: 0L
    /** All payments of the project (including deleted and reversal rows), newest first. */
    val payments: List<PaymentEntity> get() = finance.ledger.payments
    private val accountById by lazy { finance.ledger.accounts.associateBy { it.id } }
    private val supplierById by lazy { finance.ledger.suppliers.associateBy { it.id } }
    private val workerById by lazy { workers.associateBy { it.id } }
    private val contractorById by lazy { contractors.associateBy { it.id } }
    val reversed: Set<Long> by lazy { reversedIds(payments) }

    fun account(id: Long?): WorkAccountEntity? = id?.let(accountById::get)
    fun supplier(id: Long?): SupplierEntity? = id?.let(supplierById::get)
    fun worker(id: Long?): WorkerEntity? = id?.let(workerById::get)
    fun contractor(id: Long?): ContractorEntity? = id?.let(contractorById::get)
    fun summary(accountId: Long): AccountSummary? = finance.account(accountId)
    fun payment(id: Long): PaymentEntity? = payments.firstOrNull { it.id == id }
    fun reversalOf(id: Long): PaymentEntity? = payments.firstOrNull { it.type == PaymentType.REVERSAL && it.reversesPaymentId == id && it.deletedAt == null }

    /** "Account A — Brickwork" / "Supplier — Sharma Traders". */
    fun accountLabel(p: PaymentEntity): String = account(p.workAccountId)?.let { "Account ${it.code} — ${it.name}" }
        ?: supplier(p.supplierId)?.let { "Supplier — ${it.name}" } ?: "Unassigned"

    /** "Account A" / supplier name — the short form used in row titles. */
    fun accountShort(p: PaymentEntity): String = account(p.workAccountId)?.let { "Account ${it.code}" } ?: supplier(p.supplierId)?.name ?: "Unassigned"

    /** Who received the money: the recorded payee, else the worker, contractor or supplier. */
    fun payee(p: PaymentEntity): String = p.payeeName.ifBlank { worker(p.workerId)?.name.orEmpty() }
        .ifBlank { contractor(p.contractorId ?: account(p.workAccountId)?.contractorId)?.name.orEmpty() }
        .ifBlank { supplier(p.supplierId)?.name.orEmpty() }
        .ifBlank { account(p.workAccountId)?.name.orEmpty() }

    /** Open duplicate findings mention these payment ids. */
    val duplicateFlagged: Set<Long> by lazy {
        finance.ledger.issues.filter { it.status == ReconciliationStatus.OPEN && it.type == com.buildledger.core.model.ReconciliationType.DUPLICATE_PAYMENT }
            .flatMap { i -> i.relatedPaymentIds.split(',').mapNotNull { it.trim().toLongOrNull() } }.toSet()
    }
}

fun WorkAccountEntity.label(): String = "Account $code — $name"

class LedgerData @Inject constructor(
    private val projects: ProjectRepository,
    private val finance: FinanceRepository,
    private val ledger: LedgerRepository,
    private val workforce: WorkforceRepository,
    private val time: TimeSource,
    @DefaultDispatcher private val compute: CoroutineDispatcher,
) {
    @OptIn(ExperimentalCoroutinesApi::class)
    fun snapshot(): Flow<LedgerSnapshot> = projects.observeActiveProject().flatMapLatest { p ->
        combine(
            if (p == null) flowOf(FinanceRepository.empty()) else finance.observeFinance(p.id),
            ledger.observeAllRecoveries(), workforce.observeWorkers(), workforce.observeContractors(), projects.observeCategories(),
        ) { pf, rec, workers, contractors, cats -> LedgerSnapshot(true, p, pf, rec, workers, contractors, cats, time.today()) }
    }.flowOn(compute)
}

/** Shared ViewModel of the read-mostly ledger screens: one live snapshot plus the record actions they offer. */
@HiltViewModel
class LedgerViewModel @Inject constructor(
    data: LedgerData,
    private val ledger: LedgerRepository,
    private val projects: ProjectRepository,
    private val finance: FinanceRepository,
    time: TimeSource,
) : ViewModel() {
    private val storing = Storing()
    val today: LocalDate = time.today()
    val state: StateFlow<LedgerSnapshot> = data.snapshot().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LedgerSnapshot(today = today))
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)

    private fun report(o: Outcome<*>, ok: String?, then: () -> Unit = {}) {
        when (o) {
            is Outcome.Success -> { ok?.let(messages::tryEmit); then() }
            is Outcome.Invalid -> messages.tryEmit(o.errors.values.firstOrNull() ?: "Check the details")
            is Outcome.Failure -> messages.tryEmit(o.message)
        }
    }

    fun setVerified(id: Long, verified: Boolean) = viewModelScope.launch {
        ledger.setVerification(id, if (verified) VerificationStatus.VERIFIED else VerificationStatus.UNVERIFIED)
        messages.tryEmit(if (verified) "Payment marked verified" else "Payment marked unverified")
    }

    fun reverse(id: Long, reason: String, then: () -> Unit) = viewModelScope.launch { report(ledger.reversePayment(id, reason.trim()), "Reversal recorded", then) }

    /** Whatever is overpaid and not decided has a finding to decide about. It may be missing after an update of the app, because findings are otherwise made when something is recorded. */
    fun askAbout(accounts: List<Long>) = viewModelScope.launch { state.value.projectId.takeIf { it > 0 }?.let { p -> accounts.forEach { ledger.detectDiscrepancies(p, it) } } }

    fun resolveIssue(id: Long, status: ReconciliationStatus, note: String, then: () -> Unit) =
        viewModelScope.launch { report(ledger.resolveIssue(id, status, note.trim()), "Marked ${status.label.lowercase()}", then) }

    fun recordRecovery(advanceId: Long, amount: Money, epochDay: Long, note: String, then: () -> Unit) =
        viewModelScope.launch { storing.once("recordRecovery") { report(ledger.recordRecovery(advanceId, amount.paise, epochDay, note.trim()), "Recovery recorded", then) } }

    fun setBudget(categoryId: Long, amount: Money, then: () -> Unit) = viewModelScope.launch {
        // 087 shows its figures from another ViewModel, so nothing may be collecting [state]: wait for real data, not its initial value.
        val pid = state.first { it.loaded }.projectId
        if (pid <= 0) { messages.tryEmit("Create a project first"); return@launch }
        if (amount.isNegative) { messages.tryEmit("Budget can't be negative"); return@launch }
        projects.setBudget(pid, categoryId, amount.paise); messages.tryEmit("Budget saved"); then()
    }

    /** Engine view of the project as if payment [id] were deleted (for the 086 confirmation text). */
    fun projectedWithout(id: Long): ProjectFinance {
        val l = state.value.finance.ledger
        return finance.compute(l.copy(payments = l.payments.map { if (it.id == id) it.copy(deletedAt = it.deletedAt ?: 1L) else it }))
    }

    fun delete(id: Long, reason: String, then: () -> Unit) = viewModelScope.launch {
        if (reason.isBlank()) { messages.tryEmit("Give a reason for deleting"); return@launch }
        ledger.deletePayment(id, reason.trim()); then()
    }
}

// ------------------------------------------------------------------ shared UI

/** Status badge for a payment row or hero card. */
@Composable
fun PaymentStatusBadge(p: PaymentEntity, s: LedgerSnapshot) {
    when {
        p.deletedAt != null -> BlBadge("Deleted", tone = BadgeTone.ERROR)
        p.id in s.reversed -> BlBadge("Reversed")
        p.type == PaymentType.REVERSAL -> BlBadge("Reversal")
        p.id in s.duplicateFlagged -> BlBadge(if (p.verification == VerificationStatus.VERIFIED) "Duplicate flag" else "Unverified Duplicate Flag", tone = BadgeTone.WARNING)
        p.verification != VerificationStatus.VERIFIED -> BlBadge(p.verification.label, tone = BadgeTone.WARNING)
        p.type != PaymentType.PAYMENT -> BlBadge(p.type.label)
        else -> BlBadge("Verified", tone = BadgeTone.SUCCESS)
    }
}

/** Transaction row (071, 072): "Account A — Ramesh Mistri" / "15/12/2026 • Cash • Unverified" / amount. */
@Composable
fun TransactionRow(p: PaymentEntity, s: LedgerSnapshot, onClick: () -> Unit) {
    val c = BlTheme.colors
    val inactive = p.deletedAt != null || p.id in s.reversed
    val unverified = p.verification != VerificationStatus.VERIFIED && !inactive
    val flags = listOfNotNull(
        p.type.label.takeIf { p.type != PaymentType.PAYMENT },
        "Unverified".takeIf { unverified && p.verification == VerificationStatus.UNVERIFIED },
        "Disputed".takeIf { unverified && p.verification == VerificationStatus.DISPUTED },
        "Deleted".takeIf { p.deletedAt != null },
        "Reversed".takeIf { p.id in s.reversed && p.deletedAt == null },
    )
    val sign = if (p.type == PaymentType.REFUND || p.type == PaymentType.REVERSAL) "−" else ""
    val title = "${s.accountShort(p)} — ${s.payee(p).ifBlank { s.accountLabel(p) }}"
    BlCard(Modifier.fillMaxWidth(), onClick = onClick, padding = PaddingValues(BlSpace.md)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = BlSpace.sm)) {
                BlText(title, BlTheme.type.titleSm, maxLines = 1, color = if (inactive) c.onSurfaceSecondary else c.onSurface)
                BlText((listOf(IndianFormat.date(p.epochDay), p.mode.label) + flags).joinToString(" • "), BlTheme.type.monoSm, color = c.onSurfaceSecondary, maxLines = 1)
            }
            BlText(sign + Money(p.amountPaise).inr(), BlTheme.type.monoSm,
                color = when { inactive -> c.onSurfaceMuted; unverified -> c.warning; else -> c.onSurface }, maxLines = 1)
        }
    }
}

/** Hero card with an overline, the big dot-matrix amount and an optional caption (076, 078, 080, 083, 087). */
@Composable
fun HeroCard(overline: String, value: String, caption: String? = null, modifier: Modifier = Modifier, accent: Color? = null,
             content: @Composable () -> Unit = {}) {
    val c = BlTheme.colors
    BlCard(modifier.fillMaxWidth(), borderColor = accent ?: c.border, background = if (accent != null) accent.copy(alpha = 0.12f) else c.surface) {
        Column(verticalArrangement = Arrangement.spacedBy(BlSpace.xs)) {
            BlOverline(overline, color = accent ?: c.onSurfaceSecondary)
            BlText(value, BlTheme.type.displayLgMobile, maxLines = 1)
            if (caption != null) BlText(caption, BlTheme.type.bodySm, color = c.onSurfaceSecondary)
            content()
        }
    }
}

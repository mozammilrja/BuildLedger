package com.buildledger.feature.ledger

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
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.buildledger.core.common.Outcome
import com.buildledger.core.common.TimeSource
import com.buildledger.core.data.repo.FinanceRepository
import com.buildledger.core.data.repo.ProjectFinance
import com.buildledger.core.data.repo.ProjectRepository
import com.buildledger.core.data.repo.RetentionRepository
import com.buildledger.core.database.entity.AdjustmentEntity
import com.buildledger.core.database.entity.RetentionReleaseEntity
import com.buildledger.core.database.entity.WorkAccountEntity
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BadgeTone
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
import com.buildledger.core.designsystem.component.BlIconButton
import com.buildledger.core.designsystem.component.BlKeyValue
import com.buildledger.core.designsystem.component.BlListScreen
import com.buildledger.core.designsystem.component.BlSegmented
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.designsystem.component.BlTextField
import com.buildledger.core.designsystem.component.FieldStyle
import com.buildledger.core.finance.Holdback
import com.buildledger.core.finance.RetentionMath
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import com.buildledger.core.ui.Storing
import com.buildledger.core.ui.inr
import com.buildledger.core.ui.rememberOpen
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

data class HoldbackRow(val holdback: AdjustmentEntity, val account: WorkAccountEntity?, val releases: List<RetentionReleaseEntity>) {
    val released: Money get() = releases.fold(Money.ZERO) { a, r -> a + Money(r.amountPaise) }.let { minOf(it, Money(holdback.amountPaise)) }
    val remaining: Money get() = (Money(holdback.amountPaise) - released).coerceAtLeastZero()
}

data class RetentionState(val projectId: Long = 0, val finance: ProjectFinance? = null, val rows: List<HoldbackRow> = emptyList(), val loaded: Boolean = false)

@HiltViewModel
class RetentionViewModel @Inject constructor(
    projects: ProjectRepository,
    finance: FinanceRepository,
    private val repo: RetentionRepository,
    private val time: TimeSource,
) : ViewModel() {
    private val storing = Storing()
    val today: LocalDate = time.today()
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)

    @OptIn(ExperimentalCoroutinesApi::class)
    val state = projects.observeActiveProject().flatMapLatest { p ->
        if (p == null) flowOf(RetentionState(loaded = true))
        else combine(finance.observeFinance(p.id), repo.observeProjectHoldbacks(p.id), repo.observeProjectReleases(p.id)) { f, holdbacks, releases ->
            RetentionState(p.id, f, holdbacks.map { h -> HoldbackRow(h, f.ledger.accounts.firstOrNull { it.id == h.workAccountId }, releases.filter { it.holdbackId == h.id }.sortedBy { it.epochDay }) }, true)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RetentionState())

    fun newOperationId() = repo.newOperationId()

    fun hold(accountId: Long, contractId: Long?, amount: Money, reason: String, date: LocalDate, done: (Outcome<Long>) -> Unit) = viewModelScope.launch { storing.once("hold") {
        done(repo.addHoldback(state.value.projectId, accountId, amount.paise, reason, date.toEpochDay(), contractId))
    } }

    fun release(row: HoldbackRow, amount: Money, date: LocalDate, note: String, operationId: String, done: (Outcome<Long>) -> Unit) = viewModelScope.launch {
        done(repo.release(state.value.projectId, row.holdback.id, amount.paise, date.toEpochDay(), note, operationId, row.holdback.contractId))
    }
}

/**
 * 088 — Retention & holdbacks. The list matches the design (account, reason, held amount). Each row opens the retention
 * position: contract value, earned value, retention %, total / released / remaining retention, payable now, actual payments,
 * outstanding, and the release history. Releases are append-only (schema v4) and never count as payments or cost.
 */
@Composable
fun RetentionScreen(nav: NavController, vm: RetentionViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { vm.messages.collect { snack.showSnackbar(it) } }
    var openId by rememberSaveable { mutableStateOf<Long?>(null) }
    var releaseFor by rememberSaveable { mutableStateOf<Long?>(null) }
    var holdSheet by rememberSaveable { mutableStateOf(false) }
    val c = BlTheme.colors
    BlListScreen("Retention & holdbacks", loading = !s.loaded, onBack = { nav.popBackStack() }, snackbar = snack,
        actions = { BlIconButton("add", "Hold back retention") { holdSheet = true } }) {
        if (s.loaded && s.rows.isEmpty()) item {
            BlEmptyState("lock_clock", "No retention held", "Hold back part of a contractor's payment until the defects period ends. It stays payable to them and is released here.",
                primaryAction = "Hold back retention", onPrimary = { holdSheet = true })
        }
        items(s.rows, key = { it.holdback.id }) { row ->
            val open = openId == row.holdback.id
            BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(BlSpace.md), onClick = { openId = if (open) null else row.holdback.id }) {
                Row(verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f).padding(end = BlSpace.sm)) {
                        BlText(row.account?.let { "Account ${it.code} — ${it.name}" } ?: "Account", BlTheme.type.titleMd)
                        BlText(row.holdback.reason, BlTheme.type.bodySm, color = c.onSurfaceSecondary)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        BlText(row.remaining.inr(), BlTheme.type.monoMd)
                        if (row.remaining.isZero) BlBadge("Released", tone = BadgeTone.SUCCESS)
                        else if (row.released.isPositive) BlBadge("Part released", tone = BadgeTone.WARNING)
                    }
                }
                if (open) RetentionPanel(s, row) { releaseFor = row.holdback.id }
            }
        }
    }
    releaseFor?.let { id -> s.rows.firstOrNull { it.holdback.id == id }?.let { row -> ReleaseSheet(vm, row, onDone = { releaseFor = null }) } }
    if (holdSheet) HoldSheet(vm, s, onDone = { holdSheet = false })
}

@Composable
private fun RetentionPanel(s: RetentionState, row: HoldbackRow, onRelease: () -> Unit) {
    val c = BlTheme.colors
    val sum = row.account?.let { s.finance?.account(it.id) }
    BlDivider()
    sum?.retention?.let { p ->
        val contract = s.finance?.ledger?.contracts?.firstOrNull { it.id == row.holdback.contractId } ?: s.finance?.ledger?.contracts?.firstOrNull { it.workAccountId == row.account?.id }
        BlKeyValue("Contract amount", p.contractValue.inr())
        BlKeyValue("Earned value", p.earnedValue.inr())
        if (p.unearnedValue.isPositive) BlKeyValue("Not yet earned", p.unearnedValue.inr())
        contract?.retentionPercentBp?.takeIf { it > 0 }?.let { BlKeyValue("Retention rate", "${it / 100}.${(it % 100).toString().padStart(2, '0')}%") }
        BlKeyValue("Total retention", p.totalRetention.inr())
        BlKeyValue("Released retention", p.releasedRetention.inr())
        BlKeyValue("Remaining retention", p.heldRetention.inr(), emphasis = true)
        BlKeyValue("Payable now", p.payableNowOutstanding.inr(), emphasis = true, valueColor = if (p.payableNowOutstanding.isPositive) c.warning else c.onSurface)
        BlKeyValue("Actual payments", p.actualPaid.inr())
        BlKeyValue("Outstanding (earned − paid)", p.earnedOutstanding.inr())
        if (p.paidBeyondEarned.isPositive) BlKeyValue("Paid beyond earned (advance / to verify)", p.paidBeyondEarned.inr(), valueColor = c.warning)
    }
    BlText("This holdback: ${Money(row.holdback.amountPaise).inr()} held on ${IndianFormat.date(row.holdback.epochDay)}", BlTheme.type.bodySm, color = c.onSurfaceSecondary)
    if (row.releases.isNotEmpty()) {
        BlText("Release history", BlTheme.type.titleSm, color = c.onSurfaceSecondary)
        row.releases.forEach { r ->
            BlKeyValue("${IndianFormat.date(r.epochDay)}${if (r.note.isNotBlank()) " · ${r.note}" else ""}", Money(r.amountPaise).inr())
        }
    }
    BlButton(if (row.remaining.isZero) "Fully released" else "Release retention", Modifier.fillMaxWidth(), enabled = row.remaining.isPositive, icon = "lock_open", onClick = onRelease)
    BlText("Releasing makes the amount payable again. Record the actual payment separately when you pay it.", BlTheme.type.bodySm, color = c.onSurfaceMuted)
}

@Composable
private fun ReleaseSheet(vm: RetentionViewModel, row: HoldbackRow, onDone: () -> Unit) {
    // One id per release request: kept across recomposition, rotation and process death, so a retry can't release twice.
    val operationId = rememberSaveable { vm.newOperationId() }
    var full by rememberSaveable { mutableStateOf(true) }
    var amount by rememberSaveable { mutableStateOf(IndianFormat.rupees(row.remaining, symbol = false)) }
    var note by rememberSaveable { mutableStateOf("") }
    var date by rememberSaveable { mutableStateOf(vm.today) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val parsed = if (full) row.remaining else Money.parse(amount)
    BlBottomSheet("Release retention", onDismiss = onDone) {
        Column(Modifier.padding(horizontal = BlSpace.page), verticalArrangement = Arrangement.spacedBy(BlSpace.md)) {
            BlText("${row.account?.let { "Account ${it.code}" } ?: ""} · up to ${row.remaining.inr()} can be released", BlTheme.type.bodyMd, color = BlTheme.colors.onSurfaceSecondary)
            BlSegmented(listOf(true to "Full release", false to "Partial"), full, { full = it; error = null })
            if (!full) BlTextField(amount, { amount = it; error = null }, label = "Amount to release (₹)", required = true, style = FieldStyle.MONO,
                keyboardType = KeyboardType.Decimal, suffix = "max ${row.remaining.inr()}", error = error)
            BlDateField(date, { date = it }, label = "Release date", maxDate = vm.today)
            BlTextField(note, { note = it }, label = "Note", placeholder = "e.g. Pressure test passed, defects period over")
            if (full && error != null) BlText(error!!, BlTheme.type.bodySm, color = BlTheme.colors.error)
            BlButton(if (busy) "Releasing…" else "Release ${parsed?.takeIf { it.isPositive }?.inr() ?: ""}".trim(), Modifier.fillMaxWidth(), enabled = !busy) {
                val p = parsed
                error = RetentionMath.validate(Holdback(row.holdback.id, Money(row.holdback.amountPaise)), null, p ?: Money.ZERO, operationId, null,
                    row.releases.map(RetentionRepository::line)).let { if (it is RetentionMath.Check.Rejected) it.reason else if (p == null) "Enter a valid amount" else null }
                if (error == null) confirm = true
            }
        }
    }
    if (confirm) BlConfirmDialog("Release ${parsed?.inr()}?", "It becomes payable to the contractor. The original holdback and every payment stay on record.", "Release",
        icon = "lock_open", destructive = false,
        onConfirm = {
            confirm = false; busy = true
            vm.release(row, parsed!!, date, note, operationId) { r ->
                busy = false
                when (r) {
                    is Outcome.Success -> { vm.messages.tryEmit("Released ${parsed.inr()} — now payable"); onDone() }
                    is Outcome.Invalid -> error = r.errors.values.first()
                    is Outcome.Failure -> error = r.message
                }
            }
        }, onDismiss = { confirm = false })
}

@Composable
private fun HoldSheet(vm: RetentionViewModel, s: RetentionState, onDone: () -> Unit) {
    val accounts = s.finance?.workAccounts?.map { it.first }.orEmpty()
    var account by rememberOpen(accounts) { it.id }
    var amount by rememberSaveable { mutableStateOf("") }
    var reason by rememberSaveable { mutableStateOf("") }
    var date by rememberSaveable { mutableStateOf(vm.today) }
    var errors by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    val contract = account?.let { a -> s.finance?.ledger?.contracts?.firstOrNull { it.workAccountId == a.id } }
    BlBottomSheet("Hold back retention", onDismiss = onDone) {
        Column(Modifier.padding(horizontal = BlSpace.page), verticalArrangement = Arrangement.spacedBy(BlSpace.md)) {
            BlDropdown(accounts, account, { "Account ${it.code} — ${it.name}" }, {
                account = it; errors = errors - "account"
                val c = s.finance?.ledger?.contracts?.firstOrNull { k -> k.workAccountId == it.id }
                val earned = s.finance?.account(it.id)?.retention?.earnedValue
                if (amount.isBlank() && c != null && c.retentionPercentBp > 0 && earned != null)
                    amount = IndianFormat.rupees(earned.times(java.math.BigDecimal.valueOf(c.retentionPercentBp.toLong(), 4)), symbol = false)
            }, fieldLabel = "Work account", required = true, error = errors["account"])
            contract?.let { BlText("Linked to contract: ${it.title}${if (it.retentionPercentBp > 0) " · ${it.retentionPercentBp / 100.0}% retention" else ""}", BlTheme.type.bodySm, color = BlTheme.colors.onSurfaceSecondary) }
            BlTextField(amount, { amount = it; errors = errors - "amount" }, label = "Amount held (₹)", required = true, style = FieldStyle.MONO, keyboardType = KeyboardType.Decimal, error = errors["amount"])
            BlTextField(reason, { reason = it; errors = errors - "reason" }, label = "Reason", required = true, placeholder = "e.g. Held pending pressure-test sign-off", error = errors["reason"])
            BlDateField(date, { date = it }, label = "Date", maxDate = vm.today)
            BlButton("Hold back", Modifier.fillMaxWidth()) {
                val m = Money.parse(amount)
                if (account == null) { errors = errors + ("account" to "Choose the work account"); return@BlButton }
                if (m == null || !m.isPositive) { errors = errors + ("amount" to "Enter an amount greater than ₹0"); return@BlButton }
                vm.hold(account!!.id, contract?.id, m, reason, date) { r ->
                    when (r) { is Outcome.Success -> { vm.messages.tryEmit("Retention held: ${m.inr()}"); onDone() }; is Outcome.Invalid -> errors = r.errors; is Outcome.Failure -> errors = mapOf("reason" to r.message) }
                }
            }
            BlText("Retention doesn't change the account's cost; it only reduces what is payable now.", BlTheme.type.bodySm, color = BlTheme.colors.onSurfaceMuted)
        }
    }
}

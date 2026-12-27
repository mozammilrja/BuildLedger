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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import androidx.navigation.toRoute
import com.buildledger.core.common.Outcome
import com.buildledger.core.common.TimeSource
import com.buildledger.core.data.repo.FinanceRepository
import com.buildledger.core.data.repo.LedgerRepository
import com.buildledger.core.database.entity.PaymentEntity
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BadgeTone
import com.buildledger.core.designsystem.component.BlAlertBanner
import com.buildledger.core.designsystem.component.BlButton
import com.buildledger.core.designsystem.component.BlButtonStyle
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlDateField
import com.buildledger.core.designsystem.component.BlDivider
import com.buildledger.core.designsystem.component.BlDropdown
import com.buildledger.core.designsystem.component.BlEmptyState
import com.buildledger.core.designsystem.component.BlIconButton
import com.buildledger.core.designsystem.component.BlInfoNote
import com.buildledger.core.designsystem.component.BlKeyValue
import com.buildledger.core.designsystem.component.BlListScreen
import com.buildledger.core.designsystem.component.BlOutline
import com.buildledger.core.designsystem.component.BlScreen
import com.buildledger.core.designsystem.component.BlSectionHeader
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.designsystem.component.BlTextField
import com.buildledger.core.finance.AccountSummary
import com.buildledger.core.finance.BalanceStatus
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import com.buildledger.core.model.PaymentMode
import com.buildledger.core.model.PaymentType
import com.buildledger.core.model.PricingMethod
import com.buildledger.core.model.VerificationStatus
import com.buildledger.core.navigation.S073AddPayment
import com.buildledger.core.navigation.S075PaymentDetail
import com.buildledger.core.navigation.S079UnverifiedPaymentsAudit
import com.buildledger.core.navigation.S082AccountLedgerDetail
import com.buildledger.core.navigation.S083SettleAccountBalance
import com.buildledger.core.navigation.S088RetentionHoldbackList
import com.buildledger.core.navigation.S090PaymentSuccessState
import com.buildledger.core.navigation.S091ExpensesList
import com.buildledger.core.ui.KeptForm
import com.buildledger.core.ui.inr
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

// ------------------------------------------------------------------ 078

enum class DueKind { WORK, SUPPLIER, EXPENSES }

data class DueRow(val kind: DueKind, val id: Long, val title: String, val summary: AccountSummary, val dueSince: Long?)

/** Accounts with dues (work, supplier, site expenses), oldest dues first. Archived work accounts are included. */
fun dueRows(s: LedgerSnapshot, finance: FinanceRepository): List<DueRow> {
    val l = s.finance.ledger
    val facts by lazy { finance.attendanceFacts(s.finance) }
    val work = s.finance.workAccounts.filter { it.second.outstanding.isPositive }.map { (a, sum) ->
        DueRow(DueKind.WORK, a.id, a.label() + if (a.archivedAt != null) " [archived]" else "", sum, dueSince(workAccountStatement(a, sum, l, facts) { "" }))
    }
    val suppliers = s.finance.supplierAccounts.filter { it.second.outstanding.isPositive }.map { (sup, sum) ->
        DueRow(DueKind.SUPPLIER, sup.id, "Supplier — ${sup.name}", sum, dueSince(supplierStatement(sup, l) { "" }))
    }
    val expenses = listOfNotNull(s.finance.expenseAccount?.takeIf { it.outstanding.isPositive }?.let { DueRow(DueKind.EXPENSES, 0, "Site expenses (unpaid bills)", it, dueSince(expenseStatement(l.expenses))) })
    return (work + suppliers + expenses).sortedWith(compareBy<DueRow> { it.dueSince ?: Long.MAX_VALUE }.thenByDescending { it.summary.outstanding })
}

@HiltViewModel
class BalancesViewModel @Inject constructor(data: LedgerData, finance: FinanceRepository) : ViewModel() {
    private val snap = data.snapshot()
    val state = snap.map { it to dueRows(it, finance) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LedgerSnapshot() to emptyList())
}

/** 078 — Outstanding dues: each account's engine "outstanding", oldest dues first. Overpayments are never netted here. */
@Composable
fun OutstandingBalancesScreen(nav: NavController, vm: BalancesViewModel = hiltViewModel()) {
    val pair by vm.state.collectAsStateWithLifecycle()
    val (s, rows) = pair
    val c = BlTheme.colors
    val sum = s.finance.summary
    BlListScreen(
        title = "Outstanding dues", loading = !s.loaded, outline = BlOutline.PAGE, onBack = { nav.popBackStack() },
        header = {
            Column(Modifier.padding(horizontal = BlSpace.page), verticalArrangement = Arrangement.spacedBy(BlSpace.md)) {
                val names = rows.map { if (it.kind == DueKind.WORK) s.account(it.id)?.code ?: it.title else it.title.removePrefix("Supplier — ") }
                HeroCard("Total pending payable", sum.grossDues.inr(), when {
                    rows.isEmpty() -> "Nothing is due"
                    rows.all { it.kind == DueKind.WORK } -> "Across Account${if (rows.size > 1) "s" else ""} ${joinNames(names)}"
                    else -> "Across ${joinNames(names)}"
                })
                if (sum.unverifiedOverpayment.isPositive) BlAlertBanner("${sum.unverifiedOverpayment.inr()} overpaid, kept separate",
                    "Overpayments are not deducted from these dues. Review them in the audit.", tone = BadgeTone.WARNING, onClick = { nav.navigate(S079UnverifiedPaymentsAudit) })
            }
        },
    ) {
        if (s.loaded && rows.isEmpty()) item { BlEmptyState("task_alt", "All accounts are settled", "No work account, supplier or site expense has an unpaid balance.") }
        items(rows, key = { "${it.kind}-${it.id}" }) { r ->
            BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(BlSpace.md), onClick = {
                when (r.kind) {
                    DueKind.WORK -> nav.navigate(S083SettleAccountBalance(r.id))
                    DueKind.SUPPLIER -> nav.navigate(S073AddPayment(supplierId = r.id))
                    DueKind.EXPENSES -> nav.navigate(S091ExpensesList)
                }
            }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end = BlSpace.sm)) {
                        BlText(r.title, BlTheme.type.titleSm, maxLines = 1)
                        BlText("${r.summary.totalPaid.inr()} paid of ${r.summary.totalCost.inr()}", BlTheme.type.monoSm, color = c.onSurfaceSecondary, maxLines = 1)
                        r.dueSince?.let { BlText("Due since ${IndianFormat.date(it)}", BlTheme.type.bodySm, color = c.onSurfaceSecondary) }
                    }
                    BlText(r.summary.outstanding.inr(), BlTheme.type.monoSm)
                    if (r.kind == DueKind.WORK) BlIconButton("receipt_long", "Account ledger") { nav.navigate(S082AccountLedgerDetail(r.id)) }
                }
            }
        }
    }
}

private fun joinNames(n: List<String>): String = when (n.size) {
    0 -> ""; 1 -> n[0]; else -> n.dropLast(1).joinToString(", ") + ", and " + n.last()
}

// ------------------------------------------------------------------ 082

data class AccountLedgerState(val snapshot: LedgerSnapshot = LedgerSnapshot(), val rows: List<StatementRow> = emptyList(), val measured: java.math.BigDecimal = java.math.BigDecimal.ZERO)

@HiltViewModel
class AccountLedgerViewModel @Inject constructor(handle: SavedStateHandle, data: LedgerData, finance: FinanceRepository) : ViewModel() {
    val accountId = handle.toRoute<S082AccountLedgerDetail>().accountId
    val state = data.snapshot().map { s ->
        val a = s.account(accountId); val sum = s.summary(accountId)
        if (a == null || sum == null) AccountLedgerState(s)
        else AccountLedgerState(s, runningBalance(workAccountStatement(a, sum, s.finance.ledger, finance.attendanceFacts(s.finance)) { p -> s.payee(p) }),
            finance.inputsFor(a, s.finance.ledger).measuredQuantity)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AccountLedgerState())
}

/** 082 — Account ledger detail: cost breakdown and every cost line and payment in date order with the running balance. */
@Composable
fun AccountLedgerScreen(nav: NavController, vm: AccountLedgerViewModel = hiltViewModel()) {
    val st by vm.state.collectAsStateWithLifecycle()
    val s = st.snapshot
    val a = s.account(vm.accountId)
    val sum = s.summary(vm.accountId)
    val c = BlTheme.colors
    val subtitle = listOfNotNull(a?.let { acc -> s.categories.firstOrNull { it.id == acc.categoryId }?.name }, s.contractor(a?.contractorId)?.name).joinToString(" • ")
    BlListScreen(
        title = a?.let { "Account ${it.code} ledger" } ?: "Account ledger", loading = !s.loaded, outline = BlOutline.PAGE, subtitle = subtitle.ifBlank { a?.name }, onBack = { nav.popBackStack() },
        actions = { if (a != null && a.archivedAt == null) BlIconButton("add", "Record payment", primary = true) { nav.navigate(S073AddPayment(accountId = a.id)) } },
    ) {
        if (a == null || sum == null) {
            if (s.loaded) item { BlEmptyState("search_off", "Account not found", "It may belong to another project.") }
            return@BlListScreen
        }
        item {
            BlCard(Modifier.fillMaxWidth(), verticalSpacing = BlSpace.xs) {
                val baseLabel = when (a.pricing) {
                    PricingMethod.AREA, PricingMethod.VOLUME, PricingMethod.QUANTITY -> "${IndianFormat.quantity(st.measured)} ${a.unit.ifBlank { "units" }} × ${Money(a.unitRatePaise).inr()}"
                    PricingMethod.DAILY_WAGE, PricingMethod.HOURLY -> "Wages (${IndianFormat.quantity(sum.wages?.totalDays ?: java.math.BigDecimal.ZERO)} man-days)"
                    PricingMethod.FIXED -> "Fixed contract"
                    PricingMethod.MILESTONE -> "Milestones"
                }
                BlKeyValue(baseLabel, sum.baseCost.inr())
                s.finance.ledger.extras.filter { it.workAccountId == a.id && it.approved }.forEach { BlKeyValue("${it.title} Extra", Money(it.amountPaise).inr()) }
                if (sum.bonuses.isPositive) BlKeyValue("Bonuses", sum.bonuses.inr())
                if (sum.deductions.isPositive) BlKeyValue("Deductions", "−" + sum.deductions.inr())
                BlDivider()
                BlKeyValue("Net Billable", sum.totalCost.inr(), emphasis = true)
                val entries = st.rows.count { it.line.kind == LineKind.PAYMENT && it.line.counted }
                BlKeyValue("Paid ($entries entr${if (entries == 1) "y" else "ies"})", "−" + sum.totalPaid.inr(), valueColor = c.success)
                val alloc = FinanceRepository.allocationBalance(s.finance, a.id)
                if (alloc.unallocated.paise != 0L) BlKeyValue("  of which not allocated to a worker / contractor", alloc.unallocated.inr(), valueColor = c.warning)
                if (sum.retentionHeld.isPositive) BlKeyValue("Retention held (in the balance)", sum.retentionHeld.inr())
                BlDivider()
                when (sum.status) {
                    BalanceStatus.DUE -> BlKeyValue("Balance Due", sum.outstanding.inr(), emphasis = true)
                    BalanceStatus.SETTLED -> BlKeyValue("Settled", Money.ZERO.inr(), emphasis = true, valueColor = c.success)
                    BalanceStatus.OVERPAID_PENDING -> BlKeyValue("Possible overpayment", sum.overpayment.inr(), emphasis = true, valueColor = c.warning)
                    BalanceStatus.OVERPAID_VERIFIED -> BlKeyValue("Verified credit", sum.overpayment.inr(), emphasis = true, valueColor = c.success)
                }
            }
        }
        item {
            when (sum.status) {
                BalanceStatus.DUE -> BlButton("Settle ${sum.outstanding.inr()} Balance", Modifier.fillMaxWidth()) { nav.navigate(S083SettleAccountBalance(a.id)) }
                BalanceStatus.OVERPAID_PENDING -> BlButton("Review overpayment", Modifier.fillMaxWidth(), style = BlButtonStyle.SECONDARY) { nav.navigate(S079UnverifiedPaymentsAudit) }
                else -> {}
            }
        }
        item { BlSectionHeader("Statement (${st.rows.size} lines)", Modifier.padding(top = BlSpace.sm)) }
        if (st.rows.isEmpty()) item { BlText("No cost or payment recorded on this account yet.", BlTheme.type.bodyMd, color = c.onSurfaceSecondary) }
        items(st.rows.reversed()) { r -> StatementRowCard(r, nav) }
        item { BlInfoNote("Newest first. Balance = cost so far − paid so far. Deleted payments, unapproved extras and retention are listed but don't change the balance.", icon = "info") }
    }
}

@Composable
private fun StatementRowCard(r: StatementRow, nav: NavController) {
    val c = BlTheme.colors
    val l = r.line
    val amount = when {
        !l.paid.isZero -> (if (l.paid.isPositive) "−" else "+") + l.paid.abs().inr()
        else -> (if (l.cost.isNegative) "−" else "+") + l.cost.abs().inr()
    }
    BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(BlSpace.md), onClick = l.paymentId?.let { id -> { nav.navigate(S075PaymentDetail(id)) } }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = BlSpace.sm)) {
                BlText(l.label, BlTheme.type.titleSm, maxLines = 2, color = if (l.counted) c.onSurface else c.onSurfaceSecondary)
                BlText(listOf(IndianFormat.date(l.epochDay), l.detail).filter { it.isNotBlank() }.joinToString(" • "), BlTheme.type.bodySm, color = c.onSurfaceSecondary, maxLines = 2)
            }
            Column(horizontalAlignment = Alignment.End) {
                BlText(amount, BlTheme.type.monoSm, color = when { !l.counted -> c.onSurfaceMuted; l.kind == LineKind.PAYMENT -> c.success; else -> c.onSurface })
                BlText(if (l.counted) "Balance ${if (r.balance.isNegative) "−" else ""}${r.balance.abs().inr()}" else "Not counted", BlTheme.type.bodySm,
                    color = if (r.balance.isNegative && l.counted) c.warning else c.onSurfaceSecondary)
            }
        }
    }
}

// ------------------------------------------------------------------ 083

@HiltViewModel
class SettleViewModel @Inject constructor(
    handle: SavedStateHandle,
    data: LedgerData,
    private val ledger: LedgerRepository,
    time: TimeSource,
) : ViewModel() {
    /** One per form: a second tap or a retry can't record the money twice. */
    private val kept = KeptForm(handle); private val operationId = kept.operationId
    val accountId = handle.toRoute<S083SettleAccountBalance>().accountId
    val today: LocalDate = time.today()
    val state = data.snapshot().stateIn(viewModelScope, SharingStarted.Eagerly, LedgerSnapshot(today = today))
    val mode = MutableStateFlow(kept.entries?.choice("mode", PaymentMode.UPI) ?: PaymentMode.UPI)
    val date = MutableStateFlow(kept.entries?.date("date") ?: today)
    val reference = MutableStateFlow(kept.entries?.get("reference").orEmpty())
    init { kept.keep(viewModelScope, kotlinx.coroutines.flow.combine(mode, date, reference) { m, d, r -> mapOf("mode" to m.name, "date" to d, "reference" to r) }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap<String, Any?>())) { it } }
    val error = MutableStateFlow<String?>(null)
    val saving = MutableStateFlow(false)
    /** The payment this form had just recorded when Android closed the app. */
    val recorded = MutableStateFlow<Long?>(null)
    init { viewModelScope.launch { recorded.value = kept.recorded(ledger::recorded) } }

    /** Records a payment of exactly the engine's outstanding amount, read at the moment of saving. */
    fun settle(onSaved: (Long) -> Unit) = viewModelScope.launch {
        val s = state.first { it.loaded }
        val a = s.account(accountId) ?: return@launch
        val due = s.summary(accountId)?.outstanding ?: Money.ZERO
        if (!due.isPositive) { error.value = "Nothing is due on this account"; return@launch }
        saving.value = true
        val p = PaymentEntity(projectId = a.projectId, workAccountId = a.id, contractorId = a.contractorId, type = PaymentType.PAYMENT, amountPaise = due.paise,
            epochDay = date.value.toEpochDay(), mode = mode.value, reference = reference.value.trim(), payeeName = s.contractor(a.contractorId)?.name.orEmpty(),
            notes = "Full settlement", verification = VerificationStatus.VERIFIED, createdAt = 0, updatedAt = 0)
        when (val r = ledger.savePayment(p, operationId = operationId)) {
            is Outcome.Success -> onSaved(r.value)
            is Outcome.Invalid -> error.value = r.errors.values.firstOrNull()
            is Outcome.Failure -> error.value = r.message
        }
        saving.value = false
    }
}

/** 083 — Settle account balance: pays exactly the outstanding amount, or explains that an overpayment needs verification instead. */
@Composable
fun SettleBalanceScreen(nav: NavController, vm: SettleViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val mode by vm.mode.collectAsStateWithLifecycle()
    val date by vm.date.collectAsStateWithLifecycle()
    val ref by vm.reference.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    val saving by vm.saving.collectAsStateWithLifecycle()
    val onSaved: (Long) -> Unit = { id -> nav.navigate(S090PaymentSuccessState(id)) { popUpTo<S083SettleAccountBalance> { inclusive = true } } }
    val recorded by vm.recorded.collectAsStateWithLifecycle()
    androidx.compose.runtime.LaunchedEffect(recorded) { recorded?.let(onSaved) }
    val a = s.account(vm.accountId)
    val sum = s.summary(vm.accountId)
    val c = BlTheme.colors
    val due = sum?.status == BalanceStatus.DUE
    val name = a?.let { acc -> acc.label() + (s.contractor(acc.contractorId)?.let { " (${it.name})" } ?: "") }
    BlScreen(
        title = "Settle balance", loading = !s.loaded, onBack = { nav.popBackStack() },
        bottomBar = if (!due) null else ({
            BlButton(if (saving) "Saving…" else "Confirm & Settle ${sum!!.outstanding.inr()}", Modifier.fillMaxWidth(), enabled = !saving) {
                vm.settle(onSaved)
            }
        }),
    ) {
        if (a == null || sum == null) {
            if (s.loaded) BlEmptyState("search_off", "Account not found", "It may belong to another project.")
            return@BlScreen
        }
        when (sum.status) {
            BalanceStatus.DUE -> {
                HeroCard("Full settlement amount", sum.outstanding.inr(), name)
                BlDropdown(listOf(PaymentMode.UPI, PaymentMode.BANK_TRANSFER, PaymentMode.CASH, PaymentMode.CHEQUE), mode, { it.label }, { vm.mode.value = it }, fieldLabel = "Payment mode")
                BlDateField(date, { vm.date.value = it }, label = "Settlement date", maxDate = vm.today)
                BlTextField(ref, { vm.reference.value = it }, label = "Reference", placeholder = "UPI ref, cheque no. or voucher note")
                if (sum.retentionHeld.isPositive) BlAlertBanner("Includes ${sum.retentionHeld.inr()} retention held back",
                    "Settling pays the full balance, including the holdback. To pay only what's payable now (${sum.payableNow.inr()}), use Add payment instead.",
                    tone = BadgeTone.NEUTRAL, icon = "info", onClick = { nav.navigate(S088RetentionHoldbackList) })
                if (error != null) BlText(error!!, BlTheme.type.bodySm, color = c.error)
                BlInfoNote("Records one verified payment for exactly ${sum.outstanding.inr()} on this account only.", icon = "info")
            }
            BalanceStatus.SETTLED, BalanceStatus.OVERPAID_VERIFIED -> {
                HeroCard("Nothing to settle", Money.ZERO.inr(), name)
                if (sum.status == BalanceStatus.OVERPAID_VERIFIED) BlText("This account holds a verified credit of ${sum.overpayment.inr()}. It stays on this account and is never used to pay another account.",
                    BlTheme.type.bodyMd, color = c.onSurfaceSecondary)
                BlButton("Open account ledger", Modifier.fillMaxWidth(), style = BlButtonStyle.SECONDARY) { nav.navigate(S082AccountLedgerDetail(a.id)) }
            }
            BalanceStatus.OVERPAID_PENDING -> {
                HeroCard("Possible overpayment", sum.overpayment.inr(), name, accent = c.warning)
                BlText("Payments on this account exceed its recorded cost, so there is nothing to settle. Check the payments first: verify the overpayment if it is correct, or remove a duplicate entry. It is never offset against another account's dues.",
                    BlTheme.type.bodyMd, color = c.onSurfaceSecondary)
                BlButton("Review in audit", Modifier.fillMaxWidth()) { nav.navigate(S079UnverifiedPaymentsAudit) }
                BlButton("Open account ledger", Modifier.fillMaxWidth(), style = BlButtonStyle.SECONDARY) { nav.navigate(S082AccountLedgerDetail(a.id)) }
            }
        }
    }
}

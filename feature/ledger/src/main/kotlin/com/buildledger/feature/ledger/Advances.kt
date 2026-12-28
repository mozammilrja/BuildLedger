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
import com.buildledger.core.data.repo.WorkforceRepository
import com.buildledger.core.database.entity.ContractorEntity
import com.buildledger.core.database.entity.PaymentEntity
import com.buildledger.core.database.entity.WorkerEntity
import com.buildledger.core.database.entity.kind
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BlMessages
import com.buildledger.core.designsystem.component.BlBadge
import com.buildledger.core.designsystem.component.BlBottomSheet
import com.buildledger.core.designsystem.component.BlButton
import com.buildledger.core.designsystem.component.BlButtonStyle
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlDateField
import com.buildledger.core.designsystem.component.BlDropdown
import com.buildledger.core.designsystem.component.BlEmptyState
import com.buildledger.core.designsystem.component.BlFieldLabel
import com.buildledger.core.designsystem.component.BlIconButton
import com.buildledger.core.designsystem.component.BlInfoNote
import com.buildledger.core.designsystem.component.BlKeyValue
import com.buildledger.core.designsystem.component.BlListScreen
import com.buildledger.core.designsystem.component.BlScreen
import com.buildledger.core.designsystem.component.BlSegmented
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.designsystem.component.BlTextField
import com.buildledger.core.designsystem.component.FieldStyle
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import com.buildledger.core.model.PaymentMode
import com.buildledger.core.model.PaymentType
import com.buildledger.core.model.VerificationStatus
import com.buildledger.core.model.sumOfMoney
import com.buildledger.core.navigation.S075PaymentDetail
import com.buildledger.core.navigation.S076AdvancePaymentsList
import com.buildledger.core.navigation.S077AddAdvancePayment
import com.buildledger.core.ui.KeptForm
import com.buildledger.core.ui.inr
import com.buildledger.core.ui.rememberOpen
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

// ------------------------------------------------------------------ 076

/** 076 — Advance payments: every advance with what is still open (amount − recoveries); record a recovery from a row. */
@Composable
fun AdvancePaymentsScreen(nav: NavController, vm: LedgerViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    BlMessages(vm.messages, snack)
    val c = BlTheme.colors
    val rows = remember(s.payments, s.recoveries) { advanceRows(s.payments, s.recoveries) }
    var open by rememberOpen(rows) { it.payment.id }
    val issued = rows.filter { it.counts }.sumOfMoney { Money(it.payment.amountPaise) }
    val stillOpen = rows.sumOfMoney { it.open }
    BlListScreen(
        title = "Advances", loading = !s.loaded, onBack = { nav.popBackStack() }, snackbar = snack,
        actions = { BlIconButton("add", "Issue advance", primary = true) { nav.navigate(S077AddAdvancePayment()) } },
        header = {
            Column(Modifier.padding(horizontal = BlSpace.page)) {
                HeroCard("Total advances issued", issued.inr(), if (rows.isEmpty()) null else "${stillOpen.inr()} still open · ${(issued - stillOpen).inr()} recovered or adjusted")
            }
        },
    ) {
        if (s.loaded && rows.isEmpty()) item {
            BlEmptyState("payments", "No advances", "Money paid before the work is done. It counts as paid on its account right away.",
                primaryAction = "Issue advance", onPrimary = { nav.navigate(S077AddAdvancePayment()) })
        }
        items(rows, key = { it.payment.id }) { r ->
            val p = r.payment
            val caption = when {
                !r.counts -> if (p.deletedAt != null) "Deleted" else "Reversed"
                r.open.isZero -> "Recovered"
                r.recovered.isPositive -> "${r.open.inr()} open"
                else -> "Open"
            }
            BlCard(Modifier.fillMaxWidth(), onClick = { open = r }, padding = PaddingValues(BlSpace.md)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end = BlSpace.sm)) {
                        BlText("${s.payee(p).ifBlank { "—" }} (${s.accountShort(p)})", BlTheme.type.titleSm, maxLines = 1,
                            color = if (r.counts) c.onSurface else c.onSurfaceSecondary)
                        BlText(listOf(IndianFormat.date(p.epochDay), p.notes.ifBlank { p.mode.label }).joinToString(" • "), BlTheme.type.monoSm, color = c.onSurfaceSecondary, maxLines = 1)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        BlText(Money(p.amountPaise).inr(), BlTheme.type.monoSm, color = if (r.counts) c.onSurface else c.onSurfaceMuted)
                        BlText(caption, BlTheme.type.bodySm, color = if (r.open.isPositive) c.warning else c.onSurfaceSecondary)
                    }
                }
            }
        }
        if (rows.isNotEmpty()) item {
            BlInfoNote("An advance counts as paid on its account when it is given. Recoveries record how it was adjusted against later bills; they don't change the account balance.", icon = "info")
        }
    }
    open?.let { r -> AdvanceSheet(r, s, vm, nav) { open = null } }
}

@Composable
private fun AdvanceSheet(r: AdvanceRow, s: LedgerSnapshot, vm: LedgerViewModel, nav: NavController, onDismiss: () -> Unit) {
    val p = r.payment
    var amount by rememberSaveable { mutableStateOf(IndianFormat.rupees(r.open, symbol = false).takeIf { r.open.isPositive } ?: "") }
    var date by rememberSaveable { mutableStateOf(vm.today) }
    var note by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    BlBottomSheet("Advance ${Money(p.amountPaise).inr()}", onDismiss) {
        Column(Modifier.padding(horizontal = BlSpace.page), verticalArrangement = Arrangement.spacedBy(BlSpace.md)) {
            BlCard(Modifier.fillMaxWidth(), verticalSpacing = BlSpace.xs) {
                BlKeyValue("Given to", "${s.payee(p).ifBlank { "—" }} (${s.accountShort(p)})", mono = false)
                BlKeyValue("Date", IndianFormat.date(p.epochDay))
                BlKeyValue("Recovered", r.recovered.inr())
                BlKeyValue("Open", r.open.inr(), emphasis = true)
            }
            s.recoveries.filter { it.advancePaymentId == p.id }.sortedBy { it.epochDay }.forEach { rec ->
                BlKeyValue("${IndianFormat.date(rec.epochDay)} ${rec.note}".trim(), "−" + Money(rec.amountPaise).inr())
            }
            if (r.counts && r.open.isPositive) {
                BlTextField(amount, { amount = it; error = null }, label = "Recovered amount (₹)", style = FieldStyle.MONO, keyboardType = KeyboardType.Decimal, error = error)
                BlDateField(date, { date = it }, label = "Recovered on", maxDate = vm.today)
                BlTextField(note, { note = it }, label = "Note", placeholder = "e.g. Deducted from weekly bill")
                BlButton("Record recovery", Modifier.fillMaxWidth()) {
                    val m = Money.parse(amount)
                    if (m == null || !m.isPositive) error = "Enter an amount greater than ₹0"
                    else vm.recordRecovery(p.id, m, date.toEpochDay(), note, onDismiss)
                }
            }
            BlButton("View payment", Modifier.fillMaxWidth(), style = BlButtonStyle.SECONDARY) { onDismiss(); nav.navigate(S075PaymentDetail(p.id)) }
        }
    }
}

// ------------------------------------------------------------------ 077

/** Who receives an advance on 077. */
sealed interface Recipient { val label: String }
data class WorkerRecipient(val worker: WorkerEntity) : Recipient { override val label = "${worker.name} (${worker.kind.label})" }
data class ContractorRecipient(val contractor: ContractorEntity) : Recipient { override val label = "${contractor.name} (Contractor)" }
data object OtherRecipient : Recipient { override val label = "Someone else" }

enum class DeductionPlan(val label: String) {
    NEXT_BILL("Deduct from next weekly bill"), WEEKLY("Deduct a fixed amount per week"), FINAL("Adjust on final settlement")
}

data class AdvanceFormState(
    val recipient: Recipient? = null,
    val payee: String = "",
    val target: PayTarget? = null,
    val amount: String = "",
    val mode: PaymentMode = PaymentMode.CASH,
    val date: LocalDate = LocalDate.now(),
    val plan: DeductionPlan = DeductionPlan.NEXT_BILL,
    val weekly: String = "",
    val note: String = "",
    val errors: Map<String, String> = emptyMap(),
    val saving: Boolean = false,
)

@HiltViewModel
class AdvanceFormViewModel @Inject constructor(
    handle: SavedStateHandle,
    data: LedgerData,
    private val ledger: LedgerRepository,
    private val workforce: WorkforceRepository,
    time: TimeSource,
) : ViewModel() {
    /** One per form: a second tap or a retry can't record the money twice. */
    private val kept = KeptForm(handle); private val operationId = kept.operationId
    private val workerId = handle.toRoute<S077AddAdvancePayment>().workerId
    val today: LocalDate = time.today()
    val snapshot = data.snapshot().stateIn(viewModelScope, SharingStarted.Eagerly, LedgerSnapshot(today = today))
    private val _s = MutableStateFlow(AdvanceFormState(date = today))
    val state = _s.asStateFlow()
    /** The advance this form had just recorded when Android closed the app. */
    val recorded = MutableStateFlow<Long?>(null)

    init {
        viewModelScope.launch {
            kept.recorded(ledger::recorded)?.let { recorded.value = it; return@launch }
            val e = kept.entries
            if (e == null) { if (workerId > 0) snapshot.first { it.loaded }.worker(workerId)?.let { choose(WorkerRecipient(it)).join() } }
            else {
                val s = snapshot.first { it.loaded }; val account = e.id("account"); val supplier = e.id("supplier")
                val who = when { e.id("worker") != null -> s.worker(e.id("worker"))?.let(::WorkerRecipient); e.id("contractor") != null -> s.contractor(e.id("contractor"))?.let(::ContractorRecipient); e["other"] != null -> OtherRecipient; else -> null }
                _s.update { it.copy(recipient = who, target = targets(s).firstOrNull { t -> (account != null || supplier != null) && t.workAccountId == account && t.supplierId == supplier }, payee = e.text("payee", it.payee), amount = e.text("amount", it.amount), mode = e.choice("mode", it.mode),
                    date = e.date("date") ?: it.date, plan = e.choice("plan", it.plan), weekly = e.text("weekly", it.weekly), note = e.text("note", it.note)) }
            }
            kept.keep(viewModelScope, _s) { mapOf("worker" to (it.recipient as? WorkerRecipient)?.worker?.id, "contractor" to (it.recipient as? ContractorRecipient)?.contractor?.id, "other" to true.takeIf { _ -> it.recipient == OtherRecipient }, "account" to it.target?.workAccountId, "supplier" to it.target?.supplierId,
                "payee" to it.payee, "amount" to it.amount, "mode" to it.mode.name, "date" to it.date, "plan" to it.plan.name, "weekly" to it.weekly, "note" to it.note) }
        }
    }

    /** Payable accounts for the picker: active work accounts and suppliers (archived accounts take no new advances). */
    fun targets(s: LedgerSnapshot): List<PayTarget> =
        s.finance.activeWorkAccounts.map { (a, sum) -> PayTarget(a.id, null, "${a.label()} (Due: ${sum.outstanding.inr()})", sum.balance) } +
            s.finance.ledger.suppliers.map { sup -> PayTarget(null, sup.id, "Supplier — ${sup.name}", s.finance.supplier(sup.id)?.balance ?: Money.ZERO) }

    fun edit(f: (AdvanceFormState) -> AdvanceFormState) = _s.update(f)

    /** Picks a recipient and defaults the account: the worker's current assignment or last payment, the contractor's account. */
    fun choose(r: Recipient) = viewModelScope.launch {
        val s = snapshot.value
        val accountId: Long? = when (r) {
            is WorkerRecipient -> workforce.observeWorkerAssignments(r.worker.id).first().filter { it.toEpochDay == null || it.toEpochDay!! >= today.toEpochDay() }
                .maxByOrNull { it.fromEpochDay }?.workAccountId ?: s.payments.firstOrNull { it.workerId == r.worker.id && it.workAccountId != null }?.workAccountId
            is ContractorRecipient -> s.finance.activeWorkAccounts.firstOrNull { it.first.contractorId == r.contractor.id }?.first?.id
            OtherRecipient -> null
        }
        val t = targets(s).firstOrNull { accountId != null && it.workAccountId == accountId }
        _s.update { it.copy(recipient = r, target = t ?: it.target, errors = it.errors - "recipient" - "account") }
    }

    fun save(onSaved: () -> Unit) = viewModelScope.launch {
        val f = _s.value
        val amount = Money.parse(f.amount)
        val weekly = if (f.plan == DeductionPlan.WEEKLY) Money.parse(f.weekly) else null
        val errors = buildMap {
            if (f.recipient == null) put("recipient", "Choose who receives the advance")
            if (f.recipient == OtherRecipient && f.payee.isBlank()) put("payee", "Enter the name of the person paid")
            if (f.target == null) put("account", "Choose the account the advance belongs to")
            if (amount == null || !amount.isPositive) put("amount", "Enter an amount greater than ₹0")
            if (f.plan == DeductionPlan.WEEKLY && (weekly == null || !weekly.isPositive)) put("weekly", "Enter the weekly deduction")
            if (weekly != null && amount != null && weekly > amount) put("weekly", "Weekly deduction can't exceed the advance")
        }
        if (errors.isNotEmpty()) { _s.update { it.copy(errors = errors) }; return@launch }
        val s = snapshot.value
        val r = f.recipient!!
        val plan = if (f.plan == DeductionPlan.WEEKLY) "Deduct ${weekly!!.inr()} per week" else f.plan.label
        val p = PaymentEntity(
            projectId = s.projectId, workAccountId = f.target!!.workAccountId, supplierId = f.target.supplierId,
            workerId = (r as? WorkerRecipient)?.worker?.id, contractorId = (r as? ContractorRecipient)?.contractor?.id,
            type = PaymentType.ADVANCE, amountPaise = amount!!.paise, epochDay = f.date.toEpochDay(), mode = f.mode,
            payeeName = when (r) { is WorkerRecipient -> r.worker.name; is ContractorRecipient -> r.contractor.name; OtherRecipient -> f.payee.trim() },
            notes = listOf(plan, f.note.trim()).filter { it.isNotBlank() }.joinToString(" · "),
            verification = VerificationStatus.VERIFIED, createdAt = 0, updatedAt = 0,
        )
        _s.update { it.copy(saving = true) }
        when (val res = ledger.savePayment(p, operationId = operationId)) {
            is Outcome.Success -> onSaved()
            is Outcome.Invalid -> _s.update { it.copy(errors = res.errors, saving = false) }
            is Outcome.Failure -> _s.update { it.copy(errors = mapOf("amount" to res.message), saving = false) }
        }
    }
}

/** 077 — Issue advance: recipient (worker, contractor or other), account, amount, mode, date and deduction plan. Saved as type ADVANCE. */
@Composable
fun AddAdvanceScreen(nav: NavController, vm: AdvanceFormViewModel = hiltViewModel()) {
    val f by vm.state.collectAsStateWithLifecycle()
    val s by vm.snapshot.collectAsStateWithLifecycle()
    val recipients: List<Recipient> = s.workers.filter { it.isActive }.map(::WorkerRecipient) + s.contractors.filter { it.isActive }.map(::ContractorRecipient) + OtherRecipient
    val targets = remember(s) { vm.targets(s) }
    val onSaved: () -> Unit = { if (!nav.popBackStack<S076AdvancePaymentsList>(inclusive = false)) { nav.popBackStack(); nav.navigate(S076AdvancePaymentsList) } }
    val recorded by vm.recorded.collectAsStateWithLifecycle()
    androidx.compose.runtime.LaunchedEffect(recorded) { if (recorded != null) onSaved() }
    BlScreen(
        title = "Issue advance", onBack = { nav.popBackStack() },
        bottomBar = {
            BlButton(if (f.saving) "Saving…" else "Save Advance", Modifier.fillMaxWidth(), enabled = !f.saving) {
                vm.save(onSaved)
            }
        },
    ) {
        BlDropdown(recipients, f.recipient, { it.label }, { vm.choose(it) }, fieldLabel = "Recipient", required = true, error = f.errors["recipient"], placeholder = "Choose recipient")
        if (f.recipient == OtherRecipient) BlTextField(f.payee, { v -> vm.edit { it.copy(payee = v, errors = it.errors - "payee") } }, label = "Paid to", required = true,
            placeholder = "Name of the person paid", error = f.errors["payee"])
        BlDropdown(targets, targets.firstOrNull { it.workAccountId == f.target?.workAccountId && it.supplierId == f.target?.supplierId }, { it.label },
            { v -> vm.edit { it.copy(target = v, errors = it.errors - "account") } }, fieldLabel = "Work account / supplier", required = true,
            error = f.errors["account"], placeholder = "Choose account")
        BlTextField(f.amount, { v -> vm.edit { it.copy(amount = v, errors = it.errors - "amount") } }, label = "Advance amount (₹)", required = true,
            placeholder = "0", style = FieldStyle.MONO, keyboardType = KeyboardType.Decimal, error = f.errors["amount"])
        Column(verticalArrangement = Arrangement.spacedBy(BlSpace.xs)) {
            BlFieldLabel("Payment method")
            BlSegmented(listOf(PaymentMode.CASH to "Cash", PaymentMode.UPI to "UPI", PaymentMode.BANK_TRANSFER to "Bank", PaymentMode.CHEQUE to "Cheque"), f.mode, { v -> vm.edit { it.copy(mode = v) } })
        }
        BlDateField(f.date, { d -> vm.edit { it.copy(date = d) } }, label = "Date", maxDate = vm.today)
        BlDropdown(DeductionPlan.entries, f.plan, { it.label }, { v -> vm.edit { it.copy(plan = v) } }, fieldLabel = "Deduction plan")
        if (f.plan == DeductionPlan.WEEKLY) BlTextField(f.weekly, { v -> vm.edit { it.copy(weekly = v, errors = it.errors - "weekly") } }, label = "Deduct per week (₹)",
            required = true, style = FieldStyle.MONO, keyboardType = KeyboardType.Decimal, error = f.errors["weekly"])
        BlTextField(f.note, { v -> vm.edit { it.copy(note = v) } }, label = "Note", placeholder = "e.g. Initial advance")
        BlInfoNote("An advance counts as paid on the chosen account immediately. It never changes the account's cost.", icon = "info")
        if (f.target?.balance?.isNegative == true) BlBadge("This account is already overpaid by ${(-f.target!!.balance).inr()}", tone = com.buildledger.core.designsystem.component.BadgeTone.WARNING)
    }
}


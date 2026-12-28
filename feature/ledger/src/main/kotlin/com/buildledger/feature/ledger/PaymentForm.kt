package com.buildledger.feature.ledger

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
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
import com.buildledger.core.data.repo.FinanceRepository
import com.buildledger.core.data.repo.AllocationRepository
import com.buildledger.core.data.repo.LedgerRepository
import com.buildledger.core.data.repo.ProjectRepository
import com.buildledger.core.database.entity.PaymentEntity
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.component.BadgeTone
import com.buildledger.core.designsystem.component.BlAlertBanner
import com.buildledger.core.designsystem.component.BlButton
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlConfirmDialog
import com.buildledger.core.designsystem.component.BlDateField
import com.buildledger.core.designsystem.component.BlDropdown
import com.buildledger.core.designsystem.component.BlFieldLabel
import com.buildledger.core.designsystem.component.BlNavRow
import com.buildledger.core.designsystem.component.BlScreen
import com.buildledger.core.designsystem.component.BlSegmented
import com.buildledger.core.designsystem.component.BlTextField
import com.buildledger.core.designsystem.component.FieldStyle
import com.buildledger.core.finance.PayeeNames
import com.buildledger.core.finance.Recipient
import com.buildledger.core.finance.RecipientKind
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import com.buildledger.core.model.PaymentMode
import com.buildledger.core.model.PaymentType
import com.buildledger.core.model.VerificationStatus
import com.buildledger.core.navigation.S073AddPayment
import com.buildledger.core.navigation.S074EditPayment
import com.buildledger.core.navigation.S089PaymentValidationErrorState
import com.buildledger.core.navigation.S090PaymentSuccessState
import com.buildledger.core.navigation.S295WagesToPay
import com.buildledger.core.navigation.navigateReplacing
import com.buildledger.core.ui.KeptForm
import com.buildledger.core.ui.inr
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

/** A payable account: work account or supplier, with its current balance for the dropdown label. */
data class PayTarget(val workAccountId: Long?, val supplierId: Long?, val label: String, val balance: Money)

data class PaymentFormState(
    val target: PayTarget? = null,
    val type: PaymentType = PaymentType.PAYMENT,
    val amount: String = "",
    val mode: PaymentMode = PaymentMode.UPI,
    val date: LocalDate = LocalDate.now(),
    val reference: String = "",
    val payee: String = "",
    val verified: Boolean = true,
    val errors: Map<String, String> = emptyMap(),
    val saving: Boolean = false,
    val duplicates: List<PaymentEntity> = emptyList(),
    val overpayBy: Money? = null,
    val original: PaymentEntity? = null,
    /** Who worked on the chosen work, or its contractor. */
    val people: List<Pair<Recipient, String>> = emptyList(),
    /** Off: the name stays a mere text. */
    val count: Boolean = true,
) {
    /** The one the typed name can only mean. A payment recorded before is given to somebody on its own page, with a history. */
    val meant: Pair<Recipient, String>? get() = if (original != null || target?.workAccountId == null) null else PayeeNames.meant(payee, people) { it.second }
}

/** 073 Add payment / 074 Edit payment ("Log payment"). */
@HiltViewModel
class PaymentFormViewModel @Inject constructor(
    handle: SavedStateHandle,
    projects: ProjectRepository,
    finance: FinanceRepository,
    private val ledger: LedgerRepository,
    private val payees: AllocationRepository,
    private val time: TimeSource,
) : ViewModel() {
    /** One per form: a second tap or a retry can't record the money twice. */
    private val kept = KeptForm(handle); private val operationId = kept.operationId
    private val add = runCatching { handle.toRoute<S073AddPayment>() }.getOrNull()
    private val editId = runCatching { handle.toRoute<S074EditPayment>().paymentId }.getOrDefault(0L)
    private val _s = MutableStateFlow(PaymentFormState(date = time.today()))
    val state = _s.asStateFlow()
    /** The payment this form had just recorded when Android closed the app. */
    val recorded = MutableStateFlow<Long?>(null)
    val today: LocalDate = time.today()
    private var projectId = 0L

    @OptIn(ExperimentalCoroutinesApi::class)
    val targets = projects.observeActiveProject().flatMapLatest { p ->
        if (p == null) flowOf(emptyList()) else finance.observeFinance(p.id).map { f ->
            f.workAccounts.map { (a, s) -> PayTarget(a.id, null, "Account ${a.code} — ${a.name}${if (a.archivedAt != null) " [archived]" else ""} (${if (s.overpayment.isPositive) "Overpaid: ${s.overpayment.inr()}" else "Due: ${s.outstanding.inr()}"})", s.balance) } +
                f.ledger.suppliers.map { sup -> PayTarget(null, sup.id, "Supplier — ${sup.name} (Due: ${(f.supplier(sup.id)?.outstanding ?: Money.ZERO).inr()})", f.supplier(sup.id)?.balance ?: Money.ZERO) }
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    init {
        viewModelScope.launch {
            projectId = projects.observeActiveProject().first()?.id ?: 0
            kept.recorded(ledger::recorded)?.let { recorded.value = it; return@launch }
            load(); keep()
            _s.map { it.target?.workAccountId }.distinctUntilChanged().collectLatest { a -> val people = a?.let { payees.named(it) }.orEmpty(); _s.update { it.copy(people = people) } }
        }
    }

    private suspend fun load() {
            if (editId > 0) {
                val p = ledger.payment(editId) ?: return
                val t = targets.first { it.isNotEmpty() }.firstOrNull { it.workAccountId == p.workAccountId && it.supplierId == p.supplierId }
                _s.value = PaymentFormState(t, p.type, IndianFormat.rupees(Money(p.amountPaise), symbol = false), p.mode, LocalDate.ofEpochDay(p.epochDay),
                    p.reference, p.payeeName, p.verification == VerificationStatus.VERIFIED, original = p)
            } else if (add != null && (add.accountId > 0 || add.supplierId > 0)) {
                val t = targets.first { it.isNotEmpty() }.firstOrNull { (add.accountId > 0 && it.workAccountId == add.accountId) || (add.supplierId > 0 && it.supplierId == add.supplierId) }
                _s.update { it.copy(target = t, amount = t?.balance?.takeIf { b -> b.isPositive }?.let { b -> IndianFormat.rupees(b, symbol = false) } ?: "") }
            }
    }

    private suspend fun keep() {
        kept.entries?.let { e ->
            val account = e.id("account"); val supplier = e.id("supplier")
            val t = if (account != null || supplier != null) targets.first { it.isNotEmpty() }.firstOrNull { it.workAccountId == account && it.supplierId == supplier } else null
            _s.update { it.copy(target = t, type = e.choice("type", it.type), amount = e.text("amount", it.amount), mode = e.choice("mode", it.mode), date = e.date("date") ?: it.date, reference = e.text("reference", it.reference), payee = e.text("payee", it.payee), verified = e.yes("verified", it.verified), count = e.yes("count", it.count)) }
        }
        kept.keep(viewModelScope, _s) { mapOf("account" to it.target?.workAccountId, "supplier" to it.target?.supplierId, "type" to it.type.name, "amount" to it.amount, "mode" to it.mode.name, "date" to it.date, "reference" to it.reference, "payee" to it.payee, "verified" to it.verified, "count" to it.count) }
    }

    /** Emits (accountId, supplierId, amountPaise) when the amount exceeds the balance: the screen shows state 089. */
    val overpay = kotlinx.coroutines.flow.MutableSharedFlow<Triple<Long, Long, Long>>(extraBufferCapacity = 1)

    /** The account, amount and day for which "Save anyway" was pressed when an equal payment was there already; also after the page 089 in between. */
    private var both: Triple<Long?, Long, Long>? = null

    fun edit(f: (PaymentFormState) -> PaymentFormState) = _s.update(f)
    fun dismissWarnings() = _s.update { it.copy(duplicates = emptyList(), overpayBy = null, saving = false) }

    private fun entity(s: PaymentFormState, amount: Money) = (s.original ?: PaymentEntity(projectId = projectId, type = s.type, amountPaise = 0, epochDay = 0, mode = s.mode, createdAt = 0, updatedAt = 0)).copy(
        projectId = s.original?.projectId ?: projectId, workAccountId = s.target?.workAccountId, supplierId = s.target?.supplierId, type = s.type,
        amountPaise = amount.paise, epochDay = s.date.toEpochDay(), mode = s.mode, reference = s.reference.trim(), payeeName = s.payee.trim(),
        workerId = s.original?.workerId ?: paidTo(s, RecipientKind.WORKER), contractorId = s.original?.contractorId ?: paidTo(s, RecipientKind.CONTRACTOR),
        // An edit keeps a DISPUTED (or UNVERIFIED) status unless the user turns "Verified payment" on.
        verification = if (s.verified) VerificationStatus.VERIFIED
            else s.original?.verification?.takeIf { it != VerificationStatus.VERIFIED } ?: VerificationStatus.UNVERIFIED,
    )

    private fun paidTo(s: PaymentFormState, kind: RecipientKind): Long? = s.meant?.first?.takeIf { s.count && it.kind == kind }?.id

    /**
     * The account's balance before this payment: on an edit the original entry is taken back out first, but only when it
     * was counted on the same account (a PAYMENT/ADVANCE raised "paid", so it is added back; a REFUND lowered it, so it is
     * subtracted back). Anything else (another account, a reversal, a deleted entry) leaves the balance as is.
     */
    private fun balanceBefore(s: PaymentFormState): Money {
        val t = s.target ?: return Money.ZERO
        val o = s.original?.takeIf { it.deletedAt == null && it.workAccountId == t.workAccountId && it.supplierId == t.supplierId }
            ?: return t.balance
        return when (o.type) {
            PaymentType.PAYMENT, PaymentType.ADVANCE -> t.balance + Money(o.amountPaise)
            PaymentType.REFUND -> t.balance - Money(o.amountPaise)
            else -> t.balance
        }
    }

    /** The most that can be paid without overpaying (shown by state 089). */
    fun maxWithoutOverpaying(): Money = balanceBefore(_s.value).coerceAtLeastZero()

    /**
     * Validates and collects warnings: a possible duplicate first, then "would overpay" (state 089).
     * [force] saves despite both; [skipDuplicates] (the duplicate dialog's "Save anyway") still runs the overpay check.
     */
    fun save(force: Boolean, onSaved: (Long) -> Unit, onInvalid: () -> Unit, skipDuplicates: Boolean = false) = viewModelScope.launch {
        // Claimed synchronously (viewModelScope runs on Main.immediate) before any suspension: a second tap is ignored.
        if (_s.value.saving) return@launch
        _s.update { it.copy(saving = true) }
        val s = _s.value
        val amount = Money.parse(s.amount)
        val errors = buildMap {
            if (s.target == null) put("account", "Choose the work account or supplier")
            if (amount == null || !amount.isPositive) put("amount", "Enter an amount greater than ₹0")
        }
        if (errors.isNotEmpty()) { _s.update { it.copy(errors = errors, saving = false) }; onInvalid(); return@launch }
        val e = entity(s, amount!!); val what = Triple(e.workAccountId, e.amountPaise, e.epochDay); if (skipDuplicates) both = what
        if (!force) {
            if (!skipDuplicates) {
                val dups = ledger.similarPayments(e)
                if (dups.isNotEmpty()) { _s.update { it.copy(duplicates = dups, saving = false) }; return@launch }
            }
            // Somebody who corrects a payment to a smaller amount makes an overpayment smaller, or ends it: no question then.
            val smaller = s.original?.let { o -> (o.type == PaymentType.PAYMENT || o.type == PaymentType.ADVANCE) && o.workAccountId == s.target?.workAccountId && o.supplierId == s.target?.supplierId && amount <= Money(o.amountPaise) } == true
            val over = s.type == PaymentType.PAYMENT && !smaller && amount > balanceBefore(s)
            if (over) {
                _s.update { it.copy(duplicates = emptyList(), saving = false) }
                overpay.tryEmit(Triple(s.target!!.workAccountId ?: 0, s.target.supplierId ?: 0, amount.paise)); return@launch
            }
        }
        _s.update { it.copy(saving = true, duplicates = emptyList(), overpayBy = null) }
        when (val r = ledger.savePayment(e, operationId = operationId, asked = both == what)) {
            is Outcome.Success -> onSaved(r.value)
            is Outcome.Invalid -> { _s.update { it.copy(errors = r.errors, saving = false) }; onInvalid() }
            is Outcome.Failure -> _s.update { it.copy(errors = mapOf("amount" to r.message), saving = false) }
        }
    }

    /**
     * State 089 "Record excess as advance": the part that settles the outstanding balance is saved as a PAYMENT and only
     * the excess as a separate ADVANCE on the same account (same date, mode, reference and worker), so nothing is counted twice.
     */
    fun saveWithExcessAsAdvance(onSaved: (Long) -> Unit, onInvalid: () -> Unit) = viewModelScope.launch {
        if (_s.value.saving) return@launch
        _s.update { it.copy(saving = true) }
        val s = _s.value
        val amount = Money.parse(s.amount)
        // Invalid input: release the claim and let save() report the validation errors.
        if (s.target == null || amount == null || !amount.isPositive) { _s.update { it.copy(saving = false) }; save(true, onSaved, onInvalid); return@launch }
        val due = balanceBefore(s).coerceAtLeastZero()
        val excess = amount - due
        _s.update { it.copy(saving = true, duplicates = emptyList(), overpayBy = null) }
        fun fail(r: Outcome<Long>) {
            when (r) {
                is Outcome.Invalid -> { _s.update { it.copy(errors = r.errors, saving = false) }; onInvalid() }
                is Outcome.Failure -> _s.update { it.copy(errors = mapOf("amount" to r.message), saving = false) }
                is Outcome.Success -> Unit
            }
        }
        // Nothing due (or not actually over): a single entry, as an advance when the account is already settled.
        if (!due.isPositive || !excess.isPositive) {
            val single = entity(s, amount).copy(type = if (!due.isPositive) PaymentType.ADVANCE else s.type)
            when (val r = ledger.savePayment(single, operationId = operationId)) { is Outcome.Success -> onSaved(r.value); else -> fail(r) }
            return@launch
        }
        val payment = entity(s, due).copy(type = PaymentType.PAYMENT)
        val advance = payment.copy(id = 0, type = PaymentType.ADVANCE, amountPaise = excess.paise, receiptAttachmentId = null,
            reversesPaymentId = null, createdAt = 0, updatedAt = 0, deletedAt = null, deleteReason = "")
        // Both entries or neither (one transaction).
        when (val r = ledger.savePaymentWithAdvance(payment, advance, operationId)) {
            is Outcome.Success -> onSaved(r.value)
            else -> fail(r)
        }
    }
}

@Composable
fun PaymentFormScreen(nav: NavController, editing: Boolean, vm: PaymentFormViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val targets by vm.targets.collectAsStateWithLifecycle()
    val onSaved: (Long) -> Unit = { id -> nav.navigate(S090PaymentSuccessState(id)) { popUpTo<S073AddPayment> { inclusive = true }; if (editing) popUpTo<S074EditPayment> { inclusive = true } } }
    val onInvalid: () -> Unit = {}
    val recorded by vm.recorded.collectAsStateWithLifecycle()
    androidx.compose.runtime.LaunchedEffect(recorded) { recorded?.let(onSaved) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        vm.overpay.collect { (a, sup, amt) ->
            // 089 shows the edit-adjusted maximum (the route carries only account and amount).
            nav.currentBackStackEntry?.savedStateHandle?.set(OVERPAY_MAX, vm.maxWithoutOverpaying().paise)
            nav.navigate(S089PaymentValidationErrorState(a, sup, amt))
        }
    }
    // State 089 returns "advance" (record as advance) or "verify" (record and flag for verification).
    val result = nav.currentBackStackEntry?.savedStateHandle?.getStateFlow<String?>(OVERPAY_RESULT, null)?.collectAsStateWithLifecycle()
    androidx.compose.runtime.LaunchedEffect(result?.value) {
        when (result?.value) {
            "advance" -> vm.saveWithExcessAsAdvance(onSaved, onInvalid)
            "verify" -> { vm.edit { it.copy(verified = false) }; vm.save(true, onSaved, onInvalid) }
        }
        if (result?.value != null) nav.currentBackStackEntry?.savedStateHandle?.set(OVERPAY_RESULT, null)
    }
    BlScreen(
        title = if (editing) "Edit payment" else "Log payment", onBack = { nav.popBackStack() },
        bottomBar = { BlButton(if (s.saving) "Saving…" else "Save Payment", Modifier.fillMaxWidth(), enabled = !s.saving) { vm.save(false, onSaved, onInvalid) } },
    ) {
        // A wage belongs to one person: paid from there it lowers what remains for exactly that one.
        if (!editing && s.target?.supplierId == null) BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = BlSpace.md, vertical = BlSpace.xs), verticalSpacing = 0.dp) { BlNavRow(stringResource(R.string.ledger_one_worker), icon = "groups", subtitle = stringResource(R.string.ledger_wages_hint)) { nav.navigateReplacing(S295WagesToPay) } }
        BlDropdown(targets, targets.firstOrNull { it.workAccountId == s.target?.workAccountId && it.supplierId == s.target?.supplierId } ?: s.target, { it.label },
            { v -> vm.edit { it.copy(target = v, errors = it.errors - "account") } }, fieldLabel = "Work account / Payee", required = true, error = s.errors["account"], placeholder = "Choose account")
        BlTextField(s.amount, { v -> vm.edit { it.copy(amount = v, errors = it.errors - "amount") } }, label = "Amount (₹)", required = true, placeholder = "0",
            style = FieldStyle.DISPLAY, keyboardType = KeyboardType.Decimal, error = s.errors["amount"])
        Column(verticalArrangement = Arrangement.spacedBy(BlSpace.xs)) {
            BlFieldLabel("Payment method")
            BlSegmented(listOf(PaymentMode.UPI to "UPI", PaymentMode.CASH to "Cash", PaymentMode.BANK_TRANSFER to "Bank", PaymentMode.CHEQUE to "Cheque"), s.mode, { v -> vm.edit { it.copy(mode = v) } }, height = 48.dp)
        }
        Column(verticalArrangement = Arrangement.spacedBy(BlSpace.xs)) {
            BlFieldLabel("Type")
            BlSegmented(listOf(PaymentType.PAYMENT to "Payment", PaymentType.ADVANCE to "Advance", PaymentType.REFUND to "Refund"), s.type, { v -> vm.edit { it.copy(type = v) } })
        }
        BlDateField(s.date, { d -> vm.edit { it.copy(date = d, errors = it.errors - "date") } }, label = "Payment date", maxDate = vm.today, error = s.errors["date"])
        BlTextField(s.reference, { v -> vm.edit { it.copy(reference = v) } }, label = "Reference / Note", placeholder = "UPI Ref # or cash voucher note")
        BlTextField(s.payee, { v -> vm.edit { it.copy(payee = v, count = true) } }, label = "Paid to", placeholder = "Name of the person who received it")
        // Seen before it is saved: the name is only taken for somebody of this work when nobody else can be meant, and it can be switched off.
        s.meant?.let { (who, name) -> com.buildledger.core.designsystem.component.BlSwitchRow(stringResource(R.string.ledger_count, name), s.count, { v -> vm.edit { it.copy(count = v) } }, subtitle = stringResource(if (who.kind == RecipientKind.WORKER) R.string.ledger_count_hint else R.string.ledger_count_contractor)) }
        com.buildledger.core.designsystem.component.BlSwitchRow("Verified payment", s.verified, { v -> vm.edit { it.copy(verified = v) } },
            subtitle = "Turn off if you still need to confirm this payment with the receiver")
        if (s.target != null && s.target!!.balance.isNegative) BlAlertBanner("This account is already overpaid", "Overpaid by ${(-s.target!!.balance).inr()}. " + if (s.original != null) stringResource(R.string.pay_smaller) else "Recording more will increase the overpayment.", tone = BadgeTone.WARNING)
    }
    if (s.duplicates.isNotEmpty() || s.overpayBy != null) {
        val body = buildString {
            if (s.duplicates.isNotEmpty()) append("A payment of ${s.duplicates.first().amountPaise.let { Money(it).inr() }} on ${IndianFormat.date(s.duplicates.first().epochDay)} already exists on this account. ")
            s.overpayBy?.let { append("This will make the account overpaid by ${it.inr()}. It will be flagged for verification and kept separate from other dues.") }
        }
        BlConfirmDialog("Possible duplicate payment", body, "Save anyway",
            onConfirm = { vm.save(false, onSaved, onInvalid, skipDuplicates = true) }, onDismiss = vm::dismissWarnings, icon = "warning", destructive = false)
    }
}

const val OVERPAY_RESULT = "overpay_result"
const val OVERPAY_MAX = "overpay_max"

private val Int.dp get() = androidx.compose.ui.unit.Dp(this.toFloat())

package com.buildledger.feature.workforce

import androidx.annotation.StringRes
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
import com.buildledger.core.database.entity.PaymentEntity
import com.buildledger.core.database.entity.RateHistoryEntity
import com.buildledger.core.database.entity.WorkAccountEntity
import com.buildledger.core.database.entity.WorkerEntity
import com.buildledger.core.database.entity.kind
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BlAlertBanner
import com.buildledger.core.designsystem.component.BlButton
import com.buildledger.core.designsystem.component.BlButtonStyle
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlChip
import com.buildledger.core.designsystem.component.BlConfirmDialog
import com.buildledger.core.designsystem.component.BlDateField
import com.buildledger.core.designsystem.component.BlDropdown
import com.buildledger.core.designsystem.component.BlEmptyState
import com.buildledger.core.designsystem.component.BlFieldLabel
import com.buildledger.core.designsystem.component.BlIconButton
import com.buildledger.core.designsystem.component.BlInfoNote
import com.buildledger.core.designsystem.component.BlKeyValue
import com.buildledger.core.designsystem.component.BlListScreen
import com.buildledger.core.designsystem.component.BlOutline
import com.buildledger.core.designsystem.component.BlOverline
import com.buildledger.core.designsystem.component.BlScreen
import com.buildledger.core.designsystem.component.BlSegmented
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.designsystem.component.BlTextField
import com.buildledger.core.designsystem.component.FieldStyle
import com.buildledger.core.finance.WageLine
import com.buildledger.core.finance.WorkerPosition
import com.buildledger.core.finance.WorkforceMath
import com.buildledger.core.model.AttendanceStatus
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import com.buildledger.core.model.PaymentMode
import com.buildledger.core.model.PaymentType
import com.buildledger.core.model.VerificationStatus
import com.buildledger.core.model.WageBasis
import com.buildledger.core.model.WorkerKind
import com.buildledger.core.model.WorkerRole
import com.buildledger.core.model.sumOfMoney
import com.buildledger.core.navigation.S042AddWorker
import com.buildledger.core.navigation.S044WorkerProfile
import com.buildledger.core.navigation.S057MarkSingleAttendance
import com.buildledger.core.navigation.S065EditAttendanceEntry
import com.buildledger.core.navigation.S075PaymentDetail
import com.buildledger.core.navigation.S293WorkerAccount
import com.buildledger.core.navigation.S294PayWorker
import com.buildledger.core.navigation.S296PaidToWhom
import com.buildledger.core.navigation.S300PaymentPdf
import com.buildledger.core.navigation.navigateReplacing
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

/**
 * [WorkforceSnapshot.position] on the accounts that pay by the day or the hour. On work with an agreed price attendance is kept for reference only, so nothing is owed
 * for it. Every account stands on its own: money paid ahead on one never lowers what is owed on another.
 */
fun WorkforceSnapshot.wages(workerId: Long): WorkerPosition = WorkerPosition(workerId, position(workerId).accounts.filter { it.accountId == null || account(it.accountId)?.pricing?.isWage == true })

/** The account a worker's page or payment opens with: the one asked for, else the one where most is owed, else the worker's own. */
fun WorkforceSnapshot.wageAccount(workerId: Long, asked: Long = 0): WorkAccountEntity? = account(asked)
    ?: wages(workerId).accounts.filter { it.due.isPositive }.maxByOrNull { it.due.paise }?.let { account(it.accountId) } ?: defaultAccount(workerId)

/** The accounts a worker has worked on or was paid for, and the one a new day would go to. */
private fun WorkforceSnapshot.accountsOf(workerId: Long, shown: WorkAccountEntity?): List<WorkAccountEntity> = (position(workerId).accounts.mapNotNull { account(it.accountId) } + listOfNotNull(shown)).distinctBy { it.id }

/** Wages were paid without saying who got them (for one work, or for any). It leads to the page where that is said; before, somebody could be paid twice. */
@Composable
private fun NotCounted(s: WorkforceSnapshot, nav: NavController, work: WorkAccountEntity? = null, worker: WorkerEntity? = null) {
    val open = s.openPayments.filter { work == null || it.first.workAccountId == work.id }; if (open.isEmpty()) return
    val mine = if (worker == null || work == null) Money.ZERO else s.notCounted(worker.id, work.id); val missing = open.map { it.second }.filter { it.isPositive }.sumOfMoney { it }
    val title = when { mine.isPositive -> stringResource(R.string.wage_not_counted, mine.inr()); missing.isPositive -> stringResource(R.string.wage_not_counted_nobody, missing.inr()); else -> stringResource(R.string.wage_counted_twice, (-open.sumOfMoney { it.second }).inr()) }
    val body = when { mine.isPositive -> stringResource(R.string.wage_not_counted_mine, worker!!.name); !missing.isPositive -> stringResource(R.string.wage_counted_twice_body); work != null -> stringResource(R.string.wage_not_counted_work, work.label()); else -> stringResource(R.string.wage_not_counted_any) }
    BlAlertBanner(title, body, onClick = { nav.navigate(S296PaidToWhom(work?.id ?: 0)) })
}

/** What remains for a worker, in a few words: "Remaining ₹2,100", "Paid ahead ₹500", "Nothing to pay". */
@Composable
internal fun wagesText(p: WorkerPosition): String = when { p.due.isPositive -> stringResource(R.string.wage_line_remaining, p.due.inr()); p.paidOver.isPositive -> stringResource(R.string.wage_line_ahead, p.paidOver.inr()); else -> stringResource(R.string.wages_none) }

/** "₹700 per day", or "₹90 per hour" for whoever is paid by the hour. */
@Composable
private fun rate(w: WorkerEntity, r: RateHistoryEntity): String = if (w.wageBasis == WageBasis.HOURLY && r.hourlyRatePaise > 0) stringResource(R.string.wage_rate_hour, Money(r.hourlyRatePaise).inr()) else stringResource(R.string.wage_rate, Money(r.dailyRatePaise).inr())

// ---------------------------------------------------------------- 293 One worker

/** 293 — One labourer or mistri: every day worked and every payment with its date, and what remained after it. One work account at a time. */
@Composable
fun WorkerAccountScreen(nav: NavController, workerId: Long, asked: Long, vm: WorkforceViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle(); val c = BlTheme.colors
    var chosen by rememberSaveable { mutableLongStateOf(asked) }
    val w = s.worker(workerId); val account = s.wageAccount(workerId, chosen)
    // The work shown at first stays the one shown, also when everything for it has been paid meanwhile.
    LaunchedEffect(account?.id) { if (chosen == 0L && account != null) chosen = account.id }
    val mine = s.accountsOf(workerId, account); val all = s.wages(workerId)
    val here = all.accounts.firstOrNull { it.accountId == account?.id }; val byDay = account?.pricing?.isWage == true
    val lines = remember(s, account?.id) { account?.let { WorkforceMath.statement(workerId, it.id, s.facts, s.payments) }.orEmpty().asReversed() }
    val due = here?.due ?: Money.ZERO; val ahead = here?.paidOver ?: Money.ZERO; val facts = s.factsOf(workerId).filter { it.accountId == account?.id }
    BlListScreen(
        title = w?.name.orEmpty(), loading = !s.loaded, outline = BlOutline.PAGE, subtitle = w?.let { listOfNotNull(it.kind.label, s.rateOn(workerId)?.let { r -> rate(it, r) }, account?.let { a -> "Account ${a.code}" }).joinToString(" · ") },
        onBack = { nav.popBackStack() }, actions = { if (w != null) { BlIconButton("picture_as_pdf", stringResource(R.string.wage_pdf)) { nav.navigate(S300PaymentPdf(workerId)) }; BlIconButton("person", stringResource(R.string.wage_profile)) { nav.navigate(S044WorkerProfile(workerId)) } } },
        bottomBar = if (w == null || account == null) null else ({
            if (w.isActive) BlButton(stringResource(R.string.wage_attendance), Modifier.weight(1f), style = BlButtonStyle.SECONDARY, icon = "event_available", horizontalPadding = BlSpace.sm) { nav.navigate(S057MarkSingleAttendance(workerId = workerId, accountId = account.id)) }
            BlButton(if (due.isPositive) stringResource(R.string.wage_pay_amount, due.inr()) else stringResource(R.string.wage_pay), Modifier.weight(1f), icon = "payments", horizontalPadding = BlSpace.sm) { nav.navigate(S294PayWorker(workerId, account.id)) }
        }),
        header = if (w == null) null else ({
            if (mine.size > 1) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = BlSpace.page), horizontalArrangement = Arrangement.spacedBy(BlSpace.xs)) { mine.forEach { a -> BlChip("${a.code} · ${a.name}", a.id == account?.id) { chosen = a.id } } }
            Column(Modifier.padding(horizontal = BlSpace.page)) {
                HeroCard(stringResource(if (ahead.isPositive) R.string.wage_ahead else R.string.wage_remaining), if (!byDay) "—" else if (ahead.isPositive) ahead.inr() else due.inr(), borderColor = if (ahead.isPositive) c.warning else c.border) {
                    FigureRow(listOf(Triple(stringResource(R.string.wage_days), IndianFormat.quantity(WorkforceMath.loggedDays(facts)), null), Triple(stringResource(R.string.wage_earned), if (byDay) WorkforceMath.wages(facts).inr() else "—", null),
                        Triple(stringResource(R.string.wage_paid), WorkforceMath.paid(s.payLinesOf(workerId, account?.id)).inr(), null)), Modifier.padding(top = BlSpace.sm))
                    val other = all.due - due; val open = WorkforceMath.unverified(s.payLinesOf(workerId, account?.id))
                    val notes = listOfNotNull(if (!byDay && account != null) stringResource(R.string.wage_agreed, account.label()) else null, if (ahead.isPositive) stringResource(R.string.wage_ahead_hint, ahead.inr()) else null, if (open.isPositive) stringResource(R.string.wage_unverified, open.inr()) else null, if (other.isPositive) stringResource(R.string.wage_elsewhere, other.inr()) else null)
                    notes.forEach { BlText(it, BlTheme.type.bodySm, color = if (ahead.isPositive) c.warning else c.onSurfaceSecondary) }
                }
            }
        }),
    ) {
        if (w == null) { if (s.loaded) item { BlEmptyState("person_off", stringResource(R.string.wage_gone), stringResource(R.string.wage_gone_body)) }; return@BlListScreen }
        if (byDay && s.openPayments.any { it.first.workAccountId == account!!.id }) item { NotCounted(s, nav, account, w) }
        if (all.unlinkedPaid.isPositive) item { BlInfoNote(stringResource(R.string.wage_unlinked, all.unlinkedPaid.inr()), icon = "info") }
        if (lines.isEmpty()) item { BlEmptyState("event_available", stringResource(R.string.wage_empty), stringResource(R.string.wage_empty_body)) } else item { BlOverline(stringResource(R.string.wage_lines)) }
        items(lines, key = { l -> l.attendance?.let { "d${it.id}" } ?: "p${l.payment!!.id}" }) { l -> StatementLine(l, s, byDay) { l.attendance?.let { nav.navigate(S065EditAttendanceEntry(it.id)) } ?: nav.navigate(S075PaymentDetail(l.payment!!.id)) } }
    }
}

@Composable
private fun StatementLine(l: WageLine, s: WorkforceSnapshot, byDay: Boolean, open: () -> Unit) {
    val c = BlTheme.colors; val e = l.attendance?.let { s.entry(it.id) }; val p = l.payment?.let { x -> s.finance.ledger.payments.firstOrNull { it.id == x.id } }
    val what = when { e != null -> shiftLabel(e) + if (e.overtimeHours.signum() > 0) " " + stringResource(R.string.wage_line_overtime, IndianFormat.quantity(e.overtimeHours)) else ""
        p != null -> stringResource(when (p.type) { PaymentType.ADVANCE -> R.string.wage_line_advance; PaymentType.REFUND -> R.string.wage_line_refund; else -> R.string.wage_line_paid }, p.mode.label); else -> "" }
    val more = listOfNotNull(what, (e?.note ?: p?.notes)?.ifBlank { null }, if (p != null && p.verification != VerificationStatus.VERIFIED) stringResource(R.string.wage_line_unverified) else null)
    LineCard(IndianFormat.date(l.epochDay), subtitle = more.joinToString(" · "), monoSubtitle = false, onClick = open) {
        Column(horizontalAlignment = Alignment.End) {
            val figure = when { l.attendance?.line?.includedInContract == true || l.attendance != null && !byDay -> stringResource(R.string.wage_line_reference); l.change.isNegative -> "−" + l.change.abs().inr(); e?.status == AttendanceStatus.ABSENT -> l.change.inr(); else -> "+" + l.change.inr() }
            MonoValue(figure, if (l.payment != null) c.success else c.onSurface)
            if (byDay) BlText(if (l.remaining.isNegative) stringResource(R.string.wage_line_ahead, l.remaining.abs().inr()) else stringResource(R.string.wage_line_remaining, l.remaining.inr()), BlTheme.type.bodySm, color = if (l.remaining.isNegative) c.warning else c.onSurfaceSecondary)
        }
    }
}

// ---------------------------------------------------------------- 294 Pay one worker

/** Something to look at before a payment is stored. */
sealed interface PayQuestion { data class Similar(val day: Long, /** false: it doesn't say who got it. */ val named: Boolean = true) : PayQuestion; data class Ahead(val amount: Money) : PayQuestion; data class Account(val label: String, val over: Money) : PayQuestion }

data class PayForm(
    val account: Long = 0, /** null until something else than the remaining amount is typed. */ val amount: String? = null, val date: LocalDate, val mode: PaymentMode = PaymentMode.CASH, val note: String = "",
    @StringRes val error: Int? = null, val questions: List<PayQuestion> = emptyList(), val saving: Boolean = false, val savedId: Long = 0, val saved: Money = Money.ZERO, val left: Money = Money.ZERO,
)

/**
 * Pays one labourer or mistri. The amount starts with what remains; what is more than that is an advance. The payment names the worker, so it counts for exactly this
 * person, and it is an ordinary payment of the work account: totals, reports, sync and history treat it like any other.
 */
@HiltViewModel
class PayWorkerViewModel @Inject constructor(handle: SavedStateHandle, data: WorkforceData, private val ledger: LedgerRepository, time: TimeSource) : ViewModel() {
    /** One per form: a second tap or a retry can't record the money twice. */
    private val kept = KeptForm(handle); private val storing = Storing(); private val route = handle.toRoute<S294PayWorker>()
    val workerId = route.workerId; val today: LocalDate = time.today()
    val state = data.snapshot().stateIn(viewModelScope, SharingStarted.Eagerly, WorkforceSnapshot(today = today))
    private val _form = MutableStateFlow(PayForm(route.accountId, date = today).let { f -> kept.entries?.let { e -> f.copy(account = e.id("account") ?: f.account, amount = e["amount"], date = e.date("date") ?: f.date, mode = e.choice("mode", f.mode), note = e.text("note", ""), savedId = e.id("saved") ?: 0, saved = Money(e.id("savedAmount") ?: 0), left = Money(e.id("left") ?: 0)) } ?: f })
    val form = _form.asStateFlow()
    init {
        kept.keep(viewModelScope, _form) { mapOf("account" to it.account, "amount" to it.amount, "date" to it.date, "mode" to it.mode.name, "note" to it.note, "saved" to it.savedId, "savedAmount" to it.saved.paise, "left" to it.left.paise) }
        // Closed at the very moment of saving: the payment is there, so the form is done.
        viewModelScope.launch { if (_form.value.savedId == 0L) kept.recorded(ledger::recorded)?.let { id ->
            // The advance that belongs to it was stored right after it.
            val s = state.first { it.loaded }; val pays = s.finance.ledger.payments; val p = pays.firstOrNull { it.id == id }; val more = pays.firstOrNull { it.id == id + 1 && it.type == PaymentType.ADVANCE && p?.type == PaymentType.PAYMENT && it.workerId == workerId && it.epochDay == p.epochDay }
            done(id, Money((p?.amountPaise ?: 0) + (more?.amountPaise ?: 0)), due(s, _form.value)) } }
    }
    private fun done(id: Long, amount: Money, left: Money) = _form.update { it.copy(savedId = id, saved = amount, left = left, saving = false, questions = emptyList(), error = null) }

    fun edit(f: (PayForm) -> PayForm) = _form.update { f(it).copy(error = null) }
    fun dismiss() = _form.update { it.copy(questions = emptyList()) }
    fun account(s: WorkforceSnapshot, f: PayForm): WorkAccountEntity? = s.wageAccount(workerId, f.account)
    fun due(s: WorkforceSnapshot, f: PayForm): Money = account(s, f)?.let { a -> s.wages(workerId).accounts.firstOrNull { it.accountId == a.id }?.due } ?: Money.ZERO
    fun amountText(f: PayForm, due: Money): String = f.amount ?: if (due.isPositive) IndianFormat.rupees(due, symbol = false) else ""

    fun save(sure: Boolean = false) = viewModelScope.launch { storing.once("pay") {
        val s = state.first { it.loaded }; val f = _form.value; if (f.savedId > 0) return@launch
        val w = s.worker(workerId) ?: return@launch; val a = account(s, f) ?: return@launch _form.update { it.copy(error = R.string.pay_error_work) }
        val due = due(s, f); val amount = Money.parse(amountText(f, due)); if (amount == null || !amount.isPositive) return@launch _form.update { it.copy(error = R.string.pay_error_amount) }
        // Where a price was agreed no daily wage is owed, so nothing can be paid ahead of it: it is a payment for that work, to this person.
        val (now, ahead) = if (a.pricing.isWage) WorkforceMath.split(amount, due) else amount to Money.ZERO
        val p = PaymentEntity(projectId = s.projectId, workAccountId = a.id, workerId = w.id, type = PaymentType.PAYMENT, amountPaise = amount.paise, epochDay = f.date.toEpochDay(), mode = f.mode, payeeName = w.name, notes = f.note.trim(), verification = VerificationStatus.VERIFIED, createdAt = 0, updatedAt = 0)
        if (!sure) {
            val questions = buildList {
                val similar = ledger.similarPayments(p).map { it.epochDay to (ledger.personOf(it) != null) }; (similar.firstOrNull { it.second } ?: similar.firstOrNull())?.let { (day, named) -> add(PayQuestion.Similar(day, named)) }
                if (ahead.isPositive) add(PayQuestion.Ahead(ahead))
                // The account may already be paid by money that names nobody. What is paid ahead to this worker is said above.
                val over = (amount - (s.summary(a.id)?.balance ?: Money.ZERO)).coerceAtLeastZero(); if (over > ahead) add(PayQuestion.Account(a.label(), over))
            }
            if (questions.isNotEmpty()) return@launch _form.update { it.copy(questions = questions) }
        }
        _form.update { it.copy(saving = true, questions = emptyList(), error = null) }
        val r = when { ahead.isZero -> ledger.savePayment(p, operationId = kept.operationId, asked = sure); now.isZero -> ledger.savePayment(p.copy(type = PaymentType.ADVANCE), operationId = kept.operationId, asked = sure)
            else -> ledger.savePaymentWithAdvance(p.copy(amountPaise = now.paise), p.copy(type = PaymentType.ADVANCE, amountPaise = ahead.paise), kept.operationId) }
        if (r is Outcome.Success) done(r.value, amount, (due - now).coerceAtLeastZero()) else _form.update { it.copy(saving = false, error = R.string.pay_error_amount) }
    } }
}

/** 294 — Pay one labourer or mistri: amount (what remains is filled in), day, method; says before saving what will remain. */
@Composable
fun PayWorkerScreen(nav: NavController, vm: PayWorkerViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle(); val f by vm.form.collectAsStateWithLifecycle(); val c = BlTheme.colors; val w = s.worker(vm.workerId); val name = w?.name.orEmpty()
    val account = vm.account(s, f); val due = vm.due(s, f)
    BlScreen(stringResource(R.string.pay_title, name.ifEmpty { "…" }), loading = !s.loaded, subtitle = w?.let { listOfNotNull(it.kind.label, s.rateOn(it.id)?.let { r -> rate(it, r) }).joinToString(" · ") }, onBack = { nav.popBackStack() },
        bottomBar = if (w == null || f.savedId > 0) null else ({ BlButton(stringResource(R.string.pay_save), Modifier.fillMaxWidth(), enabled = !f.saving) { vm.save() } })) {
        if (w == null) { if (s.loaded) BlEmptyState("person_off", stringResource(R.string.wage_gone), stringResource(R.string.wage_gone_body)); return@BlScreen }
        if (f.savedId > 0) {
            BlEmptyState("check_circle", stringResource(R.string.pay_done, f.saved.inr(), name), if (f.left.isPositive) stringResource(R.string.pay_done_left, f.left.inr()) else stringResource(R.string.pay_done_none))
            BlButton(stringResource(R.string.pay_done_button), Modifier.fillMaxWidth()) { nav.popBackStack() }
            BlButton(stringResource(R.string.pay_done_receipt), Modifier.fillMaxWidth(), style = BlButtonStyle.SECONDARY, icon = "receipt_long") { nav.navigateReplacing(S075PaymentDetail(f.savedId)) }
            return@BlScreen
        }
        val text = vm.amountText(f, due); val amount = Money.parse(text)?.takeIf { it.isPositive } ?: Money.ZERO; val (now, ahead) = WorkforceMath.split(amount, due); val wages = s.wages(vm.workerId)
        val works = (s.accountsOf(vm.workerId, account) + s.accounts.filter { it.pricing.isWage && it.archivedAt == null }).distinctBy { it.id }
        val lineFor: @Composable (WorkAccountEntity) -> String = { a -> val d = wages.accounts.firstOrNull { it.accountId == a.id }?.due ?: Money.ZERO; if (d.isPositive) stringResource(R.string.pay_work_due, a.label(), d.inr()) else a.label() }
        val labels = works.associate { it.id to lineFor(it) }
        if (account?.pricing?.isWage == true) NotCounted(s, nav, account, w)
        if (works.size > 1) BlDropdown(works, account, { labels[it.id].orEmpty() }, { a -> vm.edit { it.copy(account = a.id, amount = null) } }, fieldLabel = stringResource(R.string.pay_work))
        BlTextField(text, { v -> vm.edit { it.copy(amount = v) } }, label = stringResource(R.string.pay_amount), required = true, placeholder = "0", style = FieldStyle.DISPLAY, keyboardType = KeyboardType.Decimal, error = f.error?.let { stringResource(it) })
        if (due.isPositive && amount != due) BlButton(stringResource(R.string.pay_all, due.inr()), Modifier.fillMaxWidth(), style = BlButtonStyle.SECONDARY) { vm.edit { it.copy(amount = null) } }
        BlDateField(f.date, { d -> vm.edit { it.copy(date = d) } }, label = stringResource(R.string.pay_day), maxDate = vm.today)
        Column(verticalArrangement = Arrangement.spacedBy(BlSpace.xs)) {
            BlFieldLabel(stringResource(R.string.pay_how))
            BlSegmented(listOf(PaymentMode.CASH to "Cash", PaymentMode.UPI to "UPI", PaymentMode.BANK_TRANSFER to "Bank", PaymentMode.CHEQUE to "Cheque"), f.mode, { v -> vm.edit { it.copy(mode = v) } }, height = 48.dp)
        }
        BlTextField(f.note, { v -> vm.edit { it.copy(note = v) } }, label = stringResource(R.string.pay_note), placeholder = stringResource(R.string.pay_note_hint))
        if (account != null && !account.pricing.isWage) BlInfoNote(stringResource(R.string.wage_agreed, account.label()), icon = "info") else BlCard(Modifier.fillMaxWidth(), verticalSpacing = BlSpace.xs) {
            val before = wages.accounts.firstOrNull { it.accountId == account?.id }?.paidOver ?: Money.ZERO; if (before.isPositive) BlKeyValue(stringResource(R.string.pay_ahead_already), before.inr(), valueColor = c.warning)
            BlKeyValue(stringResource(R.string.pay_before), due.inr()); BlKeyValue(stringResource(R.string.pay_after), (due - now).inr(), emphasis = true)
            if (ahead.isPositive) { BlKeyValue(stringResource(R.string.pay_advance), ahead.inr(), valueColor = c.warning); BlText(stringResource(R.string.pay_advance_hint), BlTheme.type.bodySm, color = c.onSurfaceSecondary) }
        }
    }
    if (f.questions.isNotEmpty()) { val amount = Money.parse(vm.amountText(f, due))?.inr().orEmpty()
        val lines = f.questions.map { q -> when (q) { is PayQuestion.Similar -> if (q.named) stringResource(R.string.pay_ask_similar, amount, name, IndianFormat.date(q.day)) else stringResource(R.string.pay_ask_unnamed, amount, IndianFormat.date(q.day)); is PayQuestion.Ahead -> stringResource(R.string.pay_ask_ahead, q.amount.inr()); is PayQuestion.Account -> stringResource(R.string.pay_ask_account, q.label, q.over.inr()) } }
        BlConfirmDialog(stringResource(R.string.pay_ask), lines.joinToString("\n\n"), stringResource(R.string.pay_ask_yes), onConfirm = { vm.save(sure = true) }, onDismiss = vm::dismiss, icon = "warning", destructive = false) }
}

// ---------------------------------------------------------------- 295 Everybody

/** 295 — Pay day: every labourer and mistri with days, wages, payments and what remains, whoever gets most first. */
@Composable
fun WagesToPayScreen(nav: NavController, vm: WorkforceViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle(); val c = BlTheme.colors; var only by rememberSaveable { mutableStateOf("") }
    val rows = remember(s) { s.workers.map { it to s.wages(it.id) }.filter { (w, p) -> w.isActive || p.due.isPositive || p.paidOver.isPositive }.sortedWith(compareByDescending<Pair<WorkerEntity, WorkerPosition>> { it.second.due.paise }.thenBy { it.first.name }) }
    val kinds = rows.map { it.first.kind }.distinct().sortedWith(WorkerKind.ORDER); val kind = kinds.firstOrNull { it.key == only }
    val shown = rows.filter { kind == null || it.first.kind == kind }; val total = shown.sumOfMoney { it.second.due }; val ahead = shown.sumOfMoney { it.second.paidOver }
    BlListScreen(stringResource(R.string.wages_title), loading = !s.loaded, outline = BlOutline.PAGE, subtitle = s.project?.name, onBack = { nav.popBackStack() }, actions = { if (rows.isNotEmpty()) BlIconButton("picture_as_pdf", stringResource(R.string.wage_pdf)) { nav.navigate(S300PaymentPdf()) } }, header = if (rows.isEmpty()) null else ({
        Column(Modifier.padding(horizontal = BlSpace.page)) { HeroCard(stringResource(R.string.wages_total), total.inr(), caption = stringResource(R.string.wages_people, shown.count { it.second.due.isPositive }, shown.size)) { if (ahead.isPositive) BlText(stringResource(R.string.wages_ahead, ahead.inr()), BlTheme.type.bodySm, color = c.warning) } }
        if (kinds.size > 1) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = BlSpace.page), horizontalArrangement = Arrangement.spacedBy(BlSpace.xs)) {
            BlChip(stringResource(R.string.wages_all, rows.size), kind == null) { only = "" }; kinds.forEach { k -> BlChip(stringResource(R.string.wages_role, k.label, rows.count { it.first.kind == k }), kind == k) { only = if (kind == k) "" else k.key } } }
    })) {
        if (s.loaded && rows.isEmpty()) item { BlEmptyState("groups", stringResource(R.string.wages_empty), stringResource(R.string.wages_empty_body), primaryAction = stringResource(R.string.wages_add), onPrimary = { nav.navigate(S042AddWorker()) }) }
        if (s.openPayments.isNotEmpty()) item(key = "open") { NotCounted(s, nav) }
        items(shown, key = { it.first.id }) { (w, p) ->
            BlCard(Modifier.fillMaxWidth(), onClick = { nav.navigate(S293WorkerAccount(w.id)) }, padding = PaddingValues(BlSpace.md)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        BlText(w.name, BlTheme.type.titleMd)
                        BlText(stringResource(R.string.wages_line, listOfNotNull(w.kind.label, s.rateOn(w.id)?.let { r -> rate(w, r) }).joinToString(" · "), IndianFormat.quantity(p.days), p.earned.inr(), (p.paid - p.unlinkedPaid).inr()), BlTheme.type.bodySm, color = c.onSurfaceSecondary)
                        BlText(wagesText(p), BlTheme.type.titleSm, color = if (p.due.isPositive) c.onSurface else if (p.paidOver.isPositive) c.warning else c.success)
                        if (p.due.isPositive && p.paidOver.isPositive) BlText(stringResource(R.string.wage_line_ahead, p.paidOver.inr()), BlTheme.type.bodySm, color = c.warning)
                        s.notCounted(w.id).let { if (it.isPositive) BlText(stringResource(R.string.wage_not_counted, it.inr()), BlTheme.type.bodySm, color = c.warning) }
                    }
                    val pay = stringResource(R.string.pay_title, w.name)
                    if (p.due.isPositive) BlButton(stringResource(R.string.wage_pay), Modifier.semantics { contentDescription = pay }, icon = "payments") { nav.navigate(S294PayWorker(w.id)) }
                }
            }
        }
    }
}

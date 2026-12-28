package com.buildledger.feature.dashboard

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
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
import com.buildledger.core.data.repo.FinanceRepository
import com.buildledger.core.data.repo.LedgerRepository
import com.buildledger.core.data.repo.ProjectRepository
import com.buildledger.core.database.entity.ExpenseEntity
import com.buildledger.core.database.entity.PaymentEntity
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BlMessages
import com.buildledger.core.designsystem.component.BlButton
import com.buildledger.core.designsystem.component.BlButtonStyle
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlConfirmDialog
import com.buildledger.core.designsystem.component.BlDateField
import com.buildledger.core.designsystem.component.BlEmptyState
import com.buildledger.core.designsystem.component.BlIcon
import com.buildledger.core.designsystem.component.BlLoading
import com.buildledger.core.designsystem.component.BlOutline
import com.buildledger.core.designsystem.component.BlScreen
import com.buildledger.core.designsystem.component.BlSkeleton
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.designsystem.component.BlTextField
import com.buildledger.core.model.ExpenseCategory
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import com.buildledger.core.model.PaymentMode
import com.buildledger.core.model.PaymentType
import com.buildledger.core.navigation.S029CreateWorkAccount
import com.buildledger.core.navigation.S075PaymentDetail
import com.buildledger.core.navigation.S094ExpenseDetail
import com.buildledger.core.navigation.S269GuidedEntry
import com.buildledger.core.navigation.S295WagesToPay
import com.buildledger.core.navigation.navigateReplacing
import com.buildledger.core.ui.KeptForm
import com.buildledger.core.ui.inr
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

enum class GuideStep { WORK, WHAT, KIND, AMOUNT, HOW, WHEN, CHECK, SAVED }
enum class GuideQuestion { SIMILAR, TOO_MUCH }

data class GuidedState(
    val step: GuideStep, val accountId: Long = 0, val what: String = "", val category: ExpenseCategory? = null, val amount: String = "", val mode: PaymentMode? = null, val date: LocalDate? = null,
    /** Reached by tapping a line of the summary: goes straight back there. */
    val correcting: Boolean = false, val error: Int? = null, val question: GuideQuestion? = null, val over: Money = Money.ZERO, val saving: Boolean = false, val savedId: Long = 0,
)

data class WorkChoice(val id: Long, val name: String, val due: Money)
data class GuidedData(val loaded: Boolean = false, val projectId: Long = 0, val works: List<WorkChoice> = emptyList())

/** Questions one by one, then the very same saving, checks and warnings as in the ordinary forms. */
@HiltViewModel
class GuidedViewModel @Inject constructor(handle: SavedStateHandle, projects: ProjectRepository, finance: FinanceRepository, private val ledger: LedgerRepository, time: TimeSource) : ViewModel() {
    val payment = runCatching { handle.toRoute<S269GuidedEntry>().kind }.getOrDefault("payment") != "expense"
    val today: LocalDate = time.today()
    val steps = if (payment) listOf(GuideStep.WORK, GuideStep.AMOUNT, GuideStep.HOW, GuideStep.WHEN, GuideStep.CHECK) else listOf(GuideStep.WHAT, GuideStep.KIND, GuideStep.AMOUNT, GuideStep.HOW, GuideStep.WHEN, GuideStep.CHECK)
    /** One per entry: tapping twice records once. */
    private val kept = KeptForm(handle); private val operationId = kept.operationId
    private val _s = MutableStateFlow(GuidedState(steps.first()).let { f -> kept.entries?.let { e -> f.copy(step = e.choice("step", f.step), accountId = e.id("account") ?: 0, what = e.text("what", ""), category = e["category"]?.let { n -> ExpenseCategory.entries.firstOrNull { it.name == n } }, amount = e.text("amount", ""),
        mode = e["mode"]?.let { n -> PaymentMode.entries.firstOrNull { it.name == n } }, date = e.date("date"), correcting = e.yes("correcting", false), savedId = e.id("saved") ?: 0) } ?: f }); val state = _s.asStateFlow()
    init { viewModelScope.launch { kept.recorded(ledger::recorded)?.let { id -> _s.update { it.copy(step = GuideStep.SAVED, savedId = id) } } } }
    init { kept.keep(viewModelScope, _s) { mapOf("step" to it.step.name, "account" to it.accountId, "what" to it.what, "category" to it.category?.name, "amount" to it.amount, "mode" to it.mode?.name, "date" to it.date, "correcting" to it.correcting, "saved" to it.savedId) } }
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 2)
    @OptIn(ExperimentalCoroutinesApi::class)
    val data = projects.observeActiveProject().flatMapLatest { p ->
        if (p == null) flowOf(GuidedData(true)) else finance.observeFinance(p.id).map { f -> GuidedData(true, p.id, f.activeWorkAccounts.map { (a, s) -> WorkChoice(a.id, a.name, s.outstanding) }) }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, GuidedData())

    private fun forward(change: (GuidedState) -> GuidedState) = _s.update { s -> change(s).let { it.copy(step = if (s.correcting) GuideStep.CHECK else steps[steps.indexOf(s.step) + 1], correcting = false, error = null) } }
    /** False = leave the screen. */
    fun back(): Boolean { val s = _s.value; if (s.step == GuideStep.SAVED || s.step == steps.first() && !s.correcting) return false; _s.update { it.copy(step = if (it.correcting) GuideStep.CHECK else steps[steps.indexOf(it.step) - 1], correcting = false, error = null) }; return true }
    fun correct(step: GuideStep) = _s.update { it.copy(step = step, correcting = true) }
    fun work(id: Long) = forward { it.copy(accountId = id) }
    fun typeWhat(v: String) = _s.update { it.copy(what = v, error = null) }
    fun what() { if (_s.value.what.isBlank()) _s.update { it.copy(error = R.string.guide_error_what) } else forward { it } }
    fun kind(c: ExpenseCategory) = forward { it.copy(category = c) }
    fun typeAmount(v: String) = _s.update { it.copy(amount = v, error = null) }
    fun amount() { if (Money.parse(_s.value.amount)?.isPositive != true) _s.update { it.copy(error = R.string.guide_error_amount) } else forward { it } }
    fun all(due: Money) = forward { it.copy(amount = IndianFormat.rupees(due, symbol = false)) }
    fun how(m: PaymentMode) = forward { it.copy(mode = m) }
    fun day(d: LocalDate) { if (d > today) _s.update { it.copy(error = R.string.guide_error_day) } else forward { it.copy(date = d) } }
    fun dismiss() = _s.update { it.copy(question = null) }

    fun save(confirmed: GuideQuestion? = null) = viewModelScope.launch {
        val s = _s.value; if (s.saving || s.savedId > 0) return@launch
        _s.update { it.copy(saving = true, question = null) }
        val d = data.first { it.loaded }; val amount = Money.parse(s.amount)!!; val day = s.date!!.toEpochDay()
        suspend fun stop(q: GuideQuestion, over: Money = Money.ZERO) = _s.update { it.copy(saving = false, question = q, over = over) }
        val r = if (payment) {
            val p = PaymentEntity(projectId = d.projectId, workAccountId = s.accountId, type = PaymentType.PAYMENT, amountPaise = amount.paise, epochDay = day, mode = s.mode!!, payeeName = "", createdAt = 0, updatedAt = 0)
            if (confirmed == null && ledger.similarPayments(p).isNotEmpty()) { stop(GuideQuestion.SIMILAR); return@launch }
            val due = d.works.firstOrNull { it.id == s.accountId }?.due ?: Money.ZERO
            if (confirmed != GuideQuestion.TOO_MUCH && amount > due) { stop(GuideQuestion.TOO_MUCH, amount - due); return@launch }
            ledger.savePayment(p, operationId = operationId, asked = confirmed != null)
        } else {
            val e = ExpenseEntity(projectId = d.projectId, category = s.category!!, title = s.what.trim(), amountPaise = amount.paise, paidPaise = amount.paise, mode = s.mode!!, epochDay = day, createdAt = 0, updatedAt = 0)
            if (confirmed == null && ledger.isDuplicateExpense(e)) { stop(GuideQuestion.SIMILAR); return@launch }
            ledger.saveExpense(e, operationId)
        }
        when (r) {
            is Outcome.Success -> _s.update { it.copy(saving = false, step = GuideStep.SAVED, savedId = r.value) }
            is Outcome.Invalid -> { messages.tryEmit(r.errors.values.joinToString("\n")); _s.update { it.copy(saving = false) } }
            is Outcome.Failure -> { messages.tryEmit(r.message); _s.update { it.copy(saving = false) } }
        }
    }
}

/** 269 — Simple Mode: a payment or a purchase, one question at a time. */
@Composable
fun GuidedEntryScreen(nav: NavController, kind: String, vm: GuidedViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle(); val d by vm.data.collectAsStateWithLifecycle(); val c = BlTheme.colors
    val snack = remember { SnackbarHostState() }; BlMessages(vm.messages, snack)
    val leave = { nav.popBackStack(); Unit }; BackHandler { if (!vm.back()) leave() }
    val chosen = d.works.firstOrNull { it.id == s.accountId }
    val number = vm.steps.indexOf(s.step) + 1
    BlScreen(stringResource(if (vm.payment) R.string.guide_pay_title else R.string.guide_buy_title), subtitle = if (number > 0) stringResource(R.string.guide_step, number, vm.steps.size) else null, onBack = { if (!vm.back()) leave() }, snackbar = snack,
        bottomBar = when (s.step) {
            GuideStep.WHAT -> { { Big(R.string.guide_next) { vm.what() } } }
            GuideStep.AMOUNT -> { { Big(R.string.guide_next) { vm.amount() } } }
            GuideStep.CHECK -> { { BlButton(stringResource(R.string.guide_save), Modifier.weight(1f), icon = "check", height = 60.dp, enabled = !s.saving) { vm.save() } } }
            else -> null
        }) {
        if (!d.loaded) { BlSkeleton(BlOutline.LIST); return@BlScreen }; if (s.saving) { BlLoading(""); return@BlScreen }
        @Composable fun question(id: Int) = BlText(stringResource(id), BlTheme.type.headlineLg, Modifier.semantics { heading(); liveRegion = LiveRegionMode.Polite })
        when (s.step) {
            GuideStep.WORK -> {
                question(R.string.guide_who)
                if (vm.payment) BigAction("groups", stringResource(R.string.guide_worker), stringResource(R.string.guide_worker_hint)) { nav.navigateReplacing(S295WagesToPay) }
                if (d.works.isEmpty()) { BlEmptyState("construction", stringResource(R.string.guide_no_work), stringResource(R.string.guide_no_work_body)); BlButton(stringResource(R.string.guide_add_work), Modifier.fillMaxWidth(), icon = "add", height = 60.dp) { nav.navigate(S029CreateWorkAccount()) } }
                d.works.forEach { w -> BigAction("construction", w.name, if (w.due.isPositive) stringResource(R.string.guide_due, w.due.inr()) else stringResource(R.string.guide_nothing_due)) { vm.work(w.id) } }
            }
            GuideStep.WHAT -> { question(R.string.guide_what); BlTextField(s.what, vm::typeWhat, label = stringResource(R.string.guide_what_label), error = s.error?.let { stringResource(it) }) }
            GuideStep.KIND -> { question(R.string.guide_kind); ExpenseCategory.entries.forEach { k -> BigAction(k.icon, k.label, null) { vm.kind(k) } } }
            GuideStep.AMOUNT -> {
                question(R.string.guide_how_much)
                BlTextField(s.amount, vm::typeAmount, label = stringResource(R.string.guide_amount), keyboardType = KeyboardType.Decimal, error = s.error?.let { stringResource(it) })
                if (vm.payment && chosen?.due?.isPositive == true) BlButton(stringResource(R.string.guide_all_due, chosen.due.inr()), Modifier.fillMaxWidth(), style = BlButtonStyle.SECONDARY, height = 60.dp) { vm.all(chosen.due) }
            }
            GuideStep.HOW -> { question(R.string.guide_how); PaymentMode.entries.forEach { m -> BigAction(when (m) { PaymentMode.CASH -> "payments"; PaymentMode.UPI -> "qr_code_scanner"; PaymentMode.BANK_TRANSFER -> "account_balance"; PaymentMode.CHEQUE -> "receipt_long"; PaymentMode.OTHER -> "more_horiz" }, m.label, null) { vm.how(m) } } }
            GuideStep.WHEN -> {
                question(R.string.guide_when); BigAction("calendar_month", stringResource(R.string.guide_today), IndianFormat.date(vm.today)) { vm.day(vm.today) }
                BigAction("calendar_month", stringResource(R.string.guide_yesterday), IndianFormat.date(vm.today.minusDays(1))) { vm.day(vm.today.minusDays(1)) }
                BlDateField(s.date, vm::day, label = stringResource(R.string.guide_other_day), maxDate = vm.today, error = s.error?.let { stringResource(it) })
            }
            GuideStep.CHECK -> {
                question(R.string.guide_check)
                Line(R.string.guide_line_for, if (vm.payment) chosen?.name.orEmpty() else "${s.what.trim()} · ${s.category?.label}") { vm.correct(vm.steps.first()) }
                Line(R.string.guide_line_amount, Money.parse(s.amount)?.inr().orEmpty(), figure = true) { vm.correct(GuideStep.AMOUNT) }
                Line(R.string.guide_line_how, s.mode?.label.orEmpty()) { vm.correct(GuideStep.HOW) }
                Line(R.string.guide_line_when, s.date?.let(IndianFormat::date).orEmpty()) { vm.correct(GuideStep.WHEN) }
                BlText(stringResource(R.string.guide_change), BlTheme.type.bodyMd, color = c.onSurfaceSecondary)
            }
            GuideStep.SAVED -> {
                BlEmptyState("check_circle", stringResource(R.string.guide_saved), stringResource(R.string.guide_saved_body, Money.parse(s.amount)?.inr().orEmpty(), if (vm.payment) chosen?.name.orEmpty() else s.what.trim()))
                BlButton(stringResource(R.string.guide_done), Modifier.fillMaxWidth(), height = 60.dp) { leave() }
                BlButton(stringResource(R.string.guide_another), Modifier.fillMaxWidth(), style = BlButtonStyle.SECONDARY, height = 60.dp) { nav.navigateReplacing(S269GuidedEntry(kind)) }
                BlButton(stringResource(R.string.guide_photo), Modifier.fillMaxWidth(), style = BlButtonStyle.SECONDARY, icon = "photo_camera", height = 60.dp) { nav.navigateReplacing(if (vm.payment) S075PaymentDetail(s.savedId) else S094ExpenseDetail(s.savedId)) }
            }
        }
    }
    s.question?.let { q ->
        val amount = Money.parse(s.amount)?.inr().orEmpty()
        BlConfirmDialog(stringResource(if (q == GuideQuestion.SIMILAR) R.string.guide_similar else R.string.guide_over), if (q == GuideQuestion.SIMILAR) stringResource(R.string.guide_similar_body, amount) else stringResource(R.string.guide_over_body, s.over.inr()),
            stringResource(R.string.guide_save_anyway), onConfirm = { vm.save(q) }, onDismiss = vm::dismiss, icon = "warning")
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.Big(text: Int, onClick: () -> Unit) = BlButton(stringResource(text), Modifier.weight(1f), height = 60.dp, onClick = onClick)

@Composable
private fun Line(label: Int, value: String, figure: Boolean = false, change: () -> Unit) = BlCard(Modifier.fillMaxWidth(), onClick = change) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { BlText(stringResource(label), BlTheme.type.bodyMd, color = BlTheme.colors.onSurfaceSecondary); BlText(value, if (figure) BlTheme.type.displayMdMobile else BlTheme.type.headlineSm) }
        BlIcon("edit", size = 20.dp, tint = BlTheme.colors.onSurfaceSecondary)
    }
}

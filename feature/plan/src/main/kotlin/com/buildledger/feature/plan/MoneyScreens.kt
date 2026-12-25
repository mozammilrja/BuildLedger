package com.buildledger.feature.plan

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import com.buildledger.core.common.Outcome
import com.buildledger.core.data.repo.Funding
import com.buildledger.core.data.repo.PlanSnapshot
import com.buildledger.core.data.sync.newOperationId
import com.buildledger.core.database.entity.FundingReceiptEntity
import com.buildledger.core.database.entity.FundingSourceEntity
import com.buildledger.core.database.entity.LoanEntity
import com.buildledger.core.database.entity.LoanPaymentEntity
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BadgeTone
import com.buildledger.core.designsystem.component.BlAlertBanner
import com.buildledger.core.designsystem.component.BlButton
import com.buildledger.core.designsystem.component.BlButtonStyle
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlCards
import com.buildledger.core.designsystem.component.BlTwoPane
import com.buildledger.core.designsystem.component.BlConfirmDialog
import com.buildledger.core.designsystem.component.BlDateField
import com.buildledger.core.designsystem.component.BlDropdown
import com.buildledger.core.designsystem.component.BlEmptyState
import com.buildledger.core.designsystem.component.BlIconButton
import com.buildledger.core.designsystem.component.BlInfoNote
import com.buildledger.core.designsystem.component.BlKeyValue
import com.buildledger.core.designsystem.component.BlOverline
import com.buildledger.core.designsystem.component.BlProgressBar
import com.buildledger.core.designsystem.component.BlScreen
import com.buildledger.core.designsystem.component.BlSegmented
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.designsystem.component.BlTextField
import com.buildledger.core.finance.plan.AlertLevel
import com.buildledger.core.finance.plan.Emi
import com.buildledger.core.finance.plan.LoanPaymentKind
import com.buildledger.core.finance.plan.StageState
import com.buildledger.core.model.FundingKind
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import com.buildledger.core.navigation.S087BudgetVsActualComparison
import com.buildledger.core.navigation.S275BudgetForecast
import com.buildledger.core.navigation.S277FundingSource
import com.buildledger.core.ui.inr
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val MONTH = DateTimeFormatter.ofPattern("MM/yyyy")
private fun fold(l: Collection<Money>) = l.fold(Money.ZERO) { a, m -> a + m }
private fun plain(paise: Long) = if (paise > 0) IndianFormat.rupees(Money(paise), symbol = false) else ""


/** Warnings when a budget is nearly or fully used; also shown on the overview. */
@Composable
internal fun BudgetNotice(p: PlanSnapshot, vm: PlanViewModel, nav: NavController?) {
    val b = p.budget; if (!b.overall.isPositive) return
    if (b.overLimit.isPositive) BlAlertBanner(stringResource(R.string.plan_budget), stringResource(R.string.budget_over_all, b.overLimit.inr()), tone = BadgeTone.ERROR, icon = "error", onClick = nav?.let { { it.navigate(S275BudgetForecast) } })
    else if (b.overBudget.isPositive) BlAlertBanner(stringResource(R.string.plan_budget), stringResource(R.string.budget_over, b.overBudget.inr()), onClick = nav?.let { { it.navigate(S275BudgetForecast) } })
}

/** 275 — Budget, reserve, forecast and where it goes over. */
@Composable
fun BudgetForecastScreen(nav: NavController, vm: PlanViewModel = hiltViewModel()) = PlanScreen(stringResource(R.string.plan_budget), nav, vm, wide = true) { p ->
    val b = p.budget; val c = BlTheme.colors; var editing by rememberSaveable { mutableStateOf(false) }; var budget by rememberSaveable(b.overall.paise) { mutableStateOf(plain(b.overall.paise)) }; var reserve by rememberSaveable(b.contingencyBasisPoints) { mutableStateOf(if (b.contingencyBasisPoints > 0) percentText(b.contingencyBasisPoints) else "") }; var e by remember { mutableStateOf(emptyMap<String, String>()) }
    BlTwoPane({
    BudgetNotice(p, vm, null)
    if (editing || !b.overall.isPositive) BlCard(Modifier.fillMaxWidth()) {
        BlTextField(budget, { budget = it }, label = stringResource(R.string.budget_overall), keyboardType = KeyboardType.Decimal, error = e["budget"]); BlTextField(reserve, { reserve = it }, label = stringResource(R.string.budget_reserve), keyboardType = KeyboardType.Decimal, error = e["contingency"])
        BlText(stringResource(R.string.budget_reserve_hint), BlTheme.type.bodySm, color = c.onSurfaceSecondary)
        BlButton(stringResource(R.string.save), Modifier.fillMaxWidth()) { val m = money(budget); val r = basisPoints(reserve)
            e = buildMap { if (m == null) put("budget", vm.text(R.string.emi_error)); if (r == null) put("contingency", vm.text(R.string.budget_reserve_hint)) }; if (e.isEmpty()) vm.save({ e = it }, { editing = false }) { vm.repo.setBudget(p.projectId, m!!, r!!) } }
    } else BlCard(Modifier.fillMaxWidth()) {
        BlKeyValue(stringResource(R.string.budget_label), b.overall.inr()); BlKeyValue(stringResource(R.string.budget_with_reserve), b.limit.inr()); BlKeyValue(stringResource(R.string.budget_recorded), b.recorded.inr()); if (b.stageBudgets.isPositive) BlKeyValue(stringResource(R.string.budget_forecast), b.forecast.inr(), emphasis = true, valueColor = if (b.overBudget.isPositive) c.error else c.success)
        BlProgressBar((b.recorded.paise.toFloat() / b.overall.paise).coerceIn(0f, 1f), color = if (b.recorded > b.overall) c.error else c.primary)
        // Without budgets for the stages there is nothing to foresee yet: say so instead of showing today's cost as a forecast.
        BlText(if (!b.stageBudgets.isPositive) stringResource(R.string.budget_no_forecast) else if (b.overBudget.isPositive) stringResource(R.string.budget_forecast_hint) else stringResource(R.string.budget_ok) + ". " + stringResource(R.string.budget_forecast_hint), BlTheme.type.bodySm, color = c.onSurfaceSecondary)
        BlButton(stringResource(R.string.budget_change), Modifier.fillMaxWidth(), style = BlButtonStyle.SECONDARY) { editing = true }
    }
    b.alerts(p.categoryUse).forEach { a -> val label = a.label.ifEmpty { stringResource(R.string.budget_house) }
        BlAlertBanner(if (a.level == AlertLevel.OVER) stringResource(R.string.budget_alert_over, label, a.over.inr()) else stringResource(R.string.budget_alert_near, label, a.usedPercent), "", tone = if (a.level == AlertLevel.OVER) BadgeTone.ERROR else BadgeTone.WARNING) }
    }, {
    val stages = b.stages.filter { it.stage.state != StageState.SKIPPED && (it.stage.budget.isPositive || it.cost.isPositive) }
    if (stages.isNotEmpty()) BlOverline(stringResource(R.string.budget_by_stage))
    stages.forEach { s -> Line(s.stage.name, s.cost, s.stage.budget) }
    if (b.unassigned.isPositive && stages.isNotEmpty()) Line(stringResource(R.string.budget_unassigned), b.unassigned, Money.ZERO)
    if (b.stageBudgets.isPositive && b.overall.isPositive) BlText(if (b.notDivided.isNegative) stringResource(R.string.budget_divided_too_much, (-b.notDivided).inr()) else stringResource(R.string.budget_not_divided, b.notDivided.inr()), BlTheme.type.bodyMd, color = if (b.notDivided.isNegative) c.error else c.onSurfaceSecondary)
    BlOverline(stringResource(R.string.budget_by_category)); p.categoryUse.forEach { (name, used, planned) -> Line(name, used, planned) }
    BlButton(stringResource(R.string.budget_category_change), Modifier.fillMaxWidth(), style = BlButtonStyle.SECONDARY) { nav.navigate(S087BudgetVsActualComparison) }
    })
}

@Composable
private fun Line(name: String, used: Money, budget: Money) = BlCard(Modifier.fillMaxWidth()) {
    val c = BlTheme.colors; val over = budget.isPositive && used > budget
    BlText(name, BlTheme.type.titleMd); BlText(if (budget.isPositive) stringResource(R.string.budget_line, used.inr(), budget.inr()) else used.inr(), BlTheme.type.monoMd, color = if (over) c.error else c.onSurfaceSecondary)
    if (budget.isPositive) BlProgressBar((used.paise.toFloat() / budget.paise).coerceIn(0f, 1f), color = if (over) c.error else c.primary)
}

/** 276 — Where the money comes from and what is left of it. */
@Composable
fun FundingScreen(nav: NavController, vm: PlanViewModel = hiltViewModel()) = PlanScreen(stringResource(R.string.plan_funding), nav, vm) { p ->
    var adding by rememberSaveable { mutableStateOf(false) }
    if (p.funding.isEmpty() && !adding) BlEmptyState("account_balance", stringResource(R.string.funding_empty), stringResource(R.string.funding_empty_body))
    if (p.funding.isNotEmpty()) BlCard(Modifier.fillMaxWidth()) {
        BlKeyValue(stringResource(R.string.funding_received), p.received.inr()); BlKeyValue(stringResource(R.string.funding_paid_building), p.finance.summary.totalPaid.inr()); if (p.paidToBank.isPositive) BlKeyValue(stringResource(R.string.funding_paid_bank), p.paidToBank.inr())
        BlKeyValue(stringResource(R.string.funding_left), p.available.inr(), emphasis = true, valueColor = if (p.available.isNegative) BlTheme.colors.error else BlTheme.colors.onSurface); BlText(stringResource(R.string.funding_left_hint), BlTheme.type.bodySm, color = BlTheme.colors.onSurfaceSecondary)
    }
    p.funding.forEach { f -> BlCard(Modifier.fillMaxWidth(), onClick = { nav.navigate(S277FundingSource(f.source.id)) }) {
        BlText(f.source.name, BlTheme.type.titleMd); BlText(f.source.kind.label, BlTheme.type.bodySm, color = BlTheme.colors.onSurfaceSecondary); BlText(stringResource(R.string.funding_line, f.received.inr(), Money(f.source.plannedPaise).inr()), BlTheme.type.monoMd)
        f.account?.let { a -> BlText(stringResource(R.string.loan_owed) + " " + a.owed.inr(), BlTheme.type.bodyMd) } } }
    if (adding) SourceForm(p.projectId, null, vm) { adding = false } else BlButton(stringResource(R.string.funding_add), Modifier.fillMaxWidth(), icon = "add") { adding = true }
}

@Composable
private fun SourceForm(projectId: Long, f: Funding?, vm: PlanViewModel, done: () -> Unit) {
    val s = f?.source; val l = f?.loan
    var kind by rememberSaveable { mutableStateOf(s?.kind ?: FundingKind.SAVINGS) }; var name by rememberSaveable { mutableStateOf(s?.name.orEmpty()) }; var planned by rememberSaveable { mutableStateOf(plain(s?.plannedPaise ?: 0)) }; var expected by rememberSaveable { mutableStateOf(s?.expectedEpochDay) }
    var rate by rememberSaveable { mutableStateOf(l?.let { percentText(it.annualRateBp) }.orEmpty()) }; var months by rememberSaveable { mutableStateOf(l?.months?.toString().orEmpty()) }; var first by rememberSaveable { mutableStateOf(l?.firstEmiEpochDay ?: vm.today.plusMonths(1).toEpochDay()) }; var emi by rememberSaveable { mutableStateOf(plain(l?.emiPaise ?: 0)) }; var e by remember { mutableStateOf(emptyMap<String, String>()) }
    val loan = kind == FundingKind.LOAN
    BlCard(Modifier.fillMaxWidth()) {
        // A loan stays a loan: its payments hang on it.
        if (l == null) BlDropdown(FundingKind.entries, kind, { it.label }, { kind = it }, fieldLabel = stringResource(R.string.funding_kind))
        BlTextField(name, { name = it }, label = stringResource(R.string.funding_name), error = e["name"])
        BlTextField(planned, { planned = it }, label = stringResource(if (loan) R.string.funding_loan_amount else R.string.funding_planned), keyboardType = KeyboardType.Decimal, error = e["planned"])
        BlDateField(expected?.let(LocalDate::ofEpochDay), { expected = it.toEpochDay() }, label = stringResource(R.string.funding_expected))
        if (loan) {
            BlTextField(rate, { rate = it }, label = stringResource(R.string.loan_rate), keyboardType = KeyboardType.Decimal, error = e["rate"]); BlTextField(months, { months = it.filter(Char::isDigit) }, label = stringResource(R.string.loan_months), keyboardType = KeyboardType.Number, error = e["months"])
            BlDateField(LocalDate.ofEpochDay(first), { first = it.toEpochDay() }, label = stringResource(R.string.loan_first)); BlTextField(emi, { emi = it }, label = stringResource(R.string.loan_emi), placeholder = stringResource(R.string.loan_emi_hint), keyboardType = KeyboardType.Decimal, error = e["emi"])
        }
        BlButton(stringResource(R.string.save), Modifier.fillMaxWidth()) {
            val m = money(planned); val r = if (loan && rate.isBlank()) null else basisPoints(rate); val x = money(emi)
            e = buildMap { if (m == null) put("planned", vm.text(R.string.emi_error)); if (loan && r == null) put("rate", vm.text(R.string.emi_error)); if (x == null) put("emi", vm.text(R.string.emi_error)) }
            if (e.isEmpty()) vm.save({ e = it }, { _: Long -> done() }) { vm.repo.saveSource((s ?: FundingSourceEntity(projectId = projectId, kind = kind, name = "", plannedPaise = 0, createdAt = 0, updatedAt = 0)).copy(kind = kind, name = name, plannedPaise = m!!.paise, expectedEpochDay = expected),
                if (loan) (l ?: LoanEntity(sourceId = 0, sanctionedPaise = 0, annualRateBp = 0, months = 0, firstEmiEpochDay = 0, createdAt = 0, updatedAt = 0)).copy(sanctionedPaise = m.paise, annualRateBp = r!!, months = months.toIntOrNull() ?: 0, firstEmiEpochDay = first, emiPaise = x!!.paise) else null) }
        }
        BlButton(stringResource(R.string.cancel), Modifier.fillMaxWidth(), style = BlButtonStyle.OUTLINED) { done() }
    }
}

/** 277 — One source: money received; for a loan also what is owed, payments and the repayment plan. */
@Composable
fun FundingSourceScreen(nav: NavController, sourceId: Long, vm: PlanViewModel = hiltViewModel()) = PlanScreen(stringResource(R.string.plan_funding), nav, vm, wide = true) { p ->
    val f = p.funding.firstOrNull { it.source.id == sourceId } ?: run { Gone(); return@PlanScreen }; val c = BlTheme.colors
    var editing by rememberSaveable { mutableStateOf(false) }; var deleting by remember { mutableStateOf(false) }; var receiving by rememberSaveable { mutableStateOf(false) }; var paying by rememberSaveable { mutableStateOf(false) }; var all by rememberSaveable { mutableStateOf(false) }
    var gone by remember { mutableStateOf<(suspend () -> Unit)?>(null) }
    if (editing) { SourceForm(p.projectId, f, vm) { editing = false }; return@PlanScreen }
    BlTwoPane({
    BlCard(Modifier.fillMaxWidth()) {
        BlText(f.source.name, BlTheme.type.headlineMd); BlKeyValue(stringResource(R.string.funding_received), f.received.inr()); if (f.expected.isPositive) BlKeyValue(stringResource(if (f.loan != null) R.string.loan_not_drawn else R.string.funding_planned), f.expected.inr())
        f.account?.let { a ->
            BlKeyValue(stringResource(R.string.loan_owed), a.owed.inr(), emphasis = true); BlKeyValue(stringResource(R.string.loan_principal), a.principalPaid.inr()); BlKeyValue(stringResource(R.string.loan_interest), a.interestPaid.inr()); if (a.charges.isPositive) BlKeyValue(stringResource(R.string.loan_charges), a.charges.inr())
            BlKeyValue(stringResource(R.string.loan_monthly), a.emi.inr())
            val rest = a.remaining(); if (rest == null) BlText(stringResource(R.string.loan_never), BlTheme.type.bodyMd, color = c.error) else if (rest.isNotEmpty()) { BlText(stringResource(R.string.loan_next, rest.first().amount.inr(), IndianFormat.date(rest.first().day)), BlTheme.type.bodyMd); BlKeyValue(stringResource(R.string.loan_to_come), fold(rest.map { it.interest }).inr()); BlKeyValue(stringResource(R.string.loan_until), IndianFormat.date(rest.last().day)) }
        }
        BlButton(stringResource(R.string.funding_edit), Modifier.fillMaxWidth(), style = BlButtonStyle.SECONDARY) { editing = true }
    }
    if (receiving) ReceiptForm(sourceId, vm) { receiving = false } else BlButton(stringResource(R.string.funding_receive), Modifier.fillMaxWidth(), icon = "add") { receiving = true }
    if (f.receipts.isNotEmpty()) BlOverline(stringResource(R.string.funding_receipts))
    f.receipts.reversed().forEach { r -> Entry(Money(r.amountPaise).inr(), listOf(IndianFormat.date(r.epochDay), r.note).filter { it.isNotBlank() }.joinToString(" · ")) { gone = { vm.repo.deleteReceipt(r) } } }
    }, {
    f.account?.let { a ->
        if (a.owed.isPositive || f.payments.isNotEmpty()) { if (paying) LoanPaymentForm(f, vm) { paying = false } else BlButton(stringResource(R.string.loan_pay), Modifier.fillMaxWidth(), icon = "add") { paying = true }; BlInfoNote(stringResource(R.string.loan_not_cost)) }
        if (f.payments.isNotEmpty()) BlOverline(stringResource(R.string.loan_payments))
        f.payments.reversed().forEach { x -> Entry(Money(x.amountPaise).inr(), IndianFormat.date(x.epochDay) + " · " + if (x.kind == LoanPaymentKind.CHARGE.name) stringResource(R.string.loan_kind_charge) else stringResource(R.string.loan_payment_line, Money(x.interestPaise).inr(), Money(x.principalPaise).inr())) { gone = { vm.repo.deleteLoanPayment(x) } } }
        val rest = a.remaining().orEmpty()
        if (rest.isNotEmpty()) { BlOverline(stringResource(R.string.loan_schedule)); (if (all) rest else rest.take(6)).forEach { r -> BlCard(Modifier.fillMaxWidth()) { BlKeyValue("${r.number}. ${IndianFormat.date(r.day)}", r.amount.inr()); BlText(stringResource(R.string.loan_row, r.interest.inr(), r.principal.inr(), r.balance.inr()), BlTheme.type.bodySm, color = c.onSurfaceSecondary) } }
            if (!all && rest.size > 6) BlButton(stringResource(R.string.loan_more, rest.size), Modifier.fillMaxWidth(), style = BlButtonStyle.SECONDARY) { all = true } }
    }
    BlButton(stringResource(R.string.delete), Modifier.fillMaxWidth(), style = BlButtonStyle.OUTLINED, icon = "delete") { deleting = true }
    })
    if (deleting) BlConfirmDialog(stringResource(R.string.funding_delete_title), stringResource(R.string.funding_delete_body), stringResource(R.string.delete), onConfirm = { deleting = false; vm.run { vm.repo.deleteSource(sourceId); nav.popBackStack() } }, onDismiss = { deleting = false })
    gone?.let { g -> BlConfirmDialog(stringResource(R.string.funding_delete_entry), "", stringResource(R.string.delete), onConfirm = { gone = null; vm.run { g() } }, onDismiss = { gone = null }) }
}

@Composable
private fun Entry(title: String, line: String, remove: () -> Unit) = BlCard(Modifier.fillMaxWidth()) { Row(verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { BlText(title, BlTheme.type.titleMd); BlText(line, BlTheme.type.bodySm, color = BlTheme.colors.onSurfaceSecondary) }; BlIconButton("delete", stringResource(R.string.remove_item, title)) { remove() } } }

@Composable
private fun SimilarDialog(yes: () -> Unit, no: () -> Unit) = BlConfirmDialog(stringResource(R.string.funding_similar), stringResource(R.string.funding_similar_body), stringResource(R.string.funding_anyway), onConfirm = yes, onDismiss = no, icon = "warning")

@Composable
private fun ReceiptForm(source: Long, vm: PlanViewModel, done: () -> Unit) {
    val operation = rememberSaveable { newOperationId() }; var amount by rememberSaveable { mutableStateOf("") }; var day by rememberSaveable { mutableStateOf(vm.today.toEpochDay()) }; var note by rememberSaveable { mutableStateOf("") }; var e by remember { mutableStateOf(emptyMap<String, String>()) }; var ask by remember { mutableStateOf(false) }
    fun save(sure: Boolean) { val r = FundingReceiptEntity(sourceId = source, amountPaise = Money.parse(amount)?.paise ?: 0, epochDay = day, note = note.trim(), createdAt = 0)
        vm.save({ e = it }, { id: Long -> if (id == 0L) ask = true else done() }) { if (!sure && r.amountPaise > 0 && vm.repo.similarReceipt(r)) Outcome.Success(0L) else vm.repo.addReceipt(r, operation) } }
    BlCard(Modifier.fillMaxWidth()) {
        BlTextField(amount, { amount = it }, label = stringResource(R.string.funding_amount), keyboardType = KeyboardType.Decimal, error = e["amount"]); BlDateField(LocalDate.ofEpochDay(day), { day = it.toEpochDay() }, label = stringResource(R.string.funding_day), maxDate = vm.today, error = e["date"]); BlTextField(note, { note = it }, label = stringResource(R.string.funding_note))
        BlButton(stringResource(R.string.save), Modifier.fillMaxWidth()) { save(false) }; BlButton(stringResource(R.string.cancel), Modifier.fillMaxWidth(), style = BlButtonStyle.OUTLINED) { done() }
    }
    if (ask) SimilarDialog({ ask = false; save(true) }) { ask = false }
}

@Composable
private fun LoanPaymentForm(f: Funding, vm: PlanViewModel, done: () -> Unit) {
    val a = f.account!!; val operation = rememberSaveable { newOperationId() }; var kind by rememberSaveable { mutableStateOf(LoanPaymentKind.EMI) }; var amount by rememberSaveable { mutableStateOf(plain((a.remaining()?.firstOrNull()?.amount ?: a.emi).paise)) }; var typed by rememberSaveable { mutableStateOf<String?>(null) }
    var day by rememberSaveable { mutableStateOf(vm.today.toEpochDay()) }; var e by remember { mutableStateOf(emptyMap<String, String>()) }; var ask by remember { mutableStateOf(false) }
    val m = Money.parse(amount) ?: Money.ZERO; val split = a.split(m, kind); val interest = typed ?: IndianFormat.rupees(split.first, symbol = false)
    fun save(sure: Boolean) { val i = if (kind == LoanPaymentKind.EMI) Money.parse(interest) ?: Money(-1) else Money.ZERO; val x = LoanPaymentEntity(loanId = f.loan!!.id, kind = kind.name, epochDay = day, amountPaise = m.paise, interestPaise = i.paise, principalPaise = if (kind == LoanPaymentKind.CHARGE) 0 else (m - i).paise, createdAt = 0)
        vm.save({ e = it }, { id: Long -> if (id == 0L) ask = true else done() }) { if (!sure && x.amountPaise > 0 && vm.repo.similarLoanPayment(x)) Outcome.Success(0L) else vm.repo.addLoanPayment(x, a.owed, operation) } }
    BlCard(Modifier.fillMaxWidth()) {
        BlSegmented(listOf(LoanPaymentKind.EMI to stringResource(R.string.loan_kind_emi), LoanPaymentKind.PREPAYMENT to stringResource(R.string.loan_kind_pre), LoanPaymentKind.CHARGE to stringResource(R.string.loan_kind_charge)), kind, { kind = it; typed = null })
        BlTextField(amount, { amount = it }, label = stringResource(R.string.funding_amount), keyboardType = KeyboardType.Decimal, error = e["amount"])
        if (kind == LoanPaymentKind.EMI) { BlTextField(interest, { typed = it }, label = stringResource(R.string.loan_of_interest), keyboardType = KeyboardType.Decimal, error = e["interest"]); BlText(stringResource(R.string.loan_of_interest_hint), BlTheme.type.bodySm, color = BlTheme.colors.onSurfaceSecondary) }
        BlDateField(LocalDate.ofEpochDay(day), { day = it.toEpochDay() }, label = stringResource(R.string.funding_day), maxDate = vm.today, error = e["date"])
        BlButton(stringResource(R.string.save), Modifier.fillMaxWidth()) { save(false) }; BlButton(stringResource(R.string.cancel), Modifier.fillMaxWidth(), style = BlButtonStyle.OUTLINED) { done() }
    }
    if (ask) SimilarDialog({ ask = false; save(true) }) { ask = false }
}

/** 278 — Month by month: will the money last? */
@Composable
fun CashFlowScreen(nav: NavController, vm: PlanViewModel = hiltViewModel()) = PlanScreen(stringResource(R.string.plan_cash), nav, vm, wide = true) { p ->
    val c = BlTheme.colors
    if (p.funding.isEmpty()) { BlEmptyState("trending_up", stringResource(R.string.cash_empty), stringResource(R.string.cash_empty_body)); return@PlanScreen }
    val months = remember(p) { p.cashFlow(vm.today) }; val short = months.firstOrNull { it.after.isNegative }
    BlCard(Modifier.fillMaxWidth()) { BlOverline(stringResource(R.string.cash_now)); BlText(p.available.inr(), BlTheme.type.displayLgMobile, color = if (p.available.isNegative) c.error else c.onSurface) }
    if (short != null) BlAlertBanner(stringResource(R.string.plan_cash_line), stringResource(R.string.cash_short, short.month.format(MONTH), (-months.minOf { it.after }).inr()), tone = BadgeTone.ERROR, icon = "error") else BlAlertBanner(stringResource(R.string.plan_cash_line), stringResource(R.string.cash_fine), tone = BadgeTone.SUCCESS, icon = "check_circle")
    BlCards(months.take(36)) { m -> BlCard(Modifier.fillMaxWidth()) { BlText(m.month.format(MONTH), BlTheme.type.titleMd); if (m.moneyIn.isPositive) BlText(stringResource(R.string.cash_month_in, m.moneyIn.inr()), BlTheme.type.bodyMd, color = c.success); if (m.building.isPositive || m.loans.isPositive) BlText(stringResource(R.string.cash_month_out, m.building.inr(), m.loans.inr()), BlTheme.type.bodyMd, color = c.onSurfaceSecondary)
        BlKeyValue(stringResource(R.string.cash_after), m.after.inr(), valueColor = if (m.after.isNegative) c.error else c.onSurface) } }
    BlInfoNote(stringResource(R.string.cash_hint))
}

/** 279 — What would a loan cost? Stores nothing. */
@Composable
fun EmiScreen(nav: NavController) = BlScreen(stringResource(R.string.plan_emi), onBack = { nav.popBackStack() }) {
    var amount by rememberSaveable { mutableStateOf("10,00,000") }; var rate by rememberSaveable { mutableStateOf("9") }; var months by rememberSaveable { mutableStateOf("240") }
    BlCard(Modifier.fillMaxWidth()) { BlTextField(amount, { amount = it }, label = stringResource(R.string.emi_amount), keyboardType = KeyboardType.Decimal); BlTextField(rate, { rate = it }, label = stringResource(R.string.loan_rate), keyboardType = KeyboardType.Decimal); BlTextField(months, { months = it.filter(Char::isDigit) }, label = stringResource(R.string.loan_months), keyboardType = KeyboardType.Number) }
    val m = Money.parse(amount)?.takeIf { it.isPositive }; val r = if (rate.isBlank()) null else basisPoints(rate); val n = months.toIntOrNull()?.takeIf { it in 1..600 }
    val rows = remember(m, r, n) { if (m == null || r == null || n == null) null else runCatching { val e = Emi.instalment(m, r, n); e to Emi.schedule(m, r, e, LocalDate.of(2026, 1, 1)) }.getOrNull() }
    if (rows == null) BlText(stringResource(R.string.emi_error), BlTheme.type.bodyMd, color = BlTheme.colors.error)
    else BlCard(Modifier.fillMaxWidth()) {
        BlOverline(stringResource(R.string.emi_result)); BlText(rows.first.inr(), BlTheme.type.displayLgMobile)
        BlKeyValue(stringResource(R.string.emi_total_interest), fold(rows.second.map { it.interest }).inr()); BlKeyValue(stringResource(R.string.emi_total), fold(rows.second.map { it.amount }).inr()); BlKeyValue(stringResource(R.string.emi_months_real), "${rows.second.size}")
        BlText(stringResource(R.string.emi_hint), BlTheme.type.bodySm, color = BlTheme.colors.onSurfaceSecondary)
    }
}

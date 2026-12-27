package com.buildledger.feature.workforce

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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.buildledger.core.common.Outcome
import com.buildledger.core.common.TimeSource
import com.buildledger.core.data.repo.FinanceRepository
import com.buildledger.core.data.repo.WorkforceRepository
import com.buildledger.core.database.entity.kind
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BadgeTone
import com.buildledger.core.designsystem.component.BlAlertBanner
import com.buildledger.core.designsystem.component.BlBadge
import com.buildledger.core.designsystem.component.BlBottomSheet
import com.buildledger.core.designsystem.component.BlButton
import com.buildledger.core.designsystem.component.BlButtonStyle
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlDateField
import com.buildledger.core.designsystem.component.BlDivider
import com.buildledger.core.designsystem.component.BlEmptyState
import com.buildledger.core.designsystem.component.BlIcon
import com.buildledger.core.designsystem.component.BlIconButton
import com.buildledger.core.designsystem.component.BlInfoNote
import com.buildledger.core.designsystem.component.BlKeyValue
import com.buildledger.core.designsystem.component.BlListScreen
import com.buildledger.core.designsystem.component.BlNavRow
import com.buildledger.core.designsystem.component.BlOverline
import com.buildledger.core.designsystem.component.BlScreen
import com.buildledger.core.designsystem.component.BlSectionHeader
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.designsystem.component.BlTextField
import com.buildledger.core.designsystem.component.FieldStyle
import com.buildledger.core.designsystem.component.blClickable
import com.buildledger.core.finance.WorkforceMath
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import com.buildledger.core.model.PaymentType
import com.buildledger.core.model.VerificationStatus
import com.buildledger.core.navigation.S043EditWorker
import com.buildledger.core.navigation.S045WorkerAttendanceHistory
import com.buildledger.core.navigation.S046WorkerPaymentHistory
import com.buildledger.core.navigation.S053WorkerWageRateHistory
import com.buildledger.core.navigation.S055WorkerDeactivateDialog
import com.buildledger.core.navigation.S057MarkSingleAttendance
import com.buildledger.core.navigation.S059AttendanceCalendarView
import com.buildledger.core.navigation.S065EditAttendanceEntry
import com.buildledger.core.navigation.S066AttendanceDiscrepancyAlert
import com.buildledger.core.navigation.S074EditPayment
import com.buildledger.core.navigation.S075PaymentDetail
import com.buildledger.core.navigation.S293WorkerAccount
import com.buildledger.core.navigation.S294PayWorker
import com.buildledger.core.navigation.S300PaymentPdf
import com.buildledger.core.ui.Storing
import com.buildledger.core.ui.inr
import com.buildledger.core.ui.statusAmount
import com.buildledger.core.ui.statusColor
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

// ---------------------------------------------------------------- 044 Worker profile

/** 044 — Worker profile: current wage, days, wages earned, primary account balance (engine), shortcuts. */
@Composable
fun WorkerProfileScreen(nav: NavController, workerId: Long, vm: WorkforceViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val c = BlTheme.colors
    val w = s.worker(workerId)
    val primary = s.primaryAccount(workerId)
    val p = s.position(workerId)
    val rate = s.rateOn(workerId)
    val month = s.today.withDayOfMonth(1).toEpochDay()
    val monthDays = WorkforceMath.loggedDays(s.factsOf(workerId).filter { it.epochDay >= month })
    val payLines = s.payLinesOf(workerId)
    BlScreen(
        title = w?.name ?: "Worker", loading = !s.loaded,
        subtitle = listOfNotNull(w?.kind?.label, primary?.let { "Account ${it.code}" }).joinToString(" • "),
        onBack = { nav.popBackStack() },
        actions = { if (w != null) BlIconButton("edit", "Edit worker") { nav.navigate(S043EditWorker(workerId)) } },
    ) {
        if (w == null) { if (s.loaded) BlEmptyState("person_off", "Worker not found", "This worker may have been removed."); return@BlScreen }
        if (!w.isActive) BlAlertBanner("Inactive worker", listOfNotNull("Hidden from daily attendance.", w.deactivatedReason.ifBlank { null }).joinToString(" "),
            tone = BadgeTone.NEUTRAL, icon = "person_off", onClick = { nav.navigate(S055WorkerDeactivateDialog(workerId)) })
        BlCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = BlSpace.sm), verticalArrangement = Arrangement.spacedBy(BlSpace.xs)) {
                    BlOverline("Current daily wage")
                    BlText(rate?.let { Money(it.dailyRatePaise).inr() } ?: "Not set", BlTheme.type.displayLgMobile)
                }
                BlBadge("Rate History", Modifier.blClickable { nav.navigate(S053WorkerWageRateHistory(workerId)) })
            }
            BlDivider()
            val accountSummary = primary?.let { s.summary(it.id) }
            FigureRow(listOf(
                Triple("Days", "${IndianFormat.quantity(p.days + p.contractDays)} d", null),
                Triple("Earned", p.earned.inr(), null),
                Triple(primary?.let { "Account ${it.code}" } ?: "Account", accountSummary?.statusAmount() ?: "—", accountSummary?.statusColor()),
            ))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
            BlButton("Attendance", Modifier.weight(1f), icon = "event_available", enabled = w.isActive) { nav.navigate(S057MarkSingleAttendance(workerId = workerId)) }
            BlButton("Pay / Advance", Modifier.weight(1f), style = BlButtonStyle.SECONDARY, icon = "payments") { nav.navigate(S294PayWorker(workerId)) }
        }
        BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = BlSpace.md, vertical = BlSpace.xs), verticalSpacing = 0.dp) {
            BlNavRow(stringResource(R.string.wage_open), icon = "account_balance_wallet", subtitle = wagesText(s.wages(workerId))) { nav.navigate(S293WorkerAccount(workerId)) }
            BlNavRow(stringResource(R.string.wage_pdf), icon = "picture_as_pdf", subtitle = stringResource(R.string.wage_pdf_hint)) { nav.navigate(S300PaymentPdf(workerId)) }
        }
        BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = BlSpace.md, vertical = BlSpace.xs), verticalSpacing = 0.dp) {
            BlNavRow("Attendance History", icon = "calendar_month",
                subtitle = "${IndianFormat.quantity(monthDays)} days logged in ${s.today.month.getDisplayName(java.time.format.TextStyle.FULL, com.buildledger.core.model.AppLocale.NAMES)}") {
                nav.navigate(S045WorkerAttendanceHistory(workerId))
            }
        }
        BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = BlSpace.md, vertical = BlSpace.xs), verticalSpacing = 0.dp) {
            val unverified = WorkforceMath.unverified(payLines)
            BlNavRow("Payment & Advance Ledger", icon = "receipt_long",
                subtitle = "${WorkforceMath.paid(payLines).inr()} paid to ${w.name.substringBefore(' ')}" + if (unverified.isPositive) " (${unverified.inr()} unverified)" else "") {
                nav.navigate(S046WorkerPaymentHistory(workerId))
            }
        }
        val flagged = s.discrepancies.count { d -> d.workerId() == workerId }
        if (flagged > 0) BlAlertBanner("$flagged attendance discrepanc${if (flagged == 1) "y" else "ies"}", "Payments or days for this worker don't line up. Review the facts.",
            onClick = { nav.navigate(S066AttendanceDiscrepancyAlert()) })
        if (p.accounts.isNotEmpty()) {
            BlSectionHeader("By work account")
            BlCard(Modifier.fillMaxWidth(), verticalSpacing = BlSpace.sm) {
                p.accounts.forEachIndexed { i, a ->
                    if (i > 0) BlDivider()
                    val acc = s.account(a.accountId)
                    val sum = a.accountId?.let { s.summary(it) }
                    BlText(acc?.label() ?: "Not linked to an account", BlTheme.type.titleSm)
                    BlKeyValue("Wages earned (${IndianFormat.quantity(a.days)} d${if (a.contractDays.signum() > 0) " + ${IndianFormat.quantity(a.contractDays)} d in contract" else ""})", a.earned.inr())
                    BlKeyValue("Paid to this worker", a.paid.inr())
                    if (a.paidOver.isPositive) BlKeyValue("Paid beyond wages", a.paidOver.inr(), valueColor = c.warning)
                    if (sum != null) BlKeyValue("Account balance (authoritative)", sum.statusAmount() + " · " + sum.status.label, valueColor = sum.statusColor())
                }
            }
        }
        BlInfoNote(AUTHORITATIVE_NOTE, icon = "info")
    }
}

/** Worker the discrepancy is about, if any. */
fun com.buildledger.core.finance.AttendanceDiscrepancy.workerId(): Long? = when (this) {
    is com.buildledger.core.finance.AttendanceDiscrepancy.WorkerPaidOverWages -> workerId
    is com.buildledger.core.finance.AttendanceDiscrepancy.PaidWithoutAttendance -> workerId
    is com.buildledger.core.finance.AttendanceDiscrepancy.DoubleBooked -> workerId
    is com.buildledger.core.finance.AttendanceDiscrepancy.AccountPaidOverWages -> null
}

// ---------------------------------------------------------------- 045 Attendance history

/** 045 — Worker attendance history: every logged day, newest first; tap to edit (065). */
@Composable
fun WorkerAttendanceHistoryScreen(nav: NavController, workerId: Long, vm: WorkforceViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val c = BlTheme.colors
    val w = s.worker(workerId)
    val facts = s.factsOf(workerId).sortedWith(compareByDescending<com.buildledger.core.finance.AttendanceFact> { it.epochDay }.thenBy { it.accountId })
    BlListScreen(
        title = "Attendance history", loading = !s.loaded,
        subtitle = listOfNotNull(w?.name, rateText(s.rateOn(workerId))).joinToString(" • "),
        onBack = { nav.popBackStack() },
        actions = { BlIconButton("calendar_month", "Calendar") { nav.navigate(S059AttendanceCalendarView(workerId)) } },
    ) {
        item {
            HeroCard("Total logged", "${IndianFormat.quantity(WorkforceMath.loggedDays(facts))} d", trailingLabel = "Earned", trailingValue = WorkforceMath.wages(facts).inr(),
                trailingColor = c.onSurface,
                caption = WorkforceMath.loggedDays(facts.filter { it.line.includedInContract }).takeIf { it.signum() > 0 }?.let { "${IndianFormat.quantity(it)} d covered by contract (no wage)" })
        }
        if (s.loaded && facts.isEmpty()) item {
            BlEmptyState("event_busy", "No attendance yet", "Days marked for ${w?.name ?: "this worker"} will appear here with the wage they earned.",
                primaryAction = if (w?.isActive == true) "Mark Attendance" else null, onPrimary = { nav.navigate(S057MarkSingleAttendance(workerId = workerId)) })
        }
        items(facts, key = { it.id }) { f ->
            val e = s.entry(f.id)
            val acc = s.account(f.accountId)
            LineCard(IndianFormat.date(f.epochDay), subtitle = listOfNotNull(acc?.let { "Account ${it.code}" }, e?.note?.ifBlank { null } ?: acc?.name,
                if (f.line.overtimeHours.signum() > 0) "+${IndianFormat.quantity(f.line.overtimeHours)}h OT" else null).joinToString(" • "),
                monoSubtitle = false, onClick = { nav.navigate(S065EditAttendanceEntry(f.id)) }) {
                Column(horizontalAlignment = Alignment.End) {
                    if (e != null) BlBadge(shiftLabel(e), tone = shiftTone(e))
                    BlText(if (f.line.includedInContract) "In contract" else f.wage.inr(), BlTheme.type.monoSm, color = c.onSurfaceSecondary)
                }
            }
        }
    }
}

// ---------------------------------------------------------------- 046 Payment history

/** 046 — Worker payment history: payments recorded against this worker; flags paid-beyond-wages per account (facts only). */
@Composable
fun WorkerPaymentHistoryScreen(nav: NavController, workerId: Long, vm: WorkforceViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val c = BlTheme.colors
    val w = s.worker(workerId)
    val pays = s.paymentsOf(workerId)
    val p = s.position(workerId)
    val reversed = s.finance.ledger.payments.filter { it.type == PaymentType.REVERSAL && it.deletedAt == null }.mapNotNull { it.reversesPaymentId }.toSet()
    BlListScreen(
        title = "Payment history", loading = !s.loaded,
        subtitle = listOfNotNull(w?.name, s.primaryAccount(workerId)?.let { "Account ${it.code}" }).joinToString(" • "),
        onBack = { nav.popBackStack() },
        actions = { BlIconButton("add", "Record payment", primary = true) { nav.navigate(S294PayWorker(workerId)) } },
    ) {
        p.accounts.filter { it.accountId != null && it.paidOver.isPositive }.forEach { a ->
            val acc = s.account(a.accountId)
            val unverified = WorkforceMath.unverified(s.payLinesOf(workerId, a.accountId))
            item(key = "over-${a.accountId}") {
                BlAlertBanner("Paid beyond wages: ${a.paidOver.inr()}",
                    "${acc?.let { "Account ${it.code}" } ?: "Account"} payments to ${w?.name ?: "this worker"} (${a.paid.inr()}) exceed logged attendance (${a.earned.inr()})." +
                        if (unverified.isPositive) " ${unverified.inr()} is still unverified." else "")
            }
        }
        s.account(s.primaryAccount(workerId)?.id)?.let { acc -> s.summary(acc.id)?.takeIf { it.overpayment.isPositive }?.let { sum ->
            item(key = "acct") { BlAlertBanner("Account ${acc.code}: ${sum.status.label} ${sum.overpayment.inr()}",
                "Account-level: total payments ${sum.totalPaid.inr()} exceed recorded cost ${sum.totalCost.inr()}.", onClick = { nav.navigate(S066AttendanceDiscrepancyAlert(acc.id)) }) }
        } }
        if (p.unlinkedPaid.isPositive) item { BlInfoNote("${p.unlinkedPaid.inr()} was paid without a work account, so it is in no account balance.", icon = "info") }
        if (s.loaded && pays.isEmpty()) item {
            BlEmptyState("payments", "No payments for this worker", "Payments and advances recorded against ${w?.name ?: "this worker"} will appear here.")
        }
        items(pays, key = { it.first.id }) { (pay, allocated) ->
            val unverified = pay.verification != VerificationStatus.VERIFIED
            val struck = pay.deletedAt != null || pay.id in reversed
            val state = when {
                pay.deletedAt != null -> "Deleted"
                pay.id in reversed -> "Reversed"
                unverified -> pay.verification.label
                else -> null
            }
            LineCard(pay.notes.ifBlank { pay.reference.ifBlank { pay.type.label } },
                subtitle = listOfNotNull(IndianFormat.date(pay.epochDay), pay.mode.label, s.account(pay.workAccountId)?.let { "Account ${it.code}" }, state).joinToString(" • "),
                onClick = { nav.navigateOr(S075PaymentDetail(pay.id), S074EditPayment(pay.id)) }) {
                MonoValue((if (pay.type == PaymentType.REFUND || pay.type == PaymentType.REVERSAL) "−" else "") + allocated.inr() +
                    (if (allocated.paise != pay.amountPaise) " of ${Money(pay.amountPaise).inr()}" else ""),
                    when { struck -> c.onSurfaceMuted; unverified -> c.warning; else -> c.onSurface })
            }
        }
        if (pays.isNotEmpty()) item { BlInfoNote(AUTHORITATIVE_NOTE, icon = "info") }
    }
}

// ---------------------------------------------------------------- 053 Wage rate history

@HiltViewModel
class RateViewModel @Inject constructor(private val repo: WorkforceRepository, time: TimeSource) : ViewModel() {
    private val storing = Storing()
    val today: LocalDate = time.today()
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    fun change(workerId: Long, daily: String, hourly: String, ot: String, from: LocalDate, reason: String, done: () -> Unit) = viewModelScope.launch { storing.once("change") {
        val d = Money.parse(daily); val h = if (hourly.isBlank()) Money.ZERO else Money.parse(hourly); val o = if (ot.isBlank()) null else Money.parse(ot)
        if (d == null || !d.isPositive) { messages.tryEmit("Enter a daily wage greater than ₹0"); return@launch }
        if (h == null || h.isNegative || (ot.isNotBlank() && (o == null || o.isNegative))) { messages.tryEmit("Enter valid hourly and overtime rates"); return@launch }
        when (val r = repo.changeRate(workerId, d.paise, h.paise, o?.paise ?: (d.paise / 8), from.toEpochDay(), reason.trim().ifBlank { "Rate updated" })) {
            is Outcome.Success -> { messages.tryEmit("New rate effective ${IndianFormat.date(from)}"); done() }
            is Outcome.Invalid -> messages.tryEmit(r.errors.values.first())
            is Outcome.Failure -> messages.tryEmit(r.message)
        }
    } }
}

/** 053 — Wage rate history: every rate with its effective period; add a new rate from a date. */
@Composable
fun WorkerRateHistoryScreen(nav: NavController, workerId: Long, vm: WorkforceViewModel = hiltViewModel(), rvm: RateViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val c = BlTheme.colors
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { rvm.messages.collect { snack.showSnackbar(it) } }
    val rates = s.rates.filter { it.workerId == workerId }.sortedByDescending { it.effectiveFromEpochDay }
    val current = s.rateOn(workerId)
    var sheet by rememberSaveable { mutableStateOf(false) }
    BlListScreen(
        title = "Wage rate history", loading = !s.loaded, subtitle = s.worker(workerId)?.name, onBack = { nav.popBackStack() }, snackbar = snack,
        bottomBar = { BlButton("Update Daily Rate", Modifier.fillMaxWidth()) { sheet = true } },
    ) {
        if (s.loaded && rates.isEmpty()) item { BlEmptyState("currency_rupee", "No rate yet", "Add the worker's daily wage. Attendance captures the rate in force on each day.") }
        items(rates, key = { it.id }) { r ->
            val idx = rates.indexOf(r)
            val until = rates.getOrNull(idx - 1)?.effectiveFromEpochDay?.minus(1)
            val isCurrent = r.id == current?.id
            val future = r.effectiveFromEpochDay > s.today.toEpochDay()
            BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(BlSpace.md), verticalSpacing = 2.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        if (isCurrent) BlBadge("Current", tone = BadgeTone.SUCCESS) else if (future) BlBadge("Upcoming", tone = BadgeTone.WARNING)
                        BlText("${Money(r.dailyRatePaise).inr()} / day", BlTheme.type.titleMd)
                        BlText(if (until == null) "Effective ${IndianFormat.date(r.effectiveFromEpochDay)}" else "${IndianFormat.date(r.effectiveFromEpochDay)} — ${IndianFormat.date(until)}",
                            BlTheme.type.monoSm, color = c.onSurfaceSecondary)
                        val extra = listOfNotNull(Money(r.hourlyRatePaise).takeIf { it.isPositive }?.let { "${it.inr()}/hr" },
                            Money(r.overtimeRatePerHourPaise).takeIf { it.isPositive }?.let { "OT ${it.inr()}/hr" }, r.reason.ifBlank { null })
                        if (extra.isNotEmpty()) BlText(extra.joinToString(" • "), BlTheme.type.bodySm, color = c.onSurfaceSecondary)
                    }
                    if (isCurrent) BlIcon("check_circle", size = 20.dp, tint = c.success)
                    else if (!future) BlText("Previous", BlTheme.type.labelMd, color = c.onSurfaceSecondary)
                }
            }
        }
        if (rates.isNotEmpty()) item { BlInfoNote("Attendance keeps the rate it captured when it was marked. A new rate applies to days marked from its effective date.", icon = "info") }
    }
    if (sheet) {
        var daily by rememberSaveable { mutableStateOf(current?.let { IndianFormat.rupees(Money(it.dailyRatePaise), symbol = false) } ?: "") }
        var hourly by rememberSaveable { mutableStateOf(current?.hourlyRatePaise?.takeIf { it > 0 }?.let { IndianFormat.rupees(Money(it), symbol = false) } ?: "") }
        var ot by rememberSaveable { mutableStateOf(current?.overtimeRatePerHourPaise?.takeIf { it > 0 }?.let { IndianFormat.rupees(Money(it), symbol = false) } ?: "") }
        var from by rememberSaveable { mutableStateOf(rvm.today) }
        var reason by rememberSaveable { mutableStateOf("") }
        BlBottomSheet("New daily rate", onDismiss = { sheet = false }) {
            Column(Modifier.padding(horizontal = BlSpace.page), verticalArrangement = Arrangement.spacedBy(BlSpace.md)) {
                Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
                    BlTextField(daily, { daily = it }, Modifier.weight(1f), label = "Daily wage (₹)", required = true, style = FieldStyle.MONO, keyboardType = KeyboardType.Decimal, suffix = "/day")
                    BlTextField(hourly, { hourly = it }, Modifier.weight(1f), label = "Hourly (₹)", style = FieldStyle.MONO, keyboardType = KeyboardType.Decimal, suffix = "/hr")
                }
                BlTextField(ot, { ot = it }, label = "Overtime rate (₹ per hour)", placeholder = Money.parse(daily)?.let { IndianFormat.rupees(Money(it.paise / 8), symbol = false) } ?: "",
                    style = FieldStyle.MONO, keyboardType = KeyboardType.Decimal, suffix = "/hr")
                BlDateField(from, { from = it }, label = "Effective from", required = true)
                BlTextField(reason, { reason = it }, label = "Reason", placeholder = "e.g. Annual increase")
                BlButton("Save Rate", Modifier.fillMaxWidth()) { rvm.change(workerId, daily, hourly, ot, from, reason) { sheet = false } }
            }
        }
    }
}

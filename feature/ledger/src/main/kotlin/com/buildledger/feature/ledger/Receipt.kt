package com.buildledger.feature.ledger

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import androidx.navigation.toRoute
import com.buildledger.core.common.IoDispatcher
import com.buildledger.core.common.TimeSource
import com.buildledger.core.data.files.FileStore
import com.buildledger.core.data.repo.FinanceRepository
import com.buildledger.core.data.repo.ProjectFinance
import com.buildledger.core.data.repo.WorkforceRepository
import com.buildledger.core.database.entity.PaymentEntity
import com.buildledger.core.database.entity.kind
import com.buildledger.core.designsystem.BlRadius
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BlButton
import com.buildledger.core.designsystem.component.BlButtonStyle
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlDivider
import com.buildledger.core.designsystem.component.BlEmptyState
import com.buildledger.core.designsystem.component.BlScreen
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.finance.WorkforceMath
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import com.buildledger.core.model.PaymentType
import com.buildledger.core.model.PricingMethod
import com.buildledger.core.model.WageBasis
import com.buildledger.core.navigation.S084PaymentReceiptPreview
import com.buildledger.core.reporting.ExportFormat
import com.buildledger.core.reporting.Report
import com.buildledger.core.reporting.ReportExporter
import com.buildledger.core.reporting.ReportSection
import com.buildledger.core.ui.inr
import com.buildledger.core.ui.shareFile
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

/** Voucher text shared by the on-screen preview and the exported report. */
data class Voucher(val heading: String, val date: String, val paidTo: String, val purpose: String, val amount: String, val rows: List<Pair<String, String>>, val note: String?, /** A worker's wages: what remained for this work after the payment. */ val left: Pair<String, String>? = null)

/** A worker's wages for one work right after a payment. [remained] below zero: paid ahead. [rate]: "₹700 per day" on that day. */
data class WagesThen(val remained: Money, val rate: String?)

fun voucherOf(p: PaymentEntity, s: LedgerSnapshot, wages: WagesThen? = null): Voucher {
    val heading = when (p.type) {
        PaymentType.PAYMENT, PaymentType.ADVANCE -> "${p.mode.label} voucher #${p.id}"
        PaymentType.REFUND -> "Refund receipt #${p.id}"
        PaymentType.REVERSAL -> "Reversal note #${p.id}"
    }
    val purpose = p.notes.ifBlank { p.reference }.ifBlank { "${p.type.label} on ${s.accountLabel(p)}" }
    val note = when {
        p.deletedAt != null -> "This entry was deleted (${p.deleteReason.ifBlank { "no reason given" }}) and no longer counts as paid."
        p.id in s.reversed -> "This payment was reversed and no longer counts as paid."
        p.verification.name != "VERIFIED" -> "Status: ${p.verification.label}. Not yet confirmed with the receiver."
        else -> null
    }
    return Voucher(heading, IndianFormat.date(p.epochDay), "${s.payee(p).ifBlank { "—" }} (${s.accountShort(p)})", purpose,
        IndianFormat.rupees(Money(p.amountPaise), alwaysShowPaise = true),
        listOfNotNull(wages?.let { s.worker(p.workerId) }?.let { "Worker" to "${it.name}, ${it.kind.label}" }, wages?.rate?.let { "Wage rate" to it }, "Account" to s.accountLabel(p), "Method" to p.mode.label, "Type" to p.type.label,
            p.reference.takeIf { it.isNotBlank() }?.let { "Reference" to it }, "Verification" to p.verification.label), note,
        wages?.remained?.let { if (it.isNegative) "Paid ahead after it" to it.abs().inr() else "Remaining after it" to it.inr() })
}

@HiltViewModel
class ReceiptViewModel @Inject constructor(
    handle: SavedStateHandle,
    data: LedgerData,
    private val files: FileStore,
    private val time: TimeSource,
    private val finance: FinanceRepository,
    private val workforce: WorkforceRepository,
    @IoDispatcher private val io: CoroutineDispatcher,
) : ViewModel() {
    val paymentId = handle.toRoute<S084PaymentReceiptPreview>().paymentId
    val state = data.snapshot().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LedgerSnapshot())
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 2)

    /** What was still to be paid to this worker for this work after the payment, as on page 293; null unless it is one worker's wages. */
    val wages: StateFlow<WagesThen?> = state.map { s -> s.payment(paymentId)?.let { p -> remained(p, s.finance)?.let { m -> WagesThen(m, rate(p, s)) } } }.flowOn(io).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    private suspend fun rate(p: PaymentEntity, s: LedgerSnapshot): String? { val w = s.worker(p.workerId) ?: return null; val r = workforce.rateOn(w.id, p.epochDay) ?: return null
        return if (w.wageBasis == WageBasis.HOURLY && r.hourlyRatePaise > 0) "${Money(r.hourlyRatePaise).inr()} per hour" else if (r.dailyRatePaise > 0) "${Money(r.dailyRatePaise).inr()} per day" else null }
    private fun remained(p: PaymentEntity, f: ProjectFinance): Money? {
        val a = f.ledger.accounts.firstOrNull { it.id == p.workAccountId && (it.pricing == PricingMethod.DAILY_WAGE || it.pricing == PricingMethod.HOURLY) } ?: return null; val w = p.workerId ?: return null
        return WorkforceMath.statement(w, a.id, finance.facts(a, f.ledger, finance.inputsFor(a, f.ledger)), FinanceRepository.workerPayments(f)).firstOrNull { it.payment?.id == p.id }?.remaining
    }

    /** The voucher as a format-neutral report (core:reporting), rendered to PDF or PNG by [ReportExporter]. */
    fun report(v: Voucher, project: String): Report = Report(
        title = v.heading, subtitle = "$project · ${v.date}", generatedAt = IndianFormat.dateTime(time.nowMillis()),
        sections = listOfNotNull(
            ReportSection.KeyValues("Voucher", listOf("Date" to v.date, "Paid to" to v.paidTo, "Purpose" to v.purpose) + v.rows),
            ReportSection.KeyValues("Amount", listOfNotNull("Amount" to v.amount, v.left), highlight = setOf(0)),
            v.note?.let { ReportSection.Paragraph("Note", it) },
        ),
    )

    fun share(format: ExportFormat, then: (File, ExportFormat) -> Unit) = viewModelScope.launch {
        val s = state.value
        val p = s.payment(paymentId) ?: return@launch
        runCatching {
            withContext(io) {
                val r = report(voucherOf(p, s, wages.value), s.project?.name ?: "BuildLedger")
                File(files.cacheDir(), "Voucher_${p.id}_${IndianFormat.date(p.epochDay).replace('/', '-')}.${format.extension}").also { f -> f.outputStream().use { ReportExporter.write(r, format, it) } }
            }
        }.onSuccess { then(it, format) }.onFailure { messages.tryEmit("Couldn't create the file: ${it.message}") }
    }
}

/** 084 — Payment receipt preview: the voucher on screen; share it as a PDF or an image (rendered through core:reporting). */
@Composable
fun PaymentReceiptScreen(nav: NavController, vm: ReceiptViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val p = s.payment(vm.paymentId)
    val context = LocalContext.current
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { vm.messages.collect { snack.showSnackbar(it) } }
    val c = BlTheme.colors
    val wages by vm.wages.collectAsStateWithLifecycle(); val v = p?.let { voucherOf(it, s, wages) }
    BlScreen(
        title = "Voucher preview", loading = !s.loaded, subtitle = p?.let { "${Money(it.amountPaise).inr()} • ${IndianFormat.date(it.epochDay)}" },
        onBack = { nav.popBackStack() }, snackbar = snack, scrollable = false,
        bottomBar = if (v == null) null else ({
            BlButton("Share PDF", Modifier.weight(1f), style = BlButtonStyle.SECONDARY, icon = "picture_as_pdf") {
                vm.share(ExportFormat.PDF) { f, fmt -> shareFile(context, f, fmt.mime, "Share voucher") }
            }
            BlButton("Share image", Modifier.weight(1f), icon = "image") { vm.share(ExportFormat.PNG) { f, fmt -> shareFile(context, f, fmt.mime, "Share voucher") } }
        }),
    ) {
        if (v == null) {
            if (s.loaded) BlEmptyState("search_off", "Payment not found", "It may belong to another project.")
            return@BlScreen
        }
        Spacer(Modifier.weight(1f))
        BlCard(Modifier.fillMaxWidth(), radius = BlRadius.lg, padding = androidx.compose.foundation.layout.PaddingValues(BlSpace.xl), verticalSpacing = BlSpace.md) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                BlText(v.heading.uppercase(), BlTheme.type.monoSm, Modifier.weight(1f).padding(end = BlSpace.sm), maxLines = 1)
                BlText(v.date, BlTheme.type.monoSm)
            }
            BlDivider()
            BlText("PAID TO: ${v.paidTo}", BlTheme.type.monoSm)
            BlText("PURPOSE: ${v.purpose}", BlTheme.type.monoSm)
            if (v.note != null) BlText(v.note, BlTheme.type.bodySm, color = c.warning)
            BlDivider()
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                BlText("AMOUNT", BlTheme.type.titleMd)
                BlText(v.amount, BlTheme.type.titleMd)
            }
            v.left?.let { (label, amount) -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { BlText(label.uppercase(), BlTheme.type.monoSm, Modifier.weight(1f).padding(end = BlSpace.sm)); BlText(amount, BlTheme.type.monoSm) } }
        }
        Spacer(Modifier.weight(1f))
    }
}

package com.buildledger.feature.ledger

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import com.buildledger.core.common.Outcome
import com.buildledger.core.data.repo.VaultRepository
import com.buildledger.core.database.entity.AttachmentEntity
import com.buildledger.core.database.entity.PaymentEntity
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BadgeTone
import com.buildledger.core.designsystem.component.BlAlertBanner
import com.buildledger.core.designsystem.component.BlBadge
import com.buildledger.core.designsystem.component.BlButton
import com.buildledger.core.designsystem.component.BlButtonStyle
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlChip
import com.buildledger.core.designsystem.component.BlConfirmDialog
import com.buildledger.core.designsystem.component.BlDateField
import com.buildledger.core.designsystem.component.BlDropdown
import com.buildledger.core.designsystem.component.BlEmptyState
import com.buildledger.core.designsystem.component.BlIconButton
import com.buildledger.core.designsystem.component.BlKeyValue
import com.buildledger.core.designsystem.component.BlListScreen
import com.buildledger.core.designsystem.component.BlNavRow
import com.buildledger.core.designsystem.component.BlOverline
import com.buildledger.core.designsystem.component.BlScreen
import com.buildledger.core.designsystem.component.BlSearchField
import com.buildledger.core.designsystem.component.BlSectionHeader
import com.buildledger.core.designsystem.component.BlSkeletonLine
import com.buildledger.core.designsystem.component.BlSwitchRow
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.designsystem.component.BlTextField
import com.buildledger.core.designsystem.component.blClickable
import com.buildledger.core.finance.BalanceStatus
import com.buildledger.core.model.AttachmentKind
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import com.buildledger.core.model.OwnerType
import com.buildledger.core.model.PaymentMode
import com.buildledger.core.model.PaymentType
import com.buildledger.core.model.VerificationStatus
import com.buildledger.core.navigation.S072AllTransactionsList
import com.buildledger.core.navigation.S073AddPayment
import com.buildledger.core.navigation.S074EditPayment
import com.buildledger.core.navigation.S075PaymentDetail
import com.buildledger.core.navigation.S082AccountLedgerDetail
import com.buildledger.core.navigation.S084PaymentReceiptPreview
import com.buildledger.core.navigation.S085LedgerFilterSheet
import com.buildledger.core.navigation.S086PaymentDeleteConfirmDialog
import com.buildledger.core.navigation.S208PhotoDetailViewer
import com.buildledger.core.ui.BlDialogFrame
import com.buildledger.core.ui.BlSheetFrame
import com.buildledger.core.ui.Storing
import com.buildledger.core.ui.inr
import com.buildledger.core.ui.viewFile
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate
import javax.inject.Inject

// ------------------------------------------------------------------ 072

/** 072 — All transactions: every payment row (deleted and reversed ones too), searchable; filters come from 085 via saved state. */
@Composable
fun AllTransactionsScreen(nav: NavController, entry: NavBackStackEntry, vm: LedgerViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val encoded by entry.savedStateHandle.getStateFlow(LedgerFilter.KEY, "").collectAsStateWithLifecycle()
    val filter = remember(encoded) { LedgerFilter.decode(encoded) }
    var query by rememberSaveable { mutableStateOf("") }
    val c = BlTheme.colors
    val shown = remember(s.payments, filter, query) {
        s.payments.filter { filter.matches(it) && matchesQuery(it, s.accountLabel(it), s.payee(it), query) }
    }
    BlListScreen(
        title = "All transactions", loading = !s.loaded,
        onBack = { nav.popBackStack() },
        actions = {
            BlIconButton("tune", if (filter.isActive) "Filters (${filter.count} active)" else "Filter transactions") { nav.navigate(S085LedgerFilterSheet) }
            BlIconButton("add", "Add payment", primary = true) { nav.navigate(S073AddPayment()) }
        },
        header = {
            Column(Modifier.padding(horizontal = BlSpace.page), verticalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
                BlSearchField(query, { query = it }, placeholder = "Search payee, account, or amount...")
                if (filter.isActive) Row(verticalAlignment = Alignment.CenterVertically) {
                    BlBadge("${filter.count} filter${if (filter.count == 1) "" else "s"} · ${shown.size} shown", icon = "filter_list")
                    BlText("Clear", BlTheme.type.labelMd, Modifier.padding(start = BlSpace.md).blClickable { entry.savedStateHandle[LedgerFilter.KEY] = "" }, color = c.onSurfaceSecondary)
                }
            }
        },
    ) {
        if (s.loaded && s.payments.isEmpty()) item {
            BlEmptyState("payments", "No payments yet", "Payments, advances and refunds you record appear here, newest first.",
                primaryAction = "Add Payment", onPrimary = { nav.navigate(S073AddPayment()) })
        } else if (s.loaded && shown.isEmpty()) item {
            BlText("No transactions match your search or filters.", BlTheme.type.bodyMd, Modifier.padding(vertical = BlSpace.lg), color = c.onSurfaceSecondary)
        }
        items(shown, key = { it.id }) { p -> TransactionRow(p, s) { nav.navigate(S075PaymentDetail(p.id)) } }
    }
}

// ------------------------------------------------------------------ 085

private sealed interface AccountChoice { val label: String }
private data object AllAccounts : AccountChoice { override val label = "All accounts" }
private data class WorkChoice(val id: Long, override val label: String) : AccountChoice
private data class SupplierChoice(val id: Long, override val label: String) : AccountChoice

/** 085 — Ledger filter sheet (dialog destination): account, method, type, verification and dates, returned to 072's saved state. */
@Composable
fun LedgerFilterSheet(nav: NavController, vm: LedgerViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val target = remember(nav.currentBackStackEntry) { runCatching { nav.getBackStackEntry<S072AllTransactionsList>() }.getOrNull() }
    var f by rememberSaveable(stateSaver = Saver({ it.encode() }, LedgerFilter::decode)) { mutableStateOf(LedgerFilter.decode(target?.savedStateHandle?.get<String>(LedgerFilter.KEY))) }
    val c = BlTheme.colors
    val choices: List<AccountChoice> = listOf(AllAccounts) +
        s.finance.workAccounts.map { (a, _) -> WorkChoice(a.id, a.label() + if (a.archivedAt != null) " [archived]" else "") } +
        s.finance.supplierAccounts.map { (sup, _) -> SupplierChoice(sup.id, "Supplier — ${sup.name}") }
    val selected = choices.firstOrNull { (it is WorkChoice && it.id == f.workAccountId) || (it is SupplierChoice && it.id == f.supplierId) } ?: AllAccounts
    fun apply() {
        val value = f.encode()
        if (target != null) { target.savedStateHandle[LedgerFilter.KEY] = value; nav.popBackStack() }
        else { nav.popBackStack(); nav.navigate(S072AllTransactionsList); nav.currentBackStackEntry?.savedStateHandle?.set(LedgerFilter.KEY, value) }
    }
    BlSheetFrame(onDismiss = { nav.popBackStack() }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BlText("Filter transactions", BlTheme.type.headlineSm, Modifier.weight(1f).padding(end = BlSpace.sm))
            BlText("Reset", BlTheme.type.labelMd, Modifier.blClickable(enabled = f != LedgerFilter()) { f = LedgerFilter() }.padding(BlSpace.xs), color = if (f != LedgerFilter()) c.onSurfaceSecondary else c.onSurfaceMuted.copy(alpha = 0.5f))
        }
        BlOverline("Account")
        BlDropdown(choices, selected, { it.label }, { ch ->
            f = when (ch) { is WorkChoice -> f.copy(workAccountId = ch.id, supplierId = 0); is SupplierChoice -> f.copy(supplierId = ch.id, workAccountId = 0); else -> f.copy(workAccountId = 0, supplierId = 0) }
        }, sheetTitle = "Account")
        BlOverline("Payment method")
        ChipLine {
            BlChip("All", f.mode == null) { f = f.copy(mode = null) }
            listOf(PaymentMode.UPI to "UPI", PaymentMode.CASH to "Cash", PaymentMode.BANK_TRANSFER to "Bank", PaymentMode.CHEQUE to "Cheque", PaymentMode.OTHER to "Other")
                .forEach { (m, l) -> BlChip(l, f.mode == m) { f = f.copy(mode = if (f.mode == m) null else m) } }
        }
        BlOverline("Type")
        ChipLine {
            BlChip("All", f.type == null) { f = f.copy(type = null) }
            PaymentType.entries.forEach { t -> BlChip(t.label, f.type == t) { f = f.copy(type = if (f.type == t) null else t) } }
        }
        BlOverline("Audit status")
        ChipLine {
            BlChip("All", f.verification == null) { f = f.copy(verification = null) }
            VerificationFilter.entries.forEach { v -> BlChip(v.label, f.verification == v) { f = f.copy(verification = if (f.verification == v) null else v) } }
        }
        BlOverline("Date range")
        Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
            BlDateField(f.fromEpochDay?.let(LocalDate::ofEpochDay), { d -> f = f.copy(fromEpochDay = d.toEpochDay()) }, Modifier.weight(1f), placeholder = "From", maxDate = vm.today)
            BlDateField(f.toEpochDay?.let(LocalDate::ofEpochDay), { d -> f = f.copy(toEpochDay = d.toEpochDay()) }, Modifier.weight(1f), placeholder = "To", maxDate = vm.today)
        }
        val badRange = f.fromEpochDay != null && f.toEpochDay != null && f.toEpochDay!! < f.fromEpochDay!!
        if (badRange) BlText("The end date is before the start date.", BlTheme.type.bodySm, color = c.error)
        if (f.fromEpochDay != null || f.toEpochDay != null) BlText("Clear dates", BlTheme.type.labelMd,
            Modifier.blClickable { f = f.copy(fromEpochDay = null, toEpochDay = null) }.padding(vertical = BlSpace.xs), color = c.onSurfaceSecondary)
        BlButton("Apply Filters", Modifier.fillMaxWidth(), enabled = !badRange) { apply() }
    }
}

@Composable
private fun ChipLine(content: @Composable () -> Unit) =
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(BlSpace.xs)) { content() }

// ------------------------------------------------------------------ attachments (075)

@HiltViewModel
class AttachmentsViewModel @Inject constructor(private val vault: VaultRepository) : ViewModel() {
    private val storing = Storing()
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 2)
    fun owned(type: OwnerType, id: Long): Flow<List<AttachmentEntity>> = vault.observeOwned(type, id)
    fun file(a: AttachmentEntity): File = vault.file(a)
    fun attach(uri: Uri, projectId: Long, kind: AttachmentKind, owner: Pair<OwnerType, Long>, caption: String) = viewModelScope.launch { storing.once("$uri") {
        when (val r = vault.importUri(uri, projectId, kind, caption, owner)) {
            is Outcome.Success -> messages.tryEmit("Attached")
            is Outcome.Invalid -> messages.tryEmit(r.errors.values.firstOrNull() ?: "Couldn't attach the file")
            is Outcome.Failure -> messages.tryEmit(r.message)
        }
    } }
}

/** Files attached to a record: tap opens an image in 208 or a document in a viewer app; "Attach" uses the system picker. */
@Composable
fun AttachmentsCard(owner: OwnerType, ownerId: Long, projectId: Long, nav: NavController, snack: SnackbarHostState, caption: String, vm: AttachmentsViewModel = hiltViewModel()) {
    val list by remember(owner, ownerId) { vm.owned(owner, ownerId) }.collectAsStateWithLifecycle(emptyList())
    val context = LocalContext.current
    val c = BlTheme.colors
    LaunchedEffect(Unit) { vm.messages.collect { snack.showSnackbar(it) } }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null && projectId > 0) vm.attach(uri, projectId, if (owner == OwnerType.PAYMENT) AttachmentKind.RECEIPT else AttachmentKind.BILL, owner to ownerId, caption)
    }
    Column(verticalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
        BlSectionHeader("Attachments (${list.size})", action = "Attach", onAction = { picker.launch(arrayOf("image/*", "application/pdf")) })
        if (list.isEmpty()) BlText("No receipt or bill attached. Attach a photo or PDF stored on this device.", BlTheme.type.bodySm, color = c.onSurfaceSecondary)
        list.forEach { a ->
            BlCard(Modifier.fillMaxWidth(), verticalSpacing = 0.dp) {
                BlNavRow(a.caption.ifBlank { a.originalName }, icon = if (a.mimeType.startsWith("image/")) "image" else "description",
                    subtitle = "${a.kind.label} · ${IndianFormat.date(epochDayOf(a.createdAt))}") {
                    if (a.mimeType.startsWith("image/")) nav.navigate(S208PhotoDetailViewer(a.id))
                    else if (!viewFile(context, vm.file(a), a.mimeType)) vm.messages.tryEmit("No app on this device can open ${a.mimeType}")
                }
            }
        }
    }
}

// ------------------------------------------------------------------ 075

/** 075 — Payment detail: amount, status and record; verify/unverify, edit (074), reverse with reason, delete (086), receipt (084), attachments. */
@Composable
fun PaymentDetailScreen(nav: NavController, paymentId: Long, vm: LedgerViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { vm.messages.collect { snack.showSnackbar(it) } }
    val p = s.payment(paymentId)
    val c = BlTheme.colors
    var reversing by rememberSaveable { mutableStateOf(false) }
    val editable = p != null && p.deletedAt == null && p.type != PaymentType.REVERSAL && p.id !in s.reversed
    BlScreen(
        title = "Payment detail", loading = !s.loaded, onBack = { nav.popBackStack() }, snackbar = snack,
        actions = { if (editable) BlIconButton("edit", "Edit payment") { nav.navigate(S074EditPayment(paymentId)) } },
    ) {
        if (p == null) {
            if (s.loaded) BlEmptyState("search_off", "Payment not found", "It may belong to another project. Open that project to see it.")
            return@BlScreen
        }
        val account = s.account(p.workAccountId)
        BlCard(Modifier.fillMaxWidth(), verticalSpacing = BlSpace.xs) {
            PaymentStatusBadge(p, s)
            val sign = if (p.type == PaymentType.REFUND || p.type == PaymentType.REVERSAL) "−" else ""
            BlText(sign + Money(p.amountPaise).inr(), BlTheme.type.displayLgMobile, maxLines = 1, color = if (p.deletedAt != null) c.onSurfaceSecondary else c.onSurface)
            val who = s.payee(p).ifBlank { "—" }
            BlText(when (p.type) {
                PaymentType.REFUND -> "Refund from $who (${s.accountShort(p)})"
                PaymentType.REVERSAL -> "Reversal of payment #${p.reversesPaymentId} (${s.accountShort(p)})"
                PaymentType.ADVANCE -> "Advance to $who (${s.accountShort(p)})"
                PaymentType.PAYMENT -> "Paid to $who (${s.accountShort(p)})"
            }, BlTheme.type.bodySm, color = c.onSurfaceSecondary)
        }
        if (p.deletedAt != null) BlAlertBanner("Deleted ${IndianFormat.date(epochDayOf(p.deletedAt!!))}",
            "Reason: ${p.deleteReason.ifBlank { "—" }}. Kept for history; it no longer counts as paid.", tone = BadgeTone.ERROR, icon = "delete")
        s.reversalOf(p.id)?.let { r ->
            BlAlertBanner("Reversed on ${IndianFormat.date(r.epochDay)}", "Reason: ${r.notes.ifBlank { "—" }}. The original stays on record but no longer counts as paid.",
                tone = BadgeTone.NEUTRAL, icon = "undo", onClick = { nav.navigate(S075PaymentDetail(r.id)) })
        }
        if (p.type == PaymentType.REVERSAL && p.reversesPaymentId != null) BlAlertBanner("Cancels payment #${p.reversesPaymentId}",
            "Reason: ${p.notes.ifBlank { "—" }}. Open the original payment.", tone = BadgeTone.NEUTRAL, icon = "undo",
            onClick = { nav.navigate(S075PaymentDetail(p.reversesPaymentId!!)) })
        BlCard(Modifier.fillMaxWidth(), verticalSpacing = BlSpace.xs) {
            BlKeyValue("Date", IndianFormat.date(p.epochDay))
            BlKeyValue("Method", p.mode.label, mono = false)
            BlKeyValue("Account", account?.let { "Account ${it.code} — ${it.name}" } ?: s.accountLabel(p), mono = false)
            BlKeyValue("Type", p.type.label, mono = false)
            if (p.reference.isNotBlank()) BlKeyValue("Reference", p.reference)
            s.worker(p.workerId)?.let { BlKeyValue("Worker", it.name, mono = false) }
            if (p.notes.isNotBlank() && p.type != PaymentType.REVERSAL) BlKeyValue("Notes", p.notes, mono = false)
            BlKeyValue("Verification", p.verification.label, mono = false, valueColor = if (p.verification == VerificationStatus.VERIFIED) c.success else c.warning)
            BlKeyValue("Recorded", IndianFormat.dateTime(p.createdAt))
        }
        account?.let { a ->
            s.summary(a.id)?.let { sum ->
                BlCard(Modifier.fillMaxWidth(), verticalSpacing = 0.dp) {
                    val v = when (sum.status) {
                        BalanceStatus.DUE -> "Due ${sum.outstanding.inr()}"
                        BalanceStatus.SETTLED -> "Settled"
                        BalanceStatus.OVERPAID_PENDING -> "Overpaid ${sum.overpayment.inr()} (pending verification)"
                        BalanceStatus.OVERPAID_VERIFIED -> "Verified credit ${sum.overpayment.inr()}"
                    }
                    BlNavRow("Account ${a.code} ledger", icon = "receipt_long", subtitle = v) { nav.navigate(S082AccountLedgerDetail(a.id)) }
                }
            }
        }
        if (p.workAccountId != null || p.workerId != null || p.contractorId != null) PaymentAllocationCard(p, s)
        BlCard(Modifier.fillMaxWidth(), verticalSpacing = 0.dp) {
            BlNavRow("View Voucher", icon = "receipt_long", subtitle = "Receipt preview, share as PDF or image") { nav.navigate(S084PaymentReceiptPreview(p.id)) }
        }
        AttachmentsCard(OwnerType.PAYMENT, p.id, p.projectId, nav, snack, "Payment ${Money(p.amountPaise).inr()} ${IndianFormat.date(p.epochDay)}")
        if (editable) {
            BlCard(Modifier.fillMaxWidth(), verticalSpacing = 0.dp) {
                BlSwitchRow("Verified payment", p.verification == VerificationStatus.VERIFIED, { v -> vm.setVerified(p.id, v) },
                    subtitle = "Confirmed with the receiver. Unverified payments are listed in the audit.")
            }
            Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
                BlButton("Reverse", Modifier.weight(1f), style = BlButtonStyle.SECONDARY, icon = "undo") { reversing = true }
                BlButton("Delete", Modifier.weight(1f), style = BlButtonStyle.OUTLINED, icon = "delete") { nav.navigate(S086PaymentDeleteConfirmDialog(p.id)) }
            }
            BlText("Reverse a bounced cheque or a payment on the wrong account: the original stays on record and a reversal entry is added.",
                BlTheme.type.bodySm, color = c.onSurfaceSecondary)
        } else if (p.type == PaymentType.REVERSAL && p.deletedAt == null) {
            BlButton("Delete reversal", Modifier.fillMaxWidth(), style = BlButtonStyle.OUTLINED, icon = "delete") { nav.navigate(S086PaymentDeleteConfirmDialog(p.id)) }
        }
    }
    if (reversing && p != null) {
        var reason by rememberSaveable { mutableStateOf("") }
        BlConfirmDialog("Reverse ${Money(p.amountPaise).inr()} payment?",
            "A reversal entry dated today cancels this payment. Both stay in the history and the account's paid total drops by ${Money(p.amountPaise).inr()}.",
            "Reverse", onConfirm = { vm.reverse(p.id, reason) { reversing = false } }, onDismiss = { reversing = false }, icon = "undo",
            confirmEnabled = reason.isNotBlank(),
            extraContent = { BlTextField(reason, { reason = it }, label = "Reason", required = true, placeholder = "e.g. Cheque bounced") })
    }
}

// ------------------------------------------------------------------ 086

/** 086 — Payment delete confirmation (dialog destination): soft delete with a reason; shows the engine's paid total afterwards. */
@Composable
fun PaymentDeleteDialog(nav: NavController, paymentId: Long, vm: LedgerViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val p = s.payment(paymentId)
    val c = BlTheme.colors
    var reason by rememberSaveable { mutableStateOf("") }
    val after = remember(s.finance, paymentId) { if (p != null) vm.projectedWithout(paymentId) else null }
    BlDialogFrame(onDismiss = { nav.popBackStack() }, icon = "delete_forever", iconTint = c.primary) {
        if (p == null || after == null) {
            if (s.loaded) BlText("Payment not found", BlTheme.type.headlineSm) else BlSkeletonLine()
            BlButton("Close", Modifier.fillMaxWidth(), style = BlButtonStyle.SECONDARY) { nav.popBackStack() }
            return@BlDialogFrame
        }
        if (p.deletedAt != null) {
            BlText("Already deleted", BlTheme.type.headlineSm)
            BlText("This entry was deleted on ${IndianFormat.date(epochDayOf(p.deletedAt!!))}.", BlTheme.type.bodyMd, color = c.onSurfaceSecondary)
            BlButton("Close", Modifier.fillMaxWidth(), style = BlButtonStyle.SECONDARY) { nav.popBackStack() }
            return@BlDialogFrame
        }
        val amount = Money(p.amountPaise).inr()
        val dup = p.id in s.duplicateFlagged
        BlText("Delete ${if (dup) "duplicate " else ""}$amount entry?", BlTheme.type.headlineSm)
        val before = p.workAccountId?.let(s::summary)
        val afterAcc = p.workAccountId?.let(after::account)
        val body = buildString {
            append("Removing this ${if (p.verification != VerificationStatus.VERIFIED) "unverified " else ""}${IndianFormat.date(p.epochDay)} ${p.mode.label} entry on ${s.accountShort(p)} ")
            append("will update total paid to ${after.summary.totalPaid.inr()}")
            if (before != null && afterAcc != null && before.status == BalanceStatus.OVERPAID_PENDING) {
                if (afterAcc.overpayment.isPositive) append(" and reduce the possible overpayment from ${before.overpayment.inr()} to ${afterAcc.overpayment.inr()}")
                else append(" and resolve the ${before.overpayment.inr()} overpayment flag")
            }
            append(". The entry stays in the history as deleted.")
        }
        BlText(body, BlTheme.type.bodyMd, color = c.onSurfaceSecondary)
        BlTextField(reason, { reason = it }, label = "Reason", required = true, placeholder = if (dup) "e.g. Same cash entered twice" else "Why is this entry wrong?")
        Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
            BlButton("Cancel", Modifier.weight(1f), style = BlButtonStyle.SECONDARY) { nav.popBackStack() }
            BlButton("Delete", Modifier.weight(1f), style = BlButtonStyle.DANGER, enabled = reason.isNotBlank()) { vm.delete(p.id, reason) { nav.popBackStack() } }
        }
    }
}

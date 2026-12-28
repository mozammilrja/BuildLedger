package com.buildledger.feature.ledger

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.buildledger.core.database.entity.PaymentEntity
import com.buildledger.core.data.repo.wentByItself
import com.buildledger.core.database.entity.ReconciliationIssueEntity
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BlMessages
import com.buildledger.core.designsystem.component.BadgeTone
import com.buildledger.core.designsystem.component.BlAlertBanner
import com.buildledger.core.designsystem.component.BlBadge
import com.buildledger.core.designsystem.component.BlButton
import com.buildledger.core.designsystem.component.BlButtonStyle
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlConfirmDialog
import com.buildledger.core.designsystem.component.BlDivider
import com.buildledger.core.designsystem.component.BlEmptyState
import com.buildledger.core.designsystem.component.BlInfoNote
import com.buildledger.core.designsystem.component.BlListScreen
import com.buildledger.core.designsystem.component.BlSectionHeader
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.designsystem.component.BlTextField
import com.buildledger.core.designsystem.component.blClickable
import com.buildledger.core.finance.BalanceStatus
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import com.buildledger.core.model.ReconciliationStatus
import com.buildledger.core.model.ReconciliationType
import com.buildledger.core.model.VerificationStatus
import com.buildledger.core.navigation.S075PaymentDetail
import com.buildledger.core.navigation.S082AccountLedgerDetail
import com.buildledger.core.navigation.S086PaymentDeleteConfirmDialog
import com.buildledger.core.navigation.S184SupplierDetail
import com.buildledger.core.ui.inr

private data class Decision(val issue: ReconciliationIssueEntity, val status: ReconciliationStatus)

/**
 * 079 — Unverified payments audit: open reconciliation findings and unverified payments. The owner verifies, resolves or
 * dismisses each with a note (`resolveIssue`), marks payments verified, or deletes a duplicate (086). Nothing is auto-corrected.
 */
@Composable
fun UnverifiedAuditScreen(nav: NavController, vm: LedgerViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    BlMessages(vm.messages, snack)
    val c = BlTheme.colors
    val issues = s.finance.ledger.issues
    val open = issues.filter { it.status == ReconciliationStatus.OPEN }
    val closed = issues.filter { it.status != ReconciliationStatus.OPEN }.sortedByDescending { it.resolvedAt ?: it.detectedAt }.take(10)
    val inIssues = open.flatMap { ids(it) }.toSet()
    val unverified = s.payments.filter { it.verification != VerificationStatus.VERIFIED && it.deletedAt == null && it.id !in s.reversed && it.id !in inIssues }
    var deciding by rememberSaveable { mutableStateOf<Pair<Long, ReconciliationStatus>?>(null) }; val decision = deciding?.let { (id, to) -> issues.firstOrNull { it.id == id }?.let { Decision(it, to) } }
    val pending = s.finance.workAccounts.filter { it.second.status == BalanceStatus.OVERPAID_PENDING }
    val unasked = pending.map { it.first.id }.filter { a -> open.none { it.type == ReconciliationType.OVERPAYMENT && it.workAccountId == a } }
    LaunchedEffect(unasked) { if (unasked.isNotEmpty()) vm.askAbout(unasked) }
    // A supplier who was paid ahead: the next bill uses it up, so there is nothing to decide, only to know.
    val ahead = s.finance.supplierAccounts.filter { it.second.status == BalanceStatus.OVERPAID_PENDING }
    BlListScreen(
        title = "Unverified audit", loading = !s.loaded, onBack = { nav.popBackStack() }, snackbar = snack,
        header = {
            Column(Modifier.padding(horizontal = BlSpace.page)) {
                if (s.finance.summary.unverifiedOverpayment.isPositive) {
                    HeroCard("Overpayment detected", s.finance.summary.unverifiedOverpayment.inr(), pending.joinToString(" ") { (a, sum) ->
                        "Account ${a.code} has ${sum.totalPaid.inr()} in payments against ${sum.totalCost.inr()} in recorded cost."
                    } + duplicateHint(s, open), accent = c.warning)
                }
            }
        },
    ) {
        if (s.loaded && open.isEmpty() && unverified.isEmpty() && ahead.isEmpty() && unasked.isEmpty()) item {
            BlEmptyState("verified", "Nothing to audit", "No open findings and no unverified payments. New findings appear here when payments look duplicated or exceed an account's cost.")
        }
        if (open.isNotEmpty()) item { BlSectionHeader("Open findings (${open.size})") }
        items(open, key = { "i${it.id}" }) { i -> IssueCard(i, s, nav, vm) { st -> deciding = i.id to st } }
        items(ahead, key = { "s${it.first.id}" }) { (supplier, sum) ->
            BlAlertBanner(stringResource(R.string.audit_supplier, supplier.name, sum.overpayment.inr()), stringResource(R.string.audit_supplier_body)) { nav.navigate(S184SupplierDetail(supplier.id)) }
        }
        if (unverified.isNotEmpty()) item { BlSectionHeader("Unverified payments (${unverified.size})", Modifier.padding(top = BlSpace.sm)) }
        items(unverified, key = { "p${it.id}" }) { p -> CandidateCard(p, null, s, nav, vm) }
        if (closed.isNotEmpty()) {
            item { BlSectionHeader("Decided", Modifier.padding(top = BlSpace.sm)) }
            items(closed, key = { "c${it.id}" }) { i ->
                BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(BlSpace.md), verticalSpacing = 2.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BlText("${i.type.label} · ${accountName(s, i)}", BlTheme.type.titleSm, Modifier.weight(1f).padding(end = BlSpace.sm), maxLines = 1)
                        BlBadge(i.status.label, tone = if (i.status == ReconciliationStatus.VERIFIED) BadgeTone.SUCCESS else BadgeTone.NEUTRAL)
                    }
                    BlText(listOfNotNull(i.resolvedAt?.let { IndianFormat.date(epochDayOf(it)) }, i.resolutionNote.ifBlank { null }).joinToString(" • "),
                        BlTheme.type.bodySm, color = c.onSurfaceSecondary)
                    if (!i.wentByItself) BlButton(stringResource(R.string.audit_again), style = BlButtonStyle.GHOST, height = 40.dp) { vm.resolveIssue(i.id, ReconciliationStatus.OPEN, "") {} }
                }
            }
        }
        item { BlInfoNote("Nothing here is corrected automatically. Each decision needs a note and is kept in the history.", icon = "info") }
    }
    decision?.let { d ->
        var note by rememberSaveable(d.issue.id) { mutableStateOf("") }
        // All three close the finding and take the warning away. What was paid stays as it is, so for an overpayment each says where the amount is afterwards.
        val over = d.issue.type == ReconciliationType.OVERPAYMENT; val stays = stringResource(R.string.audit_stays, Money(s.summary(d.issue.workAccountId ?: 0)?.overpayment?.paise ?: d.issue.amountPaise).inr(), accountName(s, d.issue))
        val (title, body, action) = when (d.status) {
            ReconciliationStatus.VERIFIED -> Triple("Verify as correct?", if (over) stays else "The payments are confirmed as correct and the finding is closed.", "Verify")
            ReconciliationStatus.RESOLVED -> Triple("Mark resolved?", "Use this after you have fixed the records (for example, deleted a duplicate or added missing work)." + if (over) " $stays" else "", "Resolve")
            else -> Triple("Dismiss finding?", "The finding is closed without a change. Explain why it is not a problem." + if (over) " $stays" else "", "Dismiss")
        }
        BlConfirmDialog(title, body, action, onConfirm = { vm.resolveIssue(d.issue.id, d.status, note) { deciding = null } }, onDismiss = { deciding = null },
            icon = if (d.status == ReconciliationStatus.VERIFIED) "verified" else "fact_check", destructive = false, confirmEnabled = note.isNotBlank(),
            extraContent = { BlTextField(note, { note = it }, label = "Note", required = true, placeholder = "What did you check?", singleLine = false) })
    }
}

private fun ids(i: ReconciliationIssueEntity): List<Long> = i.relatedPaymentIds.split(',').mapNotNull { it.trim().toLongOrNull() }

private fun accountName(s: LedgerSnapshot, i: ReconciliationIssueEntity) = s.account(i.workAccountId)?.let { "Account ${it.code}" } ?: "Project"

private fun duplicateHint(s: LedgerSnapshot, open: List<ReconciliationIssueEntity>): String {
    val dup = open.firstOrNull { it.type == ReconciliationType.DUPLICATE_PAYMENT } ?: return ""
    val p = ids(dup).mapNotNull(s::payment).maxByOrNull { it.id } ?: return ""
    return " Possible duplicate ${Money(p.amountPaise).inr()} ${p.mode.label.lowercase()} entry."
}

@Composable
private fun IssueCard(i: ReconciliationIssueEntity, s: LedgerSnapshot, nav: NavController, vm: LedgerViewModel, decide: (ReconciliationStatus) -> Unit) {
    val c = BlTheme.colors
    val related = ids(i).mapNotNull(s::payment)
    BlCard(Modifier.fillMaxWidth(), borderColor = c.warning, padding = PaddingValues(BlSpace.md)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = BlSpace.sm)) {
                BlText(i.type.label, BlTheme.type.titleSm)
                BlText("${accountName(s, i)} · found ${IndianFormat.date(epochDayOf(i.detectedAt))}", BlTheme.type.monoSm, color = c.onSurfaceSecondary,
                    modifier = Modifier.blClickable { i.workAccountId?.let { nav.navigate(S082AccountLedgerDetail(it)) } })
            }
            BlText(Money(i.amountPaise).inr(), BlTheme.type.monoSm, color = c.warning)
        }
        BlText(i.description, BlTheme.type.bodySm, color = c.onSurfaceSecondary)
        if (i.type == ReconciliationType.DUPLICATE_PAYMENT) {
            related.sortedBy { it.id }.forEachIndexed { n, p -> BlDivider(); CandidateCard(p, n + 1, s, nav, vm, flat = true) }
        } else if (i.type == ReconciliationType.OVERPAYMENT) {
            BlText(stringResource(R.string.audit_what_to_do), BlTheme.type.bodySm, color = c.onSurfaceSecondary)
            i.workAccountId?.let { a -> BlButton(stringResource(R.string.audit_correct), Modifier.fillMaxWidth(), style = BlButtonStyle.SECONDARY, icon = "edit") { nav.navigate(S082AccountLedgerDetail(a)) } }
        } else if (related.isNotEmpty()) {
            BlText("${related.size} payment${if (related.size == 1) "" else "s"} on this account. Open the account ledger to check them.", BlTheme.type.bodySm, color = c.onSurfaceSecondary)
        }
        BlDivider()
        Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.xs)) {
            BlButton("Verify", Modifier.weight(1f), style = BlButtonStyle.SECONDARY) { decide(ReconciliationStatus.VERIFIED) }
            BlButton("Resolve", Modifier.weight(1f), style = BlButtonStyle.SECONDARY) { decide(ReconciliationStatus.RESOLVED) }
            BlButton("Dismiss", Modifier.weight(1f), style = BlButtonStyle.OUTLINED) { decide(ReconciliationStatus.DISMISSED) }
        }
    }
}

/** A payment to check: "Duplicate Candidate #2" in a finding, or an unverified payment. */
@Composable
private fun CandidateCard(p: PaymentEntity, number: Int?, s: LedgerSnapshot, nav: NavController, vm: LedgerViewModel, flat: Boolean = false) {
    val c = BlTheme.colors
    val deleted = p.deletedAt != null
    val content: @Composable () -> Unit = {
        Row(Modifier.heightIn(min = 48.dp).blClickable { nav.navigate(S075PaymentDetail(p.id)) }, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = BlSpace.sm)) {
                BlText(if (number != null) "Duplicate Candidate #$number" else "${s.accountShort(p)} — ${s.payee(p).ifBlank { s.accountLabel(p) }}", BlTheme.type.titleSm, maxLines = 1)
                BlText(listOf(IndianFormat.date(p.epochDay), p.mode.label, s.accountShort(p), p.verification.label.takeIf { p.verification != VerificationStatus.VERIFIED })
                    .filterNotNull().joinToString(" • "), BlTheme.type.monoSm, color = c.onSurfaceSecondary, maxLines = 1)
            }
            BlText(Money(p.amountPaise).inr(), BlTheme.type.monoSm, color = if (deleted) c.onSurfaceMuted else c.warning)
        }
        when {
            deleted -> BlBadge("Deleted")
            p.id in s.reversed -> BlBadge("Reversed")
            else -> Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
                if (p.verification != VerificationStatus.VERIFIED) BlButton("Mark Verified", Modifier.weight(1f), style = BlButtonStyle.SECONDARY) { vm.setVerified(p.id, true) }
                BlButton(if (number != null) "Remove Duplicate" else "Delete", Modifier.weight(1f), horizontalPadding = BlSpace.md) { nav.navigate(S086PaymentDeleteConfirmDialog(p.id)) }
            }
        }
    }
    if (flat) Column(verticalArrangement = Arrangement.spacedBy(BlSpace.sm)) { content() }
    else BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(BlSpace.md)) { content() }
}

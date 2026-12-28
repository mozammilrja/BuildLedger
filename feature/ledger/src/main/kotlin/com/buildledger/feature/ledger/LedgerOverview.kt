package com.buildledger.feature.ledger

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.wrapContentHeight
import com.buildledger.core.designsystem.component.blClickable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BadgeTone
import com.buildledger.core.designsystem.component.BlAlertBanner
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlDivider
import com.buildledger.core.designsystem.component.BlEmptyState
import com.buildledger.core.designsystem.component.BlIcon
import com.buildledger.core.designsystem.component.BlIconButton
import com.buildledger.core.designsystem.component.BlNavRow
import com.buildledger.core.designsystem.component.BlOverline
import com.buildledger.core.designsystem.component.BlScreen
import com.buildledger.core.designsystem.component.BlSectionHeader
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.finance.BalanceStatus
import com.buildledger.core.model.Money
import com.buildledger.core.model.PaymentType
import com.buildledger.core.model.ReconciliationStatus
import com.buildledger.core.model.sumOfMoney
import com.buildledger.core.navigation.S011AllProjects
import com.buildledger.core.navigation.S072AllTransactionsList
import com.buildledger.core.navigation.S073AddPayment
import com.buildledger.core.navigation.S075PaymentDetail
import com.buildledger.core.navigation.S076AdvancePaymentsList
import com.buildledger.core.navigation.S078OutstandingBalancesList
import com.buildledger.core.navigation.S079UnverifiedPaymentsAudit
import com.buildledger.core.navigation.S080PaymentMethodBreakdown
import com.buildledger.core.navigation.S081CashFlowTimeline
import com.buildledger.core.navigation.S085LedgerFilterSheet
import com.buildledger.core.navigation.S087BudgetVsActualComparison
import com.buildledger.core.navigation.S088RetentionHoldbackList
import com.buildledger.core.navigation.S091ExpensesList
import com.buildledger.core.navigation.S096FixedContractsList
import com.buildledger.core.navigation.S295WagesToPay
import com.buildledger.core.ui.SummaryCell
import com.buildledger.core.ui.inr

/** 071 — Ledger overview (bottom nav: Ledger). Project totals from the engine; overpayment kept apart from dues. */
@Composable
fun LedgerOverviewScreen(nav: NavController, vm: LedgerViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val c = BlTheme.colors
    val sum = s.finance.summary
    BlScreen(
        title = "Ledger", loading = !s.loaded,
        subtitle = listOfNotNull(s.project?.name, "Offline").joinToString(" • "),
        actions = {
            BlIconButton("tune", "Filter transactions") { nav.navigate(S085LedgerFilterSheet) }
            BlIconButton("add", "Add payment", primary = true) { nav.navigate(S073AddPayment()) }
        },
    ) {
        if (s.loaded && s.project == null) {
            BlEmptyState("account_balance_wallet", "No active project", "Create or open a project to record payments and see its ledger.",
                primaryAction = "Open projects", onPrimary = { nav.navigate(S011AllProjects) })
            return@BlScreen
        }
        BlCard(Modifier.fillMaxWidth()) {
            BlOverline("Total construction cost")
            BlText(sum.totalCost.inr(), BlTheme.type.displayLgMobile, maxLines = 1)
            BlDivider()
            Row(Modifier.fillMaxWidth()) {
                SummaryCell("Paid", sum.totalPaid.inr(), Modifier.weight(1f), color = c.success)
                SummaryCell("Dues", sum.grossDues.inr(), Modifier.weight(1f))
                SummaryCell("Net difference", sum.netDifference.inr(), Modifier.weight(1f))
            }
            if (sum.verifiedCredit.isPositive) BlText("Verified credit ${sum.verifiedCredit.inr()} is kept on its own account, not deducted from dues. " + stringResource(R.string.audit_open),
                BlTheme.type.bodySm, Modifier.fillMaxWidth().heightIn(min = 48.dp).blClickable { nav.navigate(S079UnverifiedPaymentsAudit) }.wrapContentHeight(), color = c.onSurfaceSecondary)
        }
        val pending = s.finance.workAccounts.filter { it.second.status == BalanceStatus.OVERPAID_PENDING }
        val openIssues = s.finance.ledger.issues.count { it.status == ReconciliationStatus.OPEN }
        if (sum.unverifiedOverpayment.isPositive) {
            BlAlertBanner("${sum.unverifiedOverpayment.inr()} Unverified Overpayment",
                "Tap to audit " + pending.joinToString(", ") { "Account ${it.first.code}" } + if (s.duplicateFlagged.isNotEmpty()) " (possible duplicate entry)" else "",
                tone = BadgeTone.WARNING, onClick = { nav.navigate(S079UnverifiedPaymentsAudit) })
        } else if (openIssues > 0) {
            BlAlertBanner("$openIssues item${if (openIssues == 1) "" else "s"} to audit", "Possible duplicates or mismatches are waiting for your decision.",
                tone = BadgeTone.WARNING, onClick = { nav.navigate(S079UnverifiedPaymentsAudit) })
        }
        val dueAccounts = s.finance.summary.accounts.count { it.outstanding.isPositive }
        val advances = remember(s.payments) { effective(s.payments).filter { it.type == PaymentType.ADVANCE }.sumOfMoney { Money(it.amountPaise) } }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(BlSpace.md)) {
            LedgerTile("pending_actions", "Dues (${sum.grossDues.inr()})", "$dueAccounts account${if (dueAccounts == 1) "" else "s"} pending", Modifier.weight(1f)) {
                nav.navigate(S078OutstandingBalancesList)
            }
            LedgerTile("payments", "Advances", "${advances.inr()} issued", Modifier.weight(1f)) { nav.navigate(S076AdvancePaymentsList) }
        }
        Column(verticalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
            BlSectionHeader("Recent Transactions", action = "View All", onAction = { nav.navigate(S072AllTransactionsList) })
            val recent = s.payments.take(5)
            if (s.loaded && recent.isEmpty()) BlText("No payments recorded yet. Use + to log the first one.", BlTheme.type.bodyMd, color = c.onSurfaceSecondary)
            recent.forEach { p -> TransactionRow(p, s) { nav.navigate(S075PaymentDetail(p.id)) } }
        }
        Column(verticalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
            BlSectionHeader("Ledger tools")
            BlCard(Modifier.fillMaxWidth(), verticalSpacing = 0.dp) {
                BlNavRow(stringResource(R.string.ledger_wages), icon = "groups", subtitle = stringResource(R.string.ledger_wages_hint)) { nav.navigate(S295WagesToPay) }
                BlNavRow("Payment methods", icon = "pie_chart") { nav.navigate(S080PaymentMethodBreakdown) }
                BlNavRow("Cash flow timeline", icon = "bar_chart") { nav.navigate(S081CashFlowTimeline) }
                BlNavRow("Budget vs actual", icon = "trending_up") { nav.navigate(S087BudgetVsActualComparison) }
                BlNavRow("Retention & holdbacks", icon = "lock_clock") { nav.navigate(S088RetentionHoldbackList) }
                BlNavRow("Site expenses", icon = "receipt_long") { nav.navigate(S091ExpensesList) }
                BlNavRow("Contracts", icon = "handshake") { nav.navigate(S096FixedContractsList) }
            }
        }
    }
}

@Composable
private fun LedgerTile(icon: String, title: String, caption: String, modifier: Modifier, onClick: () -> Unit) {
    BlCard(modifier.heightIn(min = 88.dp), onClick = onClick, verticalSpacing = BlSpace.xs) {
        BlIcon(icon, size = 22.dp)
        BlText(title, BlTheme.type.titleSm, maxLines = 1)
        BlText(caption, BlTheme.type.bodySm, color = BlTheme.colors.onSurfaceSecondary, maxLines = 1)
    }
}

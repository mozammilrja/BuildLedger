package com.buildledger.feature.ledger

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.buildledger.core.designsystem.component.BlTabPage
import com.buildledger.core.ui.lockAwareDialog
import com.buildledger.core.navigation.S071LedgerOverview
import com.buildledger.core.navigation.S072AllTransactionsList
import com.buildledger.core.navigation.S073AddPayment
import com.buildledger.core.navigation.S074EditPayment
import com.buildledger.core.navigation.S075PaymentDetail
import com.buildledger.core.navigation.S076AdvancePaymentsList
import com.buildledger.core.navigation.S077AddAdvancePayment
import com.buildledger.core.navigation.S078OutstandingBalancesList
import com.buildledger.core.navigation.S079UnverifiedPaymentsAudit
import com.buildledger.core.navigation.S080PaymentMethodBreakdown
import com.buildledger.core.navigation.S081CashFlowTimeline
import com.buildledger.core.navigation.S082AccountLedgerDetail
import com.buildledger.core.navigation.S083SettleAccountBalance
import com.buildledger.core.navigation.S084PaymentReceiptPreview
import com.buildledger.core.navigation.S085LedgerFilterSheet
import com.buildledger.core.navigation.S086PaymentDeleteConfirmDialog
import com.buildledger.core.navigation.S087BudgetVsActualComparison
import com.buildledger.core.navigation.S088RetentionHoldbackList
import com.buildledger.core.navigation.S089PaymentValidationErrorState
import com.buildledger.core.navigation.S090PaymentSuccessState


/** Ledger screens 071–090. */
fun NavGraphBuilder.ledgerGraph(nav: NavController) {
    composable<S071LedgerOverview> { BlTabPage { LedgerOverviewScreen(nav) } }
    composable<S072AllTransactionsList> { AllTransactionsScreen(nav, it) }
    composable<S073AddPayment> { PaymentFormScreen(nav, editing = false) }
    composable<S074EditPayment> { PaymentFormScreen(nav, editing = true) }
    composable<S075PaymentDetail> { PaymentDetailScreen(nav, it.toRoute<S075PaymentDetail>().paymentId) }
    composable<S076AdvancePaymentsList> { AdvancePaymentsScreen(nav) }
    composable<S077AddAdvancePayment> { AddAdvanceScreen(nav) }
    composable<S078OutstandingBalancesList> { OutstandingBalancesScreen(nav) }
    composable<S079UnverifiedPaymentsAudit> { UnverifiedAuditScreen(nav) }
    composable<S080PaymentMethodBreakdown> { PaymentMethodsScreen(nav) }
    composable<S081CashFlowTimeline> { CashFlowScreen(nav) }
    composable<S082AccountLedgerDetail> { AccountLedgerScreen(nav) }
    composable<S083SettleAccountBalance> { SettleBalanceScreen(nav) }
    composable<S084PaymentReceiptPreview> { PaymentReceiptScreen(nav) }
    lockAwareDialog<S085LedgerFilterSheet> { LedgerFilterSheet(nav) }
    lockAwareDialog<S086PaymentDeleteConfirmDialog> { PaymentDeleteDialog(nav, it.toRoute<S086PaymentDeleteConfirmDialog>().paymentId) }
    composable<S087BudgetVsActualComparison> { BudgetVsActualScreen(nav) }
    composable<S088RetentionHoldbackList> { RetentionScreen(nav) }
    composable<S089PaymentValidationErrorState> { PaymentValidationState(nav) }
    composable<S090PaymentSuccessState> { PaymentSuccessState(nav) }
}

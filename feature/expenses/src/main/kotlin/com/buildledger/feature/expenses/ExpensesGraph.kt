package com.buildledger.feature.expenses

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.buildledger.core.ui.lockAwareDialog
import com.buildledger.core.navigation.S091ExpensesList
import com.buildledger.core.navigation.S092AddExpense
import com.buildledger.core.navigation.S093EditExpense
import com.buildledger.core.navigation.S094ExpenseDetail
import com.buildledger.core.navigation.S095ExpenseCategoriesBreakdown
import com.buildledger.core.navigation.S096FixedContractsList
import com.buildledger.core.navigation.S097AddFixedContract
import com.buildledger.core.navigation.S098ContractDetail
import com.buildledger.core.navigation.S099EditContract
import com.buildledger.core.navigation.S100ContractMilestonesList
import com.buildledger.core.navigation.S101ExtraWorkVariationOrder
import com.buildledger.core.navigation.S102AddVariationOrder
import com.buildledger.core.navigation.S103ExpenseFilterSheet
import com.buildledger.core.navigation.S104ContractTerminationDialog
import com.buildledger.core.navigation.S105ExpenseEmptyState


fun NavGraphBuilder.expensesGraph(nav: NavController) {
    composable<S091ExpensesList> { entry -> ExpensesListScreen(nav, entry) }
    composable<S092AddExpense> { ExpenseFormScreen(nav, editing = false) }
    composable<S093EditExpense> { ExpenseFormScreen(nav, editing = true) }
    composable<S094ExpenseDetail> { ExpenseDetailScreen(nav, it.toRoute<S094ExpenseDetail>().expenseId) }
    composable<S095ExpenseCategoriesBreakdown> { ExpenseBreakdownScreen(nav) }
    composable<S096FixedContractsList> { ContractsListScreen(nav) }
    composable<S097AddFixedContract> { ContractFormScreen(nav, editing = false) }
    composable<S098ContractDetail> { ContractDetailScreen(nav, it.toRoute<S098ContractDetail>().contractId) }
    composable<S099EditContract> { ContractFormScreen(nav, editing = true) }
    composable<S100ContractMilestonesList> { MilestonesScreen(nav, it.toRoute<S100ContractMilestonesList>().contractId) }
    composable<S101ExtraWorkVariationOrder> { VariationOrdersScreen(nav, it.toRoute<S101ExtraWorkVariationOrder>().accountId) }
    composable<S102AddVariationOrder> { AddVariationOrderScreen(nav, it.toRoute<S102AddVariationOrder>().accountId) }
    lockAwareDialog<S103ExpenseFilterSheet> { ExpenseFilterSheet(nav) }
    lockAwareDialog<S104ContractTerminationDialog> { ContractTerminationDialog(nav, it.toRoute<S104ContractTerminationDialog>().contractId) }
    composable<S105ExpenseEmptyState> { ExpenseEmptyScreen(nav) }
}

package com.buildledger.feature.work

import androidx.compose.runtime.remember
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.buildledger.core.designsystem.component.BlTabPage
import com.buildledger.core.navigation.S026AllConstructionWork
import com.buildledger.core.navigation.S027WorkCategoryGrid
import com.buildledger.core.navigation.S028CustomWorkCategory
import com.buildledger.core.navigation.S029CreateWorkAccount
import com.buildledger.core.navigation.S030PricingMethodSelection
import com.buildledger.core.navigation.S031WorkOverview
import com.buildledger.core.navigation.S032WorkAttendanceTab
import com.buildledger.core.navigation.S033WorkMeasurementsTab
import com.buildledger.core.navigation.S034WorkMaterialsTab
import com.buildledger.core.navigation.S035WorkPaymentsTab
import com.buildledger.core.navigation.S036WorkProgressTab
import com.buildledger.core.navigation.S037WorkPhotosTab
import com.buildledger.core.navigation.S038WorkDocumentsTab
import com.buildledger.core.navigation.S039WorkHistoryTab
import com.buildledger.core.navigation.S040EditWorkAccount
import com.buildledger.core.navigation.S297WorkByCategory
import com.buildledger.core.navigation.S298WorkCategory

/** Registers this feature's screens (026–040). */
fun NavGraphBuilder.workGraph(nav: NavController) {
    composable<S026AllConstructionWork> { BlTabPage { AllConstructionWorkScreen(nav) } }
    composable<S027WorkCategoryGrid> { WorkCategoryGridScreen(nav) }
    composable<S028CustomWorkCategory> { CustomWorkCategoryScreen(nav) }
    composable<S029CreateWorkAccount> { CreateWorkAccountScreen(nav, it) }
    composable<S030PricingMethodSelection> { entry ->
        // 030 edits the form it was opened from (029 or 040), so it shares that entry's ViewModel.
        val parent = remember(entry) { nav.previousBackStackEntry?.takeIf { it.destination.hasRoute<S029CreateWorkAccount>() || it.destination.hasRoute<S040EditWorkAccount>() } }
        PricingMethodSelectionScreen(nav, if (parent != null) hiltViewModel(parent) else hiltViewModel())
    }
    composable<S031WorkOverview> { WorkOverviewScreen(nav) }
    composable<S032WorkAttendanceTab> { WorkAttendanceTabScreen(nav) }
    composable<S033WorkMeasurementsTab> { WorkMeasurementsTabScreen(nav) }
    composable<S034WorkMaterialsTab> { WorkMaterialsTabScreen(nav) }
    composable<S035WorkPaymentsTab> { WorkPaymentsTabScreen(nav) }
    composable<S036WorkProgressTab> { WorkProgressTabScreen(nav) }
    composable<S037WorkPhotosTab> { WorkPhotosTabScreen(nav) }
    composable<S038WorkDocumentsTab> { WorkDocumentsTabScreen(nav) }
    composable<S039WorkHistoryTab> { WorkHistoryTabScreen(nav) }
    composable<S040EditWorkAccount> { EditWorkAccountScreen(nav, it) }
    composable<S297WorkByCategory> { WorkByCategoryScreen(nav) }
    composable<S298WorkCategory> { WorkCategoryScreen(nav, it.toRoute<S298WorkCategory>().categoryId) }
}

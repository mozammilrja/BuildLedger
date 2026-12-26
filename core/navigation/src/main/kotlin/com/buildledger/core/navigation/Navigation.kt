package com.buildledger.core.navigation

import androidx.navigation.NavController
import androidx.navigation.NavGraph.Companion.findStartDestination

/** Bottom-navigation roots (design handover §4): Home, Work, Ledger, Tools, More. */
enum class TopLevel(val label: String, val icon: String, val route: Any) {
    HOME("Home", "home", S006HomeDashboardDark),
    WORK("Work", "construction", S026AllConstructionWork),
    LEDGER("Ledger", "account_balance_wallet", S071LedgerOverview),
    TOOLS("Tools", "calculate", S106CalculatorsMeasurementHub),
    MORE("More", "apps", S246MoreSettingsHub),
}

/** Switches bottom-nav tab, restoring that tab's back stack (standard multi-back-stack behaviour). */
fun NavController.navigateTopLevel(top: TopLevel) {
    // Home lies under everything else: going there means leaving what is on top of it. Restoring "the state of Home" instead would bring back exactly the
    // screen being left when it was opened from Home itself (Attend, View all), so the Home tab seemed to do nothing (up to 2.0.0).
    if (top == TopLevel.HOME) { if (!popBackStack(top.route, inclusive = false, saveState = true)) navigate(top.route) { popUpTo(graph.findStartDestination().id); launchSingleTop = true }; return }
    navigate(top.route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

/** Navigates and removes the current screen (e.g. after saving a form, go to the created record's detail). */
fun NavController.navigateReplacing(route: Any) {
    val current = currentBackStackEntry?.destination?.id
    navigate(route) { if (current != null) popUpTo(current) { inclusive = true } }
}

/**
 * Screens whose approved design shows the bottom navigation, with the highlighted tab
 * (extracted from the HTML by scripts/extract_bottom_nav.py → docs/bottom_nav_map.csv).
 */
val BOTTOM_NAV_SCREENS: Map<kotlin.reflect.KClass<*>, TopLevel> = mapOf(
    S006HomeDashboardDark::class to TopLevel.HOME,
    S006HomeDashboardLight::class to TopLevel.HOME,
    S007EmptyDashboard::class to TopLevel.HOME,
    S011AllProjects::class to TopLevel.WORK,
    S026AllConstructionWork::class to TopLevel.WORK,
    S041AllWorkersContractors::class to TopLevel.WORK,
    S056DailyAttendanceSheet::class to TopLevel.WORK,
    S071LedgerOverview::class to TopLevel.LEDGER,
    S106CalculatorsMeasurementHub::class to TopLevel.TOOLS,
    S246MoreSettingsHub::class to TopLevel.MORE,
)

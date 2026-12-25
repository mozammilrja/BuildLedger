package com.buildledger.app

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.buildledger.core.designsystem.BlMotion
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.LocalReduceMotion
import com.buildledger.core.designsystem.component.BlBottomNav
import com.buildledger.core.designsystem.component.BlNavItem
import com.buildledger.core.designsystem.component.BlNavRail
import com.buildledger.core.designsystem.component.BlWindow
import com.buildledger.core.navigation.BOTTOM_NAV_SCREENS
import com.buildledger.core.navigation.S001SplashScreen
import com.buildledger.core.navigation.S006HomeDashboardDark
import com.buildledger.core.navigation.S206PhotosDocumentsVault
import com.buildledger.core.navigation.S270SimpleMoney
import com.buildledger.core.navigation.S271SimpleMore
import com.buildledger.core.navigation.TopLevel
import com.buildledger.core.navigation.navigateTopLevel
import com.buildledger.feature.calculators.calculatorsGraph
import com.buildledger.feature.dashboard.dashboardGraph
import com.buildledger.feature.expenses.expensesGraph
import com.buildledger.feature.importer.importerGraph
import com.buildledger.feature.ledger.ledgerGraph
import com.buildledger.feature.materials.materialsGraph
import com.buildledger.feature.onboarding.onboardingGraph
import com.buildledger.feature.plan.planGraph
import com.buildledger.feature.projects.projectsGraph
import com.buildledger.feature.reports.reportsGraph
import com.buildledger.feature.settings.settingsGraph
import com.buildledger.feature.site.siteGraph
import com.buildledger.feature.tiles.tilesGraph
import com.buildledger.feature.vault.vaultGraph
import com.buildledger.feature.work.workGraph
import com.buildledger.feature.workforce.workforceGraph

/** Simple Mode has four places and nothing else at the bottom. */
private val SIMPLE_TABS: List<Pair<BlNavItem, Any>> = listOf(BlNavItem("home", "Home", "home") to S006HomeDashboardDark, BlNavItem("money", "Money", "account_balance_wallet") to S270SimpleMoney,
    BlNavItem("photos", "Photos", "photo_library") to S206PhotosDocumentsVault, BlNavItem("more", "More", "apps") to S271SimpleMore)
private val NAV_ITEMS = TopLevel.entries.map { BlNavItem(it.name, it.label, it.icon) }

/** Bottom nav shows only on screens whose design includes it, with the design's highlighted tab. */
private fun NavDestination.topLevel(): TopLevel? = BOTTOM_NAV_SCREENS.entries.firstOrNull { hasRoute(it.key) }?.value

@Composable
fun AppNavHost(startOnboarding: Boolean, simple: Boolean = false, debugRoute: Any? = null, nav: NavHostController = rememberNavController()) {
    val entry by nav.currentBackStackEntryAsState()
    val top = entry?.destination?.topLevel(); val still = LocalReduceMotion.current
    // Debug builds only (release DebugRoutes always yields null): open a screen directly for verification. The back stack
    // is reset to the start screen first so earlier verification screens or dialogs can't remain on top.
    androidx.compose.runtime.LaunchedEffect(debugRoute) {
        val route = debugRoute ?: return@LaunchedEffect
        runCatching { nav.navigate(route) { popUpTo(nav.graph.startDestinationId) { inclusive = false } } }
            .onSuccess { DebugRoutes.log("navigated ${route::class.simpleName}") }
            .onFailure { DebugRoutes.log("failed ${route::class.simpleName}: ${it.message}", error = true) }
    }
    val simpleTab = if (simple) entry?.destination?.let { d -> SIMPLE_TABS.firstOrNull { d.hasRoute(it.second::class) } } else null
    val tabs = if (simple) SIMPLE_TABS.map { it.first } else NAV_ITEMS; val selected = if (simple) simpleTab?.first?.key else top?.name
    val open: (BlNavItem) -> Unit = { item -> if (simple) nav.navigate(SIMPLE_TABS.first { it.first.key == item.key }.second) { popUpTo(S006HomeDashboardDark) { inclusive = false }; launchSingleTop = true } else nav.navigateTopLevel(TopLevel.valueOf(item.key)) }
    val side = BlWindow.sideNavigation
    // Always the same tree, whatever the shape of the window: turning the phone must not throw away what is open or typed.
    Row(Modifier.fillMaxSize().background(BlTheme.colors.background).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
        if (side && selected != null) BlNavRail(tabs, selected, open)
        Column(Modifier.weight(1f)) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
            NavHost(
                navController = nav,
                startDestination = if (startOnboarding) S001SplashScreen else S006HomeDashboardDark,
                enterTransition = { if (still) EnterTransition.None else fadeIn(tween(BlMotion.ENTER_MS)) },
                exitTransition = { if (still) ExitTransition.None else fadeOut(tween(BlMotion.EXIT_MS)) },
            ) {
                onboardingGraph(nav)
                dashboardGraph(nav)
                projectsGraph(nav)
                workGraph(nav)
                workforceGraph(nav)
                ledgerGraph(nav)
                expensesGraph(nav)
                calculatorsGraph(nav)
                tilesGraph(nav)
                materialsGraph(nav)
                siteGraph(nav)
                vaultGraph(nav)
                importerGraph(nav)
                reportsGraph(nav)
                settingsGraph(nav)
                planGraph(nav)
            }
            }
            if (!side && selected != null) BlBottomNav(tabs, selected, open)
        }
    }
}

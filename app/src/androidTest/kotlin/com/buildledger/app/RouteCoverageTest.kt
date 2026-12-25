package com.buildledger.app

import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.ComposeNavigator
import androidx.navigation.compose.DialogNavigator
import androidx.navigation.createGraph
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.buildledger.core.navigation.ALL_ROUTE_CLASSES
import com.buildledger.core.navigation.S006HomeDashboardDark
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Navigation coverage.
 * - [everyDesignScreenIsRegistered]: all 261 design screens must be destinations (final acceptance; never weakened).
 * - [deliveredScreensStayRegistered]: screens already delivered must stay registered, so a regression fails at once even
 *   while later batches are still in progress. Extend [DELIVERED] after each batch.
 */
@RunWith(AndroidJUnit4::class)
class RouteCoverageTest {
    private fun missing(routes: List<kotlin.reflect.KClass<*>>): List<String?> {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        var result: List<String?> = emptyList()
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val nav = NavHostController(context).apply {
                navigatorProvider.addNavigator(ComposeNavigator())
                navigatorProvider.addNavigator(DialogNavigator())
            }
            val graph = nav.createGraph(startDestination = S006HomeDashboardDark) {
                onboardingGraph(nav); dashboardGraph(nav); projectsGraph(nav); workGraph(nav); workforceGraph(nav)
                ledgerGraph(nav); expensesGraph(nav); calculatorsGraph(nav); tilesGraph(nav); materialsGraph(nav)
                siteGraph(nav); vaultGraph(nav); importerGraph(nav); reportsGraph(nav); settingsGraph(nav); planGraph(nav)
            }
            result = routes.filter { route -> (0 until graph.nodes.size()).none { graph.nodes.valueAt(it).hasRoute(route) } }.map { it.simpleName }
        }
        return result
    }

    @Test
    fun everyDesignScreenIsRegistered() {
        assertEquals(261, ALL_ROUTE_CLASSES.size)
        val m = missing(ALL_ROUTE_CLASSES)
        assertTrue("Unregistered screens (${m.size}): $m", m.isEmpty())
    }

    @Test
    fun everyAddedScreenIsRegistered_withItsOwnNumber() {
        val m = missing(com.buildledger.core.navigation.ADDED_ROUTE_CLASSES)
        assertTrue("Unregistered screens: $m", m.isEmpty())
        val numbers = com.buildledger.core.navigation.ADDED_ROUTE_CLASSES.map { it.simpleName!!.substring(1, 4).toInt() }
        assertEquals((261 until 261 + numbers.size).toList(), numbers)
    }

    @Test
    fun deliveredScreensStayRegistered() {
        val delivered = ALL_ROUTE_CLASSES.filter { cls -> cls.simpleName!!.substring(1, 4).toInt() in DELIVERED }
        val m = missing(delivered)
        assertTrue("Delivered screens no longer registered: $m", m.isEmpty())
    }

    companion object {
        /** Screen ids delivered so far (updated per batch). */
        val DELIVERED: Set<Int> = (1..260).toSet()
    }
}

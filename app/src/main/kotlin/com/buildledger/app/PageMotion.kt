package com.buildledger.app

import androidx.activity.BackEventCompat
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.unveilIn
import androidx.compose.animation.veilOut
import androidx.compose.ui.graphics.Color
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import com.buildledger.core.designsystem.BlMotion
import com.buildledger.core.navigation.S001SplashScreen

private typealias Pages = AnimatedContentTransitionScope<NavBackStackEntry>

/**
 * How one page gives way to another. A page that is opened comes in from the right over the one before, which moves a little to the left and gets darker; going back is
 * the same in reverse. With the back gesture the page follows the finger, to whichever side it goes, and returns if it is let go early. The tabs lie beside each other, so
 * there the new page simply appears, and the menu stays where it is.
 *
 * [still]: the user wants no movement. [shade]: how dark a covered page gets. [tab]: the tab of a page that has the menu. [first]: whether a page is the first one of its tab.
 */
internal class PageMotion(private val still: Boolean, private val shade: Color, private val tab: (NavDestination) -> String?, private val first: (NavDestination) -> Boolean) {
    private fun <T> run(by: Easing = BlMotion.PAGE) = tween<T>(BlMotion.PAGE_MS, easing = by)
    /** From one tab to another, and away from the splash screen. [tapped]: also to the beginning of the same tab, which only the menu does. */
    private fun Pages.beside(tapped: Boolean = false): Boolean { val from = tab(initialState.destination); val to = tab(targetState.destination)
        return from != null && to != null && (from != to || tapped && first(targetState.destination)) || initialState.destination.hasRoute<S001SplashScreen>() }

    fun opens(p: Pages): EnterTransition = if (still) EnterTransition.None else if (p.beside(tapped = true)) fadeIn(tween(BlMotion.ENTER_MS)) else slideInHorizontally(run()) { it }
    /** Stays where it is until the new page of another tab is there. */
    fun isCovered(p: Pages): ExitTransition = if (still) ExitTransition.None else if (p.beside(tapped = true)) with(p) { ExitTransition.KeepUntilTransitionsFinished } else slideOutHorizontally(run()) { -it / 4 } + veilOut(run(), shade)
    fun isUncovered(p: Pages): EnterTransition = if (still || p.beside()) EnterTransition.None else slideInHorizontally(run()) { -it / 4 } + unveilIn(run(), shade)
    fun leaves(p: Pages): ExitTransition = if (still) ExitTransition.None else if (p.beside()) fadeOut(tween(BlMotion.ENTER_MS)) else slideOutHorizontally(run()) { it }

    // As far as the finger went, no more and no less: that is what the even speed is for.
    fun isUncoveredByFinger(edge: Int): EnterTransition = if (still) EnterTransition.None else slideInHorizontally(run(LinearEasing)) { if (edge == BackEventCompat.EDGE_RIGHT) it / 4 else -it / 4 } + unveilIn(run(LinearEasing), shade)
    fun followsFinger(edge: Int): ExitTransition = if (still) ExitTransition.None else slideOutHorizontally(run(LinearEasing)) { if (edge == BackEventCompat.EDGE_RIGHT) -it else it }
}

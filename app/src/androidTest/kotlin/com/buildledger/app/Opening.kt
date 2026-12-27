package com.buildledger.app

import android.content.Context
import android.content.Intent
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.buildledger.core.navigation.S256CurrencyNumberFormat
import com.buildledger.core.navigation.S258AboutBuildledger
import kotlin.reflect.KClass

/** The page still shows only the shape of what is coming, or says that it is making something. */
internal fun ComposeTestRule.stillLoading(): Boolean {
    fun busy(n: SemanticsNode): Boolean = (n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() + n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }).any { t -> BUSY.any { it in t } } || n.children.any(::busy)
    return onAllNodes(isRoot()).fetchSemanticsNodes(atLeastOneRootRequired = false).any(::busy)
}
private val BUSY = listOf("Loading", "Building report", "Generating report", "Rendering", "Making the")

/** A test that waits in vain for something says what was on the screen instead. */
internal fun ComposeTestRule.orSaysWhatIsThere(what: String, wait: () -> Unit) { try { wait() } catch (e: Throwable) {
    fun words(n: SemanticsNode): List<String> = n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() + n.children.flatMap(::words)
    throw AssertionError("$what isn't there, but: ${onAllNodes(isRoot()).fetchSemanticsNodes(atLeastOneRootRequired = false).flatMap(::words)}", e) } }

/** Waits until the records are there. A page that never gets that far is not an error here: what is checked next will show it. */
internal fun ComposeTestRule.untilLoaded(most: Long = 5_000) { val end = System.currentTimeMillis() + most; while (runCatching { stillLoading() }.getOrDefault(true) && System.currentTimeMillis() < end) { Thread.sleep(40); runCatching { waitForIdle() } } }

/** For a test that presses every button and must not end up in the camera or another app. The small activities with which a test closes the app are let through: without them closing takes 45 seconds. */
internal fun Intent.isOurs() = component?.className == MainActivity::class.java.name || component?.className?.startsWith("androidx.test.") == true

private var last: KClass<*>? = null

/** Opens a screen anew, also when it is the one that is open already, and returns as soon as the app has gone there. Its content may still be loading. */
internal fun ActivityScenario<MainActivity>.openAnew(ui: ComposeTestRule, screen: KClass<*>, args: String, /** Without the small screen in between, unless it is the same one again. */ quick: Boolean = false) {
    if (quick && last != null && screen != last) { go(screen, args, ui); return }
    // The same screen twice in a row counts as one request, so a small one without data goes in between.
    go(listOf<KClass<*>>(S256CurrencyNumberFormat::class, S258AboutBuildledger::class).first { it != screen && it != last }, "{}", ui); go(screen, args, ui)
}

private fun ActivityScenario<MainActivity>.go(screen: KClass<*>, args: String, ui: ComposeTestRule) {
    val before = DebugRoutes.opened; val ctx = ApplicationProvider.getApplicationContext<Context>(); val end = System.currentTimeMillis() + 15_000; last = screen // the first start after installing is slow
    onActivity { it.startActivity(Intent(ctx, MainActivity::class.java).putExtra("bl_route", screen.simpleName).putExtra("bl_args", args)) }
    // In a test the screen is only drawn anew while the rule waits for it.
    while (DebugRoutes.opened == before) { check(System.currentTimeMillis() < end) { "${screen.simpleName} was not opened" }; runCatching { ui.waitForIdle() } }
}

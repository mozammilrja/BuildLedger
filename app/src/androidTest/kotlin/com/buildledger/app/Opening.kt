package com.buildledger.app

import android.content.Context
import android.content.Intent
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.buildledger.core.navigation.S256CurrencyNumberFormat
import com.buildledger.core.navigation.S258AboutBuildledger
import kotlin.reflect.KClass

private var last: KClass<*>? = null

/** Opens a screen anew, also when it is the one that is open already, and returns as soon as the app has gone there. Its content may still be loading. */
internal fun ActivityScenario<MainActivity>.openAnew(ui: ComposeTestRule, screen: KClass<*>, args: String, /** Without the small screen in between, unless it is the same one again. */ quick: Boolean = false) {
    if (quick && last != null && screen != last) { go(screen, args, ui); return }
    // The same screen twice in a row counts as one request, so a small one without data goes in between.
    go(listOf<KClass<*>>(S256CurrencyNumberFormat::class, S258AboutBuildledger::class).first { it != screen && it != last }, "{}", ui); go(screen, args, ui)
}

private fun ActivityScenario<MainActivity>.go(screen: KClass<*>, args: String, ui: ComposeTestRule) {
    val before = DebugRoutes.opened; val ctx = ApplicationProvider.getApplicationContext<Context>(); val end = System.currentTimeMillis() + 5_000; last = screen
    onActivity { it.startActivity(Intent(ctx, MainActivity::class.java).putExtra("bl_route", screen.simpleName).putExtra("bl_args", args)) }
    // In a test the screen is only drawn anew while the rule waits for it.
    while (DebugRoutes.opened == before) { check(System.currentTimeMillis() < end) { "${screen.simpleName} was not opened" }; runCatching { ui.waitForIdle() } }
}

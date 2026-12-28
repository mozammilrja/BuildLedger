package com.buildledger.app

import android.content.Context
import android.content.Intent
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.buildledger.core.data.prefs.AppPreferences
import com.buildledger.core.data.prefs.UserPreferencesRepository
import com.buildledger.core.security.PinHasher
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import javax.inject.Inject

/** The app's own PIN as a person uses it: chosen with four digits, opened with the last one, changed to six, and one of an earlier version. Settings are put back. */
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
class PinTest {
    @get:Rule(order = 0) val hilt = HiltAndroidRule(this)
    @get:Rule(order = 1) val ui = createEmptyComposeRule()
    @Inject lateinit var prefs: UserPreferencesRepository
    private lateinit var before: AppPreferences
    @Before fun setUp() { hilt.inject(); runBlocking { before = prefs.current(); prefs.setAppLock(false, ""); prefs.setBiometric(false); prefs.setLockAfter(0) } }
    @After fun restore() = runBlocking { prefs.setAppLock(before.appLockEnabled, before.pinHash, before.pinLength); prefs.setBiometric(before.biometricEnabled); prefs.setLockAfter(before.lockAfterSeconds); prefs.resetPinFailures() }

    private fun count(m: SemanticsMatcher) = ui.onAllNodes(m).fetchSemanticsNodes(atLeastOneRootRequired = false).size
    private fun await(m: SemanticsMatcher, there: Boolean = true) = try { ui.waitUntil("", 10_000) { count(m) > 0 == there } } catch (e: Throwable) { throw AssertionError("${if (there) "not shown" else "still there"}: ${m.description}. Seen: ${seen()}", e) }
    private fun seen(): List<String> { fun words(n: SemanticsNode): List<String> = (n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()) + n.children.flatMap(::words)
        return ui.onAllNodes(isRoot()).fetchSemanticsNodes(atLeastOneRootRequired = false).flatMap(::words) }
    private fun await(text: String, there: Boolean = true) = await(hasText(text, substring = true), there)
    private fun entered(n: Int) = await(hasContentDescription("$n digits entered"))
    private fun press(name: String) { val m = (hasText(name) or hasContentDescription(name)) and hasClickAction(); await(m); ui.onAllNodes(m).let { l -> l[count(m) - 1] }.performClick() }
    private fun keys(pin: String) = pin.forEach { press("$it") }
    /** The fields of the page, or of the window in front of it, from top to bottom. */
    private fun type(vararg pins: String) { val n = count(hasSetTextAction()); pins.forEachIndexed { i, p -> ui.onAllNodes(hasSetTextAction())[n - pins.size + i].performScrollTo().performTextReplacement(p) } }
    private fun saved() = runBlocking { prefs.current() }
    private fun open(route: String? = "S255AppLockBiometrics") = ActivityScenario.launch<MainActivity>(Intent(ApplicationProvider.getApplicationContext<Context>(), MainActivity::class.java).apply { if (route != null) putExtra("bl_route", route).putExtra("bl_args", "{}") })
    private fun ActivityScenario<MainActivity>.leaveAndReturn() { moveToState(Lifecycle.State.CREATED); Thread.sleep(1_500); moveToState(Lifecycle.State.RESUMED); await("BuildLedger is locked") }

    @Test fun fourDigits_openWithTheLastOne_andCanBecomeSix() {
        open().use { app ->
            await("Length of the PIN"); press("4 digits"); type("48261", "48261"); type("4826", "4827"); press("Turn on App Lock"); await("don't match"); assertFalse(saved().appLockEnabled)
            type("482", "482"); press("Turn on App Lock"); await("Use 4 digits"); assertFalse(saved().appLockEnabled)
            type("4826", "4826"); press("Turn on App Lock"); await("4-Digit Offline Fallback PIN"); saved().let { assertTrue(it.appLockEnabled); assertEquals(4, it.pinLength); assertTrue(PinHasher.verify("4826", it.pinHash)) }

            app.leaveAndReturn(); entered(0); assertEquals("no button is needed", 0, count(hasText("Unlock")))
            keys("1111"); await("Incorrect PIN. 4 attempts left."); entered(0)
            keys("482"); entered(3); press("Delete the last digit"); entered(2); keys("26"); await("BuildLedger is locked", there = false); ui.waitUntil("the wrong attempts are forgotten", 3_000) { saved().failedPinAttempts == 0 }   // stored a moment after it opens

            press("Change PIN"); await("Save the new PIN"); press("6 digits"); type("1111", "135790", "135790"); press("Save the new PIN"); await("The current PIN is wrong"); assertEquals(4, saved().pinLength)
            type("4826", "135790", "135790"); press("Save the new PIN"); await("Save the new PIN", there = false); await("6-Digit Offline Fallback PIN"); assertEquals(6, saved().pinLength)

            app.leaveAndReturn(); keys("482600"); await("Incorrect PIN"); entered(0); keys("135790"); await("BuildLedger is locked", there = false)
            type("135790"); press("Turn off App Lock"); await("Turn on App Lock"); saved().let { assertFalse(it.appLockEnabled); assertEquals("", it.pinHash); assertEquals(0, it.pinLength) }
        }
    }

    /** Whoever comes from 2.1.0 has a PIN whose length nobody wrote down. It opens with "Unlock" once, and from then on by itself. */
    @Test fun aPinOfAnEarlierVersion_keepsWorking() {
        runBlocking { prefs.setAppLock(true, PinHasher.hash("13579")) }
        open(null).use { app ->
            await("BuildLedger is locked"); keys("13579"); entered(5); assertEquals(1, count(hasText("BuildLedger is locked"))); press("Unlock"); await("BuildLedger is locked", there = false); ui.waitUntil("remembered", 5_000) { saved().pinLength == 5 }
            app.leaveAndReturn(); assertEquals(0, count(hasText("Unlock"))); keys("13579"); await("BuildLedger is locked", there = false)
        }
    }
}

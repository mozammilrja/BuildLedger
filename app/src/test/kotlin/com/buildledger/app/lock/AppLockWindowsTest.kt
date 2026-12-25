package com.buildledger.app.lock

import android.view.View
import android.view.WindowManager
import android.view.inspector.WindowInspector
import androidx.activity.ComponentActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.Modifier
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.buildledger.core.designsystem.BuildLedgerTheme
import com.buildledger.core.designsystem.LocalAppLocked
import com.buildledger.core.designsystem.component.BlBottomSheet
import com.buildledger.core.designsystem.component.BlConfirmDialog
import com.buildledger.core.ui.lockAwareDialog
import kotlinx.serialization.Serializable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@Serializable data object TestHome
@Serializable data object TestDialog

/** Real Compose windows (screens, dialogs, sheets, navigation dialogs) under the app lock. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class AppLockWindowsTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private var locked by mutableStateOf(false)
    private lateinit var nav: NavHostController

    private fun content() = rule.activity.findViewById<View>(android.R.id.content)
    private fun extraWindows() = WindowInspector.getGlobalWindowViews().filter { it !== rule.activity.window.decorView }
    private fun visibleExtraWindows() = extraWindows().count { it.visibility == View.VISIBLE }

    private fun show(what: @androidx.compose.runtime.Composable () -> Unit) = rule.setContent {
        CompositionLocalProvider(LocalAppLocked provides locked) { BuildLedgerTheme(darkTheme = true) { what() } }
    }
    private fun lock(v: Boolean) { rule.runOnIdle { locked = v }; rule.waitForIdle() }

    /** Input lives in `remember` inside the dialog: it survives only if the content stays composed while hidden. */
    @Test fun confirmDialog_hidesWhileLocked_andKeepsWhatWasEntered() {
        show { BlConfirmDialog("Delete payment?", "₹8,650", "Delete", {}, {}, extraContent = {
            var n by remember { mutableStateOf(0) }; BasicText("entered $n", Modifier.clickable { n++ }) }) }
        rule.onNodeWithText("entered 0").performClick()
        assertEquals(1, visibleExtraWindows())
        lock(true); assertEquals(0, visibleExtraWindows())
        lock(false); assertEquals(1, visibleExtraWindows()); rule.onNodeWithText("entered 1").assertExists()
    }

    @Test fun bottomSheet_hidesWhileLocked() {
        show { BlBottomSheet("Sheet", {}) { BasicText("₹2,81,835") } }
        rule.waitForIdle(); assertEquals(1, visibleExtraWindows())
        lock(true); assertEquals(0, visibleExtraWindows())
        lock(false); assertEquals(1, visibleExtraWindows())
    }

    @Test fun nothingNewOpensWhileLocked() {
        locked = true
        show { BlConfirmDialog("Delete payment?", "₹8,650", "Delete", {}, {}); BlBottomSheet("Sheet", {}) { BasicText("x") } }
        rule.waitForIdle(); assertEquals(0, extraWindows().size)
    }

    private fun navContent() = show {
        nav = rememberNavController()
        NavHost(nav, TestHome) { composable<TestHome> { BasicText("home") }; lockAwareDialog<TestDialog> { BasicText("project ₹2,81,835") } }
    }

    @Test fun navigationDialog_openWhenLocking_isHidden() {
        navContent(); rule.runOnIdle { nav.navigate(TestDialog) }; rule.waitForIdle(); assertEquals(1, visibleExtraWindows())
        lock(true); assertEquals(0, visibleExtraWindows())
        lock(false); assertEquals(1, visibleExtraWindows())
    }

    /** Before: a dialog destination restored or opened while locked got a newer window than the lock, above it. */
    @Test fun navigationDialog_openedWhileLocked_isNeverVisible() {
        locked = true; navContent(); rule.runOnIdle { nav.navigate(TestDialog) }; rule.waitForIdle()
        assertEquals(1, extraWindows().size); assertEquals(0, visibleExtraWindows())
    }

    @Test fun shield_hidesEveryWindowAtOnce_exceptTheLock() {
        navContent(); rule.runOnIdle { nav.navigate(TestDialog) }; rule.waitForIdle()
        rule.runOnUiThread {
            val shield = AppLockShield(rule.activity)
            shield.hide() // no frame in between: checked in the same call
            assertEquals(View.INVISIBLE, content().visibility); assertEquals(0, visibleExtraWindows())
            shield.setLockWindow(extraWindows().single()); shield.hide()
            assertEquals(1, visibleExtraWindows())
            shield.show(); assertEquals(View.VISIBLE, content().visibility); assertEquals(1, visibleExtraWindows())
        }
    }

    @Test fun dialogsInheritTheScreenshotBlock() {
        rule.runOnUiThread { rule.activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) }
        show { BlConfirmDialog("Delete payment?", "₹8,650", "Delete", {}, {}); BlBottomSheet("Sheet", {}) { BasicText("x") } }
        rule.waitForIdle()
        assertEquals(2, extraWindows().size)
        extraWindows().forEach { v -> assertTrue(((v.layoutParams as WindowManager.LayoutParams).flags and WindowManager.LayoutParams.FLAG_SECURE) != 0) }
    }
}

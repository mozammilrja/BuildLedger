package com.buildledger.app

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.buildledger.core.designsystem.BuildLedgerTheme
import com.buildledger.core.designsystem.component.BlBottomSheet
import com.buildledger.core.designsystem.component.BlButton
import com.buildledger.core.designsystem.component.BlConfirmDialog
import com.buildledger.core.designsystem.component.BlDateField
import com.buildledger.core.navigation.S041AllWorkersContractors
import com.buildledger.core.navigation.S055WorkerDeactivateDialog
import com.buildledger.core.ui.lockAwareDialog
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** One text size for a page and for the windows above it: Android gives every window its own, without what was chosen in the app and without what a small phone gets. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class TextSizeTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private fun size(text: String) = rule.onNodeWithText(text).fetchSemanticsNode().layoutInfo.density.fontScale

    private fun check(chosen: Float, expected: Float, window: @Composable () -> Unit, inWindow: String = "Window", there: Float = expected, open: () -> Unit = {}) {
        rule.setContent { BuildLedgerTheme(darkTheme = true, textScale = chosen) { Column { BasicText("Page"); window() } } }
        rule.waitForIdle(); open(); rule.waitForIdle()
        assertEquals("page", expected, size("Page"), 0.005f); assertEquals("window", there, size(inWindow), 0.005f)
    }
    private val sheet = @Composable { BlBottomSheet("Record recovery", {}) { BasicText("Window") } }
    private val dialog = @Composable { BlConfirmDialog("Record recovery", "Amount", "Save", {}, {}) { BasicText("Window") } }
    private val route = @Composable { val nav = rememberNavController()
        NavHost(nav, S041AllWorkersContractors) { composable<S041AllWorkersContractors> { BlButton("Open") { nav.navigate(S055WorkerDeactivateDialog(1)) } }; lockAwareDialog<S055WorkerDeactivateDialog> { BasicText("Window") } } }
    private val day = @Composable { BlDateField(null, {}, placeholder = "Open") }
    private fun open() { rule.onNodeWithText("Open").performClick() }

    @Test @Config(qualifiers = "w393dp-h877dp") fun chosenInTheApp_aSheet() = check(1.3f, 1.3f, sheet)
    @Test @Config(qualifiers = "w393dp-h877dp") fun chosenInTheApp_aDialog() = check(1.3f, 1.3f, dialog)
    @Test @Config(qualifiers = "w393dp-h877dp") fun chosenInTheApp_aPageAsWindow() = check(1.3f, 1.3f, route) { open() }
    @Test @Config(qualifiers = "w393dp-h877dp") fun chosenInTheApp_theCalendar() = check(1.3f, 1.3f, day, "Select") { open() }
    @Test @Config(qualifiers = "w320dp-h568dp") fun smallPhone_aSheet() = check(1f, 0.91f, sheet)
    @Test @Config(qualifiers = "w320dp-h568dp") fun smallPhone_aDialog() = check(1f, 0.91f, dialog)
    @Test @Config(qualifiers = "w568dp-h320dp-land") fun smallPhoneOnItsSide_isStillSmall() = check(1f, 0.91f, dialog)
    @Test @Config(qualifiers = "w320dp-h568dp") fun smallPhone_andLargerTextChosen() = check(1.3f, 1.183f, sheet)
    /** Android's largest text and the app's own largest: every page is checked up to double. */
    @Test @Config(qualifiers = "w393dp-h877dp", fontScale = 2f) fun androidsLargest_andTheAppsLargest_areDouble() = check(1.5f, 2f, dialog)
    @Test @Config(qualifiers = "w393dp-h877dp", fontScale = 1.3f) fun androidsLarge_andTheAppsLarge_addUp() = check(1.15f, 1.495f, sheet)
    /** The calendar as a whole is drawn smaller there, its text with it: not a second time. */
    @Test @Config(qualifiers = "w320dp-h568dp") fun smallPhone_theCalendar() = check(1f, 0.91f, day, "Select", there = 1f) { open() }
}

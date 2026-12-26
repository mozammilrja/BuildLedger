package com.buildledger.app

import androidx.activity.ComponentActivity
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.buildledger.core.designsystem.BuildLedgerTheme
import com.buildledger.core.designsystem.component.BlBottomSheet
import com.buildledger.core.designsystem.component.BlButton
import com.buildledger.core.designsystem.component.BlConfirmDialog
import com.buildledger.core.designsystem.component.BlScreen
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** "Recovery exceeds the open advance" helps nobody when it stands behind the window in which it happened. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class WindowMessageTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val host = SnackbarHostState(); private var said by mutableStateOf<String?>(null)
    private val inTheWindow = hasText("Recovery exceeds the advance") and hasAnyAncestor(isDialog())

    private fun check(window: @androidx.compose.runtime.Composable () -> Unit) {
        rule.setContent { BuildLedgerTheme(darkTheme = true) { LaunchedEffect(said) { said?.let { host.showSnackbar(it) } }; BlScreen("Advances", snackbar = host) { BasicText("₹500") }; window() } }
        rule.waitForIdle(); rule.onNode(inTheWindow).assertDoesNotExist(); rule.runOnIdle { said = "Recovery exceeds the advance" }; rule.waitForIdle(); rule.onNode(inTheWindow).assertExists()
    }

    /** Landscape, and more in the window than fits: the last thing in it can still be reached. */
    @Test @Config(qualifiers = "w800dp-h360dp-land") fun aTallSheet_scrollsToItsEnd() {
        rule.setContent { BuildLedgerTheme(darkTheme = true) { BlBottomSheet("Tall", {}) { repeat(40) { BasicText("Line $it") }; BlButton("Save") {} } } }
        rule.waitForIdle(); rule.onNodeWithText("Save").assertIsNotDisplayed(); rule.onNodeWithText("Save").performScrollTo().assertIsDisplayed()
    }

    @Test fun aSheetSaysIt() = check { BlBottomSheet("Record recovery", {}) { BasicText("Amount") } }
    @Test fun aDialogSaysIt() = check { BlConfirmDialog("Record recovery", "Amount", "Save", {}, {}) }
}

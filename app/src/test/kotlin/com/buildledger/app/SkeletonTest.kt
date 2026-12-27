package com.buildledger.app

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.buildledger.core.designsystem.BuildLedgerTheme
import com.buildledger.core.designsystem.component.BlListScreen
import com.buildledger.core.designsystem.component.BlScreen
import com.buildledger.core.designsystem.component.BlSkeletonHome
import com.buildledger.feature.onboarding.StartPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** While records are read a page shows its shape: no zeros, no "nothing here yet", and afterwards everything where it was. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class, qualifiers = "w393dp-h877dp")
class SkeletonTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private var loading by mutableStateOf(true)
    private fun shape() = rule.onNodeWithContentDescription("Loading")

    @Test fun aPage_showsItsShape_andNoFiguresBeforeTheyAreKnown() {
        rule.setContent { BuildLedgerTheme(darkTheme = true) { BlScreen("Workers", subtitle = "0 active", loading = loading) { BasicText("₹0") } } }
        rule.waitForIdle(); shape().assertExists(); rule.onNodeWithText("Workers").assertIsDisplayed(); rule.onNodeWithText("₹0").assertDoesNotExist(); rule.onNodeWithText("0 active").assertDoesNotExist()
        rule.runOnIdle { loading = false }; rule.waitForIdle(); shape().assertDoesNotExist(); rule.onNodeWithText("₹0").assertIsDisplayed(); rule.onNodeWithText("0 active").assertIsDisplayed()
    }

    /** Words that are always true don't wait. */
    @Test fun aSubtitleWithoutNumbers_isThereAtOnce() {
        rule.setContent { BuildLedgerTheme(darkTheme = false) { BlListScreen("Rate presets", subtitle = "Local rates", loading = loading) { items(3) { BasicText("Row") } } } }
        rule.waitForIdle(); rule.onNodeWithText("Local rates").assertIsDisplayed(); shape().assertExists()
    }

    /** Android closed the app while a list was scrolled down: the shape is short, but the place isn't lost. */
    @Test fun theListIsWhereItWas_whenTheRecordsCome() {
        val state = LazyListState(30)
        rule.setContent { BuildLedgerTheme(darkTheme = true) { BlListScreen("Payments", state = state, loading = loading) { items((0..60).toList()) { BasicText("Row $it", Modifier.height(60.dp)) } } } }
        rule.waitForIdle(); assertEquals(30, state.firstVisibleItemIndex); rule.runOnIdle { loading = false }; rule.waitForIdle(); assertEquals(30, state.firstVisibleItemIndex); rule.onNodeWithText("Row 30").assertIsDisplayed()
    }

    @Test fun aRoomThatWasRemoved_isNotWaitedForEver() {
        rule.mainClock.autoAdvance = false
        rule.setContent { BuildLedgerTheme(darkTheme = true) { BlScreen("Room", loading = true, mayBeGone = true) { } } }
        rule.mainClock.advanceTimeBy(3_000); rule.onNodeWithText("Not here any more").assertDoesNotExist(); rule.mainClock.advanceTimeBy(4_000); rule.onNodeWithText("Not here any more").assertExists()
    }

    @Test fun nothingInTheShapeCanBePressed_orIsReadOutPieceByPiece() {
        rule.setContent { BuildLedgerTheme(darkTheme = true) { BlSkeletonHome() } }; rule.waitForIdle()
        assertTrue(shape().fetchSemanticsNode().children.isEmpty()); assertFalse(shape().fetchSemanticsNode().config.contains(SemanticsProperties.Text)); rule.onNode(hasScrollAction()).assertDoesNotExist()
    }

    @Test fun theStartPage_staysUntilTheRecordsAreOpen_thenGoes() = start(still = false)
    @Test fun theStartPage_alsoWithoutMovement() = start(still = true)
    private fun start(still: Boolean) {
        var ready by mutableStateOf(false); var gone = 0
        rule.mainClock.autoAdvance = false; rule.setContent { StartPage(ready, still) { gone++ } }
        rule.mainClock.advanceTimeBy(5_000); rule.onNodeWithContentDescription("BuildLedger is starting").assertExists(); assertEquals(0, gone)
        rule.runOnUiThread { ready = true }; rule.waitForIdle(); rule.mainClock.advanceTimeBy(1_000); assertEquals("goes once", 1, gone)
    }

    /** On a fast phone the records are open at once: the page is still seen for half a second, not for one frame. */
    @Test fun theStartPage_doesNotFlicker() {
        var gone = 0; rule.mainClock.autoAdvance = false; rule.setContent { StartPage(ready = true, still = false) { gone++ } }
        rule.mainClock.advanceTimeBy(400); assertEquals(0, gone); rule.mainClock.advanceTimeBy(600); assertEquals(1, gone)
    }
}

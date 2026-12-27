package com.buildledger.app

import android.content.Context
import android.content.Intent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.buildledger.core.data.prefs.UserPreferencesRepository
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import javax.inject.Inject

/** The tabs at the bottom, used as a person does: whatever was opened from Home, the Home tab leads back to it, and each tab comes back as it was left. */
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
class TabsTest {
    @get:Rule(order = 0) val hilt = HiltAndroidRule(this)
    @get:Rule(order = 1) val ui = createEmptyComposeRule()
    @Inject lateinit var prefs: UserPreferencesRepository
    @Inject lateinit var sample: SampleHouse
    @Before fun setUp(): Unit = runBlocking { hilt.inject(); sample.build(); prefs.setEase(simple = false) }
    @After fun tearDown(): Unit = runBlocking { sample.remove(); prefs.setEase(simple = false) }

    private fun there(m: SemanticsMatcher) = ui.onAllNodes(m, useUnmergedTree = true).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()
    private fun await(text: String) { try { ui.waitUntil("shown: $text", 6_000) { there(hasText(text, substring = true)) } } catch (e: Throwable) { throw AssertionError("\"$text\" isn't shown", e) } }
    private fun press(text: String, last: Boolean = false) { val m = hasText(text) and hasClickAction(); ui.waitUntil("button: $text", 6_000) { ui.onAllNodes(m).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty() }
        val all = ui.onAllNodes(m); val n = all[if (last) all.fetchSemanticsNodes().lastIndex else 0]; runCatching { n.performScrollTo() }; n.performSemanticsAction(SemanticsActions.OnClick); ui.waitForIdle() }
    /** The bar is the last thing on the screen; "Work" can also be a heading. */
    private fun tab(name: String) = press(name, last = true)
    private fun launch() = ActivityScenario.launch<MainActivity>(Intent(ApplicationProvider.getApplicationContext<Context>(), MainActivity::class.java))

    @Test fun home_leadsHome_fromWhateverWasOpenedThere() { launch().use {
        await("Quick actions"); press("Attendance"); await("Daily attendance"); tab("Home"); await("Quick actions")
        press("View all"); await("Construction work"); tab("Home"); await("Quick actions")
        // By way of another tab, and twice in a row.
        press("Attendance"); await("Daily attendance"); tab("Ledger"); await("TOTAL CONSTRUCTION COST"); tab("Home"); await("Quick actions"); tab("Home"); await("Quick actions")
    } }

    @Test fun aTab_comesBackAsItWasLeft() { launch().use {
        await("Quick actions"); tab("Work"); await("Construction work"); press("Electrical"); tab("Tools"); await("Calculators"); tab("More"); await("Materials & Stock"); tab("Home"); await("Quick actions")
        tab("Work"); await("Construction work"); ui.waitUntil("the filter is still chosen", 6_000) { ui.onAllNodes(hasText("Electrical") and SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.Selected, true)).fetchSemanticsNodes().isNotEmpty() }
    } }
}

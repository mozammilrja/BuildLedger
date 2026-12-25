package com.buildledger.app

import android.content.Context
import android.content.Intent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.buildledger.core.data.prefs.UserPreferencesRepository
import com.buildledger.core.data.repo.DemoDataSeeder
import com.buildledger.core.data.repo.FinanceRepository
import com.buildledger.core.data.repo.ProjectRepository
import com.buildledger.core.model.Money
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import javax.inject.Inject

/** Simple Mode as a house owner uses it, with the Sharma project: the figures are the ones Advanced Mode shows. */
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
class SimpleModeTest {
    @get:Rule(order = 0) val hilt = HiltAndroidRule(this)
    @get:Rule(order = 1) val ui = createEmptyComposeRule()
    @Inject lateinit var prefs: UserPreferencesRepository
    @Inject lateinit var projects: ProjectRepository
    @Inject lateinit var finance: FinanceRepository
    @Inject lateinit var seeder: DemoDataSeeder
    private var project = 0L; private var before = 0L
    @Before fun setUp(): Unit = runBlocking { hilt.inject(); before = prefs.current().activeProjectId; prefs.setOnboardingComplete(); prefs.setEase(simple = true); project = seeder.seed() }
    @After fun tearDown(): Unit = runBlocking { projects.deleteProject(project); prefs.setActiveProject(before); prefs.setEase(simple = false) }

    private fun shown(text: String, part: Boolean = false) = ui.onAllNodes(hasText(text, substring = part), useUnmergedTree = true).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()
    private fun await(text: String, part: Boolean = false) = ui.waitUntil("shown: $text", 6_000) { shown(text, part) }
    private fun click(text: String) {
        val m = hasText(text) and hasClickAction(); ui.waitUntil("button $text", 6_000) { ui.onAllNodes(m).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty() }
        val all = ui.onAllNodes(m); val last = all[all.fetchSemanticsNodes().lastIndex]; runCatching { last.performScrollTo() }; last.performSemanticsAction(SemanticsActions.OnClick); ui.waitForIdle()
    }
    private fun type(v: String) = ui.onNode(hasSetTextAction()).performTextReplacement(v)
    private fun sum() = runBlocking { finance.observeFinance(project).first().summary }
    private fun launch() = ActivityScenario.launch<MainActivity>(Intent(ApplicationProvider.getApplicationContext<Context>(), MainActivity::class.java))

    @Test fun payingAndBuying_stepByStep() { launch().use {
        await("Paid so far"); await("₹2,63,800"); await("₹25,085"); await("₹7,050 was paid more", part = true)
        click("I paid someone"); await("For which work?"); assertTrue(shown("₹12,585 still to pay", part = true)); click("Plastering")
        await("How much?"); click("Next"); await("Enter an amount greater than ₹0"); type("2585"); click("Next"); await("How did you pay?"); click("UPI"); await("When?"); click("Today")
        await("Is this right?"); await("₹2,585"); click("Amount"); await("How much?"); type("3585"); click("Next"); await("Is this right?"); await("₹3,585"); await("UPI"); click("Save"); await("Saved")
        assertEquals(Money.rupees(267_385), sum().totalPaid); assertEquals(Money.rupees(21_500), sum().grossDues); assertEquals("one account's overpayment never pays another's dues", Money.rupees(7_050), sum().unverifiedOverpayment); assertEquals(Money.rupees(281_835), sum().totalCost)
        // The same again: asked twice before anything is saved.
        click("Record another one"); click("Plastering"); type("3585"); click("Next"); click("UPI"); click("Today"); click("Save"); await("Is it already recorded?"); click("Cancel"); assertEquals(Money.rupees(267_385), sum().totalPaid)
        click("Amount"); type("9500"); click("Next"); click("Save"); await("That is more than you owe"); assertTrue(shown("₹500 more", part = true)); click("Save anyway"); await("Saved"); assertEquals(Money.rupees(276_885), sum().totalPaid); assertEquals(Money.rupees(7_550), sum().unverifiedOverpayment); click("Done")
        click("I bought something"); await("What was it?"); click("Next"); await("Say in a word what it was"); type("Tea"); click("Next"); await("What kind?"); click("Tea & food"); type("120.50"); click("Next"); click("Cash"); click("Yesterday"); await("Tea · Tea & food"); click("Save"); await("Saved"); click("Done")
        assertEquals(Money(281_835_00L + 120_50), sum().totalCost); click("Money"); await("BY WORK"); await("Other purchases and expenses"); await("₹120.50")
        click("More"); await("Reports to share"); click("Switch to Advanced Mode"); await("Quick actions"); assertEquals(false, runBlocking { prefs.current().simpleMode })
    } }

    @Test fun withoutAHouse_itOffersToAddOne() { runBlocking { prefs.setActiveProject(0); projects.deleteProject(project) }; if (runBlocking { projects.observeProjects().first() }.isEmpty()) launch().use { await("Let's start with your house"); click("Add my house"); await("Create project", part = true) } }
}

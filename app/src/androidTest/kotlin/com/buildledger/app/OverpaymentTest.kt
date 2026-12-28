package com.buildledger.app

import android.content.Context
import android.content.Intent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.buildledger.core.data.prefs.UserPreferencesRepository
import com.buildledger.core.data.repo.DemoDataSeeder
import com.buildledger.core.data.repo.FinanceRepository
import com.buildledger.core.data.repo.ProjectRepository
import com.buildledger.core.data.repo.WorkforceRepository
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

/**
 * The orange box on Home, "Unverified overpayment", and how it goes away. On 28/12/2026 the owner asked how; until 2.1.4 only one of the three buttons did it, and after the other two there was no way left.
 */
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
class OverpaymentTest {
    @get:Rule(order = 0) val hilt = HiltAndroidRule(this)
    @get:Rule(order = 1) val ui = createEmptyComposeRule()
    @Inject lateinit var prefs: UserPreferencesRepository
    @Inject lateinit var projects: ProjectRepository
    @Inject lateinit var seeder: DemoDataSeeder
    @Inject lateinit var finance: FinanceRepository
    @Inject lateinit var workforce: WorkforceRepository
    private var project = 0L; private var before = 0L
    @Before fun setUp(): Unit = runBlocking { hilt.inject(); before = prefs.current().activeProjectId; prefs.setOnboardingComplete(); project = seeder.seed() }
    @After fun tearDown(): Unit = runBlocking { projects.deleteProject(project); prefs.setActiveProject(before) }

    private fun open(route: String, args: String = "{}") = ActivityScenario.launch<MainActivity>(Intent(ApplicationProvider.getApplicationContext<Context>(), MainActivity::class.java).putExtra("bl_route", route).putExtra("bl_args", args))
    private fun there(m: SemanticsMatcher) = ui.onAllNodes(m).fetchSemanticsNodes(atLeastOneRootRequired = false)
    private fun await(text: String, gone: Boolean = false) = ui.orSaysWhatIsThere(if (gone) "the end of '$text'" else "'$text'") { ui.waitUntil(text, 8_000) { there(hasText(text, substring = true)).isEmpty() == gone } }
    private fun act(m: SemanticsMatcher, nth: Int = 0) { ui.waitUntil("button", 8_000) { there(m).size > nth }; ui.onAllNodes(m)[nth].performSemanticsAction(SemanticsActions.OnClick); ui.waitForIdle() }
    private fun figures() = runBlocking { finance.observeFinance(project).first() }

    /** The button of the finding with this title, not of the one below it. */
    private fun pressOn(title: String, button: String) {
        await(title); ui.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(title)); val m = hasText(button) and hasClickAction()
        repeat(4) { val y = there(hasText(title)).first().positionInRoot.y; val i = there(m).indexOfFirst { it.positionInRoot.y > y }; if (i >= 0) { act(m, i); return }; ui.onNode(hasScrollToNodeAction()).performScrollToNode(m) }
        throw AssertionError("no $button below $title")
    }

    @Test fun eachOfTheThreeButtons_takesTheWarningAway_andItCanBeDecidedAgain() {
        val paid = figures().summary.totalPaid
        for (button in listOf("Dismiss", "Resolve", "Verify")) {
            open("S006").use { await("Unverified overpayment: ₹7,050"); act(hasText("Unverified overpayment: ₹7,050", substring = true) and hasClickAction()); await("Are the payments right?")
                pressOn("Possible overpayment", button); await("The warning goes away. ₹7,050 stays recorded on Account A as paid ahead."); ui.onNode(hasSetTextAction()).performTextReplacement("Paid in advance"); act(hasText(button) and hasClickAction(), there(hasText(button) and hasClickAction()).lastIndex)
                await("OVERPAYMENT DETECTED", gone = true); await("Decide again") }
            open("S006").use { await("Quick actions"); await("₹2,81,835"); assertTrue("$button: the box is still there", there(hasText("Unverified overpayment", substring = true)).isEmpty()) }
            figures().summary.let { assertEquals(Money.ZERO, it.unverifiedOverpayment); assertEquals(Money.rupees(7_050), it.verifiedCredit); assertEquals("nothing that was paid changes", paid, it.totalPaid); assertEquals(Money.rupees(25_085), it.grossDues); assertEquals(Money.rupees(18_035), it.netDifference) }
            open("S079").use { await("Decide again"); act(hasText("Decide again")); await("OVERPAYMENT DETECTED") }; assertEquals(Money.rupees(7_050), figures().summary.unverifiedOverpayment)
        }
    }

    /**
     * What the owner needed on 28/12/2026: one of two equal payments was typed wrong. Making it smaller asks nothing and says "settled" when nothing is overpaid any more; and from the ledger one gets
     * back to what was decided.
     */
    @Test fun aPaymentThatWasTypedWrong_canBeMadeSmaller() {
        open("S079").use { pressOn("Possible overpayment", "Verify"); ui.onNode(hasSetTextAction()).performTextReplacement("Looks right"); act(hasText("Verify") and hasClickAction(), there(hasText("Verify") and hasClickAction()).lastIndex); await("OVERPAYMENT DETECTED", gone = true) }
        open("S071").use { await("Verified credit ₹7,050"); act(hasText("Tap to see it or to decide again", substring = true) and hasClickAction()); await("Decide again") }
        val f = figures(); val a = f.workAccounts.first { it.first.code == "A" }.first; val p = f.ledger.payments.filter { it.workAccountId == a.id && it.amountPaise == 8_650_00L }.maxBy { it.epochDay }
        fun change(amount: String) { open("S074", "{\"paymentId\":${p.id}}").use { ui.waitUntil("the amount", 8_000) { there(hasSetTextAction() and androidx.compose.ui.test.hasContentDescription("Amount (₹)")).isNotEmpty() }; await("8,650"); ui.onNode(hasSetTextAction() and androidx.compose.ui.test.hasContentDescription("Amount (₹)")).performTextReplacement(amount)
            act(hasText("Save Payment") and hasClickAction()); await("PAYMENT RECORDED OFFLINE"); if (amount == "1600") await("is now settled (₹0 remaining due)") } }
        change("1600"); figures().let { assertEquals(Money.ZERO, it.account(a.id)!!.overpayment); assertEquals(Money.ZERO, it.summary.unverifiedOverpayment); assertEquals(Money.ZERO, it.summary.verifiedCredit); assertEquals("the total falls by what was too much", f.summary.totalPaid - Money.rupees(7_050), it.summary.totalPaid) }
    }

    /** A day of attendance that is taken back makes a paid work an overpaid one. Nothing was recorded in the ledger then, so there was a warning and no finding to decide about. */
    @Test fun anOverpaymentThatComesFromAttendance_canBeDecidedToo() {
        open("S079").use { pressOn("Possible overpayment", "Verify"); ui.onNode(hasSetTextAction()).performTextReplacement("Paid in advance"); act(hasText("Verify") and hasClickAction(), there(hasText("Verify") and hasClickAction()).lastIndex); await("OVERPAYMENT DETECTED", gone = true) }
        val f = figures(); val a = f.workAccounts.first { it.first.code == "A" }.first; val day = f.ledger.attendance.filter { it.workAccountId == a.id }.maxBy { it.epochDay }
        runBlocking { workforce.deleteAttendance(day) }; val more = figures().account(a.id)!!.overpayment; assertTrue(more > Money.rupees(7_050)); assertEquals("more than was decided about", more, figures().summary.unverifiedOverpayment)
        open("S079").use { await("OVERPAYMENT DETECTED"); pressOn("Possible overpayment", "Dismiss"); ui.onNode(hasSetTextAction()).performTextReplacement("He was paid for that day"); act(hasText("Dismiss") and hasClickAction(), there(hasText("Dismiss") and hasClickAction()).lastIndex); await("OVERPAYMENT DETECTED", gone = true) }
        assertEquals(Money.ZERO, figures().summary.unverifiedOverpayment); assertEquals(more, figures().summary.verifiedCredit)
    }
}

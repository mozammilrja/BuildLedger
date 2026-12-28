package com.buildledger.app

import android.content.Context
import android.content.Intent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.buildledger.core.common.Outcome
import com.buildledger.core.data.repo.FinanceRepository
import com.buildledger.core.data.repo.LedgerRepository
import com.buildledger.core.data.repo.WorkforceRepository
import com.buildledger.core.database.entity.PaymentEntity
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.PaymentMode
import com.buildledger.core.model.PaymentType
import com.buildledger.core.model.ReconciliationStatus
import com.buildledger.core.model.ReconciliationType
import com.buildledger.core.navigation.S079UnverifiedPaymentsAudit
import com.buildledger.core.navigation.S224ParseContractorText
import com.buildledger.core.navigation.S294PayWorker
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import javax.inject.Inject
import kotlin.reflect.KClass

/**
 * Two equal payments to the same person within a few days. Usually one was written down twice; in a real list they were two. The import had no way to take the second one, and after
 * "Save anyway" the audit asked the same question again. Whoever has answered once isn't asked twice.
 */
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
class SecondPaymentTest {
    @get:Rule(order = 0) val hilt = HiltAndroidRule(this)
    @get:Rule(order = 1) val ui = createEmptyComposeRule()
    @Inject lateinit var sample: SampleHouse
    @Inject lateinit var finance: FinanceRepository
    @Inject lateinit var ledger: LedgerRepository
    @Inject lateinit var workforce: WorkforceRepository
    private var project = 0L; private val today = LocalDate.now().toEpochDay()
    @Before fun setUp(): Unit = runBlocking { hilt.inject(); sample.settings(); project = sample.build() }
    @After fun tearDown(): Unit = runBlocking { sample.remove() }

    private fun now() = runBlocking { finance.observeFinance(project).first() }
    private fun account(code: String) = now().ledger.accounts.first { it.code == code }.id
    private fun ganesh() = runBlocking { workforce.observeWorkers().first().first { it.name == "Ganesh Mistri" && it.isActive && it.id in now().ledger.attendance.map { a -> a.workerId } }.id }
    private fun repeats() = now().ledger.issues.filter { it.workAccountId == account("B") && it.type == ReconciliationType.DUPLICATE_PAYMENT && !(it.status == ReconciliationStatus.RESOLVED) }
    private fun paid(rupees: Int) = now().ledger.payments.filter { it.workAccountId == account("B") && it.amountPaise == rupees * 100L && it.deletedAt == null }
    private fun open(r: KClass<*>, args: String = "{}") = ActivityScenario.launch<MainActivity>(Intent(ApplicationProvider.getApplicationContext<Context>(), MainActivity::class.java).putExtra("bl_route", r.simpleName).putExtra("bl_args", args))
    private fun there(text: String) = ui.onAllNodes(hasText(text, substring = true), useUnmergedTree = true).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()
    private fun see(text: String) = ui.orSaysWhatIsThere("\"$text\"") { ui.waitUntil(8_000) { there(text) } }
    private fun press(name: String) { val m = (hasText(name) or hasContentDescription(name)) and hasClickAction(); ui.orSaysWhatIsThere("to press: $name") { ui.waitUntil(8_000) { ui.onAllNodes(m).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty() } }
        val all = ui.onAllNodes(m); val last = all[all.fetchSemanticsNodes().lastIndex]; runCatching { last.performScrollTo() }; last.performSemanticsAction(SemanticsActions.OnClick); ui.waitForIdle() }
    private fun day(ago: Long) = IndianFormat.date(today - ago)
    private fun pay(rupees: Int, ago: Long, asked: Boolean = false) = runBlocking { (ledger.savePayment(PaymentEntity(projectId = project, workAccountId = account("B"), workerId = ganesh(), type = PaymentType.PAYMENT, amountPaise = rupees * 100L, epochDay = today - ago, mode = PaymentMode.CASH, createdAt = 0, updatedAt = 0), asked = asked) as Outcome.Success).value }

    /** The same amount twice, two days apart. One tap takes the second one too, and it can be left out again. */
    @Test fun inAPastedList_theSecondOne_canBeImported() {
        assertEquals(0, repeats().size)
        open(S224ParseContractorText::class).use {
            see("Paste messages or notes"); ui.onNode(hasSetTextAction()).performTextReplacement("${day(2)} Paid Ganesh Mistri Rs 610 cash\n${day(0)} Paid Ganesh Mistri Rs 610 cash\n${day(0)} Paid Ganesh Mistri Rs 620 UPI")
            val list = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.DropdownList); ui.onAllNodes(list)[0].performSemanticsAction(SemanticsActions.OnClick); ui.waitForIdle(); press("Account B — Mistri work")
            see("Import 2 Parsed Records"); see("Skipped: already recorded"); press("Import anyway, line 2"); see("Import 3 Parsed Records"); see("It is imported because you chose so"); press("Leave it out, line 2"); see("Import 2 Parsed Records"); press("Import anyway, line 2")
            press("Import 3 Parsed Records"); see("Import Successful") }
        assertEquals(listOf(today - 2, today), paid(610).map { it.epochDay }.sorted()); assertEquals(PaymentMode.UPI, paid(620).single().mode); assertEquals(setOf<Long?>(ganesh()), (paid(610) + paid(620)).map { it.workerId }.toSet())
        assertEquals("answered on the import page, so it isn't asked again", listOf(ReconciliationStatus.VERIFIED), repeats().map { it.status })
    }

    /** The question while saving is the question of the audit page. The answer is kept there, and can be changed. */
    @Test fun saveAnyway_isTheAnswer_forTheAuditToo() {
        pay(610, 2)
        open(S294PayWorker::class, "{\"workerId\":${ganesh()}}").use { see("Remaining after this payment"); ui.onNode(hasSetTextAction() and hasContentDescription("Amount (₹)")).performTextReplacement("610"); press("Save Payment"); see("was already recorded for Ganesh Mistri on ${day(2)}"); press("Save anyway"); see("₹610 paid to Ganesh Mistri") }
        assertEquals(2, paid(610).size); assertEquals(listOf(ReconciliationStatus.VERIFIED), repeats().map { it.status })
        open(S079UnverifiedPaymentsAudit::class).use { see("You were asked while saving and chose to record both"); press("Decide again"); see("2 payments of ₹610") }; assertEquals(listOf(ReconciliationStatus.OPEN), repeats().map { it.status })
    }

    /** Nobody was asked about the first two: that question stays, also when a third one is saved on purpose. Once they are decided, the third is no new question. */
    @Test fun whatNobodyWasAskedAbout_staysOpen() {
        pay(630, 4); pay(630, 3); assertEquals(listOf(ReconciliationStatus.OPEN), repeats().map { it.status })
        pay(630, 2, asked = true); assertEquals("the first two are still a question", listOf(ReconciliationStatus.OPEN), repeats().map { it.status })
        runBlocking { ledger.resolveIssue(repeats().single().id, ReconciliationStatus.VERIFIED, "All three are right") }
        pay(630, 1, asked = true); assertEquals("all are decided", setOf(ReconciliationStatus.VERIFIED), repeats().map { it.status }.toSet())
        pay(630, 0); assertEquals("this one wasn't asked about", 1, repeats().count { it.status == ReconciliationStatus.OPEN })
    }
}

package com.buildledger.app

import android.content.Context
import android.content.Intent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.buildledger.core.data.repo.AttendanceDraft
import com.buildledger.core.data.repo.FinanceRepository
import com.buildledger.core.data.repo.LedgerRepository
import com.buildledger.core.data.repo.WorkforceRepository
import com.buildledger.core.database.entity.PaymentEntity
import com.buildledger.core.finance.WorkforceMath
import com.buildledger.core.model.AttendanceStatus
import com.buildledger.core.model.Money
import com.buildledger.core.model.PaymentMode
import com.buildledger.core.model.PaymentType
import com.buildledger.core.navigation.S056DailyAttendanceSheet
import com.buildledger.core.navigation.S293WorkerAccount
import com.buildledger.core.navigation.S294PayWorker
import com.buildledger.core.navigation.S295WagesToPay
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

/** Attendance, what remains and payments of each labourer and mistri, through the real screens. The sample house: Suresh ₹250 to pay, Ganesh ₹2,500, Ramesh ₹7,300 paid ahead. */
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
class WagesTest {
    @get:Rule(order = 0) val hilt = HiltAndroidRule(this)
    @get:Rule(order = 1) val ui = createEmptyComposeRule()
    @Inject lateinit var sample: SampleHouse
    @Inject lateinit var finance: FinanceRepository
    @Inject lateinit var workforce: WorkforceRepository
    @Inject lateinit var ledger: LedgerRepository
    private var project = 0L; private val today = LocalDate.now().toEpochDay()

    @Before fun setUp(): Unit = runBlocking { hilt.inject(); sample.settings(); project = sample.build() }
    @After fun tearDown(): Unit = runBlocking { sample.remove() }

    private fun now() = runBlocking { finance.observeFinance(project).first() }
    private fun worker(name: String) = runBlocking { workforce.observeWorkers().first().first { it.name == name && it.isActive && it.id in now().ledger.attendance.map { a -> a.workerId } }.id }
    private fun position(id: Long) = now().let { WorkforceMath.position(id, finance.attendanceFacts(it), FinanceRepository.workerPayments(it)) }
    private fun open(r: KClass<*>, args: String = "{}") = ActivityScenario.launch<MainActivity>(Intent(ApplicationProvider.getApplicationContext<Context>(), MainActivity::class.java).putExtra("bl_route", r.simpleName).putExtra("bl_args", args))
    private fun see(text: String) = ui.waitUntil(8_000) { ui.onAllNodes(hasText(text, substring = true), useUnmergedTree = true).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty() }
    /** Further down in a list: scrolls there first. */
    private fun find(text: String) { val m = hasText(text, substring = true); ui.waitUntil(8_000) { runCatching { ui.onNode(hasScrollToNodeAction()).performScrollToNode(m) }.isSuccess } }
    private fun press(name: String) { val m = (hasText(name) or hasContentDescription(name)) and hasClickAction(); ui.waitUntil(8_000) { ui.onAllNodes(m).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty() }
        val all = ui.onAllNodes(m); val last = all[all.fetchSemanticsNodes().lastIndex]; runCatching { last.performScrollTo() }; last.performSemanticsAction(SemanticsActions.OnClick) }
    private fun amount(v: String) = ui.onNode(hasSetTextAction() and hasContentDescription("Amount (₹)")).performTextReplacement(v)

    @Test fun whoStillGetsWhat_andPayingWithADate() {
        val ganesh = worker("Ganesh Mistri"); val before = now().summary
        open(S295WagesToPay::class).use {
            see("₹2,750"); see("₹7,300 was paid ahead"); see("2 of "); see("Remaining ₹2,500"); see("Remaining ₹250"); see("Paid ahead ₹7,300")
            press("Pay Ganesh Mistri"); see("Pay Ganesh Mistri"); see("Remaining after this payment")
            // The amount that remains is filled in. Part of it is paid, two days ago.
            assertEquals(1, ui.onAllNodes(hasSetTextAction() and hasText("2,500")).fetchSemanticsNodes().size)
            amount("1000"); see("₹1,500"); press("Save Payment"); see("₹1,000 paid to Ganesh Mistri"); see("Remaining to pay: ₹1,500"); press("Done"); see("Remaining ₹1,500"); see("₹1,750")
        }
        val p = now().ledger.payments.maxBy { it.id }; assertEquals(listOf(ganesh, 100_000L, PaymentType.PAYMENT, today, PaymentMode.CASH, "Ganesh Mistri"), listOf(p.workerId, p.amountPaise, p.type, p.epochDay, p.mode, p.payeeName))
        assertEquals(Money.rupees(1_500), position(ganesh).due); assertEquals("the money counts once", before.totalPaid + Money.rupees(1_000), now().summary.totalPaid); assertEquals("a payment is no cost", before.totalCost, now().summary.totalCost)
        // The page of this one mistri: days and payments with their dates, and what remained after each.
        open(S293WorkerAccount::class, "{\"workerId\":$ganesh}").use { see("₹1,500"); see("Paid, Cash"); see("−₹1,000"); see("Remaining ₹1,500"); find("Remaining ₹2,500"); find("+₹700") }
        // And in the daily attendance, next to the name.
        open(S056DailyAttendanceSheet::class).use { find("Remaining ₹1,500"); find("Paid ahead ₹7,300"); find("Remaining ₹250") }
    }

    @Test fun moreThanRemains_isAskedAbout_andBecomesAnAdvance() {
        val ganesh = worker("Ganesh Mistri")
        open(S294PayWorker::class, "{\"workerId\":$ganesh}").use {
            see("Remaining after this payment"); amount("3000"); see("Of it an advance"); press("Save Payment"); see("₹500 more than remains"); assertEquals("nothing is stored before the answer", Money.rupees(2_500), position(ganesh).due)
            press("Save anyway"); see("₹3,000 paid to Ganesh Mistri"); see("Nothing remains to be paid.")
        }
        val stored = now().ledger.payments.filter { it.workerId == ganesh }.sortedBy { it.id }.takeLast(2); assertEquals(listOf(PaymentType.PAYMENT to 250_000L, PaymentType.ADVANCE to 50_000L), stored.map { it.type to it.amountPaise })
        assertEquals(Money.ZERO, position(ganesh).due); assertEquals(Money.rupees(500), position(ganesh).paidOver)
    }

    /** The sample's account A is already paid ₹7,050 more than it cost. Suresh still gets his ₹250, and it is said what that does to the account. */
    @Test fun aLabourerOnAnOverpaidAccount_isPaid_withAWarning() {
        val suresh = worker("Suresh Labour")
        open(S294PayWorker::class, "{\"workerId\":$suresh}").use { see("Remaining after this payment"); press("Save Payment"); see("as a whole is paid ₹7,300 more"); press("Save anyway"); see("₹250 paid to Suresh Labour") }
        assertEquals(Money.ZERO, position(suresh).due); assertEquals("nobody else's money moved", Money.rupees(7_300), position(worker("Ramesh Mistri")).paidOver); assertEquals(Money.rupees(7_300), now().summary.unverifiedOverpayment); assertEquals("dues of the others stay", Money.rupees(25_085), now().summary.grossDues)
    }

    /** One mistri with wages for two works: each has its own remaining amount, and paying one leaves the page and the other work as they are. */
    @Test fun twoWorks_areKeptApart_andThePageStays() {
        val ganesh = worker("Ganesh Mistri"); val a = now().ledger.accounts.first { it.code == "A" }.id
        runBlocking { workforce.markAll(project, List(4) { AttendanceDraft(ganesh, a, today - it, AttendanceStatus.PRESENT) }) }; assertEquals(Money.rupees(5_300), position(ganesh).due)
        open(S293WorkerAccount::class, "{\"workerId\":$ganesh}").use {
            // Four days at ₹700 for account A are more than the ₹2,500 left for B, so the page opens with A.
            see("₹2,800"); see("For other work: ₹2,500 to pay"); press("Pay ₹2,800"); see("Remaining after this payment"); press("Save Payment"); see("as a whole is paid"); press("Save anyway"); see("₹2,800 paid to Ganesh Mistri"); press("Done")
            see("For other work: ₹2,500 to pay"); see("Remaining ₹0"); press("B · Mistri work"); see("Pay ₹2,500")
        }
        assertEquals(Money.rupees(2_500), position(ganesh).due)
    }

    @Test fun payDay_theSameWageForTwo_isNoDuplicate_theSamePersonTwiceIsAsked() {
        val ganesh = worker("Ganesh Mistri"); val b = now().ledger.payments.first { it.workerId == ganesh }.workAccountId!!; val ramesh = worker("Ramesh Mistri")
        fun p(w: Long?, day: Long = today) = PaymentEntity(projectId = project, workAccountId = b, workerId = w, type = PaymentType.PAYMENT, amountPaise = 70_000, epochDay = day, mode = PaymentMode.CASH, createdAt = 0, updatedAt = 0)
        runBlocking { ledger.savePayment(p(ganesh)) }
        assertEquals(0, runBlocking { ledger.similarPayments(p(ramesh)) }.size); assertEquals(1, runBlocking { ledger.similarPayments(p(ganesh, today - 3)) }.size); assertEquals("without a name it may be the same", 1, runBlocking { ledger.similarPayments(p(null)) }.size)
        runBlocking { ledger.savePayment(p(ramesh)) }; assertEquals("no finding for account B", 0, now().ledger.issues.count { it.workAccountId == b && it.type.name == "DUPLICATE_PAYMENT" && it.status.name == "OPEN" })
        runBlocking { ledger.savePayment(p(ganesh, today - 1)) }; assertEquals("the same mistri twice is one", 1, now().ledger.issues.count { it.workAccountId == b && it.type.name == "DUPLICATE_PAYMENT" && it.status.name == "OPEN" })
    }
}

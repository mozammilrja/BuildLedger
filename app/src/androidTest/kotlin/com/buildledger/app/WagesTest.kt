package com.buildledger.app

import android.app.Activity
import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.pdf.PdfRenderer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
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
import androidx.test.platform.app.InstrumentationRegistry
import com.buildledger.core.common.Outcome
import com.buildledger.core.data.repo.AllocationRepository
import com.buildledger.core.data.repo.AttendanceDraft
import com.buildledger.core.data.repo.FinanceRepository
import com.buildledger.core.data.repo.LedgerRepository
import com.buildledger.core.data.repo.ProjectRepository
import com.buildledger.core.data.repo.WorkforceRepository
import com.buildledger.core.database.BuildLedgerDatabase
import com.buildledger.core.database.entity.PaymentEntity
import com.buildledger.core.database.entity.WorkAccountEntity
import com.buildledger.core.finance.Recipient
import com.buildledger.core.finance.WorkforceMath
import com.buildledger.core.model.AttendanceStatus
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import com.buildledger.core.model.PaymentMode
import com.buildledger.core.model.PaymentType
import com.buildledger.core.model.PricingMethod
import com.buildledger.core.navigation.S056DailyAttendanceSheet
import com.buildledger.core.navigation.S073AddPayment
import com.buildledger.core.navigation.S084PaymentReceiptPreview
import com.buildledger.core.navigation.S293WorkerAccount
import com.buildledger.core.navigation.S294PayWorker
import com.buildledger.core.navigation.S295WagesToPay
import com.buildledger.core.navigation.S296PaidToWhom
import com.buildledger.core.navigation.S298WorkCategory
import com.buildledger.core.ui.inr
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
    @Inject lateinit var projects: ProjectRepository
    @Inject lateinit var db: BuildLedgerDatabase
    private var project = 0L; private val today = LocalDate.now().toEpochDay()

    @Before fun setUp(): Unit = runBlocking { hilt.inject(); sample.settings(); project = sample.build() }
    @After fun tearDown(): Unit = runBlocking { sample.remove() }

    private fun now() = runBlocking { finance.observeFinance(project).first() }
    private fun worker(name: String) = runBlocking { workforce.observeWorkers().first().first { it.name == name && it.isActive && it.id in now().ledger.attendance.map { a -> a.workerId } }.id }
    private fun position(id: Long) = now().let { WorkforceMath.position(id, finance.attendanceFacts(it), FinanceRepository.workerPayments(it)) }
    private fun open(r: KClass<*>, args: String = "{}") = ActivityScenario.launch<MainActivity>(Intent(ApplicationProvider.getApplicationContext<Context>(), MainActivity::class.java).putExtra("bl_route", r.simpleName).putExtra("bl_args", args))
    private fun see(text: String) = ui.orSaysWhatIsThere("\"$text\"") { ui.waitUntil(8_000) { ui.onAllNodes(hasText(text, substring = true), useUnmergedTree = true).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty() } }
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

    /** Opens the selection right below the label [field] and takes [option]. */
    private fun choose(field: String, option: String) { val label = hasText(field) or hasText("$field *"); val list = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.DropdownList); fun shown(m: SemanticsMatcher, raw: Boolean = false) = ui.onAllNodes(m, useUnmergedTree = raw).fetchSemanticsNodes(atLeastOneRootRequired = false)
        ui.waitUntil("selection: $field", 8_000) { shown(label, true).isNotEmpty() && shown(list).isNotEmpty() }; val top = shown(label, true).maxOf { it.positionInRoot.y }; val at = shown(list).withIndex().filter { it.value.positionInRoot.y >= top }.minBy { it.value.positionInRoot.y }.index
        ui.onAllNodes(list)[at].performSemanticsAction(SemanticsActions.OnClick); press(option) }

    /** For everybody, or for one of them by name: to look at, to download in one step, to send. The PDF says what the app says. */
    @Test fun paymentPdf_forAll_andForOneByName_downloadedAndShared() {
        val inst = InstrumentationRegistry.getInstrumentation(); val files = inst.targetContext.contentResolver; val ganesh = worker("Ganesh Mistri"); val before = now(); sample.removeDownloads()
        val chooser = Instrumentation.ActivityMonitor(IntentFilter(Intent.ACTION_CHOOSER), Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null), true)
        fun pages(name: String): Int { val (_, uri) = sample.downloads().single { it.first.startsWith(name) && it.first.endsWith(".pdf") } /* Android adds "(1)" if another app has put a file of that name there */; return files.openFileDescriptor(uri, "r")!!.use { f -> PdfRenderer(f).use { it.pageCount } } }; val date = IndianFormat.date(today).replace('/', '-')
        open(S295WagesToPay::class).use {
            press("Payment PDF"); see("All workers (3)"); see("Remaining to pay, everybody together"); see("₹2,750"); see("Paid ahead, kept apart"); see("₹7,300"); press("Download"); see("Saved in Downloads: All_workers_payments_$date")
            choose("For whom", "Ganesh Mistri, Mistri"); see("Remaining to pay"); see("₹2,500"); ui.waitUntil("only Ganesh", 8_000) { ui.onAllNodes(hasText("₹2,750"), useUnmergedTree = true).fetchSemanticsNodes(atLeastOneRootRequired = false).isEmpty() }; press("Download"); see("Saved in Downloads: Ganesh_Mistri_payments_$date")
            inst.addMonitor(chooser); try { press("Share PDF"); ui.waitUntil("Android is asked where to send it", 8_000) { chooser.hits == 1 } } finally { inst.removeMonitor(chooser) }
            // A period of its own: what remained before is said first.
            press("Last 7 days"); see("Remaining before ${IndianFormat.date(today - 6)}"); see("Remaining to pay on ${IndianFormat.date(today)}"); press("Choose dates"); see("From"); press("All dates")
        }
        assertEquals(1, pages("Ganesh_Mistri_payments_$date")); assertTrue(pages("All_workers_payments_$date") >= 1)
        // One kind of work, from its own page: only what belongs to it. From there to everything, and to one type of worker.
        val category = db.openHelper.readableDatabase.query("SELECT id FROM work_categories WHERE name LIKE 'Tiles%'").use { it.moveToFirst(); it.getLong(0) }
        val tiles = runBlocking { projects.saveAccount(WorkAccountEntity(projectId = project, categoryId = category, code = "T", name = "Kitchen tiles", pricing = PricingMethod.DAILY_WAGE, unit = "day", createdAt = 0, updatedAt = 0)) as Outcome.Success }.value; runBlocking { workforce.mark(project, AttendanceDraft(ganesh, tiles, today, AttendanceStatus.PRESENT)) }
        open(S298WorkCategory::class, "{\"categoryId\":$category}").use { find("Payment PDF"); press("Payment PDF"); see("Tiles & flooring"); see("All workers (1)"); see("₹700"); choose("For which work", "All kinds of work"); see("All workers (3)"); see("₹3,450"); choose("For whom", "All: Mistri (2)"); see("₹3,200"); press("Download"); see("Saved in Downloads: Mistri_payments_$date") }
        runBlocking { db.openHelper.writableDatabase.run { execSQL("DELETE FROM attendance WHERE workAccountId = $tiles"); execSQL("DELETE FROM work_accounts WHERE id = $tiles") } }
        // The same from the worker's own page. Looking at a PDF, or sending it, changes nothing.
        open(S293WorkerAccount::class, "{\"workerId\":$ganesh}").use { press("Payment PDF"); see("Ganesh Mistri, Mistri"); see("₹2,500"); see("Days worked") }; assertEquals(before.ledger, now().ledger)
        // And the receipt of one payment says what remained after it.
        val last = before.ledger.payments.filter { it.workerId == ganesh }.maxWith(compareBy({ it.epochDay }, { it.id })); open(S084PaymentReceiptPreview::class, "{\"paymentId\":${last.id}}").use { see("REMAINING AFTER IT") }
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

    private fun paid(rupees: Long) = now().ledger.payments.filter { it.projectId == project && it.amountPaise == rupees * 100 }.sortedBy { it.epochDay }
    private fun on(p: PaymentEntity) = "${Money(p.amountPaise).inr()} on ${IndianFormat.date(p.epochDay)}"

    /** Every payment of the first versions is like this. What remains is too high until somebody says whose money it was; that is one tap each, or one for all names. */
    @Test fun paymentsOfTheFirstVersions_countWhenSomebodySaysWhoGotThem() {
        val ganesh = worker("Ganesh Mistri"); val suresh = worker("Suresh Labour"); val ramesh = worker("Ramesh Mistri"); val wanted = listOf(ganesh, suresh, ramesh).map(::position); val before = now().summary
        sample.asInTheFirstVersions(); assertEquals(listOf(7_000L, 2_250L, 10_000L).map(Money::rupees), listOf(ganesh, suresh, ramesh).map { position(it).due }); assertEquals("nobody's, but paid", before, now().summary)
        open(S295WagesToPay::class).use {
            see("₹19,250"); see("₹4,500 not counted yet"); see("₹17,300 not counted yet"); press("₹23,800 not counted for anybody"); see("Who got this money?"); see("4 payments for daily wages")
            press("It was Ganesh Mistri, ${on(paid(4_500)[0])}"); see("₹4,500 counted for Ganesh Mistri"); assertEquals(Money.rupees(2_500), position(ganesh).due)
            press("Take back"); ui.waitUntil(8_000) { position(ganesh).due == Money.rupees(7_000) }
            press("Count all 3 that are clear"); see("Ramesh Mistri: ₹17,300 in 2 payments"); see("Ganesh Mistri: ₹4,500"); press("Yes, count"); see("₹21,800 counted for the workers named"); see("₹2,000")
            press("Choose who it was, ${on(paid(2_000)[0])}"); see("Who got ₹2,000?"); see("Labour, remaining ₹2,250"); press("Suresh Labour"); see("₹2,000 counted for Suresh Labour"); see("Every payment has its worker")
        }
        assertEquals("as if the workers had been chosen from the start", wanted, listOf(ganesh, suresh, ramesh).map(::position)); assertEquals("the totals never moved", before, now().summary)
    }

    /** The same amount twice looks like a payment entered twice, until it is said that two people got it. */
    @Test fun somebodyElseGotIt_andItIsNoDuplicateAnyMore() {
        val suresh = worker("Suresh Labour"); sample.asInTheFirstVersions(); val (first, second) = paid(8_650)
        fun open() = now().ledger.issues.count { it.type.name == "DUPLICATE_PAYMENT" && it.status.name == "OPEN" }
        assertEquals(1, open())
        open(S296PaidToWhom::class).use { press("It was Ramesh Mistri, ${on(first)}"); see("₹8,650 counted for Ramesh Mistri"); press("Somebody else, ${on(second)}"); see("Who got ₹8,650?"); press("Suresh Labour"); see("₹8,650 counted for Suresh Labour"); ui.waitUntil(8_000) { open() == 0 } }
        assertEquals(Money.rupees(8_650 - 2_250), position(suresh).paidOver)
    }

    /** Two phones say it apart, and both answers arrive: that isn't hidden, and the page of the payment puts it right. */
    @Test fun countedForTwo_isShown_andPutRight() {
        val ganesh = worker("Ganesh Mistri"); val suresh = worker("Suresh Labour"); val p = paid(4_500)[0]
        runBlocking { db.allocationDao().insert(listOf(AllocationRepository.row(p, Recipient.worker(suresh), Money.rupees(4_500), Money.rupees(4_500), "other phone", "", 0))) }
        open(S293WorkerAccount::class, "{\"workerId\":$ganesh}").use { press("₹4,500 counted twice"); see("${on(p)}: more is counted"); press("₹4,500 counted twice"); see("Received by"); see("Suresh Labour") }
    }

    /** Paying somebody whose money may already have been paid: the page says so, before and when saving. Several people: shared on the page of the payment. */
    @Test fun moneyOnTheWork_isMentionedBeforePayingAgain() {
        val ganesh = worker("Ganesh Mistri"); sample.asInTheFirstVersions(); val p = paid(4_500)[0]; val count = now().ledger.payments.size
        open(S294PayWorker::class, "{\"workerId\":$ganesh}").use { see("₹4,500 not counted yet"); amount("4500"); press("Save Payment"); see("₹4,500 was already recorded for this work on ${IndianFormat.date(p.epochDay)}, without saying who got it."); press("Cancel"); assertEquals(count, now().ledger.payments.size) }
        open(S296PaidToWhom::class).use { press("Somebody else, ${on(paid(8_650)[0])}"); press("Several people"); see("Received by") }
    }

    /** The ordinary payment form: a name that can only mean one worker of this work counts for them. The form says so before saving, and it can be switched off. */
    @Test fun aNameTypedInThePaymentForm_counts_unlessItIsSwitchedOff() {
        val ganesh = worker("Ganesh Mistri"); val b = now().ledger.accounts.first { it.code == "B" }.id
        fun type(field: String, v: String) = ui.onNode(hasSetTextAction() and hasContentDescription(field)).performTextReplacement(v)
        fun pay(rupees: Long, name: String, look: () -> Unit): PaymentEntity { open(S073AddPayment::class, "{\"accountId\":$b}").use { see("Mistri work"); type("Amount (₹)", "$rupees"); type("Paid to", name); look(); press("Save Payment"); ui.waitUntil(8_000) { paid(rupees).isNotEmpty() } }; return paid(rupees).single() }
        assertEquals(ganesh, pay(300, "ganesh") { see("Count it for Ganesh Mistri") }.workerId); assertEquals(Money.rupees(2_200), position(ganesh).due)
        assertEquals("switched off it is only a text", null, pay(400, "Ganesh Mistri") { press("Count it for Ganesh Mistri") }.workerId); assertEquals(Money.rupees(2_200), position(ganesh).due)
        assertEquals("nobody of this work", null, pay(500, "Gupta Traders") { ui.waitForIdle(); assertEquals(0, ui.onAllNodes(hasText("Count it for", substring = true)).fetchSemanticsNodes().size) }.workerId)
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

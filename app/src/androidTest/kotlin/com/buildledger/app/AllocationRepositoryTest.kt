package com.buildledger.app

import android.content.Context
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.buildledger.core.common.Outcome
import com.buildledger.core.common.SystemTimeSource
import com.buildledger.core.data.prefs.UserPreferencesRepository
import com.buildledger.core.data.repo.AllocationRepository
import com.buildledger.core.data.repo.FinanceRepository
import com.buildledger.core.data.repo.LedgerRepository
import com.buildledger.core.data.repo.ProjectRepository
import com.buildledger.core.data.repo.Recorder
import com.buildledger.core.database.BuildLedgerDatabase
import com.buildledger.core.database.entity.ContractorEntity
import com.buildledger.core.database.entity.PaymentEntity
import com.buildledger.core.database.entity.ProjectEntity
import com.buildledger.core.database.entity.WorkAccountEntity
import com.buildledger.core.database.entity.WorkerAssignmentEntity
import com.buildledger.core.database.entity.WorkerEntity
import com.buildledger.core.finance.Recipient
import com.buildledger.core.finance.WorkforceMath
import com.buildledger.core.model.Money
import com.buildledger.core.model.PaymentMode
import com.buildledger.core.model.PaymentType
import com.buildledger.core.model.PricingMethod
import com.buildledger.core.model.WorkerRole
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/** Explicit payment allocations (schema v5) through the real repositories and Room. */
@RunWith(AndroidJUnit4::class)
class AllocationRepositoryTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs = UserPreferencesRepository(context)
    private var savedActive = 0L
    private lateinit var db: BuildLedgerDatabase
    private lateinit var finance: FinanceRepository
    private lateinit var ledger: LedgerRepository
    private lateinit var alloc: AllocationRepository
    private var project = 0L; private var account = 0L; private var other = 0L
    private var ramesh = 0L; private var suresh = 0L; private var outsider = 0L; private var gupta = 0L
    private val today = LocalDate.now().toEpochDay()
    private fun r(v: Long) = Money.rupees(v)

    @Before fun setUp(): Unit = runBlocking {
        savedActive = prefs.current().activeProjectId
        db = Room.inMemoryDatabaseBuilder(context, BuildLedgerDatabase::class.java).build()
        val time = SystemTimeSource(); val rec = Recorder(db.siteDao(), time)
        finance = FinanceRepository(db.projectDao(), db.workforceDao(), db.ledgerDao(), db.materialDao(), db.siteDao(), db.retentionDao(), db.allocationDao(), Dispatchers.Default)
        ledger = LedgerRepository(db, db.ledgerDao(), finance, rec, time)
        alloc = AllocationRepository(db, db.allocationDao(), db.ledgerDao(), rec, time)
        val projects = ProjectRepository(db, db.projectDao(), prefs, rec, time)
        projects.ensureDefaultCategories()
        project = (projects.saveProject(ProjectEntity(name = "Allocation test ${System.nanoTime()}", startEpochDay = today - 30, createdAt = 0, updatedAt = 0)) as Outcome.Success).value
        val cat = db.projectDao().observeCategories().first().first().id
        gupta = db.workforceDao().insertContractor(ContractorEntity(name = "Gupta ${System.nanoTime()}", createdAt = 0, updatedAt = 0))
        account = (projects.saveAccount(WorkAccountEntity(projectId = project, categoryId = cat, code = "A", name = "Labour", pricing = PricingMethod.FIXED,
            contractAmountPaise = r(100_000).paise, contractorId = gupta, createdAt = 0, updatedAt = 0)) as Outcome.Success).value
        other = (projects.saveAccount(WorkAccountEntity(projectId = project, categoryId = cat, code = "B", name = "Other", pricing = PricingMethod.FIXED,
            contractAmountPaise = r(50_000).paise, createdAt = 0, updatedAt = 0)) as Outcome.Success).value
        fun worker(name: String) = runBlocking { db.workforceDao().insertWorker(WorkerEntity(name = "$name ${System.nanoTime()}", role = WorkerRole.LABOUR, createdAt = 0, updatedAt = 0)) }
        ramesh = worker("Ramesh"); suresh = worker("Suresh"); outsider = worker("Outsider")
        db.workforceDao().insertAssignment(WorkerAssignmentEntity(workerId = ramesh, workAccountId = account, fromEpochDay = today - 10))
        db.workforceDao().insertAssignment(WorkerAssignmentEntity(workerId = suresh, workAccountId = account, fromEpochDay = today - 10))
        db.workforceDao().insertAssignment(WorkerAssignmentEntity(workerId = outsider, workAccountId = other, fromEpochDay = today - 10))
    }

    @After fun tearDown(): Unit = runBlocking { db.close(); prefs.setActiveProject(savedActive) }

    private suspend fun pay(rupees: Long, worker: Long? = null, contractor: Long? = null, type: PaymentType = PaymentType.PAYMENT, acc: Long = account): Long =
        (ledger.savePayment(PaymentEntity(projectId = project, workAccountId = acc, workerId = worker, contractorId = contractor, type = type,
            amountPaise = r(rupees).paise, epochDay = today, mode = PaymentMode.CASH, reference = "T${System.nanoTime()}", createdAt = 0, updatedAt = 0)) as Outcome.Success).value

    private suspend fun pf() = finance.observeFinance(project).first()
    private suspend fun workerPaid(w: Long) = WorkforceMath.paid(FinanceRepository.workerPayments(pf()).filter { it.workerId == w }.map { it.line })
    private suspend fun rows() = db.allocationDao().project(project)

    /** allocated + unallocated == the account's net paid (engine), after every step. */
    private suspend fun assertReconciles() {
        val f = pf()
        listOf(account, other).forEach { a ->
            val b = FinanceRepository.allocationBalance(f, a)
            assertEquals(f.account(a)!!.totalPaid, b.netRecorded)
            assertEquals(b.netRecorded, b.allocated + b.unallocated)
        }
    }

    @Test fun directWorkerPayment_isAllocatedOnce_accountLevelStaysUnallocated(): Unit = runBlocking {
        pay(6_000, worker = ramesh)
        pay(4_000) // account-level
        assertEquals(r(6_000), workerPaid(ramesh)); assertEquals(r(0), workerPaid(suresh))
        val b = FinanceRepository.allocationBalance(pf(), account)
        assertEquals(r(10_000), b.netRecorded); assertEquals(r(6_000), b.allocated); assertEquals(r(4_000), b.unallocated)
        assertEquals(1, rows().size)
        assertReconciles()
    }

    @Test fun groupPartialAndCorrection_keepHistory(): Unit = runBlocking {
        val p = pay(10_000)
        assertTrue(alloc.allocate(p, mapOf(Recipient.worker(ramesh) to r(4_000), Recipient.worker(suresh) to r(3_000)), "", "g1") is Outcome.Success)
        assertEquals(r(4_000), workerPaid(ramesh)); assertEquals(r(3_000), workerPaid(suresh))
        assertEquals(r(3_000), FinanceRepository.allocationBalance(pf(), account).unallocated)
        assertTrue("reason required", alloc.allocate(p, mapOf(Recipient.worker(ramesh) to r(2_000)), "", "c1") is Outcome.Invalid)
        assertTrue(alloc.allocate(p, mapOf(Recipient.worker(ramesh) to r(2_000), Recipient.contractor(gupta) to r(2_000)), "Half was for Gupta", "c2") is Outcome.Success)
        assertEquals(r(2_000), workerPaid(ramesh))
        assertEquals(4, rows().size) // 2 original + 2 correction rows; nothing updated in place
        assertEquals(r(10_000), pf().account(account)!!.totalPaid) // allocations never change the account
        assertReconciles()
    }

    /** Page 296: one tap gives what is open to one person, a second tap nothing more, and it can be taken back as long as nobody changed it. */
    @Test fun givingWhatIsOpen_andTakingItBack(): Unit = runBlocking {
        fun <T> Outcome<T>.ok() = (this as Outcome.Success).value
        val p = pay(10_000); val w = Recipient.worker(ramesh); val v = Recipient.worker(suresh)
        assertTrue(alloc.allocate(p, mapOf(w to r(4_000)), "", "part") is Outcome.Success)
        val g = alloc.give(p, v).ok(); assertEquals(AllocationRepository.Given(p, v, r(0), r(6_000)), g); assertEquals(r(4_000), workerPaid(ramesh)); assertEquals(r(6_000), workerPaid(suresh)); assertReconciles()
        assertTrue("nothing is left", alloc.give(p, w) is Outcome.Invalid); assertTrue(alloc.takeBack(g) is Outcome.Success); assertEquals(r(0), workerPaid(suresh)); assertEquals("what was there before stays", r(4_000), workerPaid(ramesh))
        val rest = alloc.give(p, w).ok(); assertEquals(r(10_000), workerPaid(ramesh)); assertTrue(alloc.takeBack(rest) is Outcome.Success); assertEquals(r(4_000), workerPaid(ramesh)); assertReconciles()
        assertTrue("not on this work", alloc.give(p, Recipient.worker(outsider)) is Outcome.Invalid); val last = alloc.give(p, v).ok(); assertTrue(alloc.allocate(p, mapOf(v to r(1_000)), "Shared again", "later") is Outcome.Success)
        assertTrue("changed since", alloc.takeBack(last) is Outcome.Invalid); assertEquals(r(1_000), workerPaid(suresh)); assertEquals("every step is in the history", 7, rows().size)
        val gone = pay(500); ledger.deletePayment(gone, "Wrong"); assertTrue(alloc.give(gone, w) is Outcome.Invalid); assertTrue(alloc.give(-5, w) is Outcome.Failure)
    }

    /** The same wage for two people is no duplicate, also when it was said later who got it. */
    @Test fun whoGotIt_countsForTheQuestionOfDuplicates(): Unit = runBlocking {
        fun open() = runBlocking { pf().ledger.issues.count { it.type.name == "DUPLICATE_PAYMENT" && it.status.name == "OPEN" } }
        val a = pay(700); val b = pay(700); assertEquals(1, open())
        alloc.give(a, Recipient.worker(ramesh)); val g = alloc.give(b, Recipient.worker(suresh)) as Outcome.Success; ledger.detectDiscrepancies(project, account); assertEquals(0, open())
        alloc.takeBack(g.value); ledger.detectDiscrepancies(project, account); assertEquals("taken back: there again", 1, open()); alloc.give(b, Recipient.worker(suresh)); ledger.detectDiscrepancies(project, account); assertEquals(0, open())
        suspend fun similar(w: Long?) = ledger.similarPayments(PaymentEntity(projectId = project, workAccountId = account, workerId = w, type = PaymentType.PAYMENT, amountPaise = 70_000, epochDay = today, mode = PaymentMode.CASH, createdAt = 0, updatedAt = 0)).map { it.id }
        assertEquals(listOf(a), similar(ramesh)); assertEquals(listOf(b), similar(suresh)); assertEquals(setOf(a, b), similar(null).toSet())
        pay(900); pay(900); assertEquals(1, open()); val c = pay(700, worker = ramesh); assertEquals("a second time for the same one, beside the other pair", 2, open()); ledger.deletePayment(c, "Twice"); assertEquals("only what is gone is resolved", 1, open())
        // What a person has decided isn't asked again.
        val left = pf().ledger.issues.first { it.type.name == "DUPLICATE_PAYMENT" && it.status.name == "OPEN" }; ledger.resolveIssue(left.id, com.buildledger.core.model.ReconciliationStatus.RESOLVED, "Two real payments"); ledger.detectDiscrepancies(project, account); assertEquals(0, open())
    }

    /**
     * The owner's own case of 28/12/2026: too much is paid on a work. Each of the three decisions takes the warning away, for the amount it was about; if more is overpaid later, it is asked again, and
     * nothing that was paid ever changes.
     */
    @Test fun anOverpayment_isAskedAboutOnce_andAgainWhenItGrows(): Unit = runBlocking {
        fun finding() = runBlocking { pf().ledger.issues.single { it.type.name == "OVERPAYMENT" && it.workAccountId == account } }
        fun warned() = runBlocking { pf().summary.unverifiedOverpayment }
        fun over() = runBlocking { pf().account(account)!!.overpayment }
        pay(120_000); val first = over(); assertTrue(first.isPositive); assertEquals(first, warned()); assertEquals("OPEN", finding().status.name)
        var paid = pf().summary.totalPaid
        for ((n, decision) in listOf(com.buildledger.core.model.ReconciliationStatus.VERIFIED, com.buildledger.core.model.ReconciliationStatus.RESOLVED, com.buildledger.core.model.ReconciliationStatus.DISMISSED).withIndex()) {
            assertTrue("a note is needed", ledger.resolveIssue(finding().id, decision, " ") is Outcome.Invalid); assertEquals(over(), warned())
            assertTrue(ledger.resolveIssue(finding().id, decision, "Paid in advance") is Outcome.Success); assertEquals("$decision", r(0), warned()); assertEquals(paid, pf().summary.totalPaid); assertEquals(over(), pf().summary.verifiedCredit)
            ledger.detectDiscrepancies(project, account); assertEquals("not asked again by itself", r(0), warned()); assertEquals(decision, finding().status)
            // A payment more, of an amount of its own so that it is no duplicate.
            val p = pay(100L + n); paid = pf().summary.totalPaid; assertEquals("more is a new question", over(), warned()); assertEquals("OPEN", finding().status.name); assertEquals(over().paise, finding().amountPaise)
            ledger.deletePayment(p, "Typed by mistake"); paid = pf().summary.totalPaid; assertEquals("OPEN", finding().status.name)
        }
        // Part of it goes and comes back: the decision has shrunk with it, so it is a question again.
        val part = pay(500); ledger.resolveIssue(finding().id, com.buildledger.core.model.ReconciliationStatus.VERIFIED, "Right"); assertEquals(r(0), warned()); ledger.deletePayment(part, "Away"); assertEquals("less than decided", r(0), warned()); assertEquals(over().paise, finding().amountPaise); val again = pay(400); assertEquals(over(), warned()); ledger.deletePayment(again, "Away")
        // All of it goes, and a new one of the same size comes months later: what was decided about the old one doesn't count for it.
        ledger.resolveIssue(finding().id, com.buildledger.core.model.ReconciliationStatus.DISMISSED, "Right"); assertEquals(r(0), warned()); val all = pf().ledger.payments.filter { it.deletedAt == null }.map { it.id }; all.forEach { ledger.deletePayment(it, "Away") }
        assertEquals("RESOLVED", finding().status.name); pay(120_000); assertEquals("a new one", over(), warned()); assertEquals("OPEN", finding().status.name)
        // "Decide again" opens it once more; and what goes away by itself is no decision for later.
        assertTrue(ledger.resolveIssue(finding().id, com.buildledger.core.model.ReconciliationStatus.VERIFIED, "Right") is Outcome.Success); assertEquals(r(0), warned()); ledger.resolveIssue(finding().id, com.buildledger.core.model.ReconciliationStatus.OPEN, ""); assertEquals(over(), warned())
        pf().ledger.payments.filter { it.deletedAt == null }.forEach { ledger.deletePayment(it.id, "Away") }; assertEquals(r(0), warned()); assertTrue(!over().isPositive); assertEquals("RESOLVED", finding().status.name)
        pay(120_000); assertEquals("there again", over(), warned()); assertEquals("OPEN", finding().status.name)
    }

    @Test fun ineligibleRecipient_andOverAllocation_rejected(): Unit = runBlocking {
        val p = pay(5_000)
        assertTrue(alloc.allocate(p, mapOf(Recipient.worker(outsider) to r(1_000)), "", "x") is Outcome.Invalid)
        assertTrue(alloc.allocate(p, mapOf(Recipient.worker(ramesh) to r(5_001)), "", "y") is Outcome.Invalid)
        assertEquals(0, rows().size)
    }

    @Test fun duplicateOperation_isIdempotent(): Unit = runBlocking {
        val p = pay(5_000)
        val a = alloc.allocate(p, mapOf(Recipient.worker(ramesh) to r(5_000)), "", "same") as Outcome.Success
        val b = alloc.allocate(p, mapOf(Recipient.worker(ramesh) to r(5_000)), "", "same") as Outcome.Success
        assertEquals(a.value, b.value)
        assertTrue(alloc.allocate(p, mapOf(Recipient.worker(suresh) to r(5_000)), "", "same") is Outcome.Invalid)
        assertEquals(1, rows().size); assertEquals(r(5_000), workerPaid(ramesh))
    }

    @Test fun concurrentAttempts_neverExceedThePayment(): Unit = runBlocking {
        val p = pay(10_000)
        val results = (1..8).map { i ->
            async(Dispatchers.IO) { alloc.allocate(p, mapOf(Recipient.worker(if (i % 2 == 0) ramesh else suresh) to r(3_000L + i)), "", "conc-$i") }
        }.awaitAll()
        val allocated = FinanceRepository.allocationBalance(pf(), account).allocated
        assertTrue("allocated $allocated", allocated <= r(10_000))
        assertTrue(results.count { it is Outcome.Success } in 1..3)
        assertReconciles()
    }

    @Test fun reversalAndDelete_removeWorkerPaid_refundReducesIt(): Unit = runBlocking {
        val p1 = pay(6_000, worker = ramesh)
        val p2 = pay(3_000, worker = ramesh)
        assertEquals(r(9_000), workerPaid(ramesh))
        assertTrue(ledger.reversePayment(p1, "Cheque bounced") is Outcome.Success)
        assertEquals(r(3_000), workerPaid(ramesh))
        assertTrue("reversed payment can't be re-allocated", alloc.allocate(p1, mapOf(Recipient.worker(suresh) to r(1_000)), "", "after") is Outcome.Invalid)
        ledger.deletePayment(p2, "Entered twice")
        assertEquals(r(0), workerPaid(ramesh))
        pay(8_000, worker = ramesh)
        pay(1_500, worker = ramesh, type = PaymentType.REFUND)
        assertEquals(r(6_500), workerPaid(ramesh))
        assertEquals(4, rows().size) // history of the reversed / deleted payments is kept; the reversal row has none
        assertReconciles()
    }

    @Test fun editingPayment_followsDirectAllocation_butProtectsManualOnes(): Unit = runBlocking {
        val p = pay(5_000, worker = ramesh)
        val e = db.ledgerDao().payment(p)!!
        assertTrue(ledger.savePayment(e.copy(workerId = suresh, amountPaise = r(4_000).paise)) is Outcome.Success)
        assertEquals(r(0), workerPaid(ramesh)); assertEquals(r(4_000), workerPaid(suresh))
        assertEquals(3, rows().size) // +5,000 Ramesh, then −5,000 Ramesh and +4,000 Suresh
        // Manual split: reducing the payment below it is refused; moving it to another account too.
        assertTrue(alloc.allocate(p, mapOf(Recipient.worker(suresh) to r(2_000), Recipient.worker(ramesh) to r(2_000)), "Split", "m") is Outcome.Success)
        val e2 = db.ledgerDao().payment(p)!!
        assertTrue(ledger.savePayment(e2.copy(amountPaise = r(3_000).paise)) is Outcome.Invalid)
        assertTrue(ledger.savePayment(e2.copy(workAccountId = other)) is Outcome.Invalid)
        assertTrue(ledger.savePayment(e2.copy(notes = "note only")) is Outcome.Success)
        assertEquals(r(2_000), workerPaid(ramesh)); assertEquals(r(2_000), workerPaid(suresh))
        assertReconciles()
    }
}

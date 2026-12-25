package com.buildledger.app

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.buildledger.core.common.Outcome
import com.buildledger.core.common.SystemTimeSource
import com.buildledger.core.data.prefs.UserPreferencesRepository
import com.buildledger.core.data.repo.DemoDataSeeder
import com.buildledger.core.data.repo.FinanceRepository
import com.buildledger.core.data.repo.LedgerRepository
import com.buildledger.core.data.repo.ProjectRepository
import com.buildledger.core.data.repo.Recorder
import com.buildledger.core.data.repo.SearchRepository
import com.buildledger.core.data.repo.SiteRepository
import com.buildledger.core.data.repo.WorkforceRepository
import com.buildledger.core.database.BuildLedgerDatabase
import com.buildledger.core.database.entity.PaymentEntity
import com.buildledger.core.finance.BalanceStatus
import com.buildledger.core.model.Money
import com.buildledger.core.model.PaymentMode
import com.buildledger.core.model.PaymentType
import com.buildledger.core.model.ReconciliationStatus
import com.buildledger.core.model.ReconciliationType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Loads the Sharma Residence reference project through the real repositories into an in-memory Room database and checks
 * that the totals the UI shows match the approved figures. Uses an in-memory DB so the device's own data is untouched.
 */
@RunWith(AndroidJUnit4::class)
class SharmaResidenceEndToEndTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var db: BuildLedgerDatabase
    private lateinit var finance: FinanceRepository
    private lateinit var ledger: LedgerRepository
    private lateinit var workforce: WorkforceRepository
    private lateinit var seeder: DemoDataSeeder
    private lateinit var search: SearchRepository
    private lateinit var projects: ProjectRepository
    private val prefs = UserPreferencesRepository(context)
    private var savedActive = 0L

    @Before fun setUp() = runBlocking {
        savedActive = prefs.current().activeProjectId
        db = Room.inMemoryDatabaseBuilder(context, BuildLedgerDatabase::class.java).build()
        val time = SystemTimeSource()
        val rec = Recorder(db.siteDao(), time)
        projects = ProjectRepository(db, db.projectDao(), prefs, rec, time)
        workforce = WorkforceRepository(db, db.workforceDao(), rec, time)
        finance = FinanceRepository(db.projectDao(), db.workforceDao(), db.ledgerDao(), db.materialDao(), db.siteDao(), db.retentionDao(), db.allocationDao(), Dispatchers.Default)
        ledger = LedgerRepository(db, db.ledgerDao(), finance, rec, time)
        val site = SiteRepository(db, db.siteDao(), ledger, rec, time)
        seeder = DemoDataSeeder(projects, db.projectDao(), workforce, ledger, site, time)
        search = SearchRepository(db.siteDao())
    }

    @After fun tearDown() = runBlocking { db.close(); prefs.setActiveProject(savedActive) }

    @Test fun seededProject_reproducesApprovedTotals(): Unit = runBlocking {
        val pid = seeder.seed()
        val f = finance.observeFinance(pid).first()
        assertEquals(Money.rupees(281_835), f.summary.totalCost)
        assertEquals(Money.rupees(263_800), f.summary.totalPaid)
        assertEquals(Money.rupees(25_085), f.summary.grossDues)
        assertEquals(Money.rupees(7_050), f.summary.unverifiedOverpayment)
        assertEquals(Money.rupees(18_035), f.summary.netDifference)
        val byCode = f.workAccounts.associate { it.first.code to it.second }
        assertEquals(BalanceStatus.OVERPAID_PENDING, byCode.getValue("A").status)
        assertEquals(Money.rupees(2_500), byCode.getValue("B").outstanding)
        assertEquals(Money.rupees(10_000), byCode.getValue("C").outstanding)
        assertEquals(Money.rupees(12_585), byCode.getValue("D").outstanding)
        // Discrepancies are recorded for review, not corrected.
        val issues = f.ledger.issues.filter { it.workAccountId == f.workAccounts.first { a -> a.first.code == "A" }.first.id }
        assertTrue(issues.any { it.type == ReconciliationType.OVERPAYMENT && it.status == ReconciliationStatus.OPEN && it.amountPaise == 705_000L })
        assertTrue(issues.any { it.type == ReconciliationType.DUPLICATE_PAYMENT && it.amountPaise == 865_000L })
    }

    /** Worker-level attribution adds up to the account-level result (Account A overpaid by ₹7,050 = Ramesh −7,300 + Suresh +250). */
    @Test fun workerPayments_areAttributed(): Unit = runBlocking {
        val pid = seeder.seed()
        val workers = workforce.observeWorkers().first().associateBy { it.name }
        fun paid(name: String) = runBlocking { db.ledgerDao().observeWorkerPayments(workers.getValue(name).id).first().sumOf { it.amountPaise } }
        assertEquals(1_730_000L, paid("Ramesh Mistri")); assertEquals(200_000L, paid("Suresh Labour")); assertEquals(450_000L, paid("Ganesh Mistri"))
        // v5: worker-level paid comes from explicit allocations and matches; every account reconciles; totals unchanged.
        val f = finance.observeFinance(pid).first()
        val wp = FinanceRepository.workerPayments(f)
        fun allocated(name: String) = com.buildledger.core.finance.WorkforceMath.paid(wp.filter { it.workerId == workers.getValue(name).id }.map { it.line }).paise
        assertEquals(1_730_000L, allocated("Ramesh Mistri")); assertEquals(200_000L, allocated("Suresh Labour")); assertEquals(450_000L, allocated("Ganesh Mistri"))
        f.workAccounts.forEach { (a, sum) ->
            val b = FinanceRepository.allocationBalance(f, a.id)
            assertEquals(sum.totalPaid, b.netRecorded); assertEquals(b.netRecorded, b.allocated + b.unallocated)
        }
        assertEquals(Money.rupees(281_835), f.summary.totalCost); assertEquals(Money.rupees(263_800), f.summary.totalPaid)
        assertEquals(Money.rupees(25_085), f.summary.grossDues); assertEquals(Money.rupees(7_050), f.summary.unverifiedOverpayment)
        assertEquals(Money.rupees(18_035), f.summary.netDifference)
    }

    @Test fun rateChange_doesNotRewriteHistory(): Unit = runBlocking {
        val pid = seeder.seed()
        val ramesh = workforce.observeWorkers().first().first { it.name == "Ramesh Mistri" }
        workforce.changeRate(ramesh.id, 90_000, 0, 11_250, java.time.LocalDate.now().toEpochDay(), "Raise")
        assertEquals(Money.rupees(281_835), finance.observeFinance(pid).first().summary.totalCost)
    }

    @Test fun paymentReducesDues_andReversalRestoresThem(): Unit = runBlocking {
        val pid = seeder.seed()
        val d = finance.observeFinance(pid).first().workAccounts.first { it.first.code == "D" }.first
        val r = ledger.savePayment(PaymentEntity(projectId = pid, workAccountId = d.id, type = PaymentType.PAYMENT, amountPaise = 1_258_500,
            epochDay = java.time.LocalDate.now().toEpochDay(), mode = PaymentMode.UPI, createdAt = 0, updatedAt = 0)) as Outcome.Success
        var f = finance.observeFinance(pid).first()
        assertEquals(Money.ZERO, f.account(d.id)!!.outstanding)
        assertEquals(Money.rupees(281_835), f.summary.totalCost) // payments never change cost
        ledger.reversePayment(r.value, "Cheque bounced")
        f = finance.observeFinance(pid).first()
        assertEquals(Money.rupees(12_585), f.account(d.id)!!.outstanding)
    }

    /** Archiving hides an account from operational lists but never removes its history from totals. */
    @Test fun archivedAccounts_stayInProjectTotals(): Unit = runBlocking {
        val pid = seeder.seed()
        val b = finance.observeFinance(pid).first().workAccounts.first { it.first.code == "B" }.first
        projects.setAccountStatus(b.id, com.buildledger.core.model.WorkAccountStatus.ARCHIVED)
        val f = finance.observeFinance(pid).first()
        assertEquals(Money.rupees(281_835), f.summary.totalCost)
        assertEquals(Money.rupees(263_800), f.summary.totalPaid)
        assertEquals(Money.rupees(25_085), f.summary.grossDues)
        assertEquals(Money.rupees(7_050), f.summary.unverifiedOverpayment)
        assertTrue(f.activeWorkAccounts.none { it.first.id == b.id })
        assertTrue(f.archivedWorkAccounts.any { it.first.id == b.id && it.second.outstanding == Money.rupees(2_500) })
    }

    @Test fun duplicateProjectName_isRejected(): Unit = runBlocking {
        seeder.seed()
        val r = projects.saveProject(com.buildledger.core.database.entity.ProjectEntity(name = "Sharma Residence", startEpochDay = 0, createdAt = 0, updatedAt = 0))
        assertTrue(r is Outcome.Invalid)
        assertEquals(1, db.projectDao().all().count { it.name == "Sharma Residence" })
    }

    @Test fun fullTextSearch_findsRecords(): Unit = runBlocking {
        seeder.seed()
        assertTrue(search.search("Ramesh").any { it.type == Recorder.WORKER })
        assertTrue(search.search("plast").isNotEmpty())
    }

    /** Every account statement's ledger-line totals equal the engine's total cost and total paid (no line missing or double counted). */
    @Test fun statements_reconcileWithEngineTotals(): Unit = runBlocking {
        val pid = seeder.seed()
        val time = SystemTimeSource(); val rec = Recorder(db.siteDao(), time)
        val files = com.buildledger.core.data.files.FileStore(context, Dispatchers.IO)
        val reports = com.buildledger.core.reporting.ReportRepository(projects, finance, workforce,
            com.buildledger.core.data.repo.MaterialRepository(db, db.materialDao(), rec, time),
            com.buildledger.core.data.repo.VaultRepository(db, db.siteDao(), files, rec, time), time, com.buildledger.core.data.repo.SiteRepository(db, db.siteDao(), ledger, rec, time).let { site -> com.buildledger.core.reporting.PlanReports(com.buildledger.core.data.repo.PlanRepository(db, db.planDao(), db.projectDao(), finance, site, rec, time),
                com.buildledger.core.data.repo.HouseRepository(db, db.quoteDao(), finance, projects, com.buildledger.core.data.repo.MaterialRepository(db, db.materialDao(), rec, time), site, rec, time), time) })
        val f = finance.observeFinance(pid).first()
        val r = reports.build(com.buildledger.core.reporting.ReportKind.ACCOUNT_STATEMENT, pid)
        f.workAccounts.forEach { (a, sum) ->
            val t = r.sections.filterIsInstance<com.buildledger.core.reporting.ReportSection.Table>().single { it.heading.startsWith("${a.code} — ledger") }.totals!!
            assertEquals("cost ${a.code}", com.buildledger.core.model.IndianFormat.rupees(sum.totalCost), t[2])
            assertEquals("paid ${a.code}", com.buildledger.core.model.IndianFormat.rupees(sum.totalPaid), t[3])
        }
    }
}


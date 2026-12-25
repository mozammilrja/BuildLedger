package com.buildledger.app

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.buildledger.core.common.Outcome
import com.buildledger.core.common.SystemTimeSource
import com.buildledger.core.data.prefs.UserPreferencesRepository
import com.buildledger.core.data.repo.FinanceRepository
import com.buildledger.core.data.repo.LedgerRepository
import com.buildledger.core.data.repo.ProjectRepository
import com.buildledger.core.data.repo.Recorder
import com.buildledger.core.data.repo.RetentionRepository
import com.buildledger.core.database.BuildLedgerDatabase
import com.buildledger.core.database.entity.ContractEntity
import com.buildledger.core.database.entity.PaymentEntity
import com.buildledger.core.database.entity.ProjectEntity
import com.buildledger.core.database.entity.WorkAccountEntity
import com.buildledger.core.model.ContractType
import com.buildledger.core.model.Money
import com.buildledger.core.model.PaymentMode
import com.buildledger.core.model.PaymentType
import com.buildledger.core.model.PricingMethod
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/** Retention holdbacks and append-only releases through the real repositories and Room (schema v4). */
@RunWith(AndroidJUnit4::class)
class RetentionRepositoryTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs = UserPreferencesRepository(context)
    private var savedActive = 0L
    private lateinit var db: BuildLedgerDatabase
    private lateinit var finance: FinanceRepository
    private lateinit var ledger: LedgerRepository
    private lateinit var retention: RetentionRepository
    private var project = 0L; private var account = 0L; private var contract = 0L; private var otherContract = 0L
    private val today = LocalDate.now().toEpochDay()
    private fun r(v: Long) = Money.rupees(v)

    private fun build(name: String? = null) = (if (name == null) Room.inMemoryDatabaseBuilder(context, BuildLedgerDatabase::class.java)
        else Room.databaseBuilder(context, BuildLedgerDatabase::class.java, name)).build()

    private fun wire(d: BuildLedgerDatabase) {
        db = d
        val time = SystemTimeSource(); val rec = Recorder(db.siteDao(), time)
        finance = FinanceRepository(db.projectDao(), db.workforceDao(), db.ledgerDao(), db.materialDao(), db.siteDao(), db.retentionDao(), db.allocationDao(), Dispatchers.Default)
        ledger = LedgerRepository(db, db.ledgerDao(), finance, rec, time)
        retention = RetentionRepository(db, db.retentionDao(), ledger, rec, time)
    }

    private suspend fun seed() {
        val projects = ProjectRepository(db, db.projectDao(), prefs, Recorder(db.siteDao(), SystemTimeSource()), SystemTimeSource())
        projects.ensureDefaultCategories()
        project = (projects.saveProject(ProjectEntity(name = "Retention test ${System.nanoTime()}", startEpochDay = today - 30, createdAt = 0, updatedAt = 0)) as Outcome.Success).value
        val cat = db.projectDao().observeCategories().first().first().id
        account = (projects.saveAccount(WorkAccountEntity(projectId = project, categoryId = cat, code = "R", name = "Plumbing contract", pricing = PricingMethod.FIXED,
            contractAmountPaise = r(100_000).paise, createdAt = 0, updatedAt = 0)) as Outcome.Success).value
        val other = (projects.saveAccount(WorkAccountEntity(projectId = project, categoryId = cat, code = "S", name = "Other", pricing = PricingMethod.FIXED,
            contractAmountPaise = r(5_000).paise, createdAt = 0, updatedAt = 0)) as Outcome.Success).value
        contract = (ledger.saveContract(ContractEntity(projectId = project, workAccountId = account, title = "Plumbing", type = ContractType.FIXED, amountPaise = r(100_000).paise,
            retentionPercentBp = 1000, createdAt = 0, updatedAt = 0)) as Outcome.Success).value
        otherContract = (ledger.saveContract(ContractEntity(projectId = project, workAccountId = other, title = "Other", type = ContractType.FIXED, amountPaise = r(5_000).paise,
            createdAt = 0, updatedAt = 0)) as Outcome.Success).value
        pay(90_000)
    }

    private suspend fun pay(rupees: Long): Long = (ledger.savePayment(PaymentEntity(projectId = project, workAccountId = account, type = PaymentType.PAYMENT,
        amountPaise = r(rupees).paise, epochDay = today, mode = PaymentMode.BANK_TRANSFER, reference = "T${System.nanoTime()}", createdAt = 0, updatedAt = 0)) as Outcome.Success).value

    private suspend fun position() = finance.observeFinance(project).first().account(account)!!

    @Before fun setUp(): Unit = runBlocking { savedActive = prefs.current().activeProjectId; wire(build()); seed() }
    @After fun tearDown(): Unit = runBlocking { db.close(); prefs.setActiveProject(savedActive) }

    @Test fun acceptanceScenario_throughTheDatabase(): Unit = runBlocking {
        val hb = (retention.addHoldback(project, account, r(10_000).paise, "Pressure test", today, contract) as Outcome.Success).value
        position().retention.let { assertEquals(r(10_000), it.heldRetention); assertEquals(r(0), it.payableNowOutstanding); assertEquals(r(10_000), it.earnedOutstanding) }
        assertTrue(retention.release(project, hb, r(4_000).paise, today, "Part", "op-1", contract) is Outcome.Success)
        position().retention.let {
            assertEquals(r(4_000), it.releasedRetention); assertEquals(r(6_000), it.heldRetention); assertEquals(r(4_000), it.payableNowOutstanding)
            assertEquals(r(10_000), it.earnedOutstanding); assertEquals(r(90_000), it.actualPaid)
        }
        pay(4_000)
        position().retention.let { assertEquals(r(94_000), it.actualPaid); assertEquals(r(0), it.payableNowOutstanding); assertEquals(r(6_000), it.earnedOutstanding) }
        assertTrue(retention.release(project, hb, r(6_000).paise, today, "Rest", "op-2", contract) is Outcome.Success)
        position().retention.let { assertEquals(r(0), it.heldRetention); assertEquals(r(6_000), it.payableNowOutstanding) }
        pay(6_000)
        val s = position()
        assertEquals(r(100_000), s.totalPaid); assertEquals(r(0), s.outstanding); assertTrue(s.retention.isSettled)
        assertEquals(r(100_000), s.totalCost); assertEquals(r(100_000), s.retention.contractValue) // never changed
    }

    @Test fun retries_areIdempotent_conflictingReuseRejected(): Unit = runBlocking {
        val hb = (retention.addHoldback(project, account, r(10_000).paise, "Hold", today, contract) as Outcome.Success).value
        val first = retention.release(project, hb, r(4_000).paise, today, "", "op-same", contract) as Outcome.Success
        val retry = retention.release(project, hb, r(4_000).paise, today, "", "op-same", contract) as Outcome.Success
        assertEquals(first.value, retry.value)
        assertEquals(1, db.retentionDao().releasesFor(hb).size)
        assertTrue(retention.release(project, hb, r(3_000).paise, today, "", "op-same", contract) is Outcome.Invalid)
        assertEquals(r(6_000), retention.remaining(hb))
    }

    @Test fun concurrentReleases_cannotExceedHeld(): Unit = runBlocking {
        val hb = (retention.addHoldback(project, account, r(10_000).paise, "Hold", today, contract) as Outcome.Success).value
        val results = (1..4).map { i -> async(Dispatchers.IO) { retention.release(project, hb, r(6_000).paise, today, "", "concurrent-$i", contract) } }.awaitAll()
        assertEquals(1, results.count { it is Outcome.Success })
        assertEquals(r(4_000), retention.remaining(hb))
        assertEquals(r(6_000), position().retention.releasedRetention)
    }

    @Test fun invalidRequests_areRejected(): Unit = runBlocking {
        val hb = (retention.addHoldback(project, account, r(10_000).paise, "Hold", today, contract) as Outcome.Success).value
        assertTrue(retention.release(project, hb, 0, today, "", "z", contract) is Outcome.Invalid)
        assertTrue(retention.release(project, hb, -100, today, "", "n", contract) is Outcome.Invalid)
        assertTrue(retention.release(project, hb, r(10_001).paise, today, "", "x", contract) is Outcome.Invalid)
        assertTrue(retention.release(project, 999_999, r(1).paise, today, "", "missing", contract) is Outcome.Invalid)
        assertTrue(retention.release(project, hb, r(1).paise, today, "", "wrong-contract", otherContract) is Outcome.Invalid)
        assertTrue(retention.release(project, hb, r(1).paise, today + 1, "", "future", contract) is Outcome.Invalid)
        assertTrue(retention.addHoldback(project, account, r(1_000).paise, "Hold", today, otherContract) is Outcome.Invalid) // contract of another account
        assertTrue(retention.release(project, hb, r(10_000).paise, today, "", "all", contract) is Outcome.Success)
        assertTrue((retention.release(project, hb, r(1).paise, today, "", "after-full", contract) as Outcome.Invalid).errors.values.first().contains("fully released"))
        assertEquals(0, db.retentionDao().releasesFor(hb).count { it.operationId != "all" })
    }

    @Test fun releaseIsNotAPayment_andReversalStillWorks(): Unit = runBlocking {
        val hb = (retention.addHoldback(project, account, r(10_000).paise, "Hold", today, contract) as Outcome.Success).value
        val paidBefore = position().totalPaid
        retention.release(project, hb, r(10_000).paise, today, "", "rel", contract)
        assertEquals(paidBefore, position().totalPaid)
        assertEquals(0, db.ledgerDao().accountPayments(account).count { it.amountPaise == r(10_000).paise })
        val p = pay(10_000)
        assertEquals(r(0), position().payableNow)
        ledger.reversePayment(p, "Cheque bounced")
        assertEquals(r(10_000), position().payableNow)
        assertEquals(r(100_000), position().totalCost)
    }

    @Test fun holdbackWithReleases_cannotBeDeleted(): Unit = runBlocking {
        val hb = (retention.addHoldback(project, account, r(10_000).paise, "Hold", today, contract) as Outcome.Success).value
        retention.release(project, hb, r(1_000).paise, today, "", "keep", contract)
        try {
            db.withTransaction { db.openHelper.writableDatabase.execSQL("DELETE FROM adjustments WHERE id = $hb") }
            fail("holdback with release history was deleted")
        } catch (e: android.database.sqlite.SQLiteConstraintException) { }
        assertEquals(1, db.retentionDao().releasesFor(hb).size)
    }

    @Test fun releasesPersistAcrossRestart(): Unit = runBlocking {
        val name = "retention-restart-test.db"
        context.deleteDatabase(name)
        db.close(); wire(build(name)); seed()
        val hb = (retention.addHoldback(project, account, r(10_000).paise, "Hold", today, contract) as Outcome.Success).value
        retention.release(project, hb, r(2_500).paise, today, "", "persist-1", contract)
        db.close()
        wire(build(name)) // reopen: a new database instance over the same file
        assertEquals(r(7_500), retention.remaining(hb))
        assertTrue(retention.release(project, hb, r(2_500).paise, today, "", "persist-1", contract) is Outcome.Success) // retry after restart
        assertEquals(1, db.retentionDao().releasesFor(hb).size)
        db.close(); context.deleteDatabase(name); wire(build()); seed()
    }
}

package com.buildledger.app

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.buildledger.core.common.Outcome
import com.buildledger.core.common.TimeSource
import com.buildledger.core.data.repo.AllocationRepository
import com.buildledger.core.data.repo.FinanceRepository
import com.buildledger.core.data.repo.LedgerRepository
import com.buildledger.core.data.repo.MaterialRepository
import com.buildledger.core.data.repo.PlanRepository
import com.buildledger.core.data.repo.ProjectRepository
import com.buildledger.core.data.repo.RetentionRepository
import com.buildledger.core.data.repo.SiteRepository
import com.buildledger.core.data.repo.VaultRepository
import com.buildledger.core.data.repo.WorkforceRepository
import com.buildledger.core.database.BuildLedgerDatabase
import com.buildledger.core.database.entity.ContractMilestoneEntity
import com.buildledger.core.database.entity.FundingSourceEntity
import com.buildledger.core.database.entity.PaymentEntity
import com.buildledger.core.database.entity.TileBatchEntity
import com.buildledger.core.model.ExpenseCategory
import com.buildledger.core.model.FundingKind
import com.buildledger.core.model.Money
import com.buildledger.core.model.PaymentMode
import com.buildledger.core.model.PaymentType
import com.buildledger.core.navigation.S031WorkOverview
import com.buildledger.core.navigation.S053WorkerWageRateHistory
import com.buildledger.core.navigation.S098ContractDetail
import com.buildledger.core.navigation.S178MaterialDetail
import com.buildledger.feature.dashboard.GuideStep
import com.buildledger.feature.dashboard.GuidedViewModel
import com.buildledger.feature.expenses.ExpenseFormViewModel
import com.buildledger.feature.expenses.ExpensesData
import com.buildledger.feature.expenses.ExpensesViewModel
import com.buildledger.feature.ledger.AdvanceFormViewModel
import com.buildledger.feature.ledger.LedgerData
import com.buildledger.feature.ledger.LedgerViewModel
import com.buildledger.feature.ledger.PaymentFormViewModel
import com.buildledger.feature.ledger.RetentionViewModel
import com.buildledger.feature.ledger.SettleViewModel
import com.buildledger.feature.materials.RecordPurchaseViewModel
import com.buildledger.feature.plan.PlanViewModel
import com.buildledger.feature.tiles.TilesViewModel
import com.buildledger.feature.work.AccountViewModel
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.math.BigDecimal
import java.time.LocalDate
import javax.inject.Inject
import kotlin.reflect.KClass

/** What is saved is saved once: on a double tap, and when Android closes the app at the very moment of saving. With the ViewModels of the real forms. */
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
class OnceOnlyTest {
    @get:Rule val hilt = HiltAndroidRule(this)
    @Inject lateinit var sample: SampleHouse
    @Inject lateinit var db: BuildLedgerDatabase
    @Inject lateinit var projects: ProjectRepository
    @Inject lateinit var finance: FinanceRepository
    @Inject lateinit var ledger: LedgerRepository
    @Inject lateinit var payees: AllocationRepository
    @Inject lateinit var workforce: WorkforceRepository
    @Inject lateinit var site: SiteRepository
    @Inject lateinit var materials: MaterialRepository
    @Inject lateinit var vault: VaultRepository
    @Inject lateinit var retention: RetentionRepository
    @Inject lateinit var plan: PlanRepository
    @Inject lateinit var ledgerData: LedgerData
    @Inject lateinit var expensesData: ExpensesData
    @Inject lateinit var time: TimeSource
    private val inst = InstrumentationRegistry.getInstrumentation(); private val watching = CoroutineScope(Dispatchers.Main); private val today = LocalDate.now()

    @Before fun setUp(): Unit = runBlocking { hilt.inject(); sample.build(); sample.addCosts() }
    @After fun tearDown(): Unit = runBlocking { watching.cancel(); sample.remove() }

    private fun count(table: String) = db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM $table").use { it.moveToFirst(); it.getInt(0) }
    private fun id(route: KClass<*>, name: String) = JSONObject(sample.args(route)).getLong(name)
    private fun <T> main(block: () -> T): T { var r: Result<T>? = null; inst.runOnMainSync { r = runCatching(block) }; return r!!.getOrThrow() }
    private fun until(what: String, ok: () -> Boolean) { val end = System.currentTimeMillis() + 5_000; while (!ok()) { check(System.currentTimeMillis() < end) { "never happened: $what" }; Thread.sleep(20) } }
    /** Some screens load only while they are looked at. */
    private fun <T> look(f: Flow<T>, ready: (T) -> Boolean) { main { watching.launch { f.collect { } } }; runBlocking { f.first(ready) }; Thread.sleep(50) }

    @Test fun twoTaps_storeOneEntry() {
        val account = id(S031WorkOverview::class, "accountId"); val project = sample.project
        fun twice(what: String, table: String, save: () -> Unit) { val n = count(table); main { save(); save() }; until("$what stored") { count(table) > n }; Thread.sleep(400); assertEquals("$what, tapped twice", n + 1, count(table)) }
        val work = main { AccountViewModel(SavedStateHandle(mapOf("accountId" to account)), projects, finance, ledger, workforce, site, materials, vault, time) }
        twice("extra work, which costs money", "additional_work") { work.addExtra("Extra ledge", "500", null) {} }
        twice("material used", "stock_movements") { work.recordUse(id(S178MaterialDetail::class, "materialId"), "1", null) {} }
        val held = main { RetentionViewModel(projects, finance, retention, time) }; look(held.state) { it.projectId > 0 }
        val holdbacks = db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM adjustments").use { it.moveToFirst(); it.getInt(0) }
        twice("money held back", "adjustments") { held.hold(account, null, Money.rupees(100), "Until the rain", today) {} }; assertEquals(holdbacks + 1, count("adjustments"))
        val contracts = main { ExpensesViewModel(expensesData, ledger, time) }; look(contracts.state) { it.loaded }
        twice("milestone", "contract_milestones") { contracts.addMilestone(ContractMilestoneEntity(contractId = id(S098ContractDetail::class, "contractId"), title = "One more step", amountPaise = 10_000, sortOrder = 9)) {} }
        val advance = (runBlocking { ledger.savePayment(PaymentEntity(projectId = project, workAccountId = account, type = PaymentType.ADVANCE, amountPaise = 50_000, epochDay = today.toEpochDay(), mode = PaymentMode.CASH, createdAt = 0, updatedAt = 0)) } as Outcome.Success).value
        val money = main { LedgerViewModel(ledgerData, ledger, projects, finance, time) }
        twice("part of an advance paid back", "advance_recoveries") { money.recordRecovery(advance, Money.rupees(100), today.toEpochDay(), "") {} }
        val tiles = main { TilesViewModel(SavedStateHandle(), projects, materials, site, time) }; look(tiles.state) { it.tiles.isNotEmpty() }
        twice("tiles delivered", "tile_batches") { val t = tiles.state.value.tiles.first(); tiles.saveBatch(TileBatchEntity(tileId = t.id, projectId = 0, batchNumber = "SMP-2", boxesReceived = 3, epochDay = today.toEpochDay()), t) {} }
        val house = main { PlanViewModel(ApplicationProvider.getApplicationContext<Context>(), projects, plan, time) }
        twice("source of money", "funding_sources") { house.save({}, { _: Long -> }) { plan.saveSource(FundingSourceEntity(projectId = project, kind = FundingKind.FAMILY, name = "Brother", plannedPaise = 1_000_000, createdAt = 0, updatedAt = 0), null) } }
    }

    /** What Android keeps of a screen when the app goes to the background: the arguments and the entries. */
    private fun kept(h: SavedStateHandle) = main { h.keys().associateWith { h.get<Any>(it) } }

    @Test fun closedWhileSaving_theFormIsDone_andNothingIsSavedAgain() {
        val account = id(S031WorkOverview::class, "accountId")
        // Payment: the app is closed after the payment was stored, but Android still has the form.
        SavedStateHandle(mapOf("accountId" to account, "supplierId" to 0L)).let { h ->
            fun form(h: SavedStateHandle) = main { PaymentFormViewModel(h, projects, finance, ledger, payees, time) }
            val f = form(h); until("account chosen") { f.state.value.target != null }; main { f.edit { it.copy(amount = "111", reference = "once") } }; until("entry kept") { h.get<Map<String, String>>("kept.entries")?.get("amount") == "111" }; val old = kept(h)
            // Closed before it was saved: the form is there with its entries.
            val back = form(SavedStateHandle(old)); until("entries back") { back.state.value.amount == "111" && back.state.value.target?.workAccountId == account }; assertNull(back.recorded.value)
            var saved = 0L; main { f.save(true, { saved = it }, {}) }; until("payment stored") { saved > 0 }; val n = count("payments")
            val late = form(SavedStateHandle(old)); until("the form knows") { late.recorded.value == saved }
            var again = 0L; main { late.edit { it.copy(target = f.state.value.target, amount = "222") }; late.save(true, { again = it }, {}) }; until("answered") { again > 0 }; assertEquals(saved, again); assertEquals(n, count("payments"))
        }
        SavedStateHandle(mapOf("workerId" to id(S053WorkerWageRateHistory::class, "workerId"))).let { h ->
            fun form(h: SavedStateHandle) = main { AdvanceFormViewModel(h, ledgerData, ledger, workforce, time) }
            val f = form(h); until("worker chosen") { f.state.value.recipient != null && f.state.value.target != null }; main { f.edit { it.copy(amount = "50", note = "once") } }; until("entry kept") { h.get<Map<String, String>>("kept.entries")?.get("note") == "once" }; val old = kept(h)
            val back = form(SavedStateHandle(old)); until("entries back") { back.state.value.note == "once" && back.state.value.recipient == f.state.value.recipient && back.state.value.target?.workAccountId == f.state.value.target?.workAccountId }; assertNull(back.recorded.value)
            var done = false; main { f.save { done = true } }; until("advance stored") { done }; val n = count("payments"); val late = form(SavedStateHandle(old)); until("the form knows") { late.recorded.value != null }; assertEquals(n, count("payments"))
        }
        SavedStateHandle().let { h ->
            fun form(h: SavedStateHandle) = main { ExpenseFormViewModel(h, expensesData, ledger, time) }
            val f = form(h); until("loaded") { f.snapshot.value.loaded }; main { f.edit { it.copy(title = "Once only", category = ExpenseCategory.TOOLS, amount = "75") } }; until("entry kept") { h.get<Map<String, String>>("kept.entries")?.get("amount") == "75" }; val old = kept(h)
            var saved = 0L; main { f.save(true) { saved = it } }; until("expense stored") { saved > 0 }; val late = form(SavedStateHandle(old)); until("the form knows") { late.recorded.value == saved }
        }
        // Settling pays what is due at that moment, so a second time would find nothing due; the form still has to say "paid".
        SavedStateHandle(mapOf("accountId" to id(S031WorkOverview::class, "accountId"))).let { h ->
            fun form(h: SavedStateHandle) = main { SettleViewModel(h, ledgerData, ledger, time) }
            val f = form(h); until("loaded") { f.state.value.loaded }; val old = kept(h); var saved = 0L; main { f.settle { saved = it } }; until("settled") { saved > 0 || f.error.value != null }; assertNull(f.error.value); val late = form(SavedStateHandle(old)); until("the form knows") { late.recorded.value == saved }
        }
        SavedStateHandle(mapOf("kind" to "expense")).let { h ->
            fun form(h: SavedStateHandle) = main { GuidedViewModel(h, projects, finance, ledger, time) }
            val f = form(h); main { f.typeWhat("Asked one by one"); f.what(); f.kind(ExpenseCategory.TOOLS); f.typeAmount("60"); f.amount(); f.how(PaymentMode.CASH); f.day(today) }; until("last step kept") { h.get<Map<String, String>>("kept.entries")?.get("step") == "CHECK" }; val old = kept(h)
            assertEquals(GuideStep.CHECK, form(SavedStateHandle(old)).state.value.step)
            main { f.save() }; until("stored") { f.state.value.savedId > 0 }; val late = form(SavedStateHandle(old)); until("the questions are over") { late.state.value.step == GuideStep.SAVED && late.state.value.savedId == f.state.value.savedId }
        }
        SavedStateHandle(mapOf("materialId" to id(S178MaterialDetail::class, "materialId"))).let { h ->
            fun form(h: SavedStateHandle) = main { RecordPurchaseViewModel(h, projects, materials, com.buildledger.core.data.repo.Buying(db, materials, ledger), time) }
            val f = form(h); look(f.state) { it.loaded && it.projectId > 0 && it.suppliers.isNotEmpty() }; val old = kept(h); val n = count("purchases"); val pays = count("payments"); var r: Outcome<Long>? = null
            main { f.save(id(S178MaterialDetail::class, "materialId"), null, BigDecimal.ONE, Money.rupees(10), f.state.value.suppliers.first().id, "", paid = com.buildledger.core.model.PaymentMode.CASH) { r = it } }; until("bought") { r != null }; assertEquals("$r", n + 1, count("purchases")); assertEquals("and paid at once", pays + 1, count("payments"))
            assertEquals(true, runBlocking { form(SavedStateHandle(old)).recorded() }); assertEquals(false, runBlocking { form(SavedStateHandle(mapOf("materialId" to 0L))).recorded() })
        }
    }
}

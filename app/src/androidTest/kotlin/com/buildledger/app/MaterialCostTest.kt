package com.buildledger.app

import android.content.Context
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.buildledger.core.common.Outcome
import com.buildledger.core.common.SystemTimeSource
import com.buildledger.core.data.prefs.UserPreferencesRepository
import com.buildledger.core.data.repo.FinanceRepository
import com.buildledger.core.data.repo.MaterialRepository
import com.buildledger.core.data.repo.ProjectRepository
import com.buildledger.core.data.repo.Recorder
import com.buildledger.core.database.BuildLedgerDatabase
import com.buildledger.core.database.entity.MaterialEntity
import com.buildledger.core.database.entity.ProjectEntity
import com.buildledger.core.database.entity.PurchaseEntity
import com.buildledger.core.database.entity.PurchaseItemEntity
import com.buildledger.core.database.entity.StockMovementEntity
import com.buildledger.core.database.entity.SupplierEntity
import com.buildledger.core.model.Money
import com.buildledger.core.model.PurchaseStatus
import com.buildledger.core.model.StockMovementType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.math.BigDecimal
import java.time.LocalDate

/** Material purchases count once as supplier cost; orders, consumption, damage and archiving never add or remove cost. */
@RunWith(AndroidJUnit4::class)
class MaterialCostTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs = UserPreferencesRepository(context)
    private var savedActive = 0L
    private lateinit var db: BuildLedgerDatabase
    private lateinit var finance: FinanceRepository
    private lateinit var materials: MaterialRepository
    private var project = 0L; private var supplier = 0L; private var cement = 0L
    private val today = LocalDate.now().toEpochDay()

    @Before fun setUp(): Unit = runBlocking {
        savedActive = prefs.current().activeProjectId
        db = Room.inMemoryDatabaseBuilder(context, BuildLedgerDatabase::class.java).build()
        val time = SystemTimeSource(); val rec = Recorder(db.siteDao(), time)
        finance = FinanceRepository(db.projectDao(), db.workforceDao(), db.ledgerDao(), db.materialDao(), db.siteDao(), db.retentionDao(), db.allocationDao(), Dispatchers.Default)
        materials = MaterialRepository(db, db.materialDao(), rec, time)
        val projects = ProjectRepository(db, db.projectDao(), prefs, rec, time)
        project = (projects.saveProject(ProjectEntity(name = "Materials ${System.nanoTime()}", startEpochDay = today - 5, createdAt = 0, updatedAt = 0)) as Outcome.Success).value
        supplier = (materials.saveSupplier(SupplierEntity(name = "Gupta ${System.nanoTime()}", createdAt = 0, updatedAt = 0)) as Outcome.Success).value
        cement = (materials.saveMaterial(MaterialEntity(projectId = project, name = "Cement", category = "Cement", unit = "bag", createdAt = 0, updatedAt = 0)) as Outcome.Success).value
    }

    @After fun tearDown(): Unit = runBlocking { db.close(); prefs.setActiveProject(savedActive) }

    private suspend fun supplierCost() = finance.observeFinance(project).first().supplier(supplier)?.totalCost ?: Money.ZERO
    private suspend fun projectCost() = finance.observeFinance(project).first().summary.totalCost
    private suspend fun stock() = materials.observeStock(project).first().first { it.material.id == cement }

    /** Bought for one work (page 298): the bill counts once, what arrived whole is used there at once, and a second tap changes nothing. */
    @Test fun boughtForAWork_isUsedThere_andCostsOnce(): Unit = runBlocking {
        db.projectDao().insertCategory(com.buildledger.core.database.entity.WorkCategoryEntity(name = "Tiles", icon = "texture", defaultPricing = com.buildledger.core.model.PricingMethod.AREA))
        val work = db.openHelper.writableDatabase.run { execSQL("INSERT INTO work_accounts (projectId, categoryId, code, name, pricing, unitRatePaise, unit, contractAmountPaise, scopeLabel, status, progressPercent, notes, createdAt, updatedAt) SELECT $project, id, 'T', 'Tiles', 'DAILY_WAGE', 0, 'day', 0, '', 'ACTIVE', 0, '', 0, 0 FROM work_categories LIMIT 1"); query("SELECT id FROM work_accounts WHERE code = 'T' AND projectId = $project").use { it.moveToFirst(); it.getLong(0) } }
        suspend fun buy() = materials.savePurchase(PurchaseEntity(projectId = project, supplierId = supplier, status = PurchaseStatus.DELIVERED, epochDay = today, createdAt = 0, updatedAt = 0), listOf(PurchaseItemEntity(purchaseId = 0, materialId = cement, quantity = BigDecimal(10), ratePaise = 90_000, damagedQuantity = BigDecimal(2))), "one bill", usedOn = work)
        val before = projectCost(); val first = buy() as Outcome.Success; val second = buy() as Outcome.Success; assertEquals(first.value, second.value)
        assertEquals("the bill once", before + Money.rupees(9_000), projectCost()); assertEquals("two boxes broken, eight laid, none in the store", 0, stock().stock.signum())
        val used = db.materialDao().movements(cement).filter { it.workAccountId == work }; assertEquals(1, used.size); assertEquals(0, BigDecimal(8).compareTo(used.single().quantity)); assertEquals(StockMovementType.OUT_CONSUMPTION, used.single().type)
    }

    @Test fun order_receive_consume_archive_countsCostOnce(): Unit = runBlocking {
        val po = (materials.savePurchase(PurchaseEntity(projectId = project, supplierId = supplier, billNumber = "PO-001", isPurchaseOrder = true, status = PurchaseStatus.ORDERED,
            epochDay = today, createdAt = 0, updatedAt = 0), listOf(PurchaseItemEntity(purchaseId = 0, materialId = cement, quantity = BigDecimal(50), ratePaise = 39_000, receivedQuantity = BigDecimal.ZERO)))
            as Outcome.Success).value
        assertEquals(Money.ZERO, supplierCost()); assertEquals(BigDecimal.ZERO, stock().stock.stripTrailingZeros().let { if (it.signum() == 0) BigDecimal.ZERO else it })
        val p = db.materialDao().purchase(po)!!
        val item = db.materialDao().items(po).single()
        assertTrue(materials.receiveOrder(p, listOf(item.copy(quantity = BigDecimal(48), receivedQuantity = BigDecimal(48), damagedQuantity = BigDecimal(1))), "CH-408") is Outcome.Success)
        assertEquals(1, db.materialDao().items(po).size) // the order's line was replaced, not duplicated
        assertEquals(Money.rupees(48 * 390), supplierCost())
        assertEquals(0, BigDecimal(47).compareTo(stock().stock))
        val before = projectCost()
        assertTrue(materials.recordMovement(StockMovementEntity(materialId = cement, type = StockMovementType.OUT_CONSUMPTION, quantity = BigDecimal(20), epochDay = today, createdAt = 0), project) is Outcome.Success)
        assertEquals(before, projectCost()) // usage moves stock only
        assertTrue(materials.recordMovement(StockMovementEntity(materialId = cement, type = StockMovementType.OUT_CONSUMPTION, quantity = BigDecimal(100), epochDay = today, createdAt = 0), project) is Outcome.Invalid)
        assertEquals(0, BigDecimal(27).compareTo(stock().stock))
        // Editing the bill again (e.g. corrected rate) replaces the line: still one line, cost recalculated once.
        val bill = db.materialDao().purchase(po)!!
        assertTrue(materials.savePurchase(bill, listOf(db.materialDao().items(po).single().copy(ratePaise = 38_000))) is Outcome.Success)
        assertEquals(1, db.materialDao().items(po).size)
        assertEquals(Money.rupees(48 * 380), supplierCost())
        val m = db.materialDao().material(cement)!!
        materials.setArchived(m, true)
        assertEquals(Money.rupees(48 * 380), supplierCost()) // archived materials stay in totals
        assertTrue(db.materialDao().material(cement)!!.archivedAt != null)
    }
}

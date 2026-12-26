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

    /** A work paid by the day, straight into the database. */
    private suspend fun work(): Long {
        db.projectDao().insertCategory(com.buildledger.core.database.entity.WorkCategoryEntity(name = "Tiles", icon = "texture", defaultPricing = com.buildledger.core.model.PricingMethod.AREA))
        return db.openHelper.writableDatabase.run { execSQL("INSERT INTO work_accounts (projectId, categoryId, code, name, pricing, unitRatePaise, unit, contractAmountPaise, scopeLabel, status, progressPercent, notes, createdAt, updatedAt) SELECT $project, id, 'T', 'Tiles', 'DAILY_WAGE', 0, 'day', 0, '', 'ACTIVE', 0, '', 0, 0 FROM work_categories LIMIT 1"); query("SELECT id FROM work_accounts WHERE code = 'T' AND projectId = $project").use { it.moveToFirst(); it.getLong(0) } }
    }
    /** Bought for one work (page 298): the bill counts once, what arrived whole is used there at once, and a second tap changes nothing. */
    @Test fun boughtForAWork_isUsedThere_andCostsOnce(): Unit = runBlocking {
        val work = work()
        suspend fun buy() = materials.savePurchase(PurchaseEntity(projectId = project, supplierId = supplier, status = PurchaseStatus.DELIVERED, epochDay = today, createdAt = 0, updatedAt = 0), listOf(PurchaseItemEntity(purchaseId = 0, materialId = cement, quantity = BigDecimal(10), ratePaise = 90_000, damagedQuantity = BigDecimal(2))), "one bill", usedOn = work)
        val before = projectCost(); val first = buy() as Outcome.Success; val second = buy() as Outcome.Success; assertEquals(first.value, second.value)
        assertEquals("the bill once", before + Money.rupees(9_000), projectCost()); assertEquals("two boxes broken, eight laid, none in the store", 0, stock().stock.signum())
        val used = db.materialDao().movements(cement).filter { it.workAccountId == work }; assertEquals(1, used.size); assertEquals(0, BigDecimal(8).compareTo(used.single().quantity)); assertEquals(StockMovementType.OUT_CONSUMPTION, used.single().type)
    }

    private suspend fun bill(quantity: Int, rate: Long, on: Long? = null, number: String? = null) = (materials.savePurchase(PurchaseEntity(projectId = project, supplierId = supplier, billNumber = number, status = PurchaseStatus.DELIVERED, epochDay = today, createdAt = 0, updatedAt = 0),
        listOf(PurchaseItemEntity(purchaseId = 0, materialId = cement, quantity = BigDecimal(quantity), ratePaise = rate * 100)), usedOn = on) as Outcome.Success).value
    private suspend fun correct(id: Long, quantity: Int, rate: Long, on: Long? = null) = db.materialDao().items(id).single().let { i -> materials.correctPurchase(db.materialDao().purchase(id)!!, listOf(i.copy(quantity = BigDecimal(quantity), receivedQuantity = BigDecimal(quantity), ratePaise = rate * 100)), listOf(on)) }
    private suspend fun usedOn(work: Long) = db.materialDao().movements(cement).filter { it.workAccountId == work }.fold(BigDecimal.ZERO) { a, m -> if (m.type.sign < 0) a + m.quantity else a - m.quantity }.stripTrailingZeros().toPlainString()
    private fun history() = db.openHelper.readableDatabase.query("SELECT action || ': ' || summary || ' | ' || detail FROM audit_log WHERE entityType = 'purchase' ORDER BY id DESC LIMIT 1").use { it.moveToFirst(); it.getString(0) }

    /** 900 typed as 9,000: corrected everywhere at once, once, and the history says what it was. */
    @Test fun aWrongPurchase_isCorrected_forTheSupplier_theStock_andTheWork(): Unit = runBlocking {
        val work = work(); val before = projectCost(); val id = bill(10, 9_000, work); assertEquals(before + Money.rupees(90_000), projectCost()); assertEquals("10", usedOn(work))
        assertTrue(correct(id, 8, 900, work) is Outcome.Success); assertEquals(before + Money.rupees(7_200), projectCost()); assertEquals(Money.rupees(7_200), supplierCost()); assertEquals("the use follows the bill", "8", usedOn(work)); assertEquals(0, stock().stock.signum()); assertEquals(1, db.materialDao().items(id).size)
        history().let { h -> assertTrue(h, h.startsWith("UPDATE: Purchase ₹7,200") && "Before: 10 " in h && "₹9,000" in h && "Now: 8 " in h) }
        // It was for the store after all; then for the work again.
        assertTrue(correct(id, 8, 900) is Outcome.Success); assertEquals("0", usedOn(work)); assertEquals(0, BigDecimal(8).compareTo(stock().stock)); assertTrue(correct(id, 8, 900, work) is Outcome.Success); assertEquals("8", usedOn(work)); assertEquals(0, stock().stock.signum()); assertEquals(before + Money.rupees(7_200), projectCost())
        assertEquals("another bill of this supplier has the number", true, bill(1, 5, number = "7").let { materials.correctPurchase(db.materialDao().purchase(id)!!.copy(billNumber = "7"), db.materialDao().items(id), listOf(work)) is Outcome.Invalid }); assertEquals("nothing of a refused correction stays", "8", usedOn(work))
    }

    /** Paid at the counter: the bill with its transport and the payment, together and once. Nothing is owed. */
    @Test fun paidAtOnce_isBillAndPayment_onceAndTogether(): Unit = runBlocking {
        val time = SystemTimeSource(); val buying = com.buildledger.core.data.repo.Buying(db, materials, com.buildledger.core.data.repo.LedgerRepository(db, db.ledgerDao(), finance, Recorder(db.siteDao(), time), time)); val before = projectCost(); suspend fun due() = finance.observeFinance(project).first().supplier(supplier)!!
        fun line(quantity: Int) = PurchaseItemEntity(purchaseId = 0, materialId = cement, quantity = BigDecimal(quantity), ratePaise = 90_000)
        fun new(day: Long, number: String) = PurchaseEntity(projectId = project, supplierId = supplier, billNumber = number, epochDay = day, transportPaise = 25_000, createdAt = 0, updatedAt = 0)
        val id = List(2) { (buying.buy(new(today - 3, "C-1"), line(10), null, com.buildledger.core.model.PaymentMode.CASH, "counter") as Outcome.Success).value }.distinct().single(); assertEquals(before + Money.rupees(9_250), projectCost()); due().let { assertEquals(Money.rupees(9_250) to Money.ZERO, it.totalPaid to it.outstanding) }
        db.ledgerDao().observeSupplierPayments(supplier).first().single().let { assertEquals(listOf(925_000L, today - 3, "C-1"), listOf(it.amountPaise, it.epochDay, it.reference)) }
        // The next material on the same bill, paid too; then one that is owed.
        assertTrue(buying.buy(new(today, ""), line(1), null, com.buildledger.core.model.PaymentMode.UPI, "second", bill = id) is Outcome.Success); due().let { assertEquals(Money.rupees(10_150) to Money.ZERO, it.totalPaid to it.outstanding) }; assertTrue(buying.buy(new(today, "C-2"), line(1), null, null, "third") is Outcome.Success); assertEquals(Money.rupees(1_150), due().outstanding)
        // Refused as a whole: no bill, no payment.
        assertTrue(buying.buy(new(today + 1, "C-3"), line(1), null, com.buildledger.core.model.PaymentMode.CASH, "tomorrow") is Outcome.Invalid); assertTrue(buying.buy(new(today, "C-1"), line(1), null, com.buildledger.core.model.PaymentMode.CASH, "again") is Outcome.Invalid); assertEquals(2, db.ledgerDao().observeSupplierPayments(supplier).first().size); assertEquals(Money.rupees(1_150), due().outstanding)
        // Taken back: the money that was paid is still paid, and shown as paid ahead.
        assertTrue(materials.takeBackPurchase(id) is Outcome.Success); due().let { assertEquals(Money.rupees(1_150) to Money.rupees(10_150), it.totalCost to it.totalPaid) }
    }

    /** A paper bill with several materials: one number, one supplier, each line for its own work. */
    @Test fun aBillWithSeveralMaterials_eachForItsWork(): Unit = runBlocking {
        val work = work(); val before = projectCost(); val sand = (materials.saveMaterial(MaterialEntity(projectId = project, name = "Sand", category = "Sand", unit = "cu ft", createdAt = 0, updatedAt = 0)) as Outcome.Success).value; val id = bill(10, 900, work, "T-1"); fun line(rate: Long) = PurchaseItemEntity(purchaseId = 0, materialId = sand, quantity = BigDecimal(50), ratePaise = rate * 100)
        assertEquals("a second tap adds nothing", 1, List(2) { (materials.addToPurchase(id, line(60), null, "more") as Outcome.Success).value }.distinct().size); assertEquals(2, db.materialDao().items(id).size); assertEquals(before + Money.rupees(9_000 + 3_000), projectCost()); assertEquals("10", usedOn(work)); assertEquals(0, stock().stock.signum())
        assertEquals("the same number again is no second bill", "This supplier already has a bill with number T-1. Open that purchase and add the material there.", (materials.savePurchase(PurchaseEntity(projectId = project, supplierId = supplier, billNumber = "T-1", epochDay = today, createdAt = 0, updatedAt = 0), listOf(line(60))) as Outcome.Invalid).errors["bill"])
        // The other way round: sand for the work, cement into the store. Saving the bill elsewhere keeps both.
        val lines = db.materialDao().items(id); assertTrue(materials.correctPurchase(db.materialDao().purchase(id)!!, lines, listOf(null, work)) is Outcome.Success); fun of(m: Long) = runBlocking { db.materialDao().movements(m).filter { it.workAccountId == work }.fold(BigDecimal.ZERO) { a, x -> a + x.quantity }.toInt() }
        assertEquals(0 to 50, of(cement) to of(sand)); assertEquals(0, BigDecimal(10).compareTo(stock().stock)); assertTrue(materials.savePurchase(db.materialDao().purchase(id)!!, db.materialDao().items(id)) is Outcome.Success); assertEquals(0 to 50, of(cement) to of(sand))
        assertTrue(materials.correctPurchase(db.materialDao().purchase(id)!!, db.materialDao().items(id).take(1), listOf(work)) is Outcome.Success); assertEquals("one line taken off", before + Money.rupees(9_000), projectCost()); assertEquals(10 to 0, of(cement) to of(sand))
        assertTrue(materials.takeBackPurchase(id) is Outcome.Success); assertTrue(materials.addToPurchase(id, line(60), null, "later") is Outcome.Invalid); assertEquals(before, projectCost())
    }

    @Test fun whatIsUsedAlready_canNotBecomeMoreThanWasBought(): Unit = runBlocking {
        val work = work(); val id = bill(10, 900); assertTrue(materials.recordMovement(StockMovementEntity(materialId = cement, type = StockMovementType.OUT_CONSUMPTION, quantity = BigDecimal(7), epochDay = today, workAccountId = work, createdAt = 0), project) is Outcome.Success); val cost = projectCost()
        (correct(id, 5, 900) as Outcome.Invalid).errors.values.single().let { assertTrue(it, it.startsWith("2 ") && "more would be used than bought" in it) }; assertTrue(materials.takeBackPurchase(id) is Outcome.Invalid); assertEquals("nothing changed", cost to 0, projectCost() to BigDecimal(3).compareTo(stock().stock)); assertEquals(PurchaseStatus.DELIVERED, db.materialDao().purchase(id)!!.status)
        // Put back what wasn't used; no more than that.
        assertTrue(materials.putBack(project, cement, work, BigDecimal(8), today) is Outcome.Invalid); assertTrue(materials.putBack(project, cement, null, BigDecimal(1), today) is Outcome.Invalid); val twice = List(2) { (materials.putBack(project, cement, work, BigDecimal(4), today, "back once") as Outcome.Success).value }.distinct(); assertEquals(1, twice.size)
        assertEquals("3", usedOn(work)); assertEquals(0, BigDecimal(3).compareTo(stock().consumed)); assertEquals("material that goes back changes no total", cost, projectCost()); assertTrue(correct(id, 5, 900) is Outcome.Success); assertEquals(0, BigDecimal(2).compareTo(stock().stock))
        // From a bill for the work some went back too: it can't shrink below that.
        val own = bill(4, 900, work); assertTrue(materials.putBack(project, cement, work, BigDecimal(6), today) is Outcome.Success); (materials.takeBackPurchase(own) as Outcome.Invalid).errors.values.single().let { assertTrue(it, "went back into the store" in it || "more would be used" in it) }
    }

    @Test fun aPurchaseTakenBack_isNoCost_noDebt_noStock_andItsNumberIsFree(): Unit = runBlocking {
        val work = work(); val before = projectCost(); val id = bill(10, 900, work, "INV-1"); assertTrue(materials.takeBackPurchase(id) is Outcome.Success); assertEquals(before, projectCost()); assertEquals(Money.ZERO, supplierCost()); assertEquals("0", usedOn(work)); assertEquals(0, stock().stock.signum()); assertEquals(0, stock().received.signum())
        val p = db.materialDao().purchase(id)!!; assertEquals(PurchaseStatus.CANCELLED to "INV-1", p.status to p.notes); history().let { assertTrue(it, it.startsWith("DELETE: Purchase INV-1 taken back: ₹9,000 | It was: 10 ")) }; assertTrue("not a second time, nor corrected", materials.takeBackPurchase(id) is Outcome.Success && correct(id, 1, 1) is Outcome.Invalid)
        val right = bill(9, 900, work, "INV-1"); assertEquals(before + Money.rupees(8_100), projectCost())
        // An expense that belongs to the purchase would drop out of every total: it has to be unlinked first.
        db.openHelper.writableDatabase.execSQL("INSERT INTO expenses (projectId, category, title, vendor, amountPaise, paidPaise, mode, epochDay, billNumber, notes, linkedPurchaseId, createdAt, updatedAt) VALUES ($project, 'TRANSPORT', 'Truck', '', 50000, 50000, 'CASH', $today, '', '', $right, 0, 0)")
        (materials.takeBackPurchase(right) as Outcome.Invalid).errors.values.single().let { assertTrue(it, "“Truck”" in it) }; assertEquals(before + Money.rupees(8_100), projectCost())
        // An order that never comes.
        val order = (materials.savePurchase(PurchaseEntity(projectId = project, supplierId = supplier, billNumber = "PO-9", isPurchaseOrder = true, status = PurchaseStatus.ORDERED, epochDay = today, createdAt = 0, updatedAt = 0), listOf(PurchaseItemEntity(purchaseId = 0, materialId = cement, quantity = BigDecimal(50), ratePaise = 39_000, receivedQuantity = BigDecimal.ZERO))) as Outcome.Success).value
        assertTrue(materials.takeBackPurchase(order) is Outcome.Success); assertEquals(PurchaseStatus.CANCELLED, db.materialDao().purchase(order)!!.status); assertEquals(before + Money.rupees(8_100), projectCost())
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

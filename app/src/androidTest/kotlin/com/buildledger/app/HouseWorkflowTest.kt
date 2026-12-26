package com.buildledger.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.buildledger.core.backup.SyncResult
import com.buildledger.core.common.Outcome
import com.buildledger.core.data.repo.HouseSnapshot
import com.buildledger.core.data.repo.INSPECTION_TEMPLATES
import com.buildledger.core.database.entity.EstimateItemEntity
import com.buildledger.core.database.entity.FormulaEntity
import com.buildledger.core.database.entity.InspectionEntity
import com.buildledger.core.database.entity.MaintenanceTaskEntity
import com.buildledger.core.database.entity.QuotationEntity
import com.buildledger.core.database.entity.QuotationItemEntity
import com.buildledger.core.database.entity.RoomItemEntity
import com.buildledger.core.database.entity.RoomOpeningEntity
import com.buildledger.core.database.entity.WarrantyEntity
import com.buildledger.core.model.EstimateType
import com.buildledger.core.model.InspectionResult
import com.buildledger.core.model.Money
import com.buildledger.core.model.QuotationStatus
import com.buildledger.core.model.RoomItemKind
import com.buildledger.core.testing.FolderCloud
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.math.BigDecimal
import java.time.LocalDate

/** Quotations, estimate, rooms, quality, warranty and handover on the Sharma project, through the real repositories. */
@RunWith(AndroidJUnit4::class)
class HouseWorkflowTest {
    private val base = InstrumentationRegistry.getInstrumentation().targetContext
    private val root = File(base.cacheDir, "house-test")
    private val a by lazy { TestPhone(base, root, "a", stayOpen = true) }; private val b by lazy { TestPhone(base, root, "b", stayOpen = true) }
    @Before fun setUp() { root.deleteRecursively(); root.mkdirs() }
    @After fun tearDown() { a.stop(); b.stop(); root.deleteRecursively() }
    private fun rs(n: Long) = Money.rupees(n)
    private fun d(s: String) = BigDecimal(s)
    private suspend fun Running.now(p: Long): HouseSnapshot = house.observe(p).first()
    private fun <T> Outcome<T>.ok(): T { assertTrue("$this", this is Outcome.Success); return (this as Outcome.Success).value }
    private fun Outcome<*>.refused(field: String) { assertTrue("$this", this is Outcome.Invalid && field in errors) }
    private val today = LocalDate.now().toEpochDay()
    private fun HouseSnapshot.sharma() = finance.summary.run { listOf(totalCost, totalPaid, grossDues, unverifiedOverpayment, netDifference) }
    private val SHARMA = listOf(281_835L, 263_800, 25_085, 7_050, 18_035).map(::rs)
    private fun q(p: Long, party: String, subject: String = "Painting") = QuotationEntity(projectId = p, subject = subject, partyName = party, epochDay = today, createdAt = 0, updatedAt = 0)
    private fun i(name: String, q: String, rate: Long, unit: String = "sq ft") = QuotationItemEntity(quotationId = 0, description = name, quantity = d(q), unit = unit, ratePaise = rate * 100)

    @Test fun offers_costNothing_untilOneIsAccepted_onceOnly(): Unit = a.on {
        val p = seeder.seed(); house.saveQuotation(q(p, ""), emptyList()).refused("items"); house.saveQuotation(q(p, "A"), listOf(i("Wall", "10", 5), i(" wall", "3", 5))).refused("items"); house.saveQuotation(q(p, "A").copy(discountPaise = 99_999_00), listOf(i("Wall", "10", 5))).refused("extras")
        val x = house.saveQuotation(q(p, "Anil").copy(discountPaise = 1_000_00, taxBp = 1_800), listOf(i("Wall paint", "1000", 12), i("Ceiling paint", "500", 10))).ok(); val y = house.saveQuotation(q(p, "Babu"), listOf(i("wall  paint", "1000", 14), i("Ceiling paint", "500", 9))).ok(); house.saveQuotation(q(p, "Chand"), listOf(i("Wall paint", "1000", 6))).ok()
        var s = now(p); assertEquals(SHARMA, s.sharma()); val c = s.comparison("painting"); assertEquals("17,000 less 1,000 plus 18 %", rs(18_880), s.quotations[0].quote.total); assertEquals(rs(18_500), s.quotations[1].quote.total); assertEquals("Chand has no ceiling", "Babu", c.best!!.party)
        // Eight taps at once: one account.
        val category = one("SELECT id FROM work_categories WHERE name LIKE '%aint%'").toLong(); val ids = coroutineScope { (1..8).map { async(Dispatchers.IO) { house.acceptAsWork(y, category) } }.awaitAll() }.map { it.ok() }.toSet(); assertEquals(1, ids.size)
        s = now(p); assertEquals(rs(300_335), s.finance.summary.totalCost); assertEquals(rs(43_585), s.finance.summary.grossDues); assertEquals(rs(7_050), s.finance.summary.unverifiedOverpayment); assertEquals("E", s.finance.workAccounts.last().first.code); assertEquals(QuotationStatus.ACCEPTED, s.quotations[1].q.status)
        house.saveQuotation(s.quotations[1].q, s.quotations[1].items).refused("items"); house.decline(y, true); assertEquals(QuotationStatus.ACCEPTED, now(p).quotations[1].q.status); house.decline(x, true); assertEquals(QuotationStatus.REJECTED, now(p).quotations[0].q.status)
    }

    @Test fun aSuppliersOffer_becomesAnOrder_withTheSameTotal(): Unit = a.on {
        val p = seeder.seed(); val sup = add("suppliers", "name" to "Gupta", "isActive" to 1L); add("materials", "projectId" to p, "name" to "Cement", "category" to "Cement", "unit" to "bag", "minimumStock" to "0", "wastageAllowancePercent" to "0")
        for ((n, change) in listOf<Pair<Int, (QuotationEntity) -> QuotationEntity>>(0 to { it.copy(taxBp = 2_800, transportPaise = 750_00) }, 1 to { it.copy(discountPaise = 1_234_56) })) {
            val id = house.saveQuotation(change(q(p, "Gupta", "Cement $n").copy(supplierId = sup)), listOf(i("Cement", "33.5", 401, "bag"), i("Binding wire $n", "7", 83, "kg"))).ok(); val total = now(p).quotations.first { it.q.id == id }.quote.total; val order = house.acceptAsOrder(id, sup).ok(); assertEquals(order, house.acceptAsOrder(id, sup).ok())
            val s = now(p); val l = s.finance.ledger; val o = l.purchases.first { it.id == order }; assertTrue(o.isPurchaseOrder); assertEquals("order $n", total, com.buildledger.core.data.repo.FinanceRepository.purchaseTotal(o, l.purchaseItems)); assertEquals("an order is no cost yet", SHARMA, s.sharma())
        }
        assertEquals("cement existed and was used", "1", one("SELECT COUNT(*) FROM materials WHERE name = 'Cement'"))
        // Refused halfway: nothing is left behind, and it can be tried again.
        val bad = house.saveQuotation(q(p, "Gupta", "Third").copy(supplierId = sup), listOf(i("New thing", "1", 5, "pc"))).ok(); exec("INSERT INTO purchases (projectId, supplierId, billNumber, isPurchaseOrder, status, epochDay, transportPaise, challanNumber, challanVerified, notes, createdAt, updatedAt) VALUES ($p, $sup, 'Q-${one("SELECT substr(uuid, 1, 6) FROM sync_records WHERE tableName = 'quotations' AND rowId = $bad")}', 0, 'ORDERED', 1, 0, '', 0, '', 0, 0)")
        house.acceptAsOrder(bad, sup).refused("bill"); assertEquals("0", one("SELECT COUNT(*) FROM materials WHERE name = 'New thing'")); assertEquals(QuotationStatus.OPEN, now(p).quotations.first { it.q.id == bad }.q.status); exec("DELETE FROM purchases WHERE billNumber LIKE 'Q-%' AND epochDay = 1"); house.acceptAsOrder(bad, sup).ok()
    }

    @Test fun roomsAndEstimate_arePlans_andFollowTheRealQuantities(): Unit = a.on {
        val p = seeder.seed(); val f = add("floors", "buildingId" to add("buildings", "projectId" to p, "name" to "Annex"), "name" to "Ground"); val r = add("rooms", "floorId" to f, "name" to "Hall", "roomType" to "Hall", "lengthFt" to "12", "widthFt" to "10", "heightFt" to "10")
        suspend fun room() = now(p).rooms.first { it.room.id == r }
        house.addOpening(RoomOpeningEntity(roomId = r, isDoor = true, name = "Door", widthFt = d("0"), heightFt = d("7"), createdAt = 0)).refused("size"); house.addOpening(RoomOpeningEntity(roomId = r, isDoor = true, name = "Door", widthFt = d("3"), heightFt = d("7"), createdAt = 0)).ok()
        assertEquals(0, d("419").compareTo(room().shape!!.walls)); assertEquals(7, house.estimateRoom(p, room())); assertEquals("not twice", 0, house.estimateRoom(p, room()))
        val paint = room().estimate.first { "paint, two" in it.item.description }.item; val m = add("materials", "projectId" to p, "name" to "Paint", "category" to "Paint", "unit" to "l", "minimumStock" to "0", "wastageAllowancePercent" to "0"); house.saveEstimate(paint.copy(ratePaise = 300_00, materialId = m)).ok()
        house.saveRoomItem(RoomItemEntity(roomId = r, kind = RoomItemKind.ELECTRICAL, name = "Fan point", count = 1, estimatePaise = 500_00, createdAt = 0)).ok(); var x = room(); assertEquals("9 l at 300 and a fan point", rs(3_200), x.planned); assertEquals(0, x.estimate.first { it.item.id == paint.id }.check.percent)
        val sup = add("suppliers", "name" to "S", "isActive" to 1L); val bill = add("purchases", "projectId" to p, "supplierId" to sup, "status" to "DELIVERED", "epochDay" to today); add("purchase_items", "purchaseId" to bill, "materialId" to m, "quantity" to "18", "receivedQuantity" to "18", "damagedQuantity" to "0", "ratePaise" to 100L); assertEquals(200, room().estimate.first { it.item.id == paint.id }.check.percent)
        val acc = now(p).finance.workAccounts.first { it.first.code == "D" }.first.id; house.saveEstimate(EstimateItemEntity(projectId = p, workAccountId = acc, kind = EstimateType.LABOUR, description = "Plaster", quantity = d("2809"), unit = "sq ft", createdAt = 0, updatedAt = 0)).ok(); assertEquals("as measured for account D", 100, now(p).estimate.first { it.item.description == "Plaster" }.check.percent)
        assertEquals(SHARMA[1], now(p).finance.summary.totalPaid)
    }

    @Test fun inspections_snags_warranty_andHandover(): Unit = a.on {
        val p = seeder.seed(); assertTrue(INSPECTION_TEMPLATES.values.all { it.size == it.toSet().size && it.size > 4 }); val id = house.startInspection(InspectionEntity(projectId = p, title = "Plaster", epochDay = today, createdAt = 0, updatedAt = 0), INSPECTION_TEMPLATES.getValue("Plaster")).ok()
        suspend fun insp() = now(p).inspections.first { it.inspection.id == id }
        house.finishInspection(insp(), "", "").refused("points"); insp().points.forEachIndexed { n, x -> house.setPoint(x, if (n == 4) InspectionResult.FAILED else InspectionResult.PASSED, if (n == 4) "Hall, north wall" else "") }
        assertEquals(1, house.finishInspection(insp(), "Er. Rao", "").ok()); assertEquals("the snag is made once", 0, house.finishInspection(insp(), "Er. Rao", "").ok()); assertEquals(InspectionResult.FAILED, insp().inspection.result); val snag = now(p).issues.single(); assertTrue("hollow" in snag.title && "north" in snag.description)
        house.settleIssue(snag, "", "").refused("action"); house.settleIssue(snag, "Chipped off and redone", "Er. Rao").ok(); house.setPoint(insp().points[4], InspectionResult.PASSED); house.finishInspection(insp(), "Er. Rao", "").ok(); assertEquals(InspectionResult.PASSED, insp().inspection.result)
        val ready = now(p).handovers.associate { it.account.code to it.ready }; assertEquals("overpaid, or still owed: not ready", mapOf("A" to false, "B" to false, "C" to false, "D" to false), ready); house.handOver(now(p).handovers[1], today, true, "").ok(); assertEquals(today, now(p).handovers[1].handover!!.epochDay)
        house.saveWarranty(WarrantyEntity(projectId = p, item = "Pump", provider = "Crompton", startEpochDay = today, endEpochDay = today, createdAt = 0, updatedAt = 0)).refused("end"); house.saveWarranty(WarrantyEntity(projectId = p, item = "Pump", provider = "Crompton", startEpochDay = today - 300, endEpochDay = today + 20, createdAt = 0, updatedAt = 0)).ok(); assertEquals(1, db.quoteDao().warrantiesEnding(today, today + 30)); assertEquals(0, db.quoteDao().warrantiesEnding(today, today + 10))
        house.saveTask(MaintenanceTaskEntity(projectId = p, title = "Clean the tank", everyMonths = 6, nextEpochDay = today - 1, createdAt = 0, updatedAt = 0)).ok(); assertEquals(1, db.quoteDao().maintenanceDue(today)); house.taskDone(now(p).tasks.single(), today, "done").ok(); assertEquals(LocalDate.now().plusMonths(6).toEpochDay(), now(p).tasks.single().nextEpochDay); assertEquals(1, now(p).log.size); assertEquals(0, db.quoteDao().maintenanceDue(today))
        house.saveFormula(FormulaEntity(name = "Bricks", expression = "area * (", createdAt = 0, updatedAt = 0)).refused("expression"); house.saveFormula(FormulaEntity(name = "Bricks", expression = "ceil(area * 5)", createdAt = 0, updatedAt = 0)).ok(); house.saveFormula(FormulaEntity(name = "Bricks", expression = "1", createdAt = 0, updatedAt = 0)).refused("name"); assertEquals(SHARMA, now(p).sharma())
    }

    @Test fun everyReport_isMade_andShowsTheSameFigures(): Unit = a.on {
        val p = seeder.seed(); plan.addHouseStages(p); val offer = house.saveQuotation(q(p, "Anil"), listOf(i("Wall", "10", 5), i("Ceiling", "7", 6))).ok(); house.saveQuotation(q(p, "Babu"), listOf(i("Wall", "10", 4))).ok(); house.startInspection(InspectionEntity(projectId = p, title = "Walls", epochDay = today, createdAt = 0, updatedAt = 0), listOf("Straight")).ok(); assertTrue(offer > 0)
        for (k in com.buildledger.core.reporting.ReportKind.entries) { val r = reports.build(k, p); assertTrue("$k", r.sections.isNotEmpty()); r.sections.filterIsInstance<com.buildledger.core.reporting.ReportSection.Table>().forEach { t -> t.rows.forEach { assertEquals("$k ${t.heading}", t.columns.size, it.size) }; t.totals?.let { assertEquals("$k totals", t.columns.size, it.size) } }
            if (k.isPlan) for (f in listOf(com.buildledger.core.reporting.ExportFormat.PDF, com.buildledger.core.reporting.ExportFormat.XLSX)) assertTrue("$k $f", com.buildledger.core.reporting.ReportExporter.writeFile(r, f, root).length() > 500) }
        val c = reports.build(com.buildledger.core.reporting.ReportKind.COMPLETION, p).sections.filterIsInstance<com.buildledger.core.reporting.ReportSection.KeyValues>().first { it.heading == "Money" }.rows.map { it.second }; assertEquals(listOf("₹2,81,835", "₹2,63,800", "₹25,085", "₹7,050", "₹18,035"), c)
    }

    private fun two(): Pair<FolderCloud, (TestPhone) -> SyncResult.Done> {
        val cloud = FolderCloud(File(root, "account")); a.vault.create("correct horse".toCharArray()); b.vault.join(a.vault.load()!!)
        return cloud to { p -> val v = p.vault; p.on { sync.run(cloud, v).let { assertTrue("$it", it is SyncResult.Done); it as SyncResult.Done } } }
    }

    /** Both owners tap "Accept" on their own phone before the phones have talked to each other. */
    @Test fun oneOfferAcceptedOnTwoPhones_isOneAccount_andOneOrder() {
        val (_, sync) = two()
        a.on { val p = seeder.seed(); val s = add("suppliers", "name" to "Gupta", "isActive" to 1L); house.saveQuotation(q(p, "Anil"), listOf(i("Wall", "1000", 12))).ok(); house.saveQuotation(q(p, "Gupta", "Cement").copy(supplierId = s), listOf(i("Cement", "10", 400, "bag"), i("Sand", "2", 6_000, "brass"))).ok() }
        b.on { repeat(3) { exec("DELETE FROM projects WHERE id = ${add("projects", "name" to "x$it", "status" to "IN_PROGRESS")}"); exec("DELETE FROM suppliers WHERE id = ${add("suppliers", "name" to "x$it")}") } }; sync(a); sync(b)
        fun accept(ph: TestPhone) = ph.on { val p = one("SELECT id FROM projects").toLong(); val s = now(p); val c = one("SELECT id FROM work_categories WHERE name LIKE '%aint%'").toLong(); s.quotations.forEach { x -> if (x.q.supplierId == null) house.acceptAsWork(x.q.id, c).ok() else house.acceptAsOrder(x.q.id, x.q.supplierId!!).ok() } }
        accept(a); accept(b); assertEquals(0, sync(a).conflicts); assertEquals("nothing to ask: both did the same", 0, sync(b).conflicts); repeat(2) { sync(a); sync(b) }
        listOf(a, b).forEach { x -> x.on { val p = one("SELECT id FROM projects").toLong(); val s = now(p); assertEquals(x.name, "5", one("SELECT COUNT(*) FROM work_accounts")); assertEquals("1|2|2", one("SELECT (SELECT COUNT(*) FROM purchases), (SELECT COUNT(*) FROM purchase_items), (SELECT COUNT(*) FROM materials)")); assertEquals(rs(293_835), s.finance.summary.totalCost); assertTrue(s.quotations.all { it.q.status == QuotationStatus.ACCEPTED && it.q.resultId != null }); assertEquals(0, one("SELECT COUNT(*) FROM sync_conflicts WHERE resolvedAt IS NULL").toInt()); assertEquals(emptyList<String>(), query("PRAGMA foreign_key_check")) } }
        assertEquals(a.on { engine.contents().toSortedMap() }, b.on { engine.contents().toSortedMap() })
    }

    /** The same wrong bill, corrected on both phones before they have talked to each other: the owner is asked, and it is never counted twice. */
    @Test fun aBillCorrectedOnTwoPhones_isAsked_neverDoubled() {
        val (_, sync) = two(); fun Running.work() = one("SELECT id FROM work_accounts WHERE code = 'A'").toLong()
        a.on { val p = seeder.seed(); val s = add("suppliers", "name" to "Gupta", "isActive" to 1L); val m = materials.saveMaterial(com.buildledger.core.database.entity.MaterialEntity(projectId = p, name = "Tiles", category = "Tiles", unit = "box", createdAt = 0, updatedAt = 0)).ok()
            materials.savePurchase(com.buildledger.core.database.entity.PurchaseEntity(projectId = p, supplierId = s, billNumber = "9", epochDay = today, createdAt = 0, updatedAt = 0), listOf(com.buildledger.core.database.entity.PurchaseItemEntity(purchaseId = 0, materialId = m, quantity = d("10"), ratePaise = 900_000)), usedOn = work()).ok() }; sync(a); sync(b)
        fun correct(ph: TestPhone, quantity: String, rate: Long) = ph.on { val id = one("SELECT id FROM purchases").toLong(); val i = db.materialDao().items(id).single(); materials.correctPurchase(db.materialDao().purchase(id)!!, listOf(i.copy(quantity = d(quantity), receivedQuantity = d(quantity), ratePaise = rate * 100)), listOf(work())).ok() }
        val state = "SELECT (SELECT COUNT(*) || ':' || MAX(quantity) || ':' || MAX(ratePaise) FROM purchase_items), (SELECT GROUP_CONCAT(type || ' ' || quantity) FROM (SELECT * FROM stock_movements ORDER BY type))"
        correct(a, "8", 900); correct(b, "9", 850); sync(a); assertTrue("asked", sync(b).conflicts > 0); b.on { assertEquals("until it is decided, what was entered here", "1:9:85000|IN_PURCHASE 9,OUT_CONSUMPTION 9", one(state)) }
        repeat(6) { listOf(b, a).forEach { x -> x.on { query("SELECT id FROM sync_conflicts WHERE resolvedAt IS NULL").forEach { c -> assertEquals(null, this.sync.resolve(c.toLong(), if (x === b) com.buildledger.core.data.sync.Decision.OTHER_PHONE else com.buildledger.core.data.sync.Decision.THIS_PHONE)) } } }; sync(b); sync(a) }
        listOf(a, b).forEach { x -> x.on { assertEquals(x.name, "1:8:90000|IN_PURCHASE 8,OUT_CONSUMPTION 8", one(state)); assertEquals("0", one("SELECT COUNT(*) FROM sync_conflicts WHERE resolvedAt IS NULL")); assertEquals(SHARMA[0] + rs(7_200), now(one("SELECT id FROM projects").toLong()).finance.summary.totalCost) } }
        assertEquals(a.on { engine.contents().toSortedMap() }, b.on { engine.contents().toSortedMap() })
    }

    /** The two decisions differ (another kind of work, and another account made meanwhile): still one account, and the owner is asked which version is right. */
    @Test fun offersAcceptedDifferently_areAsked_neverDoubled() {
        val (_, sync) = two(); a.on { val p = seeder.seed(); house.saveQuotation(q(p, "Anil"), listOf(i("Wall", "1000", 12))).ok() }; sync(a); sync(b)
        a.on { house.acceptAsWork(1, one("SELECT id FROM work_categories WHERE name LIKE '%aint%'").toLong()).ok() }; b.on { val other = add("work_accounts", "projectId" to one("SELECT id FROM projects"), "categoryId" to one("SELECT MIN(id) FROM work_categories"), "code" to "E", "name" to "Fence", "pricing" to "FIXED", "contractAmountPaise" to 5_000_00L, "status" to "ACTIVE"); assertTrue(other > 0); house.acceptAsWork(now(one("SELECT id FROM projects").toLong()).quotations.single().q.id, one("SELECT MIN(id) FROM work_categories").toLong()).ok() }
        sync(a); assertEquals(1, sync(b).conflicts); b.on { assertEquals("Sharma's four, the fence and one for the offer", "6", one("SELECT COUNT(*) FROM work_accounts")); assertEquals(null, this.sync.resolve(one("SELECT id FROM sync_conflicts WHERE resolvedAt IS NULL").toLong(), com.buildledger.core.data.sync.Decision.THIS_PHONE)) }
        // Both had also used the code "E" for something else; if that comes back as a question, it is answered as well.
        var asked = 0; repeat(6) { sync(b); sync(a); listOf(b, a).forEach { x -> x.on { query("SELECT id FROM sync_conflicts WHERE resolvedAt IS NULL").firstOrNull()?.let { c -> asked++; assertEquals(null, this.sync.resolve(c.toLong(), if (x === b) com.buildledger.core.data.sync.Decision.THIS_PHONE else com.buildledger.core.data.sync.Decision.OTHER_PHONE)) } } } }; assertTrue("comes to rest: $asked", asked < 4)
        listOf(a, b).forEach { x -> x.on { assertEquals("6", one("SELECT COUNT(*) FROM work_accounts")); assertEquals("0", one("SELECT COUNT(*) FROM sync_conflicts WHERE resolvedAt IS NULL")) } }; assertEquals(a.on { engine.contents().toSortedMap() }, b.on { engine.contents().toSortedMap() })
    }

    @Test fun everything_arrivesOnTheOtherPhone_andInABackup() {
        val cloud = FolderCloud(File(root, "account")); a.vault.create("correct horse".toCharArray()); b.vault.join(a.vault.load()!!)
        fun TestPhone.sync() = vault.let { v -> on { sync.run(cloud, v).let { assertTrue("$it", it is SyncResult.Done); it as SyncResult.Done } } }
        a.on { val p = seeder.seed(); val s = add("suppliers", "name" to "G", "isActive" to 1L); val q = house.saveQuotation(q(p, "G", "Sand").copy(supplierId = s), listOf(i("Sand", "2", 6_000, "brass"))).ok(); house.acceptAsOrder(q, s).ok(); house.startInspection(InspectionEntity(projectId = p, title = "Walls", epochDay = today, createdAt = 0, updatedAt = 0), listOf("Straight")).ok(); house.saveFormula(FormulaEntity(name = "F", expression = "a*2", createdAt = 0, updatedAt = 0)).ok(); house.handOver(now(p).handovers[2], today, false, "").ok() }
        b.on { repeat(4) { exec("DELETE FROM suppliers WHERE id = ${add("suppliers", "name" to "x$it")}"); exec("DELETE FROM projects WHERE id = ${add("projects", "name" to "x$it", "status" to "IN_PROGRESS")}") } }; a.sync(); b.sync(); assertEquals(0, a.sync().conflicts)
        assertEquals(a.on { engine.contents().toSortedMap() }, b.on { engine.contents().toSortedMap() }); b.on { val p = one("SELECT id FROM projects").toLong(); val s = now(p); assertEquals(SHARMA, s.sharma()); assertEquals("the quotation knows its order by this phone's number", one("SELECT id FROM purchases"), "${s.quotations.single().q.resultId}"); assertEquals(1, s.inspections.single().points.size); assertTrue(s.handovers.any { it.handover != null }); assertFalse(house.observeFormulas().first().isEmpty()) }
        val file = File(root, "x.blbak"); a.vault.let { v -> a.on { assertTrue(manager.createBackup(android.net.Uri.fromFile(file), v.load()!!, "t").isSuccess); assertTrue(manager.inspect(android.net.Uri.fromFile(file), "correct horse".toCharArray()).isSuccess) } }
    }
}

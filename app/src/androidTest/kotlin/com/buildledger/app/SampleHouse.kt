package com.buildledger.app

import android.content.ContentUris
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.provider.MediaStore
import androidx.test.platform.app.InstrumentationRegistry
import com.buildledger.core.calculations.CalculatorRegistry
import com.buildledger.core.common.Outcome
import com.buildledger.core.data.prefs.AppPreferences
import com.buildledger.core.data.prefs.UserPreferencesRepository
import com.buildledger.core.data.repo.CostItem
import com.buildledger.core.data.repo.DemoDataSeeder
import com.buildledger.core.data.repo.HouseRepository
import com.buildledger.core.data.repo.LedgerRepository
import com.buildledger.core.data.repo.MaterialRepository
import com.buildledger.core.data.repo.PlanRepository
import com.buildledger.core.data.repo.ProjectRepository
import com.buildledger.core.data.repo.ReminderRepository
import com.buildledger.core.data.repo.SiteRepository
import com.buildledger.core.data.repo.VaultRepository
import com.buildledger.core.data.repo.WorkforceRepository
import com.buildledger.core.database.BuildLedgerDatabase
import com.buildledger.core.database.entity.BuildingEntity
import com.buildledger.core.database.entity.ContractMilestoneEntity
import com.buildledger.core.database.entity.ContractorEntity
import com.buildledger.core.database.entity.CuringScheduleEntity
import com.buildledger.core.database.entity.DocumentEntity
import com.buildledger.core.database.entity.EstimateItemEntity
import com.buildledger.core.database.entity.ExpenseEntity
import com.buildledger.core.database.entity.FloorEntity
import com.buildledger.core.database.entity.FormulaEntity
import com.buildledger.core.database.entity.FundingReceiptEntity
import com.buildledger.core.database.entity.FundingSourceEntity
import com.buildledger.core.database.entity.ImportHistoryEntity
import com.buildledger.core.database.entity.IncidentEntity
import com.buildledger.core.database.entity.InspectionEntity
import com.buildledger.core.database.entity.LoanEntity
import com.buildledger.core.database.entity.MaintenanceTaskEntity
import com.buildledger.core.database.entity.MaterialEntity
import com.buildledger.core.database.entity.MeasurementEntity
import com.buildledger.core.database.entity.MeasurementSectionEntity
import com.buildledger.core.database.entity.PaymentEntity
import com.buildledger.core.database.entity.PurchaseEntity
import com.buildledger.core.database.entity.PurchaseItemEntity
import com.buildledger.core.database.entity.QuotationEntity
import com.buildledger.core.database.entity.QuotationItemEntity
import com.buildledger.core.database.entity.ReminderEntity
import com.buildledger.core.database.entity.RoomEntity
import com.buildledger.core.database.entity.RoomItemEntity
import com.buildledger.core.database.entity.RoomOpeningEntity
import com.buildledger.core.database.entity.SavedCalculationEntity
import com.buildledger.core.database.entity.SiteIssueEntity
import com.buildledger.core.database.entity.SiteLogEntity
import com.buildledger.core.database.entity.StageMaterialEntity
import com.buildledger.core.database.entity.StageMilestoneEntity
import com.buildledger.core.database.entity.StockMovementEntity
import com.buildledger.core.database.entity.SupplierEntity
import com.buildledger.core.database.entity.TileBatchEntity
import com.buildledger.core.database.entity.TileCatalogEntity
import com.buildledger.core.database.entity.TileRoomEntryEntity
import com.buildledger.core.database.entity.WarrantyEntity
import com.buildledger.core.model.AttachmentKind
import com.buildledger.core.model.EstimateType
import com.buildledger.core.model.ExpenseCategory
import com.buildledger.core.model.FundingKind
import com.buildledger.core.model.ImportSource
import com.buildledger.core.model.ImportStatus
import com.buildledger.core.model.InspectionResult
import com.buildledger.core.model.IssueSeverity
import com.buildledger.core.model.IssueStatus
import com.buildledger.core.model.OwnerType
import com.buildledger.core.model.PaymentMode
import com.buildledger.core.model.PaymentType
import com.buildledger.core.model.PurchaseStatus
import com.buildledger.core.model.RoomItemKind
import com.buildledger.core.model.StockMovementType
import com.buildledger.core.model.TileSurface
import com.buildledger.core.data.repo.AttendanceDraft
import com.buildledger.core.database.entity.WorkAccountEntity
import com.buildledger.core.model.AttendanceStatus
import com.buildledger.core.model.PricingMethod
import com.buildledger.core.navigation.ADDED_ROUTE_CLASSES
import com.buildledger.core.navigation.ALL_ROUTE_CLASSES
import kotlinx.coroutines.flow.first
import kotlinx.serialization.InternalSerializationApi
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.serializer
import java.io.File
import java.math.BigDecimal
import java.time.LocalDate
import javax.inject.Inject
import kotlin.reflect.KClass

/**
 * The Sharma project with something on every screen, entered through the app's own repositories, for tests that open all of them. Synthetic data only.
 *
 * [build] adds nothing that costs money: the five Sharma totals stay what they are. [addCosts] then adds what some screens need to show anything
 * (a delivered bill, an expense, a payment to a supplier).
 */
class SampleHouse @Inject constructor(
    private val db: BuildLedgerDatabase, private val prefs: UserPreferencesRepository, private val seeder: DemoDataSeeder, private val projects: ProjectRepository, private val workforce: WorkforceRepository,
    private val ledger: LedgerRepository, private val site: SiteRepository, private val vault: VaultRepository, private val materials: MaterialRepository, private val house: HouseRepository, private val plan: PlanRepository, private val reminders: ReminderRepository,
) {
    var project = 0L; private set
    private var before = 0L
    private val ids = HashMap<String, Long>()
    private val today = LocalDate.now().toEpochDay()
    private val cache = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir

    private fun <T> Outcome<T>.ok(): T { check(this is Outcome.Success) { "sample house: $this" }; return value }
    private fun d(s: String) = BigDecimal(s)
    private fun id(sql: String) = db.openHelper.readableDatabase.query(sql).use { if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else 0L }
    private fun account(code: String) = id("SELECT id FROM work_accounts WHERE projectId = $project AND code = '$code'")

    /** Records kept outside a project, which deleting it doesn't remove. Also cleans up after a run that was stopped half way. */
    private suspend fun removeShared() = db.openHelper.writableDatabase.run {
        listOf("DELETE FROM saved_calculations WHERE title LIKE 'Sample:%'", "DELETE FROM formulas WHERE name LIKE 'Sample:%'", "DELETE FROM tile_batches WHERE batchNumber LIKE 'SMP-%'", "DELETE FROM tile_catalog WHERE name LIKE 'Sample:%'",
            "DELETE FROM contractors WHERE name LIKE 'Sample:%'", "DELETE FROM suppliers WHERE name LIKE 'Sample:%'", "DELETE FROM work_categories WHERE isCustom = 1 AND name LIKE 'Sample:%' AND id NOT IN (SELECT categoryId FROM work_accounts)",
            // Every sample project brings its three workers; those of deleted ones would pile up in the list.
            "DELETE FROM workers WHERE name IN ('Ramesh Mistri', 'Suresh Labour', 'Ganesh Mistri') AND id NOT IN (SELECT workerId FROM attendance) AND id NOT IN (SELECT workerId FROM payments WHERE workerId IS NOT NULL)").forEach(::execSQL)
        db.siteDao().pendingReminders().filter { it.title.startsWith("Sample:") }.forEach { reminders.delete(it) } }

    suspend fun build(): Long {
        before = prefs.current().activeProjectId; prefs.setOnboardingComplete()
        id("SELECT id FROM projects WHERE name = 'Sharma Residence'").takeIf { it > 0 }?.let { projects.deleteProject(it) }; removeShared()
        project = seeder.seed(); val c = account("C"); val plaster = account("D"); val category = id("SELECT id FROM work_categories WHERE name LIKE 'Plaster%'")

        // People, house, measurements, calculations
        val contractor = workforce.saveContractor(ContractorEntity(name = "Sample: Mahesh Electricals", trade = "Electrical", contactPerson = "Mahesh", createdAt = 0, updatedAt = 0)).ok()
        db.openHelper.writableDatabase.execSQL("UPDATE contracts SET contractorId = $contractor WHERE projectId = $project"); db.openHelper.writableDatabase.execSQL("UPDATE work_accounts SET contractorId = $contractor WHERE id = $c")
        val contract = id("SELECT id FROM contracts WHERE projectId = $project"); listOf("Pipes and boxes" to 20_000L, "Wiring" to 20_000L, "Switches and testing" to 10_000L).forEachIndexed { i, (t, r) -> ledger.addMilestone(ContractMilestoneEntity(contractId = contract, title = t, amountPaise = r * 100, dueEpochDay = today + 10L * i, completedEpochDay = if (i == 0) today - 5 else null, sortOrder = i)).ok() }
        val building = projects.saveBuilding(BuildingEntity(projectId = project, name = "Main house", buildingType = "House", floorsPlanned = 2, lengthFt = d("40"), widthFt = d("30"), createdAt = 0)).ok()
        val floor = projects.saveFloor(FloorEntity(buildingId = building, name = "Ground floor", level = 0, areaSqFt = d("1200"), ceilingHeightFt = d("10"), createdAt = 0), project).ok()
        val hall = projects.saveRoom(RoomEntity(floorId = floor, name = "Hall", roomType = "Hall", lengthFt = d("12"), widthFt = d("10"), heightFt = d("10"), createdAt = 0), project).ok()
        projects.saveRoom(RoomEntity(floorId = floor, name = "Kitchen", roomType = "Kitchen", lengthFt = d("10"), widthFt = d("8"), heightFt = d("10"), createdAt = 0), project).ok()
        site.saveMeasurement(MeasurementEntity(projectId = project, roomId = hall, title = "Hall floor", unit = "sq ft", epochDay = today - 3, verified = false, claimedQuantity = d("132"), createdAt = 0, updatedAt = 0),
            listOf(MeasurementSectionEntity(measurementId = 0, label = "Floor", length = d("12"), breadth = d("10"), count = d("1")), MeasurementSectionEntity(measurementId = 0, label = "Pillar", length = d("1"), breadth = d("1"), count = d("2"), isDeduction = true))).ok()
        val calc = CalculatorRegistry.all.first { it.screen.startsWith("120") }
        val saved = site.saveCalculation(SavedCalculationEntity(projectId = project, calculatorKey = calc.key, title = "Sample: Hall slab", inputsJson = calc.inputs.joinToString(",", "{", "}") { "\"${it.key}\":\"${it.default ?: it.options.firstOrNull()?.key ?: "10"}\"" }, resultSummary = "Cement, sand and aggregate for the slab", primaryResult = "150 cu ft", createdAt = 0, updatedAt = 0))

        // Material on site, an order that costs nothing until it is delivered, tiles
        val supplier = materials.saveSupplier(SupplierEntity(name = "Sample: Gupta Building Materials", contactPerson = "Mr. Gupta", materials = "Cement, sand, steel", creditDays = 15, createdAt = 0, updatedAt = 0)).ok()
        val cement = materials.saveMaterial(MaterialEntity(projectId = project, name = "Cement", category = "Cement", unit = "bags", minimumStock = d("100"), defaultRatePaise = 38_000, createdAt = 0, updatedAt = 0)).ok()
        val sand = materials.saveMaterial(MaterialEntity(projectId = project, name = "River sand", category = "Sand", unit = "cu ft", minimumStock = d("50"), defaultRatePaise = 6_000, createdAt = 0, updatedAt = 0)).ok()
        fun move(m: Long, t: StockMovementType, q: String, on: Long? = null) = StockMovementEntity(materialId = m, type = t, quantity = d(q), epochDay = today - 6, workAccountId = on, location = "Site store", createdAt = 0)
        materials.recordMovement(move(cement, StockMovementType.ADJUSTMENT_IN, "120"), project).ok(); materials.recordMovement(move(cement, StockMovementType.OUT_CONSUMPTION, "45", plaster), project).ok(); materials.recordMovement(move(sand, StockMovementType.ADJUSTMENT_IN, "400"), project).ok()
        val order = materials.savePurchase(PurchaseEntity(projectId = project, supplierId = supplier, billNumber = "PO-7", isPurchaseOrder = true, status = PurchaseStatus.ORDERED, epochDay = today - 2, expectedEpochDay = today + 3, createdAt = 0, updatedAt = 0),
            listOf(PurchaseItemEntity(purchaseId = 0, materialId = cement, quantity = d("80"), ratePaise = 38_500, receivedQuantity = BigDecimal.ZERO))).ok()
        val tile = materials.saveTile(TileCatalogEntity(name = "Sample: Vitrified ivory", brand = "Kajaria", lengthMm = 600, widthMm = 600, piecesPerBox = 4, ratePerBoxPaise = 92_000, finish = "Glossy", surface = TileSurface.FLOOR, createdAt = 0)).ok()
        materials.saveBatch(TileBatchEntity(tileId = tile, projectId = project, batchNumber = "SMP-B12", shade = "A3", boxesReceived = 12, boxesBroken = 1, piecesBroken = 2, epochDay = today - 4)).ok()
        materials.saveTileEntry(TileRoomEntryEntity(projectId = project, roomId = hall, roomName = "Hall", surface = TileSurface.FLOOR, tileId = tile, areaSqFt = d("120"), wastagePercent = d("8"), boxes = 9, laborRatePerSqFtPaise = 2_500, status = "In progress", createdAt = 0)).ok()

        // Diary, snags, curing, checklist, imports, reminders
        val log = site.saveLog(SiteLogEntity(projectId = project, epochDay = today - 1, weather = "Sunny", headcount = 5, workDone = "Wall plaster in the hall, second coat", materialsReceived = "20 bags of cement", visitors = "Engineer", issues = "Water pressure low", stage = "Plastering", createdAt = 0, updatedAt = 0)).ok()
        site.saveLog(SiteLogEntity(projectId = project, epochDay = today - 2, weather = "Cloudy", headcount = 4, workDone = "First coat finished", stage = "Plastering", createdAt = 0, updatedAt = 0)).ok()
        val issue = site.saveIssue(SiteIssueEntity(projectId = project, workAccountId = plaster, title = "Hollow plaster near the window", description = "Sounds hollow on 2 sq ft", location = "Hall", severity = IssueSeverity.HIGH, status = IssueStatus.OPEN, assignee = "Plaster contractor", reportedEpochDay = today - 2, dueEpochDay = today + 4, createdAt = 0, updatedAt = 0)).ok()
        site.saveCuring(CuringScheduleEntity(projectId = project, element = "First slab", castEpochDay = today - 3, requiredDays = 14, curedDays = "${today - 2},${today - 1}")).ok()
        val import = site.recordImport(ImportHistoryEntity(projectId = project, source = ImportSource.CSV, fileName = "payments.csv", status = ImportStatus.PARTIAL, recordsCreated = 4, recordsSkipped = 1, duplicatesFound = 1, summary = "4 payments added, 1 duplicate skipped", importedAt = 0))
        val reminder = reminders.save(ReminderEntity(projectId = project, title = "Sample: Pay the plaster contractor", category = "Payment", dueAt = System.currentTimeMillis() + 3L * 86_400_000, notify = false, createdAt = 0)).ok()

        // Photos and papers
        val photo = vault.importFile(picture("wall-before.jpg", 0xFF8D6E63.toInt(), "Before plaster"), "wall-before.jpg", "image/jpeg", project, AttachmentKind.PHOTO, "North wall before plaster", OwnerType.WORK_ACCOUNT to plaster, "wall,before", "North wall").ok()
        vault.importFile(picture("wall-after.jpg", 0xFFBCAAA4.toInt(), "After plaster"), "wall-after.jpg", "image/jpeg", project, AttachmentKind.PHOTO, "North wall after plaster", OwnerType.WORK_ACCOUNT to plaster, "wall,after", "North wall").ok()
        val bill = vault.importFile(paper("bill-408.pdf", "GUPTA BUILDING MATERIALS", "Bill INV-408", "Total 19,250"), "bill-408.pdf", "application/pdf", project, AttachmentKind.BILL, "Cement bill", OwnerType.WORK_ACCOUNT to plaster).ok()
        vault.saveDocument(DocumentEntity(attachmentId = bill, projectId = project, title = "Cement bill INV-408", documentNumber = "INV-408", partyName = "Gupta Building Materials", amountPaise = 1_925_000, epochDay = today - 5, createdAt = 0)).ok()
        val drawing = vault.importFile(paper("ground-floor.pdf", "Ground floor plan", "Hall 12 x 10 ft", "Kitchen 10 x 8 ft"), "ground-floor.pdf", "application/pdf", project, AttachmentKind.DRAWING, "Ground floor plan").ok()
        vault.saveDocument(DocumentEntity(attachmentId = drawing, projectId = project, title = "Ground floor plan", revision = "R2", epochDay = today - 60, createdAt = 0)).ok()

        // Plan and money
        projects.setBudget(project, category, 25_000_000); plan.addHouseStages(project); plan.planDates(project); val stage = id("SELECT id FROM work_progress WHERE projectId = $project AND stage = 'Internal plaster'").takeIf { it > 0 } ?: id("SELECT MIN(id) FROM work_progress WHERE projectId = $project")
        plan.observe(project).first().items.firstOrNull { it.name.startsWith("D ·") }?.let { i: CostItem -> plan.assign(project, i, stage) }
        plan.saveMilestone(StageMilestoneEntity(stageId = stage, title = "Hall finished", dueEpochDay = today + 7, createdAt = 0)).ok(); plan.saveMaterial(StageMaterialEntity(stageId = stage, materialId = cement, name = "Cement", quantity = d("60"), unit = "bags", createdAt = 0)).ok()
        plan.saveSource(FundingSourceEntity(projectId = project, kind = FundingKind.SAVINGS, name = "Own savings", plannedPaise = 20_000_000, createdAt = 0, updatedAt = 0), null).ok()
        val loan = plan.saveSource(FundingSourceEntity(projectId = project, kind = FundingKind.LOAN, name = "State Bank", plannedPaise = 100_000_000, createdAt = 0, updatedAt = 0), LoanEntity(sourceId = 0, sanctionedPaise = 100_000_000, annualRateBp = 900, months = 240, firstEmiEpochDay = today + 20, createdAt = 0, updatedAt = 0)).ok()
        plan.addReceipt(FundingReceiptEntity(sourceId = loan, amountPaise = 50_000_000, epochDay = today - 30, createdAt = 0), "sample-$loan").ok()

        // Offers, estimate, rooms, quality, after the building
        fun offer(who: String, rate: Long) = QuotationEntity(projectId = project, subject = "Painting", partyName = who, epochDay = today - 4, validUntilEpochDay = today + 20, taxBp = 1_800, createdAt = 0, updatedAt = 0) to listOf(QuotationItemEntity(quotationId = 0, description = "Wall paint", quantity = d("2800"), unit = "sq ft", ratePaise = rate), QuotationItemEntity(quotationId = 0, description = "Primer", quantity = d("2800"), unit = "sq ft", ratePaise = rate / 3))
        val quote = offer("Anil Painters", 1_200).let { (q, i) -> house.saveQuotation(q, i).ok() }; offer("Babu & Sons", 1_350).let { (q, i) -> house.saveQuotation(q, i).ok() }
        house.saveEstimate(EstimateItemEntity(projectId = project, stageId = stage, materialId = cement, kind = EstimateType.MATERIAL, description = "Cement for plaster", quantity = d("60"), unit = "bags", ratePaise = 38_000, createdAt = 0, updatedAt = 0)).ok()
        house.addOpening(RoomOpeningEntity(roomId = hall, isDoor = true, name = "Main door", widthFt = d("3.5"), heightFt = d("7"), createdAt = 0)).ok(); house.saveRoomItem(RoomItemEntity(roomId = hall, kind = RoomItemKind.ELECTRICAL, name = "Fan point", place = "Ceiling", count = 2, estimatePaise = 90_000, createdAt = 0)).ok()
        house.estimateRoom(project, house.observe(project).first().rooms.first { it.room.id == hall })
        val inspection = house.startInspection(InspectionEntity(projectId = project, stageId = stage, title = "Plaster", inspector = "Er. Rao", epochDay = today - 1, createdAt = 0, updatedAt = 0), listOf("Even thickness", "No cracks", "Corners straight")).ok()
        house.observe(project).first().inspections.first { it.inspection.id == inspection }.points.first().let { house.setPoint(it, InspectionResult.PASSED) }
        house.saveIncident(IncidentEntity(projectId = project, epochDay = today - 9, title = "Scaffold board slipped", description = "Nobody hurt", actionTaken = "Boards tied", createdAt = 0, updatedAt = 0)).ok()
        house.saveWarranty(WarrantyEntity(projectId = project, item = "Water pump", provider = "Crompton", startEpochDay = today - 20, endEpochDay = today + 340, createdAt = 0, updatedAt = 0)).ok()
        house.saveTask(MaintenanceTaskEntity(projectId = project, title = "Clean the water tank", everyMonths = 6, nextEpochDay = today, createdAt = 0, updatedAt = 0)).ok(); house.saveFormula(FormulaEntity(name = "Sample: Bricks for a wall", expression = "ceil(length * height * 5)", unit = "bricks", createdAt = 0, updatedAt = 0)).ok()

        ids += mapOf("projectId" to project, "accountId" to plaster, "labour" to account("A"), "workerId" to id("SELECT MIN(workerId) FROM payments WHERE projectId = $project"), "contractorId" to contractor, "paymentId" to id("SELECT MIN(id) FROM payments WHERE projectId = $project"), "categoryId" to category, "epochDay" to today - 25,
            "attendanceId" to id("SELECT MIN(id) FROM attendance WHERE projectId = $project"), "tiles" to id("SELECT id FROM work_categories WHERE name LIKE 'Tiles%'"), "contractId" to contract, "buildingId" to building, "floorId" to floor, "roomId" to hall, "measurementId" to id("SELECT MIN(id) FROM measurements WHERE projectId = $project"), "supplierId" to supplier, "materialId" to cement, "purchaseId" to order,
            "logId" to log, "issueId" to issue, "attachmentId" to photo, "importId" to import, "reminderId" to reminder, "stageId" to stage, "sourceId" to loan, "quotationId" to quote, "inspectionId" to inspection, "entryId" to id("SELECT MAX(id) FROM tile_room_entries"), "amountPaise" to 2_000_000L, "saved" to saved, "bill" to bill, "drawing" to drawing)
        projects.setActive(project); return project
    }

    /** A delivered bill, a payment to the supplier and an expense. From here on the project costs more than the Sharma totals. */
    suspend fun addCosts() {
        val supplier = ids.getValue("supplierId"); val cement = ids.getValue("materialId")
        materials.savePurchase(PurchaseEntity(projectId = project, supplierId = supplier, billNumber = "INV-408", isPurchaseOrder = false, status = PurchaseStatus.DELIVERED, epochDay = today - 5, transportPaise = 80_000, challanNumber = "CH-11", createdAt = 0, updatedAt = 0),
            listOf(PurchaseItemEntity(purchaseId = 0, materialId = cement, quantity = d("50"), ratePaise = 38_500, receivedQuantity = d("50"), damagedQuantity = d("2")))).ok()
        ledger.savePayment(PaymentEntity(projectId = project, supplierId = supplier, type = PaymentType.PAYMENT, amountPaise = 1_000_000, epochDay = today - 4, mode = PaymentMode.UPI, payeeName = "Gupta Building Materials", createdAt = 0, updatedAt = 0)).ok()
        ids["expenseId"] = ledger.saveExpense(ExpenseEntity(projectId = project, category = ExpenseCategory.TOOLS, title = "Trowels and buckets", vendor = "Hardware shop", amountPaise = 120_000, paidPaise = 100_000, epochDay = today - 3, billNumber = "88", createdAt = 0, updatedAt = 0)).ok()
        // Tiles by the day, 40 % done: two people, floor and wall tiles, adhesive and transport.
        val category = id("SELECT id FROM work_categories WHERE name LIKE 'Tiles%'"); val people = listOf("Suresh Labour", "Ganesh Mistri").map { n -> id("SELECT MAX(w.id) FROM workers w JOIN attendance a ON a.workerId = w.id WHERE w.name = '$n' AND a.projectId = $project") }
        val tiles = projects.saveAccount(WorkAccountEntity(projectId = project, categoryId = category, code = projects.nextAccountCode(project), name = "Tiles in the whole house", pricing = PricingMethod.DAILY_WAGE, unit = "day", scopeLabel = "Entire project", progressPercent = 40, createdAt = 0, updatedAt = 0)).ok()
        workforce.markAll(project, people.flatMap { p -> List(4) { AttendanceDraft(p, tiles, today - 4 + it, AttendanceStatus.PRESENT) } }).ok()
        for ((name, unit, quantity, rate) in listOf(listOf("Floor tiles 600×600", "box", "24", "85000"), listOf("Wall tiles 300×450", "box", "30", "62000"), listOf("Tile adhesive 20 kg", "bag", "18", "34000"))) {
            val m = materials.saveMaterial(MaterialEntity(projectId = project, name = name, category = "Tiles", unit = unit, defaultRatePaise = rate.toLong(), createdAt = 0, updatedAt = 0)).ok()
            materials.savePurchase(PurchaseEntity(projectId = project, supplierId = supplier, status = PurchaseStatus.DELIVERED, epochDay = today - 4, createdAt = 0, updatedAt = 0), listOf(PurchaseItemEntity(purchaseId = 0, materialId = m, quantity = d(quantity), ratePaise = rate.toLong())), usedOn = tiles).ok().let { if (name.startsWith("Floor")) ids["bought"] = it } }
        ledger.saveExpense(ExpenseEntity(projectId = project, workAccountId = tiles, category = ExpenseCategory.TRANSPORT, title = "Transport of tiles", amountPaise = 180_000, paidPaise = 180_000, epochDay = today - 4, createdAt = 0, updatedAt = 0)).ok()
        val kitchen = id("SELECT r.id FROM rooms r JOIN floors f ON f.id = r.floorId JOIN buildings b ON b.id = f.buildingId WHERE b.projectId = $project AND r.name = 'Kitchen'"); val tile = id("SELECT MAX(id) FROM tile_catalog WHERE name LIKE 'Sample:%'")
        materials.saveTileEntry(TileRoomEntryEntity(projectId = project, roomId = kitchen, roomName = "Kitchen", surface = TileSurface.WALL, tileId = tile, areaSqFt = d("180"), wastagePercent = d("10"), boxes = 13, status = "Laid", createdAt = 0)).ok()
    }

    /** Names as long as people can make them, for a kind of worker and a kind of work: narrow displays have to take them too. */
    suspend fun longNames() { projects.addCategory("Sample: Aluminium windows, sliding doors & mosquito nets", "handyman", PricingMethod.FIXED, "lump sum")
        db.openHelper.writableDatabase.run { execSQL("UPDATE workers SET role = 'OTHER', trade = 'Marble polish & fixing mistri' WHERE name = 'Ganesh Mistri'"); execSQL("UPDATE workers SET role = 'LABOUR', trade = 'Shuttering & scaffolding help' WHERE name = 'Suresh Labour'") } }

    /** An order with two materials, as an accepted offer makes it. */
    fun orderTwo(): Long = kotlinx.coroutines.runBlocking { materials.savePurchase(PurchaseEntity(projectId = project, supplierId = ids.getValue("supplierId"), billNumber = "Q-2", isPurchaseOrder = true, status = PurchaseStatus.ORDERED, epochDay = today - 1, createdAt = 0, updatedAt = 0),
        listOf(ids.getValue("materialId") to ("10" to 40_000L), id("SELECT id FROM materials WHERE projectId = $project AND name = 'River sand'") to ("30" to 6_000L)).map { (m, x) -> PurchaseItemEntity(purchaseId = 0, materialId = m, quantity = d(x.first), ratePaise = x.second, receivedQuantity = BigDecimal.ZERO) }).ok() }

    /** The wages as the first versions recorded them: paid for a work, with the name typed at best (one has none) and no worker chosen. The totals stay what they are. */
    fun asInTheFirstVersions() = db.openHelper.writableDatabase.run {
        val wages = "SELECT p.id FROM payments p JOIN work_accounts a ON a.id = p.workAccountId WHERE p.projectId = $project AND a.pricing = 'DAILY_WAGE'"
        listOf("DELETE FROM payment_recipient_allocations WHERE paymentId IN ($wages)", "UPDATE payments SET workerId = NULL WHERE id IN ($wages)", "UPDATE payments SET payeeName = '' WHERE projectId = $project AND payeeName = 'Suresh Labour'").forEach(::execSQL) }

    /** Payment PDFs that this app itself, and no other, has put into the phone's Downloads: name and address. */
    fun downloads(): List<Pair<String, Uri>> = InstrumentationRegistry.getInstrumentation().targetContext.run { val all = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        contentResolver.query(all, arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME), "${MediaStore.MediaColumns.OWNER_PACKAGE_NAME} = ? AND ${MediaStore.MediaColumns.DISPLAY_NAME} LIKE '%\\_payments\\_%' ESCAPE '\\'", arrayOf(packageName), null)!!.use { c -> buildList { while (c.moveToNext()) add(c.getString(1) to ContentUris.withAppendedId(all, c.getLong(0))) } } }
    fun removeDownloads() = InstrumentationRegistry.getInstrumentation().targetContext.contentResolver.let { r -> downloads().forEach { r.delete(it.second, null, null) } }

    suspend fun remove() { removeDownloads(); projects.deleteProject(project); removeShared(); prefs.setActiveProject(id("SELECT id FROM projects WHERE id = $before")); cache.listFiles { f -> f.name.startsWith("sample-") }?.forEach { it.delete() } }

    /** Every setting a button can change, as on a new phone. Tests that press buttons call this, so that no later test finds other units or another theme. */
    suspend fun settings() = AppPreferences().run {
        prefs.setTheme(theme); prefs.setDotMatrix(dotMatrixNumbers); prefs.setLengthUnit(lengthUnit); prefs.setBulkUnit(bulkUnit); prefs.setCompactAmounts(compactAmounts); prefs.setShowPaise(showPaise); prefs.setDateFormat(dateFormat)
        prefs.setWastageDefaults(wastageDefaultsJson); prefs.setRatePresets(ratePresetsJson); prefs.setLockAfter(lockAfterSeconds); prefs.setBiometric(biometricEnabled); prefs.setNotifyPrivately(notifyPrivately); prefs.setVoiceEntry(voiceEntry)
        prefs.setNotifications(notifyReminders, notifyLowStock, notifyDues, notifyDailyAttendance, dailyAttendanceHour); prefs.setAutoBackup(autoBackup, autoBackupFolder, autoBackupDays, autoBackupKeep, autoBackupChargingOnly); prefs.setEase(simpleMode, textScale, highContrast, reduceMotion) }

    /** Goes up with every row that is added, changed or deleted (the change log of schema v8). */
    fun changes() = id("SELECT MAX(seq) FROM sync_changes")

    /** Arguments that open [route] on something that exists, as JSON for `bl_args`. */
    @OptIn(InternalSerializationApi::class)
    fun args(route: KClass<*>): String {
        val screen = route.simpleName!!.take(4); if (screen == "S296") asInTheFirstVersions()
        val special = mapOf("S212" to mapOf("attachmentId" to "bill"), "S219" to mapOf("attachmentId" to "bill"), "S215" to mapOf("attachmentId" to "drawing"), "S120" to mapOf("calculationId" to "saved"), "S149" to mapOf("calculationId" to "saved"),
            "S042" to mapOf("accountId" to ""), "S032" to mapOf("accountId" to "labour"), "S060" to mapOf("accountId" to "labour"), "S066" to mapOf("accountId" to "labour"), "S082" to mapOf("accountId" to "labour"),
            // A payment is for a work or for a supplier, not both; and this one is the day without attendance.
            "S073" to mapOf("supplierId" to ""), "S089" to mapOf("supplierId" to ""), "S069" to mapOf("epochDay" to ""),
            // A worker's page opens with the work where most is owed to them, not with the plastering, which has an agreed price.
            "S293" to mapOf("accountId" to ""), "S294" to mapOf("accountId" to ""), "S296" to mapOf("accountId" to ""), "S298" to mapOf("categoryId" to "tiles"), "S299" to mapOf("purchaseId" to "bought"), "S179" to mapOf("purchaseId" to ""))[screen].orEmpty(); val d = route.serializer().descriptor
        return (0 until d.elementsCount).mapNotNull { i -> val n = d.getElementName(i); val id = ids[special[n] ?: n]
            when { d.getElementDescriptor(i).kind == PrimitiveKind.STRING -> when { n == "subject" && screen == "S282" -> "\"$n\":\"Painting\""; n == "reportKey" -> "\"$n\":\"project_summary\""; d.isElementOptional(i) -> null; else -> "\"$n\":\"x\"" }
                id != null -> "\"$n\":$id"; d.isElementOptional(i) -> null; else -> "\"$n\":1" } }.joinToString(",", "{", "}")
    }

    private fun picture(name: String, color: Int, text: String) = File(cache, "sample-$name").apply { val b = Bitmap.createBitmap(1200, 900, Bitmap.Config.ARGB_8888); Canvas(b).run { drawColor(color); drawText(text, 80f, 460f, Paint().apply { this.color = Color.WHITE; textSize = 90f; isAntiAlias = true }) }; outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 85, it) } }
    private fun paper(name: String, vararg lines: String) = File(cache, "sample-$name").apply { val p = PdfDocument(); val page = p.startPage(PdfDocument.PageInfo.Builder(595, 842, 1).create()); lines.forEachIndexed { i, l -> page.canvas.drawText(l, 60f, 90f + i * 40, Paint().apply { textSize = 22f }) }; p.finishPage(page); outputStream().use(p::writeTo); p.close() }

    companion object {
        /** Every screen, in the order of its number. The splash leaves by itself. */
        val ROUTES: List<KClass<*>> = (ALL_ROUTE_CLASSES + ADDED_ROUTE_CLASSES).filter { it.simpleName!!.take(4) != "S001" }
        /** From this screen on something that costs money has to be there. */
        const val COSTS_FROM = "S091"
    }
}

package com.buildledger.core.data.repo

import androidx.room.withTransaction
import com.buildledger.core.common.Outcome
import com.buildledger.core.common.TimeSource
import com.buildledger.core.data.sync.once
import com.buildledger.core.database.BuildLedgerDatabase
import com.buildledger.core.database.dao.MaterialDao
import com.buildledger.core.database.entity.MaterialEntity
import com.buildledger.core.database.entity.PurchaseEntity
import com.buildledger.core.database.entity.PurchaseItemEntity
import com.buildledger.core.database.entity.StockMovementEntity
import com.buildledger.core.database.entity.SupplierEntity
import com.buildledger.core.database.entity.TileBatchEntity
import com.buildledger.core.database.entity.TileCatalogEntity
import com.buildledger.core.database.entity.TileRoomEntryEntity
import com.buildledger.core.finance.InventoryMath
import com.buildledger.core.model.AuditAction
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import com.buildledger.core.model.PurchaseStatus
import com.buildledger.core.model.StockMovementType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import java.math.BigDecimal
import javax.inject.Inject
import javax.inject.Singleton

/** Name of the material that carries a catalogue tile's purchases and stock ("Tiles — Kajaria 600×600"). The two are found by it, so they are only ever renamed together. */
fun tileMaterialName(name: String, lengthMm: Int, widthMm: Int): String = "Tiles — $name ${lengthMm}×$widthMm".trim()
private val TileCatalogEntity.materialName: String get() = tileMaterialName(name, lengthMm, widthMm)

/** Exact stock for one material, computed from movements in BigDecimal. */
data class StockLevel(val material: MaterialEntity, val stock: BigDecimal, val received: BigDecimal, val consumed: BigDecimal, val damaged: BigDecimal) {
    val isLow: Boolean get() = InventoryMath.isLow(stock, material.minimumStock)
    val wastagePercent: BigDecimal get() = InventoryMath.wastagePercent(damaged, received)
}

@Singleton
class MaterialRepository @Inject constructor(
    private val db: BuildLedgerDatabase,
    private val dao: MaterialDao,
    private val rec: Recorder,
    private val time: TimeSource,
) {
    fun observeSuppliers() = dao.observeSuppliers()
    fun observeSupplier(id: Long) = dao.observeSupplier(id)
    fun observeMaterials(projectId: Long) = dao.observeMaterials(projectId)
    /** Lines of a purchase, in the order they were entered. */
    internal suspend fun itemIds(purchase: Long): List<Long> = dao.items(purchase).map { it.id }.sorted()
    suspend fun materialByName(projectId: Long, name: String) = dao.materialByName(projectId, name)
    fun observeMaterial(id: Long) = dao.observeMaterial(id)
    fun observePurchases(projectId: Long) = dao.observePurchases(projectId)
    fun observeSupplierPurchases(id: Long) = dao.observeSupplierPurchases(id)
    fun observePurchase(id: Long) = dao.observePurchase(id)
    fun observeItems(purchaseId: Long) = dao.observeItems(purchaseId)
    fun observeProjectItems(projectId: Long) = dao.observeProjectItems(projectId)
    fun observeAllItems() = dao.observeAllItems()
    fun observeAllPurchases() = dao.observeAllPurchases()
    fun observeMaterialItems(materialId: Long) = dao.observeMaterialItems(materialId)
    fun observeMovements(materialId: Long) = dao.observeMovements(materialId)
    fun observeProjectMovements(projectId: Long) = dao.observeProjectMovements(projectId)
    fun observeAccountMovements(accountId: Long) = dao.observeAccountMovements(accountId)

    /** Stock levels for every material in the project (exact BigDecimal sums of the movement ledger). */
    fun observeStock(projectId: Long): Flow<List<StockLevel>> =
        combine(dao.observeMaterials(projectId), dao.observeProjectMovements(projectId)) { mats, moves ->
            val byMat = moves.groupBy { it.materialId }
            mats.map { m ->
                val list = byMat[m.id].orEmpty()
                fun sum(vararg t: StockMovementType) = list.filter { it.type in t }.fold(BigDecimal.ZERO) { a, s -> a + s.quantity }
                StockLevel(
                    material = m,
                    stock = InventoryMath.stock(list.map { if (it.type.sign > 0) it.quantity else it.quantity.negate() }),
                    received = sum(StockMovementType.IN_PURCHASE),
                    consumed = sum(StockMovementType.OUT_CONSUMPTION) - sum(StockMovementType.IN_RETURN_FROM_SITE),
                    damaged = sum(StockMovementType.OUT_DAMAGED),
                )
            }
        }

    suspend fun saveSupplier(s: SupplierEntity): Outcome<Long> {
        if (s.name.isBlank()) return Outcome.Invalid("name", "Enter the supplier name")
        if (s.phone.isNotBlank() && s.phone.filter(Char::isDigit).length !in 10..13) return Outcome.Invalid("phone", "Enter a 10-digit mobile number")
        if (s.gstin.isNotBlank() && !WorkforceRepository.GSTIN.matches(s.gstin.uppercase())) return Outcome.Invalid("gstin", "GSTIN must be 15 characters (e.g. 06ABCDE1234F1Z5)")
        if (dao.countSupplierName(s.name.trim(), s.id) > 0) return Outcome.Invalid("name", "A supplier with this name already exists")
        val now = time.nowMillis()
        return Outcome.Success(db.withTransaction {
            val id = if (s.id == 0L) dao.insertSupplier(s.copy(name = s.name.trim(), gstin = s.gstin.uppercase(), createdAt = now, updatedAt = now))
            else { dao.updateSupplier(s.copy(gstin = s.gstin.uppercase(), updatedAt = now)); s.id }
            rec.audit(null, Recorder.SUPPLIER, id, if (s.id == 0L) AuditAction.CREATE else AuditAction.UPDATE, "Supplier ${s.name.trim()}")
            rec.index(Recorder.SUPPLIER, id, null, s.name, s.materials, "${s.contactPerson} ${s.phone}")
            id
        })
    }

    suspend fun saveMaterial(m: MaterialEntity): Outcome<Long> {
        if (m.projectId <= 0) return Outcome.Invalid("name", "Create a project first")
        if (m.name.isBlank()) return Outcome.Invalid("name", "Enter the material name")
        if (m.unit.isBlank()) return Outcome.Invalid("unit", "Enter the unit (bags, cu ft, kg...)")
        if (m.minimumStock.signum() < 0) return Outcome.Invalid("minimum", "Minimum stock can't be negative")
        val now = time.nowMillis(); val name = m.name.trim(); val old = if (m.id == 0L) null else dao.material(m.id)
        // Another name. "cement" and "Cement" are the same one: everything that looks a material up by its name takes them for one.
        if (old != null && !old.name.equals(name, ignoreCase = true)) {
            if (dao.materialByName(m.projectId, name) != null) return Outcome.Invalid("name", "This material already exists in the project")
            if (dao.observeTiles().first().any { it.materialName.equals(old.name, ignoreCase = true) }) return Outcome.Invalid("name", "This name comes from your tile list. Change it there, with \"Edit tile\".")
        }
        return runCatching {
            db.withTransaction {
                val id = if (m.id == 0L) dao.insertMaterial(m.copy(name = name, createdAt = now, updatedAt = now)) else { dao.updateMaterial(m.copy(name = name, unit = m.unit.trim(), updatedAt = now)); m.id }
                val before = old?.let { o -> listOfNotNull(o.name.takeIf { it != name }, o.unit.takeIf { it != m.unit.trim() }, o.category.takeIf { it != m.category }).joinToString(" · ") }.orEmpty()
                rec.audit(m.projectId, Recorder.MATERIAL, id, if (m.id == 0L) AuditAction.CREATE else AuditAction.UPDATE, "Material $name", if (before.isEmpty()) "" else "Before: $before")
                rec.index(Recorder.MATERIAL, id, m.projectId, name, m.category, m.notes)
                id
            }
        }.fold({ Outcome.Success(it) }, { Outcome.Invalid("name", "This material already exists in the project") })
    }

    /** Archives (or restores) a material: hidden from day-to-day lists, while its purchases, stock and costs stay counted. */
    suspend fun setArchived(m: MaterialEntity, archived: Boolean): Outcome<Unit> {
        val now = time.nowMillis()
        db.withTransaction {
            dao.updateMaterial(m.copy(archivedAt = if (archived) now else null, updatedAt = now))
            rec.audit(m.projectId, Recorder.MATERIAL, m.id, AuditAction.UPDATE, "Material ${m.name} ${if (archived) "archived" else "restored"}")
        }
        return Outcome.Success(Unit)
    }

    /** Deleting is allowed only for materials never purchased (screen 194); otherwise history would be lost. */
    suspend fun deleteMaterial(m: MaterialEntity): Outcome<Unit> {
        if (dao.purchaseItemCount(m.id) > 0) return Outcome.Invalid("material", "${m.name} has purchase records and can't be deleted. Its history must stay in the ledger.")
        db.withTransaction { dao.deleteMaterial(m); rec.unindex(Recorder.MATERIAL, m.id); rec.audit(m.projectId, Recorder.MATERIAL, m.id, AuditAction.DELETE, "Material ${m.name} deleted") }
        return Outcome.Success(Unit)
    }

    /** What the operation with this number recorded, if it was carried out. */
    suspend fun recorded(operationId: String): Long? = db.syncDao().operation(operationId)?.resultId

    /**
     * Records a supplier bill / purchase order. Delivered quantities enter stock as IN_PURCHASE movements,
     * damaged-on-delivery quantities as OUT_DAMAGED. The bill counts as cost once (purchase), never again on consumption.
     */
    suspend fun savePurchase(p: PurchaseEntity, items: List<PurchaseItemEntity>, operationId: String? = null, /** The work it was bought for: what arrived whole is used there at once, in the same step. Lines that have one already keep it. */ usedOn: Long? = null): Outcome<Long> =
        db.once(operationId.takeIf { p.id == 0L }, "purchase", time) { val had = uses(p.id); recordPurchase(p, items, items.map { usedOn ?: had[it.id] }) }

    /** Which work used each line of a bill at once. Lines that went into the store are missing. */
    private suspend fun uses(purchaseId: Long): Map<Long?, Long?> = dao.movementsOfPurchase(purchaseId).filter { it.type == StockMovementType.OUT_CONSUMPTION }.associate { it.purchaseItemId to it.workAccountId }

    /** Another material from the same paper bill: same supplier, day and number. */
    suspend fun addToPurchase(id: Long, item: PurchaseItemEntity, usedOn: Long?, operationId: String): Outcome<Long> = db.once(operationId, "purchase", time) {
        val p = dao.purchase(id); val lines = dao.items(id); val had = uses(id)
        if (p == null || p.isPurchaseOrder || p.status == PurchaseStatus.CANCELLED) Outcome.Invalid("bill", "Nothing can be added to this purchase any more") else recordPurchase(p, lines + item.copy(id = 0, purchaseId = id), lines.map { had[it.id] } + usedOn)
    }

    /**
     * Corrects a recorded bill or order: quantities, prices, supplier, day, number, and for every line the work it was bought for ([usedOn], null = into the store). Its stock entries
     * follow, so nothing counts twice; what it was before is kept in the history.
     */
    suspend fun correctPurchase(p: PurchaseEntity, items: List<PurchaseItemEntity>, usedOn: List<Long?>): Outcome<Long> =
        if (dao.purchase(p.id)?.status.let { it == null || it == PurchaseStatus.CANCELLED }) Outcome.Invalid("bill", "This purchase can't be corrected any more") else recordPurchase(p, items, usedOn)

    /** Takes back a bill or an order recorded by mistake. It stays in the list as cancelled, but is no cost, no debt and no stock any more. Its number is free again for the right bill. */
    suspend fun takeBackPurchase(id: Long): Outcome<Long> {
        val p = dao.purchase(id) ?: return Outcome.Invalid("bill", "This purchase isn't there any more"); if (p.status == PurchaseStatus.CANCELLED) return Outcome.Success(id)
        dao.expenseOfPurchase(id)?.let { return Outcome.Invalid("expense", "The expense “$it” belongs to this purchase. Open that expense and choose “Not linked” first.") }
        return recordPurchase(p.copy(status = PurchaseStatus.CANCELLED, billNumber = null, notes = listOfNotNull(p.billNumber, p.notes.ifBlank { null }).joinToString(" · ")), dao.items(id), emptyList())
    }

    /** How much of a material counts as used by a work (null: used on site without naming one). */
    private suspend fun used(materialId: Long, accountId: Long?): BigDecimal = dao.movements(materialId).filter { it.workAccountId == accountId }.fold(BigDecimal.ZERO) { a, m ->
        when (m.type) { StockMovementType.OUT_CONSUMPTION -> a + m.quantity; StockMovementType.IN_RETURN_FROM_SITE -> a - m.quantity; else -> a } }
    private suspend fun stock(materialId: Long): BigDecimal = InventoryMath.stock(dao.movements(materialId).map { if (it.type.sign > 0) it.quantity else it.quantity.negate() })

    /** What was left over, or was recorded as used by mistake, goes back into the store and no longer counts for the work. The first entry stays in the history. */
    suspend fun putBack(projectId: Long, materialId: Long, accountId: Long?, quantity: BigDecimal, epochDay: Long, operationId: String? = null): Outcome<Long> = db.once(operationId, "stock", time) {
        val used = used(materialId, accountId)
        if (quantity > used) Outcome.Invalid("quantity", "Only ${IndianFormat.quantity(used.max(BigDecimal.ZERO))} ${dao.material(materialId)?.unit.orEmpty()} are recorded as used here")
        else writeMovement(StockMovementEntity(materialId = materialId, type = StockMovementType.IN_RETURN_FROM_SITE, quantity = quantity, epochDay = epochDay, workAccountId = accountId, createdAt = 0), projectId)
    }

    /** Ends a change that would leave impossible figures; nothing of it stays. */
    private class Refused(val why: Outcome.Invalid) : RuntimeException()
    /** What a bill says, for the history. */
    private suspend fun words(p: PurchaseEntity, items: List<PurchaseItemEntity>) = (items.map { i -> val m = dao.material(i.materialId); "${IndianFormat.quantity(i.quantity)} ${m?.unit.orEmpty()} ${m?.name.orEmpty()} at ${IndianFormat.rupees(Money(i.ratePaise))}" } +
        listOfNotNull(p.billNumber, dao.supplier(p.supplierId)?.name, IndianFormat.date(p.epochDay))).joinToString(", ")

    private suspend fun recordPurchase(p: PurchaseEntity, items: List<PurchaseItemEntity>, usedOn: List<Long?>): Outcome<Long> {
        val e = buildMap {
            if (items.isEmpty()) put("items", "Add at least one material line")
            items.forEach { i ->
                if (i.quantity.signum() <= 0) put("items", "Quantities must be greater than 0")
                if (i.ratePaise < 0) put("items", "Rates can't be negative")
                if (i.receivedQuantity > i.quantity) put("items", "Received quantity can't exceed the billed quantity")
                if (i.damagedQuantity > i.receivedQuantity) put("items", "Damaged quantity can't exceed the received quantity")
            }
            if (p.transportPaise < 0) put("transport", "Transport can't be negative")
            if (p.epochDay > time.today().toEpochDay()) put("date", "Bill date can't be in the future")
        }
        if (e.isNotEmpty()) return Outcome.Invalid(e)
        val now = time.nowMillis(); val counts = !p.isPurchaseOrder && p.status != PurchaseStatus.CANCELLED && p.status != PurchaseStatus.ORDERED
        return runCatching {
            db.withTransaction {
                val old = if (p.id == 0L) null else dao.purchase(p.id); val oldItems = if (p.id == 0L) emptyList() else dao.items(p.id); val before = old?.let { words(it, oldItems) }.orEmpty()
                val works = if (p.id == 0L) emptyList() else (uses(p.id).values + usedOn).filterNotNull().distinct()
                val touched = if (p.id == 0L) emptyList() else (oldItems + items).map { it.materialId }.distinct(); val stockBefore = touched.associateWith { stock(it) }; val usedBefore = touched.flatMap { m -> works.map { m to it } }.associateWith { (m, w) -> used(m, w) }
                val id = if (p.id == 0L) dao.insertPurchase(p.copy(createdAt = now, updatedAt = now)) else { dao.updatePurchase(p.copy(updatedAt = now)); p.id }
                // A correction changes the lines and stock entries that are there. If it replaced them, two phones correcting the same bill would leave both versions, counted twice.
                val ids = if (p.id == 0L) dao.insertItems(items.map { it.copy(id = 0, purchaseId = id) }) else {
                    val kept = items.map { it.id }.toSet(); oldItems.filter { it.id !in kept }.forEach { dao.deleteItemMovements(it.id); dao.deleteItem(it.id) }
                    items.map { i -> val was = oldItems.firstOrNull { it.id == i.id }; val now = i.copy(purchaseId = id); if (was == null) dao.insertItems(listOf(now.copy(id = 0))).single() else { if (now != was) dao.updateItem(now); was.id } } }
                val there = dao.movementsOfPurchase(id).groupBy { it.purchaseItemId to it.type }
                items.forEachIndexed { n, i -> val itemId = ids[n]; val work = usedOn.getOrNull(n)
                    suspend fun entry(type: StockMovementType, quantity: BigDecimal, on: Long?, note: String) {
                        val old = there[itemId to type].orEmpty(); val m = old.firstOrNull(); if (!counts || quantity.signum() <= 0) { old.forEach { dao.deleteMovement(it.id) }; return }
                        if (m == null) dao.insertMovement(StockMovementEntity(materialId = i.materialId, type = type, quantity = quantity, epochDay = p.epochDay, purchaseItemId = itemId, workAccountId = on, notes = note, createdAt = now))
                        else m.copy(materialId = i.materialId, quantity = quantity, epochDay = p.epochDay, workAccountId = on, notes = note).let { if (it != m) dao.updateMovement(it) }
                    }
                    entry(StockMovementType.IN_PURCHASE, i.receivedQuantity, null, p.billNumber?.let { "Bill $it" }.orEmpty()); entry(StockMovementType.OUT_DAMAGED, i.damagedQuantity, null, "Damaged on delivery")
                    // Belongs to the line: whoever corrects or takes back the bill changes this use with it.
                    entry(StockMovementType.OUT_CONSUMPTION, if (work == null) BigDecimal.ZERO else i.receivedQuantity - i.damagedQuantity, work, "Bought for this work")
                }
                // Nobody can have used more than there was. What was wrong before this correction may stay, but not get worse.
                for (m in touched) { val left = stock(m); val name = dao.material(m)?.let { "${it.unit} ${it.name}" }.orEmpty()
                    if (left.signum() < 0 && left < stockBefore.getValue(m)) throw Refused(Outcome.Invalid("quantity", "${IndianFormat.quantity(left.negate())} $name more would be used than bought. Put them back into the store first."))
                    for (w in works) used(m, w).let { u -> if (u.signum() < 0 && u < usedBefore.getValue(m to w)) throw Refused(Outcome.Invalid("quantity", "${IndianFormat.quantity(u.negate())} $name more went back into the store from this work than it would have used.")) } }
                val total = items.fold(Money(p.transportPaise)) { a, i -> a + Money(i.ratePaise).times(i.quantity) }
                val off = p.status == PurchaseStatus.CANCELLED; val name = "${if (p.isPurchaseOrder) "Purchase order" else "Purchase"} ${(if (off) old?.billNumber else p.billNumber) ?: ""}".trim()
                rec.audit(p.projectId, Recorder.PURCHASE, id, if (p.id == 0L) AuditAction.CREATE else if (off) AuditAction.DELETE else AuditAction.UPDATE, "$name ${if (off) "taken back: " else ""}${IndianFormat.rupees(total)}",
                    if (p.id == 0L) "" else if (off) "It was: $before" else "Before: $before. Now: ${words(p, items)}")
                rec.index(Recorder.PURCHASE, id, p.projectId, "Bill ${p.billNumber ?: "—"}", IndianFormat.rupees(total), p.notes)
                id
            }
        }.fold({ Outcome.Success(it) }, { (it as? Refused)?.why ?: Outcome.Invalid("bill", "This supplier already has a bill with number ${p.billNumber}" + if (p.id == 0L && !p.isPurchaseOrder) ". Open that purchase and add the material there." else "") })
    }

    /** Marks a purchase order delivered (screen 189): it becomes a purchase and stock is received. */
    suspend fun receiveOrder(p: PurchaseEntity, items: List<PurchaseItemEntity>, challan: String): Outcome<Long> =
        savePurchase(p.copy(isPurchaseOrder = false, status = if (items.all { it.receivedQuantity == it.quantity }) PurchaseStatus.DELIVERED else PurchaseStatus.PARTIALLY_DELIVERED,
            challanNumber = challan, challanVerified = true, epochDay = time.today().toEpochDay()), items)

    /** Site consumption, returns, damage and adjustments. Outgoing movements may not exceed current stock. */
    suspend fun recordMovement(m: StockMovementEntity, projectId: Long, operationId: String? = null): Outcome<Long> =
        db.once(operationId.takeIf { m.id == 0L }, "stock", time) { writeMovement(m, projectId) }

    private suspend fun writeMovement(m: StockMovementEntity, projectId: Long): Outcome<Long> {
        if (m.quantity.signum() <= 0) return Outcome.Invalid("quantity", "Enter a quantity greater than 0")
        if (m.epochDay > time.today().toEpochDay()) return Outcome.Invalid("date", "Date can't be in the future")
        val current = InventoryMath.stock(dao.movements(m.materialId).map { if (it.type.sign > 0) it.quantity else it.quantity.negate() })
        if (m.type.sign < 0 && m.quantity > current) return Outcome.Invalid("quantity", "Only ${IndianFormat.quantity(current)} in stock")
        val material = dao.material(m.materialId)
        return Outcome.Success(db.withTransaction {
            val id = dao.insertMovement(m.copy(createdAt = time.nowMillis()))
            rec.audit(projectId, Recorder.MATERIAL, m.materialId, AuditAction.UPDATE, "${m.type.label}: ${IndianFormat.quantity(m.quantity)} ${material?.unit ?: ""} ${material?.name ?: ""}".trim())
            id
        })
    }

    // Tiles
    fun observeTiles() = dao.observeTiles()
    fun observeBatches(projectId: Long) = dao.observeBatches(projectId)
    fun observeTileEntries(projectId: Long) = dao.observeTileEntries(projectId)
    suspend fun tileEntry(id: Long) = dao.tileEntry(id)
    suspend fun saveTile(t: TileCatalogEntity): Outcome<Long> {
        if (t.name.isBlank()) return Outcome.Invalid("name", "Enter the tile name")
        if (t.lengthMm <= 0 || t.widthMm <= 0) return Outcome.Invalid("size", "Enter the tile size in mm")
        if (t.piecesPerBox <= 0) return Outcome.Invalid("pieces", "Enter pieces per box")
        return runCatching { if (t.id == 0L) dao.insertTile(t.copy(createdAt = time.nowMillis())) else db.withTransaction { renameMaterials(dao.tile(t.id), t); dao.updateTile(t); t.id } }
            .fold({ Outcome.Success(it) }, { Outcome.Invalid("name", "This tile and size are already in the catalogue") })
    }
    /** A tile gets another name or size: the material with its purchases and stock follows, in every project. Otherwise what was bought would no longer be found from the tile. */
    private suspend fun renameMaterials(old: TileCatalogEntity?, new: TileCatalogEntity) {
        if (old == null || old.materialName == new.materialName) return
        dao.materialsNamed(old.materialName).forEach { m -> val taken = dao.materialByName(m.projectId, new.materialName); if (taken != null && taken.id != m.id) return@forEach
            dao.updateMaterial(m.copy(name = new.materialName, updatedAt = time.nowMillis())); rec.audit(m.projectId, Recorder.MATERIAL, m.id, AuditAction.UPDATE, "Material ${new.materialName}", "Before: ${m.name}"); rec.index(Recorder.MATERIAL, m.id, m.projectId, new.materialName, m.category, m.notes) }
    }
    suspend fun saveBatch(b: TileBatchEntity): Outcome<Long> {
        if (b.batchNumber.isBlank()) return Outcome.Invalid("batch", "Enter the batch number printed on the box")
        if (b.boxesReceived <= 0) return Outcome.Invalid("boxes", "Enter boxes received")
        if (b.boxesBroken < 0) return Outcome.Invalid("broken", "Broken boxes must be 0 or more")
        if (b.piecesBroken < 0) return Outcome.Invalid("brokenPieces", "Broken pieces must be 0 or more")
        if (b.boxesBroken > b.boxesReceived) return Outcome.Invalid("broken", "Broken boxes can't exceed boxes received")
        return runCatching { if (b.id == 0L) dao.insertBatch(b) else { dao.updateBatch(b); b.id } }
            .fold({ Outcome.Success(it) }, { Outcome.Invalid("batch", "This batch and shade are already recorded") })
    }
    suspend fun saveTileEntry(e: TileRoomEntryEntity): Outcome<Long> {
        if (e.roomName.isBlank()) return Outcome.Invalid("room", "Choose or name the room")
        if (e.areaSqFt.signum() <= 0) return Outcome.Invalid("area", "Area must be greater than 0")
        if (e.wastagePercent.signum() < 0 || e.wastagePercent > BigDecimal(30)) return Outcome.Invalid("wastage", "Wastage must be between 0% and 30%")
        val id = if (e.id == 0L) dao.insertTileEntry(e.copy(createdAt = time.nowMillis())) else { dao.updateTileEntry(e); e.id }
        rec.index(Recorder.TILE, id, e.projectId, "${e.roomName} — ${e.surface.label} tiles", "${e.boxes} boxes")
        return Outcome.Success(id)
    }
    suspend fun deleteTileEntry(e: TileRoomEntryEntity) { dao.deleteTileEntry(e); rec.unindex(Recorder.TILE, e.id) }
}

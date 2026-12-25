package com.buildledger.core.data.repo

import androidx.room.withTransaction
import com.buildledger.core.calculations.Formula
import com.buildledger.core.common.Outcome
import com.buildledger.core.common.TimeSource
import com.buildledger.core.data.sync.Identity
import com.buildledger.core.data.sync.once
import com.buildledger.core.database.BuildLedgerDatabase
import com.buildledger.core.database.dao.QuoteDao
import com.buildledger.core.database.dao.RoomPlace
import com.buildledger.core.database.entity.EstimateItemEntity
import com.buildledger.core.database.entity.FormulaEntity
import com.buildledger.core.database.entity.HandoverEntity
import com.buildledger.core.database.entity.IncidentEntity
import com.buildledger.core.database.entity.InspectionEntity
import com.buildledger.core.database.entity.InspectionPointEntity
import com.buildledger.core.database.entity.MaintenanceLogEntity
import com.buildledger.core.database.entity.MaintenanceTaskEntity
import com.buildledger.core.database.entity.MaterialEntity
import com.buildledger.core.database.entity.PurchaseEntity
import com.buildledger.core.database.entity.PurchaseItemEntity
import com.buildledger.core.database.entity.QuotationEntity
import com.buildledger.core.database.entity.QuotationItemEntity
import com.buildledger.core.database.entity.RoomItemEntity
import com.buildledger.core.database.entity.RoomOpeningEntity
import com.buildledger.core.database.entity.SiteIssueEntity
import com.buildledger.core.database.entity.WarrantyEntity
import com.buildledger.core.database.entity.WorkAccountEntity
import com.buildledger.core.finance.plan.Comparison
import com.buildledger.core.finance.plan.Opening
import com.buildledger.core.finance.plan.QuantityCheck
import com.buildledger.core.finance.plan.Quote
import com.buildledger.core.finance.plan.QuoteLine
import com.buildledger.core.finance.plan.RoomEstimator
import com.buildledger.core.finance.plan.RoomShape
import com.buildledger.core.model.AuditAction
import com.buildledger.core.model.EstimateType
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.InspectionResult
import com.buildledger.core.model.IssueStatus
import com.buildledger.core.model.Money
import com.buildledger.core.model.OwnerType
import com.buildledger.core.model.PricingMethod
import com.buildledger.core.model.PurchaseStatus
import com.buildledger.core.model.QuotationStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

data class QuotationDetail(val q: QuotationEntity, val items: List<QuotationItemEntity>) {
    val quote: Quote get() = Quote(q.id, q.partyName, items.map { QuoteLine(it.description, it.quantity, it.unit, Money(it.ratePaise)) }, Money(q.discountPaise), Money(q.transportPaise), q.taxBp)
}
data class EstimateDetail(val item: EstimateItemEntity, val check: QuantityCheck) { val amount: Money get() = Money(item.ratePaise).times(item.quantity) }
data class RoomDetail(val place: RoomPlace, val openings: List<RoomOpeningEntity>, val items: List<RoomItemEntity>, val estimate: List<EstimateDetail>) {
    val room get() = place.room
    /** Null until length, width and height are known. */
    val shape: RoomShape? get() { val l = room.lengthFt ?: return null; val w = room.widthFt ?: return null; val h = room.heightFt ?: return null; return RoomShape(l, w, h, openings.map { Opening(it.isDoor, it.widthFt, it.heightFt, it.count) }) }
    val planned: Money get() = estimate.fold(Money.ZERO) { a, e -> a + e.amount } + items.fold(Money.ZERO) { a, i -> a + Money(i.estimatePaise) }
}
data class InspectionDetail(val inspection: InspectionEntity, val points: List<InspectionPointEntity>) { val failed get() = points.count { it.result == InspectionResult.FAILED }; val open get() = points.count { it.result == InspectionResult.OPEN } }

/** What is still in the way of handing a work account over. */
data class HandoverCheck(val account: WorkAccountEntity, val due: Money, val overpaid: Money, val openIssues: Int, val handover: HandoverEntity?) { val ready get() = !due.isPositive && !overpaid.isPositive && openIssues == 0 }

data class HouseSnapshot(
    val finance: ProjectFinance, val quotations: List<QuotationDetail>, val estimate: List<EstimateDetail>, val rooms: List<RoomDetail>, val inspections: List<InspectionDetail>, val issues: List<SiteIssueEntity>, val incidents: List<IncidentEntity>,
    val warranties: List<WarrantyEntity>, val tasks: List<MaintenanceTaskEntity>, val log: List<MaintenanceLogEntity>, val handovers: List<HandoverCheck>,
) {
    val projectId get() = finance.ledger.project?.id ?: 0
    val estimated: Money get() = estimate.fold(Money.ZERO) { a, e -> a + e.amount }
    /** Offers for the same thing, side by side. */
    fun comparison(subject: String) = Comparison.of(quotations.filter { it.q.subject.equals(subject, true) }.map { it.quote })
}

/** Quotations, estimate, rooms, quality, warranty and handover. Plans and papers: only accepting a quotation creates something with a cost, and only once. */
@Singleton
class HouseRepository @Inject constructor(private val db: BuildLedgerDatabase, private val dao: QuoteDao, private val finance: FinanceRepository, private val projects: ProjectRepository, private val materials: MaterialRepository, private val site: SiteRepository, private val rec: Recorder, private val time: TimeSource) {
    private val now get() = time.nowMillis(); private val today get() = time.today().toEpochDay()

    fun observe(p: Long): Flow<HouseSnapshot> {
        val quotes = combine(dao.observeQuotations(p), dao.observeQuotationItems(p)) { q, i -> val by = i.groupBy { it.quotationId }; q.map { QuotationDetail(it, by[it.id].orEmpty()) } }
        val rooms = combine(dao.observeRooms(p), dao.observeOpenings(p), dao.observeRoomItems(p), dao.observeEstimate(p)) { a, b, c, d -> Rooms(a, b.groupBy { it.roomId }, c.groupBy { it.roomId }, d) }
        val quality = combine(dao.observeInspections(p), dao.observePoints(p), site.observeIssues(p), dao.observeIncidents(p)) { a, b, c, d -> val by = b.groupBy { it.inspectionId }; Quality(a.map { InspectionDetail(it, by[it.id].orEmpty()) }, c, d) }
        val after = combine(dao.observeWarranties(p), dao.observeTasks(p), dao.observeMaintenanceLog(p), dao.observeHandovers(p)) { a, b, c, d -> After(a, b, c, d) }
        return combine(finance.observeFinance(p), quotes, rooms, quality, after) { f, q, r, x, a ->
            val estimate = r.estimate.map { EstimateDetail(it, QuantityCheck(it.quantity, actual(it, f))) }; val byRoom = estimate.groupBy { it.item.roomId }
            HouseSnapshot(f, q, estimate, r.rooms.map { RoomDetail(it, r.openings[it.room.id].orEmpty(), r.items[it.room.id].orEmpty(), byRoom[it.room.id].orEmpty()) }, x.inspections, x.issues, x.incidents, a.warranties, a.tasks, a.log,
                f.workAccounts.map { (acc, s) -> HandoverCheck(acc, s.outstanding, s.overpayment, x.issues.count { it.workAccountId == acc.id && it.status != IssueStatus.RESOLVED }, a.handovers.firstOrNull { it.workAccountId == acc.id }) })
        }
    }
    private class Rooms(val rooms: List<RoomPlace>, val openings: Map<Long, List<RoomOpeningEntity>>, val items: Map<Long, List<RoomItemEntity>>, val estimate: List<EstimateItemEntity>)
    private class Quality(val inspections: List<InspectionDetail>, val issues: List<SiteIssueEntity>, val incidents: List<IncidentEntity>)
    private class After(val warranties: List<WarrantyEntity>, val tasks: List<MaintenanceTaskEntity>, val log: List<MaintenanceLogEntity>, val handovers: List<HandoverEntity>)

    /** The recorded quantity: received material, or what was measured and verified for the work account. Null when neither is linked. */
    private fun actual(e: EstimateItemEntity, f: ProjectFinance): BigDecimal? {
        val l = f.ledger
        if (e.materialId != null) { val counted = l.purchases.filter(FinanceRepository::countsAsCost).mapTo(HashSet()) { it.id }; return l.purchaseItems.filter { it.materialId == e.materialId && it.purchaseId in counted }.fold(BigDecimal.ZERO) { a, i -> a + i.receivedQuantity } }
        if (e.workAccountId != null) { val m = l.measurements.filter { it.workAccountId == e.workAccountId && it.verified }.mapTo(HashSet()) { it.id }; return com.buildledger.core.finance.MeasurementMath.total(l.sections.filter { it.measurementId in m }.map(FinanceRepository::section)) }
        return null
    }
    private suspend fun note(p: Long, text: String, a: AuditAction = AuditAction.UPDATE) = rec.audit(p, Recorder.PROJECT, p, a, text)

    // ---- Quotations

    suspend fun saveQuotation(q: QuotationEntity, items: List<QuotationItemEntity>): Outcome<Long> {
        val e = buildMap {
            if (q.subject.isBlank()) put("subject", "Say what it is for"); if (q.partyName.isBlank()) put("party", "Enter who made the offer"); if (items.isEmpty()) put("items", "Add at least one item")
            if (items.any { it.description.isBlank() || it.unit.isBlank() || it.quantity.signum() <= 0 || it.ratePaise <= 0 }) put("items", "Each item needs a name, a unit, a quantity and a rate")
            if (items.map { Comparison.key(QuoteLine(it.description, it.quantity, it.unit, Money.ZERO)) }.let { it.size != it.toSet().size }) put("items", "The same item is there twice"); if (q.discountPaise < 0 || q.transportPaise < 0 || q.taxBp !in 0..10_000) put("extras", "Discount, transport and tax can't be negative")
            if (q.epochDay > today) put("date", "The day can't be in the future"); if (q.validUntilEpochDay != null && q.validUntilEpochDay!! < q.epochDay) put("valid", "It would end before it was made"); if (isEmpty() && Money(q.discountPaise) > QuotationDetail(q, items).quote.items) put("extras", "The discount is more than the items")
        }
        if (e.isNotEmpty()) return Outcome.Invalid(e); if (q.status == QuotationStatus.ACCEPTED) return Outcome.Invalid("items", "An accepted quotation can't be changed")
        return Outcome.Success(db.withTransaction {
            val clean = q.copy(subject = q.subject.trim(), partyName = q.partyName.trim(), updatedAt = now); val id = if (q.id == 0L) dao.insertQuotation(clean.copy(createdAt = now)) else { dao.updateQuotation(clean); q.id }
            dao.clearItems(id); items.forEachIndexed { i, x -> dao.insertItem(x.copy(id = 0, quotationId = id, description = x.description.trim(), unit = x.unit.trim(), sortOrder = i)) }
            note(q.projectId, "Quotation of ${clean.partyName} for ${clean.subject}: ${QuotationDetail(clean, items).quote.total}", if (q.id == 0L) AuditAction.CREATE else AuditAction.UPDATE); id
        })
    }
    suspend fun decline(id: Long, declined: Boolean) = db.withTransaction { dao.quotation(id)?.takeIf { it.status != QuotationStatus.ACCEPTED }?.let { dao.updateQuotation(it.copy(status = if (declined) QuotationStatus.REJECTED else QuotationStatus.OPEN, updatedAt = now)); note(it.projectId, "Quotation of ${it.partyName} ${if (declined) "declined" else "open again"}") } }
    suspend fun deleteQuotation(id: Long) = db.withTransaction { dao.quotation(id)?.let { dao.deleteQuotation(it); note(it.projectId, "Quotation of ${it.partyName} for ${it.subject} deleted", AuditAction.DELETE) } }

    private class Stop(val outcome: Outcome<Long>) : Exception()
    private fun Outcome<Long>.orStop(): Long = if (this is Outcome.Success) value else throw Stop(this)

    /** A contractor's offer becomes a work account with a fixed price. Accepting twice, or a second tap, gives the same account. */
    suspend fun acceptAsWork(id: Long, categoryId: Long): Outcome<Long> = accept(id, OwnerType.WORK_ACCOUNT) { d ->
        projects.saveAccount(WorkAccountEntity(projectId = d.q.projectId, categoryId = categoryId, code = projects.nextAccountCode(d.q.projectId), name = d.q.subject, pricing = PricingMethod.FIXED, contractAmountPaise = d.quote.total.paise, contractorId = d.q.contractorId,
            notes = "From the quotation of ${d.q.partyName}, ${IndianFormat.date(d.q.epochDay)}", createdAt = 0, updatedAt = 0)).orStop()
    }

    /** A supplier's offer becomes an order. It costs nothing until it is delivered. Its total is exactly the offer's. */
    suspend fun acceptAsOrder(id: Long, supplierId: Long): Outcome<Long> = accept(id, OwnerType.PURCHASE) { d ->
        val total = d.quote.total; var rates = d.items.map { it.ratePaise }
        fun sum() = d.items.zip(rates).fold(Money.ZERO) { a, (i, r) -> a + Money(r).times(i.quantity) }
        // Discount and tax have no place of their own in a purchase. What the rates don't cover is kept as "transport and other"; with a net discount the rates go down first.
        if (sum() > total) { val f = BigDecimal(total.paise).divide(BigDecimal(sum().paise), 12, RoundingMode.DOWN); rates = rates.map { BigDecimal(it).multiply(f).setScale(0, RoundingMode.DOWN).toLong() } }
        val items = d.items.zip(rates).map { (i, r) ->
            val m = materials.materialByName(d.q.projectId, i.description)?.id ?: materials.saveMaterial(MaterialEntity(projectId = d.q.projectId, name = i.description, category = "Other", unit = i.unit, defaultRatePaise = r, createdAt = 0, updatedAt = 0)).orStop()
            PurchaseItemEntity(purchaseId = 0, materialId = m, quantity = i.quantity, ratePaise = r, receivedQuantity = BigDecimal.ZERO) }
        materials.savePurchase(PurchaseEntity(projectId = d.q.projectId, supplierId = supplierId, billNumber = "Q-${Identity.of(db, "quotations", id).take(6)}", isPurchaseOrder = true, status = PurchaseStatus.ORDERED, epochDay = today, transportPaise = (total - sum()).paise,
            notes = "From the quotation for ${d.q.subject}. Transport includes tax and discount.", createdAt = 0, updatedAt = 0), items).orStop()
    }

    private suspend fun accept(id: Long, type: OwnerType, create: suspend (QuotationDetail) -> Long): Outcome<Long> = try {
        db.once("quotation-$id-accepted", "accept-quotation", time) {
            val q = dao.quotation(id) ?: return@once Outcome.Failure("The quotation is gone")
            if (q.status == QuotationStatus.ACCEPTED) return@once q.resultId?.let { Outcome.Success(it) } ?: Outcome.Invalid("quotation", "This quotation is accepted already")
            // The same on every phone: if another one accepts this offer too before they have synced, both mean this one account or order.
            val table = if (type == OwnerType.PURCHASE) "purchases" else "work_accounts"; val uuid = Identity.derived("accepted", Identity.of(db, "quotations", id)); val there = Identity.find(db, table, uuid)
            val made = there ?: create(QuotationDetail(q, dao.items(id))).also { row -> Identity.give(db, table, row, uuid); if (type == OwnerType.PURCHASE) materials.itemIds(row).forEachIndexed { n, i -> Identity.give(db, "purchase_items", i, Identity.derived(uuid, "item", "$n")) } }
            dao.updateQuotation(q.copy(status = QuotationStatus.ACCEPTED, resultType = type, resultId = made, updatedAt = now)); note(q.projectId, "Quotation of ${q.partyName} for ${q.subject} accepted"); Outcome.Success(made)
        }
    } catch (s: Stop) { s.outcome }

    // ---- Estimate and rooms

    suspend fun saveEstimate(e: EstimateItemEntity): Outcome<Long> {
        val x = buildMap { if (e.description.isBlank()) put("description", "Describe the item"); if (e.quantity.signum() <= 0) put("quantity", "Enter the quantity"); if (e.unit.isBlank()) put("unit", "Enter the unit"); if (e.ratePaise < 0) put("rate", "The rate can't be negative") }
        if (x.isNotEmpty()) return Outcome.Invalid(x); val c = e.copy(description = e.description.trim(), unit = e.unit.trim(), updatedAt = now)
        return Outcome.Success(if (e.id == 0L) dao.insertEstimate(c.copy(createdAt = now)) else { dao.updateEstimate(c); e.id })
    }
    suspend fun deleteEstimate(e: EstimateItemEntity) = dao.deleteEstimate(e)
    /** Adds the usual finishes of a room to the estimate, without rates. What is there already isn't added again. */
    suspend fun estimateRoom(projectId: Long, r: RoomDetail): Int = db.withTransaction {
        val shape = r.shape ?: return@withTransaction 0; val have = r.estimate.mapTo(HashSet()) { it.item.description.lowercase() }
        RoomEstimator.lines(shape).filter { it.description.lowercase() !in have }.onEachIndexed { i, l -> dao.insertEstimate(EstimateItemEntity(projectId = projectId, roomId = r.room.id, kind = EstimateType.valueOf(l.kind.name), description = l.description, quantity = l.quantity, unit = l.unit, sortOrder = i, createdAt = now, updatedAt = now)) }.size
    }
    suspend fun addOpening(o: RoomOpeningEntity): Outcome<Unit> { if (o.widthFt.signum() <= 0 || o.heightFt.signum() <= 0 || o.count !in 1..99) return Outcome.Invalid("size", "Enter width, height and how many"); dao.insertOpening(o.copy(createdAt = now)); return Outcome.Success(Unit) }
    suspend fun deleteOpening(o: RoomOpeningEntity) = dao.deleteOpening(o)
    suspend fun saveRoomItem(i: RoomItemEntity): Outcome<Unit> { if (i.name.isBlank()) return Outcome.Invalid("name", "Name it"); if (i.count !in 1..999 || i.estimatePaise < 0) return Outcome.Invalid("count", "Check number and amount"); if (i.id == 0L) dao.insertRoomItem(i.copy(name = i.name.trim(), createdAt = now)) else dao.updateRoomItem(i); return Outcome.Success(Unit) }
    suspend fun deleteRoomItem(i: RoomItemEntity) = dao.deleteRoomItem(i)

    // ---- Quality

    suspend fun startInspection(i: InspectionEntity, points: List<String>): Outcome<Long> {
        if (i.title.isBlank()) return Outcome.Invalid("title", "Name the inspection"); if (i.epochDay > today) return Outcome.Invalid("date", "The day can't be in the future")
        return Outcome.Success(db.withTransaction { val id = dao.insertInspection(i.copy(title = i.title.trim(), createdAt = now, updatedAt = now)); points.map(String::trim).filter(String::isNotEmpty).distinct().forEachIndexed { n, t -> dao.insertPoint(InspectionPointEntity(inspectionId = id, text = t, sortOrder = n)) }; note(i.projectId, "Inspection ${i.title.trim()} begun", AuditAction.CREATE); id })
    }
    suspend fun addPoint(inspection: InspectionDetail, text: String) { if (text.isNotBlank()) dao.insertPoint(InspectionPointEntity(inspectionId = inspection.inspection.id, text = text.trim(), sortOrder = inspection.points.size)) }
    suspend fun setPoint(p: InspectionPointEntity, r: InspectionResult, remark: String = p.remark) = dao.updatePoint(p.copy(result = r, remark = remark.trim()))
    /** Closes an inspection. It can pass only when every point was looked at and none is bad. Each bad point becomes a snag, once. */
    suspend fun finishInspection(d: InspectionDetail, approvedBy: String, notes: String): Outcome<Int> {
        if (d.points.isEmpty()) return Outcome.Invalid("points", "Add what is to be checked"); if (d.open > 0) return Outcome.Invalid("points", "${d.open} point(s) haven't been checked yet")
        return Outcome.Success(db.withTransaction {
            dao.updateInspection(d.inspection.copy(result = if (d.failed == 0) InspectionResult.PASSED else InspectionResult.FAILED, approvedBy = approvedBy.trim(), notes = notes.trim(), updatedAt = now))
            val known = site.observeIssues(d.inspection.projectId).first().mapTo(HashSet()) { it.title }; val bad = d.points.filter { it.result == InspectionResult.FAILED && "${d.inspection.title}: ${it.text}" !in known }
            bad.forEach { site.saveIssue(SiteIssueEntity(projectId = d.inspection.projectId, title = "${d.inspection.title}: ${it.text}", description = it.remark, reportedEpochDay = d.inspection.epochDay, createdAt = 0, updatedAt = 0)) }
            note(d.inspection.projectId, "Inspection ${d.inspection.title}: ${if (d.failed == 0) "passed" else "${d.failed} point(s) not good"}"); bad.size
        })
    }
    suspend fun deleteInspection(i: InspectionEntity) = db.withTransaction { dao.deleteInspection(i); note(i.projectId, "Inspection ${i.title} deleted", AuditAction.DELETE) }
    /** A snag is settled only with what was done and who checked it. */
    suspend fun settleIssue(i: SiteIssueEntity, action: String, checkedBy: String): Outcome<Long> { val e = buildMap { if (action.isBlank()) put("action", "Say what was done"); if (checkedBy.isBlank()) put("checkedBy", "Say who checked it") }; return if (e.isNotEmpty()) Outcome.Invalid(e) else site.saveIssue(i.copy(status = IssueStatus.RESOLVED, correctiveAction = action.trim(), checkedBy = checkedBy.trim(), resolvedEpochDay = today)) }
    suspend fun saveIncident(i: IncidentEntity): Outcome<Unit> { if (i.title.isBlank()) return Outcome.Invalid("title", "Say what happened"); if (i.epochDay > today) return Outcome.Invalid("date", "The day can't be in the future"); if (i.id == 0L) dao.insertIncident(i.copy(createdAt = now, updatedAt = now)) else dao.updateIncident(i.copy(updatedAt = now)); note(i.projectId, "Incident: ${i.title.trim()}", AuditAction.CREATE); return Outcome.Success(Unit) }
    suspend fun deleteIncident(i: IncidentEntity) = db.withTransaction { dao.deleteIncident(i); note(i.projectId, "Incident ${i.title} deleted", AuditAction.DELETE) }

    // ---- Warranty, maintenance, handover, formulas

    suspend fun saveWarranty(w: WarrantyEntity): Outcome<Unit> { val e = buildMap { if (w.item.isBlank()) put("item", "Say what is covered"); if (w.provider.isBlank()) put("provider", "Enter who gives it"); if (w.endEpochDay <= w.startEpochDay) put("end", "It has to end after it begins") }; if (e.isNotEmpty()) return Outcome.Invalid(e); val c = w.copy(item = w.item.trim(), provider = w.provider.trim(), updatedAt = now); if (w.id == 0L) dao.insertWarranty(c.copy(createdAt = now)) else dao.updateWarranty(c); return Outcome.Success(Unit) }
    suspend fun deleteWarranty(w: WarrantyEntity) = db.withTransaction { dao.deleteWarranty(w); note(w.projectId, "Warranty for ${w.item} deleted", AuditAction.DELETE) }
    suspend fun saveTask(t: MaintenanceTaskEntity): Outcome<Unit> { val e = buildMap { if (t.title.isBlank()) put("title", "Say what is to be done"); if (t.everyMonths !in 0..600) put("months", "Enter the months between"); if (t.nextEpochDay == null) put("next", "Choose the next day") }; if (e.isNotEmpty()) return Outcome.Invalid(e); val c = t.copy(title = t.title.trim(), updatedAt = now); if (t.id == 0L) dao.insertTask(c.copy(createdAt = now)) else dao.updateTask(c); return Outcome.Success(Unit) }
    /** Done: goes into the history, and the next time is counted from the day it was done. */
    suspend fun taskDone(t: MaintenanceTaskEntity, day: Long, text: String): Outcome<Unit> { if (day > today) return Outcome.Invalid("date", "The day can't be in the future"); db.withTransaction { dao.insertMaintenance(MaintenanceLogEntity(taskId = t.id, epochDay = day, note = text.trim(), createdAt = now)); dao.updateTask(t.copy(nextEpochDay = if (t.everyMonths == 0) null else LocalDate.ofEpochDay(day).plusMonths(t.everyMonths.toLong()).toEpochDay(), updatedAt = now)) }; return Outcome.Success(Unit) }
    suspend fun deleteTask(t: MaintenanceTaskEntity) = dao.deleteTask(t)

    suspend fun handOver(c: HandoverCheck, day: Long, documents: Boolean, notes: String): Outcome<Unit> { if (day > today) return Outcome.Invalid("date", "The day can't be in the future"); db.withTransaction { val h = c.handover; if (h == null) dao.insertHandover(HandoverEntity(workAccountId = c.account.id, epochDay = day, documentsReceived = documents, notes = notes.trim(), createdAt = now)) else dao.updateHandover(h.copy(epochDay = day, documentsReceived = documents, notes = notes.trim())); rec.audit(c.account.projectId, Recorder.ACCOUNT, c.account.id, AuditAction.UPDATE, "Work ${c.account.code} handed over" + if (c.ready) "" else " with open points") }; return Outcome.Success(Unit) }
    suspend fun undoHandover(h: HandoverEntity) = dao.deleteHandover(h)

    fun observeFormulas() = dao.observeFormulas()
    suspend fun saveFormula(f: FormulaEntity): Outcome<Unit> {
        if (f.name.isBlank()) return Outcome.Invalid("name", "Give it a name"); try { Formula.parse(f.expression) } catch (e: Formula.Problem) { return Outcome.Invalid("expression", e.message.orEmpty()) }
        val c = f.copy(name = f.name.trim(), expression = f.expression.trim(), updatedAt = now); return runCatching { db.withTransaction { if (f.id == 0L) dao.insertFormula(c.copy(createdAt = now)) else { dao.updateFormula(c); f.id } } }.fold({ Outcome.Success(Unit) }, { Outcome.Invalid("name", "There is a formula with this name") })
    }
    suspend fun deleteFormula(f: FormulaEntity) = dao.deleteFormula(f)
}

/** What to look at, by kind of work. Starting points: points can be added or marked as not needed. */
val INSPECTION_TEMPLATES: Map<String, List<String>> = linkedMapOf(
    "Foundation" to listOf("Depth and width as drawn", "Bottom dry and level", "Steel size, number and spacing as drawn", "Cover blocks under and beside the steel", "Concrete mix as agreed", "Concrete vibrated", "Curing begun"),
    "Columns and slab" to listOf("Shuttering tight, level and well supported", "Steel size, spacing and laps as drawn", "Cover blocks in place", "Pipes and boxes in place before pouring", "Concrete mix and slump checked", "Poured without a long break", "Cured for at least 7 days", "Supports left as long as the engineer said"),
    "Walls" to listOf("Bricks soaked before laying", "Walls straight and plumb", "Joints filled", "Openings where the drawing has them", "Lintels in place", "Cured for at least 7 days"),
    "Plaster" to listOf("Wall cleaned and wetted before", "Level pads set", "Even thickness", "Corners straight", "No hollow sound when tapped", "No cracks", "Cured for at least 7 days"),
    "Waterproofing" to listOf("Surface clean and dry", "Corners rounded", "All coats done", "Pipe joints sealed", "Water stood for 48 hours without leaking", "Protected before tiling"),
    "Electrical" to listOf("Wires of the agreed make and size", "Separate circuits as planned", "Earthing connected and measured", "Breakers and leakage switch trip when tested", "All points work", "Boxes closed and labelled"),
    "Plumbing" to listOf("Pipes of the agreed make", "Slope of the drains right", "Pressure held for the agreed time", "No leak at any joint", "Hot and cold the right way round", "Valves can be reached"),
    "Tiles" to listOf("Level and slope right", "No hollow tiles", "Joints even and filled", "Cuts neat", "Water runs to the drain", "No chipped or stained tiles"),
    "Doors and windows" to listOf("Frames plumb and fixed", "Open and close freely", "Locks and handles work", "Gaps sealed", "Glass without scratches"),
    "Painting" to listOf("Wall dry before painting", "Putty and primer done", "Agreed paint and number of coats", "Even colour", "No runs or brush marks", "Floors and fittings clean"),
    "Handover" to listOf("All snags settled", "All keys received", "Meters and bills in the right name", "Drawings and test reports received", "Warranty cards received", "Water tank cleaned", "House clean"),
)

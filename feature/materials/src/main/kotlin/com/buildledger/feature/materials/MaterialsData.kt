package com.buildledger.feature.materials

import com.buildledger.core.ui.BoughtLine
import com.buildledger.core.data.repo.Bought
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.buildledger.core.calculations.CalcOutcome
import com.buildledger.core.calculations.CalcValues
import com.buildledger.core.calculations.CalculatorCategory
import com.buildledger.core.calculations.CalculatorRegistry
import com.buildledger.core.common.Outcome
import com.buildledger.core.common.TimeSource
import com.buildledger.core.data.repo.FinanceRepository
import com.buildledger.core.data.repo.LedgerRepository
import com.buildledger.core.data.repo.MaterialRepository
import com.buildledger.core.data.repo.ProjectFinance
import com.buildledger.core.data.repo.ProjectRepository
import com.buildledger.core.data.repo.SiteRepository
import com.buildledger.core.data.repo.StockLevel
import com.buildledger.core.database.entity.MaterialEntity
import com.buildledger.core.database.entity.PaymentEntity
import com.buildledger.core.database.entity.ProjectEntity
import com.buildledger.core.database.entity.PurchaseEntity
import com.buildledger.core.database.entity.PurchaseItemEntity
import com.buildledger.core.database.entity.SavedCalculationEntity
import com.buildledger.core.database.entity.StockMovementEntity
import com.buildledger.core.database.entity.SupplierEntity
import com.buildledger.core.database.entity.WorkAccountEntity
import com.buildledger.core.finance.AccountSummary
import com.buildledger.core.model.Money
import com.buildledger.core.model.PaymentMode
import com.buildledger.core.model.PaymentType
import com.buildledger.core.model.PurchaseStatus
import com.buildledger.core.model.StockMovementType
import com.buildledger.core.model.sumOfMoney
import com.buildledger.core.ui.Storing
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import javax.inject.Inject

/** Everything the materials, inventory and supplier screens (176–195) show for the active project. */
data class MaterialsSnapshot(
    val loaded: Boolean = false,
    val project: ProjectEntity? = null,
    val materials: List<MaterialEntity> = emptyList(),
    val stock: List<StockLevel> = emptyList(),
    val purchases: List<PurchaseEntity> = emptyList(),
    val items: List<PurchaseItemEntity> = emptyList(),
    val movements: List<StockMovementEntity> = emptyList(),
    val suppliers: List<SupplierEntity> = emptyList(),
    val finance: ProjectFinance = FinanceRepository.empty(),
    val accounts: List<WorkAccountEntity> = emptyList(),
    val calculations: List<SavedCalculationEntity> = emptyList(),
    val today: LocalDate = LocalDate.now(),
) {
    val projectId: Long get() = project?.id ?: 0L
    val active: List<MaterialEntity> get() = materials.filter { it.archivedAt == null }
    fun material(id: Long?): MaterialEntity? = materials.firstOrNull { it.id == id }
    /** What was bought and what it cost, the most expensive first. */
    val bought: List<Bought> by lazy { Bought.of(materials, items, purchases, movements) }
    fun line(b: Bought) = BoughtLine(b.material.id, b.material.name, b.quantity, b.material.unit, b.rate, b.amount, b.works.mapNotNull { account(it)?.name })
    /** All bills together, as the suppliers' accounts say it, with transport and tax. */
    val billed: Money get() = finance.supplierAccounts.sumOfMoney { it.second.totalCost }
    val paidForMaterial: Money get() = finance.supplierAccounts.sumOfMoney { it.second.totalPaid }
    val owedForMaterial: Money get() = finance.supplierAccounts.sumOfMoney { it.second.outstanding }
    fun stockOf(id: Long): StockLevel? = stock.firstOrNull { it.material.id == id }
    fun supplier(id: Long?): SupplierEntity? = suppliers.firstOrNull { it.id == id }
    fun account(id: Long?): WorkAccountEntity? = accounts.firstOrNull { it.id == id }
    fun purchase(id: Long?): PurchaseEntity? = purchases.firstOrNull { it.id == id }
    fun itemsOf(purchaseId: Long): List<PurchaseItemEntity> = items.filter { it.purchaseId == purchaseId }.sortedBy { it.id }
    /** The work a line of a bill was bought for; null when it went into the store. */
    fun usedFor(i: PurchaseItemEntity): Long? = movements.firstOrNull { it.type == StockMovementType.OUT_CONSUMPTION && it.purchaseItemId == i.id }?.workAccountId
    /** How much of a material counts as used by a work, or on site without naming one. */
    fun usedBy(materialId: Long, accountId: Long?): BigDecimal = movements.filter { it.materialId == materialId && it.workAccountId == accountId }.fold(BigDecimal.ZERO) { a, m -> when (m.type) { StockMovementType.OUT_CONSUMPTION -> a + m.quantity; StockMovementType.IN_RETURN_FROM_SITE -> a - m.quantity; else -> a } }
    val lowStock: List<StockLevel> get() = stock.filter { it.isLow && it.material.archivedAt == null }
    val orders: List<PurchaseEntity> get() = purchases.filter { it.isPurchaseOrder || it.status == PurchaseStatus.ORDERED || it.challanNumber.isNotBlank() }

    /** Delivered (bill) items of a material — the only source of material cost. */
    fun deliveredItems(materialId: Long): List<Pair<PurchaseEntity, PurchaseItemEntity>> =
        items.filter { it.materialId == materialId }.mapNotNull { i -> purchase(i.purchaseId)?.takeIf(FinanceRepository::countsAsCost)?.let { it to i } }

    /** Weighted average delivered rate (₹ per unit), exact to the paisa. */
    fun averageRate(materialId: Long): Money? {
        val d = deliveredItems(materialId).map { it.second }
        val q = d.fold(BigDecimal.ZERO) { a, i -> a + i.quantity }
        if (q.signum() == 0) return null
        val total = d.sumOfMoney { Money(it.ratePaise).times(it.quantity) }
        return Money(BigDecimal.valueOf(total.paise).divide(q, 0, RoundingMode.HALF_UP).longValueExact())
    }

    fun supplierSummary(id: Long): AccountSummary? = finance.supplier(id)
    fun supplierPayments(id: Long): List<PaymentEntity> = finance.ledger.payments.filter { it.supplierId == id }
}

@HiltViewModel
class MaterialsViewModel @Inject constructor(
    val handle: SavedStateHandle,
    projects: ProjectRepository,
    private val repo: MaterialRepository,
    private val ledger: LedgerRepository,
    finance: FinanceRepository,
    site: SiteRepository,
    private val time: TimeSource,
) : ViewModel() {
    private val storing = Storing()
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val today: LocalDate get() = time.today()

    @OptIn(ExperimentalCoroutinesApi::class)
    val state = projects.observeActiveProject().flatMapLatest { p ->
        if (p == null) flowOf(MaterialsSnapshot(loaded = true, today = time.today()))
        else combine(
            combine(repo.observeMaterials(p.id), repo.observeStock(p.id), repo.observePurchases(p.id), repo.observeProjectItems(p.id)) { m, s, pu, it -> Inputs(m, s, pu, it) },
            repo.observeProjectMovements(p.id),
            repo.observeSuppliers(),
            finance.observeFinance(p.id),
            combine(projects.observeAccounts(p.id), site.observeCalculations()) { a, c -> a to c.filter { it.projectId == p.id } },
        ) { i, mv, sup, f, (acc, calcs) ->
            MaterialsSnapshot(true, p, i.materials, i.stock, i.purchases, i.items, mv, sup, f, acc, calcs, time.today())
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MaterialsSnapshot())

    private data class Inputs(val materials: List<MaterialEntity>, val stock: List<StockLevel>, val purchases: List<PurchaseEntity>, val items: List<PurchaseItemEntity>)

    private fun report(r: Outcome<*>, ok: String?, done: () -> Unit) {
        when (r) {
            is Outcome.Success -> { ok?.let { messages.tryEmit(it) }; done() }
            is Outcome.Invalid -> messages.tryEmit(r.errors.values.first())
            is Outcome.Failure -> messages.tryEmit(r.message)
        }
    }

    fun saveMaterial(m: MaterialEntity, done: (Long) -> Unit) = viewModelScope.launch { storing.once("saveMaterial") {
        when (val r = repo.saveMaterial(m.copy(projectId = state.value.projectId))) { is Outcome.Success -> done(r.value); else -> report(r, null) {} }
    } }
    /** 178: a name, unit or category that was typed wrong. Quantities and amounts stay. Says what is wrong, by field; nothing when it was saved. */
    fun rename(m: MaterialEntity, name: String, unit: String, category: String, done: (Map<String, String>) -> Unit) = viewModelScope.launch { storing.once("rename") {
        when (val r = repo.saveMaterial(m.copy(name = name.trim(), unit = unit.trim(), category = category.trim().ifBlank { "General" }))) {
            is Outcome.Success -> done(emptyMap()); is Outcome.Invalid -> done(r.errors); is Outcome.Failure -> done(mapOf("name" to r.message)) } } }
    fun setArchived(m: MaterialEntity, archived: Boolean, done: () -> Unit) = viewModelScope.launch { report(repo.setArchived(m, archived), if (archived) "${m.name} archived" else "${m.name} restored", done) }

    /** The current entry's id, the same after Android closed the app. This ViewModel can record several entries in a row, so a new id starts after each success. */
    private var operationId: String
        get() = handle.get<String>("operation") ?: com.buildledger.core.data.sync.newOperationId().also { handle["operation"] = it }
        set(v) { handle["operation"] = v }
    /** Whether this screen had just recorded its entry when Android closed the app. */
    suspend fun recorded(): Boolean = handle.get<String>("operation")?.let { repo.recorded(it) } != null
    private fun <T> Outcome<T>.finished() = also { if (it is Outcome.Success) operationId = com.buildledger.core.data.sync.newOperationId() }

    /** 180: site consumption (stock only — the purchase already counted as cost). */
    fun consume(materialId: Long, qty: BigDecimal, accountId: Long?, epochDay: Long, note: String, done: () -> Unit) = viewModelScope.launch {
        report(repo.recordMovement(StockMovementEntity(materialId = materialId, type = StockMovementType.OUT_CONSUMPTION, quantity = qty, epochDay = epochDay,
            workAccountId = accountId, notes = note.trim(), createdAt = 0), state.value.projectId, operationId).finished(), "Stock deducted", done)
    }

    /** 299: a purchase that was recorded wrongly. */
    fun correct(p: PurchaseEntity, items: List<PurchaseItemEntity>, usedOn: List<Long?>, done: () -> Unit) = viewModelScope.launch { storing.once("correct") { report(repo.correctPurchase(p, items, usedOn), "Purchase corrected", done) } }
    fun takeBack(purchaseId: Long) = viewModelScope.launch { storing.once("takeBack") { report(repo.takeBackPurchase(purchaseId), "Taken back") {} } }

    /** 182: what was left over or wasn't used after all. */
    fun putBack(m: StockMovementEntity, quantity: BigDecimal, done: (String?) -> Unit) = viewModelScope.launch { storing.once("putBack") {
        when (val r = repo.putBack(state.value.projectId, m.materialId, m.workAccountId, quantity, time.today().toEpochDay())) { is Outcome.Success -> { messages.tryEmit("Back in the store"); done(null) }; is Outcome.Invalid -> done(r.errors.values.first()); is Outcome.Failure -> done(r.message) } } }

    fun saveSupplier(s: SupplierEntity, done: (Long) -> Unit) = viewModelScope.launch { storing.once("saveSupplier") {
        when (val r = repo.saveSupplier(s)) { is Outcome.Success -> done(r.value); else -> report(r, null) {} }
    } }

    /** 188: a purchase order — no stock and no cost until it is verified as delivered (189). */
    fun saveOrder(supplierId: Long, materialId: Long, qty: BigDecimal, rate: Money, expected: Long?, number: String, done: () -> Unit) = viewModelScope.launch {
        report(repo.savePurchase(PurchaseEntity(projectId = state.value.projectId, supplierId = supplierId, billNumber = number, isPurchaseOrder = true,
            status = PurchaseStatus.ORDERED, epochDay = time.today().toEpochDay(), expectedEpochDay = expected, createdAt = 0, updatedAt = 0),
            listOf(PurchaseItemEntity(purchaseId = 0, materialId = materialId, quantity = qty, ratePaise = rate.paise, receivedQuantity = BigDecimal.ZERO)), operationId).finished(), "Purchase order saved", done)
    }

    /** 189: verifies the challan; what was received (measured) and how much of it damaged, for each line. It enters stock and the order becomes a bill. */
    fun receive(p: PurchaseEntity, got: List<Pair<BigDecimal, BigDecimal>>, challan: String, vehicle: String, done: () -> Unit) = viewModelScope.launch {
        val s = state.value; val items = s.itemsOf(p.id); if (got.size != items.size) return@launch
        if (got.all { it.first.signum() <= 0 }) { messages.tryEmit("Enter the received quantity"); return@launch }
        items.zip(got).firstOrNull { (i, g) -> g.first > i.quantity }?.let { (i, _) -> messages.tryEmit("Received quantity can't exceed the ordered ${i.quantity.stripTrailingZeros().toPlainString()}${if (items.size > 1) " ${s.material(i.materialId)?.unit.orEmpty()} ${s.material(i.materialId)?.name.orEmpty()}" else ""}"); return@launch }
        // The bill is for what was received (measured), at the ordered rate. What didn't come isn't on it, but is noted.
        val missing = items.zip(got).filter { it.second.first.signum() <= 0 }.map { (i, _) -> "${com.buildledger.core.model.IndianFormat.quantity(i.quantity)} ${s.material(i.materialId)?.unit.orEmpty()} ${s.material(i.materialId)?.name.orEmpty()}" }
        val note = listOf(p.notes, if (vehicle.isNotBlank()) "Vehicle ${vehicle.trim()}" else "", if (missing.isEmpty()) "" else "Not delivered: ${missing.joinToString()}").filter { it.isNotBlank() }.joinToString(" · ")
        report(repo.receiveOrder(p.copy(notes = note), items.zip(got).filter { it.second.first.signum() > 0 }.map { (i, g) -> i.copy(quantity = g.first, receivedQuantity = g.first, damagedQuantity = g.second) }, challan.trim()), "Delivery verified and added to stock", done)
    }

    /** 190: a payment to a supplier (supplier account only; never offset against another account). */
    fun paySupplier(supplierId: Long, amount: Money, mode: PaymentMode, epochDay: Long, reference: String, done: () -> Unit) = viewModelScope.launch {
        report(ledger.savePayment(PaymentEntity(projectId = state.value.projectId, supplierId = supplierId, type = PaymentType.PAYMENT, amountPaise = amount.paise,
            epochDay = epochDay, mode = mode, reference = reference.trim(), payeeName = state.value.supplier(supplierId)?.name.orEmpty(), createdAt = 0, updatedAt = 0), operationId = operationId).finished(), "Payment recorded", done)
    }
}

/**
 * 192 — Theoretical quantity of a material from the project's saved calculations: each saved calculation is re-run with
 * its stored inputs (metre lengths converted to feet as on the calculator screen) and the quantity naming the material in
 * the material's unit is added up: the primary result (bricks, blocks, boxes, steel kg) or else the first result line
 * whose label names it (cement, sand…). Identical saved calculations (same calculator and inputs) count once.
 * Returns the total and the number of calculations used, or null when none estimates this material.
 */
object MaterialAudit {
    private val json = Json { ignoreUnknownKeys = true }
    private val keywords = listOf("cement", "sand", "aggregate", "brick", "block", "steel", "putty", "primer", "paint", "adhesive", "grout", "tile", "paver", "granite", "marble", "wood", "pipe", "wire")
    private val number = Regex("""^([\d,]+(?:\.\d+)?)\s*(.*)$""")
    /** Count units that mean the same thing for bricks, blocks and pieces. */
    private val countUnits = setOf("no", "nos", "number", "pc", "pcs", "piece", "brick", "block", "unit")

    fun keyword(materialName: String): String? = materialName.lowercase().let { n -> keywords.firstOrNull { n.contains(it) } }

    private fun norm(u: String): String {
        val n = u.substringBefore(" (").lowercase().replace(".", "").replace(" ", "")
        val single = if (n == "boxes") "box" else n.removeSuffix("s")
        return when (single) {
            "cft", "cuft", "cubicfeet", "cubicft" -> "cuft"
            "l", "litre", "liter", "ltr" -> "l"
            in countUnits -> "nos"
            else -> single
        }
    }

    private fun unitMatches(a: String, b: String): Boolean = norm(a).isNotEmpty() && norm(a) == norm(b)

    private fun quantity(text: String): Pair<BigDecimal, String>? =
        number.find(text.trim())?.let { mm -> mm.groupValues[1].replace(",", "").toBigDecimalOrNull()?.let { it to mm.groupValues[2] } }

    fun theoretical(m: MaterialEntity, calcs: List<SavedCalculationEntity>): Pair<BigDecimal, Int>? {
        val key = keyword(m.name) ?: return null
        var total = BigDecimal.ZERO; var used = 0
        val seen = HashSet<Pair<String, String>>()
        calcs.forEach { c ->
            if (!seen.add(c.calculatorKey to c.inputsJson)) return@forEach
            val calc = CalculatorRegistry.byKey(c.calculatorKey) ?: return@forEach
            val inputs = runCatching { json.decodeFromString<Map<String, String>>(c.inputsJson) }.getOrDefault(emptyMap())
            val r = (calc.calculate(CalcValues.engineValues(calc, inputs)) as? CalcOutcome.Success)?.result ?: return@forEach
            // Primary result when the calculator is about this material (Brickwork → bricks, Steel & BBS → kg).
            val about = listOfNotNull(r.primaryUnit, calc.title, calc.key, calc.category.label.takeIf { calc.category == CalculatorCategory.STEEL })
                .any { it.lowercase().contains(key) }
            val primary = if (about && unitMatches(r.primaryUnit, m.unit)) r.primaryValue.replace(",", "").trim().toBigDecimalOrNull() else null
            val fromLine = r.lines.asSequence().filter { it.label.lowercase().contains(key) }
                .mapNotNull { l -> quantity(l.value)?.takeIf { unitMatches(it.second, m.unit) }?.first }.firstOrNull()
            (primary ?: fromLine)?.let { total += it; used++ }
        }
        return if (used == 0) null else total to used
    }

    /** Variance of actual usage over theoretical, in percent (one decimal), or null when theoretical is zero. */
    fun variancePercent(theoretical: BigDecimal, used: BigDecimal): BigDecimal? =
        if (theoretical.signum() == 0) null else (used - theoretical).multiply(BigDecimal(100)).divide(theoretical, 1, RoundingMode.HALF_UP)
}

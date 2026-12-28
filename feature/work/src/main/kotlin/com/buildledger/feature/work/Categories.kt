package com.buildledger.feature.work

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.buildledger.core.common.DefaultDispatcher
import com.buildledger.core.common.Outcome
import com.buildledger.core.common.TimeSource
import com.buildledger.core.data.repo.MaterialLine
import com.buildledger.core.data.repo.MaterialPrices
import com.buildledger.core.data.repo.FinanceRepository
import com.buildledger.core.data.repo.MaterialRepository
import com.buildledger.core.data.repo.ProjectFinance
import com.buildledger.core.data.repo.ProjectRepository
import com.buildledger.core.data.repo.WorkforceRepository
import com.buildledger.core.database.entity.ExpenseEntity
import com.buildledger.core.database.entity.ContractorEntity
import com.buildledger.core.database.entity.MaterialEntity
import com.buildledger.core.database.entity.ProjectEntity
import com.buildledger.core.database.entity.RateHistoryEntity
import com.buildledger.core.database.entity.RoomEntity
import com.buildledger.core.database.entity.StockMovementEntity
import com.buildledger.core.database.entity.TileCatalogEntity
import com.buildledger.core.database.entity.TileRoomEntryEntity
import com.buildledger.core.database.entity.WorkAccountEntity
import com.buildledger.core.database.entity.WorkCategoryEntity
import com.buildledger.core.database.entity.WorkerAssignmentEntity
import com.buildledger.core.database.entity.WorkerEntity
import com.buildledger.core.database.entity.kind
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BlBottomSheet
import com.buildledger.core.designsystem.component.BlButton
import com.buildledger.core.designsystem.component.BlButtonStyle
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlChip
import com.buildledger.core.designsystem.component.BlDivider
import com.buildledger.core.designsystem.component.BlEmptyState
import com.buildledger.core.designsystem.component.BlIcon
import com.buildledger.core.designsystem.component.BlIconButton
import com.buildledger.core.designsystem.component.BlInfoNote
import com.buildledger.core.designsystem.component.BlKeyValue
import com.buildledger.core.designsystem.component.BlListScreen
import com.buildledger.core.designsystem.component.BlNavRow
import com.buildledger.core.designsystem.component.BlOutline
import com.buildledger.core.designsystem.component.BlOverline
import com.buildledger.core.designsystem.component.BlProgressBar
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.designsystem.component.BlTextField
import com.buildledger.core.designsystem.component.blClickable
import com.buildledger.core.finance.AttendanceFact
import com.buildledger.core.finance.AccountSummary
import com.buildledger.core.finance.CategoryMath
import com.buildledger.core.finance.Crew
import com.buildledger.core.finance.WorkShare
import com.buildledger.core.finance.WorkerAccountPosition
import com.buildledger.core.finance.WorkerPayment
import com.buildledger.core.finance.WorkforceMath
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import com.buildledger.core.model.PricingMethod
import com.buildledger.core.model.StockMovementType
import com.buildledger.core.model.TileSurface
import com.buildledger.core.model.WageBasis
import com.buildledger.core.model.WorkAccountStatus
import com.buildledger.core.model.WorkerKind
import com.buildledger.core.model.sumOfMoney
import com.buildledger.core.navigation.FOR_WORK
import com.buildledger.core.navigation.S012CreateProject
import com.buildledger.core.navigation.S050ContractorProfile
import com.buildledger.core.navigation.S040EditWorkAccount
import com.buildledger.core.navigation.S029CreateWorkAccount
import com.buildledger.core.navigation.S031WorkOverview
import com.buildledger.core.navigation.S033WorkMeasurementsTab
import com.buildledger.core.navigation.S042AddWorker
import com.buildledger.core.navigation.S058BulkAttendanceEntry
import com.buildledger.core.navigation.S073AddPayment
import com.buildledger.core.navigation.S092AddExpense
import com.buildledger.core.navigation.S094ExpenseDetail
import com.buildledger.core.navigation.S106CalculatorsMeasurementHub
import com.buildledger.core.navigation.S111WallPlasteringCalculator
import com.buildledger.core.navigation.S116BrickworkCalculator
import com.buildledger.core.navigation.S122ColumnFootingConcrete
import com.buildledger.core.navigation.S125SteelBbsCalculator
import com.buildledger.core.navigation.S129PaintPuttyCalculator
import com.buildledger.core.navigation.S131ExcavationEarthwork
import com.buildledger.core.navigation.S134WaterproofingCalculator
import com.buildledger.core.navigation.S135WoodworkCftCalculator
import com.buildledger.core.navigation.S137PlumbingPipeEstimator
import com.buildledger.core.navigation.S139ElectricalWireEstimator
import com.buildledger.core.navigation.S157FloorTileCalculator
import com.buildledger.core.navigation.S167RoomByRoomTileSchedule
import com.buildledger.core.navigation.S172AddTileRoomEntry
import com.buildledger.core.navigation.S178MaterialDetail
import com.buildledger.core.navigation.S179RecordMaterialPurchase
import com.buildledger.core.navigation.S180RecordSiteConsumption
import com.buildledger.core.navigation.S293WorkerAccount
import com.buildledger.core.navigation.S295WagesToPay
import com.buildledger.core.navigation.S296PaidToWhom
import com.buildledger.core.navigation.S298WorkCategory
import com.buildledger.core.navigation.S299Purchase
import com.buildledger.core.navigation.S300PaymentPdf
import com.buildledger.core.ui.PutBackSheet
import com.buildledger.core.ui.Storing
import com.buildledger.core.ui.inr
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.math.RoundingMode
import javax.inject.Inject

/** Somebody who works on a work, or did: labour, mistri, or whatever the user calls them. [there]: days, wages and payments for this work only. */
data class CrewMember(val worker: WorkerEntity, val there: WorkerAccountPosition, val hours: BigDecimal = BigDecimal.ZERO, /** What applies today. */ val rate: RateHistoryEntity? = null)

/** [size]: the measured quantity in [unit], if there is one. */
data class CategoryWork(val account: WorkAccountEntity, val share: WorkShare, val materials: List<MaterialLine>, val expenses: List<ExpenseEntity>, val size: BigDecimal? = null, val unit: String? = null, /** Every use of material and what went back. */ val moves: List<StockMovementEntity> = emptyList(), val transport: Money = Money.ZERO,
    val people: List<CrewMember> = emptyList(), /** Payments for this work that don't say who got them. */ val unnamed: Money = Money.ZERO,
    /** Who does it for an agreed price or rate, and what the ledger says about it. */ val contractor: ContractorEntity? = null, val sum: AccountSummary? = null)

/** A category with its works, everything that went into them, and the material used, one line for each. */
data class CategoryState(val category: WorkCategoryEntity, val works: List<CategoryWork>) {
    val current: List<CategoryWork> get() = works.filter { it.account.archivedAt == null }
    val share: WorkShare by lazy { CategoryMath.together(works.map { it.share }, current.map { it.share }) }
    val materials: List<MaterialLine> by lazy {
        works.flatMap { it.materials }.groupBy { it.materialId }.values.map { l -> val n = l.fold(BigDecimal.ZERO) { a, x -> a + x.quantity }; val v = if (l.all { it.value == null }) null else l.sumOfMoney { it.value ?: Money.ZERO }
            l.first().copy(quantity = n, value = v, avgRatePaise = if (l.size == 1 || v == null || n.signum() <= 0) l.first().avgRatePaise else BigDecimal.valueOf(v.paise).divide(n, 2, RoundingMode.HALF_UP), entries = l.sumOf { it.entries }) }
            .filter { it.quantity.signum() != 0 }.sortedByDescending { it.value?.paise ?: 0 } }
    val transport: Money get() = works.sumOfMoney { it.transport }
    val expenses: List<ExpenseEntity> get() = works.flatMap { it.expenses }.sortedByDescending { it.epochDay }
    /** How large it is, and in which unit: only when every work here is measured in the same one. For tiles else what the list of all floors and walls says ([tiles], sq ft). */
    fun size(tiles: BigDecimal = BigDecimal.ZERO): Pair<BigDecimal, String>? {
        val unit = works.map { it.unit }.distinct().singleOrNull()?.takeIf { it.isNotBlank() }; val size = works.fold(BigDecimal.ZERO) { a, w -> a + (w.size ?: BigDecimal.ZERO) }
        return if (unit != null && works.all { it.size != null } && size.signum() > 0) size to unit else if (works.isNotEmpty() && tiles.signum() > 0) tiles to "sq ft" else null }

    /** Everything together for one sq ft (or cu ft …). While labour is still going on it is what the finished work will probably cost: the cost so far for the whole size would look cheap. Null when that can't be said yet. */
    fun perUnit(size: BigDecimal, toBuy: Money = Money.ZERO): Money? {
        val byRate = works.all { w -> w.account.pricing == PricingMethod.AREA || w.account.pricing == PricingMethod.VOLUME || w.account.pricing == PricingMethod.QUANTITY }
        val cost = if (share.percent == 100 || byRate) share.total else if (share.tooEarly == 0) share.total + share.toCome.total + toBuy else return null
        return if (size.signum() <= 0 || !cost.isPositive) null else Money.ofRupees(cost.toRupees().divide(size, 2, RoundingMode.HALF_UP)) }
}

/** Every floor and wall in the house that gets tiles, and the rooms that aren't in the list yet. "Laid" is laid; nothing else counts as done. */
data class TilePlan(val entries: List<TileRoomEntryEntity> = emptyList(), val missing: List<Pair<RoomEntity, TileSurface>> = emptyList(), /** The tiles for what is still planned, at their price in the catalogue. From "Material on site" on they are bought. */ val toBuy: Money = Money.ZERO) {
    val area: BigDecimal by lazy { entries.fold(BigDecimal.ZERO) { a, e -> a + e.areaSqFt } }
    val laid: BigDecimal by lazy { entries.filter { it.status == LAID }.fold(BigDecimal.ZERO) { a, e -> a + e.areaSqFt } }
    /** 100 only when everything in the list is laid. */
    val percent: Int get() = if (area.signum() <= 0) 0 else laid.multiply(BigDecimal(100)).divide(area, 0, RoundingMode.DOWN).toInt()

    companion object {
        const val LAID = "Laid"; private const val PLANNED = "Planned"
        private val WET = listOf("bath", "toilet", "wc", "wash", "kitchen", "laundry", "utility", "shower", "powder", "latrine", "pantry")

        /** A floor is expected in every room, tiled walls where water or cooking is. Only a reminder: not every room needs tiles. */
        fun of(entries: List<TileRoomEntryEntity>, rooms: List<RoomEntity>, tiles: List<TileCatalogEntity> = emptyList()): TilePlan {
            fun has(r: RoomEntity, s: TileSurface) = entries.any { it.surface == s && (it.roomId == r.id || it.roomId == null && it.roomName.trim().equals(r.name.trim(), ignoreCase = true)) }
            fun wet(r: RoomEntity) = "${r.name} ${r.roomType}".lowercase().let { n -> WET.any { it in n } }
            return TilePlan(entries, rooms.flatMap { r -> listOfNotNull(TileSurface.FLOOR.takeIf { !has(r, it) }, TileSurface.WALL.takeIf { wet(r) && !has(r, it) }).map { r to it } },
                entries.filter { it.status == PLANNED }.sumOfMoney { e -> Money(tiles.firstOrNull { it.id == e.tileId }?.ratePerBoxPaise ?: 0).times(BigDecimal(e.boxes)) })
        }
    }
}

/** [started]: categories with a work; [others]: all that can still be started. */
data class CategoriesState(val loaded: Boolean = false, val project: ProjectEntity? = null, val started: List<CategoryState> = emptyList(), val others: List<WorkCategoryEntity> = emptyList(), val tiles: TilePlan = TilePlan(), /** The purchase each line belongs to. */ val billOf: Map<Long, Long> = emptyMap()) {
    fun one(id: Long): CategoryState? = started.firstOrNull { it.category.id == id } ?: others.firstOrNull { it.id == id }?.let { CategoryState(it, emptyList()) }
}

/** What 297 and 298 show, from the ledger's own figures. Nothing is stored for it. */
internal fun categories(project: ProjectEntity, f: ProjectFinance, finance: FinanceRepository, categories: List<WorkCategoryEntity>, moves: List<StockMovementEntity>, materials: List<MaterialEntity>, workers: List<WorkerEntity> = emptyList(), assignments: List<WorkerAssignmentEntity> = emptyList(), rates: List<RateHistoryEntity> = emptyList(), today: Long = 0, contractors: List<ContractorEntity> = emptyList()): CategoriesState {
    val pays = FinanceRepository.workerPayments(f).groupBy { it.accountId }; val nobody = FinanceRepository.openPayments(f, f.ledger.accounts.filter { it.byDay }.map { it.id }.toSet()).groupBy({ it.first.workAccountId }, { it.second })
    val used = moves.filter { it.workAccountId != null }.groupBy { it.workAccountId }; val expenses = f.ledger.expenses.filter { it.workAccountId != null && it.linkedPurchaseId == null }.groupBy { it.workAccountId }
    val prices = MaterialPrices(materials, f.ledger.purchaseItems, f.ledger.purchases, moves); val works = f.workAccounts.groupBy({ it.first.categoryId }) { (a, s) ->
        val use = prices.use(used[a.id].orEmpty())
        val input = finance.inputsFor(a, f.ledger); val other = expenses[a.id].orEmpty()
        val unit = if (a.pricing == PricingMethod.AREA || a.pricing == PricingMethod.VOLUME || a.pricing == PricingMethod.QUANTITY) a.unit else f.ledger.measurements.filter { it.workAccountId == a.id && it.verified }.map { it.unit }.distinct().singleOrNull()
        CategoryWork(a, CategoryMath.work(input, s, a.progressPercent, a.status == WorkAccountStatus.COMPLETED, a.estimatedQuantity, use.totalValue, other.sumOfMoney { Money(it.amountPaise) }), use.lines, other, input.measuredQuantity.takeIf { it.signum() > 0 && unit != null }, unit, use.movements, use.transport,
            crew(a, finance.facts(a, f.ledger, input), pays[a.id].orEmpty(), workers, assignments, rates, today), nobody[a.id].orEmpty().filter { it.isPositive }.sumOfMoney { it }, contractors.firstOrNull { it.id == a.contractorId }, s) }
    val (started, others) = categories.sortedWith(compareBy({ it.sortOrder }, { it.name })).partition { it.id in works }
    return CategoriesState(true, project, started.map { CategoryState(it, works.getValue(it.id)) }, others, billOf = f.ledger.purchaseItems.associate { it.id to it.purchaseId })
}

/** Everybody who has a day or a payment on this work, or belongs to it since they were added. */
private fun crew(a: WorkAccountEntity, facts: List<AttendanceFact>, pays: List<WorkerPayment>, workers: List<WorkerEntity>, assignments: List<WorkerAssignmentEntity>, rates: List<RateHistoryEntity>, today: Long): List<CrewMember> {
    val ids = facts.map { it.workerId }.toSet() + pays.map { it.workerId } + assignments.filter { it.workAccountId == a.id && it.fromEpochDay <= today && (it.toEpochDay ?: Long.MAX_VALUE) >= today }.map { it.workerId }
    return workers.filter { it.id in ids }.map { w -> CrewMember(w, WorkforceMath.position(w.id, facts, pays).accounts.firstOrNull() ?: WorkerAccountPosition(a.id, BigDecimal.ZERO, BigDecimal.ZERO, Money.ZERO, Money.ZERO), facts.filter { it.workerId == w.id }.fold(BigDecimal.ZERO) { s, x -> s + x.line.hours },
        rates.filter { it.workerId == w.id && it.effectiveFromEpochDay <= today }.maxByOrNull { it.effectiveFromEpochDay }) }
}

/** What people build beyond the list of categories. Only proposals: any name can be typed. */
internal object OwnWork {
    val IDEAS = listOf("Painting", "Putty", "False ceiling", "Marble & granite", "Doors & windows", "Grills & gates", "Glass & aluminium", "Modular kitchen", "Boundary wall", "Water tank", "Septic tank", "Borewell")

    /** Section, picture and usual measure for a name somebody typed. Nothing depends on it but where it is listed and what is proposed first. */
    fun like(name: String): Triple<String, String, UnitChoice> { val n = name.lowercase(); fun has(vararg w: String) = w.any { it in n }
        return when {
            has("paint", "putty", "polish", "ceiling", "marble", "granite", "stone", "texture", "wallpaper", "cladding", "tile", "floor", "plaster") -> Triple("Finishing work", "format_paint", UnitChoice.SQFT)
            has("door", "window", "kitchen", "wardrobe", "furniture", "wood", "glass", "alumin") -> Triple("Electrical, plumbing & interior", "carpenter", UnitChoice.FIXED)
            has("electric", "light", "camera", "solar") -> Triple("Electrical, plumbing & interior", "bolt", UnitChoice.FIXED)
            has("plumb", "pipe", "sanitary", "geyser") -> Triple("Electrical, plumbing & interior", "plumbing", UnitChoice.FIXED)
            has("wall", "tank", "bore", "roof", "slab", "concrete", "brick", "digging") -> Triple("Civil & structural", "foundation", UnitChoice.FIXED)
            else -> Triple("Other work", "handyman", UnitChoice.FIXED) } }
}

@HiltViewModel
class WorkCategoriesViewModel @Inject constructor(private val projects: ProjectRepository, finance: FinanceRepository, private val materials: MaterialRepository, workforce: WorkforceRepository, private val time: TimeSource, @DefaultDispatcher compute: CoroutineDispatcher) : ViewModel() {
    private val storing = Storing()
    init { viewModelScope.launch { projects.ensureDefaultCategories() } }

    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<CategoriesState> = projects.observeActiveProject().flatMapLatest { p ->
        if (p == null) flowOf(CategoriesState(true)) else combine(finance.observeFinance(p.id), projects.observeCategories(), materials.observeProjectMovements(p.id), materials.observeMaterials(p.id), combine(combine(materials.observeTileEntries(p.id), projects.observeProjectRooms(p.id), materials.observeTiles()) { e, r, t -> TilePlan.of(e, r, t) }, workforce.observeWorkers(), combine(workforce.observeAllAssignments(), workforce.observeAllRates(), workforce.observeContractors(), ::Triple), ::Triple)) { f, c, moves, m, (tiles, workers, more) ->
            categories(p, f, finance, c, moves, m, workers, more.first, more.second, time.today().toEpochDay(), more.third).copy(tiles = tiles) }
    }.flowOn(compute).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CategoriesState())

    /** Begins a work on which labour and mistri are paid by the day, named like its category. Everything about it can be changed later. */
    fun startByDay(c: WorkCategoryEntity, done: (String?) -> Unit) = viewModelScope.launch { storing.once("start") {
        val s = state.first { it.loaded }; done(begin(s, s.project ?: return@launch, c.id, c.name))
    } }

    private suspend fun begin(s: CategoriesState, p: ProjectEntity, category: Long, called: String): String? { val names = s.started.flatMap { it.works }.map { it.account.name }.toSet()
        val name = if (called !in names) called else (2..99).map { "$called $it" }.first { it !in names }
        return when (val r = projects.saveAccount(WorkAccountEntity(projectId = p.id, categoryId = category, code = projects.nextAccountCode(p.id), name = name, pricing = PricingMethod.DAILY_WAGE, unit = "day", scopeLabel = "Entire project", createdAt = 0, updatedAt = 0))) {
            is Outcome.Success -> null; is Outcome.Invalid -> r.errors.values.first(); is Outcome.Failure -> r.message } }

    /**
     * A kind of work the user names, begun at once when it is paid [byDay]. A name that is there already is that category, not a second one. [done] gets its number, and whether
     * it has a work now; or what is wrong.
     */
    fun own(name: String, byDay: Boolean, done: (Long, Boolean, String?) -> Unit) = viewModelScope.launch { storing.once("own") {
        val s = state.first { it.loaded }; val p = s.project ?: return@launch; val called = name.trim().replace(Regex("\\s+"), " "); val there = (s.started.map { it.category } + s.others).firstOrNull { it.name.equals(called, ignoreCase = true) }
        val (group, icon, unit) = OwnWork.like(called)
        val id = there?.id ?: when (val r = projects.addCategory(called, icon, unit.pricing, unit.unit, group)) { is Outcome.Success -> r.value; is Outcome.Invalid -> { done(0, false, r.errors.values.first()); return@launch }; is Outcome.Failure -> { done(0, false, r.message); return@launch } }
        if (s.started.any { it.category.id == id }) done(id, true, null) else if (byDay) { val wrong = begin(s, p, id, there?.name ?: called); done(id, wrong == null, wrong) } else done(id, false, null)
    } }

    fun rename(id: Long, name: String, done: (String?) -> Unit) = viewModelScope.launch { done(problem(projects.renameCategory(id, name))) }
    fun remove(id: Long, done: (String?) -> Unit) = viewModelScope.launch { done(problem(projects.removeCategory(id))) }
    private fun problem(r: Outcome<Long>): String? = when (r) { is Outcome.Success -> null; is Outcome.Invalid -> r.errors.values.first(); is Outcome.Failure -> r.message }

    /** What was left over, or never used after all, no longer counts for the work. */
    fun putBack(materialId: Long, accountId: Long, quantity: BigDecimal, done: (String?) -> Unit) = viewModelScope.launch { storing.once("back") {
        val p = state.first { it.loaded }.project ?: return@launch
        done(when (val r = materials.putBack(p.id, materialId, accountId, quantity, time.today().toEpochDay())) { is Outcome.Success -> null; is Outcome.Invalid -> r.errors.values.first(); is Outcome.Failure -> r.message })
    } }

    fun complete(accountId: Long, percent: Int, done: (String?) -> Unit) = viewModelScope.launch {
        val a = projects.account(accountId) ?: return@launch
        done(when (val r = projects.saveAccount(a.copy(progressPercent = percent))) { is Outcome.Success -> null; is Outcome.Invalid -> r.errors.values.first(); is Outcome.Failure -> r.message })
    }
}

/** The icon font has no picture for every category of the first versions. */
private fun icon(c: WorkCategoryEntity) = if (c.icon == "landscape") "foundation" else c.icon
/** Where one finds out how much to buy for this kind of work. */
private fun calculator(c: WorkCategoryEntity): Any { val n = c.name.lowercase(); return when {
    "tile" in n || "floor" in n -> S157FloorTileCalculator(); "plaster" in n -> S111WallPlasteringCalculator(); "brick" in n -> S116BrickworkCalculator(); "steel" in n -> S125SteelBbsCalculator(); "paint" in n || "putty" in n -> S129PaintPuttyCalculator()
    "rcc" in n || "foundation" in n || "concrete" in n -> S122ColumnFootingConcrete(); "excavat" in n -> S131ExcavationEarthwork(); "waterproof" in n -> S134WaterproofingCalculator(); "carpent" in n -> S135WoodworkCftCalculator()
    "plumb" in n -> S137PlumbingPipeEstimator(); "electric" in n -> S139ElectricalWireEstimator(); else -> S106CalculatorsMeasurementHub } }
private val WorkCategoryEntity.isTiles get() = "tile" in name.lowercase()
private val WorkAccountEntity.byDay get() = pricing == PricingMethod.DAILY_WAGE || pricing == PricingMethod.HOURLY
private fun WorkAccountEntity.title() = "Account $code — $name"

/** How to begin: by the day, or for a price. */
@Composable
private fun StartSheet(c: WorkCategoryEntity, vm: WorkCategoriesViewModel, nav: NavController, onStarted: () -> Unit, /** Only for a category the user added. */ onChange: (() -> Unit)? = null, onDismiss: () -> Unit) {
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    BlBottomSheet(stringResource(R.string.cat_start, c.name), onDismiss) { SheetBody {
        error?.let { BlText(it, BlTheme.type.bodySm, color = BlTheme.colors.error) }
        BlNavRow(stringResource(R.string.cat_by_day), icon = "engineering", subtitle = stringResource(R.string.cat_by_day_hint)) { vm.startByDay(c) { e -> if (e == null) { onDismiss(); onStarted() } else error = e } }
        BlNavRow(stringResource(R.string.cat_by_price), icon = "handyman", subtitle = stringResource(R.string.cat_by_price_hint)) { onDismiss(); nav.navigate(S029CreateWorkAccount(c.id)) }
        if (onChange != null) BlNavRow(stringResource(R.string.cat_change), icon = "edit", onClick = onChange)
    } }
}

/** Any kind of work that isn't in the list: its name, and how to begin. */
@Composable
private fun OwnSheet(taken: List<String>, vm: WorkCategoriesViewModel, onStarted: (Long) -> Unit, onPrice: (Long) -> Unit, onDismiss: () -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }; var error by rememberSaveable { mutableStateOf<String?>(null) }
    fun go(byDay: Boolean) = vm.own(name, byDay) { id, started, wrong -> if (wrong != null) error = wrong else { onDismiss(); if (started) onStarted(id) else onPrice(id) } }
    BlBottomSheet(stringResource(R.string.cat_own), onDismiss) { SheetBody {
        BlTextField(name, { name = it; error = null }, label = stringResource(R.string.cat_own_name), required = true, placeholder = stringResource(R.string.cat_own_example), error = error)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(BlSpace.xs), verticalArrangement = Arrangement.spacedBy(BlSpace.xs)) { OwnWork.IDEAS.filter { i -> taken.none { it.equals(i, ignoreCase = true) } }.forEach { i -> BlChip(i, name.trim().equals(i, ignoreCase = true)) { name = i; error = null } } }
        BlNavRow(stringResource(R.string.cat_by_day), icon = "engineering", subtitle = stringResource(R.string.cat_by_day_hint)) { go(true) }
        BlNavRow(stringResource(R.string.cat_by_price), icon = "handyman", subtitle = stringResource(R.string.cat_by_price_hint)) { go(false) }
    } }
}

/** Another name for a category the user added, or away with it while nothing is in it. */
@Composable
private fun ChangeSheet(c: WorkCategoryEntity, vm: WorkCategoriesViewModel, onRemoved: () -> Unit, onDismiss: () -> Unit) {
    var name by rememberSaveable { mutableStateOf(c.name) }; var error by rememberSaveable { mutableStateOf<String?>(null) }
    BlBottomSheet(stringResource(R.string.cat_change), onDismiss) { SheetBody {
        BlTextField(name, { name = it; error = null }, label = stringResource(R.string.cat_own_name), required = true, error = error)
        BlButton(stringResource(R.string.cat_save_name), Modifier.fillMaxWidth()) { vm.rename(c.id, name) { e -> if (e == null) onDismiss() else error = e } }
        BlButton(stringResource(R.string.cat_remove), Modifier.fillMaxWidth(), style = BlButtonStyle.OUTLINED, icon = "delete") { vm.remove(c.id) { e -> if (e == null) { onDismiss(); onRemoved() } else error = e } }
    } }
}

// ---------------------------------------------------------------- 297 All categories

/** 297 — Tiles, plaster, electrical …: what labour, mistri and material cost for each kind of work, and how far it is. */
@Composable
fun WorkByCategoryScreen(nav: NavController, vm: WorkCategoriesViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle(); val c = BlTheme.colors; var starting by rememberSaveable { mutableStateOf<Long?>(null) }; var own by rememberSaveable { mutableStateOf(false) }; var changing by rememberSaveable { mutableStateOf<Long?>(null) }
    BlListScreen(stringResource(R.string.cat_title), loading = !s.loaded, subtitle = s.project?.name, onBack = { nav.popBackStack() }, actions = { if (s.project != null) BlIconButton("add", stringResource(R.string.cat_own)) { own = true } }) {
        if (!s.loaded) return@BlListScreen
        if (s.project == null) { item { BlEmptyState("architecture", stringResource(R.string.cat_no_project), stringResource(R.string.cat_no_project_body), primaryAction = stringResource(R.string.cat_create_project), onPrimary = { nav.navigate(S012CreateProject) }) }; return@BlListScreen }
        if (s.started.isEmpty()) item { BlEmptyState("grid_view", stringResource(R.string.cat_none), stringResource(R.string.cat_none_body)) }
        items(s.started, key = { it.category.id }) { k ->
            BlCard(Modifier.fillMaxWidth(), onClick = { nav.navigate(S298WorkCategory(k.category.id)) }, padding = PaddingValues(BlSpace.md), verticalSpacing = BlSpace.sm) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
                    BlIcon(icon(k.category), size = 20.dp, tint = c.onSurfaceSecondary); BlText(k.category.name, BlTheme.type.titleMd, Modifier.weight(1f)); BlText(stringResource(R.string.cat_percent, k.share.percent), BlTheme.type.monoMd, color = if (k.share.percent == 100) c.success else c.onSurface)
                }
                BlProgressBar(k.share.percent / 100f, color = if (k.share.percent == 100) c.success else c.primary)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) { listOf(k.share.named(true) to k.share.labour.wages, k.share.named(false) to k.share.mistri.wages, stringResource(R.string.cat_material) to k.share.materials).forEach { (l, m) -> Column(Modifier.weight(1f)) { BlOverline(l); BlText(m.inr(), BlTheme.type.monoSm, maxLines = 1) } } }
                if (k.share.agreed.isPositive) BlText(stringResource(R.string.cat_line_agreed, k.share.agreed.inr()), BlTheme.type.bodySm, color = c.onSurfaceSecondary)
                val cost = stringResource(if (k.share.percent == 100) R.string.cat_final else R.string.cat_cost)
                BlText(if (k.share.due.isPositive) stringResource(R.string.cat_line_due, cost, k.share.total.inr(), k.share.due.inr()) else stringResource(R.string.cat_line, cost, k.share.total.inr()), BlTheme.type.bodyMd)
            }
        }
        item(key = "others") {
            Column(verticalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
                BlOverline(stringResource(R.string.cat_new)); BlText(stringResource(R.string.cat_new_hint), BlTheme.type.bodySm, color = c.onSurfaceSecondary)
                BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = BlSpace.md, vertical = BlSpace.xs), verticalSpacing = 0.dp) { BlNavRow(stringResource(R.string.cat_own), icon = "add", subtitle = stringResource(R.string.cat_own_hint)) { own = true }; s.others.forEach { o -> BlNavRow(o.name, icon = icon(o), subtitle = if (o.isTiles) stringResource(R.string.cat_tiles_sub) else null) { starting = o.id } } }
            }
        }
    }
    s.others.firstOrNull { it.id == starting }?.let { o -> StartSheet(o, vm, nav, onStarted = { nav.navigate(S298WorkCategory(o.id)) }, onChange = if (o.isCustom) ({ starting = null; changing = o.id }) else null) { starting = null } }
    if (own) OwnSheet((s.started.map { it.category } + s.others).map { it.name }, vm, onStarted = { nav.navigate(S298WorkCategory(it)) }, onPrice = { nav.navigate(S029CreateWorkAccount(it)) }) { own = false }
    s.others.firstOrNull { it.id == changing }?.let { o -> ChangeSheet(o, vm, onRemoved = {}) { changing = null } }
}

/** "Painter" when all of them are painters, else the usual name for all of them. */
@Composable
private fun WorkShare.named(labour: Boolean): String = kinds(labour).singleOrNull()?.first?.label ?: stringResource(if (labour) R.string.cat_labour else R.string.cat_mistri)

// ---------------------------------------------------------------- 298 One category

private enum class Doing { ATTENDANCE, MATERIAL, PROGRESS, PAY, OTHER, MEASURE, PERSON }

/** 298 — One kind of work, for example tiles: labour, mistri and material with their cost, how far it is, what is probably still to come, and every way to add to it. */
@Composable
fun WorkCategoryScreen(nav: NavController, categoryId: Long, vm: WorkCategoriesViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle(); val c = BlTheme.colors; val k = s.one(categoryId); val w = k?.share ?: WorkShare()
    var starting by rememberSaveable { mutableStateOf(false) }; var asking by rememberSaveable { mutableStateOf<Doing?>(null) }; var material by rememberSaveable { mutableStateOf<Long?>(null) }; var progress by rememberSaveable { mutableStateOf<Long?>(null) }
    // The material whose entries are open, and the work from which some of it goes back.
    var entries by rememberSaveable { mutableStateOf<Long?>(null) }; var back by rememberSaveable { mutableStateOf<Long?>(null) }; var changing by rememberSaveable { mutableStateOf(false) }
    val open = k?.current.orEmpty(); val toBuy = if (k?.category?.isTiles == true) s.tiles.toBuy else Money.ZERO
    fun go(d: Doing, a: WorkAccountEntity) { asking = null
        when (d) { Doing.ATTENDANCE -> nav.navigate(S058BulkAttendanceEntry(accountId = a.id)); Doing.MATERIAL -> material = a.id; Doing.PROGRESS -> progress = a.id; Doing.PAY -> nav.navigate(if (a.byDay) S295WagesToPay else S073AddPayment(accountId = a.id)); Doing.MEASURE -> nav.navigate(S033WorkMeasurementsTab(a.id)); Doing.PERSON -> nav.navigate(S042AddWorker(accountId = a.id))
            Doing.OTHER -> { nav.currentBackStackEntry?.savedStateHandle?.set(FOR_WORK, a.id); nav.navigate(S092AddExpense) } } }
    fun press(d: Doing) { open.singleOrNull()?.let { go(d, it.account) } ?: run { asking = d } }
    BlListScreen(k?.category?.name.orEmpty(), loading = !s.loaded, outline = BlOutline.PAGE, subtitle = s.project?.name, onBack = { nav.popBackStack() }, actions = { if (k?.category?.isCustom == true) BlIconButton("edit", stringResource(R.string.cat_change)) { changing = true }; if (open.isNotEmpty()) BlIconButton("add", stringResource(R.string.cat_add)) { starting = true } },
        bottomBar = if (open.isEmpty()) null else ({
            BlButton(stringResource(R.string.cat_attendance), Modifier.weight(1f), style = BlButtonStyle.SECONDARY, icon = "event_available", horizontalPadding = BlSpace.sm) { press(Doing.ATTENDANCE) }
            BlButton(stringResource(R.string.cat_buy), Modifier.weight(1f), icon = "inventory_2", horizontalPadding = BlSpace.sm) { press(Doing.MATERIAL) }
        })) {
        if (!s.loaded) return@BlListScreen
        if (k == null) { item { BlEmptyState("search_off", stringResource(R.string.cat_gone), "") }; return@BlListScreen }
        if (k.works.isEmpty()) { item { BlEmptyState(icon(k.category), stringResource(R.string.cat_empty), stringResource(R.string.cat_empty_body), primaryAction = stringResource(R.string.cat_start_button), onPrimary = { starting = true }) }; return@BlListScreen }
        item(key = "sum") { BlCard(Modifier.fillMaxWidth(), verticalSpacing = BlSpace.sm) {
            BlOverline(stringResource(if (w.percent == 100) R.string.cat_final else R.string.cat_cost)); BlText(w.total.inr(), BlTheme.type.displayLgMobile, maxLines = 1)
            val size = k.size(if (k.category.isTiles) s.tiles.area else BigDecimal.ZERO)
            size?.let { (n, unit) -> k.perUnit(n, toBuy)?.let { m -> BlText(stringResource(if (w.percent == 100) R.string.cat_per_unit else R.string.cat_per_unit_soon, m.inr(), unit, IndianFormat.quantity(n)), BlTheme.type.bodyMd) } }
            BlProgressBar(w.percent / 100f, color = if (w.percent == 100) c.success else c.primary)
            BlText(if (w.percent == 100) stringResource(R.string.cat_finished) else stringResource(R.string.cat_done, w.percent, 100 - w.percent), BlTheme.type.bodyMd, color = if (w.percent == 100) c.success else c.onSurfaceSecondary)
            if (open.isNotEmpty()) BlButton(stringResource(R.string.cat_update), Modifier.fillMaxWidth(), style = BlButtonStyle.SECONDARY, icon = "trending_up") { press(Doing.PROGRESS) }
            if (open.isNotEmpty() && size == null && !k.category.isTiles && (k.category.defaultUnit == "sq ft" || k.category.defaultUnit == "cu ft")) BlNavRow(stringResource(R.string.cat_measure), icon = "straighten", subtitle = stringResource(R.string.cat_measure_hint, k.category.defaultUnit)) { press(Doing.MEASURE) }
        } }
        item(key = "parts") { BlCard(Modifier.fillMaxWidth(), verticalSpacing = BlSpace.xs) {
            BlText(stringResource(R.string.cat_went), BlTheme.type.titleSm, color = c.onSurfaceSecondary); val inPrice = stringResource(R.string.cat_in_price); val agreedOnly = k.works.none { it.account.byDay }
            @Composable fun crew(n: String, x: Crew) { val label = when { x.hours.signum() > 0 -> stringResource(R.string.cat_days_hours, n, IndianFormat.quantity(x.days), IndianFormat.quantity(x.hours)); x.days.compareTo(BigDecimal.ONE) == 0 -> stringResource(R.string.cat_day, n); x.days.signum() > 0 -> stringResource(R.string.cat_days, n, IndianFormat.quantity(x.days)); else -> n }.let { l -> x.rate?.let { stringResource(R.string.cat_at, l, it.inr()) } ?: l }
                BlKeyValue(label, if (agreedOnly && !x.isEmpty) inPrice else x.wages.inr()) }
            // A line for everybody there was: labour, helper, tile mistri, and whatever the user calls them.
            listOf(true to R.string.cat_labour, false to R.string.cat_mistri).forEach { (labour, name) -> val kinds = w.kinds(labour); if (kinds.isEmpty()) crew(stringResource(name), Crew()) else kinds.forEach { (kind, x) -> crew(kind.label, x) } }
            BlKeyValue(stringResource(R.string.cat_material), w.materials.inr())
            if (!w.agreed.isZero) BlKeyValue(stringResource(R.string.cat_agreed), w.agreed.inr()); if (!w.changes.isZero) BlKeyValue(stringResource(R.string.cat_changes), w.changes.inr()); if (!w.expenses.isZero) BlKeyValue(stringResource(R.string.cat_expenses), w.expenses.inr())
            BlDivider(); BlKeyValue(stringResource(if (w.percent == 100) R.string.cat_final else R.string.cat_total), w.total.inr(), emphasis = true)
            k.materials.filter { it.value == null }.forEach { BlText(stringResource(R.string.cat_no_price, it.material?.name.orEmpty()), BlTheme.type.bodySm, color = c.warning) }
        } }
        item(key = "people") { People(k.category.id, k.works, nav, add = if (open.isEmpty()) null else ({ press(Doing.PERSON) })) }
        if (k.category.isTiles) item(key = "tiles") { AllTiles(s.tiles, nav, take = open.singleOrNull()?.takeIf { s.tiles.entries.isNotEmpty() && it.share.percent != s.tiles.percent }?.let { x -> { vm.complete(x.account.id, s.tiles.percent) {} } }) }
        if (w.percent < 100) item(key = "come") { BlCard(Modifier.fillMaxWidth(), verticalSpacing = BlSpace.xs) {
            BlText(stringResource(R.string.cat_come), BlTheme.type.titleSm, color = c.onSurfaceSecondary); val t = w.toCome.copy(materials = toBuy); val early = w.tooEarly >= open.size
            listOf(R.string.cat_labour to t.labour, R.string.cat_mistri to t.mistri, R.string.cat_tiles_buy to t.materials, R.string.cat_agreed to t.agreed).filter { it.second.isPositive }.forEach { (l, m) -> BlKeyValue(stringResource(l), m.inr()) }
            if (t.total.isPositive && !early) { BlDivider(); BlKeyValue(stringResource(R.string.cat_come_total), t.total.inr()); BlKeyValue(stringResource(R.string.cat_come_final), (w.total + t.total).inr(), emphasis = true); BlText(stringResource(R.string.cat_come_note, w.percent), BlTheme.type.bodySm, color = c.onSurfaceSecondary) }
            if (w.tooEarly > 0) BlText(stringResource(if (early) R.string.cat_come_early else R.string.cat_come_some, CategoryMath.ENOUGH), BlTheme.type.bodySm, color = c.onSurfaceSecondary)
            else if (!t.total.isPositive) BlText(stringResource(R.string.cat_come_nothing), BlTheme.type.bodySm, color = c.onSurfaceSecondary)
        } }
        item(key = "money") { BlCard(Modifier.fillMaxWidth(), verticalSpacing = BlSpace.xs) {
            BlText(stringResource(R.string.cat_money), BlTheme.type.titleSm, color = c.onSurfaceSecondary); BlKeyValue(stringResource(R.string.cat_paid), w.paid.inr()); BlKeyValue(stringResource(R.string.cat_due), w.due.inr(), emphasis = true)
            if (w.overpaid.isPositive) BlKeyValue(stringResource(R.string.cat_over), w.overpaid.inr(), valueColor = c.warning)
            if (w.materials.isPositive) BlText(stringResource(R.string.cat_supplier_note), BlTheme.type.bodySm, color = c.onSurfaceSecondary)
            if (open.isNotEmpty()) BlButton(stringResource(R.string.cat_pay), Modifier.fillMaxWidth(), style = BlButtonStyle.SECONDARY, icon = "payments") { press(Doing.PAY) }
        } }
        if (k.materials.isNotEmpty()) item(key = "materials") { BlCard(Modifier.fillMaxWidth(), verticalSpacing = BlSpace.xs) {
            BlText(stringResource(R.string.cat_used), BlTheme.type.titleSm, color = c.onSurfaceSecondary)
            k.materials.forEach { m -> Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).blClickable { entries = m.materialId }, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = BlSpace.sm)) { BlText(m.material?.name.orEmpty(), BlTheme.type.titleSm); val unit = m.material?.unit.orEmpty(); val rate = m.avgRatePaise?.let { Money(it.setScale(0, RoundingMode.HALF_UP).longValueExact()).inr() }
                    BlText(if (rate == null) stringResource(R.string.cat_used_line_plain, IndianFormat.quantity(m.quantity), unit) else stringResource(R.string.cat_used_line, IndianFormat.quantity(m.quantity), unit, rate), BlTheme.type.bodySm, color = c.onSurfaceSecondary) }
                BlText(m.value?.inr() ?: stringResource(R.string.cat_no_value), BlTheme.type.monoSm, color = if (m.value == null) c.warning else c.onSurface)
            } }
            if (k.transport.isPositive) BlKeyValue(stringResource(R.string.cat_bill_transport), k.transport.inr())
        } }
        item(key = "other") { BlCard(Modifier.fillMaxWidth(), verticalSpacing = BlSpace.xs) {
            BlText(stringResource(R.string.cat_other), BlTheme.type.titleSm, color = c.onSurfaceSecondary)
            k.expenses.forEach { x -> Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).blClickable { nav.navigate(S094ExpenseDetail(x.id)) }, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = BlSpace.sm)) { BlText(x.title, BlTheme.type.titleSm); BlText(listOf(x.category.label, IndianFormat.date(x.epochDay)).joinToString(" · "), BlTheme.type.bodySm, color = c.onSurfaceSecondary) }; BlText(Money(x.amountPaise).inr(), BlTheme.type.monoSm) } }
            if (k.expenses.isEmpty()) BlText(stringResource(R.string.cat_other_hint), BlTheme.type.bodySm, color = c.onSurfaceSecondary)
            if (open.isNotEmpty()) BlButton(stringResource(R.string.cat_other_add), Modifier.fillMaxWidth(), style = BlButtonStyle.SECONDARY, icon = "add") { press(Doing.OTHER) }
        } }
        if (k.materials.isNotEmpty()) item(key = "note") { BlInfoNote(stringResource(R.string.cat_material_note), icon = "info") }
        item(key = "works") { BlOverline(stringResource(R.string.cat_works)) }
        items(k.works, key = { "w${it.account.id}" }) { x -> BlCard(Modifier.fillMaxWidth(), onClick = { nav.navigate(S031WorkOverview(x.account.id)) }, padding = PaddingValues(BlSpace.md), verticalSpacing = 2.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) { BlText(x.account.title(), BlTheme.type.titleSm, Modifier.weight(1f).padding(end = BlSpace.sm)); BlText(stringResource(R.string.cat_percent, x.share.percent), BlTheme.type.monoSm) }
            BlText(listOf(x.share.named(true) to x.share.labour.wages, x.share.named(false) to x.share.mistri.wages, stringResource(R.string.cat_material) to x.share.materials).joinToString(" · ") { (n, m) -> "$n ${m.inr()}" }, BlTheme.type.bodySm, color = c.onSurfaceSecondary)
        } }
    }
    val line = k?.materials?.firstOrNull { it.materialId == entries }; val from = k?.works?.firstOrNull { it.account.id == back }
    if (line != null && from != null) PutBackSheet(line.material?.name.orEmpty(), line.material?.unit.orEmpty(), from.materials.firstOrNull { it.materialId == line.materialId }?.quantity ?: BigDecimal.ZERO, { back = null; entries = null }) { n, done -> vm.putBack(line.materialId, from.account.id, n, done) }
    else if (line != null) UsedSheet(line, k.works, s.billOf, nav, onBack = { back = it }) { entries = null }
    if (starting && k != null) StartSheet(k.category, vm, nav, onStarted = {}) { starting = false }
    if (changing && k != null) ChangeSheet(k.category, vm, onRemoved = { nav.popBackStack() }) { changing = false }
    asking?.let { d -> BlBottomSheet(stringResource(R.string.cat_which), { asking = null }) { SheetBody { open.forEach { x -> BlNavRow(x.account.title(), icon = "construction") { go(d, x.account) } } } } }
    open.firstOrNull { it.account.id == material }?.account?.let { a -> BlBottomSheet(stringResource(R.string.cat_material_for, a.name), { material = null }) { SheetBody {
        BlNavRow(stringResource(R.string.cat_need), icon = "calculate", subtitle = stringResource(R.string.cat_need_hint)) { material = null; nav.navigate(calculator(k!!.category)) }
        BlNavRow(stringResource(R.string.cat_bought), icon = "receipt_long", subtitle = stringResource(R.string.cat_bought_hint)) { material = null; nav.navigate(S179RecordMaterialPurchase(accountId = a.id)) }
        BlNavRow(stringResource(R.string.cat_stock), icon = "inventory_2", subtitle = stringResource(R.string.cat_stock_hint)) { material = null; nav.navigate(S180RecordSiteConsumption(accountId = a.id)) }
    } } }
    open.firstOrNull { it.account.id == progress }?.account?.let { a -> PercentSheet(a.name, a.progressPercent, { progress = null }) { v, fail -> vm.complete(a.id, v) { e -> if (e == null) progress = null else fail(e) } } }
}

/** Everybody on this kind of work with days and what they still get, and the way to add somebody, whatever they are called. */
@Composable
private fun People(category: Long, works: List<CategoryWork>, nav: NavController, add: (() -> Unit)?) = BlCard(Modifier.fillMaxWidth(), verticalSpacing = BlSpace.xs) {
    val c = BlTheme.colors; var everybody by rememberSaveable { mutableStateOf(false) }
    val all = works.flatMap { w -> w.people.map { w.account to it } }.sortedWith(compareByDescending<Pair<WorkAccountEntity, CrewMember>> { it.second.worker.isActive }.thenBy(WorkerKind.ORDER) { it.second.worker.kind }.thenBy { it.second.worker.name.lowercase() })
    BlText(stringResource(R.string.cat_people), BlTheme.type.titleSm, color = c.onSurfaceSecondary)
    val agreed = works.filter { !it.account.byDay }; val firms = agreed.filter { it.contractor != null }
    if (all.isEmpty() && agreed.isEmpty()) BlText(stringResource(R.string.cat_people_none), BlTheme.type.bodySm, color = c.onSurfaceSecondary)
    firms.forEach { w -> val firm = w.contractor!!; val sum = w.sum!!; val fixed = w.account.pricing == PricingMethod.FIXED || w.account.pricing == PricingMethod.MILESTONE
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).blClickable { nav.navigate(S050ContractorProfile(firm.id)) }, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = BlSpace.sm)) { BlText(firm.name, BlTheme.type.titleSm); BlText(listOfNotNull(stringResource(if (fixed) R.string.cat_firm_price else R.string.cat_firm_rate, sum.totalCost.inr()), w.account.name.takeIf { works.size > 1 }).joinToString(" · "), BlTheme.type.bodySm, color = c.onSurfaceSecondary) }
            if (sum.balance.isPositive) BlText(stringResource(R.string.cat_people_due, sum.balance.inr()), BlTheme.type.monoSm)
            else if (sum.balance.isNegative) BlText(stringResource(R.string.cat_people_ahead, sum.overpayment.inr()), BlTheme.type.monoSm, color = c.warning)
            else if (sum.totalCost.isPositive) BlText(stringResource(R.string.cat_paid), BlTheme.type.monoSm, color = c.success)
        } }
    // Done for a price, and nobody is named: one tap leads to where that is said.
    agreed.filter { it.contractor == null && it.account.archivedAt == null }.forEach { w -> BlNavRow(stringResource(R.string.cat_firm_none), icon = "engineering", subtitle = stringResource(R.string.cat_firm_none_hint, w.account.title())) { nav.navigate(S040EditWorkAccount(w.account.id)) } }
    (if (everybody) all else all.take(FEW)).forEach { (a, p) -> val days = p.there.days + p.there.contractDays
        val much = when { p.hours.signum() > 0 -> stringResource(R.string.cat_days_hours, p.worker.kind.label, IndianFormat.quantity(days), IndianFormat.quantity(p.hours)); days.signum() == 0 -> stringResource(R.string.cat_people_new, p.worker.kind.label); days.compareTo(BigDecimal.ONE) == 0 -> stringResource(R.string.cat_day, p.worker.kind.label); else -> stringResource(R.string.cat_days, p.worker.kind.label, IndianFormat.quantity(days)) }
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).blClickable { nav.navigate(S293WorkerAccount(p.worker.id, a.id)) }, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = BlSpace.sm)) { BlText(p.worker.name, BlTheme.type.titleSm); BlText(listOfNotNull(much, p.rate?.let { r -> if (p.worker.wageBasis == WageBasis.HOURLY && r.hourlyRatePaise > 0) stringResource(R.string.cat_people_hour, Money(r.hourlyRatePaise).inr()) else stringResource(R.string.cat_people_rate, Money(r.dailyRatePaise).inr()) }, a.name.takeIf { works.size > 1 }).joinToString(" · "), BlTheme.type.bodySm, color = c.onSurfaceSecondary) }
            if (!a.byDay) BlText(stringResource(R.string.cat_in_price), BlTheme.type.bodySm, color = c.onSurfaceSecondary)
            else if (p.there.due.isPositive) BlText(stringResource(R.string.cat_people_due, p.there.due.inr()), BlTheme.type.monoSm)
            else if (p.there.paidOver.isPositive) BlText(stringResource(R.string.cat_people_ahead, p.there.paidOver.inr()), BlTheme.type.monoSm, color = c.warning)
            else if (p.there.earned.isPositive) BlText(stringResource(R.string.cat_paid), BlTheme.type.monoSm, color = c.success)
        } }
    if (all.size > FEW && !everybody) BlButton(stringResource(R.string.cat_people_all, all.size), Modifier.fillMaxWidth(), style = BlButtonStyle.OUTLINED) { everybody = true }
    val unnamed = works.filter { it.unnamed.isPositive }; if (unnamed.isNotEmpty()) BlNavRow(stringResource(R.string.cat_people_unnamed, unnamed.sumOfMoney { it.unnamed }.inr()), icon = "warning", subtitle = stringResource(R.string.cat_people_unnamed_hint)) { nav.navigate(S296PaidToWhom(unnamed.singleOrNull()?.account?.id ?: 0)) }
    if (all.any { (a, p) -> a.byDay && !(p.there.earned.isZero && p.there.paid.isZero) }) BlNavRow(stringResource(R.string.cat_people_pdf), icon = "picture_as_pdf", subtitle = stringResource(R.string.cat_people_pdf_hint)) { nav.navigate(S300PaymentPdf(categoryId = category)) }
    if (add != null) BlButton(stringResource(R.string.cat_people_add), Modifier.fillMaxWidth(), style = BlButtonStyle.SECONDARY, icon = "person_add", onClick = add)
}
/** As many are shown at first; a house has a few people for each kind of work. */
private const val FEW = 6

/** Where the figure of one material comes from: each purchase, which can be corrected there, each use, and the way back into the store. */
@Composable
private fun UsedSheet(line: MaterialLine, works: List<CategoryWork>, billOf: Map<Long, Long>, nav: NavController, onBack: (Long) -> Unit, onDismiss: () -> Unit) = BlBottomSheet(line.material?.name.orEmpty(), onDismiss) { SheetBody {
    val unit = line.material?.unit.orEmpty(); val here = works.filter { w -> w.moves.any { it.materialId == line.materialId } }
    here.forEach { w -> if (here.size > 1) BlOverline(w.account.title())
        w.moves.filter { it.materialId == line.materialId }.sortedWith(compareByDescending<StockMovementEntity> { it.epochDay }.thenByDescending { it.id }).forEach { m ->
            val bill = billOf[m.purchaseItemId]; val back = m.type == StockMovementType.IN_RETURN_FROM_SITE; val much = "${if (back) "−" else ""}${IndianFormat.quantity(m.quantity)} $unit"
            if (bill != null) BlNavRow(stringResource(R.string.cat_entry_bought), icon = "receipt_long", subtitle = IndianFormat.date(m.epochDay), value = much) { onDismiss(); nav.navigate(S299Purchase(bill)) }
            else Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = BlSpace.sm)) { BlText(stringResource(if (back) R.string.cat_entry_back else R.string.cat_entry_store), BlTheme.type.titleSm); BlText(listOf(IndianFormat.date(m.epochDay), m.notes).filter { it.isNotBlank() }.joinToString(" · "), BlTheme.type.bodySm, color = BlTheme.colors.onSurfaceSecondary) }
                BlText(much, BlTheme.type.monoSm) } }
        if ((w.materials.firstOrNull { it.materialId == line.materialId }?.quantity?.signum() ?: 0) > 0) BlButton(stringResource(R.string.cat_put_back), Modifier.fillMaxWidth(), style = BlButtonStyle.SECONDARY, icon = "undo") { onBack(w.account.id) }
    }
    if (line.material != null) BlNavRow(stringResource(R.string.cat_stock_page), icon = "inventory_2") { onDismiss(); nav.navigate(S178MaterialDetail(line.materialId)) }
} }

/** Floor and walls of every room: what is laid, what is planned, and what isn't in the list yet. [take] sets how far the work is to what is laid. */
@Composable
private fun AllTiles(p: TilePlan, nav: NavController, take: (() -> Unit)?) = BlCard(Modifier.fillMaxWidth(), verticalSpacing = BlSpace.xs) {
    val c = BlTheme.colors; val done = p.entries.isNotEmpty() && p.percent == 100
    BlText(stringResource(R.string.cat_tiles), BlTheme.type.titleSm, color = c.onSurfaceSecondary)
    if (p.entries.isEmpty()) BlText(stringResource(R.string.cat_tiles_hint), BlTheme.type.bodyMd) else {
        BlText(stringResource(R.string.cat_tiles_laid, IndianFormat.quantity(p.laid), IndianFormat.quantity(p.area), p.percent), BlTheme.type.bodyMd); BlProgressBar(p.percent / 100f, color = if (done) c.success else c.primary)
        TileSurface.entries.forEach { on -> val e = p.entries.filter { it.surface == on }; if (e.isNotEmpty()) BlKeyValue(on.label, stringResource(R.string.cat_tiles_of, IndianFormat.quantity(e.filter { it.status == TilePlan.LAID }.fold(BigDecimal.ZERO) { a, x -> a + x.areaSqFt }), IndianFormat.quantity(e.fold(BigDecimal.ZERO) { a, x -> a + x.areaSqFt }))) }
        if (done) BlText(stringResource(R.string.cat_tiles_done), BlTheme.type.bodyMd, color = c.success)
        if (take != null) BlButton(stringResource(R.string.cat_tiles_take, p.percent), Modifier.fillMaxWidth(), style = BlButtonStyle.SECONDARY, icon = "trending_up", onClick = take)
        BlDivider()
        p.entries.forEach { e -> BlNavRow(stringResource(R.string.cat_tiles_place, e.roomName, e.surface.label), subtitle = stringResource(R.string.cat_tiles_size, IndianFormat.quantity(e.areaSqFt), e.boxes), value = e.status) { nav.navigate(S172AddTileRoomEntry(e.id)) } }
    }
    if (p.missing.isNotEmpty()) {
        BlDivider(); BlText(stringResource(R.string.cat_tiles_missing), BlTheme.type.bodySm, color = c.warning)
        p.missing.forEach { (r, on) -> BlNavRow(stringResource(R.string.cat_tiles_place, r.name, on.label), icon = "add") { nav.navigate(S172AddTileRoomEntry(roomId = r.id, surface = on.name)) } }
    }
    BlButton(stringResource(R.string.cat_tiles_add), Modifier.fillMaxWidth(), style = BlButtonStyle.SECONDARY, icon = "add") { nav.navigate(S172AddTileRoomEntry()) }
    if (p.entries.isNotEmpty()) BlNavRow(stringResource(R.string.cat_tiles_list), icon = "grid_view", subtitle = stringResource(R.string.cat_tiles_list_hint)) { nav.navigate(S167RoomByRoomTileSchedule) }
}

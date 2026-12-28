package com.buildledger.feature.tiles

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import androidx.navigation.toRoute
import com.buildledger.core.calculations.TileReference
import com.buildledger.core.common.Outcome
import com.buildledger.core.common.TimeSource
import com.buildledger.core.data.repo.MaterialRepository
import com.buildledger.core.data.repo.tileMaterialName
import com.buildledger.core.data.repo.ProjectRepository
import com.buildledger.core.data.repo.SiteRepository
import com.buildledger.core.data.repo.StockLevel
import com.buildledger.core.database.entity.ChecklistItemEntity
import com.buildledger.core.database.entity.MaterialEntity
import com.buildledger.core.database.entity.PurchaseEntity
import com.buildledger.core.database.entity.PurchaseItemEntity
import com.buildledger.core.database.entity.RoomEntity
import com.buildledger.core.database.entity.StockMovementEntity
import com.buildledger.core.database.entity.TileBatchEntity
import com.buildledger.core.database.entity.TileCatalogEntity
import com.buildledger.core.database.entity.TileRoomEntryEntity
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BlMessages
import com.buildledger.core.designsystem.component.BadgeTone
import com.buildledger.core.designsystem.component.BlBadge
import com.buildledger.core.designsystem.component.BlBottomSheet
import com.buildledger.core.designsystem.component.BlButton
import com.buildledger.core.designsystem.component.BlButtonStyle
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlConfirmDialog
import com.buildledger.core.designsystem.component.BlDateField
import com.buildledger.core.designsystem.component.BlDivider
import com.buildledger.core.designsystem.component.BlDropdown
import com.buildledger.core.designsystem.component.BlEmptyState
import com.buildledger.core.designsystem.component.BlIcon
import com.buildledger.core.designsystem.component.BlIconButton
import com.buildledger.core.designsystem.component.BlKeyValue
import com.buildledger.core.designsystem.component.BlListScreen
import com.buildledger.core.designsystem.component.BlNavRow
import com.buildledger.core.designsystem.component.BlOverline
import com.buildledger.core.designsystem.component.BlScreen
import com.buildledger.core.designsystem.component.BlSegmented
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.designsystem.component.BlTextField
import com.buildledger.core.designsystem.component.FieldStyle
import com.buildledger.core.designsystem.component.blClickable
import com.buildledger.core.designsystem.component.blToggleable
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import com.buildledger.core.model.StockMovementType
import com.buildledger.core.model.TileSurface
import com.buildledger.core.navigation.S157FloorTileCalculator
import com.buildledger.core.navigation.S158WallTileCalculator
import com.buildledger.core.navigation.S159SkirtingTileCalculator
import com.buildledger.core.navigation.S162TileAdhesiveGrout
import com.buildledger.core.navigation.S163GraniteMarble
import com.buildledger.core.navigation.S164WoodenLaminateFloor
import com.buildledger.core.navigation.S165ParkingPaverBlocks
import com.buildledger.core.navigation.S166StaircaseGranite
import com.buildledger.core.navigation.S167RoomByRoomTileSchedule
import com.buildledger.core.navigation.S168TileCostBreakdown
import com.buildledger.core.navigation.S169StandardTileSizes
import com.buildledger.core.navigation.S170TilePatternPreview
import com.buildledger.core.navigation.S171TilingSiteChecklist
import com.buildledger.core.navigation.S172AddTileRoomEntry
import com.buildledger.core.navigation.S173TileDeliveryBreakage
import com.buildledger.core.navigation.S174FilterTileSchedule
import com.buildledger.core.navigation.S179RecordMaterialPurchase
import com.buildledger.core.ui.Storing
import com.buildledger.core.ui.inr
import com.buildledger.core.ui.rememberOpen
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.time.LocalDate
import javax.inject.Inject

data class ScheduleRow(val entry: TileRoomEntryEntity, val tile: TileCatalogEntity?) {
    val estTileCost: Money get() = tile?.let { TileMath.tileCost(entry.boxes, Money(it.ratePerBoxPaise)) } ?: Money.ZERO
    val estLabour: Money get() = TileMath.labourCost(entry.areaSqFt, Money(entry.laborRatePerSqFtPaise))
}

/** Stock and actual purchases for one catalogue tile, through its inventory material (tile purchases are material purchases). */
data class TileStock(val tile: TileCatalogEntity, val material: MaterialEntity?, val stock: StockLevel?, val actualPurchased: Money)

data class TilesState(
    val loaded: Boolean = false,
    val projectId: Long = 0,
    val projectName: String = "",
    val rows: List<ScheduleRow> = emptyList(),
    val tiles: List<TileCatalogEntity> = emptyList(),
    val batches: List<TileBatchEntity> = emptyList(),
    val rooms: List<RoomEntity> = emptyList(),
    val stock: List<TileStock> = emptyList(),
    val checklist: List<ChecklistItemEntity> = emptyList(),
) {
    val totalArea: BigDecimal get() = rows.fold(BigDecimal.ZERO) { a, r -> a + r.entry.areaSqFt }
    val totalBoxes: Int get() = rows.sumOf { it.entry.boxes }
    val estTileCost: Money get() = rows.fold(Money.ZERO) { a, r -> a + r.estTileCost }
    val estLabour: Money get() = rows.fold(Money.ZERO) { a, r -> a + r.estLabour }
    val actualTilePurchases: Money get() = stock.fold(Money.ZERO) { a, s -> a + s.actualPurchased }
}

val TILING_CHECKLIST = listOf(
    "Bathroom waterproofing ponding test passed (48h)", "Floor level & door sill height marked", "Same batch/shade code verified on all boxes",
    "Tiles soaked / back-buttered as per manufacturer", "Spacers and levelling clips available", "Expansion gaps planned at walls",
    "Slope to drain checked in wet areas", "Grout colour approved",
)

@HiltViewModel
class TilesViewModel @Inject constructor(
    val handle: SavedStateHandle,
    private val projects: ProjectRepository,
    private val materials: MaterialRepository,
    private val site: SiteRepository,
    private val time: TimeSource,
) : ViewModel() {
    private val storing = Storing()
    val today: LocalDate get() = time.today()
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)

    @OptIn(ExperimentalCoroutinesApi::class)
    val state = projects.observeActiveProject().flatMapLatest { p ->
        val pid = p?.id ?: 0L
        if (pid == 0L) flowOf(TilesState(loaded = true))
        else combine(
            combine(materials.observeTileEntries(pid), materials.observeTiles(), materials.observeBatches(pid)) { e, t, b -> Triple(e, t, b) },
            projects.observeProjectRooms(pid),
            combine(materials.observeMaterials(pid), materials.observeStock(pid)) { m, s -> m to s },
            combine(materials.observePurchases(pid), materials.observeProjectItems(pid)) { pu, it -> pu to it },
            site.observeChecklist(pid, "tiling"),
        ) { (entries, tiles, batches), rooms, (mats, stock), (purchases, items), checklist ->
            TilesState(true, pid, p!!.name, entries.map { e -> ScheduleRow(e, tiles.firstOrNull { it.id == e.tileId }) }, tiles, batches, rooms,
                tiles.map { t ->
                    val m = mats.firstOrNull { it.name.equals(tileMaterialName(t.name, t.lengthMm, t.widthMm), true) }
                    val delivered = purchases.filter { !it.isPurchaseOrder }.map { it.id }.toSet()
                    val bought = items.filter { m != null && it.materialId == m.id && it.purchaseId in delivered }.fold(Money.ZERO) { a, i -> a + Money(i.ratePaise).times(i.quantity) }
                    TileStock(t, m, stock.firstOrNull { it.material.id == m?.id }, bought)
                }, checklist)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TilesState())

    fun ensureChecklist() = viewModelScope.launch { state.value.projectId.takeIf { it > 0 }?.let { site.ensureChecklist(it, "tiling", TILING_CHECKLIST) } }
    fun toggle(i: ChecklistItemEntity, checked: Boolean) = viewModelScope.launch { site.toggleChecklist(i, checked) }
    fun addChecklistItem(text: String) = viewModelScope.launch { storing.once("addChecklistItem") { if (text.isNotBlank()) site.addChecklistItem(state.value.projectId, "tiling", text, state.value.checklist.size) } }

    fun saveTile(t: TileCatalogEntity, done: (Outcome<Long>) -> Unit) = viewModelScope.launch { storing.once("saveTile") { done(materials.saveTile(t)) } }
    fun saveEntry(e: TileRoomEntryEntity, done: (Outcome<Long>) -> Unit) = viewModelScope.launch { storing.once("saveEntry") { done(materials.saveTileEntry(e.copy(projectId = state.value.projectId))) } }
    fun deleteEntry(e: TileRoomEntryEntity, then: () -> Unit) = viewModelScope.launch { materials.deleteTileEntry(e); then() }
    suspend fun entry(id: Long) = materials.tileEntry(id)

    /** Ensures the inventory material for a catalogue tile (unit: box), so its purchases and stock are tracked once. */
    fun tileMaterial(t: TileCatalogEntity, then: (Long) -> Unit) = viewModelScope.launch {
        val pid = state.value.projectId
        val name = tileMaterialName(t.name, t.lengthMm, t.widthMm)
        val existing = materials.materialByName(pid, name)
        val id = existing?.id ?: (materials.saveMaterial(MaterialEntity(projectId = pid, name = name, category = "Tiles", unit = "box",
            defaultRatePaise = t.ratePerBoxPaise, createdAt = 0, updatedAt = 0)) as? Outcome.Success)?.value
        if (id != null) then(id) else messages.tryEmit("Couldn't set up the tile material")
    }

    /** 173: records a delivery lot (batch/shade). Broken boxes become OUT_DAMAGED stock movements — stock only, never cost. */
    fun saveBatch(b: TileBatchEntity, tile: TileCatalogEntity, done: (Outcome<Long>) -> Unit) = viewModelScope.launch { storing.once("saveBatch") {
        val r = materials.saveBatch(b.copy(projectId = state.value.projectId))
        if (r is Outcome.Success && b.id == 0L && b.boxesBroken > 0) {
            val m = materials.materialByName(state.value.projectId, tileMaterialName(tile.name, tile.lengthMm, tile.widthMm))
            if (m != null) materials.recordMovement(StockMovementEntity(materialId = m.id, type = StockMovementType.OUT_DAMAGED, quantity = BigDecimal(b.boxesBroken),
                epochDay = b.epochDay, notes = "Broken on delivery · batch ${b.batchNumber}", createdAt = 0), state.value.projectId)
                .let { if (it is Outcome.Invalid) messages.tryEmit("Batch saved. Breakage not deducted from stock: ${it.errors.values.first()}") }
        }
        done(r)
    } }

    /** Return boxes to the supplier: stock movement only (the refund, if any, is recorded as a supplier refund payment). */
    fun returnBoxes(tile: TileCatalogEntity, boxes: Int, note: String, done: (Outcome<Long>) -> Unit) = viewModelScope.launch { storing.once("returnBoxes") {
        val m = materials.materialByName(state.value.projectId, tileMaterialName(tile.name, tile.lengthMm, tile.widthMm))
            ?: return@launch done(Outcome.Invalid("tile", "Record a purchase of this tile first"))
        done(materials.recordMovement(StockMovementEntity(materialId = m.id, type = StockMovementType.OUT_RETURN_TO_SUPPLIER, quantity = BigDecimal(boxes),
            epochDay = time.today().toEpochDay(), notes = note.ifBlank { "Returned to supplier" }, createdAt = 0), state.value.projectId))
    } }

    /** Consumption for a room: stock movement only (the purchase already counted as cost). */
    fun consume(tile: TileCatalogEntity, boxes: Int, room: String, done: (Outcome<Long>) -> Unit) = viewModelScope.launch { storing.once("consume") {
        val m = materials.materialByName(state.value.projectId, tileMaterialName(tile.name, tile.lengthMm, tile.widthMm))
            ?: return@launch done(Outcome.Invalid("tile", "Record a purchase of this tile first"))
        done(materials.recordMovement(StockMovementEntity(materialId = m.id, type = StockMovementType.OUT_CONSUMPTION, quantity = BigDecimal(boxes),
            epochDay = time.today().toEpochDay(), notes = "Laid in $room", createdAt = 0), state.value.projectId))
    } }
}

@Composable
private fun Messages(vm: TilesViewModel, snack: SnackbarHostState) { BlMessages(vm.messages, snack) }

// ---------------------------------------------------------------------------------------------------------------------
// 156 — Tiles & flooring hub

@Composable
fun TilesHubScreen(nav: NavController, vm: TilesViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val c = BlTheme.colors
    var catalogue by rememberOpen(s.tiles, ::newTile) { it.id }
    BlScreen("Tiles & flooring", loading = !s.loaded, subtitle = "${s.projectName} • ${IndianFormat.quantity(s.totalArea)} sq ft", onBack = { nav.popBackStack() },
        actions = { BlIconButton("list_alt", "Tile schedule") { nav.navigate(S167RoomByRoomTileSchedule) } }) {
        BlCard(Modifier.fillMaxWidth(), onClick = { nav.navigate(S167RoomByRoomTileSchedule) }) {
            BlOverline("Tiling estimate (${s.rows.size} room entr${if (s.rows.size == 1) "y" else "ies"})")
            Row(verticalAlignment = Alignment.Bottom) {
                BlText(IndianFormat.quantity(s.totalArea), BlTheme.type.displayLgMobile); Spacer(Modifier.width(BlSpace.sm))
                BlText("sq ft", BlTheme.type.bodyMd, color = c.onSurfaceSecondary, modifier = Modifier.weight(1f).padding(end = BlSpace.sm))
                BlText((s.estTileCost + s.estLabour).inr(), BlTheme.type.monoMd)
            }
            BlText("${s.totalBoxes} Boxes • tiles ${s.estTileCost.inr()} + labour ${s.estLabour.inr()} (estimates)", BlTheme.type.bodySm, color = c.onSurfaceSecondary)
            if (s.actualTilePurchases.isPositive) BlText("Actual tile purchases recorded: ${s.actualTilePurchases.inr()}", BlTheme.type.monoSm)
        }
        val tiles = listOf(
            Triple("grid_on", "Floor Tiles" to "2×2 & 4×2 vitrified", S157FloorTileCalculator()), Triple("view_quilt", "Wall & Dado" to "Bath & kitchen", S158WallTileCalculator()),
            Triple("border_bottom", "Skirting" to "4-inch perimeter", S159SkirtingTileCalculator()), Triple("format_color_fill", "Adhesive & Grout" to "20kg bags & epoxy", S162TileAdhesiveGrout()),
            Triple("texture", "Granite & Marble" to "Counter & molding", S163GraniteMarble()), Triple("view_day", "Wooden / SPC" to "Planks & underlay", S164WoodenLaminateFloor()),
        )
        tiles.chunked(com.buildledger.core.designsystem.component.BlWindow.columns(2, 128.dp)).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
                row.forEach { (icon, t, route) ->
                    BlCard(Modifier.weight(1f), onClick = { nav.navigate(route) }, padding = PaddingValues(BlSpace.md), verticalSpacing = 4.dp) {
                        BlIcon(icon, size = 20.dp); BlText(t.first, BlTheme.type.titleSm); BlText(t.second, BlTheme.type.bodySm, color = c.onSurfaceSecondary)
                    }
                }
            }
        }
        BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = BlSpace.md, vertical = 0.dp), verticalSpacing = 0.dp) {
            BlNavRow("Parking Paver Blocks") { nav.navigate(S165ParkingPaverBlocks()) }; BlDivider()
            BlNavRow("Staircase Granite") { nav.navigate(S166StaircaseGranite()) }; BlDivider()
            BlNavRow("Room-by-room tile schedule") { nav.navigate(S167RoomByRoomTileSchedule) }; BlDivider()
            BlNavRow("Tile cost breakdown") { nav.navigate(S168TileCostBreakdown()) }; BlDivider()
            BlNavRow("Pattern & spacers") { nav.navigate(S170TilePatternPreview) }; BlDivider()
            BlNavRow("Standard tile sizes") { nav.navigate(S169StandardTileSizes) }; BlDivider()
            BlNavRow("Site readiness checklist") { nav.navigate(S171TilingSiteChecklist) }; BlDivider()
            BlNavRow("Delivery, batches & breakage") { nav.navigate(S173TileDeliveryBreakage) }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            BlText("Tile catalogue", BlTheme.type.titleSm, Modifier.weight(1f), color = c.onSurfaceSecondary)
            BlButton("Add tile", style = BlButtonStyle.GHOST, icon = "add") { catalogue = newTile() }
        }
        if (s.tiles.isEmpty()) BlText("Add the tiles you are buying (size, pieces per box, rate) to plan boxes, shades and stock.", BlTheme.type.bodySm, color = c.onSurfaceSecondary)
        s.stock.forEach { ts ->
            BlCard(Modifier.fillMaxWidth(), onClick = { catalogue = ts.tile }, padding = PaddingValues(BlSpace.md), verticalSpacing = 4.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        BlText(ts.tile.name, BlTheme.type.titleMd)
                        BlText("${ts.tile.lengthMm}×${ts.tile.widthMm} mm • ${ts.tile.piecesPerBox} pcs/box • ${Money(ts.tile.ratePerBoxPaise).inr()}/box${if (ts.tile.finish.isNotBlank()) " • ${ts.tile.finish}" else ""}", BlTheme.type.monoSm, color = c.onSurfaceSecondary)
                    }
                    ts.stock?.let { st -> BlText("${IndianFormat.quantity(st.stock)} box in stock", BlTheme.type.monoSm, color = if (st.isLow) c.warning else c.onSurface) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
                    BlButton("Record purchase", Modifier.weight(1f), style = BlButtonStyle.SECONDARY, height = 40.dp) { vm.tileMaterial(ts.tile) { id -> nav.navigate(S179RecordMaterialPurchase(id)) } }
                    BlButton("Breakage / lots", Modifier.weight(1f), style = BlButtonStyle.OUTLINED, height = 40.dp) { nav.navigate(S173TileDeliveryBreakage) }
                }
            }
        }
    }
    catalogue?.let { t -> TileSheet(vm, t) { catalogue = null } }
}

private fun newTile() = TileCatalogEntity(name = "", lengthMm = 600, widthMm = 600, piecesPerBox = 4, createdAt = 0)

@Composable
private fun TileSheet(vm: TilesViewModel, t: TileCatalogEntity, onSaved: (Long) -> Unit = {}, onDone: () -> Unit) {
    var name by rememberSaveable { mutableStateOf(t.name) }
    var brand by rememberSaveable { mutableStateOf(t.brand) }
    var length by rememberSaveable { mutableStateOf(t.lengthMm.toString()) }
    var width by rememberSaveable { mutableStateOf(t.widthMm.toString()) }
    var pcs by rememberSaveable { mutableStateOf(t.piecesPerBox.toString()) }
    var rate by rememberSaveable { mutableStateOf(if (t.ratePerBoxPaise > 0) IndianFormat.rupees(Money(t.ratePerBoxPaise), symbol = false) else "") }
    var finish by rememberSaveable { mutableStateOf(t.finish) }
    var surface by rememberSaveable { mutableStateOf(t.surface) }
    var error by remember { mutableStateOf<String?>(null) }
    BlBottomSheet(if (t.id == 0L) "Add tile to catalogue" else "Edit tile", onDismiss = onDone) {
        Column(Modifier.padding(horizontal = BlSpace.page), verticalArrangement = Arrangement.spacedBy(BlSpace.md)) {
            BlTextField(name, { name = it }, label = "Tile name", required = true, placeholder = "e.g. Glossy vitrified ivory")
            BlTextField(brand, { brand = it }, label = "Brand", placeholder = "Optional")
            Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
                BlTextField(length, { length = it }, Modifier.weight(1f), label = "Length", suffix = "mm", style = FieldStyle.MONO, keyboardType = KeyboardType.Number)
                BlTextField(width, { width = it }, Modifier.weight(1f), label = "Width", suffix = "mm", style = FieldStyle.MONO, keyboardType = KeyboardType.Number)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
                BlTextField(pcs, { pcs = it }, Modifier.weight(1f), label = "Pieces / box", style = FieldStyle.MONO, keyboardType = KeyboardType.Number)
                BlTextField(rate, { rate = it }, Modifier.weight(1f), label = "Rate / box (₹)", style = FieldStyle.MONO, keyboardType = KeyboardType.Decimal)
            }
            BlTextField(finish, { finish = it }, label = "Finish", placeholder = "Glossy vitrified, anti-skid matte…")
            BlSegmented(TileSurface.entries.map { it to it.label }, surface, { surface = it })
            val l = length.toIntOrNull(); val w = width.toIntOrNull(); val p = pcs.toIntOrNull()
            if (l != null && w != null && p != null && l > 0 && w > 0 && p > 0) BlText("Box covers ${IndianFormat.quantity(TileMath.boxSqFt(l, w, p))} sq ft", BlTheme.type.monoSm, color = BlTheme.colors.onSurfaceSecondary)
            error?.let { BlText(it, BlTheme.type.bodySm, color = BlTheme.colors.error) }
            BlButton("Save tile", Modifier.fillMaxWidth()) {
                val m = if (rate.isBlank()) Money.ZERO else Money.parse(rate)
                if (m == null) { error = "Enter a valid rate"; return@BlButton }
                vm.saveTile(t.copy(name = name.trim(), brand = brand.trim(), lengthMm = l ?: 0, widthMm = w ?: 0, piecesPerBox = p ?: 0, ratePerBoxPaise = m.paise, finish = finish.trim(), surface = surface)) { r ->
                    when (r) { is Outcome.Success -> { onSaved(r.value); onDone() }; is Outcome.Invalid -> error = r.errors.values.first(); is Outcome.Failure -> error = r.message }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// 167 — Room-by-room schedule (+ 174 filter, 175 empty)

const val TILE_FILTER = "tiles.filter"

@Composable
fun TileScheduleScreen(nav: NavController, vm: TilesViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val c = BlTheme.colors
    // 174 writes the filter to this entry's saved state.
    val entryHandle = (androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner.current as? androidx.navigation.NavBackStackEntry)?.savedStateHandle ?: vm.handle
    val filter by entryHandle.getStateFlow(TILE_FILTER, "").collectAsStateWithLifecycle()
    val (fSurface, fFinish) = filter.split("|").let { (it.getOrNull(0) ?: "") to (it.getOrNull(1) ?: "") }
    val rows = s.rows.filter { (fSurface.isBlank() || it.entry.surface.name == fSurface) && (fFinish.isBlank() || it.tile?.finish.equals(fFinish, true)) }
    BlListScreen("Tile schedule", loading = !s.loaded, subtitle = "Total: ${IndianFormat.quantity(rows.fold(BigDecimal.ZERO) { a, r -> a + r.entry.areaSqFt })} sq ft", onBack = { nav.popBackStack() },
        actions = {
            BlIconButton("tune", "Filter schedule") { nav.navigate(S174FilterTileSchedule) }
            BlIconButton("add", "Add room", primary = true) { nav.navigate(S172AddTileRoomEntry()) }
        }) {
        if (s.loaded && s.rows.isEmpty()) item { ScheduleEmpty(nav) }
        else if (s.loaded && rows.isEmpty()) item { BlEmptyState("filter_alt_off", "No rooms match", "Change or clear the filter.", primaryAction = "Clear filter", onPrimary = { entryHandle[TILE_FILTER] = "" }) }
        items(rows, key = { it.entry.id }) { r ->
            BlCard(Modifier.fillMaxWidth(), onClick = { nav.navigate(S172AddTileRoomEntry(r.entry.id)) }, padding = PaddingValues(BlSpace.md), verticalSpacing = 4.dp) {
                Row(verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f).padding(end = BlSpace.sm)) {
                        BlText("${r.entry.roomName} — ${r.entry.surface.label}", BlTheme.type.titleMd)
                        BlText("${r.tile?.let { "${it.name} • " } ?: ""}${r.entry.boxes} boxes • ${r.entry.wastagePercent.stripTrailingZeros().toPlainString()}% wastage", BlTheme.type.monoSm, color = c.onSurfaceSecondary)
                    }
                    BlText("${IndianFormat.quantity(r.entry.areaSqFt)} sq ft", BlTheme.type.monoMd)
                }
                BlText("Estimate: tiles ${r.estTileCost.inr()} + labour ${r.estLabour.inr()}", BlTheme.type.bodySm, color = c.onSurfaceSecondary)
                BlBadge(r.entry.status, tone = if (r.entry.status == "Laid") BadgeTone.SUCCESS else BadgeTone.NEUTRAL)
            }
        }
        if (rows.isNotEmpty()) item {
            BlCard(Modifier.fillMaxWidth()) {
                BlKeyValue("Boxes required", "${rows.sumOf { it.entry.boxes }}")
                BlKeyValue("Estimated tile cost", rows.fold(Money.ZERO) { a, r -> a + r.estTileCost }.inr())
                BlKeyValue("Estimated laying labour", rows.fold(Money.ZERO) { a, r -> a + r.estLabour }.inr())
                BlKeyValue("Actual tile purchases recorded", s.actualTilePurchases.inr(), emphasis = true)
                BlText("Estimates are for planning. Actual costs come only from recorded purchases and the tiling work account, so nothing is counted twice.", BlTheme.type.bodySm, color = c.onSurfaceSecondary)
            }
        }
    }
}

@Composable
private fun ScheduleEmpty(nav: NavController) = BlEmptyState("grid_on", "No tile rooms added", "Calculate floor or wall tiles to build your room schedule.",
    primaryAction = "Calculate Floor Tiles", onPrimary = { nav.navigate(S157FloorTileCalculator()) }, secondaryAction = "Add room manually", onSecondary = { nav.navigate(S172AddTileRoomEntry()) })

/** 175 — Tile schedule empty state. */
@Composable
fun TileScheduleEmptyScreen(nav: NavController) = BlScreen("Tile schedule", subtitle = "0 rooms", onBack = { nav.popBackStack() }) { ScheduleEmpty(nav) }

/** 174 — Filter tile schedule (full screen, as designed): surface and finish; result stored on 167's entry. */
@Composable
fun TileFilterSheet(nav: NavController, vm: TilesViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val prev = nav.previousBackStackEntry?.savedStateHandle
    val current = (prev?.get<String>(TILE_FILTER) ?: "").split("|")
    var surface by rememberSaveable { mutableStateOf(current.getOrNull(0) ?: "") }
    var finish by rememberSaveable { mutableStateOf(current.getOrNull(1) ?: "") }
    BlScreen("Filter tile schedule", subtitle = "By surface & finish", onBack = { nav.popBackStack() }, bottomBar = {
        BlButton("Reset", Modifier.weight(1f), style = BlButtonStyle.SECONDARY) { prev?.set(TILE_FILTER, ""); nav.popBackStack() }
        BlButton("Apply Filters", Modifier.weight(1.4f)) { prev?.set(TILE_FILTER, if (surface.isBlank() && finish.isBlank()) "" else "$surface|$finish"); nav.popBackStack() }
    }) {
        BlDropdown(listOf("") + s.tiles.map { it.finish }.filter { it.isNotBlank() }.distinct(), finish, { it.ifBlank { "All Finishes" } }, { finish = it }, fieldLabel = "Finish Type")
        BlDropdown(listOf("") + TileSurface.entries.map { it.name }, surface, { if (it.isBlank()) "All surfaces" else TileSurface.valueOf(it).label }, { surface = it }, fieldLabel = "Surface")
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// 172 — Add / edit tile room entry

@Composable
fun AddTileRoomScreen(nav: NavController, entryId: Long, forRoom: Long = 0, forSurface: String = "", vm: TilesViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }; Messages(vm, snack)
    var original by remember { mutableStateOf<TileRoomEntryEntity?>(null) }
    var roomName by rememberSaveable { mutableStateOf("") }
    var roomId by rememberSaveable { mutableStateOf<Long?>(null) }
    var length by rememberSaveable { mutableStateOf("") }
    var width by rememberSaveable { mutableStateOf("") }
    var area by rememberSaveable { mutableStateOf("") }
    var wastage by rememberSaveable { mutableStateOf("10") }
    var labour by rememberSaveable { mutableStateOf("") }
    var surface by rememberSaveable { mutableStateOf(TileSurface.entries.firstOrNull { it.name == forSurface } ?: TileSurface.FLOOR) }
    var tileId by rememberSaveable { mutableStateOf<Long?>(null) }
    var addingTile by rememberSaveable { mutableStateOf(false) }
    var status by rememberSaveable { mutableStateOf("Planned") }
    var errors by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var confirmDelete by remember { mutableStateOf(false) }
    // Values from a tile calculator ("Add to Tile Schedule") arrive as calc.prefill on this entry.
    val prefill by (nav.currentBackStackEntry?.savedStateHandle?.getStateFlow<String?>("calc.prefill", null) ?: kotlinx.coroutines.flow.MutableStateFlow(null)).collectAsStateWithLifecycle()
    LaunchedEffect(prefill) {
        val p = prefill ?: return@LaunchedEffect
        val m = runCatching { kotlinx.serialization.json.Json.decodeFromString<Map<String, String>>(p) }.getOrDefault(emptyMap())
        m["area"]?.let { area = it }; m["wastage"]?.let { wastage = it }; m["surface"]?.let { v -> runCatching { surface = TileSurface.valueOf(v) } }
        m["roomName"]?.let { roomName = it }; m["roomId"]?.toLongOrNull()?.let { roomId = it }
        nav.currentBackStackEntry?.savedStateHandle?.set("calc.prefill", null)
    }
    var loaded by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(entryId) {
        if (entryId > 0) vm.entry(entryId)?.let { e ->
            original = e; if (loaded) return@let; loaded = true   // what was changed on this screen meanwhile stays
            roomName = e.roomName; roomId = e.roomId; area = e.areaSqFt.toPlainString(); wastage = e.wastagePercent.stripTrailingZeros().toPlainString()
            labour = if (e.laborRatePerSqFtPaise > 0) IndianFormat.rupees(Money(e.laborRatePerSqFtPaise), symbol = false) else ""; surface = e.surface; tileId = e.tileId; status = e.status
        }
    }
    /** Floor: the room's length and width. Wall: all four walls and their height; skirting: round the room, 4 inches high. */
    fun measure(r: RoomEntity, on: TileSurface) { val l = r.lengthFt; val w = r.widthFt; val round = if (l != null && w != null) (l + w) * BigDecimal(2) else null; area = ""
        when (on) { TileSurface.FLOOR -> { length = l?.toPlainString().orEmpty(); width = w?.toPlainString().orEmpty() }; TileSurface.WALL -> { length = round?.toPlainString().orEmpty(); width = r.heightFt?.toPlainString().orEmpty() }
            TileSurface.SKIRTING -> { length = round?.toPlainString().orEmpty(); width = "0.33" }; TileSurface.STAIRCASE -> { length = ""; width = "" } } }
    // Opened for one room from the list of all tiles (298).
    var opened by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(s.rooms) { if (!opened && entryId == 0L) s.rooms.firstOrNull { it.id == forRoom }?.let { r -> opened = true; roomId = r.id; roomName = r.name; measure(r, surface) } }
    val tile = s.tiles.firstOrNull { it.id == tileId }
    val l = length.replace(",", "").toBigDecimalOrNull(); val w = width.replace(",", "").toBigDecimalOrNull()
    val areaValue = area.replace(",", "").toBigDecimalOrNull() ?: if (l != null && w != null) l * w else null
    // Blank wastage means 0%; anything else must be a valid number (shown as a field error, never silently 0).
    val wastageValue = if (wastage.isBlank()) BigDecimal.ZERO else wastage.replace(",", "").trim().toBigDecimalOrNull()
    val boxes = if (tile != null && wastageValue != null && areaValue != null && areaValue.signum() > 0 && tile.piecesPerBox > 0)
        TileMath.boxes(areaValue, wastageValue, TileMath.boxSqFt(tile.lengthMm, tile.widthMm, tile.piecesPerBox)) else null
    val c = BlTheme.colors
    BlScreen(if (entryId > 0) "Edit room entry" else "Add room to schedule", subtitle = s.projectName, onBack = { nav.popBackStack() }, snackbar = snack, bottomBar = {
        if (original != null) BlButton("Delete", Modifier.weight(1f), style = BlButtonStyle.OUTLINED) { confirmDelete = true }
        BlButton("Save Room", Modifier.weight(if (original != null) 1.4f else 1f)) {
            val labourRate = if (labour.isBlank()) Money.ZERO else Money.parse(labour)
            errors = buildMap {
                if (roomName.isBlank()) put("room", "Enter or pick the room")
                if (areaValue == null || areaValue.signum() <= 0) put("area", "Enter the area, or length and width")
                if (labourRate == null) put("labour", "Enter a valid labour rate")
                if (wastageValue == null || wastageValue.signum() < 0 || wastageValue > BigDecimal(30)) put("wastage", "Enter wastage between 0% and 30%")
                if (tile == null) put("tile", "Choose the tile (add it to the catalogue first)")
            }
            if (errors.isNotEmpty()) return@BlButton
            vm.saveEntry((original ?: TileRoomEntryEntity(projectId = 0, roomName = "", surface = surface, areaSqFt = BigDecimal.ZERO, wastagePercent = BigDecimal.ZERO, boxes = 0, createdAt = 0)).copy(
                roomName = roomName.trim(), roomId = roomId, surface = surface, tileId = tile!!.id, areaSqFt = areaValue!!, wastagePercent = wastageValue!!, boxes = boxes ?: 0,
                laborRatePerSqFtPaise = labourRate!!.paise, status = status)) { r ->
                when (r) { is Outcome.Success -> nav.popBackStack(); is Outcome.Invalid -> errors = r.errors; is Outcome.Failure -> errors = mapOf("room" to r.message) }
            }
        }
    }) {
        if (s.rooms.isNotEmpty()) BlDropdown(listOf<RoomEntity?>(null) + s.rooms, s.rooms.firstOrNull { it.id == roomId }, { it?.name ?: "Other / not in project rooms" }, { r ->
            roomId = r?.id; if (r != null) { roomName = r.name; measure(r, surface) }
        }, fieldLabel = "Project room", placeholder = "Choose a room")
        BlTextField(roomName, { roomName = it; errors = errors - "room" }, label = "Room Name", required = true, placeholder = "e.g. Balcony", error = errors["room"])
        BlSegmented(TileSurface.entries.map { it to it.label }, surface, { on -> if (on != surface) { surface = on; s.rooms.firstOrNull { it.id == roomId }?.takeIf { entryId == 0L }?.let { measure(it, on) } } })
        val wall = surface == TileSurface.WALL || surface == TileSurface.SKIRTING
        Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
            BlTextField(length, { length = it; area = "" }, Modifier.weight(1f), label = if (wall) stringResource(R.string.tile_all_walls) else "Length (ft)", style = FieldStyle.MONO, keyboardType = KeyboardType.Decimal, placeholder = "12.0")
            BlTextField(width, { width = it; area = "" }, Modifier.weight(1f), label = if (wall) stringResource(R.string.tile_height) else "Width (ft)", style = FieldStyle.MONO, keyboardType = KeyboardType.Decimal, placeholder = "5.0")
        }
        BlTextField(area.ifBlank { areaValue?.let { IndianFormat.quantity(it) } ?: "" }, { area = it; errors = errors - "area" }, label = "Area to tile", suffix = "sq ft", style = FieldStyle.MONO,
            keyboardType = KeyboardType.Decimal, error = errors["area"])
        if (surface == TileSurface.WALL) BlText(stringResource(R.string.tile_wall_hint), BlTheme.type.bodySm, color = c.onSurfaceSecondary)
        BlDropdown(s.tiles, tile, { "${it.name} (${it.lengthMm}×${it.widthMm} mm)" }, { tileId = it.id; errors = errors - "tile" }, fieldLabel = "Tile", required = true, error = errors["tile"],
            placeholder = if (s.tiles.isEmpty()) "No tiles in catalogue yet" else "Choose tile")
        BlButton(stringResource(R.string.tile_new), Modifier.fillMaxWidth(), style = BlButtonStyle.SECONDARY, icon = "add") { addingTile = true }
        Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
            BlTextField(wastage, { wastage = it; errors = errors - "wastage" }, Modifier.weight(1f), label = "Wastage", suffix = "%", style = FieldStyle.MONO, keyboardType = KeyboardType.Decimal,
                error = errors["wastage"] ?: if (wastage.isNotBlank() && wastageValue == null) "Enter a number, e.g. 10" else null)
            BlTextField(labour, { labour = it; errors = errors - "labour" }, Modifier.weight(1f), label = "Labour (₹/sq ft)", style = FieldStyle.MONO, keyboardType = KeyboardType.Decimal, error = errors["labour"])
        }
        BlDropdown(listOf("Planned", "Material on site", "In progress", "Laid"), status, { it }, { status = it }, fieldLabel = "Status")
        BlCard(Modifier.fillMaxWidth()) {
            BlKeyValue("Boxes required", boxes?.toString() ?: "—", emphasis = true)
            tile?.let { t -> boxes?.let { b -> BlKeyValue("Estimated tile cost", TileMath.tileCost(b, Money(t.ratePerBoxPaise)).inr()) } }
            areaValue?.let { a -> Money.parse(labour)?.let { BlKeyValue("Estimated labour", TileMath.labourCost(a, it).inr()) } }
            BlText("Boxes = ceil(area × (1 + wastage%) ÷ box coverage). Estimates only — not recorded as expenses.", BlTheme.type.bodySm, color = c.onSurfaceSecondary)
        }
    }
    // The tile that was just added is the one meant.
    if (addingTile) TileSheet(vm, newTile().copy(surface = surface), onSaved = { tileId = it; errors = errors - "tile" }) { addingTile = false }
    if (confirmDelete && original != null) BlConfirmDialog("Remove ${original!!.roomName}?", "The room is removed from the tile schedule. Purchases and stock are not affected.", "Remove",
        onConfirm = { confirmDelete = false; vm.deleteEntry(original!!) { nav.popBackStack() } }, onDismiss = { confirmDelete = false })
}

// ---------------------------------------------------------------------------------------------------------------------
// 169 — Standard tile sizes, 170 — pattern preview, 171 — checklist

@Composable
fun StandardTileSizesScreen(nav: NavController) {
    val c = BlTheme.colors
    BlListScreen("Tile size presets", subtitle = "Coverage per box", onBack = { nav.popBackStack() }) {
        items(TileReference.sizes, key = { it.key }) { t ->
            BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(BlSpace.md), verticalSpacing = 2.dp) {
                Row { BlText(t.label, BlTheme.type.titleMd, Modifier.weight(1f).padding(end = BlSpace.sm)); BlText("${t.piecesPerBox} pcs / ${IndianFormat.quantity(t.boxSqFt)} sq ft", BlTheme.type.monoSm) }
                BlText("${t.lengthMm} × ${t.widthMm} mm • ${IndianFormat.quantity(t.tileSqFt, 3)} sq ft per tile", BlTheme.type.monoSm, color = c.onSurfaceSecondary)
            }
        }
        item { BlText("Pieces per box vary by brand; check the box label and use your catalogue entry for exact planning.", BlTheme.type.bodySm, color = c.onSurfaceMuted) }
    }
}

@Composable
fun TilePatternPreviewScreen(nav: NavController) {
    val patterns = TileReference.patterns
    var pattern by rememberSaveable { mutableStateOf(patterns.first().key) }
    var spacer by rememberSaveable { mutableStateOf("2") }
    var sizeKey by rememberSaveable { mutableStateOf(TileReference.sizes.first().key) }
    val p = patterns.first { it.key == pattern }
    val tileSize = TileReference.sizes.first { it.key == sizeKey }
    val c = BlTheme.colors
    val joint = spacer.toFloatOrNull()?.coerceIn(0f, 10f) ?: 2f
    BlScreen("Pattern & spacers", subtitle = "${spacer} mm joint", onBack = { nav.popBackStack() }) {
        BlDropdown(patterns, p, { "${it.label} (${it.wastagePercent.stripTrailingZeros().toPlainString()}% wastage)" }, { pattern = it.key }, fieldLabel = "Laying pattern")
        BlDropdown(TileReference.sizes, tileSize, { it.label }, { sizeKey = it.key }, fieldLabel = "Tile size")
        BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(BlSpace.md)) {
            BlOverline("${p.label} (${p.wastagePercent.stripTrailingZeros().toPlainString()}% wastage)")
            Canvas(Modifier.fillMaxWidth().aspectRatio(1.4f)) {
                val tileW = size.width / 6f
                val tileH = tileW * tileSize.widthMm / tileSize.lengthMm
                val gap = joint * 1.5f
                val stroke = Stroke(1.dp.toPx())
                clipRect {
                    drawRect(c.surfaceElevated)
                    if (p.key.contains("DIAGONAL")) rotate(45f) {
                        var y = -size.height; while (y < size.height * 2) { var x = -size.width; while (x < size.width * 2) { drawRect(c.onSurfaceSecondary, Offset(x, y), Size(tileW - gap, tileW - gap), style = stroke); x += tileW }; y += tileW }
                    } else if (p.key.contains("HERRINGBONE")) {
                        val longS = tileW; val shortS = tileW / 3
                        var row = 0; var y = -longS
                        while (y < size.height + longS) {
                            var x = -longS + (row % 2) * shortS
                            while (x < size.width + longS) {
                                drawRect(c.onSurfaceSecondary, Offset(x, y), Size(longS - gap, shortS - gap), style = stroke)
                                drawRect(c.onSurfaceSecondary, Offset(x + longS - shortS, y + shortS), Size(shortS - gap, longS - gap), style = stroke)
                                x += longS + shortS
                            }
                            y += shortS * 2; row++
                        }
                    } else {
                        val brick = p.key.contains("BRICK") || p.key.contains("OFFSET")
                        var row = 0; var y = 0f
                        while (y < size.height) {
                            var x = if (brick && row % 2 == 1) -tileW / 2 else 0f
                            while (x < size.width) { drawRect(c.onSurfaceSecondary, Offset(x, y), Size(tileW - gap, tileH - gap), style = stroke); x += tileW }
                            y += tileH; row++
                        }
                    }
                }
            }
            BlText("Preview for layout only; not to scale.", BlTheme.type.bodySm, color = c.onSurfaceMuted)
        }
        BlTextField(spacer, { spacer = it }, label = "Spacer thickness", suffix = "mm", style = FieldStyle.MONO, keyboardType = KeyboardType.Decimal)
        BlText("Use this pattern's wastage (${p.wastagePercent.stripTrailingZeros().toPlainString()}%) in the floor tile calculator and the tile schedule.", BlTheme.type.bodySm, color = c.onSurfaceSecondary)
    }
}

@Composable
fun TilingChecklistScreen(nav: NavController, vm: TilesViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(s.projectId) { if (s.projectId > 0) vm.ensureChecklist() }
    var newItem by rememberSaveable { mutableStateOf("") }
    val c = BlTheme.colors
    BlListScreen("Site readiness", subtitle = "Before tile laying • ${s.checklist.count { it.checked }}/${s.checklist.size} done", onBack = { nav.popBackStack() }) {
        items(s.checklist, key = { it.id }) { item ->
            BlCard(Modifier.fillMaxWidth().blToggleable(item.checked) { vm.toggle(item, it) }, padding = PaddingValues(BlSpace.md)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BlIcon(if (item.checked) "check_box" else "check_box_outline_blank", size = 22.dp, tint = if (item.checked) c.success else c.onSurfaceSecondary, filled = item.checked)
                    Spacer(Modifier.width(BlSpace.md))
                    Column(Modifier.weight(1f)) {
                        BlText(item.item, BlTheme.type.bodyMd)
                        item.checkedEpochDay?.let { BlText("Checked ${IndianFormat.date(it)}", BlTheme.type.monoSm, color = c.onSurfaceSecondary) }
                    }
                }
            }
        }
        item {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
                BlTextField(newItem, { newItem = it }, Modifier.weight(1f), label = "Add check", placeholder = "e.g. Skirting height agreed")
                BlIconButton("add", "Add check", primary = true, enabled = newItem.isNotBlank()) { vm.addChecklistItem(newItem); newItem = "" }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// 173 — Delivery lots, shade/batch and breakage

@Composable
fun TileDeliveryScreen(nav: NavController, vm: TilesViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }; Messages(vm, snack)
    var addFor by rememberOpen(s.tiles) { it.id }
    var chooseTile by remember { mutableStateOf(false) }
    var returnFor by rememberOpen(s.tiles) { it.id }
    val c = BlTheme.colors
    BlListScreen("Breakage log", loading = !s.loaded, subtitle = "Delivery inspection", onBack = { nav.popBackStack() }, snackbar = snack,
        actions = { BlIconButton("add", "Log delivery lot", primary = true) { if (s.tiles.size == 1) addFor = s.tiles.first() else chooseTile = true } }) {
        if (s.loaded && s.batches.isEmpty()) item {
            BlEmptyState("local_shipping", "No delivery lots logged", "Log each lot's batch and shade code and any broken tiles at delivery. Breakage is deducted from stock, not added as cost.",
                primaryAction = if (s.tiles.isEmpty()) null else "Log delivery lot", onPrimary = { chooseTile = true })
        }
        items(s.batches, key = { it.id }) { b ->
            val t = s.tiles.firstOrNull { it.id == b.tileId }
            BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(BlSpace.md), verticalSpacing = 4.dp) {
                Row(verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f).padding(end = BlSpace.sm)) {
                        BlText("Lot ${b.batchNumber}${if (b.shade.isNotBlank()) " • shade ${b.shade}" else ""} — ${t?.name ?: "Tile"}", BlTheme.type.titleMd)
                        BlText("${b.boxesReceived} boxes delivered • ${IndianFormat.date(b.epochDay)}${if (b.notes.isNotBlank()) " • ${b.notes}" else ""}", BlTheme.type.monoSm, color = c.onSurfaceSecondary)
                    }
                    BlText(if (b.boxesBroken > 0 || b.piecesBroken > 0) "${b.boxesBroken} box • ${b.piecesBroken} pcs" else "No breakage", BlTheme.type.monoSm,
                        color = if (b.boxesBroken > 0 || b.piecesBroken > 0) c.warning else c.success)
                }
            }
        }
        if (s.batches.map { it.shade }.filter { it.isNotBlank() }.distinct().size > 1) item {
            BlCard(Modifier.fillMaxWidth(), borderColor = c.warning) { BlText("More than one shade code delivered — keep shades to separate rooms.", BlTheme.type.bodySm) }
        }
        if (s.tiles.isNotEmpty()) item {
            BlText("Stock by tile", BlTheme.type.titleSm, color = c.onSurfaceSecondary)
        }
        items(s.stock, key = { "s${it.tile.id}" }) { ts ->
            val req = s.rows.filter { it.entry.tileId == ts.tile.id }.sumOf { it.entry.boxes }
            BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(BlSpace.md), verticalSpacing = 2.dp) {
                BlText(ts.tile.name, BlTheme.type.titleSm)
                BlKeyValue("Required by schedule", "$req boxes")
                BlKeyValue("Received (purchases)", "${IndianFormat.quantity(ts.stock?.received ?: BigDecimal.ZERO)} boxes")
                BlKeyValue("Laid (consumed)", "${IndianFormat.quantity(ts.stock?.consumed ?: BigDecimal.ZERO)} boxes")
                BlKeyValue("Damaged", "${IndianFormat.quantity(ts.stock?.damaged ?: BigDecimal.ZERO)} boxes")
                BlKeyValue("In stock", "${IndianFormat.quantity(ts.stock?.stock ?: BigDecimal.ZERO)} boxes", emphasis = true)
                Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
                    BlButton("Log lot", Modifier.weight(1f), style = BlButtonStyle.SECONDARY, height = 40.dp) { addFor = ts.tile }
                    BlButton("Return boxes", Modifier.weight(1f), style = BlButtonStyle.OUTLINED, height = 40.dp) { returnFor = ts.tile }
                }
            }
        }
    }
    if (chooseTile) BlBottomSheet("Which tile?", onDismiss = { chooseTile = false }) {
        Column(Modifier.padding(horizontal = BlSpace.page), verticalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
            s.tiles.forEach { t -> BlButton("${t.name} (${t.lengthMm}×${t.widthMm})", Modifier.fillMaxWidth(), style = BlButtonStyle.SECONDARY) { chooseTile = false; addFor = t } }
        }
    }
    addFor?.let { t ->
        var batch by rememberSaveable { mutableStateOf("") }; var shade by rememberSaveable { mutableStateOf("") }
        var received by rememberSaveable { mutableStateOf("") }; var brokenBoxes by rememberSaveable { mutableStateOf("0") }; var brokenPcs by rememberSaveable { mutableStateOf("0") }
        var date by rememberSaveable { mutableStateOf(vm.today) }; var note by rememberSaveable { mutableStateOf("") }; var err by remember { mutableStateOf<String?>(null) }
        BlBottomSheet("Log delivery lot — ${t.name}", onDismiss = { addFor = null }) {
            Column(Modifier.padding(horizontal = BlSpace.page), verticalArrangement = Arrangement.spacedBy(BlSpace.md)) {
                Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
                    BlTextField(batch, { batch = it }, Modifier.weight(1f), label = "Batch no.", required = true)
                    BlTextField(shade, { shade = it }, Modifier.weight(1f), label = "Shade code")
                }
                Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
                    BlTextField(received, { received = it }, Modifier.weight(1f), label = "Boxes received", style = FieldStyle.MONO, keyboardType = KeyboardType.Number)
                    BlTextField(brokenBoxes, { brokenBoxes = it }, Modifier.weight(1f), label = "Broken boxes", style = FieldStyle.MONO, keyboardType = KeyboardType.Number)
                    BlTextField(brokenPcs, { brokenPcs = it }, Modifier.weight(1f), label = "Broken pcs", style = FieldStyle.MONO, keyboardType = KeyboardType.Number)
                }
                BlDateField(date, { date = it }, label = "Delivery date", maxDate = vm.today)
                BlTextField(note, { note = it }, label = "Note", placeholder = "e.g. 2 tiles chipped at corners")
                err?.let { BlText(it, BlTheme.type.bodySm, color = BlTheme.colors.error) }
                BlButton("Save lot", Modifier.fillMaxWidth()) {
                    vm.saveBatch(TileBatchEntity(tileId = t.id, projectId = 0, batchNumber = batch.trim(), shade = shade.trim(), boxesReceived = received.toIntOrNull() ?: 0,
                        // Blank breakage means none; unreadable text becomes -1 so saveBatch rejects it.
                        boxesBroken = brokenBoxes.trim().ifBlank { "0" }.toIntOrNull() ?: -1, piecesBroken = brokenPcs.trim().ifBlank { "0" }.toIntOrNull() ?: -1, epochDay = date.toEpochDay(), notes = note.trim()), t) { r ->
                        when (r) { is Outcome.Success -> addFor = null; is Outcome.Invalid -> err = r.errors.values.first(); is Outcome.Failure -> err = r.message }
                    }
                }
                BlText("Received boxes enter stock through the supplier purchase (record it from the tiles hub). Broken boxes here are deducted from stock.", BlTheme.type.bodySm, color = BlTheme.colors.onSurfaceSecondary)
            }
        }
    }
    returnFor?.let { t ->
        var boxes by rememberSaveable { mutableStateOf("") }; var note by rememberSaveable { mutableStateOf("") }; var err by remember { mutableStateOf<String?>(null) }
        BlBottomSheet("Return boxes — ${t.name}", onDismiss = { returnFor = null }) {
            Column(Modifier.padding(horizontal = BlSpace.page), verticalArrangement = Arrangement.spacedBy(BlSpace.md)) {
                BlTextField(boxes, { boxes = it }, label = "Boxes returned", style = FieldStyle.MONO, keyboardType = KeyboardType.Number)
                BlTextField(note, { note = it }, label = "Reason", placeholder = "Excess / wrong shade")
                err?.let { BlText(it, BlTheme.type.bodySm, color = BlTheme.colors.error) }
                BlButton("Record return", Modifier.fillMaxWidth()) {
                    val n = boxes.toIntOrNull()
                    if (n == null || n <= 0) { err = "Enter the number of boxes"; return@BlButton }
                    vm.returnBoxes(t, n, note) { r -> when (r) { is Outcome.Success -> returnFor = null; is Outcome.Invalid -> err = r.errors.values.first(); is Outcome.Failure -> err = r.message } }
                }
                BlText("This reduces stock. Record any money refunded by the supplier as a refund payment on their account.", BlTheme.type.bodySm, color = BlTheme.colors.onSurfaceSecondary)
            }
        }
    }
}

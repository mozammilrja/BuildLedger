package com.buildledger.feature.projects

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import androidx.navigation.toRoute
import com.buildledger.core.common.Outcome
import com.buildledger.core.data.repo.ProjectRepository
import com.buildledger.core.database.entity.BuildingEntity
import com.buildledger.core.database.entity.FloorEntity
import com.buildledger.core.database.entity.RoomEntity
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BlButton
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlConfirmDialog
import com.buildledger.core.designsystem.component.BlDropdown
import com.buildledger.core.designsystem.component.BlEmptyState
import com.buildledger.core.designsystem.component.BlIconButton
import com.buildledger.core.designsystem.component.BlKeyValue
import com.buildledger.core.designsystem.component.BlScreen
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.designsystem.component.BlTextField
import com.buildledger.core.designsystem.component.FieldStyle
import com.buildledger.core.finance.RoomGeometry
import com.buildledger.core.model.Qty
import com.buildledger.core.navigation.S017BuildingList
import com.buildledger.core.navigation.S018AddBuilding
import com.buildledger.core.navigation.S020AddFloor
import com.buildledger.core.navigation.S023AddRoom
import com.buildledger.core.navigation.S024RoomDetails
import com.buildledger.core.ui.KeptForm
import com.buildledger.core.ui.Storing
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.math.BigDecimal
import javax.inject.Inject

/** Text form state shared by the three hierarchy forms. */
data class FormState(val fields: Map<String, String> = emptyMap(), val errors: Map<String, String> = emptyMap(), val saving: Boolean = false, val loaded: Boolean = false) {
    operator fun get(key: String) = fields[key].orEmpty()
}

abstract class SimpleFormViewModel(handle: SavedStateHandle) : ViewModel() {
    protected val storing = Storing()
    private val kept = KeptForm(handle)
    protected val _s = MutableStateFlow(FormState())
    val state: StateFlow<FormState> = _s.asStateFlow()
    fun set(key: String, value: String) = _s.update { it.copy(fields = it.fields + (key to value), errors = it.errors - key) }
    protected fun entered(key: String): String? = kept.entries?.get(key)
    protected fun load(vararg values: Pair<String, String>) {
        _s.update { it.copy(fields = it.fields + values + kept.entries?.under("").orEmpty(), loaded = true) }
        kept.keep(viewModelScope, _s) { it.fields }
    }
    protected fun fail(errors: Map<String, String>) = _s.update { it.copy(errors = errors, saving = false) }
    protected fun handle(r: Outcome<Long>, onSaved: (Long) -> Unit) = when (r) {
        is Outcome.Success -> onSaved(r.value)
        is Outcome.Invalid -> fail(r.errors)
        is Outcome.Failure -> fail(mapOf("name" to r.message))
    }

    /** Optional positive decimal; puts an error in [errs] when the text isn't a number. */
    protected fun decimal(key: String, errs: MutableMap<String, String>, feet: Boolean = false): BigDecimal? {
        val t = _s.value[key]
        if (t.isBlank()) return null
        val v = if (feet) RoomGeometry.parseFeet(t) else Qty.of(t)?.takeIf { it.signum() > 0 }
        if (v == null) errs[key] = if (feet) "Enter feet, e.g. 12.5 or 12 ft 6 in" else "Enter a number greater than 0"
        return v
    }
}

// ---------------------------------------------------------------- 018 Add / edit building

@HiltViewModel
class BuildingFormViewModel @Inject constructor(handle: SavedStateHandle, private val projects: ProjectRepository) : SimpleFormViewModel(handle) {
    private val route = handle.toRoute<S018AddBuilding>()
    val editing = route.buildingId > 0
    private var original: BuildingEntity? = null

    init {
        viewModelScope.launch {
            original = if (editing) projects.building(route.buildingId) else null
            original?.let { load("name" to it.name, "width" to it.widthFt.field(), "length" to it.lengthFt.field(), "notes" to it.notes) } ?: load()
        }
    }

    fun save(onSaved: () -> Unit) = viewModelScope.launch { storing.once("save") {
        val errs = mutableMapOf<String, String>()
        val width = decimal("width", errs, feet = true)
        val length = decimal("length", errs, feet = true)
        if (_s.value["name"].isBlank()) errs["name"] = "Enter a building or structure name"
        if (errs.isNotEmpty()) return@launch fail(errs)
        _s.update { it.copy(saving = true) }
        val s = _s.value
        val base = original ?: BuildingEntity(projectId = route.projectId, name = "", createdAt = 0, sortOrder = projects.observeBuildings(route.projectId).first().size)
        handle(projects.saveBuilding(base.copy(name = s["name"].trim(), widthFt = width, lengthFt = length, notes = s["notes"].trim()))) { onSaved() }
    } }
}

/** 018 — Add building (also edits an existing building when opened with a buildingId). */
@Composable
fun AddBuildingScreen(nav: NavController, vm: BuildingFormViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val footprint = RoomGeometry.floorArea(RoomGeometry.parseFeet(s["length"]), RoomGeometry.parseFeet(s["width"]))
    BlScreen(if (vm.editing) "Edit building" else "Add building", onBack = { nav.popBackStack() },
        bottomBar = { BlButton(if (s.saving) "Saving…" else "Save Building", Modifier.fillMaxWidth(), enabled = !s.saving && s.loaded) { vm.save { nav.popBackStack() } } }) {
        BlTextField(s["name"], { vm.set("name", it) }, label = "Building / Structure name", required = true, placeholder = "e.g. Main House, Outhouse, Garage", error = s.errors["name"])
        Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
            BlTextField(s["width"], { vm.set("width", it) }, Modifier.weight(1f), label = "Width (ft)", placeholder = "26.5", style = FieldStyle.MONO,
                keyboardType = KeyboardType.Decimal, error = s.errors["width"])
            BlTextField(s["length"], { vm.set("length", it) }, Modifier.weight(1f), label = "Length (ft)", placeholder = "53", style = FieldStyle.MONO,
                keyboardType = KeyboardType.Decimal, error = s.errors["length"])
        }
        if (footprint != null) BlText("Footprint ${footprint.sqft()} — used as the default area of each new floor", BlTheme.type.bodySm, color = BlTheme.colors.onSurfaceSecondary)
        BlTextField(s["notes"], { vm.set("notes", it) }, label = "Notes", placeholder = "Structural details or setback notes", singleLine = false, minLines = 3)
    }
}

// ---------------------------------------------------------------- 020 Add / edit floor

@HiltViewModel
class FloorFormViewModel @Inject constructor(handle: SavedStateHandle, private val projects: ProjectRepository) : SimpleFormViewModel(handle) {
    private val route = handle.toRoute<S020AddFloor>()
    val editing = route.floorId > 0
    private var original: FloorEntity? = null
    private var building: BuildingEntity? = null

    init {
        viewModelScope.launch {
            building = projects.building(route.buildingId)
            original = if (editing) projects.floor(route.floorId) else null
            val o = original
            if (o != null) load("name" to o.name, "area" to o.areaSqFt.field(), "height" to o.ceilingHeightFt.field())
            else load("area" to RoomGeometry.floorArea(building?.lengthFt, building?.widthFt).field())
        }
    }

    fun save(onSaved: () -> Unit) = viewModelScope.launch { storing.once("save") {
        val errs = mutableMapOf<String, String>()
        val area = decimal("area", errs)
        val height = decimal("height", errs, feet = true)
        if (_s.value["name"].isBlank()) errs["name"] = "Enter a floor name"
        val b = building ?: return@launch fail(mapOf("name" to "This building no longer exists"))
        if (errs.isNotEmpty()) return@launch fail(errs)
        _s.update { it.copy(saving = true) }
        val existing = projects.observeFloors(b.id).first()
        val base = original ?: FloorEntity(buildingId = b.id, name = "", level = (existing.maxOfOrNull { it.level } ?: -1) + 1, createdAt = 0)
        handle(projects.saveFloor(base.copy(name = _s.value["name"].trim(), areaSqFt = area, ceilingHeightFt = height), b.projectId)) { onSaved() }
    } }
}

/** 020 — Add floor (also edits a floor when opened with a floorId). */
@Composable
fun AddFloorScreen(nav: NavController, vm: FloorFormViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    BlScreen(if (vm.editing) "Edit floor" else "Add floor", onBack = { nav.popBackStack() },
        bottomBar = { BlButton(if (s.saving) "Saving…" else "Save Floor", Modifier.fillMaxWidth(), enabled = !s.saving && s.loaded) { vm.save { nav.popBackStack() } } }) {
        BlTextField(s["name"], { vm.set("name", it) }, label = "Floor name", required = true, placeholder = "e.g. Second Floor, Terrace", error = s.errors["name"])
        BlTextField(s["area"], { vm.set("area", it) }, label = "Area (sq ft)", placeholder = "1,404.5", style = FieldStyle.MONO, keyboardType = KeyboardType.Decimal, error = s.errors["area"])
        BlTextField(s["height"], { vm.set("height", it) }, label = "Ceiling height (ft)", placeholder = "10.5", style = FieldStyle.MONO, keyboardType = KeyboardType.Decimal,
            error = s.errors["height"])
    }
}

// ---------------------------------------------------------------- 023 Add / edit room

data class FloorOption(val floor: FloorEntity, val label: String)

@HiltViewModel
class RoomFormViewModel @Inject constructor(handle: SavedStateHandle, private val projects: ProjectRepository) : SimpleFormViewModel(handle) {
    private val route = handle.toRoute<S023AddRoom>()
    val editing = route.roomId > 0
    private var original: RoomEntity? = null
    private val _floors = MutableStateFlow<List<FloorOption>?>(null)
    val floors: StateFlow<List<FloorOption>?> = _floors.asStateFlow()
    val selectedFloor = MutableStateFlow<FloorOption?>(null)
    fun choose(floor: FloorOption) { selectedFloor.value = floor; set("floor", ""); set("floorId", floor.floor.id.toString()) }
    var projectId = route.projectId
        private set

    init {
        viewModelScope.launch {
            original = if (editing) projects.room(route.roomId) else null
            val floorId = original?.floorId ?: route.floorId
            if (projectId <= 0 && floorId > 0) projectId = projects.floor(floorId)?.let { projects.building(it.buildingId) }?.projectId ?: 0
            val buildings = projects.observeProjectBuildings(projectId).first()
            val options = projects.observeProjectFloors(projectId).first().map { f ->
                FloorOption(f, if (buildings.size > 1) "${f.name} · ${buildings.firstOrNull { it.id == f.buildingId }?.name.orEmpty()}" else f.name)
            }
            _floors.value = options
            val chosen = entered("floorId")?.toLongOrNull() ?: floorId
            selectedFloor.value = options.firstOrNull { it.floor.id == chosen } ?: options.singleOrNull()
            original?.let { load("name" to it.name, "length" to it.lengthFt.field(), "width" to it.widthFt.field(), "height" to it.heightFt.field(), "notes" to it.notes) } ?: load()
        }
    }

    fun save(onSaved: (Long) -> Unit) = viewModelScope.launch { storing.once("save") {
        val errs = mutableMapOf<String, String>()
        val length = decimal("length", errs, feet = true)
        val width = decimal("width", errs, feet = true)
        val height = decimal("height", errs, feet = true)
        if (_s.value["name"].isBlank()) errs["name"] = "Enter a room or area name"
        val floor = selectedFloor.value
        if (floor == null) errs["floor"] = "Choose the floor this room is on"
        if (errs.isNotEmpty() || floor == null) return@launch fail(errs)
        _s.update { it.copy(saving = true) }
        val base = original ?: RoomEntity(floorId = floor.floor.id, name = "", roomType = "", createdAt = 0)
        handle(projects.saveRoom(base.copy(floorId = floor.floor.id, name = _s.value["name"].trim(), lengthFt = length, widthFt = width, heightFt = height,
            notes = _s.value["notes"].trim()), projectId), onSaved)
    } }

    fun delete(onDone: () -> Unit) = viewModelScope.launch { original?.let { projects.deleteRoom(it) }; onDone() }
}

/** 023 — Add room (also edits or deletes a room when opened with a roomId). Height feeds the derived wall area on 024. */
@Composable
fun AddRoomScreen(nav: NavController, vm: RoomFormViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val floors by vm.floors.collectAsStateWithLifecycle()
    val floor by vm.selectedFloor.collectAsStateWithLifecycle()
    var confirmDelete by remember { mutableStateOf(false) }
    val c = BlTheme.colors
    BlScreen(if (vm.editing) "Edit room" else "Add room", onBack = { nav.popBackStack() },
        actions = { if (vm.editing) BlIconButton("delete", "Delete room") { confirmDelete = true } },
        bottomBar = if (floors?.isEmpty() == true) null else ({
            BlButton(if (s.saving) "Saving…" else "Save Room", Modifier.fillMaxWidth(), enabled = !s.saving && s.loaded) {
                vm.save { id -> if (vm.editing) nav.popBackStack() else nav.navigate(S024RoomDetails(id)) { popUpTo<S023AddRoom> { inclusive = true } } }
            }
        })) {
        if (floors?.isEmpty() == true) {
            BlEmptyState("layers", "Add a floor first", "Rooms belong to a floor. Add a building and its floors, then add rooms to them.",
                primaryAction = "Add Building", onPrimary = { nav.navigate(S017BuildingList(vm.projectId)) { popUpTo<S023AddRoom> { inclusive = true } } })
            return@BlScreen
        }
        BlTextField(s["name"], { vm.set("name", it) }, label = "Room / Area name", required = true, placeholder = "e.g. Guest Bedroom, Balcony", error = s.errors["name"])
        BlDropdown(floors.orEmpty(), floor, { it.label }, vm::choose, fieldLabel = "Floor", placeholder = "Choose floor", error = s.errors["floor"])
        Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
            BlTextField(s["length"], { vm.set("length", it) }, Modifier.weight(1f), label = "Length (ft)", placeholder = "12 ft 6 in", style = FieldStyle.MONO, error = s.errors["length"])
            BlTextField(s["width"], { vm.set("width", it) }, Modifier.weight(1f), label = "Width (ft)", placeholder = "10 ft 0 in", style = FieldStyle.MONO, error = s.errors["width"])
        }
        BlTextField(s["height"], { vm.set("height", it) }, label = "Height (ft)",
            placeholder = floor?.floor?.ceilingHeightFt?.let { "${it.field()} (floor ceiling)" } ?: "10 ft 0 in", style = FieldStyle.MONO, error = s.errors["height"])
        val length = RoomGeometry.parseFeet(s["length"])
        val width = RoomGeometry.parseFeet(s["width"])
        val g = RoomGeometry.derive(length, width, RoomGeometry.parseFeet(s["height"]) ?: floor?.floor?.ceilingHeightFt)
        val area = g.floorArea
        if (area != null) BlCard(Modifier.fillMaxWidth(), verticalSpacing = BlSpace.xs) {
            BlKeyValue("Floor area", area.sqft())
            BlKeyValue("Wall area (gross)", g.wallArea?.sqft() ?: "Add height")
            BlKeyValue("Perimeter", g.perimeter?.ft() ?: "—")
        }
        if (vm.editing) BlText("Changing the floor moves this room; its measurements stay linked.", BlTheme.type.bodySm, color = c.onSurfaceSecondary)
    }
    if (confirmDelete) BlConfirmDialog("Delete ${s["name"].ifBlank { "this room" }}?", "The room and its dimensions are removed. Measurements recorded against it are kept but no longer linked.",
        "Delete", onConfirm = { confirmDelete = false; vm.delete { if (!nav.popBackStack<S024RoomDetails>(inclusive = true)) nav.popBackStack() } }, onDismiss = { confirmDelete = false })
}


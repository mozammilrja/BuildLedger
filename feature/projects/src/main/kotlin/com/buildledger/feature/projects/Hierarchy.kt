package com.buildledger.feature.projects

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import androidx.navigation.toRoute
import com.buildledger.core.data.repo.FinanceRepository
import com.buildledger.core.data.repo.ProjectRepository
import com.buildledger.core.database.dao.BuildingWithCounts
import com.buildledger.core.database.entity.BuildingEntity
import com.buildledger.core.database.entity.FloorEntity
import com.buildledger.core.database.entity.ProjectEntity
import com.buildledger.core.database.entity.RoomEntity
import com.buildledger.core.database.entity.WorkAccountEntity
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlDivider
import com.buildledger.core.designsystem.component.BlEmptyState
import com.buildledger.core.designsystem.component.BlIconButton
import com.buildledger.core.designsystem.component.BlKeyValue
import com.buildledger.core.designsystem.component.BlListCard
import com.buildledger.core.designsystem.component.BlListScreen
import com.buildledger.core.designsystem.component.BlScreen
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.finance.AccountSummary
import com.buildledger.core.finance.RoomGeometry
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import com.buildledger.core.model.PricingMethod
import com.buildledger.core.model.sumOfMoney
import com.buildledger.core.navigation.S017BuildingList
import com.buildledger.core.navigation.S018AddBuilding
import com.buildledger.core.navigation.S019FloorList
import com.buildledger.core.navigation.S020AddFloor
import com.buildledger.core.navigation.S021FloorDetails
import com.buildledger.core.navigation.S022RoomList
import com.buildledger.core.navigation.S023AddRoom
import com.buildledger.core.navigation.S024RoomDetails
import com.buildledger.core.navigation.S031WorkOverview
import com.buildledger.core.ui.inr
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

private fun <T> ViewModel.hold(flow: Flow<T?>): StateFlow<T?> = flow.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

// ---------------------------------------------------------------- 017 Buildings

data class BuildingRow(val building: BuildingEntity, val counts: BuildingWithCounts?)
data class BuildingsState(val project: ProjectEntity, val rows: List<BuildingRow>)

@HiltViewModel
class BuildingsViewModel @Inject constructor(handle: SavedStateHandle, projects: ProjectRepository) : ViewModel() {
    val projectId = handle.toRoute<S017BuildingList>().projectId
    val state = hold(combine(projects.observeProject(projectId), projects.observeProjectBuildings(projectId), projects.observeBuildings(projectId)) { p, b, counts ->
        p?.let { BuildingsState(it, b.map { e -> BuildingRow(e, counts.firstOrNull { it.id == e.id }) }) }
    })
}

/** 017 — Building list. */
@Composable
fun BuildingListScreen(nav: NavController, vm: BuildingsViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    BlListScreen("Buildings", loading = s == null, mayBeGone = true, subtitle = s?.project?.name, onBack = { nav.popBackStack() },
        actions = { PillAction("Add") { nav.navigate(S018AddBuilding(vm.projectId)) } }) {
        val rows = s?.rows
        if (rows != null && rows.isEmpty()) item {
            BlEmptyState("domain", "No buildings yet", "Add the main house and any other structure (outhouse, boundary wall, garage) to organise floors and rooms.",
                primaryAction = "Add Building", onPrimary = { nav.navigate(S018AddBuilding(vm.projectId)) })
        }
        items(rows.orEmpty(), key = { it.building.id }) { r ->
            val b = r.building
            val floors = r.counts?.floorCount ?: 0
            val footprint = RoomGeometry.floorArea(b.lengthFt, b.widthFt)
            val subtitle = if (floors == 0) listOf(b.buildingType, b.notes.lineSequence().firstOrNull().orEmpty()).filter { it.isNotBlank() }.joinToString(" · ")
            else listOfNotNull("$floors Floor${if (floors == 1) "" else "s"}", "${r.counts?.roomCount ?: 0} Rooms", footprint?.let { "${it.sqft()}/floor" }).joinToString(" · ")
            BlListCard(b.name, subtitle = subtitle.ifBlank { null }, onClick = { nav.navigate(S019FloorList(b.id)) })
        }
    }
}

// ---------------------------------------------------------------- 019 Floors

data class FloorRow(val floor: FloorEntity, val rooms: Int, val accounts: Int)
data class FloorsState(val building: BuildingEntity, val rows: List<FloorRow>)

@HiltViewModel
class FloorsViewModel @Inject constructor(handle: SavedStateHandle, projects: ProjectRepository) : ViewModel() {
    val buildingId = handle.toRoute<S019FloorList>().buildingId
    @OptIn(ExperimentalCoroutinesApi::class)
    val state = hold(projects.observeBuilding(buildingId).flatMapLatest { b ->
        if (b == null) flowOf(null)
        else combine(projects.observeFloors(buildingId), projects.observeProjectFloors(b.projectId), projects.observeAccounts(b.projectId)) { counts, floors, accounts ->
            FloorsState(b, counts.mapNotNull { fc -> floors.firstOrNull { it.id == fc.id }?.let { FloorRow(it, fc.roomCount, accounts.count { a -> a.floorId == fc.id }) } })
        }
    })
}

/** 019 — Floor list for a building. */
@Composable
fun FloorListScreen(nav: NavController, vm: FloorsViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    BlListScreen("Floors", loading = s == null, mayBeGone = true, subtitle = s?.building?.name, onBack = { nav.popBackStack() },
        actions = {
            s?.building?.let { b -> BlIconButton("edit", "Edit building") { nav.navigate(S018AddBuilding(b.projectId, b.id)) } }
            PillAction("Add") { nav.navigate(S020AddFloor(vm.buildingId)) }
        }) {
        val rows = s?.rows
        if (rows != null && rows.isEmpty()) item {
            BlEmptyState("layers", "No floors yet", "Add each floor (Ground, First, Terrace) to track its rooms and the work done on it.",
                primaryAction = "Add Floor", onPrimary = { nav.navigate(S020AddFloor(vm.buildingId)) })
        }
        items(rows.orEmpty(), key = { it.floor.id }) { r ->
            val sub = listOfNotNull(r.floor.areaSqFt?.sqft(), "${r.rooms} Room${if (r.rooms == 1) "" else "s"}", "${r.accounts} Work account${if (r.accounts == 1) "" else "s"}").joinToString(" · ")
            BlListCard(r.floor.name, subtitle = sub, onClick = { nav.navigate(S021FloorDetails(r.floor.id)) })
        }
    }
}

// ---------------------------------------------------------------- 021 Floor details

data class FloorDetailsState(
    val floor: FloorEntity,
    val building: BuildingEntity?,
    val rooms: List<RoomEntity>,
    val accounts: List<Pair<WorkAccountEntity, AccountSummary?>>,
) {
    /** Sum of the engine's total cost for the work accounts scoped to this floor. */
    val cost: Money get() = accounts.sumOfMoney { it.second?.totalCost ?: Money.ZERO }
}

@HiltViewModel
class FloorDetailsViewModel @Inject constructor(handle: SavedStateHandle, projects: ProjectRepository, finance: FinanceRepository) : ViewModel() {
    val floorId = handle.toRoute<S021FloorDetails>().floorId
    @OptIn(ExperimentalCoroutinesApi::class)
    val state = hold(projects.observeFloor(floorId).flatMapLatest { f ->
        if (f == null) flowOf(null)
        else projects.observeBuilding(f.buildingId).flatMapLatest { b ->
            combine(projects.observeRooms(floorId), projects.observeFloorAccounts(floorId), finance.observeFinance(b?.projectId ?: 0)) { rooms, accounts, fin ->
                FloorDetailsState(f, b, rooms, accounts.map { it to fin.account(it.id) })
            }
        }
    })
}

/** 021 — Floor details: area, cost of work on the floor, rooms. */
@Composable
fun FloorDetailsScreen(nav: NavController, vm: FloorDetailsViewModel = hiltViewModel()) {
    val st by vm.state.collectAsStateWithLifecycle()
    val c = BlTheme.colors
    val s = st
    val header = s?.let { listOfNotNull(dims(it.building?.widthFt, it.building?.lengthFt), it.floor.areaSqFt?.sqft()).joinToString(" · ") }
    BlScreen(s?.floor?.name ?: "Floor", loading = s == null, mayBeGone = true, subtitle = header, onBack = { nav.popBackStack() },
        actions = { s?.let { BlIconButton("edit", "Edit floor") { nav.navigate(S020AddFloor(it.floor.buildingId, it.floor.id)) } } }) {
        if (s == null) return@BlScreen
        BlCard(Modifier.fillMaxWidth()) {
            Row {
                StatFigure("Floor area", s.floor.areaSqFt?.let { IndianFormat.quantity(it) } ?: "—", Modifier.weight(1f).padding(end = BlSpace.sm), unit = if (s.floor.areaSqFt != null) "sq ft" else null)
                StatFigure("Floor cost", s.cost.inr(), Modifier.weight(1f))
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BlText("Rooms on this floor", BlTheme.type.titleSm, Modifier.weight(1f), color = c.onSurfaceSecondary)
                LinkText("Manage rooms") { nav.navigate(S022RoomList(floorId = s.floor.id)) }
            }
            if (s.rooms.isEmpty()) BlEmptyState("meeting_room", "No rooms yet", "Add rooms to record their dimensions and derived areas.",
                primaryAction = "Add Room", onPrimary = { nav.navigate(S023AddRoom(floorId = s.floor.id)) })
            s.rooms.forEach { r ->
                BlListCard(r.name, subtitle = listOfNotNull(dims(r.lengthFt, r.widthFt), RoomGeometry.floorArea(r.lengthFt, r.widthFt)?.sqft()).joinToString(" · ").ifBlank { null },
                    onClick = { nav.navigate(S024RoomDetails(r.id)) })
            }
        }
        if (s.accounts.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
            BlText("Work on this floor", BlTheme.type.titleSm, color = c.onSurfaceSecondary)
            s.accounts.forEach { (a, sum) ->
                BlListCard("Account ${a.code} — ${a.name}", subtitle = a.status.label, trailing = sum?.totalCost?.inr(), trailingCaption = sum?.let { "Paid ${it.totalPaid.inr()}" },
                    onClick = { nav.navigate(S031WorkOverview(a.id)) })
            }
        }
    }
}

// ---------------------------------------------------------------- 022 Rooms

data class RoomRow(val room: RoomEntity, val floor: FloorEntity?)
data class RoomsState(val title: String, val projectId: Long, val floorId: Long, val rows: List<RoomRow>)

@HiltViewModel
class RoomsViewModel @Inject constructor(handle: SavedStateHandle, projects: ProjectRepository) : ViewModel() {
    private val route = handle.toRoute<S022RoomList>()
    @OptIn(ExperimentalCoroutinesApi::class)
    val state = hold(
        if (route.floorId > 0) projects.observeFloor(route.floorId).flatMapLatest { f ->
            if (f == null) flowOf(null)
            else combine(projects.observeRooms(f.id), projects.observeBuilding(f.buildingId)) { rooms, b ->
                RoomsState(f.name, b?.projectId ?: 0, f.id, rooms.map { RoomRow(it, f) })
            }
        } else combine(projects.observeProject(route.projectId), projects.observeProjectRooms(route.projectId), projects.observeProjectFloors(route.projectId)) { p, rooms, floors ->
            p?.let { RoomsState(it.name, it.id, 0, rooms.map { r -> RoomRow(r, floors.firstOrNull { f -> f.id == r.floorId }) }) }
        },
    )
}

/** 022 — Rooms & areas (one floor, or the whole project when opened from 014). */
@Composable
fun RoomListScreen(nav: NavController, vm: RoomsViewModel = hiltViewModel()) {
    val st by vm.state.collectAsStateWithLifecycle()
    val s = st
    val add = { s?.let { nav.navigate(S023AddRoom(floorId = it.floorId, projectId = it.projectId)) }; Unit }
    BlListScreen("Rooms & areas", loading = s == null, mayBeGone = true, subtitle = s?.let { "${it.rows.size} Area${if (it.rows.size == 1) "" else "s"} · ${it.title}" }, onBack = { nav.popBackStack() },
        actions = { PillAction("Add", onClick = add) }) {
        if (s != null && s.rows.isEmpty()) item {
            BlEmptyState("meeting_room", "No rooms yet", "Add rooms and areas with their dimensions; floor area, wall area and perimeter are worked out for you.",
                primaryAction = "Add Room", onPrimary = add)
        }
        items(s?.rows.orEmpty(), key = { it.room.id }) { r ->
            val area = RoomGeometry.floorArea(r.room.lengthFt, r.room.widthFt)
            BlListCard(r.room.name, subtitle = listOfNotNull(r.floor?.name, area?.sqft()).joinToString(" · "), onClick = { nav.navigate(S024RoomDetails(r.room.id)) })
        }
    }
}

// ---------------------------------------------------------------- 024 Room details

data class RoomDetailsState(
    val room: RoomEntity,
    val floor: FloorEntity?,
    val accounts: List<Pair<WorkAccountEntity, AccountSummary?>>,
) {
    val geometry: RoomGeometry.Derived get() = RoomGeometry.derive(room.lengthFt, room.widthFt, room.heightFt ?: floor?.ceilingHeightFt)
}

@HiltViewModel
class RoomDetailsViewModel @Inject constructor(handle: SavedStateHandle, projects: ProjectRepository, finance: FinanceRepository) : ViewModel() {
    val roomId = handle.toRoute<S024RoomDetails>().roomId
    @OptIn(ExperimentalCoroutinesApi::class)
    val state = hold(projects.observeRoom(roomId).flatMapLatest { r ->
        if (r == null) flowOf(null)
        else projects.observeFloor(r.floorId).flatMapLatest { f ->
            projects.observeBuilding(f?.buildingId ?: 0).flatMapLatest { b ->
                combine(projects.observeFloorAccounts(r.floorId), finance.observeFinance(b?.projectId ?: 0)) { accounts, fin ->
                    RoomDetailsState(r, f, accounts.map { it to fin.account(it.id) })
                }
            }
        }
    })
}

private fun rateLabel(a: WorkAccountEntity): String = when (a.pricing) {
    PricingMethod.AREA, PricingMethod.VOLUME, PricingMethod.QUANTITY ->
        if (a.unitRatePaise > 0) "${Money(a.unitRatePaise).inr()}/${a.unit.ifBlank { a.pricing.unitHint }}" else "Rate pending"
    PricingMethod.FIXED, PricingMethod.MILESTONE -> if (a.contractAmountPaise > 0) Money(a.contractAmountPaise).inr() else "Contract"
    PricingMethod.DAILY_WAGE, PricingMethod.HOURLY -> a.pricing.label
}

/** 024 — Room details: dimensions with derived floor area, wall area and perimeter; work on the room's floor. */
@Composable
fun RoomDetailsScreen(nav: NavController, vm: RoomDetailsViewModel = hiltViewModel()) {
    val st by vm.state.collectAsStateWithLifecycle()
    val c = BlTheme.colors
    val s = st
    BlScreen(s?.room?.name ?: "Room", loading = s == null, mayBeGone = true, subtitle = s?.let { listOfNotNull(it.floor?.name, dims(it.room.lengthFt, it.room.widthFt)).joinToString(" · ") },
        onBack = { nav.popBackStack() },
        actions = { s?.let { BlIconButton("edit", "Edit room") { nav.navigate(S023AddRoom(floorId = it.room.floorId, roomId = it.room.id)) } } }) {
        if (s == null) return@BlScreen
        val g = s.geometry
        BlCard(Modifier.fillMaxWidth()) {
            Row {
                StatFigure("Floor area", g.floorArea?.let { IndianFormat.quantity(it) } ?: "—", Modifier.weight(1f).padding(end = BlSpace.sm), unit = if (g.floorArea != null) "sq ft" else null)
                StatFigure("Work accounts", "${s.accounts.size}", Modifier.weight(1f))
            }
        }
        BlCard(Modifier.fillMaxWidth(), verticalSpacing = BlSpace.xs) {
            BlText("Dimensions", BlTheme.type.titleSm, color = c.onSurfaceSecondary)
            BlKeyValue("Length", s.room.lengthFt?.ft() ?: "—")
            BlKeyValue("Width", s.room.widthFt?.ft() ?: "—")
            BlKeyValue("Height" + if (s.room.heightFt == null && s.floor?.ceilingHeightFt != null) " (floor ceiling)" else "", (s.room.heightFt ?: s.floor?.ceilingHeightFt)?.ft() ?: "—")
            BlDivider(Modifier.padding(vertical = BlSpace.xs))
            BlKeyValue("Floor / ceiling area", g.floorArea?.sqft() ?: "—")
            BlKeyValue("Wall area (gross, 4 walls)", g.wallArea?.sqft() ?: "Add height")
            BlKeyValue("Perimeter (skirting length)", g.perimeter?.ft() ?: "—")
        }
        Column(verticalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
            BlText("Assigned work", BlTheme.type.titleSm, color = c.onSurfaceSecondary)
            if (s.accounts.isEmpty()) BlText("No work accounts are scoped to ${s.floor?.name ?: "this floor"} yet. Choose this floor as the scope when creating a work account.",
                BlTheme.type.bodySm, color = c.onSurfaceSecondary)
            s.accounts.forEach { (a, _) ->
                BlListCard(a.name, subtitle = "Account ${a.code} · ${a.status.label}", trailing = rateLabel(a), onClick = { nav.navigate(S031WorkOverview(a.id)) })
            }
        }
    }
}

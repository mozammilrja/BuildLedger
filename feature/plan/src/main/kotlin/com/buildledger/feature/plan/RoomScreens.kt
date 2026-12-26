package com.buildledger.feature.plan

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import com.buildledger.core.database.entity.EstimateItemEntity
import com.buildledger.core.database.entity.RoomItemEntity
import com.buildledger.core.database.entity.RoomOpeningEntity
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlDropdown
import com.buildledger.core.designsystem.component.BlEmptyState
import com.buildledger.core.designsystem.component.BlKeyValue
import com.buildledger.core.designsystem.component.BlOverline
import com.buildledger.core.designsystem.component.BlSegmented
import com.buildledger.core.designsystem.component.BlSwitchRow
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import com.buildledger.core.model.RoomItemKind
import com.buildledger.core.navigation.S017BuildingList
import com.buildledger.core.navigation.S285RoomPlan
import com.buildledger.core.ui.inr
import com.buildledger.core.ui.rememberOpen
import java.math.BigDecimal

/** 284 — Every room with its area and what it is planned to cost. */
@Composable
fun RoomPlansScreen(nav: NavController, vm: HouseViewModel = hiltViewModel()) = HouseScreen(stringResource(R.string.rooms), nav, vm) { h ->
    if (h.rooms.isEmpty()) { BlEmptyState("meeting_room", stringResource(R.string.rooms_empty), stringResource(R.string.rooms_empty_body)); Primary(R.string.rooms_add, "add") { nav.navigate(S017BuildingList(h.projectId)) }; return@HouseScreen }
    h.rooms.groupBy { it.place.buildingName + " · " + it.place.floorName }.forEach { (floor, rooms) -> val sum = rooms.fold(Money.ZERO) { a, r -> a + r.planned }; BlOverline(if (sum.isPositive) floor + " · " + sum.inr() else floor); rooms.forEach { r -> Item(r.room.name, listOfNotNull(r.shape?.let { stringResource(R.string.room_area, IndianFormat.quantity(it.floor)) }, r.planned.takeIf { it.isPositive }?.let { stringResource(R.string.room_planned, it.inr()) }).joinToString(" · ").ifEmpty { stringResource(R.string.room_no_size) }, open = { nav.navigate(S285RoomPlan(r.room.id)) }) } }
    Second(R.string.rooms_add, "add") { nav.navigate(S017BuildingList(h.projectId)) }
}

/** 285 — One room: areas, doors and windows, what it should get, and its estimate. */
@Composable
fun RoomPlanScreen(nav: NavController, roomId: Long, vm: HouseViewModel = hiltViewModel()) = HouseScreen(stringResource(R.string.room), nav, vm) { h ->
    val r = h.rooms.firstOrNull { it.room.id == roomId } ?: run { Gone(); return@HouseScreen }; var editing by rememberOpen(r.estimate.map { it.item }) { it.id }
    editing?.let { EstimateForm(h, it, vm) { editing = null }; return@HouseScreen }
    BlText(r.room.name, BlTheme.type.headlineMd); val s = r.shape
    BlCard(Modifier.fillMaxWidth()) { if (s == null) BlText(stringResource(R.string.room_no_size), BlTheme.type.bodyMd) else {
        fun a(v: BigDecimal) = IndianFormat.quantity(v) + " sq ft"
        BlKeyValue(stringResource(R.string.room_floor), a(s.floor)); BlKeyValue(stringResource(R.string.room_walls), a(s.walls)); BlKeyValue(stringResource(R.string.room_openings_area), a(s.openingArea)); BlKeyValue(stringResource(R.string.room_skirting), IndianFormat.quantity(s.skirting) + " ft") }; BlKeyValue(stringResource(R.string.room_cost), r.planned.inr(), emphasis = true) }
    BlOverline(stringResource(R.string.room_openings)); r.openings.forEach { o -> Item(o.name, "${o.count} × ${IndianFormat.quantity(o.widthFt)} × ${IndianFormat.quantity(o.heightFt)} ft") { vm.run { vm.repo.deleteOpening(o) } } }; OpeningForm(roomId, vm)
    RoomItemKind.entries.forEach { k -> val list = r.items.filter { it.kind == k }; if (list.isNotEmpty()) { BlOverline(k.label); list.forEach { i -> BlCard(Modifier.fillMaxWidth()) { BlSwitchRow((if (i.count > 1) "${i.count} × " else "") + i.name, i.isDone, { on -> vm.run { vm.repo.saveRoomItem(i.copy(isDone = on)) } }, subtitle = listOf(i.place, if (i.estimatePaise > 0) Money(i.estimatePaise).inr() else "").filter { it.isNotBlank() }.joinToString(" · ").ifEmpty { null }); Quiet(R.string.quote_remove_item) { vm.run { vm.repo.deleteRoomItem(i) } } } } } }; ItemForm(roomId, vm)
    BlOverline(stringResource(R.string.estimate)); r.estimate.forEach { d -> EstimateLine(d, { editing = d.item }) { vm.run { vm.repo.deleteEstimate(d.item) } } }
    if (s != null) { Second(R.string.room_estimate, "calculate") { vm.run { vm.messages.tryEmit(vm.text(R.string.room_estimated, vm.repo.estimateRoom(h.projectId, r))) } }; BlText(stringResource(R.string.room_estimate_hint), BlTheme.type.bodySm, color = BlTheme.colors.onSurfaceSecondary) }
}

@Composable
private fun OpeningForm(room: Long, vm: HouseViewModel) {
    var open by rememberSaveable { mutableStateOf(false) }; if (!open) { Second(R.string.room_add_opening, "add") { open = true }; return }
    var door by rememberSaveable { mutableStateOf(true) }; var w by rememberSaveable { mutableStateOf("") }; var hi by rememberSaveable { mutableStateOf("") }; var n by rememberSaveable { mutableStateOf("1") }; var e by remember { mutableStateOf(emptyMap<String, String>()) }
    BlCard(Modifier.fillMaxWidth()) { BlSegmented(listOf(true to stringResource(R.string.room_door), false to stringResource(R.string.room_window)), door, { door = it }); Field(R.string.room_width, w, e["size"], true) { w = it }; Field(R.string.room_height, hi, number = true) { hi = it }; Field(R.string.room_count, n, number = true) { n = it.filter(Char::isDigit) }
        val name = stringResource(if (door) R.string.room_door else R.string.room_window); Primary(R.string.add) { vm.save({ e = it }, { _: Unit -> open = false }) { vm.repo.addOpening(RoomOpeningEntity(roomId = room, isDoor = door, name = name, widthFt = decimal(w), heightFt = decimal(hi), count = n.toIntOrNull() ?: 0, createdAt = 0)) } }; Quiet(R.string.cancel) { open = false } }
}

@Composable
private fun ItemForm(room: Long, vm: HouseViewModel) {
    var open by rememberSaveable { mutableStateOf(false) }; if (!open) { Second(R.string.room_add_item, "add") { open = true }; return }
    var kind by rememberSaveable { mutableStateOf(RoomItemKind.ELECTRICAL) }; var name by rememberSaveable { mutableStateOf("") }; var place by rememberSaveable { mutableStateOf("") }; var n by rememberSaveable { mutableStateOf("1") }; var cost by rememberSaveable { mutableStateOf("") }; var e by remember { mutableStateOf(emptyMap<String, String>()) }
    BlCard(Modifier.fillMaxWidth()) { BlDropdown(RoomItemKind.entries, kind, { it.label }, { kind = it }, fieldLabel = stringResource(R.string.funding_kind)); Field(R.string.room_item_name, name, e["name"]) { name = it }; Field(R.string.room_item_place, place) { place = it }; Field(R.string.room_count, n, e["count"], true) { n = it.filter(Char::isDigit) }; Field(R.string.room_item_cost, cost, number = true) { cost = it }
        Primary(R.string.add) { vm.save({ e = it }, { _: Unit -> open = false }) { vm.repo.saveRoomItem(RoomItemEntity(roomId = room, kind = kind, name = name, place = place.trim(), count = n.toIntOrNull() ?: 0, estimatePaise = money(cost)?.paise ?: -1, createdAt = 0)) } }; Quiet(R.string.cancel) { open = false } }
}

/** The record of this screen isn't there (any more): deleted here or on another phone. */
@Composable
internal fun Gone() = BlEmptyState("info", stringResource(R.string.gone), stringResource(R.string.gone_hint))

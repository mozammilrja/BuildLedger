package com.buildledger.feature.materials

import com.buildledger.core.ui.detail
import com.buildledger.core.ui.BoughtCard
import com.buildledger.core.model.sumOfMoney
import com.buildledger.core.designsystem.component.BlSectionHeader
import com.buildledger.core.data.repo.FinanceRepository
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.buildledger.core.data.repo.StockLevel
import com.buildledger.core.database.entity.MaterialEntity
import com.buildledger.core.database.entity.StockMovementEntity
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BlMessages
import com.buildledger.core.designsystem.component.BadgeTone
import com.buildledger.core.designsystem.component.BlAlertBanner
import com.buildledger.core.designsystem.component.BlBottomSheet
import com.buildledger.core.designsystem.component.BlButton
import com.buildledger.core.designsystem.component.BlButtonStyle
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlDateField
import com.buildledger.core.designsystem.component.BlDropdown
import com.buildledger.core.designsystem.component.BlEmptyState
import com.buildledger.core.designsystem.component.BlIconButton
import com.buildledger.core.designsystem.component.BlInfoNote
import com.buildledger.core.designsystem.component.BlKeyValue
import com.buildledger.core.designsystem.component.BlListCard
import com.buildledger.core.designsystem.component.BlListScreen
import com.buildledger.core.designsystem.component.BlNavRow
import com.buildledger.core.designsystem.component.BlOverline
import com.buildledger.core.designsystem.component.BlScreen
import com.buildledger.core.designsystem.component.BlSearchField
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.designsystem.component.BlTextField
import com.buildledger.core.designsystem.component.FieldStyle
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import com.buildledger.core.model.StockMovementType
import com.buildledger.core.navigation.S176MaterialsInventoryHub
import com.buildledger.core.navigation.S177AllMaterialsCatalog
import com.buildledger.core.navigation.S178MaterialDetail
import com.buildledger.core.navigation.S179RecordMaterialPurchase
import com.buildledger.core.navigation.S180RecordSiteConsumption
import com.buildledger.core.navigation.S181LowStockAlerts
import com.buildledger.core.navigation.S182StockMovementLog
import com.buildledger.core.navigation.S183SuppliersDirectory
import com.buildledger.core.navigation.S187PurchaseOrders
import com.buildledger.core.navigation.S188CreatePurchaseOrder
import com.buildledger.core.navigation.S191SupplierRateComparison
import com.buildledger.core.navigation.S192MaterialWastageAudit
import com.buildledger.core.navigation.S193FilterMaterials
import com.buildledger.core.navigation.S194DeleteMaterialDialog
import com.buildledger.core.navigation.S299Purchase
import com.buildledger.core.ui.PutBackSheet
import com.buildledger.core.ui.inr
import com.buildledger.core.ui.rememberOpen
import java.math.BigDecimal

internal fun q(v: BigDecimal) = IndianFormat.quantity(v)

@Composable
internal fun Messages(vm: MaterialsViewModel, snack: SnackbarHostState) { BlMessages(vm.messages, snack) }

/** Material line shown on cards: "UltraTech Cement (50kg)". */
internal fun MaterialEntity.label(): String = name

// ---------------------------------------------------------------------------------------------------------------------
// 176 — Materials & inventory hub

@Composable
fun MaterialsHubScreen(nav: NavController, vm: MaterialsViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val c = BlTheme.colors
    if (s.loaded && s.materials.isEmpty()) { MaterialsEmptyScreen(nav); return }
    BlScreen("Materials & stock", loading = !s.loaded, subtitle = "${s.project?.name ?: ""} • On-Site", onBack = { nav.popBackStack() },
        actions = { BlIconButton("add", "Record purchase", primary = true) { nav.navigate(S179RecordMaterialPurchase()) } }) {
        val low = s.lowStock
        if (low.isNotEmpty()) BlAlertBanner("${low.size} Low Stock Alert${if (low.size == 1) "" else "s"}",
            low.take(3).joinToString(", ") { "${it.material.name} (${q(it.stock)} ${it.material.unit})" }, icon = "inventory_2", onClick = { nav.navigate(S181LowStockAlerts) })
        if (s.bought.isNotEmpty()) MaterialCost(s) { nav.navigate(S177AllMaterialsCatalog) }
        // Only what is really there: what was bought for a work is used there at once and would stand here as 0.
        val tiles = s.stock.filter { it.material.archivedAt == null && (it.stock.signum() > 0 || it.isLow) }.sortedByDescending { it.received }.take(4)
        if (tiles.isEmpty()) BlInfoNote(stringResource(R.string.mat_store_empty), icon = "inventory_2")
        val across = com.buildledger.core.designsystem.component.BlWindow.columns(2, 128.dp)
        tiles.chunked(across).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
                row.forEach { st ->
                    BlCard(Modifier.weight(1f), onClick = { nav.navigate(S178MaterialDetail(st.material.id)) }, padding = PaddingValues(BlSpace.md), verticalSpacing = 4.dp) {
                        BlOverline(st.material.name)
                        BlText(q(st.stock), BlTheme.type.displayMdMobile)
                        BlText("${st.material.unit}${if (st.isLow) " (Low)" else " in stock"}", BlTheme.type.monoSm, color = if (st.isLow) c.warning else c.onSurfaceSecondary)
                    }
                }
                if (row.size < across) Spacer(Modifier.weight(1f))
            }
        }
        if (s.bought.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
            BlSectionHeader(stringResource(R.string.mat_list), action = stringResource(R.string.mat_list_all, s.bought.size)) { nav.navigate(S177AllMaterialsCatalog) }
            BoughtCard(s.bought.take(5).map(s::line)) { nav.navigate(S178MaterialDetail(it)) }
        }
        val suppliers = s.suppliers.count { it.isActive }
        listOf(
            "All Materials & Stock Ledger" to { nav.navigate(S177AllMaterialsCatalog) },
            "Record Daily Site Consumption" to { nav.navigate(S180RecordSiteConsumption()) },
            "Suppliers & Vendor Accounts ($suppliers)" to { nav.navigate(S183SuppliersDirectory) },
            "Purchase Orders & Challans" to { nav.navigate(S187PurchaseOrders) },
            "Calculated vs Actual Usage Audit" to { nav.navigate(S192MaterialWastageAudit) },
            "Supplier Rate Comparison" to { nav.navigate(S191SupplierRateComparison) },
        ).forEach { (t, go) -> BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = BlSpace.md, vertical = 0.dp)) { BlNavRow(t, onClick = go) } }
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// 177 — All materials (+ 193 filter)

const val MATERIAL_FILTER = "materials.filter"

@Composable
fun MaterialsCatalogScreen(nav: NavController, vm: MaterialsViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val c = BlTheme.colors
    // 193 writes the filter to this entry's saved state.
    val entryHandle = (androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner.current as? androidx.navigation.NavBackStackEntry)?.savedStateHandle ?: vm.handle
    val filter by entryHandle.getStateFlow(MATERIAL_FILTER, "").collectAsStateWithLifecycle()
    val (status, category) = filter.split("|").let { (it.getOrNull(0) ?: "") to (it.getOrNull(1) ?: "") }
    var query by rememberSaveable { mutableStateOf("") }
    val list = s.stock.filter { st ->
        val m = st.material
        (status == "ARCHIVED") == (m.archivedAt != null) && (status != "LOW" || st.isLow) && (category.isBlank() || m.category == category) &&
            (query.isBlank() || m.name.contains(query, true) || m.category.contains(query, true))
    }.let { l -> val cost = s.bought.associateBy { it.material.id }; l.map { it to cost[it.material.id] } }.sortedByDescending { (_, b) -> b?.amount?.paise ?: -1 }
    BlListScreen("All materials", loading = !s.loaded, subtitle = "${s.active.size} tracked item${if (s.active.size == 1) "" else "s"}", onBack = { nav.popBackStack() },
        actions = { BlIconButton("tune", "Filter materials") { nav.navigate(S193FilterMaterials) } }) {
        item { BlSearchField(query, { query = it }, placeholder = "Search materials") }
        if (filter.isNotBlank()) item {
            BlInfoNote(listOfNotNull(when (status) { "LOW" -> "Low stock only"; "ARCHIVED" -> "Archived materials"; else -> null }, category.ifBlank { null }).joinToString(" • ") + " — tap ⚙ to change",
                icon = "filter_alt")
        }
        // Everything together; with a search or a filter only what is shown.
        if (list.any { it.second != null }) item(key = "cost") { if (filter.isBlank() && query.isBlank()) MaterialCost(s) else BlCard(Modifier.fillMaxWidth(), verticalSpacing = BlSpace.xs) { BlOverline(stringResource(R.string.mat_cost_these)); BlText(list.sumOfMoney { it.second?.amount ?: Money.ZERO }.inr(), BlTheme.type.displayLgMobile, maxLines = 1) } }
        if (s.loaded && list.isEmpty()) item { BlEmptyState("inventory_2", "No materials match", if (filter.isBlank() && query.isBlank()) "Record a purchase to start tracking stock." else "Change the search or filter.") }
        items(list, key = { (st, _) -> st.material.id }) { (st, b) -> val unit = st.material.unit
            val left = when { st.isLow -> stringResource(R.string.mat_left_low, q(st.stock), unit); st.stock.signum() > 0 -> stringResource(R.string.mat_left, q(st.stock), unit); b != null -> stringResource(R.string.mat_all_used); else -> st.material.category }
            BlListCard(st.material.name, subtitle = listOfNotNull(if (b == null) stringResource(R.string.mat_not_bought) else s.line(b).detail(), if (st.damaged.signum() > 0) stringResource(R.string.mat_damaged, q(st.damaged)) else null).joinToString(" · "),
                trailing = b?.amount?.inr(), trailingCaption = left, trailingColor = if (st.isLow) c.warning else c.onSurface, onClick = { nav.navigate(S178MaterialDetail(st.material.id)) })
        }
    }
}

/** What all the material cost, what is paid, and on how many bills it stands. */
@Composable
private fun MaterialCost(s: MaterialsSnapshot, onClick: (() -> Unit)? = null) {
    val c = BlTheme.colors; val transport = s.billed - s.bought.sumOfMoney { it.amount }
    BlCard(Modifier.fillMaxWidth(), onClick = onClick, verticalSpacing = BlSpace.xs) {
        BlOverline(stringResource(R.string.mat_cost)); BlText(s.billed.inr(), BlTheme.type.displayLgMobile, maxLines = 1)
        BlText(stringResource(R.string.mat_cost_paid, s.paidForMaterial.inr(), s.owedForMaterial.inr()), BlTheme.type.bodyMd)
        BlText(stringResource(R.string.mat_cost_count, s.bought.size, s.purchases.count(FinanceRepository::countsAsCost)) + if (transport.isPositive) " · " + stringResource(R.string.mat_cost_transport, transport.inr()) else "", BlTheme.type.bodySm, color = c.onSurfaceSecondary)
    }
}

/** 193 — Filter materials: stock status and category; written to 177's saved state. */
@Composable
fun MaterialFilterScreen(nav: NavController, vm: MaterialsViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val prev = nav.previousBackStackEntry?.savedStateHandle
    val cur = (prev?.get<String>(MATERIAL_FILTER) ?: "").split("|")
    var status by rememberSaveable { mutableStateOf(cur.getOrNull(0) ?: "") }
    var category by rememberSaveable { mutableStateOf(cur.getOrNull(1) ?: "") }
    BlScreen("Filter materials", subtitle = "Stock & category", onBack = { nav.popBackStack() }, bottomBar = {
        BlButton("Reset", Modifier.weight(1f), style = BlButtonStyle.SECONDARY) { prev?.set(MATERIAL_FILTER, ""); nav.popBackStack() }
        BlButton("Apply", Modifier.weight(1.4f)) { prev?.set(MATERIAL_FILTER, if (status.isBlank() && category.isBlank()) "" else "$status|$category"); nav.popBackStack() }
    }) {
        BlDropdown(listOf("", "LOW", "ARCHIVED"), status, { when (it) { "LOW" -> "Low Stock Only"; "ARCHIVED" -> "Archived"; else -> "All Items" } }, { status = it }, fieldLabel = "Stock Status")
        BlDropdown(listOf("") + s.materials.map { it.category }.filter { it.isNotBlank() }.distinct().sorted(), category, { it.ifBlank { "All categories" } }, { category = it }, fieldLabel = "Category")
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// 178 — Material detail, 194 — archive, 182 — movement log

@Composable
fun MaterialDetailScreen(nav: NavController, materialId: Long, vm: MaterialsViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }; Messages(vm, snack)
    val c = BlTheme.colors
    val m = s.material(materialId)
    val st = s.stockOf(materialId)
    var editMin by rememberSaveable { mutableStateOf(false) }; var rename by rememberSaveable { mutableStateOf(false) }
    BlScreen(m?.name ?: "Material", loading = !s.loaded, subtitle = m?.let { listOf(it.category, it.notes).filter(String::isNotBlank).joinToString(" • ").ifBlank { it.unit } }, onBack = { nav.popBackStack() },
        snackbar = snack, actions = { if (m != null) BlIconButton("edit", stringResource(R.string.mat_edit)) { rename = true }; if (m != null && m.archivedAt == null) BlIconButton("delete_outline", "Archive material") { nav.navigate(S194DeleteMaterialDialog(materialId)) } }) {
        if (m == null) { if (s.loaded) BlEmptyState("search_off", "Material not found", "It may belong to another project."); return@BlScreen }
        if (m.archivedAt != null) BlAlertBanner("Archived", "Hidden from day-to-day lists. Its purchases, stock and costs still count.", tone = BadgeTone.NEUTRAL, icon = "inventory_2",
            onClick = { vm.setArchived(m, false) {} })
        val avg = s.averageRate(m.id)
        BlCard(Modifier.fillMaxWidth(), verticalSpacing = 4.dp) {
            BlOverline("Current on-site stock")
            Row(verticalAlignment = Alignment.Bottom) {
                BlText(q(st?.stock ?: BigDecimal.ZERO), BlTheme.type.displayLgMobile); Spacer(Modifier.width(BlSpace.sm)); BlText(m.unit, BlTheme.type.titleSm)
            }
            BlText(listOfNotNull(avg?.let { "Avg Rate: ${it.inr()}/${IndianFormat.perUnit(m.unit)}" }, avg?.let { "Stock Value: ${it.times(st?.stock ?: BigDecimal.ZERO).inr()}" }).joinToString(" • ").ifBlank { "No delivered purchases yet" },
                BlTheme.type.monoSm, color = c.onSurfaceSecondary)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
            BlButton("+ Stock In", Modifier.weight(1f)) { nav.navigate(S179RecordMaterialPurchase(m.id)) }
            BlButton("− Stock Out", Modifier.weight(1f), style = BlButtonStyle.SECONDARY) { nav.navigate(S180RecordSiteConsumption(m.id)) }
        }
        BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = BlSpace.md, vertical = 0.dp)) { BlNavRow("View Full In/Out Movement Log") { nav.currentBackStackEntry?.savedStateHandle?.set("log.material", m.id); nav.navigate(S182StockMovementLog) } }
        BlCard(Modifier.fillMaxWidth(), verticalSpacing = 2.dp) {
            BlKeyValue("Received", "${q(st?.received ?: BigDecimal.ZERO)} ${m.unit}")
            BlKeyValue("Used on site", "${q(st?.consumed ?: BigDecimal.ZERO)} ${m.unit}")
            BlKeyValue("Damaged / wastage", "${q(st?.damaged ?: BigDecimal.ZERO)} ${m.unit}")
            BlKeyValue("Purchased cost", s.deliveredItems(m.id).fold(Money.ZERO) { a, (_, i) -> a + Money(i.ratePaise).times(i.quantity) }.inr(), emphasis = true)
        }
        BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = BlSpace.md, vertical = 0.dp)) {
            BlNavRow("Low-stock alert level", value = if (m.minimumStock.signum() > 0) "${q(m.minimumStock)} ${m.unit}" else "Off") { editMin = true }
        }
        BlText("Cost is counted once, when a purchase is delivered (supplier account). Site usage only moves stock.", BlTheme.type.bodySm, color = c.onSurfaceSecondary)
    }
    if (rename && m != null) EditMaterialSheet(m, vm) { rename = false }
    if (editMin && m != null) {
        var v by rememberSaveable { mutableStateOf(if (m.minimumStock.signum() > 0) m.minimumStock.stripTrailingZeros().toPlainString() else "") }
        BlBottomSheet("Low-stock alert level", onDismiss = { editMin = false }) {
            Column(Modifier.padding(horizontal = BlSpace.page), verticalArrangement = Arrangement.spacedBy(BlSpace.md)) {
                BlTextField(v, { v = it }, label = "Alert when stock is at or below", suffix = m.unit, style = FieldStyle.MONO, keyboardType = KeyboardType.Decimal, placeholder = "0 = off")
                BlButton("Save", Modifier.fillMaxWidth()) {
                    val n = if (v.isBlank()) BigDecimal.ZERO else v.replace(",", "").toBigDecimalOrNull()
                    if (n != null && n.signum() >= 0) vm.saveMaterial(m.copy(minimumStock = n)) { editMin = false }
                }
            }
        }
    }
}

/** The name, unit and category of a material, when they were typed wrong or the shop calls it something else. */
@Composable
private fun EditMaterialSheet(m: MaterialEntity, vm: MaterialsViewModel, onDismiss: () -> Unit) {
    var name by rememberSaveable { mutableStateOf(m.name) }; var unit by rememberSaveable { mutableStateOf(m.unit) }; var category by rememberSaveable { mutableStateOf(m.category) }; var errors by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    BlBottomSheet(stringResource(R.string.mat_edit), onDismiss) {
        Column(Modifier.padding(horizontal = BlSpace.page), verticalArrangement = Arrangement.spacedBy(BlSpace.md)) {
            BlTextField(name, { name = it; errors = errors - "name" }, label = stringResource(R.string.mat_name), required = true, error = errors["name"])
            Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
                BlTextField(unit, { unit = it; errors = errors - "unit" }, Modifier.weight(1f), label = stringResource(R.string.mat_unit), required = true, error = errors["unit"])
                BlTextField(category, { category = it }, Modifier.weight(1f), label = stringResource(R.string.mat_category))
            }
            BlText(stringResource(R.string.mat_edit_hint), BlTheme.type.bodySm, color = BlTheme.colors.onSurfaceSecondary)
            BlButton(stringResource(R.string.mat_edit_save), Modifier.fillMaxWidth()) { vm.rename(m, name, unit, category) { errors = it; if (it.isEmpty()) onDismiss() } }
        }
    }
}

@Composable
fun ArchiveMaterialScreen(nav: NavController, materialId: Long, vm: MaterialsViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val m = s.material(materialId)
    BlScreen("Archive material", loading = !s.loaded, subtitle = "Confirmation", onBack = { nav.popBackStack() }) {
        if (m == null) { if (s.loaded) BlEmptyState("search_off", "Material not found", ""); return@BlScreen }
        BlCard(Modifier.fillMaxWidth()) {
            BlText("Archive ${m.name}?", BlTheme.type.headlineSm)
            BlText("Past purchase and usage records will remain in your financial ledger. ${q(s.stockOf(m.id)?.stock ?: BigDecimal.ZERO)} ${m.unit} in stock stays recorded; you can restore it any time.",
                BlTheme.type.bodyMd, color = BlTheme.colors.onSurfaceSecondary)
            Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
                BlButton("Cancel", Modifier.weight(1f), style = BlButtonStyle.SECONDARY) { nav.popBackStack() }
                BlButton("Archive", Modifier.weight(1f)) {
                    // Back to the catalogue (177) or the hub (176) — never leave this screen or the archived material's detail behind.
                    vm.setArchived(m, true) {
                        if (!nav.popBackStack<S177AllMaterialsCatalog>(inclusive = false) && !nav.popBackStack<S176MaterialsInventoryHub>(inclusive = false)) {
                            nav.popBackStack(); nav.popBackStack()
                        }
                    }
                }
            }
        }
    }
}

/** 182 — Movement log: every stock movement of one material (from 178) or of the project, newest first. */
@Composable
fun StockMovementLogScreen(nav: NavController, vm: MaterialsViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val c = BlTheme.colors
    val fromDetail = nav.previousBackStackEntry?.savedStateHandle?.get<Long>("log.material")
    var materialId by rememberSaveable { mutableStateOf(fromDetail ?: 0L) }
    val m = s.material(materialId)
    var back by rememberOpen(s.movements) { it.id }
    val list = s.movements.filter { materialId == 0L || it.materialId == materialId }.sortedWith(compareByDescending<StockMovementEntity> { it.epochDay }.thenByDescending { it.id })
    BlListScreen("Stock movement log", loading = !s.loaded, subtitle = m?.name ?: "All materials", onBack = { nav.popBackStack() }) {
        if (list.isNotEmpty()) item { BlText(stringResource(R.string.mat_log_hint), BlTheme.type.bodySm, color = c.onSurfaceSecondary) }
        item { BlDropdown(listOf(0L) + s.materials.map { it.id }, materialId, { id -> s.material(id)?.name ?: "All materials" }, { materialId = it }, fieldLabel = "Material") }
        if (s.loaded && list.isEmpty()) item { BlEmptyState("swap_vert", "No stock movements", "Purchases, site usage, damage and returns appear here.") }
        items(list, key = { it.id }) { mv ->
            val mat = s.material(mv.materialId)
            val item = s.items.firstOrNull { it.id == mv.purchaseItemId }
            val bill = item?.let { s.purchase(it.purchaseId) }
            val title = when (mv.type) {
                StockMovementType.IN_PURCHASE -> "Purchased • ${s.supplier(bill?.supplierId)?.name ?: "Supplier"}"
                StockMovementType.OUT_CONSUMPTION -> s.account(mv.workAccountId)?.let { "Issued to Account ${it.code} (${it.name})" } ?: "Issued on site"
                else -> mv.type.label
            }
            val detail = listOfNotNull(IndianFormat.date(mv.epochDay), bill?.challanNumber?.ifBlank { null } ?: bill?.billNumber, mv.notes.trim().takeIf { it.isNotEmpty() && it != "Bill" }, if (materialId == 0L) mat?.name else null).joinToString(" • ")
            // A bill, and what was used from it at once, is corrected on its own page; other use can be put back while something counts as used.
            val open: (() -> Unit)? = if (bill != null) ({ nav.navigate(S299Purchase(bill.id)) }) else if (mv.type == StockMovementType.OUT_CONSUMPTION && s.usedBy(mv.materialId, mv.workAccountId).signum() > 0) ({ back = mv }) else null
            BlListCard(title, subtitle = detail, trailing = "${if (mv.type.sign > 0) "+" else "−"}${q(mv.quantity)} ${mat?.unit ?: ""}",
                trailingColor = if (mv.type.sign > 0) c.success else c.onSurface, onClick = open)
        }
    }
    back?.let { mv -> PutBackSheet(s.material(mv.materialId)?.name.orEmpty(), s.material(mv.materialId)?.unit.orEmpty(), s.usedBy(mv.materialId, mv.workAccountId), { back = null }) { n, done -> vm.putBack(mv, n, done) } }
}

// ---------------------------------------------------------------------------------------------------------------------
// 180 — Record site consumption

@Composable
fun RecordConsumptionScreen(nav: NavController, materialId: Long, accountId: Long = 0, vm: MaterialsViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }; Messages(vm, snack)
    var material by rememberSaveable { mutableStateOf(materialId) }
    var qty by rememberSaveable { mutableStateOf("") }
    var account by rememberSaveable { mutableStateOf(accountId.takeIf { it > 0 }) }
    var date by rememberSaveable { mutableStateOf(vm.today) }
    var note by rememberSaveable { mutableStateOf("") }
    val st = s.stockOf(material)
    LaunchedEffect(Unit) { if (vm.recorded()) nav.popBackStack() }
    BlScreen("Record site usage", subtitle = "Stock Out", onBack = { nav.popBackStack() }, snackbar = snack, bottomBar = {
        BlButton("Deduct from Stock", Modifier.weight(1f)) {
            val n = qty.replace(",", "").toBigDecimalOrNull()
            if (st == null) vm.messages.tryEmit("Choose the material")
            else if (n == null || n.signum() <= 0) vm.messages.tryEmit("Enter the issued quantity")
            else vm.consume(material, n, account, date.toEpochDay(), note) { nav.popBackStack() }
        }
    }) {
        BlDropdown(s.stock.filter { it.material.archivedAt == null }, st, { "${it.material.name} (${q(it.stock)} ${it.material.unit} left)" }, { material = it.material.id },
            fieldLabel = "Material", required = true, placeholder = "Choose material")
        BlTextField(qty, { qty = it }, label = "Issued Quantity", required = true, suffix = st?.material?.unit, style = FieldStyle.MONO, keyboardType = KeyboardType.Decimal)
        BlDropdown(listOf<Long?>(null) + s.accounts.map { it.id }, account, { id -> s.account(id)?.let { "Account ${it.code} — ${it.name}" } ?: "Not linked to an account" }, { account = it },
            fieldLabel = "Work Account / Stage")
        BlDateField(date, { date = it }, label = "Date", maxDate = vm.today)
        BlTextField(note, { note = it }, label = "Note", placeholder = "e.g. First-floor ceiling plaster")
        BlText("Usage only reduces stock. The material's cost was counted once, on its purchase.", BlTheme.type.bodySm, color = BlTheme.colors.onSurfaceSecondary)
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// 181 — Low stock alerts

@Composable
fun LowStockScreen(nav: NavController, vm: MaterialsViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val low = s.lowStock
    BlListScreen("Low stock alerts", loading = !s.loaded, subtitle = "${low.size} item${if (low.size == 1) "" else "s"} below threshold", onBack = { nav.popBackStack() }) {
        if (s.loaded && low.isEmpty()) item { BlEmptyState("inventory", "No low stock", "Set a low-stock alert level on a material (material detail) to be warned here.") }
        items(low, key = { it.material.id }) { st -> LowStockCard(st, nav) }
    }
}

@Composable
private fun LowStockCard(st: StockLevel, nav: NavController) {
    BlCard(Modifier.fillMaxWidth(), onClick = { nav.navigate(S178MaterialDetail(st.material.id)) }, padding = PaddingValues(BlSpace.md)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                BlText(st.material.name, BlTheme.type.titleMd)
                BlText("${q(st.stock)} ${st.material.unit} left • Min: ${q(st.material.minimumStock)} ${st.material.unit}", BlTheme.type.monoSm, color = BlTheme.colors.warning)
            }
            BlButton("Reorder", style = BlButtonStyle.SECONDARY, height = 40.dp) {
                nav.currentBackStackEntry?.savedStateHandle?.set(PO_MATERIAL, st.material.id); nav.navigate(S188CreatePurchaseOrder)
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// 192 — Calculated vs actual usage

@Composable
fun MaterialAuditScreen(nav: NavController, vm: MaterialsViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val c = BlTheme.colors
    val rows = remember(s.stock, s.calculations) { s.stock.filter { it.material.archivedAt == null }.map { it to MaterialAudit.theoretical(it.material, s.calculations) } }
    BlListScreen("Material audit", loading = !s.loaded, subtitle = "Calculated vs Purchased", onBack = { nav.popBackStack() }) {
        if (s.loaded && rows.isEmpty()) item { BlEmptyState("rule", "Nothing to audit yet", "Record purchases and save calculator estimates to compare them.") }
        items(rows, key = { it.first.material.id }) { (st, th) ->
            val m = st.material
            val used = st.consumed + st.damaged
            val variance = th?.let { MaterialAudit.variancePercent(it.first, used) }
            BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(BlSpace.md), verticalSpacing = 2.dp) {
                Row { BlText(m.name, BlTheme.type.titleMd, Modifier.weight(1f).padding(end = BlSpace.sm))
                    variance?.let { BlText("${if (it.signum() > 0) "+" else ""}${it.toPlainString()}% variance", BlTheme.type.monoSm,
                        color = when { it > BigDecimal(5) -> c.warning; it.signum() < 0 -> c.success; else -> c.onSurface }) } }
                BlText(if (th == null) "No saved calculation estimates ${m.name} • Used: ${q(used)} ${m.unit} • Bought: ${q(st.received)} ${m.unit}"
                    else "Theoretical: ${q(th.first)} ${m.unit} (${th.second} calc${if (th.second == 1) "" else "s"}) • Used: ${q(used)} ${m.unit} • Bought: ${q(st.received)} ${m.unit}",
                    BlTheme.type.monoSm, color = c.onSurfaceSecondary)
            }
        }
        item { BlText("Theoretical quantities come from this project's saved calculator results whose line names the material in its unit. Used = site usage + damaged.",
            BlTheme.type.bodySm, color = c.onSurfaceMuted) }
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// 195 — Empty state

@Composable
fun MaterialsEmptyScreen(nav: NavController) = BlScreen("Materials & stock", subtitle = "0 items", onBack = { nav.popBackStack() }) {
    BlEmptyState("inventory_2", "No materials tracked", "Record your first cement, sand, or steel delivery to track on-site stock.",
        primaryAction = "Record Purchase", onPrimary = { nav.navigate(S179RecordMaterialPurchase()) })
}

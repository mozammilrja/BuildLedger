package com.buildledger.feature.materials

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BadgeTone
import com.buildledger.core.designsystem.component.BlBadge
import com.buildledger.core.designsystem.component.BlButton
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlDateField
import com.buildledger.core.designsystem.component.BlDropdown
import com.buildledger.core.designsystem.component.BlEmptyState
import com.buildledger.core.designsystem.component.BlIconButton
import com.buildledger.core.designsystem.component.BlKeyValue
import com.buildledger.core.designsystem.component.BlListCard
import com.buildledger.core.designsystem.component.BlListScreen
import com.buildledger.core.designsystem.component.BlNavRow
import com.buildledger.core.designsystem.component.BlScreen
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.designsystem.component.BlTextField
import com.buildledger.core.designsystem.component.FieldStyle
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import com.buildledger.core.model.PurchaseStatus
import com.buildledger.core.navigation.S185AddSupplier
import com.buildledger.core.navigation.S188CreatePurchaseOrder
import com.buildledger.core.navigation.S189VerifyDeliveryChallan
import com.buildledger.core.navigation.S299Purchase
import com.buildledger.core.ui.inr
import java.math.BigDecimal
import java.time.LocalDate

/** Back-stack key for "Reorder" (181): the material to prefill on 188. */
const val PO_MATERIAL = "po.material"

// 187 — Purchase orders

@Composable
fun PurchaseOrdersScreen(nav: NavController, vm: MaterialsViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val c = BlTheme.colors
    val orders = s.orders.sortedWith(compareBy<com.buildledger.core.database.entity.PurchaseEntity> { it.status != PurchaseStatus.ORDERED }.thenByDescending { it.epochDay })
    BlListScreen("Purchase orders", loading = !s.loaded, subtitle = s.project?.name, onBack = { nav.popBackStack() },
        actions = { BlIconButton("add", "New purchase order", primary = true) { nav.navigate(S188CreatePurchaseOrder) } }) {
        if (s.loaded && orders.isEmpty()) item { BlEmptyState("local_shipping", "No purchase orders", "Create an order, then verify the challan when the material arrives.",
            primaryAction = "New purchase order", onPrimary = { nav.navigate(S188CreatePurchaseOrder) }) }
        items(orders, key = { it.id }) { p ->
            val items = s.itemsOf(p.id)
            val what = items.joinToString { "${s.material(it.materialId)?.name ?: "Item"} (${q(it.quantity)} ${s.material(it.materialId)?.unit ?: ""})" }
            val pending = p.status == PurchaseStatus.ORDERED
            val sub = if (pending) "${s.supplier(p.supplierId)?.name ?: "Supplier"} • ${p.expectedEpochDay?.let { if (it == s.today.toEpochDay()) "Expected Today" else "Expected ${IndianFormat.date(it)}" } ?: "Ordered ${IndianFormat.date(p.epochDay)}"}"
                else "${IndianFormat.date(p.epochDay)}${if (p.challanVerified) " • Verified" else ""}${if (p.challanNumber.isNotBlank()) " • ${p.challanNumber}" else ""}"
            BlListCard("${p.billNumber ?: "PO"} • $what", subtitle = sub, trailing = null,
                badge = { BlBadge(if (pending) "Pending" else p.status.label, tone = if (pending) BadgeTone.WARNING else if (p.status == PurchaseStatus.CANCELLED) BadgeTone.NEUTRAL else BadgeTone.SUCCESS) },
                // What is still to come is checked on delivery; everything else opens as the purchase it is.
                onClick = { nav.navigate(if (pending) S189VerifyDeliveryChallan(p.id) else S299Purchase(p.id)) })
        }
    }
}

// 188 — Create purchase order

@Composable
fun CreatePurchaseOrderScreen(nav: NavController, vm: MaterialsViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }; Messages(vm, snack)
    val prefill = nav.previousBackStackEntry?.savedStateHandle?.get<Long>(PO_MATERIAL)
    var supplier by rememberSaveable { mutableStateOf<Long?>(null) }
    var material by rememberSaveable { mutableStateOf(prefill ?: 0L) }
    var qty by rememberSaveable { mutableStateOf("") }
    var rate by rememberSaveable { mutableStateOf("") }
    var expected by rememberSaveable { mutableStateOf<LocalDate?>(null) }
    val number = "PO-%03d".format(java.util.Locale.ROOT, s.purchases.count { it.isPurchaseOrder || it.billNumber?.startsWith("PO-") == true } + 1)
    val m = s.material(material)
    LaunchedEffect(m?.id) { if (m != null && rate.isBlank()) s.averageRate(m.id)?.let { rate = BigDecimal.valueOf(it.paise, 2).stripTrailingZeros().toPlainString() } }
    val active = s.suppliers.filter { it.isActive }
    BlScreen("New purchase order", subtitle = number, onBack = { nav.popBackStack() }, snackbar = snack, bottomBar = {
        BlButton("Save Purchase Order", Modifier.weight(1f)) {
            val n = qty.replace(",", "").toBigDecimalOrNull(); val r = if (rate.isBlank()) Money.ZERO else Money.parse(rate)
            when {
                supplier == null -> vm.messages.tryEmit("Choose the supplier")
                m == null -> vm.messages.tryEmit("Choose the material")
                n == null || n.signum() <= 0 -> vm.messages.tryEmit("Enter the quantity")
                r == null || r.isNegative -> vm.messages.tryEmit("Enter a valid rate")
                else -> vm.saveOrder(supplier!!, m.id, n, r, expected?.toEpochDay(), number) { nav.popBackStack() }
            }
        }
    }) {
        if (active.isEmpty()) BlButton("Add a supplier first", Modifier.fillMaxWidth()) { nav.navigate(S185AddSupplier) }
        else BlDropdown(active.map { it.id }, supplier, { id -> s.supplier(id)?.name ?: "" }, { supplier = it }, fieldLabel = "Supplier", required = true, placeholder = "Choose supplier")
        BlDropdown(s.active, m, { "${it.name} (${it.unit})" }, { material = it.id }, fieldLabel = "Item", required = true, placeholder = if (s.active.isEmpty()) "Record a purchase first to add materials" else "Choose material")
        Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
            BlTextField(qty, { qty = it }, Modifier.weight(1f), label = "Quantity", required = true, suffix = m?.unit, style = FieldStyle.MONO, keyboardType = KeyboardType.Decimal)
            BlTextField(rate, { rate = it }, Modifier.weight(1f), label = "Agreed rate (₹)", style = FieldStyle.MONO, keyboardType = KeyboardType.Decimal)
        }
        BlDateField(expected, { expected = it }, label = "Expected delivery")
        BlText("An order adds nothing to stock or cost. Verify the challan on delivery to receive it.", BlTheme.type.bodySm, color = BlTheme.colors.onSurfaceSecondary)
    }
}

// 189 — Verify delivery challan

@Composable
fun VerifyChallanScreen(nav: NavController, purchaseId: Long, vm: MaterialsViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }; Messages(vm, snack)
    val p = s.purchase(purchaseId)
    val items = s.itemsOf(purchaseId); val one = items.singleOrNull()
    val received = items.map { rememberSaveable { mutableStateOf("") } }; val damaged = items.map { rememberSaveable { mutableStateOf("") } }
    var vehicle by rememberSaveable { mutableStateOf("") }
    var challan by rememberSaveable { mutableStateOf("") }
    BlScreen("Verify challan", loading = !s.loaded, subtitle = listOfNotNull(p?.billNumber, s.material(one?.materialId)?.name).joinToString(" • "), onBack = { nav.popBackStack() }, snackbar = snack, bottomBar = {
        if (p != null && p.status == PurchaseStatus.ORDERED) BlButton("Verify & Add to Stock", Modifier.weight(1f)) {
            val got = received.zip(damaged) { a, b -> (a.value.replace(",", "").toBigDecimalOrNull() ?: BigDecimal.ZERO) to if (b.value.isBlank()) BigDecimal.ZERO else b.value.replace(",", "").toBigDecimalOrNull() }
            if (got.any { (r, d) -> d == null || d.signum() < 0 || d > r }) vm.messages.tryEmit("Damaged quantity must be between 0 and the received quantity")
            else vm.receive(p, got.map { (r, d) -> r to d!! }, challan, vehicle) { nav.popBackStack() }
        }
    }) {
        if (p == null || items.isEmpty()) { if (s.loaded) BlEmptyState("search_off", "Order not found", ""); return@BlScreen }
        BlCard(Modifier.fillMaxWidth()) {
            BlKeyValue("Supplier", s.supplier(p.supplierId)?.name ?: "—", mono = false)
            items.forEach { item -> val m = s.material(item.materialId); if (one == null) BlText(m?.name.orEmpty(), BlTheme.type.titleSm)
                BlKeyValue("Ordered quantity", "${q(item.quantity)} ${m?.unit ?: ""}")
                BlKeyValue("Agreed rate", "${Money(item.ratePaise).inr()} / ${IndianFormat.perUnit(m?.unit.orEmpty())}") }
            if (p.status != PurchaseStatus.ORDERED) BlKeyValue("Status", p.status.label, mono = false)
        }
        if (p.status == PurchaseStatus.ORDERED) {
            BlTextField(vehicle, { vehicle = it }, label = "Vehicle No.", placeholder = "MP-09-GH-4821")
            BlTextField(challan, { challan = it }, label = "Challan No.", placeholder = "CH-408")
            if (one == null) BlText(stringResource(R.string.buy_order_lines), BlTheme.type.bodySm, color = BlTheme.colors.onSurfaceSecondary)
            items.forEachIndexed { n, item -> val m = s.material(item.materialId); val name = m?.name.orEmpty(); val unit = m?.unit.orEmpty()
                BlTextField(received[n].value, { received[n].value = it }, label = if (one != null) "Received Measured Qty ($unit)" else stringResource(R.string.buy_got, name, unit), required = one != null, style = FieldStyle.MONO, keyboardType = KeyboardType.Decimal)
                BlTextField(damaged[n].value, { damaged[n].value = it }, label = if (one != null) "Damaged on arrival" else stringResource(R.string.buy_got_damaged, name), style = FieldStyle.MONO, keyboardType = KeyboardType.Decimal, placeholder = "0")
                val r = received[n].value.replace(",", "").toBigDecimalOrNull()
                if (r != null && r.signum() > 0) BlText("Bill: ${q(r)} $unit × ${Money(item.ratePaise).inr()} = ${Money(item.ratePaise).times(r).inr()} (counted once, on ${s.supplier(p.supplierId)?.name ?: "the supplier"}'s account)",
                    BlTheme.type.monoSm, color = BlTheme.colors.onSurfaceSecondary)
            }
        }
        BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = BlSpace.md, vertical = 0.dp)) { BlNavRow(stringResource(R.string.buy_open_order), icon = "edit") { nav.navigate(S299Purchase(p.id)) } }
    }
}

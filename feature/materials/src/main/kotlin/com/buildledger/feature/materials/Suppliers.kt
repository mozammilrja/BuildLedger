package com.buildledger.feature.materials

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.buildledger.core.database.entity.SupplierEntity
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BadgeTone
import com.buildledger.core.designsystem.component.BlAlertBanner
import com.buildledger.core.designsystem.component.BlBadge
import com.buildledger.core.designsystem.component.BlButton
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlDateField
import com.buildledger.core.designsystem.component.BlDropdown
import com.buildledger.core.designsystem.component.BlEmptyState
import com.buildledger.core.designsystem.component.BlIconButton
import com.buildledger.core.designsystem.component.BlListCard
import com.buildledger.core.designsystem.component.BlListScreen
import com.buildledger.core.designsystem.component.BlOverline
import com.buildledger.core.designsystem.component.BlScreen
import com.buildledger.core.designsystem.component.BlSectionHeader
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.designsystem.component.BlTextField
import com.buildledger.core.designsystem.component.FieldStyle
import com.buildledger.core.finance.BalanceStatus
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import com.buildledger.core.model.PaymentMode
import com.buildledger.core.model.PaymentType
import com.buildledger.core.model.PurchaseStatus
import com.buildledger.core.navigation.S075PaymentDetail
import com.buildledger.core.navigation.S184SupplierDetail
import com.buildledger.core.navigation.S185AddSupplier
import com.buildledger.core.navigation.S186EditSupplier
import com.buildledger.core.navigation.S189VerifyDeliveryChallan
import com.buildledger.core.navigation.S190SupplierPayment
import com.buildledger.core.navigation.S299Purchase
import com.buildledger.core.ui.inr

// 183 — Suppliers directory

@Composable
fun SuppliersScreen(nav: NavController, vm: MaterialsViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val c = BlTheme.colors
    val active = s.suppliers.filter { it.isActive }
    BlListScreen("Suppliers", loading = !s.loaded, subtitle = "${active.size} active vendor${if (active.size == 1) "" else "s"}", onBack = { nav.popBackStack() },
        actions = { BlIconButton("add", "Add supplier", primary = true) { nav.navigate(S185AddSupplier) } }) {
        if (s.loaded && s.suppliers.isEmpty()) item { BlEmptyState("storefront", "No suppliers yet", "Add the shops and vendors you buy from.", primaryAction = "Add supplier", onPrimary = { nav.navigate(S185AddSupplier) }) }
        items(s.suppliers, key = { it.id }) { sup ->
            val sum = s.supplierSummary(sup.id)
            val (v, cap, col) = when {
                sum == null -> Triple("₹0", "No bills", c.onSurfaceSecondary)
                sum.status == BalanceStatus.DUE -> Triple(sum.outstanding.inr(), "Due", c.onSurface)
                sum.status == BalanceStatus.SETTLED -> Triple(Money.ZERO.inr(), "Settled", c.success)
                else -> Triple(sum.overpayment.inr(), if (sum.status == BalanceStatus.OVERPAID_PENDING) "Overpaid (unverified)" else "Advance", c.warning)
            }
            BlListCard(sup.name + if (!sup.isActive) " (inactive)" else "", subtitle = sup.materials.ifBlank { sup.phone.ifBlank { "—" } }, trailing = v, trailingCaption = cap, trailingColor = col,
                onClick = { nav.navigate(S184SupplierDetail(sup.id)) })
        }
    }
}

// 184 — Supplier detail

@Composable
fun SupplierDetailScreen(nav: NavController, supplierId: Long, vm: MaterialsViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val c = BlTheme.colors
    val sup = s.supplier(supplierId)
    val sum = s.supplierSummary(supplierId)
    BlScreen(sup?.name ?: "Supplier", loading = !s.loaded, subtitle = sup?.materials?.ifBlank { sup.phone }, onBack = { nav.popBackStack() },
        actions = { if (sup != null) BlIconButton("edit", "Edit supplier") { nav.navigate(S186EditSupplier(supplierId)) } }) {
        if (sup == null) { if (s.loaded) BlEmptyState("search_off", "Supplier not found", ""); return@BlScreen }
        BlCard(Modifier.fillMaxWidth(), verticalSpacing = 4.dp) {
            BlOverline(if (sum != null && sum.overpayment.isPositive) "Paid beyond bills" else "Balance payable")
            BlText(when { sum == null -> Money.ZERO.inr(); sum.overpayment.isPositive -> sum.overpayment.inr(); else -> sum.outstanding.inr() }, BlTheme.type.displayLgMobile,
                color = if (sum != null && sum.overpayment.isPositive) c.warning else c.onSurface)
            BlText("Billed ${(sum?.totalCost ?: Money.ZERO).inr()} • Paid ${(sum?.totalPaid ?: Money.ZERO).inr()}", BlTheme.type.monoSm, color = c.onSurfaceSecondary)
        }
        if (sum != null && sum.status == BalanceStatus.OVERPAID_PENDING) BlAlertBanner("Overpaid ${sum.overpayment.inr()}",
            "Payments to ${sup.name} exceed delivered bills. Verify it or record a refund; it is never set against other accounts.")
        BlButton("Record Payment to Supplier", Modifier.fillMaxWidth()) { nav.navigate(S190SupplierPayment(supplierId)) }
        val bills = s.purchases.filter { it.supplierId == supplierId }
        if (bills.isNotEmpty()) {
            BlSectionHeader("Bills & orders (${bills.size})")
            bills.forEach { p ->
                val total = s.itemsOf(p.id).fold(Money(p.transportPaise)) { a, i -> a + Money(i.ratePaise).times(i.quantity) }
                val names = s.itemsOf(p.id).joinToString { "${s.material(it.materialId)?.name ?: "Item"} ${q(it.quantity)}" }
                BlListCard(p.billNumber?.ifBlank { null } ?: "Bill #${p.id}", subtitle = "${IndianFormat.date(p.epochDay)} • $names", trailing = total.inr(),
                    trailingCaption = p.status.label, trailingColor = if (p.status == PurchaseStatus.CANCELLED) c.onSurfaceMuted else c.onSurface,
                    onClick = { nav.navigate(if (p.status == PurchaseStatus.ORDERED) S189VerifyDeliveryChallan(p.id) else S299Purchase(p.id)) })
            }
        }
        val pays = s.supplierPayments(supplierId).sortedByDescending { it.epochDay }
        if (pays.isNotEmpty()) {
            BlSectionHeader("Payments (${pays.size})")
            pays.forEach { p ->
                val gone = p.deletedAt != null || s.finance.ledger.payments.any { it.reversesPaymentId == p.id && it.deletedAt == null }
                BlListCard("${p.type.label} • ${p.mode.label}", subtitle = listOf(IndianFormat.date(p.epochDay), p.reference).filter { it.isNotBlank() }.joinToString(" • "),
                    trailing = (if (p.type == PaymentType.REFUND || p.type == PaymentType.REVERSAL) "−" else "") + Money(p.amountPaise).inr(),
                    trailingCaption = if (gone) "Not counted" else p.verification.label, trailingColor = if (gone) c.onSurfaceMuted else c.onSurface, onClick = { nav.navigate(S075PaymentDetail(p.id)) })
            }
        }
    }
}

// 185 / 186 — Add / edit supplier

@Composable
fun SupplierFormScreen(nav: NavController, supplierId: Long?, vm: MaterialsViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }; Messages(vm, snack)
    val existing = supplierId?.let { s.supplier(it) }
    var loaded by rememberSaveable { mutableStateOf(supplierId == null) }
    var name by rememberSaveable { mutableStateOf("") }
    var phone by rememberSaveable { mutableStateOf("") }
    var materials by rememberSaveable { mutableStateOf("") }
    var contact by rememberSaveable { mutableStateOf("") }
    var gstin by rememberSaveable { mutableStateOf("") }
    var active by rememberSaveable { mutableStateOf(true) }
    LaunchedEffect(existing) { if (existing != null && !loaded) { name = existing.name; phone = existing.phone; materials = existing.materials; contact = existing.contactPerson; gstin = existing.gstin; active = existing.isActive; loaded = true } }
    BlScreen(if (supplierId == null) "Add supplier" else "Edit supplier", subtitle = if (supplierId == null) "New vendor" else existing?.name, onBack = { nav.popBackStack() }, snackbar = snack, bottomBar = {
        BlButton(if (supplierId == null) "Save Supplier" else "Update Supplier", Modifier.weight(1f)) {
            val base = existing ?: SupplierEntity(name = "", createdAt = 0, updatedAt = 0)
            vm.saveSupplier(base.copy(name = name.trim(), phone = phone.trim(), materials = materials.trim(), contactPerson = contact.trim(), gstin = gstin.trim(), isActive = active)) { nav.popBackStack() }
        }
    }) {
        BlTextField(name, { name = it }, label = if (supplierId == null) "Supplier / Firm Name" else "Supplier Name", required = true, placeholder = "e.g. Verma Timber & Ply")
        BlTextField(phone, { phone = it }, label = "Phone Number", keyboardType = KeyboardType.Phone, placeholder = "+91 98XXX XXXXX")
        BlTextField(materials, { materials = it }, label = "Materials supplied", placeholder = "Cement, Sand & Aggregate")
        BlTextField(contact, { contact = it }, label = "Contact person", placeholder = "Optional")
        BlTextField(gstin, { gstin = it }, label = "GSTIN", placeholder = "Optional, 15 characters")
        if (supplierId != null) BlDropdown(listOf(true, false), active, { if (it) "Active" else "Inactive (hidden from new purchases)" }, { active = it }, fieldLabel = "Status")
    }
}

// 190 — Supplier payment

@Composable
fun SupplierPaymentScreen(nav: NavController, supplierId: Long, vm: MaterialsViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }; Messages(vm, snack)
    val sup = s.supplier(supplierId)
    val due = s.supplierSummary(supplierId)?.outstanding ?: Money.ZERO
    var amount by rememberSaveable { mutableStateOf("") }
    var mode by rememberSaveable { mutableStateOf(PaymentMode.UPI) }
    var date by rememberSaveable { mutableStateOf(vm.today) }
    var ref by rememberSaveable { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    BlScreen("Supplier payment", subtitle = sup?.name, onBack = { nav.popBackStack() }, snackbar = snack, bottomBar = {
        BlButton("Record Payment", Modifier.weight(1f), enabled = !saving) {
            val m = Money.parse(amount)
            if (m == null || !m.isPositive) { vm.messages.tryEmit("Enter the amount paid"); return@BlButton }
            saving = true
            vm.paySupplier(supplierId, m, mode, date.toEpochDay(), ref) { nav.popBackStack() }
            saving = false
        }
    }) {
        BlTextField(amount, { amount = it }, label = "Amount Paid (₹)", required = true, style = FieldStyle.MONO, keyboardType = KeyboardType.Decimal,
            placeholder = if (due.isPositive) IndianFormat.rupees(due, symbol = false) else "0")
        if (due.isPositive) BlText("Balance payable: ${due.inr()}", BlTheme.type.monoSm, color = BlTheme.colors.onSurfaceSecondary)
        BlDropdown(listOf(PaymentMode.UPI, PaymentMode.CASH, PaymentMode.BANK_TRANSFER, PaymentMode.CHEQUE, PaymentMode.OTHER), mode, { it.label }, { mode = it }, fieldLabel = "Payment Mode")
        BlDateField(date, { date = it }, label = "Date", maxDate = vm.today)
        BlTextField(ref, { ref = it }, label = "Reference", placeholder = "UTR / cheque no. (optional)")
        val m = Money.parse(amount)
        if (m != null && m > due) BlAlertBanner("More than the balance payable", "The extra ${(m - due).inr()} will show as an overpayment to this supplier until verified. It is never set against other dues.", tone = BadgeTone.WARNING)
    }
}

// 191 — Rate comparison

@Composable
fun RateComparisonScreen(nav: NavController, vm: MaterialsViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val c = BlTheme.colors
    val bought = s.materials.filter { m -> s.items.any { it.materialId == m.id } }
    var materialId by rememberSaveable { mutableStateOf(0L) }
    val m = s.material(materialId) ?: bought.firstOrNull()
    // Latest rate per supplier for this material, from bills and orders.
    val quotes = m?.let { mat ->
        s.items.filter { it.materialId == mat.id }.mapNotNull { i -> s.purchase(i.purchaseId)?.let { p -> Triple(p.supplierId, Money(i.ratePaise), p.epochDay) } }
            .groupBy { it.first }.map { (sid, l) -> l.maxBy { it.third }.let { Triple(sid, it.second, it.third) } to l.size }.sortedBy { it.first.second }
    } ?: emptyList()
    BlListScreen("Rate comparison", loading = !s.loaded, subtitle = m?.name ?: "No purchases yet", onBack = { nav.popBackStack() }) {
        if (bought.isNotEmpty()) item { BlDropdown(bought, m, { it.name }, { materialId = it.id }, fieldLabel = "Material") }
        if (s.loaded && quotes.isEmpty()) item { BlEmptyState("compare_arrows", "No rates to compare", "Rates appear once a material is bought or ordered from suppliers.") }
        items(quotes, key = { it.first.first }) { (q0, count) ->
            val (sid, rate, day) = q0
            val lowest = quotes.first().first.second == rate
            BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(BlSpace.md), borderColor = if (lowest && quotes.size > 1) c.success else c.border) {
                Row {
                    BlText(s.supplier(sid)?.name ?: "Supplier", BlTheme.type.titleMd, Modifier.weight(1f).padding(end = BlSpace.sm))
                    BlText("${rate.inr()} / ${IndianFormat.perUnit(m?.unit.orEmpty())}", BlTheme.type.monoMd)
                }
                Row {
                    BlText("Last ${IndianFormat.date(day)} • $count bill${if (count == 1) "" else "s"}", BlTheme.type.bodySm, Modifier.weight(1f).padding(end = BlSpace.sm), color = c.onSurfaceSecondary)
                    if (lowest && quotes.size > 1) BlBadge("Lowest", tone = BadgeTone.SUCCESS)
                }
            }
        }
    }
}

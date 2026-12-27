package com.buildledger.feature.materials

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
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
import com.buildledger.core.database.entity.PurchaseEntity
import com.buildledger.core.database.entity.PurchaseItemEntity
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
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
import com.buildledger.core.designsystem.component.BlInfoNote
import com.buildledger.core.designsystem.component.BlKeyValue
import com.buildledger.core.designsystem.component.BlNavRow
import com.buildledger.core.designsystem.component.BlOverline
import com.buildledger.core.designsystem.component.BlScreen
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.designsystem.component.BlTextField
import com.buildledger.core.designsystem.component.FieldStyle
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import com.buildledger.core.model.PurchaseStatus
import com.buildledger.core.navigation.S179RecordMaterialPurchase
import com.buildledger.core.navigation.S184SupplierDetail
import com.buildledger.core.navigation.S298WorkCategory
import com.buildledger.core.ui.inr
import java.math.BigDecimal
import java.time.LocalDate

private const val STORE = 0L

/** 299 — One purchase: what it cost, from whom, for which work. It can be corrected, or taken back when it was recorded by mistake. */
@Composable
fun PurchaseScreen(nav: NavController, purchaseId: Long, vm: MaterialsViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle(); val snack = remember { SnackbarHostState() }; Messages(vm, snack); val c = BlTheme.colors
    val p = s.purchase(purchaseId); val lines = s.itemsOf(purchaseId); val off = p?.status == PurchaseStatus.CANCELLED; val order = p?.isPurchaseOrder == true; val seller = s.supplier(p?.supplierId)?.name.orEmpty(); val works = lines.map { s.account(s.usedFor(it)) }
    var correcting by rememberSaveable { mutableStateOf(false) }; var asking by remember { mutableStateOf(false) }
    val total = lines.fold(Money(p?.transportPaise ?: 0)) { a, i -> a + Money(i.ratePaise).times(i.quantity) }
    BlScreen(stringResource(if (order) R.string.buy_order else R.string.buy_title), loading = !s.loaded, subtitle = seller, onBack = { nav.popBackStack() }, snackbar = snack, bottomBar = if (p == null || off) null else ({
        BlButton(stringResource(R.string.buy_back), Modifier.weight(1f), style = BlButtonStyle.SECONDARY, icon = "undo", horizontalPadding = BlSpace.sm) { asking = true }
        BlButton(stringResource(R.string.buy_correct), Modifier.weight(1f), icon = "edit", horizontalPadding = BlSpace.sm) { correcting = true }
    })) {
        if (p == null) { if (s.loaded) BlEmptyState("search_off", stringResource(R.string.buy_gone), ""); return@BlScreen }
        BlCard(Modifier.fillMaxWidth(), verticalSpacing = BlSpace.xs) {
            Row(verticalAlignment = Alignment.CenterVertically) { BlOverline(stringResource(R.string.buy_cost), Modifier.weight(1f).padding(end = BlSpace.sm)); BlBadge(p.status.label, tone = if (off) BadgeTone.NEUTRAL else if (p.status == PurchaseStatus.ORDERED) BadgeTone.WARNING else BadgeTone.SUCCESS) }
            BlText(total.inr(), BlTheme.type.displayLgMobile, color = if (off) c.onSurfaceMuted else c.onSurface, maxLines = 1)
            if (off) BlText(stringResource(R.string.buy_off), BlTheme.type.bodyMd, color = c.onSurfaceSecondary) else if (order) BlText(stringResource(R.string.buy_ordered), BlTheme.type.bodyMd, color = c.onSurfaceSecondary)
        }
        BlCard(Modifier.fillMaxWidth(), verticalSpacing = BlSpace.xs) {
            BlText(stringResource(R.string.buy_lines), BlTheme.type.titleSm, color = c.onSurfaceSecondary)
            lines.forEach { i -> val m = s.material(i.materialId)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end = BlSpace.sm)) { BlText(m?.name.orEmpty(), BlTheme.type.titleSm); BlText(stringResource(R.string.buy_line, q(i.quantity), m?.unit.orEmpty(), Money(i.ratePaise).inr()), BlTheme.type.bodySm, color = c.onSurfaceSecondary)
                        if (lines.size > 1 && !order && !off) BlText(s.account(s.usedFor(i))?.let { stringResource(R.string.buy_for_work, it.code, it.name) } ?: stringResource(R.string.buy_store), BlTheme.type.bodySm, color = c.onSurfaceSecondary)
                        if (i.damagedQuantity.signum() > 0) BlText(stringResource(R.string.buy_damaged, q(i.damagedQuantity), m?.unit.orEmpty()), BlTheme.type.bodySm, color = c.warning) }
                    BlText(Money(i.ratePaise).times(i.quantity).inr(), BlTheme.type.monoSm)
                } }
            if (p.transportPaise > 0) BlKeyValue(stringResource(R.string.buy_transport), Money(p.transportPaise).inr())
            BlDivider(); BlKeyValue(stringResource(R.string.buy_total), total.inr(), emphasis = true)
            if (!order && !off) BlNavRow(stringResource(R.string.buy_more), icon = "add", subtitle = stringResource(R.string.buy_more_hint)) { nav.navigate(S179RecordMaterialPurchase(accountId = works.filterNotNull().firstOrNull()?.id ?: 0, purchaseId = p.id)) }
        }
        BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = BlSpace.md, vertical = BlSpace.xs), verticalSpacing = 0.dp) {
            BlNavRow(seller, icon = "local_shipping", subtitle = stringResource(R.string.buy_from)) { nav.navigate(S184SupplierDetail(p.supplierId)) }
            BlKeyValue(stringResource(if (order) R.string.buy_ordered_on else R.string.buy_day), IndianFormat.date(p.epochDay)); BlKeyValue(stringResource(R.string.buy_number), p.billNumber ?: stringResource(R.string.buy_no_number))
            if (p.notes.isNotBlank()) BlText(p.notes, BlTheme.type.bodySm, Modifier.padding(vertical = BlSpace.xs), color = c.onSurfaceSecondary)
            if (!order && !off) { if (works.all { it == null }) BlKeyValue(stringResource(R.string.buy_for), stringResource(R.string.buy_store), mono = false)
                works.filterNotNull().distinctBy { it.id }.forEach { work -> BlNavRow(stringResource(R.string.buy_for_work, work.code, work.name), icon = "construction", subtitle = stringResource(R.string.buy_for_hint)) { nav.navigate(S298WorkCategory(work.categoryId)) } } }
        }
        if (!off) BlInfoNote(stringResource(R.string.buy_note), icon = "info")
    }
    if (p == null) return
    if (correcting) CorrectSheet(s, p, lines, vm) { correcting = false }
    if (asking) BlConfirmDialog(stringResource(if (order) R.string.buy_back_order_ask else R.string.buy_back_ask), if (order) stringResource(R.string.buy_back_order_body) else stringResource(R.string.buy_back_body, total.inr(), seller), stringResource(R.string.buy_back), icon = "undo",
        onConfirm = { asking = false; vm.takeBack(p.id) }, onDismiss = { asking = false })
}

/** Quantity, price and work of every line, the day, the number and the supplier. */
@Composable
private fun CorrectSheet(s: MaterialsSnapshot, p: PurchaseEntity, lines: List<PurchaseItemEntity>, vm: MaterialsViewModel, onDismiss: () -> Unit) {
    val quantity = lines.map { i -> rememberSaveable { mutableStateOf(plain(i.quantity)) } }; val rate = lines.map { i -> rememberSaveable { mutableStateOf(plain(BigDecimal.valueOf(i.ratePaise, 2))) } }
    var day by rememberSaveable { mutableStateOf(LocalDate.ofEpochDay(p.epochDay)) }; var number by rememberSaveable { mutableStateOf(p.billNumber.orEmpty()) }; var supplier by rememberSaveable { mutableStateOf(p.supplierId) }; val work = lines.map { i -> rememberSaveable { mutableStateOf(s.usedFor(i) ?: STORE) } }; val many = lines.size > 1; val nothing = stringResource(R.string.buy_nothing_left)
    var transport by rememberSaveable { mutableStateOf(if (p.transportPaise > 0) plain(BigDecimal.valueOf(p.transportPaise, 2)) else "") }; val wrongTransport = stringResource(R.string.buy_wrong_transport)
    val store = stringResource(R.string.buy_store); val wrongQuantity = stringResource(R.string.buy_wrong_quantity); val wrongRate = stringResource(R.string.buy_wrong_rate)
    @Composable fun UsedFor(n: Int) { if (!p.isPurchaseOrder) BlDropdown(listOf(STORE) + s.accounts.filter { it.archivedAt == null || it.id == work[n].value }.map { it.id }, work[n].value, { id -> s.account(id)?.let { "Account ${it.code} — ${it.name}" } ?: store }, { work[n].value = it }, fieldLabel = stringResource(R.string.buy_for)) }
    BlBottomSheet(stringResource(R.string.buy_correct_title), onDismiss) {
        Column(Modifier.padding(horizontal = BlSpace.page), verticalArrangement = Arrangement.spacedBy(BlSpace.md)) {
            if (many) BlText(stringResource(R.string.buy_zero), BlTheme.type.bodySm, color = BlTheme.colors.onSurfaceSecondary)
            lines.forEachIndexed { n, i -> val m = s.material(i.materialId); if (many) BlText(m?.name.orEmpty(), BlTheme.type.titleSm)
                Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
                    BlTextField(quantity[n].value, { quantity[n].value = it }, Modifier.weight(1f), label = if (many) stringResource(R.string.buy_quantity_of, m?.name.orEmpty()) else stringResource(R.string.buy_quantity), suffix = m?.unit, style = FieldStyle.MONO, keyboardType = KeyboardType.Decimal)
                    BlTextField(rate[n].value, { rate[n].value = it }, Modifier.weight(1f), label = if (many) stringResource(R.string.buy_rate_of, m?.name.orEmpty()) else stringResource(R.string.buy_rate), style = FieldStyle.MONO, keyboardType = KeyboardType.Decimal)
                }
                if (many) { UsedFor(n); BlDivider() } }
            Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
                BlDateField(day, { day = it }, Modifier.weight(1f), label = stringResource(if (p.isPurchaseOrder) R.string.buy_ordered_on else R.string.buy_day), maxDate = vm.today); BlTextField(number, { number = it }, Modifier.weight(1f), label = stringResource(R.string.buy_number))
            }
            BlTextField(transport, { transport = it }, label = stringResource(R.string.buy_transport_field), style = FieldStyle.MONO, keyboardType = KeyboardType.Decimal)
            BlDropdown(s.suppliers.filter { it.isActive || it.id == p.supplierId }.map { it.id }, supplier, { id -> s.supplier(id)?.name.orEmpty() }, { supplier = it }, fieldLabel = stringResource(R.string.buy_from))
            if (!many) UsedFor(0)
            BlButton(stringResource(R.string.buy_save), Modifier.fillMaxWidth()) {
                val new = lines.mapIndexed { n, i -> val a = quantity[n].value.replace(",", "").toBigDecimalOrNull(); val r = Money.parse(rate[n].value)
                    if (a == null || a.signum() < 0 || !many && a.signum() == 0) { vm.messages.tryEmit(wrongQuantity); return@BlButton }; if (r == null || r.isNegative) { vm.messages.tryEmit(wrongRate); return@BlButton }
                    // A delivered bill is for what arrived; an order hasn't arrived yet.
                    i.copy(quantity = a, ratePaise = r.paise, receivedQuantity = if (p.status == PurchaseStatus.ORDERED) BigDecimal.ZERO else if (i.receivedQuantity.compareTo(i.quantity) == 0) a else i.receivedQuantity.min(a)) }
                val kept = new.zip(work).filter { it.first.quantity.signum() > 0 }; if (kept.isEmpty()) { vm.messages.tryEmit(nothing); return@BlButton }
                val extra = if (transport.isBlank()) Money.ZERO else Money.parse(transport); if (extra == null || extra.isNegative) { vm.messages.tryEmit(wrongTransport); return@BlButton }
                vm.correct(p.copy(transportPaise = extra.paise, supplierId = supplier, billNumber = number.trim().ifBlank { null }, epochDay = day.toEpochDay()), kept.map { it.first }, kept.map { (_, w) -> w.value.takeIf { it != STORE } }, onDismiss)
            }
        }
    }
}

private fun plain(v: BigDecimal): String = v.stripTrailingZeros().toPlainString()

package com.buildledger.feature.plan

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.buildledger.core.data.repo.HouseSnapshot
import com.buildledger.core.data.repo.QuotationDetail
import com.buildledger.core.database.entity.EstimateItemEntity
import com.buildledger.core.database.entity.QuotationEntity
import com.buildledger.core.database.entity.QuotationItemEntity
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BadgeTone
import com.buildledger.core.designsystem.component.BlAlertBanner
import com.buildledger.core.designsystem.component.BlBadge
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlConfirmDialog
import com.buildledger.core.designsystem.component.BlDateField
import com.buildledger.core.designsystem.component.BlDropdown
import com.buildledger.core.designsystem.component.BlEmptyState
import com.buildledger.core.designsystem.component.BlInfoNote
import com.buildledger.core.designsystem.component.BlKeyValue
import com.buildledger.core.designsystem.component.BlOverline
import com.buildledger.core.designsystem.component.BlScreen
import com.buildledger.core.designsystem.component.BlSegmented
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.finance.plan.HouseEstimate
import com.buildledger.core.model.EstimateType
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import com.buildledger.core.model.OwnerType
import com.buildledger.core.model.QuotationStatus
import com.buildledger.core.navigation.S031WorkOverview
import com.buildledger.core.navigation.S189VerifyDeliveryChallan
import com.buildledger.core.navigation.S281Quotation
import com.buildledger.core.navigation.S282CompareQuotations
import com.buildledger.core.navigation.navigateReplacing
import com.buildledger.core.ui.inr
import com.buildledger.core.ui.rememberOpen
import java.math.BigDecimal
import java.time.LocalDate

private fun q(v: BigDecimal) = IndianFormat.quantity(v)

/** 280 — Offers, grouped by what they are for. */
@Composable
fun QuotationsScreen(nav: NavController, vm: HouseViewModel = hiltViewModel()) = HouseScreen(stringResource(R.string.quotes), nav, vm) { h ->
    if (h.quotations.isEmpty()) BlEmptyState("description", stringResource(R.string.quotes_empty), stringResource(R.string.quotes_empty_body))
    h.quotations.groupBy { it.q.subject.lowercase() }.values.forEach { offers ->
        val subject = offers.first().q.subject; BlOverline(subject)
        offers.forEach { d -> BlCard(Modifier.fillMaxWidth(), onClick = { nav.navigate(S281Quotation(d.q.id)) }) { BlText(d.q.partyName, BlTheme.type.titleMd); BlText(d.quote.total.inr(), BlTheme.type.monoMd); Status(d.q, vm) } }
        if (offers.size > 1) Second(R.string.quotes_compare, "compare") { nav.navigate(S282CompareQuotations(subject)) }
    }
    Primary(R.string.quotes_add, "add") { nav.navigate(S281Quotation()) }; BlInfoNote(stringResource(R.string.quotes_hint))
}

@Composable
private fun Status(q: QuotationEntity, vm: HouseViewModel) {
    val expired = q.status == QuotationStatus.OPEN && q.validUntilEpochDay != null && q.validUntilEpochDay!! < vm.today.toEpochDay()
    BlBadge(if (expired) stringResource(R.string.quotes_expired) else q.status.label, tone = when { expired -> BadgeTone.WARNING; q.status == QuotationStatus.ACCEPTED -> BadgeTone.SUCCESS; else -> BadgeTone.NEUTRAL })
}

private class Draft(name: String = "", quantity: String = "", unit: String = "", rate: String = "") { var name by mutableStateOf(name); var quantity by mutableStateOf(quantity); var unit by mutableStateOf(unit); var rate by mutableStateOf(rate)
    val empty get() = name.isBlank() && quantity.isBlank() && rate.isBlank() }

/** 281 — One offer: enter it, change it, accept or decline it. */
@Composable
fun QuotationScreen(nav: NavController, id: Long, subject: String, vm: HouseViewModel = hiltViewModel()) = HouseScreen(stringResource(R.string.quote), nav, vm) { h ->
    val d = h.quotations.firstOrNull { it.q.id == id }; if (id > 0 && d == null) { Gone(); return@HouseScreen }
    // Two offers for one job may be meant (half the walls each), but mostly it is a mistake that doubles the cost: said, not forbidden.
    val others = h.quotations.filter { it.q.id != id && it.q.status == QuotationStatus.ACCEPTED && it.q.subject.trim().equals((d?.q?.subject ?: subject).trim(), ignoreCase = true) }
    if (others.isNotEmpty() && (d != null || subject.isNotBlank())) BlAlertBanner(stringResource(R.string.quote_twice), stringResource(R.string.quote_twice_hint, others.joinToString { "${it.q.partyName} (${it.quote.total.inr()})" }), tone = BadgeTone.WARNING, icon = "warning")
    if (d != null && d.q.status == QuotationStatus.ACCEPTED) { Accepted(d, nav, vm); return@HouseScreen }
    val suppliers by vm.suppliers.collectAsStateWithLifecycle()
    var what by rememberSaveable { mutableStateOf(d?.q?.subject ?: subject) }; var party by rememberSaveable { mutableStateOf(d?.q?.partyName.orEmpty()) }; var supplier by rememberSaveable { mutableStateOf(d?.q?.supplierId) }; var goods by rememberSaveable { mutableStateOf(d?.q?.supplierId != null) }
    var day by rememberSaveable { mutableStateOf(d?.q?.epochDay ?: vm.today.toEpochDay()) }; var valid by rememberSaveable { mutableStateOf(d?.q?.validUntilEpochDay) }
    fun m(v: Long?) = if (v == null || v == 0L) "" else IndianFormat.rupees(Money(v), symbol = false)
    var discount by rememberSaveable { mutableStateOf(m(d?.q?.discountPaise)) }; var transport by rememberSaveable { mutableStateOf(m(d?.q?.transportPaise)) }; var tax by rememberSaveable { mutableStateOf(d?.q?.taxBp?.takeIf { it > 0 }?.let(::percentText).orEmpty()) }; var notes by rememberSaveable { mutableStateOf(d?.q?.notes.orEmpty()) }
    val rows = rememberSaveable(saver = listSaver(save = { l -> l.flatMap { listOf(it.name, it.quantity, it.unit, it.rate) } }, restore = { l -> l.chunked(4).map { Draft(it[0], it[1], it[2], it[3]) }.toMutableStateList() })) { mutableStateListOf<Draft>().apply { d?.items?.forEach { add(Draft(it.description, it.quantity.stripTrailingZeros().toPlainString(), it.unit, m(it.ratePaise))) }; if (isEmpty()) add(Draft()) } }; var e by remember { mutableStateOf(emptyMap<String, String>()) }; var gone by remember { mutableStateOf(false) }
    fun entity() = (d?.q ?: QuotationEntity(projectId = h.projectId, subject = "", partyName = "", epochDay = 0, createdAt = 0, updatedAt = 0)).copy(subject = what, partyName = party, supplierId = if (goods) supplier else null, epochDay = day, validUntilEpochDay = valid, discountPaise = money(discount)?.paise ?: -1, transportPaise = money(transport)?.paise ?: -1, taxBp = basisPoints(tax) ?: -1, notes = notes.trim())
    fun items() = rows.filter { !it.empty }.map { QuotationItemEntity(quotationId = 0, description = it.name, quantity = decimal(it.quantity), unit = it.unit, ratePaise = Money.parse(it.rate)?.paise ?: 0) }
    BlCard(Modifier.fillMaxWidth()) {
        Field(R.string.quote_subject, what, e["subject"]) { what = it }; BlSegmented(listOf(false to stringResource(R.string.quote_work), true to stringResource(R.string.quote_goods)), goods, { goods = it })
        if (goods && suppliers.isNotEmpty()) BlDropdown(suppliers, suppliers.firstOrNull { it.id == supplier }, { it.name }, { supplier = it.id; party = it.name }, fieldLabel = stringResource(R.string.quote_supplier)); Field(R.string.quote_party, party, e["party"]) { party = it }
        BlDateField(LocalDate.ofEpochDay(day), { day = it.toEpochDay() }, label = stringResource(R.string.quote_day), maxDate = vm.today, error = e["date"]); BlDateField(valid?.let(LocalDate::ofEpochDay), { valid = it.toEpochDay() }, label = stringResource(R.string.quote_valid), error = e["valid"])
    }
    BlOverline(stringResource(R.string.quote_items)); e["items"]?.let { BlText(it, BlTheme.type.bodyMd, color = BlTheme.colors.error) }
    rows.forEachIndexed { i, r -> BlCard(Modifier.fillMaxWidth()) { Field(R.string.quote_item, r.name) { r.name = it }; Field(R.string.stage_quantity, r.quantity, number = true) { r.quantity = it }; Field(R.string.stage_unit, r.unit) { r.unit = it }; Field(R.string.quote_rate, r.rate, number = true) { r.rate = it }; if (rows.size > 1) Quiet(R.string.quote_remove_item) { rows.removeAt(i) } } }
    Second(R.string.quote_add_item, "add") { rows += Draft() }
    BlCard(Modifier.fillMaxWidth()) {
        Field(R.string.quote_discount, discount, number = true) { discount = it }; Field(R.string.quote_transport, transport, number = true) { transport = it }; Field(R.string.quote_tax, tax, e["extras"], number = true) { tax = it }; Field(R.string.stage_notes, notes) { notes = it }
        BlKeyValue(stringResource(R.string.quote_total), QuotationDetail(entity().let { it.copy(discountPaise = it.discountPaise.coerceAtLeast(0), transportPaise = it.transportPaise.coerceAtLeast(0), taxBp = it.taxBp.coerceAtLeast(0)) }, items()).quote.total.inr(), emphasis = true)
    }
    Primary(R.string.save) { vm.save({ e = it }, { n: Long -> if (id == 0L) nav.navigateReplacing(S281Quotation(n)) else vm.messages.tryEmit(vm.text(R.string.saved)) }) { vm.repo.saveQuotation(entity(), items()) } }
    if (d != null) { Accept(d, vm); if (d.q.status == QuotationStatus.OPEN) Quiet(R.string.quote_decline) { vm.run { vm.repo.decline(id, true) } } else Quiet(R.string.quote_reopen) { vm.run { vm.repo.decline(id, false) } }; Quiet(R.string.delete) { gone = true } }
    if (gone) BlConfirmDialog(stringResource(R.string.quote_delete), "", stringResource(R.string.delete), onConfirm = { gone = false; vm.run { vm.repo.deleteQuotation(id); nav.popBackStack() } }, onDismiss = { gone = false })
}

@Composable
private fun Accept(d: QuotationDetail, vm: HouseViewModel) {
    val categories by vm.categories.collectAsStateWithLifecycle(); var asking by remember { mutableStateOf(false) }; var category by rememberSaveable { mutableStateOf<Long?>(null) }; val goods = d.q.supplierId != null;
    fun problem(m: Map<String, String>) { m.values.firstOrNull()?.let(vm.messages::tryEmit) }
    BlCard(Modifier.fillMaxWidth()) {
        BlText(stringResource(if (goods) R.string.quote_accept_order else R.string.quote_accept_work, d.quote.total.inr()), BlTheme.type.bodyMd)
        if (!goods) BlDropdown(categories, categories.firstOrNull { it.id == category }, { it.name }, { category = it.id }, fieldLabel = stringResource(R.string.quote_category))
        Primary(R.string.quote_accept, "check_circle") { if (!goods && category == null) vm.messages.tryEmit(vm.text(R.string.quote_category_missing)) else asking = true }
    }
    if (asking) BlConfirmDialog(stringResource(R.string.quote_accept), stringResource(if (goods) R.string.quote_accept_order else R.string.quote_accept_work, d.quote.total.inr()), stringResource(R.string.quote_accept), onConfirm = { asking = false; vm.save(::problem, { _: Long -> }) { if (goods) vm.repo.acceptAsOrder(d.q.id, d.q.supplierId!!) else vm.repo.acceptAsWork(d.q.id, category!!) } }, onDismiss = { asking = false }, icon = "check_circle", destructive = false)
}

@Composable
private fun Accepted(d: QuotationDetail, nav: NavController, vm: HouseViewModel) {
    BlAlertBanner(stringResource(R.string.quote_accepted), stringResource(if (d.q.resultType == OwnerType.PURCHASE) R.string.quote_accepted_order else R.string.quote_accepted_work), tone = BadgeTone.SUCCESS, icon = "check_circle", onClick = d.q.resultId?.let { r -> { if (d.q.resultType == OwnerType.PURCHASE) nav.navigate(S189VerifyDeliveryChallan(r)) else nav.navigate(S031WorkOverview(r)) } })
    BlCard(Modifier.fillMaxWidth()) { BlText(d.q.partyName, BlTheme.type.headlineSm); d.items.forEach { BlKeyValue("${it.description}, ${q(it.quantity)} ${it.unit}", Money(it.ratePaise).times(it.quantity).inr()) }
        d.quote.let { x -> if (x.discount.isPositive) BlKeyValue(stringResource(R.string.quote_discount), "−" + x.discount.inr()); if (x.transport.isPositive) BlKeyValue(stringResource(R.string.quote_transport), x.transport.inr()); if (x.tax.isPositive) BlKeyValue(stringResource(R.string.quote_tax), x.tax.inr()); BlKeyValue(stringResource(R.string.quote_total), x.total.inr(), emphasis = true) } }
}

/** 282 — Offers for the same thing, item by item. */
@Composable
fun CompareScreen(nav: NavController, subject: String, vm: HouseViewModel = hiltViewModel()) = HouseScreen(stringResource(R.string.quotes_compare), nav, vm) { h ->
    val x = h.comparison(subject); val c = BlTheme.colors; if (x.quotes.isEmpty()) { BlEmptyState("compare", stringResource(R.string.quotes_empty), stringResource(R.string.quotes_empty_body)); return@HouseScreen }
    BlText(subject, BlTheme.type.headlineMd)
    x.best?.let { BlAlertBanner(stringResource(R.string.compare_best, it.party), stringResource(R.string.compare_best_hint, it.total.inr()), tone = BadgeTone.SUCCESS, icon = "check_circle") }
    x.quotes.sortedBy { it.total }.forEach { o -> val miss = x.missing(o); Item(o.party + " · " + o.total.inr(), if (miss > 0) stringResource(R.string.compare_missing, miss) else stringResource(R.string.compare_complete), open = { nav.navigate(S281Quotation(o.id)) }) }
    BlOverline(stringResource(R.string.quote_items))
    x.rows.forEach { r -> BlCard(Modifier.fillMaxWidth()) { BlText("${r.description} (${r.unit})", BlTheme.type.titleMd); x.quotes.forEach { o -> val l = r.rates[o.id]; val low = l != null && l.rate == r.cheapest; BlKeyValue(o.party, l?.let { "${it.rate.inr()} × ${q(it.quantity)}" } ?: "—", valueColor = if (low) c.success else c.onSurface) } } }
    BlInfoNote(stringResource(R.string.compare_hint))
}

/** 283 — Estimate (bill of quantities): planned quantity, rate and amount, and what was really used. */
@Composable
fun EstimateScreen(nav: NavController, vm: HouseViewModel = hiltViewModel()) = HouseScreen(stringResource(R.string.estimate), nav, vm) { h ->
    var editing by rememberOpen(h.estimate.map { it.item }, { EstimateItemEntity(projectId = h.projectId, kind = EstimateType.MATERIAL, description = "", quantity = BigDecimal.ZERO, unit = "", createdAt = 0, updatedAt = 0) }) { it.id }
    editing?.let { e -> EstimateForm(h, e, vm) { editing = null }; return@HouseScreen }
    BlCard(Modifier.fillMaxWidth()) { BlOverline(stringResource(R.string.estimate_total)); BlText(h.estimated.inr(), BlTheme.type.displayLgMobile); EstimateType.entries.forEach { k -> val s = h.estimate.filter { it.item.kind == k }.fold(Money.ZERO) { a, x -> a + x.amount }; if (s.isPositive) BlKeyValue(k.label, s.inr()) }
        val open = h.estimate.count { it.item.ratePaise == 0L }; if (open > 0) BlText(stringResource(R.string.estimate_unpriced, open), BlTheme.type.bodySm, color = BlTheme.colors.warning) }
    if (h.estimate.isEmpty()) BlEmptyState("calculate", stringResource(R.string.estimate_empty), stringResource(R.string.estimate_empty_body))
    h.estimate.groupBy { x -> h.rooms.firstOrNull { it.room.id == x.item.roomId }?.room?.name }.forEach { (room, list) -> BlOverline(room ?: stringResource(R.string.estimate_house)); list.forEach { d -> EstimateLine(d, { editing = d.item }) { vm.run { vm.repo.deleteEstimate(d.item) } } } }
    Primary(R.string.estimate_add, "add") { editing = EstimateItemEntity(projectId = h.projectId, kind = EstimateType.MATERIAL, description = "", quantity = BigDecimal.ZERO, unit = "", createdAt = 0, updatedAt = 0) }; BlInfoNote(stringResource(R.string.estimate_hint))
}

@Composable
internal fun EstimateLine(d: com.buildledger.core.data.repo.EstimateDetail, open: () -> Unit, remove: () -> Unit) {
    val i = d.item; val used = d.check.actual?.let { stringResource(R.string.estimate_used, q(it), i.unit, d.check.percent ?: 0) }
    Item(i.description, listOfNotNull("${q(i.quantity)} ${i.unit}" + if (i.ratePaise > 0) " × ${Money(i.ratePaise).inr()} = ${d.amount.inr()}" else "", used).joinToString("\n"), open, remove)
}

@Composable
internal fun EstimateForm(h: HouseSnapshot, e0: EstimateItemEntity, vm: HouseViewModel, done: () -> Unit) {
    val materials by vm.materialList.collectAsStateWithLifecycle(); val stages by vm.stages.collectAsStateWithLifecycle(); var x by rememberSaveable(stateSaver = listSaver<EstimateItemEntity, Any?>(save = { listOf(it.kind, it.description, it.unit, it.roomId, it.stageId, it.materialId, it.workAccountId) }, restore = { e0.copy(kind = it[0] as EstimateType, description = it[1] as String, unit = it[2] as String, roomId = it[3] as Long?, stageId = it[4] as Long?, materialId = it[5] as Long?, workAccountId = it[6] as Long?) })) { mutableStateOf(e0) }; var quantity by rememberSaveable { mutableStateOf(if (e0.quantity.signum() > 0) e0.quantity.stripTrailingZeros().toPlainString() else "") }; var rate by rememberSaveable { mutableStateOf(if (e0.ratePaise > 0) IndianFormat.rupees(Money(e0.ratePaise), symbol = false) else "") }; var e by remember { mutableStateOf(emptyMap<String, String>()) }
    BlCard(Modifier.fillMaxWidth()) {
        BlSegmented(EstimateType.entries.map { it to it.label }, x.kind, { x = x.copy(kind = it) }); Field(R.string.quote_item, x.description, e["description"]) { x = x.copy(description = it) }; Field(R.string.stage_quantity, quantity, e["quantity"], true) { quantity = it }; Field(R.string.stage_unit, x.unit, e["unit"]) { x = x.copy(unit = it) }; Field(R.string.quote_rate, rate, e["rate"], true) { rate = it }
        if (h.rooms.isNotEmpty()) BlDropdown(listOf(null) + h.rooms, h.rooms.firstOrNull { it.room.id == x.roomId }, { it?.let { r -> "${r.room.name}, ${r.place.floorName}" } ?: vm.text(R.string.none) }, { x = x.copy(roomId = it?.room?.id) }, fieldLabel = stringResource(R.string.estimate_room))
        if (stages.isNotEmpty()) BlDropdown(listOf(null) + stages, stages.firstOrNull { it.id == x.stageId }, { it?.stage ?: vm.text(R.string.none) }, { x = x.copy(stageId = it?.id) }, fieldLabel = stringResource(R.string.estimate_stage))
        if (x.kind == EstimateType.MATERIAL && materials.isNotEmpty()) BlDropdown(listOf(null) + materials, materials.firstOrNull { it.id == x.materialId }, { it?.name ?: vm.text(R.string.none) }, { x = x.copy(materialId = it?.id) }, fieldLabel = stringResource(R.string.estimate_material))
        if (x.kind == EstimateType.LABOUR && h.finance.workAccounts.isNotEmpty()) { val a = h.finance.workAccounts.map { it.first }; BlDropdown(listOf(null) + a, a.firstOrNull { it.id == x.workAccountId }, { it?.let { w -> "${w.code} · ${w.name}" } ?: vm.text(R.string.none) }, { x = x.copy(workAccountId = it?.id) }, fieldLabel = stringResource(R.string.estimate_account)) }
        Primary(R.string.save) { val r = money(rate); if (r == null) e = mapOf("rate" to vm.text(R.string.emi_error)) else vm.save({ e = it }, { _: Long -> done() }) { vm.repo.saveEstimate(x.copy(quantity = decimal(quantity), ratePaise = r.paise, materialId = x.materialId.takeIf { x.kind == EstimateType.MATERIAL }, workAccountId = x.workAccountId.takeIf { x.kind == EstimateType.LABOUR })) } }; Quiet(R.string.cancel) { done() }
    }
}

/** 291 — A first rough figure before there is any plan. Stores nothing. */
@Composable
fun HouseEstimateScreen(nav: NavController) = BlScreen(stringResource(R.string.rough), onBack = { nav.popBackStack() }) {
    var area by rememberSaveable { mutableStateOf("1200") }; var rate by rememberSaveable { mutableStateOf("") }
    BlCard(Modifier.fillMaxWidth()) { Field(R.string.rough_area, area, number = true) { area = it }; Field(R.string.rough_rate, rate, number = true) { rate = it }; BlText(stringResource(R.string.rough_rate_hint), BlTheme.type.bodySm, color = BlTheme.colors.onSurfaceSecondary) }
    val a = decimal(area); val r = Money.parse(rate)
    if (a.signum() > 0 && a < BigDecimal(1_000_000) && r != null && r.isPositive && r < Money.rupees(1_000_000)) { val p = HouseEstimate.parts(a, r); BlCard(Modifier.fillMaxWidth()) { BlOverline(stringResource(R.string.rough_total)); BlText(p.fold(Money.ZERO) { x, y -> x + y.second }.inr(), BlTheme.type.displayLgMobile); p.forEach { (n, m) -> BlKeyValue(n, m.inr()) } } }
    BlInfoNote(stringResource(R.string.rough_hint))
}

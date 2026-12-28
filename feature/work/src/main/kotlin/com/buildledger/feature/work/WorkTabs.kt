package com.buildledger.feature.work

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.buildledger.core.data.repo.FinanceRepository
import com.buildledger.core.database.entity.AttachmentEntity
import com.buildledger.core.database.entity.MaterialEntity
import com.buildledger.core.database.entity.PaymentEntity
import com.buildledger.core.database.entity.PurchaseEntity
import com.buildledger.core.database.entity.PurchaseItemEntity
import com.buildledger.core.database.entity.StockMovementEntity
import com.buildledger.core.database.entity.WorkProgressEntity
import com.buildledger.core.designsystem.BlRadius
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.sayNow
import com.buildledger.core.designsystem.component.BadgeTone
import com.buildledger.core.designsystem.component.BlBadge
import com.buildledger.core.designsystem.component.BlBottomSheet
import com.buildledger.core.designsystem.component.BlButton
import com.buildledger.core.designsystem.component.BlButtonStyle
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlDateField
import com.buildledger.core.designsystem.component.BlDropdown
import com.buildledger.core.designsystem.component.BlEmptyState
import com.buildledger.core.designsystem.component.BlIcon
import com.buildledger.core.designsystem.component.BlIconButton
import com.buildledger.core.designsystem.component.BlInfoNote
import com.buildledger.core.designsystem.component.BlKeyValue
import com.buildledger.core.designsystem.component.BlOverline
import com.buildledger.core.designsystem.component.BlProgressBar
import com.buildledger.core.designsystem.component.BlStageRow
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.designsystem.component.BlTextField
import com.buildledger.core.designsystem.component.BlTopBar
import com.buildledger.core.designsystem.component.FieldStyle
import com.buildledger.core.designsystem.component.blClickable
import com.buildledger.core.finance.BalanceStatus
import com.buildledger.core.finance.FinancialEngine
import com.buildledger.core.finance.MeasurementMath
import com.buildledger.core.model.AttachmentKind
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import com.buildledger.core.model.PaymentType
import com.buildledger.core.model.PricingMethod
import com.buildledger.core.model.StockMovementType
import com.buildledger.core.model.VerificationStatus
import com.buildledger.core.model.WorkerKind
import com.buildledger.core.model.WorkerRole
import com.buildledger.core.navigation.S056DailyAttendanceSheet
import com.buildledger.core.navigation.S057MarkSingleAttendance
import com.buildledger.core.navigation.S073AddPayment
import com.buildledger.core.navigation.S075PaymentDetail
import com.buildledger.core.navigation.S106CalculatorsMeasurementHub
import com.buildledger.core.navigation.S108MeasurementDetail
import com.buildledger.core.navigation.S208PhotoDetailViewer
import com.buildledger.core.ui.CameraCapture
import com.buildledger.core.ui.LocalImage
import com.buildledger.core.ui.inr
import com.buildledger.core.ui.rememberOpen
import com.buildledger.core.ui.viewFile
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate

private fun day(millis: Long) = IndianFormat.dateTime(millis).substringBefore(" ·")

// ---------------------------------------------------------------- 032 Attendance

private data class AttendanceDay(val epochDay: Long, val byKind: Map<WorkerKind, BigDecimal>, val wage: Money, val inContract: Boolean)

/** 032 — Work attendance tab: wages by role and day-wise entries for this account. */
@Composable
fun WorkAttendanceTabScreen(nav: NavController, vm: AccountViewModel = hiltViewModel()) {
    val st by vm.state.collectAsStateWithLifecycle()
    val c = BlTheme.colors
    val s = st
    // Each entry paired with the engine's line for it (same order as FinanceRepository.inputsFor), so contract coverage matches the totals.
    val lines = s?.let { st2 -> st2.ledger.attendance.filter { it.workAccountId == vm.accountId }.zip(st2.inputs.attendance) }.orEmpty()
    val days = lines.groupBy { it.first.epochDay }.map { (d, l) ->
        AttendanceDay(d, l.groupBy { it.second.kind }.mapValues { (_, x) -> x.fold(BigDecimal.ZERO) { a, p -> a + p.first.fraction } },
            l.fold(Money.ZERO) { a, p -> a + FinancialEngine.wage(p.second) }, l.all { it.second.includedInContract })
    }.sortedByDescending { it.epochDay }
    val wages = s?.summary?.wages
    val subtitle = wages?.byKind?.entries?.sortedWith(compareBy(WorkerKind.ORDER) { it.key })?.joinToString(" · ") { "${it.key.label} ${IndianFormat.quantity(it.value.days)}d" }
    AccountScaffold(s?.let { "Account ${it.account.code} — Attendance" } ?: "Attendance", subtitle?.ifBlank { null } ?: s?.account?.name, 1, vm.accountId, nav, loading = s == null,
        actions = { BlIconButton("add", "Mark attendance") { nav.navigate(S057MarkSingleAttendance(accountId = vm.accountId)) } }) {
        if (s == null) return@AccountScaffold
        if (wages != null && wages.byKind.isNotEmpty()) item {
            BlCard(Modifier.fillMaxWidth()) {
                wages.byKind.entries.sortedWith(compareBy(WorkerKind.ORDER) { it.key }).chunked(2).forEach { row ->
                    Row {
                        row.forEach { (kind, w) ->
                            val rates = s.inputs.attendance.filter { !it.includedInContract && it.kind == kind }.map { it.dailyRate }.distinct()
                            Column(Modifier.weight(1f).padding(end = BlSpace.sm)) {
                                BlText("${kind.label} (${IndianFormat.quantity(w.days)}${rates.singleOrNull()?.let { r -> " × ${r.inr()}" } ?: " d"})", BlTheme.type.bodySm, color = c.onSurfaceSecondary, maxLines = 1)
                                BlText(w.amount.inr(), BlTheme.type.displayMdMobile, maxLines = 1)
                            }
                        }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
        if (s.account.pricing != PricingMethod.DAILY_WAGE && s.account.pricing != PricingMethod.HOURLY && days.isNotEmpty()) item {
            BlInfoNote("This is a ${s.account.pricing.label.lowercase()} account: attendance is kept for reference and adds no cost.", icon = "info")
        }
        if (days.isEmpty()) item {
            BlEmptyState("how_to_reg", "No attendance yet", "Mark daily attendance for workers on this account; wages use each worker's rate on that day.",
                primaryAction = "Mark Attendance", onPrimary = { nav.navigate(S057MarkSingleAttendance(accountId = vm.accountId)) })
        }
        items(days, key = { it.epochDay }) { d ->
            BlCard(Modifier.fillMaxWidth(), onClick = { nav.navigate(S056DailyAttendanceSheet(d.epochDay)) }, padding = PaddingValues(BlSpace.md)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BlText("${IndianFormat.date(d.epochDay)} · ${d.byKind.entries.sortedWith(compareBy(WorkerKind.ORDER) { it.key }).joinToString(" + ") { "${IndianFormat.quantity(it.value)} ${it.key.label}" }}",
                        BlTheme.type.monoSm, Modifier.weight(1f).padding(end = BlSpace.sm), maxLines = 2)
                    BlText(if (d.inContract) "In contract" else d.wage.inr(), BlTheme.type.monoSm, color = if (d.inContract) c.onSurfaceSecondary else c.onSurface)
                }
            }
        }
    }
}

// ---------------------------------------------------------------- 033 Measurements

/** 033 — Work measurements tab: verified measured quantity that drives the account cost, and each measurement. */
@Composable
fun WorkMeasurementsTabScreen(nav: NavController, vm: AccountViewModel = hiltViewModel()) {
    val st by vm.state.collectAsStateWithLifecycle()
    val data by vm.measurements.collectAsStateWithLifecycle()
    val c = BlTheme.colors
    val s = st
    val (list, sections) = data
    val unit = s?.account?.let { it.unit.ifBlank { it.pricing.unitHint } } ?: ""
    fun dimText(sec: com.buildledger.core.database.entity.MeasurementSectionEntity) =
        listOfNotNull(sec.length, sec.breadth, sec.height).joinToString(" × ") { "${IndianFormat.quantity(it)} ft" } +
            if (sec.count.compareTo(BigDecimal.ONE) != 0) " × ${IndianFormat.quantity(sec.count)}" else ""
    AccountScaffold("Measurements", s?.title, 2, vm.accountId, nav, loading = s == null) {
        if (s == null) return@AccountScaffold
        val verified = list.filter { it.verified }
        item {
            BlCard(Modifier.fillMaxWidth(), verticalSpacing = BlSpace.xs) {
                BlOverline(if (unit == "sq ft") "Total measured area" else "Total measured quantity")
                BlText("${IndianFormat.quantity(s.inputs.measuredQuantity)} $unit", BlTheme.type.displayLgMobile)
                val lines = sections.filter { sec -> verified.any { it.id == sec.measurementId } }.take(3)
                    .map { sec -> "${dimText(sec)} = ${IndianFormat.quantity(MeasurementMath.quantity(FinanceRepository.section(sec)).abs())} $unit${if (sec.isDeduction) " (deduction)" else ""}" }
                if (lines.isNotEmpty()) BlText(lines.joinToString("\n"), BlTheme.type.monoSm, color = c.onSurfaceSecondary)
                if (!s.account.pricing.isRateBased) BlText("This account isn't priced by quantity, so measurements are for reference only.", BlTheme.type.bodySm, color = c.onSurfaceSecondary)
            }
        }
        if (list.isEmpty()) item {
            BlEmptyState("straighten", "No measurements yet", "Record measurements with the calculators and link them to this account. Verified quantities set the cost of rate-based work.",
                primaryAction = "Open Calculators", onPrimary = { nav.navigate(S106CalculatorsMeasurementHub) })
        }
        items(list, key = { it.id }) { m ->
            val secs = sections.filter { it.measurementId == m.id }
            val qty = MeasurementMath.total(secs.map(FinanceRepository::section))
            BlCard(Modifier.fillMaxWidth(), onClick = { nav.navigate(S108MeasurementDetail(m.id)) }, padding = PaddingValues(BlSpace.md), verticalSpacing = BlSpace.xs) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end = BlSpace.sm)) {
                        BlText(m.title, BlTheme.type.titleSm, maxLines = 1)
                        BlText(if (secs.size == 1) dimText(secs[0]) else "${secs.size} lines · ${IndianFormat.date(m.epochDay)}", BlTheme.type.monoSm, color = c.onSurfaceSecondary, maxLines = 1)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        BlText("${IndianFormat.quantity(qty)} ${m.unit}", BlTheme.type.monoSm)
                        if (!m.verified) BlBadge("Unverified", tone = BadgeTone.WARNING)
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- 034 Materials

data class MaterialLine(val materialId: Long, val material: MaterialEntity?, val quantity: BigDecimal, val avgRatePaise: BigDecimal?, val value: Money?, val entries: Int)

/** Material used on an account, valued at each material's average purchase rate (informational; purchases already carry the cost). */
data class MaterialUse(val lines: List<MaterialLine>, val movements: List<StockMovementEntity>, /** Transport on the bills that were bought for this work. */ val transport: Money = Money.ZERO) {
    val totalValue: Money get() = lines.fold(transport) { a, l -> a + (l.value ?: Money.ZERO) }

    companion object {
        /**
         * What was bought for this work costs what its bill says, whatever the same material costs elsewhere or later. What came out of the store costs the average of the other bills.
         * [all]: the entries of the whole project, which tell the two apart.
         */
        fun of(moves: List<StockMovementEntity>, mats: List<MaterialEntity>, items: List<PurchaseItemEntity>, purchases: List<PurchaseEntity>, all: List<StockMovementEntity> = moves): MaterialUse {
            val counted = purchases.filter(FinanceRepository::countsAsCost).associateBy { it.id }; val billed = items.filter { it.purchaseId in counted }; val lineOf = billed.associateBy { it.id }
            fun direct(mv: StockMovementEntity) = lineOf[mv.purchaseItemId]?.takeIf { mv.type == StockMovementType.OUT_CONSUMPTION }
            val forAWork = all.mapNotNull { direct(it)?.id }.toSet()
            fun cost(l: List<PurchaseItemEntity>) = l.fold(BigDecimal.ZERO) { a, i -> a + BigDecimal.valueOf(i.ratePaise) * i.quantity }
            fun average(l: List<PurchaseItemEntity>): BigDecimal? { val q = l.fold(BigDecimal.ZERO) { a, i -> a + i.quantity }; return if (q.signum() > 0) cost(l).divide(q, 2, RoundingMode.HALF_UP) else null }
            val lines = moves.groupBy { it.materialId }.map { (mid, list) ->
                val m = mats.firstOrNull { it.id == mid }; val bought = billed.filter { it.materialId == mid }; val (own, other) = list.partition { direct(it) != null }
                fun net(l: List<StockMovementEntity>) = l.fold(BigDecimal.ZERO) { a, mv -> if (mv.type == StockMovementType.IN_RETURN_FROM_SITE) a - mv.quantity else if (mv.type.sign < 0) a + mv.quantity else a }
                val store = average(bought.filter { it.id !in forAWork }) ?: average(bought) ?: m?.defaultRatePaise?.takeIf { it > 0 }?.let(BigDecimal::valueOf)
                val qty = net(list); val rest = net(other); val fromStore = if (rest.signum() == 0) BigDecimal.ZERO else store?.times(rest)
                // The whole line, also what arrived broken: it was paid for this work.
                val value = fromStore?.plus(cost(own.mapNotNull(::direct))); val each = if (own.isEmpty() || value == null || qty.signum() <= 0) store else value.divide(qty, 2, RoundingMode.HALF_UP)
                MaterialLine(mid, m, qty, each, value?.let { Money(it.setScale(0, RoundingMode.HALF_UP).longValueExact()) }, list.size)
            }.sortedByDescending { it.value?.paise ?: 0 }
            // The transport of a bill with materials for several works is divided by what they cost.
            val transport = moves.mapNotNull(::direct).groupBy { it.purchaseId }.entries.fold(Money.ZERO) { a, (id, own) -> val whole = billed.filter { it.purchaseId == id }; val all = cost(whole); val share = Money(counted.getValue(id).transportPaise).toRupees()
                a + Money.ofRupees(if (all.signum() > 0) share.multiply(cost(own)).divide(all, 2, RoundingMode.HALF_UP) else share.multiply(BigDecimal(own.size)).divide(BigDecimal(whole.size), 2, RoundingMode.HALF_UP)) }
            return MaterialUse(lines, moves, transport)
        }
    }
}

/** 034 — Work materials tab: materials consumed on this account and a way to record more. */
@Composable
fun WorkMaterialsTabScreen(nav: NavController, vm: AccountViewModel = hiltViewModel()) {
    val st by vm.state.collectAsStateWithLifecycle()
    val use by vm.materialUse.collectAsStateWithLifecycle()
    var sheet by rememberSaveable { mutableStateOf(false) }
    val c = BlTheme.colors
    val s = st
    AccountScaffold("Materials", s?.title, 3, vm.accountId, nav, loading = s == null || use == null, actions = { BlIconButton("add", "Record material use") { sheet = true } }) {
        val u = use ?: return@AccountScaffold
        if (s == null) return@AccountScaffold
        item {
            BlCard(Modifier.fillMaxWidth(), verticalSpacing = BlSpace.xs) {
                BlOverline("Materials consumed")
                BlText(u.totalValue.inr(), BlTheme.type.displayLgMobile)
                BlText("${u.movements.size} material entr${if (u.movements.size == 1) "y" else "ies"} logged under ${s.account.name}", BlTheme.type.bodySm, color = c.onSurfaceSecondary)
            }
        }
        if (u.lines.isEmpty()) item {
            BlEmptyState("inventory_2", "No material used yet", "Record cement, sand, steel and other material taken from stock for this work.",
                primaryAction = "Record Material Use", onPrimary = { sheet = true })
        }
        items(u.lines, key = { it.materialId }) { l ->
            val unit = l.material?.unit.orEmpty()
            BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(BlSpace.md)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end = BlSpace.sm)) {
                        BlText(l.material?.name ?: "Removed material", BlTheme.type.titleSm, maxLines = 1)
                        BlText("${IndianFormat.quantity(l.quantity)} $unit" + (l.avgRatePaise?.let { " × ${Money(it.setScale(0, RoundingMode.HALF_UP).longValueExact()).inr()}/${IndianFormat.perUnit(unit)}" } ?: ""),
                            BlTheme.type.monoSm, color = c.onSurfaceSecondary, maxLines = 1)
                    }
                    BlText(l.value?.inr() ?: "No rate", BlTheme.type.monoSm, color = if (l.value == null) c.onSurfaceSecondary else c.onSurface)
                }
            }
        }
        if (u.transport.isPositive) item { BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(BlSpace.md)) { BlKeyValue(stringResource(R.string.cat_bill_transport), u.transport.inr()) } }
        if (u.lines.isNotEmpty()) item {
            BlInfoNote(stringResource(R.string.cat_valued), icon = "info")
        }
    }
    if (sheet) MaterialUseSheet(vm) { sheet = false }
}

@Composable
private fun MaterialUseSheet(vm: AccountViewModel, onDismiss: () -> Unit) {
    val stock by vm.stock.collectAsStateWithLifecycle()
    var material by rememberOpen(stock) { it.material.id }
    var qty by rememberSaveable { mutableStateOf("") }
    var date by rememberSaveable { mutableStateOf<LocalDate?>(vm.today) }
    var errors by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    BlBottomSheet("Record material use", onDismiss) {
        SheetBody {
            if (stock.isEmpty()) {
                BlText("No materials in this project yet. Record a purchase from Materials first; stock comes from purchases.", BlTheme.type.bodyMd, color = BlTheme.colors.onSurfaceSecondary)
                return@SheetBody
            }
            BlDropdown(stock, material, { "${it.material.name} · ${IndianFormat.quantity(it.stock)} ${it.material.unit} in stock" }, { material = it; errors = errors - "material" },
                fieldLabel = "Material", error = errors["material"])
            Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
                BlTextField(qty, { qty = it; errors = errors - "quantity" }, Modifier.weight(1f), label = "Quantity", suffix = material?.material?.unit, style = FieldStyle.MONO,
                    keyboardType = KeyboardType.Decimal, error = errors["quantity"])
                BlDateField(date, { date = it; errors = errors - "date" }, Modifier.weight(1f), label = "Date", maxDate = vm.today, error = errors["date"])
            }
            BlButton("Save", Modifier.fillMaxWidth()) { vm.recordUse(material?.material?.id, qty, date) { e -> if (e.isEmpty()) onDismiss() else errors = e } }
        }
    }
}

// ---------------------------------------------------------------- 035 Payments

/** 035 — Work payments tab: account total, paid and due from the engine, and each payment. */
@Composable
fun WorkPaymentsTabScreen(nav: NavController, vm: AccountViewModel = hiltViewModel()) {
    val st by vm.state.collectAsStateWithLifecycle()
    val payments by vm.payments.collectAsStateWithLifecycle()
    val c = BlTheme.colors
    val s = st
    AccountScaffold("Payments", s?.title, 4, vm.accountId, nav, loading = s == null,
        actions = { BlIconButton("add", "Add payment", primary = true) { nav.navigate(S073AddPayment(accountId = vm.accountId)) } }) {
        if (s == null) return@AccountScaffold
        val sum = s.summary
        item {
            BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(BlSpace.lg)) {
                Row {
                    Column(Modifier.weight(1f).padding(end = BlSpace.sm)) { BlOverline("Total"); BlText(sum.totalCost.inr(), BlTheme.type.monoSm) }
                    Column(Modifier.weight(1f).padding(end = BlSpace.sm)) { BlOverline("Paid"); BlText(sum.totalPaid.inr(), BlTheme.type.monoSm, color = c.success) }
                    Column(Modifier.weight(1f)) {
                        when (sum.status) {
                            BalanceStatus.OVERPAID_PENDING -> { BlOverline("Overpaid", color = c.warning); BlText(sum.overpayment.inr(), BlTheme.type.monoSm, color = c.warning) }
                            BalanceStatus.OVERPAID_VERIFIED -> { BlOverline("Credit"); BlText(sum.overpayment.inr(), BlTheme.type.monoSm, color = c.success) }
                            else -> { BlOverline("Due"); BlText(sum.outstanding.inr(), BlTheme.type.monoSm) }
                        }
                    }
                }
            }
        }
        if (payments.isEmpty()) item {
            BlEmptyState("payments", "No payments yet", "Record each payment, advance or refund for this account.", primaryAction = "Add Payment",
                onPrimary = { nav.navigate(S073AddPayment(accountId = vm.accountId)) })
        }
        val reversed = payments.filter { it.type == PaymentType.REVERSAL && it.deletedAt == null }.mapNotNull { it.reversesPaymentId }.toSet()
        items(payments, key = { it.id }) { p -> PaymentRow(p, p.id in reversed) { nav.navigate(S075PaymentDetail(p.id)) } }
    }
}

@Composable
private fun PaymentRow(p: PaymentEntity, reversed: Boolean, onClick: () -> Unit) {
    val c = BlTheme.colors
    val title = p.notes.ifBlank { p.reference }.ifBlank { listOf(p.type.label, p.payeeName).filter(String::isNotBlank).joinToString(" to ") }
    val inactive = p.deletedAt != null || reversed
    BlCard(Modifier.fillMaxWidth(), onClick = onClick, padding = PaddingValues(BlSpace.md)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = BlSpace.sm)) {
                BlText(title, BlTheme.type.titleSm, maxLines = 1, color = if (inactive) c.onSurfaceSecondary else c.onSurface)
                BlText("${IndianFormat.date(p.epochDay)} • ${p.mode.label}", BlTheme.type.monoSm, color = c.onSurfaceSecondary, maxLines = 1)
            }
            Column(horizontalAlignment = Alignment.End) {
                val sign = if (p.type == PaymentType.REFUND || p.type == PaymentType.REVERSAL) "−" else ""
                BlText(sign + Money(p.amountPaise).inr(), BlTheme.type.monoSm, color = if (inactive) c.onSurfaceMuted else c.onSurface)
                when {
                    p.deletedAt != null -> BlBadge("Deleted")
                    reversed -> BlBadge("Reversed")
                    p.type != PaymentType.PAYMENT -> BlBadge(p.type.label)
                    p.verification != VerificationStatus.VERIFIED -> BlBadge(p.verification.label, tone = BadgeTone.WARNING)
                }
            }
        }
    }
}

// ---------------------------------------------------------------- 036 Progress

/** 036 — Work progress tab: account completion and its own stages. */
@Composable
fun WorkProgressTabScreen(nav: NavController, vm: AccountViewModel = hiltViewModel()) {
    val st by vm.state.collectAsStateWithLifecycle()
    val stages by vm.stages.collectAsStateWithLifecycle()
    var completion by rememberSaveable { mutableStateOf(false) }
    var editing by rememberOpen(stages) { it.id }
    var adding by rememberSaveable { mutableStateOf(false) }
    val c = BlTheme.colors
    val s = st
    AccountScaffold("Progress", s?.title, 5, vm.accountId, nav, loading = s == null, actions = { BlIconButton("add", "Add stage") { adding = true } }) {
        if (s == null) return@AccountScaffold
        val pct = s.account.progressPercent
        item {
            BlCard(Modifier.fillMaxWidth(), onClick = { completion = true }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BlOverline("Completion", Modifier.weight(1f).padding(end = BlSpace.sm))
                    BlText("$pct%", BlTheme.type.displayLgMobile)
                }
                BlProgressBar(pct / 100f, color = if (pct >= 100) c.success else c.primary)
                val done = stages.count { it.percent >= 100 }
                BlText(when {
                    stages.isNotEmpty() -> "$done of ${stages.size} stage${if (stages.size == 1) "" else "s"} complete · tap to update"
                    s.account.notes.isNotBlank() -> s.account.notes
                    else -> "Tap to update the work completed"
                }, BlTheme.type.bodySm, color = c.onSurfaceSecondary, maxLines = 2)
            }
        }
        if (stages.isEmpty()) item {
            BlEmptyState("checklist", "No stages yet", "Split this work into stages (e.g. Ground Floor Interior, Exterior Elevation) to track each one.",
                primaryAction = "Add Stage", onPrimary = { adding = true })
        }
        items(stages, key = { it.id }) { p ->
            BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = BlSpace.md, vertical = BlSpace.xs)) {
                BlStageRow(p.stage, p.percent, caption = p.completedEpochDay?.let { "Completed ${IndianFormat.date(it)}" }) { editing = p }
            }
        }
    }
    if (completion && s != null) PercentSheet("Work completed", s.account.progressPercent, { completion = false }) { v, fail -> vm.setCompletion(v) { err -> if (err == null) completion = false else fail(err) } }
    editing?.let { p -> PercentSheet(p.stage, p.percent, { editing = null }) { v, fail -> vm.setStage(p, v) { err -> if (err == null) editing = null else fail(err) } } }
    if (adding) {
        var name by rememberSaveable { mutableStateOf("") }
        var error by remember { mutableStateOf<String?>(null) }
        BlBottomSheet("Add stage", { adding = false }) {
            SheetBody {
                BlTextField(name, { name = it; error = null }, label = "Stage name", required = true, placeholder = "e.g. First Floor Interior", error = error)
                BlButton("Add Stage", Modifier.fillMaxWidth()) { vm.addStage(name) { e -> if (e == null) adding = false else error = e } }
            }
        }
    }
}

// ---------------------------------------------------------------- 037 Photos

/** 037 — Work photos tab: site photos linked to this account; capture or pick more. */
@Composable
fun WorkPhotosTabScreen(nav: NavController, vm: AccountViewModel = hiltViewModel()) {
    val st by vm.state.collectAsStateWithLifecycle()
    val all by vm.attachments.collectAsStateWithLifecycle()
    var chooser by remember { mutableStateOf(false) }
    var camera by remember { mutableStateOf(false) }
    val snack = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val c = BlTheme.colors
    val s = st
    val report: (String?) -> Unit = { e -> scope.launch { snack.sayNow(e ?: "Photo saved to this account") } }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? -> uri?.let { vm.attach(it, null, AttachmentKind.PHOTO, "", report) } }
    if (camera) {
        Column(Modifier.fillMaxSize().background(c.background)) {
            BlTopBar("Take photo", subtitle = s?.title, onBack = { camera = false })
            CameraCapture(Modifier.fillMaxSize(), onCaptured = { f -> camera = false; vm.attach(null, f, AttachmentKind.PHOTO, "", report) }, onError = { camera = false; report(it) })
        }
        return
    }
    val photos = all?.filter { it.kind == AttachmentKind.PHOTO }
    AccountScaffold("Site Photos", s?.title, 6, vm.accountId, nav, loading = photos == null, snackbar = snack, actions = { BlIconButton("add_a_photo", "Add photo") { chooser = true } }) {
        if (photos == null) return@AccountScaffold
        if (photos.isEmpty()) item {
            BlEmptyState("photo_library", "No photos yet", "Capture progress and defects for this work. Photos are stored only on this phone.",
                primaryAction = "Add Photo", onPrimary = { chooser = true })
        }
        items(photos.chunked(2), key = { row -> row.first().id }) { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
                row.forEach { p -> PhotoCard(p, Modifier.weight(1f)) { nav.navigate(S208PhotoDetailViewer(p.id)) } }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
    if (chooser) BlBottomSheet("Add photo", { chooser = false }) {
        SheetBody {
            Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
                BlButton("Camera", Modifier.weight(1f), icon = "photo_camera", style = BlButtonStyle.SECONDARY) { chooser = false; camera = true }
                BlButton("Gallery", Modifier.weight(1f), icon = "photo_library", style = BlButtonStyle.SECONDARY) {
                    chooser = false; picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }
            }
        }
    }
}

@Composable
private fun PhotoCard(p: AttachmentEntity, modifier: Modifier, onClick: () -> Unit) {
    BlCard(modifier, onClick = onClick, padding = PaddingValues(0.dp), verticalSpacing = 0.dp) {
        LocalImage(p.thumbnailPath ?: p.relativePath, p.caption, Modifier.fillMaxWidth().aspectRatio(1.2f))
        Column(Modifier.padding(BlSpace.sm)) {
            BlText(p.caption.ifBlank { p.tags.split(',').firstOrNull { it.isNotBlank() } ?: "Site photo" }, BlTheme.type.titleSm, maxLines = 1)
            BlText(day(p.takenAt ?: p.createdAt), BlTheme.type.monoSm, color = BlTheme.colors.onSurfaceSecondary)
        }
    }
}

// ---------------------------------------------------------------- 038 Documents

private fun sizeLabel(bytes: Long): String = when {
    bytes >= 1024 * 1024 -> "${BigDecimal.valueOf(bytes).divide(BigDecimal(1024 * 1024), 1, RoundingMode.HALF_UP).toPlainString()} MB"
    else -> "${(bytes + 1023) / 1024} KB"
}

/** 038 — Work documents tab: bills, agreements and drawings attached to this account. */
@Composable
fun WorkDocumentsTabScreen(nav: NavController, vm: AccountViewModel = hiltViewModel()) {
    val st by vm.state.collectAsStateWithLifecycle()
    val all by vm.attachments.collectAsStateWithLifecycle()
    var pending by rememberSaveable { mutableStateOf<Uri?>(null) }
    val snack = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val c = BlTheme.colors
    val s = st
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? -> pending = uri }
    val docs = all?.filter { it.kind != AttachmentKind.PHOTO }
    val upload = { picker.launch(arrayOf("application/pdf", "image/*")) }
    AccountScaffold("Documents", s?.title, 7, vm.accountId, nav, loading = docs == null, snackbar = snack, actions = { BlIconButton("upload_file", "Attach document") { upload() } }) {
        if (docs == null) return@AccountScaffold
        if (docs.isEmpty()) item {
            BlEmptyState("description", "No documents yet", "Attach the rate agreement, bills and drawings for this work. Files are copied into the app and stay on this phone.",
                primaryAction = "Attach Document", onPrimary = upload)
        }
        items(docs, key = { it.id }) { d ->
            BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(BlSpace.md), onClick = {
                if (!viewFile(context, vm.file(d), d.mimeType)) scope.launch { snack.sayNow("No app on this phone can open ${d.mimeType} files") }
            }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(40.dp).clip(RoundedCornerShape(BlRadius.sm)).background(c.surfaceElevated), contentAlignment = Alignment.Center) {
                        BlIcon(when (d.kind) { AttachmentKind.BILL, AttachmentKind.RECEIPT -> "receipt_long"; AttachmentKind.DRAWING -> "architecture"; else -> "description" }, size = 20.dp)
                    }
                    Spacer(Modifier.width(BlSpace.md))
                    Column(Modifier.weight(1f)) {
                        BlText(d.caption.ifBlank { d.originalName }, BlTheme.type.titleSm, maxLines = 1)
                        BlText("${sizeLabel(d.sizeBytes)} • ${day(d.createdAt)} • ${d.kind.label}", BlTheme.type.monoSm, color = c.onSurfaceSecondary, maxLines = 1)
                    }
                    BlIcon("chevron_right", size = 18.dp, tint = c.onSurfaceSecondary)
                }
            }
        }
    }
    pending?.let { uri -> DocumentSheet(onDismiss = { pending = null }) { kind, caption ->
        vm.attach(uri, null, kind, caption) { e -> pending = null; scope.launch { snack.sayNow(e ?: "Document saved to this account") } }
    } }
}

@Composable
private fun DocumentSheet(onDismiss: () -> Unit, onSave: (AttachmentKind, String) -> Unit) {
    var kind by rememberSaveable { mutableStateOf(AttachmentKind.AGREEMENT) }
    var caption by rememberSaveable { mutableStateOf("") }
    BlBottomSheet("Save document", onDismiss) {
        SheetBody {
            BlDropdown(AttachmentKind.entries.filter { it != AttachmentKind.PHOTO }, kind, { it.label }, { kind = it }, fieldLabel = "Type")
            BlTextField(caption, { caption = it }, label = "Title", placeholder = "e.g. Plastering rate agreement")
            BlButton("Save Document", Modifier.fillMaxWidth()) { onSave(kind, caption) }
        }
    }
}

// ---------------------------------------------------------------- 039 History

/** 039 — Work history tab: audit trail for the account and the payments, measurements and attendance recorded against it. */
@Composable
fun WorkHistoryTabScreen(nav: NavController, vm: AccountViewModel = hiltViewModel()) {
    val st by vm.state.collectAsStateWithLifecycle()
    val history by vm.history.collectAsStateWithLifecycle()
    val c = BlTheme.colors
    AccountScaffold("History", st?.title, 8, vm.accountId, nav, loading = history == null) {
        val list = history ?: return@AccountScaffold
        if (list.isEmpty()) item { BlEmptyState("history", "No history yet", "Changes to this account and its payments appear here.") }
        items(list, key = { it.id }) { e ->
            BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(BlSpace.md), verticalSpacing = 2.dp) {
                Row(verticalAlignment = Alignment.Top) {
                    BlText(e.summary, BlTheme.type.titleSm, Modifier.weight(1f).padding(end = BlSpace.sm), maxLines = 2)
                    BlText(day(e.timestamp), BlTheme.type.monoSm, color = c.onSurfaceSecondary)
                }
                BlText(e.detail.ifBlank { "${e.action.label} · ${IndianFormat.dateTime(e.timestamp).substringAfter("· ")}" }, BlTheme.type.bodySm, color = c.onSurfaceSecondary, maxLines = 3)
            }
        }
    }
}


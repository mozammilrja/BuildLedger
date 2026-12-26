package com.buildledger.feature.ledger

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.mapSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.buildledger.core.common.Outcome
import com.buildledger.core.data.repo.AllocationRepository
import com.buildledger.core.data.repo.LedgerRepository
import com.buildledger.core.database.entity.PaymentEntity
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BlBottomSheet
import com.buildledger.core.designsystem.component.BlButton
import com.buildledger.core.designsystem.component.BlButtonStyle
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlKeyValue
import com.buildledger.core.designsystem.component.BlSectionHeader
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.designsystem.component.BlTextField
import com.buildledger.core.designsystem.component.FieldStyle
import com.buildledger.core.finance.AllocationMath
import com.buildledger.core.finance.Recipient
import com.buildledger.core.finance.RecipientKind
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import com.buildledger.core.model.PaymentType
import com.buildledger.core.ui.inr
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.math.BigDecimal
import javax.inject.Inject

@HiltViewModel
class AllocationViewModel @Inject constructor(private val repo: AllocationRepository, private val ledger: LedgerRepository) : ViewModel() {
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 2)
    val eligible = MutableStateFlow<Set<Recipient>>(emptySet())
    fun entries(paymentId: Long) = repo.observePayment(paymentId)
    fun loadEligible(p: PaymentEntity) = viewModelScope.launch { eligible.value = repo.eligible(p) }
    fun newOperationId() = repo.newOperationId()
    fun allocate(paymentId: Long, targets: Map<Recipient, Money>, reason: String, operationId: String, done: (String?) -> Unit) = viewModelScope.launch {
        when (val r = repo.allocate(paymentId, targets, reason, operationId)) {
            // Two equal payments are no duplicate once they went to two people.
            is Outcome.Success -> { ledger.payment(paymentId)?.let { p -> p.workAccountId?.let { ledger.detectDiscrepancies(p.projectId, it) } }; messages.tryEmit("Allocation saved"); done(null) }
            is Outcome.Invalid -> done(r.errors.values.first())
            is Outcome.Failure -> done(r.message)
        }
    }
}

/**
 * 075 addition (no design counterpart; see docs/EXPORT_GAPS.md): who received this payment. Worker and contractor
 * balances use only these explicit allocations; the rest of the payment stays visible as unallocated. Corrections append
 * to the history, which is listed underneath.
 */
@Composable
fun PaymentAllocationCard(p: PaymentEntity, s: LedgerSnapshot, vm: AllocationViewModel = hiltViewModel()) {
    val rows by remember(p.id) { vm.entries(p.id) }.collectAsStateWithLifecycle(emptyList())
    val entries = rows.map(AllocationRepository::entry)
    val current = AllocationMath.current(entries, p.id)
    val amount = Money(p.amountPaise)
    val allocated = current.values.fold(Money.ZERO) { a, m -> a + m }
    val counts = p.deletedAt == null && p.id !in s.reversed
    val c = BlTheme.colors
    var editing by rememberSaveable { mutableStateOf(false) }
    var showHistory by rememberSaveable { mutableStateOf(false) }
    fun name(r: Recipient) = when (r.kind) {
        RecipientKind.WORKER -> s.worker(r.id)?.name ?: "Worker #${r.id}"
        RecipientKind.CONTRACTOR -> s.contractor(r.id)?.name?.let { "$it (contractor)" } ?: "Contractor #${r.id}"
    }
    if (p.type == PaymentType.REVERSAL) return
    Column(verticalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
        BlSectionHeader(if (p.type == PaymentType.REFUND) "Returned by" else "Received by",
            action = if (counts) (if (current.isEmpty()) "Allocate" else "Change") else null, onAction = { editing = true })
        BlCard(Modifier.fillMaxWidth(), verticalSpacing = BlSpace.xs) {
            current.forEach { (r, m) -> BlKeyValue(name(r), m.inr()) }
            BlKeyValue("Unallocated", (amount - allocated).inr(), emphasis = (amount - allocated).isPositive,
                valueColor = if ((amount - allocated).isPositive) c.warning else c.onSurfaceSecondary)
            BlText(
                if (!counts) "This payment no longer counts, so its allocations don't count either. They stay on record."
                else if (current.isEmpty()) "Not allocated to anyone yet. Worker and contractor balances include only allocated amounts."
                else "Worker and contractor balances use these amounts. The account balance is the same either way.",
                BlTheme.type.bodySm, color = c.onSurfaceSecondary)
            if (entries.isNotEmpty()) BlButton(if (showHistory) "Hide history" else "History (${entries.size})", style = BlButtonStyle.GHOST, height = 36.dp) { showHistory = !showHistory }
            if (showHistory) entries.sortedByDescending { it.id }.forEach { e ->
                val sign = if (e.delta.isNegative) "−" else "+"
                BlText("${IndianFormat.dateTime(e.createdAt)} · ${name(e.recipient)} $sign${e.delta.abs().inr()} → ${e.target.inr()}" +
                    (if (e.reason.isNotBlank()) " · ${e.reason}" else ""), BlTheme.type.monoSm, color = c.onSurfaceSecondary)
            }
        }
    }
    if (editing) { LaunchedEffect(p.id) { vm.loadEligible(p) }; AllocationSheet(p, current, vm, ::name) { editing = false } }
}

@Composable
private fun AllocationSheet(p: PaymentEntity, current: Map<Recipient, Money>, vm: AllocationViewModel, name: (Recipient) -> String, onDone: () -> Unit) {
    val eligible by vm.eligible.collectAsStateWithLifecycle()
    val recipients = (eligible + current.keys).sortedWith(compareBy({ it.kind }, { name(it) }))
    val values = rememberSaveable(saver = mapSaver(save = { it.toMap() }, restore = { m -> mutableStateMapOf<String, String>().apply { m.forEach { (k, v) -> put(k, v as String) } } })) { mutableStateMapOf<String, String>().apply { current.forEach { (r, m) -> put(r.key, plain(m)) } } }
    var reason by rememberSaveable { mutableStateOf("") }
    // One operation id per opened sheet: a double tap or retry can't apply the same allocation twice.
    val operationId = rememberSaveable { vm.newOperationId() }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val amount = Money(p.amountPaise)
    val parsed = recipients.associateWith { r -> values[r.key]?.takeIf { it.isNotBlank() }?.let { Money.parse(it) } ?: Money.ZERO }
    val total = parsed.values.fold(Money.ZERO) { a, m -> a + m }
    val reducing = current.any { (r, m) -> (parsed[r] ?: Money.ZERO) != m }
    BlBottomSheet("Allocate ${amount.inr()}", onDismiss = onDone) {
        Column(Modifier.padding(horizontal = BlSpace.page), verticalArrangement = Arrangement.spacedBy(BlSpace.md)) {
            if (recipients.isEmpty()) BlText("No workers or contractor are linked to this payment's account yet (attendance, assignment or contractor).",
                BlTheme.type.bodySm, color = BlTheme.colors.onSurfaceSecondary)
            Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
                recipients.forEach { r ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
                        BlText(name(r), BlTheme.type.bodyMd, Modifier.weight(1f))
                        BlTextField(values[r.key] ?: "", { values[r.key] = it; error = null }, Modifier.weight(0.8f), placeholder = "₹0",
                            style = FieldStyle.MONO, keyboardType = KeyboardType.Decimal)
                    }
                }
            }
            BlKeyValue("Allocated", total.inr())
            BlKeyValue("Unallocated", (amount - total).inr(), valueColor = if ((amount - total).isNegative) BlTheme.colors.error else BlTheme.colors.onSurface)
            Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
                BlButton("Rest to one…", Modifier.weight(1f), style = BlButtonStyle.SECONDARY, height = 40.dp, enabled = recipients.size == 1) {
                    recipients.singleOrNull()?.let { values[it.key] = plain(amount - (total - (parsed[it] ?: Money.ZERO))) }
                }
                BlButton("Split equally", Modifier.weight(1f), style = BlButtonStyle.SECONDARY, height = 40.dp, enabled = recipients.size > 1) {
                    val n = recipients.size.toLong(); val each = amount.paise / n; val extra = amount.paise - each * n
                    recipients.forEachIndexed { i, r -> values[r.key] = plain(Money(each + if (i == 0) extra else 0)) }
                }
            }
            if (reducing) BlTextField(reason, { reason = it; error = null }, label = "Reason for the correction", required = true, placeholder = "e.g. Wrong worker selected")
            error?.let { BlText(it, BlTheme.type.bodySm, color = BlTheme.colors.error) }
            BlButton("Save allocation", Modifier.fillMaxWidth(), enabled = !saving) {
                if (recipients.any { r -> values[r.key]?.isNotBlank() == true && Money.parse(values[r.key]!!) == null }) { error = "Enter valid amounts"; return@BlButton }
                val changed = parsed.filter { (r, m) -> (current[r] ?: Money.ZERO) != m }
                saving = true
                vm.allocate(p.id, changed, reason, operationId) { e -> saving = false; if (e == null) onDone() else error = e }
            }
            BlText("Allocations only record who received the money. They never add a payment or a cost.", BlTheme.type.bodySm, color = BlTheme.colors.onSurfaceSecondary)
        }
    }
}

private fun plain(m: Money): String = BigDecimal.valueOf(m.paise, 2).stripTrailingZeros().let { if (it.signum() == 0) "0" else it.toPlainString() }

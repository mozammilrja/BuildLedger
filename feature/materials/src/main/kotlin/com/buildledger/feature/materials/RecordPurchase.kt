package com.buildledger.feature.materials

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.buildledger.core.common.Outcome
import com.buildledger.core.common.TimeSource
import com.buildledger.core.data.repo.Buying
import com.buildledger.core.data.repo.MaterialRepository
import com.buildledger.core.data.repo.ProjectRepository
import com.buildledger.core.database.entity.WorkAccountEntity
import com.buildledger.core.designsystem.component.BlSwitchRow
import com.buildledger.core.database.entity.MaterialEntity
import com.buildledger.core.database.entity.PurchaseEntity
import com.buildledger.core.database.entity.PurchaseItemEntity
import com.buildledger.core.database.entity.SupplierEntity
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BlButton
import com.buildledger.core.designsystem.component.BlDateField
import com.buildledger.core.designsystem.component.BlDropdown
import com.buildledger.core.designsystem.component.BlEmptyState
import com.buildledger.core.designsystem.component.BlInfoNote
import com.buildledger.core.designsystem.component.BlScreen
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.designsystem.component.BlTextField
import com.buildledger.core.designsystem.component.FieldStyle
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import com.buildledger.core.model.PaymentMode
import com.buildledger.core.model.PurchaseStatus
import com.buildledger.core.ui.KeptForm
import com.buildledger.core.ui.inr
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.math.BigDecimal
import javax.inject.Inject

data class PurchaseFormState(
    val loaded: Boolean = false,
    val projectId: Long = 0,
    val materials: List<MaterialEntity> = emptyList(),
    val works: List<WorkAccountEntity> = emptyList(),
    val suppliers: List<SupplierEntity> = emptyList(),
    val purchases: List<PurchaseEntity> = emptyList(),
)

@HiltViewModel
class RecordPurchaseViewModel @Inject constructor(
    handle: androidx.lifecycle.SavedStateHandle,
    projects: ProjectRepository,
    private val repo: MaterialRepository,
    private val buying: Buying,
    private val time: TimeSource,
) : ViewModel() {
    /** One per form: a second tap or a retry can't record the money twice. */
    private val kept = KeptForm(handle); private val operationId = kept.operationId
    /** Whether this form had just recorded its purchase when Android closed the app. */
    suspend fun recorded(): Boolean = kept.recorded(repo::recorded) != null
    val today: java.time.LocalDate get() = time.today()
    @OptIn(ExperimentalCoroutinesApi::class)
    val state = projects.observeActiveProject().flatMapLatest { p ->
        if (p == null) flowOf(PurchaseFormState(loaded = true))
        else combine(repo.observeMaterials(p.id), repo.observeSuppliers(), projects.observeAccounts(p.id), repo.observePurchases(p.id)) { m, s, w, b -> PurchaseFormState(true, p.id, m.filter { it.archivedAt == null }, w, s, b) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PurchaseFormState())

    /**
     * Records a delivered supplier bill with one line. The bill is the cost (once, on the supplier's account) and the
     * quantity enters stock; later consumption only moves stock. A new supplier name creates the supplier first.
     */
    fun save(materialId: Long, newMaterial: Triple<String, String, String>?, quantity: BigDecimal, rate: Money, supplierId: Long?, newSupplier: String, usedOn: Long? = null, day: java.time.LocalDate = today, number: String = "", /** Another material on this bill. */ bill: Long = 0, transport: Money = Money.ZERO, /** Paid at the counter, and how. */ paid: PaymentMode? = null, done: (Outcome<Long>) -> Unit) = viewModelScope.launch {
        val mid = if (newMaterial == null) materialId else when (val r = repo.saveMaterial(MaterialEntity(projectId = state.value.projectId, name = newMaterial.first,
            unit = newMaterial.second, category = newMaterial.third.ifBlank { "General" }, defaultRatePaise = rate.paise, createdAt = 0, updatedAt = 0))) {
            is Outcome.Success -> r.value
            is Outcome.Invalid -> return@launch done(Outcome.Invalid("material", r.errors.values.first()))
            is Outcome.Failure -> return@launch done(r)
        }
        val line = PurchaseItemEntity(purchaseId = 0, materialId = mid, quantity = quantity, ratePaise = rate.paise)
        val sid = if (bill > 0) 0L else supplierId ?: when (val r = repo.saveSupplier(SupplierEntity(name = newSupplier, createdAt = 0, updatedAt = 0))) {
            is Outcome.Success -> r.value
            is Outcome.Invalid -> return@launch done(Outcome.Invalid("supplier", r.errors.values.first()))
            is Outcome.Failure -> return@launch done(r)
        }
        done(buying.buy(
            PurchaseEntity(projectId = state.value.projectId, supplierId = sid, status = PurchaseStatus.DELIVERED, billNumber = number.trim().ifBlank { null }, epochDay = day.toEpochDay(), transportPaise = transport.paise, createdAt = 0, updatedAt = 0),
            line, usedOn, paid, operationId, bill,
        ))
    }
}

private const val NEW_SUPPLIER = -1L
private const val NEW_MATERIAL = -1L

/** 179_record_material_purchase — "Record purchase / Stock In". */
@Composable
fun RecordPurchaseScreen(nav: NavController, materialId: Long, accountId: Long = 0, purchaseId: Long = 0, vm: RecordPurchaseViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    // Opened from a kind of work (298): what is bought belongs to it, unless that is switched off.
    val bill = s.purchases.firstOrNull { it.id == purchaseId && !it.isPurchaseOrder && it.status != PurchaseStatus.CANCELLED }; val sellers = s.suppliers.filter { it.isActive }; val work = s.works.firstOrNull { it.id == accountId }; var forWork by rememberSaveable { mutableStateOf(true) }
    var material by rememberSaveable { mutableStateOf(materialId) }
    var quantity by rememberSaveable { mutableStateOf("") }
    var rate by rememberSaveable { mutableStateOf("") }
    var supplier by rememberSaveable { mutableStateOf<Long?>(null) }
    var newSupplier by rememberSaveable { mutableStateOf("") }
    var day by rememberSaveable { mutableStateOf(vm.today) }; var number by rememberSaveable { mutableStateOf("") }
    var transport by rememberSaveable { mutableStateOf("") }; var paid by rememberSaveable { mutableStateOf(false) }; var mode by rememberSaveable { mutableStateOf(PaymentMode.CASH) }
    var newName by rememberSaveable { mutableStateOf("") }
    var newUnit by rememberSaveable { mutableStateOf("") }
    var newCategory by rememberSaveable { mutableStateOf("") }
    var errors by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var saving by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { if (vm.recorded()) nav.popBackStack() }
    LaunchedEffect(s.loaded, s.materials.size) { if (s.loaded && s.materials.isEmpty()) material = NEW_MATERIAL }
    val isNew = material == NEW_MATERIAL
    val m = s.materials.firstOrNull { it.id == material }
    LaunchedEffect(m?.id) { if (m != null && rate.isBlank() && m.defaultRatePaise > 0) rate = Money(m.defaultRatePaise).toPlainRupees() }
    LaunchedEffect(s.loaded, sellers.size) { if (s.loaded && supplier == null) supplier = sellers.firstOrNull()?.id ?: NEW_SUPPLIER }
    val q = quantity.replace(",", "").toBigDecimalOrNull()
    val r = Money.parse(rate)
    val extra = if (transport.isBlank() || bill != null) Money.ZERO else Money.parse(transport)
    val total = if (q != null && r != null) r.times(q) + (extra ?: Money.ZERO) else null
    BlScreen("Record purchase", subtitle = "Stock In", onBack = { nav.popBackStack() }, bottomBar = {
        BlButton(if (bill == null) "Save Purchase${total?.let { " (${it.inr()})" } ?: ""}" else if (total == null) stringResource(R.string.mat_add_to_bill) else stringResource(R.string.mat_add_to_bill_sum, total.inr()), Modifier.weight(1f), enabled = !saving) {
            errors = buildMap {
                if (m == null && !isNew) put("material", "Choose the material")
                if (isNew && newName.isBlank()) put("material", "Enter the material name")
                if (isNew && newUnit.isBlank()) put("unit", "Enter the unit (bag, cft, kg, pcs…)")
                if (q == null || q.signum() <= 0) put("quantity", "Enter a quantity greater than 0")
                if (r == null || r.isNegative) put("rate", "Enter the rate")
                if (extra == null || extra.isNegative) put("transport", "Enter the amount, or leave it empty")
                if (bill == null && supplier == NEW_SUPPLIER && newSupplier.isBlank()) put("supplier", "Enter the supplier name")
            }
            if (errors.isNotEmpty()) return@BlButton
            saving = true
            vm.save(m?.id ?: 0, if (isNew) Triple(newName.trim(), newUnit.trim(), newCategory.trim()) else null, q!!, r!!, supplier.takeIf { it != NEW_SUPPLIER }, newSupplier.trim(), work?.id?.takeIf { forWork }, day, number, bill?.id ?: 0, extra ?: Money.ZERO, mode.takeIf { paid }) { o ->
                saving = false
                when (o) { is Outcome.Success -> nav.popBackStack(); is Outcome.Invalid -> errors = o.errors.let { if (bill != null && "bill" in it) mapOf("material" to it.getValue("bill")) else it }; is Outcome.Failure -> errors = mapOf("material" to o.message) }
            }
        }
    }) {
        BlDropdown(s.materials.map { it.id } + NEW_MATERIAL, material.takeIf { it != 0L }, { id -> s.materials.firstOrNull { it.id == id }?.let { "${it.name} (${it.unit})" } ?: "New material…" },
            { material = it; errors = errors - "material" }, fieldLabel = "Material", required = true, error = if (isNew) null else errors["material"], placeholder = "Choose material")
        if (isNew) {
            BlTextField(newName, { newName = it; errors = errors - "material" }, label = "Material name", required = true, placeholder = "e.g. UltraTech Cement (50kg)", error = errors["material"])
            Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
                BlTextField(newUnit, { newUnit = it; errors = errors - "unit" }, Modifier.weight(1f), label = "Unit", required = true, placeholder = "bag", error = errors["unit"])
                BlTextField(newCategory, { newCategory = it }, Modifier.weight(1f), label = "Category", placeholder = "Cement")
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
            BlTextField(quantity, { quantity = it; errors = errors - "quantity" }, Modifier.weight(1f), label = "Quantity", required = true, style = FieldStyle.MONO,
                keyboardType = KeyboardType.Decimal, suffix = m?.unit ?: newUnit.ifBlank { null }, error = errors["quantity"])
            BlTextField(rate, { rate = it; errors = errors - "rate" }, Modifier.weight(1f), label = "Rate (₹)", required = true, style = FieldStyle.MONO,
                keyboardType = KeyboardType.Decimal, error = errors["rate"])
        }
        if (bill != null) BlInfoNote(s.suppliers.firstOrNull { it.id == bill.supplierId }?.name.orEmpty().let { n -> bill.billNumber?.let { stringResource(R.string.mat_on_bill, it, n, IndianFormat.date(bill.epochDay)) } ?: stringResource(R.string.mat_on_bill_plain, n, IndianFormat.date(bill.epochDay)) }, icon = "receipt_long")
        else BlDropdown(sellers.map { it.id } + NEW_SUPPLIER, supplier, { id -> s.suppliers.firstOrNull { it.id == id }?.name ?: "New supplier…" }, { supplier = it; errors = errors - "supplier" },
            fieldLabel = "Supplier", error = if (supplier == NEW_SUPPLIER) null else errors["supplier"])
        if (bill == null && supplier == NEW_SUPPLIER) BlTextField(newSupplier, { newSupplier = it; errors = errors - "supplier" }, label = "New supplier name", required = true, error = errors["supplier"])
        if (bill == null) Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
            BlDateField(day, { day = it; errors = errors - "date" }, Modifier.weight(1f), label = stringResource(R.string.mat_day), maxDate = vm.today, error = errors["date"])
            BlTextField(number, { number = it; errors = errors - "bill" }, Modifier.weight(1f), label = stringResource(R.string.mat_number), error = errors["bill"])
        }
        if (bill == null) BlTextField(transport, { transport = it; errors = errors - "transport" }, label = stringResource(R.string.mat_transport), style = FieldStyle.MONO, keyboardType = KeyboardType.Decimal, error = errors["transport"])
        BlSwitchRow(stringResource(R.string.mat_paid), paid, { paid = it }, subtitle = if (!paid) stringResource(R.string.mat_paid_off) else if (total == null) stringResource(R.string.mat_paid_on_plain) else stringResource(R.string.mat_paid_on, total.inr()))
        if (paid) BlDropdown(PaymentMode.entries, mode, { it.label }, { mode = it }, fieldLabel = stringResource(R.string.mat_paid_how))
        if (work != null) BlSwitchRow(stringResource(R.string.mat_for_work, work.code, work.name), forWork, { forWork = it }, subtitle = stringResource(if (forWork) R.string.mat_for_work_on else R.string.mat_for_work_off))
        if (work == null || !forWork) BlText("The bill is added once to the supplier's account and the quantity enters stock. Using material on site later does not add cost again.",
            BlTheme.type.bodySm, color = BlTheme.colors.onSurfaceSecondary)
    }
}

private fun Money.toPlainRupees(): String = BigDecimal(paise).movePointLeft(2).stripTrailingZeros().toPlainString()

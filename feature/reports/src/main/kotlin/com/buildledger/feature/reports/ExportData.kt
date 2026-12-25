package com.buildledger.feature.reports

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.buildledger.core.common.TimeSource
import com.buildledger.core.data.repo.FinanceRepository
import com.buildledger.core.data.repo.ProjectLedger
import com.buildledger.core.data.repo.ProjectRepository
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlIcon
import com.buildledger.core.designsystem.component.BlScreen
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.math.BigDecimal
import java.time.LocalDate
import javax.inject.Inject

/**
 * 243 — Plain (unencrypted) exports the user explicitly asks for. Amounts are exact rupees (two decimals), dates DD/MM/YYYY
 * in CSV and ISO in JSON. Files go only where the user saves them (Storage Access Framework).
 */
object DataExport {
    /**
     * One CSV cell. Text that a spreadsheet would run as a formula (starting with = + - @, tab or CR) is prefixed with a
     * single quote; plain numbers such as -12.50 stay numeric.
     */
    fun cell(raw: String): String {
        val v = if (raw.isNotEmpty() && raw[0] in FORMULA_STARTS && raw.toBigDecimalOrNull() == null) "'$raw" else raw
        return if (v.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + v.replace("\"", "\"\"") + "\"" else v
    }
    private val FORMULA_STARTS = setOf('=', '+', '-', '@', '\t', '\r')
    private fun rupees(paise: Long) = BigDecimal.valueOf(paise, 2).toPlainString()
    private fun row(vararg v: String) = v.joinToString(",") { cell(it) }

    fun expensesCsv(l: ProjectLedger): String = buildString {
        appendLine(row("Date", "Title", "Category", "Vendor", "Amount (₹)", "Paid (₹)", "Mode", "Bill no.", "Account", "Notes"))
        val acc = l.accounts.associateBy { it.id }
        l.expenses.sortedBy { it.epochDay }.forEach { e ->
            appendLine(row(IndianFormat.date(e.epochDay), e.title, e.category.label, e.vendor, rupees(e.amountPaise), rupees(e.paidPaise), e.mode.label, e.billNumber,
                e.workAccountId?.let { acc[it]?.code }.orEmpty(), e.notes))
        }
    }

    fun paymentsCsv(l: ProjectLedger): String = buildString {
        appendLine(row("Date", "Type", "Amount (₹)", "Account", "Supplier", "Payee", "Mode", "Reference", "Verification", "Status", "Notes"))
        val acc = l.accounts.associateBy { it.id }; val sup = l.suppliers.associateBy { it.id }
        val reversed = l.payments.filter { it.reversesPaymentId != null && it.deletedAt == null }.mapNotNull { it.reversesPaymentId }.toSet()
        l.payments.sortedBy { it.epochDay }.forEach { p ->
            appendLine(row(IndianFormat.date(p.epochDay), p.type.label, rupees(p.amountPaise), p.workAccountId?.let { acc[it]?.code }.orEmpty(), p.supplierId?.let { sup[it]?.name }.orEmpty(),
                p.payeeName, p.mode.label, p.reference, p.verification.label, when { p.deletedAt != null -> "Deleted"; p.id in reversed -> "Reversed"; else -> "" }, p.notes))
        }
    }

    /** The project's records as JSON (accounts, workers' attendance, payments, expenses, purchases, measurements). */
    fun projectJson(l: ProjectLedger, generatedAt: String): String {
        fun d(epochDay: Long?): JsonElement = epochDay?.let { JsonPrimitive(LocalDate.ofEpochDay(it).toString()) } ?: JsonNull
        // Exact decimal text (never through Double), e.g. 281835.00.
        @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
        fun r(paise: Long?): JsonElement = paise?.let { kotlinx.serialization.json.JsonUnquotedLiteral(BigDecimal.valueOf(it, 2).toPlainString()) } ?: JsonNull
        @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
        fun q(v: BigDecimal): JsonElement = kotlinx.serialization.json.JsonUnquotedLiteral(v.toPlainString())
        val obj = buildJsonObject {
            put("format", "buildledger-project-export"); put("version", 1); put("generatedAt", generatedAt)
            put("project", buildJsonObject { l.project?.let { p -> put("name", p.name); put("location", p.location); put("budget", r(p.budgetPaise)); put("startDate", d(p.startEpochDay)) } })
            put("accounts", JsonArray(l.accounts.map { a -> buildJsonObject { put("id", a.id); put("code", a.code); put("name", a.name); put("pricing", a.pricing.name)
                put("unitRate", r(a.unitRatePaise)); put("unit", a.unit); put("contractAmount", r(a.contractAmountPaise)); put("archived", a.archivedAt != null) } }))
            put("attendance", JsonArray(l.attendance.map { x -> buildJsonObject { put("date", d(x.epochDay)); put("workerId", x.workerId); put("accountId", x.workAccountId)
                put("status", x.status.name); put("fraction", q(x.fraction)); put("dailyRate", r(x.dailyRatePaise)); put("overtimeHours", q(x.overtimeHours)) } }))
            put("payments", JsonArray(l.payments.map { p -> buildJsonObject { put("id", p.id); put("date", d(p.epochDay)); put("type", p.type.name); put("amount", r(p.amountPaise))
                put("accountId", p.workAccountId?.let(::JsonPrimitive) ?: JsonNull); put("supplierId", p.supplierId?.let(::JsonPrimitive) ?: JsonNull)
                put("workerId", p.workerId?.let(::JsonPrimitive) ?: JsonNull); put("mode", p.mode.name); put("reference", p.reference); put("verification", p.verification.name)
                put("reverses", p.reversesPaymentId?.let(::JsonPrimitive) ?: JsonNull); put("deleted", p.deletedAt != null) } }))
            put("expenses", JsonArray(l.expenses.map { e -> buildJsonObject { put("date", d(e.epochDay)); put("title", e.title); put("category", e.category.name); put("vendor", e.vendor)
                put("amount", r(e.amountPaise)); put("paid", r(e.paidPaise)); put("accountId", e.workAccountId?.let(::JsonPrimitive) ?: JsonNull) } }))
            put("purchases", JsonArray(l.purchases.map { p -> buildJsonObject { put("id", p.id); put("date", d(p.epochDay)); put("supplierId", p.supplierId); put("billNumber", p.billNumber.orEmpty())
                put("status", p.status.name); put("order", p.isPurchaseOrder); put("transport", r(p.transportPaise))
                put("items", JsonArray(l.purchaseItems.filter { it.purchaseId == p.id }.map { i -> buildJsonObject { put("materialId", i.materialId); put("quantity", q(i.quantity)); put("rate", r(i.ratePaise)) } })) } }))
            put("measurements", JsonArray(l.measurements.map { m -> buildJsonObject { put("id", m.id); put("accountId", m.workAccountId); put("title", m.title); put("unit", m.unit)
                put("date", d(m.epochDay)); put("verified", m.verified) } }))
        }
        return Json { prettyPrint = true }.encodeToString(JsonElement.serializer(), obj)
    }
}

@HiltViewModel
class ExportViewModel @Inject constructor(projects: ProjectRepository, finance: FinanceRepository, private val time: TimeSource) : ViewModel() {
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    @OptIn(ExperimentalCoroutinesApi::class)
    val ledger = projects.observeActiveProject().flatMapLatest { p -> if (p == null) flowOf(null) else finance.observeLedger(p.id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun write(context: android.content.Context, uri: android.net.Uri, what: String) = viewModelScope.launch {
        val l = ledger.value ?: return@launch
        val ok = withContext(Dispatchers.IO) {
            runCatching {
                val text = when (what) { "expenses" -> DataExport.expensesCsv(l); "payments" -> DataExport.paymentsCsv(l); else -> DataExport.projectJson(l, IndianFormat.dateTime(time.nowMillis())) }
                context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(text.toByteArray(Charsets.UTF_8)) }
            }.isSuccess
        }
        messages.tryEmit(if (ok) "Saved to your device" else "Couldn't save the file")
    }
}

@Composable
fun ExportDataScreen(nav: NavController, vm: ExportViewModel = hiltViewModel()) {
    val l by vm.ledger.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(vm) { vm.messages.collect { snack.showSnackbar(it) } }
    val context = LocalContext.current
    var pending by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    val csv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri -> if (uri != null) vm.write(context, uri, pending) }
    val json = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri -> if (uri != null) vm.write(context, uri, "json") }
    val base = (l?.project?.name ?: "BuildLedger").replace(Regex("[^A-Za-z0-9]+"), "_")
    BlScreen("Export local data", subtitle = "100% offline files", onBack = { nav.popBackStack() }, snackbar = snack) {
        @Composable fun option(title: String, sub: String, icon: String, go: () -> Unit) = BlCard(Modifier.fillMaxWidth(), onClick = go) {
            Row(verticalAlignment = Alignment.CenterVertically) { BlText(title, BlTheme.type.titleMd, Modifier.weight(1f)); BlIcon(icon, size = 24.dp) }
            BlText(sub, BlTheme.type.bodySm, color = BlTheme.colors.onSurfaceSecondary)
        }
        option("Export Expenses (CSV)", "${l?.expenses?.size ?: 0} expenses • opens in Excel / Sheets", "table_chart") { pending = "expenses"; csv.launch("${base}_expenses.csv") }
        option("Export Payments (CSV)", "${l?.payments?.size ?: 0} entries incl. reversals and deleted (marked)", "table_chart") { pending = "payments"; csv.launch("${base}_payments.csv") }
        option("Export Full Project (JSON)", "Accounts, attendance, payments, expenses, purchases, measurements", "data_object") { json.launch("${base}_project.json") }
        BlText("These files are not encrypted. For a complete, encrypted copy use Backup in Settings.", BlTheme.type.bodySm, color = BlTheme.colors.warning)
    }
}

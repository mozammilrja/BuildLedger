package com.buildledger.feature.importer

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.buildledger.core.common.Outcome
import com.buildledger.core.common.TimeSource
import com.buildledger.core.data.ocr.OcrService
import com.buildledger.core.data.repo.FinanceRepository
import com.buildledger.core.data.repo.LedgerRepository
import com.buildledger.core.data.repo.ProjectRepository
import com.buildledger.core.data.repo.SiteRepository
import com.buildledger.core.data.repo.VaultRepository
import com.buildledger.core.data.repo.WorkforceRepository
import com.buildledger.core.database.entity.ContractorEntity
import com.buildledger.core.database.entity.DocumentEntity
import com.buildledger.core.database.entity.ExpenseEntity
import com.buildledger.core.database.entity.ImportHistoryEntity
import com.buildledger.core.database.entity.ProjectEntity
import com.buildledger.core.database.entity.WorkAccountEntity
import com.buildledger.core.database.entity.WorkerEntity
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BlMessages
import com.buildledger.core.designsystem.component.BadgeTone
import com.buildledger.core.designsystem.component.BlAlertBanner
import com.buildledger.core.designsystem.component.BlBadge
import com.buildledger.core.designsystem.component.BlButton
import com.buildledger.core.designsystem.component.BlButtonStyle
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlDateField
import com.buildledger.core.designsystem.component.BlDropdown
import com.buildledger.core.designsystem.component.BlEmptyState
import com.buildledger.core.designsystem.component.BlIcon
import com.buildledger.core.designsystem.component.BlKeyValue
import com.buildledger.core.designsystem.component.BlListCard
import com.buildledger.core.designsystem.component.BlListScreen
import com.buildledger.core.designsystem.component.BlOverline
import com.buildledger.core.designsystem.component.BlScreen
import com.buildledger.core.designsystem.component.BlSectionHeader
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.designsystem.component.BlTextField
import com.buildledger.core.designsystem.component.BlTopBar
import com.buildledger.core.designsystem.component.FieldStyle
import com.buildledger.core.model.AttachmentKind
import com.buildledger.core.model.ExpenseCategory
import com.buildledger.core.model.ImportSource
import com.buildledger.core.model.ImportStatus
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import com.buildledger.core.model.OwnerType
import com.buildledger.core.model.PaymentMode
import com.buildledger.core.navigation.S072AllTransactionsList
import com.buildledger.core.navigation.S091ExpensesList
import com.buildledger.core.navigation.S221SmartImportOfflineOcr
import com.buildledger.core.navigation.S222OfflineBillOcrScanner
import com.buildledger.core.navigation.S223ReviewOcrFields
import com.buildledger.core.navigation.S224ParseContractorText
import com.buildledger.core.navigation.S225ImportCsvFile
import com.buildledger.core.navigation.S226MapCsvColumns
import com.buildledger.core.navigation.S227ImportPreview
import com.buildledger.core.navigation.S228ImportSuccess
import com.buildledger.core.navigation.S229LowConfidenceOcr
import com.buildledger.core.navigation.S230ImportErrorState
import com.buildledger.core.parsing.BillFields
import com.buildledger.core.parsing.Confidence
import com.buildledger.core.parsing.Csv
import com.buildledger.core.parsing.CsvImport
import com.buildledger.core.parsing.CsvPreview
import com.buildledger.core.parsing.ImportDuplicates
import com.buildledger.core.parsing.ImportField
import com.buildledger.core.parsing.ImportKind
import com.buildledger.core.parsing.ParsedEntry
import com.buildledger.core.parsing.TextImportParser
import com.buildledger.core.ui.CameraCapture
import com.buildledger.core.ui.Storing
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

/** In-memory hand-over between the multi-step import screens (225 → 226 → 227, 222 → 223 / 229, errors → 230). */
@Singleton
class ImportSession @Inject constructor(
    private val vault: VaultRepository,
    @com.buildledger.core.common.ApplicationScope private val scope: kotlinx.coroutines.CoroutineScope,
) {
    data class CsvFile(val name: String, val sizeBytes: Long, val rows: List<List<String>>, val mapping: Map<Int, ImportField>, val kind: ImportKind = ImportKind.EXPENSES, val defaultAccount: Long? = null)
    val csv = MutableStateFlow<CsvFile?>(null)
    val ocr = MutableStateFlow<BillFields?>(null)
    val error = MutableStateFlow<Pair<String, String>?>(null)
    /** Bill photo stored by the last scan (222) and not yet saved with an expense (223); 0 when none. Survives 229. */
    val pendingScan = MutableStateFlow(0L)

    fun scanSaved(attachmentId: Long) { if (pendingScan.value == attachmentId) pendingScan.value = 0L }

    /**
     * Deletes the unsaved scan photo: the user left 223/229 without saving, retook the photo or started another scan.
     * Runs in the app scope so leaving the screen doesn't cancel it; a photo that got an owner or details is kept.
     */
    fun discardPendingScan() {
        val id = pendingScan.value
        if (id <= 0L) return
        pendingScan.value = 0L
        scope.launch {
            runCatching {
                val a = vault.observeAttachment(id).first() ?: return@runCatching
                if (a.ownerType == null && vault.observeDocumentFor(id).first() == null) vault.delete(a)
            }
        }
    }
}

data class ImportState(
    val loaded: Boolean = false,
    val project: ProjectEntity? = null,
    val accounts: List<WorkAccountEntity> = emptyList(),
    val workers: List<WorkerEntity> = emptyList(),
    val contractors: List<ContractorEntity> = emptyList(),
    val existingPayments: List<ImportDuplicates.Existing> = emptyList(),
    val existingExpenses: List<ImportDuplicates.Existing> = emptyList(),
    val history: List<ImportHistoryEntity> = emptyList(),
    /** Attendance already recorded in the project (worker / account / day). */
    val existingAttendance: Set<AttendanceKey> = emptySet(),
    /** Worker id → effective-from days of their wage rates. */
    val rateDays: Map<Long, List<Long>> = emptyMap(),
) {
    fun attendanceChecks(todayEpochDay: Long) = AttendanceChecks(existingAttendance, todayEpochDay) { w, day -> rateDays[w]?.any { it <= day } == true }
    val projectId: Long get() = project?.id ?: 0L
    fun account(id: Long?) = accounts.firstOrNull { it.id == id }
}

@HiltViewModel
class ImportViewModel @Inject constructor(
    val session: ImportSession,
    projects: ProjectRepository,
    workforce: WorkforceRepository,
    finance: FinanceRepository,
    private val ledger: LedgerRepository,
    private val workforceRepo: WorkforceRepository,
    private val site: SiteRepository,
    private val vault: VaultRepository,
    private val ocr: OcrService,
    private val time: TimeSource,
) : ViewModel() {
    private val storing = Storing()
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val today: LocalDate get() = time.today()
    val busy = MutableStateFlow(false)
    /** True while [saveBillExpense] runs: leaving 223 then would delete the scan photo the save is about to attach. */
    val savingBill = MutableStateFlow(false)

    @OptIn(ExperimentalCoroutinesApi::class)
    val state = projects.observeActiveProject().flatMapLatest { p ->
        if (p == null) flowOf(ImportState(loaded = true))
        else combine(finance.observeLedger(p.id), workforce.observeWorkers(), site.observeImports(), workforce.observeAllRates(), workforce.observeContractors()) { l, w, h, rates, k ->
            ImportState(true, p, l.accounts.filter { it.archivedAt == null }, w.filter { it.isActive }, k.filter { it.isActive },
                l.payments.filter { it.deletedAt == null }.map { ImportDuplicates.Existing(it.id, it.epochDay, Money(it.amountPaise), it.payeeName) },
                l.expenses.map { ImportDuplicates.Existing(it.id, it.epochDay, Money(it.amountPaise), it.vendor) },
                h.filter { it.projectId == p.id },
                l.attendance.map { AttendanceKey(it.workerId, it.workAccountId, it.epochDay) }.toSet(),
                rates.groupBy({ it.workerId }, { it.effectiveFromEpochDay }))
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ImportState())

    /** The active project's id. The scanner doesn't show [state], so nothing may be collecting it: wait for real data, not its initial value. */
    private suspend fun projectId(): Long = state.first { it.loaded }.projectId

    /** 222: stores the bill photo in the vault, reads it on-device and returns the attachment id and whether it was readable. */
    fun scan(file: File, done: (attachmentId: Long, readable: Boolean) -> Unit) = viewModelScope.launch {
        busy.value = true // first: a second tap while the project is being read must not start another scan
        val pid = projectId().takeIf { it > 0 } ?: return@launch run { busy.value = false; messages.tryEmit("Create a project first") }
        // A new scan replaces any earlier unsaved one.
        session.discardPendingScan()
        val startedAt = time.nowMillis()
        val id = when (val r = vault.importFile(file, file.name, "image/jpeg", pid, AttachmentKind.BILL, "Scanned bill")) {
            is Outcome.Success -> r.value
            else -> { busy.value = false; messages.tryEmit("Couldn't store the photo"); return@launch }
        }
        file.delete()
        val a = vault.observeAttachment(id).first()
        // Only a photo stored by this scan is removed if the user leaves without saving (the same file may already be in the vault).
        if (a != null && a.createdAt >= startedAt && a.ownerType == null) session.pendingScan.value = id
        val fields = a?.let { runCatching { ocr.recognize(vault.file(it)).fields }.getOrNull() }
        session.ocr.value = fields
        busy.value = false
        done(id, fields != null && fields.overall != Confidence.LOW && !fields.total.isMissing)
    }

    /** 223: one expense from the reviewed bill; the photo is attached to it and its details saved as a document. */
    fun saveBillExpense(attachmentId: Long, e: ExpenseEntity, done: (Long) -> Unit) = viewModelScope.launch { storing.once("saveBillExpense") {
        // Claimed synchronously (Main.immediate) before any suspension: ignores double taps and blocks leaving mid-save.
        if (savingBill.value) return@launch
        savingBill.value = true
        try { saveBill(attachmentId, e, done) } finally { savingBill.value = false }
    } }

    private suspend fun saveBill(attachmentId: Long, e: ExpenseEntity, done: (Long) -> Unit) {
        val pid = projectId()
        when (val r = ledger.saveExpense(e.copy(projectId = pid))) {
            is Outcome.Success -> {
                if (attachmentId > 0) vault.observeAttachment(attachmentId).first()?.let { a ->
                    // A photo already linked elsewhere (same file scanned again) keeps its link and details.
                    if (a.ownerType == null) vault.update(a.copy(ownerType = OwnerType.EXPENSE, ownerId = r.value, caption = e.title))
                    if (vault.observeDocumentFor(a.id).first() == null)
                        vault.saveDocument(DocumentEntity(attachmentId = a.id, projectId = pid, title = e.title, documentNumber = e.billNumber, partyName = e.vendor,
                            amountPaise = e.amountPaise, epochDay = e.epochDay, createdAt = 0))
                }
                session.scanSaved(attachmentId)
                val h = site.recordImport(ImportHistoryEntity(projectId = pid, source = ImportSource.OCR, fileName = "Bill photo", status = ImportStatus.COMPLETED,
                    recordsCreated = 1, recordsSkipped = 0, summary = "Expense ${IndianFormat.rupees(Money(e.amountPaise))} ${e.vendor}".trim(), importedAt = 0))
                session.ocr.value = null
                done(h)
            }
            is Outcome.Invalid -> messages.tryEmit(r.errors.values.first())
            is Outcome.Failure -> messages.tryEmit(r.message)
        }
    }

    /** Writes a confirmed plan. Every record goes through its normal repository (same validation as manual entry). */
    fun execute(plan: ImportPlan, source: ImportSource, fileName: String, done: (Long) -> Unit) = viewModelScope.launch { storing.once("execute") {
        busy.value = true
        val pid = projectId()
        var created = 0; val failed = mutableListOf<String>()
        plan.payments.forEachIndexed { i, p -> when (val r = ledger.savePayment(p, asked = i in plan.asked)) { is Outcome.Success -> created++; is Outcome.Invalid -> failed += r.errors.values.first(); is Outcome.Failure -> failed += r.message } }
        plan.expenses.forEach { e -> when (val r = ledger.saveExpense(e)) { is Outcome.Success -> created++; is Outcome.Invalid -> failed += r.errors.values.first(); is Outcome.Failure -> failed += r.message } }
        if (plan.attendance.isNotEmpty()) when (val r = workforceRepo.markAll(pid, plan.attendance)) {
            is Outcome.Success -> created += r.value.size
            // The batch is all-or-nothing: if one row is refused, save the others one by one and report only the refused rows.
            is Outcome.Invalid, is Outcome.Failure -> plan.attendance.forEach { d ->
                when (val one = workforceRepo.mark(pid, d)) {
                    is Outcome.Success -> created++
                    is Outcome.Invalid -> failed += "Attendance ${IndianFormat.date(d.epochDay)}: ${one.errors.values.first()}"
                    is Outcome.Failure -> failed += one.message
                }
            }
        }
        val skipped = plan.skipped.size + failed.size
        val status = when { created == 0 -> ImportStatus.FAILED; skipped > 0 || plan.duplicates.isNotEmpty() -> ImportStatus.PARTIAL; else -> ImportStatus.COMPLETED }
        val summary = buildList {
            if (plan.payments.isNotEmpty()) add("${plan.payments.size} payments"); if (plan.expenses.isNotEmpty()) add("${plan.expenses.size} expenses")
            if (plan.attendance.isNotEmpty()) add("${plan.attendance.size} attendance"); failed.firstOrNull()?.let { add("Failed: $it") }
        }.joinToString(" · ")
        val h = site.recordImport(ImportHistoryEntity(projectId = pid, source = source, fileName = fileName, status = status, recordsCreated = created, recordsSkipped = skipped,
            duplicatesFound = plan.duplicates.size, summary = summary, importedAt = 0))
        busy.value = false
        done(h)
    } }

    /** 225: reads a picked CSV (UTF-8). Unreadable or unsuitable files go to 230 with the reason. */
    fun openCsv(context: android.content.Context, uri: Uri, onOk: () -> Unit, onError: () -> Unit) = viewModelScope.launch {
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val name = context.contentResolver.query(uri, null, null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(c.getColumnIndexOrThrow(android.provider.OpenableColumns.DISPLAY_NAME)) else null } ?: "import.csv"
                // Bounded read: stop as soon as the file is known to exceed the limit instead of loading all of it.
                val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
                    val out = java.io.ByteArrayOutputStream()
                    val buf = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val n = input.read(buf); if (n < 0) break
                        total += n
                        if (total > MAX_CSV_BYTES) error("File is larger than 5 MB")
                        out.write(buf, 0, n)
                    }
                    out.toByteArray()
                } ?: error("Can't read the file")
                val text = String(bytes, Charsets.UTF_8)
                if (text.contains('\u0000')) error("This looks like a binary file (e.g. .xlsx). Save the sheet as CSV (UTF-8) first.")
                name to (bytes.size.toLong() to Csv.parse(text))
            }
        }
        result.fold({ (name, p) ->
            val (size, rows) = p
            if (rows.size < 2 || rows.first().size < 2) { session.error.value = "Invalid CSV Format" to "Expected UTF-8 CSV with a header row and at least Date and Amount columns."; onError() }
            else { session.csv.value = ImportSession.CsvFile(name, size, rows, CsvImport.suggestMapping(rows.first())); onOk() }
        }, { session.error.value = "Couldn't read the file" to (it.message ?: "Unknown error"); onError() })
    }
}

private const val MAX_CSV_BYTES = 5_000_000L

@Composable
private fun Messages(vm: ImportViewModel, snack: SnackbarHostState) { BlMessages(vm.messages, snack) }

// ---------------------------------------------------------------------------------------------------------------------
// 221 — Smart import hub

@Composable
fun ImportHubScreen(nav: NavController, vm: ImportViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val c = BlTheme.colors
    BlListScreen("Smart import", subtitle = "100% On-Device Processing", onBack = { nav.popBackStack() }) {
        listOf(
            Triple("document_scanner", "Scan Paper Bill (Offline OCR)" to "Extract vendor, date & ₹ total on-device", S222OfflineBillOcrScanner),
            Triple("content_paste_go", "Parse Contractor Text / Note" to "Paste attendance or payment messages", S224ParseContractorText),
            Triple("table_view", "Import CSV / Spreadsheet" to "Migrate old construction sheets", S225ImportCsvFile),
        ).forEach { (icon, t, route) ->
            item { BlListCard(t.first, subtitle = t.second, leadingIcon = icon, onClick = { nav.navigate(route) }) }
        }
        if (s.history.isNotEmpty()) item { BlSectionHeader("Recent imports") }
        items(s.history.take(10), key = { it.id }) { h ->
            BlListCard("${h.source.label} • ${h.fileName}", subtitle = "${IndianFormat.dateTime(h.importedAt)} • ${h.summary}", trailing = "${h.recordsCreated}",
                trailingCaption = h.status.label, trailingColor = when (h.status) { ImportStatus.COMPLETED -> c.success; ImportStatus.PARTIAL -> c.warning; ImportStatus.FAILED -> c.primary },
                onClick = { nav.navigate(S228ImportSuccess(h.id)) })
        }
        item { BlText("Nothing leaves this phone. Every imported record is checked like a manual entry and duplicates are skipped.", BlTheme.type.bodySm, color = c.onSurfaceMuted) }
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// 222 — Scanner, 229 — low confidence, 223 — review

@Composable
fun BillScannerScreen(nav: NavController, vm: ImportViewModel = hiltViewModel()) {
    val busy by vm.busy.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }; Messages(vm, snack)
    var camera by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    fun handle(file: File) = vm.scan(file) { id, ok -> nav.navigate(if (ok) S223ReviewOcrFields(id) else S229LowConfidenceOcr) { popUpTo<S222OfflineBillOcrScanner> { inclusive = true } } }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            val f = File(context.cacheDir, "scan_${System.currentTimeMillis()}.jpg")
            runCatching { context.contentResolver.openInputStream(uri)?.use { i -> f.outputStream().use { i.copyTo(it) } } }.onSuccess { handle(f) }.onFailure { vm.messages.tryEmit("Couldn't read the photo") }
        }
    }
    if (camera && !busy) {
        Column(Modifier.fillMaxSize()) {
            BlTopBar("Scan bill (OCR)", subtitle = "Align printed or handwritten bill", onBack = { camera = false })
            CameraCapture(Modifier.fillMaxSize(), onCaptured = { camera = false; handle(it) }, onError = { camera = false; vm.messages.tryEmit(it) })
        }
        return
    }
    BlScreen("Scan bill (OCR)", subtitle = "On-device ML engine", onBack = { nav.popBackStack() }, snackbar = snack, bottomBar = {
        BlButton(if (busy) "Reading the bill…" else "Capture & Extract", Modifier.weight(1f), enabled = !busy) { camera = true }
    }) {
        BlCard(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(vertical = BlSpace.xl), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
                BlIcon("center_focus_strong", size = 48.dp)
                BlText("Align printed or handwritten bill", BlTheme.type.titleMd)
                BlText("Processed locally • No internet used", BlTheme.type.bodySm, color = BlTheme.colors.onSurfaceSecondary)
            }
        }
        BlButton("Choose bill photo from gallery", Modifier.fillMaxWidth(), style = BlButtonStyle.SECONDARY, icon = "photo_library", enabled = !busy) {
            picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
        BlText("The photo is kept with the expense in the vault. Check every field before saving — OCR can misread handwriting.", BlTheme.type.bodySm, color = BlTheme.colors.onSurfaceMuted)
    }
}

@Composable
fun LowConfidenceScreen(nav: NavController, vm: ImportViewModel = hiltViewModel()) {
    // Leaving without saving removes the stored scan photo; "Enter manually" keeps it and links it to the expense.
    fun leave() { vm.session.discardPendingScan(); nav.popBackStack() }
    androidx.activity.compose.BackHandler { leave() }
    BlScreen("Scan quality low", subtitle = "Retry needed", onBack = { leave() }) {
        BlEmptyState("blur_on", "Could not read bill clearly", "Hold steady in brighter light or enter amount manually.",
            primaryAction = "Retake Photo", onPrimary = { vm.session.discardPendingScan(); nav.navigate(S222OfflineBillOcrScanner) { popUpTo<S229LowConfidenceOcr> { inclusive = true } } },
            secondaryAction = "Enter manually", onSecondary = { nav.navigate(S223ReviewOcrFields(vm.session.pendingScan.value)) { popUpTo<S229LowConfidenceOcr> { inclusive = true } } })
    }
}

@Composable
fun ReviewOcrScreen(nav: NavController, attachmentId: Long, vm: ImportViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val fields by vm.session.ocr.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }; Messages(vm, snack)
    val f = fields
    var vendor by rememberSaveable { mutableStateOf(f?.vendor?.value.orEmpty()) }
    var date by rememberSaveable { mutableStateOf(f?.date?.value?.takeIf { !it.isAfter(vm.today) } ?: vm.today) }
    var total by rememberSaveable { mutableStateOf(f?.total?.value?.let { java.math.BigDecimal.valueOf(it.paise, 2).stripTrailingZeros().toPlainString() }.orEmpty()) }
    var number by rememberSaveable { mutableStateOf(f?.billNumber?.value.orEmpty()) }
    var title by rememberSaveable { mutableStateOf(f?.items?.firstOrNull()?.first ?: "") }
    var category by rememberSaveable { mutableStateOf(ExpenseCategory.MATERIAL) }
    var account by rememberSaveable { mutableStateOf<Long?>(null) }
    var paid by rememberSaveable { mutableStateOf(true) }
    var mode by rememberSaveable { mutableStateOf(PaymentMode.CASH) }
    val pct = when (f?.overall) { Confidence.HIGH -> "High"; Confidence.MEDIUM -> "Medium"; Confidence.LOW -> "Low"; null -> null }
    val amount = Money.parse(total)
    val dup = amount?.let { ImportDuplicates.matches(date.toEpochDay(), it, vendor.ifBlank { null }, s.existingExpenses).firstOrNull() }
    val savingBill by vm.savingBill.collectAsStateWithLifecycle()
    // Ignored while the expense is being saved: leaving would delete the photo the save is attaching (and cancel the save).
    fun leave() { if (vm.savingBill.value) return; vm.session.discardPendingScan(); nav.popBackStack() }
    androidx.activity.compose.BackHandler { leave() }
    BlScreen("Review extracted bill", subtitle = pct?.let { "$it OCR confidence" } ?: "Manual entry", onBack = { leave() }, snackbar = snack, bottomBar = {
        BlButton("Confirm & Save Expense", Modifier.weight(1f), enabled = !savingBill) {
            if (amount == null || !amount.isPositive) { vm.messages.tryEmit("Enter the bill total"); return@BlButton }
            vm.saveBillExpense(attachmentId, ExpenseEntity(projectId = 0, workAccountId = account, category = category, title = title.ifBlank { vendor.ifBlank { "Bill" } }, vendor = vendor.trim(),
                amountPaise = amount.paise, paidPaise = if (paid) amount.paise else 0, mode = mode, epochDay = date.toEpochDay(), billNumber = number.trim(),
                notes = "From scanned bill" + (f?.tax?.value?.let { ". Tax included: ${IndianFormat.rupees(it)}" } ?: ""), createdAt = 0, updatedAt = 0)) { h -> nav.navigate(S228ImportSuccess(h)) { popUpTo<S221SmartImportOfflineOcr>() } }
        }
    }) {
        fun hint(c: Confidence?) = when (c) { Confidence.LOW -> "Check this — low confidence"; Confidence.MEDIUM -> "Please confirm"; else -> null }
        BlTextField(vendor, { vendor = it }, label = "Detected Vendor", placeholder = "Supplier or shop", error = hint(f?.vendor?.confidence?.takeIf { f.vendor.isMissing || it != Confidence.HIGH }))
        BlDateField(date, { date = it }, label = "Bill Date", maxDate = vm.today)
        Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
            BlTextField(total, { total = it }, Modifier.weight(1f), label = "Total (₹)", required = true, style = FieldStyle.MONO, keyboardType = KeyboardType.Decimal,
                error = hint(f?.total?.confidence?.takeIf { it != Confidence.HIGH }))
            BlTextField(number, { number = it }, Modifier.weight(1f), label = "Bill no.", placeholder = "INV-408")
        }
        BlTextField(title, { title = it }, label = "Expense title", placeholder = "e.g. Cement 145 bags")
        BlDropdown(ExpenseCategory.entries, category, { it.label }, { category = it }, fieldLabel = "Category")
        BlDropdown(listOf<Long?>(null) + s.accounts.map { it.id }, account, { id -> s.account(id)?.let { "Account ${it.code} — ${it.name}" } ?: "Site expenses (no account)" }, { account = it }, fieldLabel = "Work account")
        Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
            BlDropdown(listOf(true, false), paid, { if (it) "Paid in full" else "Not paid yet" }, { paid = it }, Modifier.weight(1f), fieldLabel = "Payment")
            BlDropdown(PaymentMode.entries, mode, { it.label }, { mode = it }, Modifier.weight(1f), fieldLabel = "Mode")
        }
        dup?.let { BlAlertBanner("Possible duplicate", "An expense of ${ImportDuplicates.describe(it)} already exists. Save only if this is a different bill.") }
        if (f != null && f.items.isNotEmpty()) BlCard(Modifier.fillMaxWidth(), verticalSpacing = 2.dp) {
            BlOverline("Lines read from the bill")
            f.items.take(8).forEach { (n, m) -> BlKeyValue(n, m.let(IndianFormat::rupees)) }
        }
        f?.tax?.value?.let { BlKeyValue("Tax included in the total", IndianFormat.rupees(it)) }
        BlText("A material bill recorded here is a site expense. If the same delivery is recorded as a supplier purchase, link it there instead so it isn't counted twice.",
            BlTheme.type.bodySm, color = BlTheme.colors.onSurfaceSecondary)
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// 224 — Text parser

@Composable
fun ParseTextScreen(nav: NavController, vm: ImportViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }; Messages(vm, snack)
    var text by rememberSaveable { mutableStateOf("") }
    var account by rememberSaveable { mutableStateOf<Long?>(null) }
    /** Lines that look like a repeat and are to be imported all the same. */
    var sure by rememberSaveable { mutableStateOf(listOf<Int>()) }
    val entries = remember(text, s.workers, s.contractors) { TextImportParser.parse(text, s.workers.map { it.name }, vm.today, s.contractors.map { it.name }) }
    val plan = remember(entries, account, s, sure) { ImportPlanner.fromText(entries, s.projectId, s.account(account), s.workers, s.existingPayments, vm.today.toEpochDay(),
        s.attendanceChecks(vm.today.toEpochDay()), sure.toSet(), s.contractors) }
    val c = BlTheme.colors
    BlScreen("Text log parser", subtitle = "Offline extraction", onBack = { nav.popBackStack() }, snackbar = snack, bottomBar = {
        BlButton(if (plan.size == 0) "Nothing to import yet" else "Import ${plan.size} Parsed Record${if (plan.size == 1) "" else "s"}", Modifier.weight(1f), enabled = plan.size > 0 && !busy) {
            vm.execute(plan, ImportSource.TEXT, "Pasted text") { h -> nav.navigate(S228ImportSuccess(h)) { popUpTo<S221SmartImportOfflineOcr>() } }
        }
    }) {
        BlTextField(text, { text = it; sure = emptyList() }, label = "Paste messages or notes", placeholder = "18/12 Ramesh full day\n18/12 Paid Ramesh 1500 UPI", singleLine = false, minLines = 5)
        BlDropdown(listOf<Long?>(null) + s.accounts.map { it.id }, account, { id -> s.account(id)?.let { "Account ${it.code} — ${it.name}" } ?: "Choose work account" }, { account = it },
            fieldLabel = "Work account for these records", required = true)
        if (entries.isNotEmpty()) BlCard(Modifier.fillMaxWidth(), verticalSpacing = 4.dp) {
            BlOverline("Detected: ${plan.attendance.size} attendance + ${plan.payments.size} payment${if (plan.payments.size == 1) "" else "s"}")
            val paidTotal = plan.payments.fold(Money.ZERO) { a, p -> a + Money(p.amountPaise) }
            if (paidTotal.isPositive) BlText("Paid: ${IndianFormat.rupees(paidTotal)}", BlTheme.type.monoSm)
            entries.forEach { e ->
                val skip = plan.skipped.firstOrNull { it.first == e.lineNumber }?.second ?: plan.duplicates.firstOrNull { it.first == e.lineNumber }?.second
                val what = when (e) {
                    is ParsedEntry.Attendance -> "Attendance • ${e.workerName.value ?: "?"} • ${e.status.value?.label ?: "?"} • ${e.date.value?.let(IndianFormat::date) ?: "today"}"
                    is ParsedEntry.Payment -> "Payment • ${e.payee.value ?: "account"} • ${e.amount.value?.let(IndianFormat::rupees) ?: "?"} • ${e.mode.value?.label ?: "Cash"}"
                    is ParsedEntry.Measurement -> "Measurement • ${e.label.value ?: ""}"
                    is ParsedEntry.Unrecognised -> "Not understood"
                }
                Row(verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f).padding(end = BlSpace.sm)) {
                        BlText(what, BlTheme.type.bodyMd, color = if (skip != null) c.onSurfaceMuted else c.onSurface)
                        BlText("Line ${e.lineNumber}: ${e.line.take(80)}", BlTheme.type.monoSm, color = c.onSurfaceSecondary)
                        skip?.let { BlText("Skipped: $it", BlTheme.type.bodySm, color = c.warning) }
                        val meant = plan.onPurpose.firstOrNull { it.first == e.lineNumber }
                        if (meant != null || e is ParsedEntry.Payment && plan.duplicates.any { it.first == e.lineNumber }) Repeat(e.lineNumber, meant?.second) { sure = if (it) sure + e.lineNumber else sure - e.lineNumber }
                    }
                    BlBadge(if (skip == null) "Import" else "Skip", tone = if (skip == null) BadgeTone.SUCCESS else BadgeTone.NEUTRAL)
                }
            }
        }
        BlText("Workers and contractors are matched by name with your lists. Attendance uses each worker's wage rate on that date; payments go to the chosen account.",
            BlTheme.type.bodySm, color = c.onSurfaceMuted)
    }
}

/** Two equal payments within three days are usually one that was written down twice. When they are two, a tap imports the second one as well. [why] is set once that was chosen. */
@Composable
private fun Repeat(line: Int, why: String?, choose: (Boolean) -> Unit) {
    if (why != null) BlText(stringResource(R.string.import_on_purpose, why), BlTheme.type.bodySm, color = BlTheme.colors.onSurfaceSecondary)
    val label = stringResource(if (why == null) R.string.import_anyway else R.string.import_leave_out); val which = stringResource(R.string.import_which, label, line)
    BlButton(label, Modifier.semantics { contentDescription = which }, style = BlButtonStyle.GHOST, height = 40.dp) { choose(why == null) }
}

// ---------------------------------------------------------------------------------------------------------------------
// 225 — Pick CSV, 226 — map columns, 227 — preview, 228 — success, 230 — error

@Composable
fun ImportCsvScreen(nav: NavController, vm: ImportViewModel = hiltViewModel()) {
    val file by vm.session.csv.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.openCsv(context, uri, onOk = { nav.navigate(S226MapCsvColumns) }, onError = { nav.navigate(S230ImportErrorState) })
    }
    BlScreen("Import CSV / Excel", subtitle = "Local storage", onBack = { nav.popBackStack() }, bottomBar = {
        BlButton("Choose CSV file", Modifier.weight(1f), icon = "upload_file") { picker.launch(arrayOf("text/csv", "text/comma-separated-values", "text/plain", "application/csv", "text/*")) }
    }) {
        file?.let { f ->
            BlListCard(f.name, subtitle = "${f.rows.size - 1} rows • ${IndianFormat.quantity(java.math.BigDecimal(f.sizeBytes).divide(java.math.BigDecimal(1024), 1, java.math.RoundingMode.HALF_UP))} KB",
                leadingIcon = "table_view", onClick = { nav.navigate(S226MapCsvColumns) })
        }
        BlCard(Modifier.fillMaxWidth(), verticalSpacing = 4.dp) {
            BlOverline("Supported")
            BlText("UTF-8 CSV with a header row (export from Excel or Google Sheets as CSV). Dates as DD/MM/YYYY; amounts like 2,81,835 or 8650.", BlTheme.type.bodySm)
            BlText("Import payments, attendance or site expenses. You map the columns and see every row before anything is saved.", BlTheme.type.bodySm, color = BlTheme.colors.onSurfaceSecondary)
        }
    }
}

@Composable
fun MapColumnsScreen(nav: NavController, vm: ImportViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val file by vm.session.csv.collectAsStateWithLifecycle()
    val f = file
    BlScreen("Map columns", subtitle = f?.name, onBack = { nav.popBackStack() }, bottomBar = {
        BlButton("Preview Import", Modifier.weight(1f), enabled = f != null) { nav.navigate(S227ImportPreview) }
    }) {
        if (f == null) { BlEmptyState("table_view", "No file chosen", "Choose a CSV file first.", primaryAction = "Choose file", onPrimary = { nav.navigate(S225ImportCsvFile) }); return@BlScreen }
        BlDropdown(ImportKind.entries, f.kind, { it.label }, { vm.session.csv.value = f.copy(kind = it) }, fieldLabel = "Import as")
        BlDropdown(listOf<Long?>(null) + s.accounts.map { it.id }, f.defaultAccount, { id -> s.account(id)?.let { "Account ${it.code} — ${it.name}" } ?: if (f.kind == ImportKind.EXPENSES) "Site expenses (no account)" else "Choose default account" },
            { vm.session.csv.value = f.copy(defaultAccount = it) }, fieldLabel = "Default work account", required = f.kind != ImportKind.EXPENSES)
        val header = f.rows.first()
        header.forEachIndexed { i, h ->
            val sample = f.rows.drop(1).firstOrNull()?.getOrNull(i).orEmpty()
            BlDropdown(ImportField.entries, f.mapping[i] ?: ImportField.IGNORE, { if (it == ImportField.IGNORE) "Don't import" else "→ ${it.label}" },
                { v -> vm.session.csv.value = f.copy(mapping = f.mapping + (i to v)) }, fieldLabel = "Col ${'A' + i}: ${h.ifBlank { "(no name)" }}${if (sample.isNotBlank()) "  e.g. ${sample.take(24)}" else ""}")
        }
    }
}

@Composable
fun ImportPreviewScreen(nav: NavController, vm: ImportViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val file by vm.session.csv.collectAsStateWithLifecycle()
    val f = file
    val preview: CsvPreview? = remember(f) { f?.let { CsvImport.preview(it.rows, it.mapping, it.kind) } }
    var sure by rememberSaveable { mutableStateOf(listOf<Int>()) }
    val plan = remember(preview, s, sure) { if (f == null || preview == null) ImportPlan() else ImportPlanner.fromCsv(preview, f.kind, s.projectId, s.accounts, s.account(f.defaultAccount), s.workers,
        if (f.kind == ImportKind.EXPENSES) s.existingExpenses else s.existingPayments, s.attendanceChecks(vm.today.toEpochDay()), sure.toSet(), s.contractors) }
    val c = BlTheme.colors
    BlListScreen("Import preview", subtitle = "${plan.size} valid • ${plan.duplicates.size} duplicate${if (plan.duplicates.size == 1) "" else "s"}", onBack = { nav.popBackStack() }, bottomBar = {
        BlButton(if (busy) "Importing…" else "Import ${plan.size} Records", Modifier.weight(1f), enabled = plan.size > 0 && !busy) {
            vm.execute(plan, ImportSource.CSV, f?.name ?: "CSV") { h -> vm.session.csv.value = null; nav.navigate(S228ImportSuccess(h)) { popUpTo<S221SmartImportOfflineOcr>() } }
        }
    }) {
        if (preview == null) { item { BlEmptyState("table_view", "No file chosen", "Choose a CSV file first.") }; return@BlListScreen }
        preview.issues.filter { it.row == 0 }.forEach { i -> item { BlAlertBanner("Fix the column mapping", i.message, tone = BadgeTone.ERROR, icon = "error") } }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
                BlCard(Modifier.weight(1f), padding = PaddingValues(BlSpace.md)) { BlOverline("Ready to Import"); BlText("${plan.size} rows", BlTheme.type.headlineSm, color = c.success) }
                BlCard(Modifier.weight(1f), padding = PaddingValues(BlSpace.md)) { BlOverline("Duplicate Skipped"); BlText("${plan.duplicates.size} row${if (plan.duplicates.size == 1) "" else "s"}", BlTheme.type.headlineSm, color = c.warning) }
            }
        }
        if (plan.skipped.isNotEmpty()) item { BlSectionHeader("Not imported (${plan.skipped.size})") }
        items(plan.skipped, key = { "s${it.first}" }) { (row, msg) -> BlText("Row $row: $msg", BlTheme.type.bodySm, color = c.warning) }
        if (plan.duplicates.isNotEmpty() || plan.onPurpose.isNotEmpty()) item { BlSectionHeader("Duplicates") }
        items((plan.duplicates + plan.onPurpose).sortedBy { it.first }, key = { "d${it.first}" }) { (row, msg) -> val meant = plan.onPurpose.any { it.first == row }
            Column { BlText("Row $row: $msg", BlTheme.type.bodySm, color = c.onSurfaceSecondary); if (f?.kind != ImportKind.ATTENDANCE) Repeat(row, msg.takeIf { meant }) { sure = if (it) sure + row else sure - row } } }
        item { BlText("Records are saved through the same checks as manual entry. Payments never change any cost.", BlTheme.type.bodySm, color = c.onSurfaceMuted) }
    }
}

@Composable
fun ImportSuccessScreen(nav: NavController, importId: Long, vm: ImportViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val h = s.history.firstOrNull { it.id == importId } ?: s.history.firstOrNull().takeIf { importId == 0L }
    BlScreen("Import complete", subtitle = "Offline database updated", onBack = { nav.popBackStack() }) {
        if (h == null) { if (s.loaded) BlEmptyState("check_circle", "Import Successful", "Records saved locally to ${s.project?.name ?: "your project"}."); return@BlScreen }
        BlEmptyState(if (h.status == ImportStatus.FAILED) "error_outline" else "check_circle",
            when (h.status) { ImportStatus.COMPLETED -> "Import Successful"; ImportStatus.PARTIAL -> "Imported with skips"; ImportStatus.FAILED -> "Nothing imported" },
            "Records saved locally to ${s.project?.name ?: "your project"}.",
            primaryAction = if (h.summary.contains("expense", true)) "View Expenses" else "View Ledger",
            onPrimary = { nav.navigate(if (h.summary.contains("expense", true)) S091ExpensesList else S072AllTransactionsList) })
        BlCard(Modifier.fillMaxWidth(), verticalSpacing = 2.dp) {
            BlKeyValue("Created", "${h.recordsCreated}")
            BlKeyValue("Skipped", "${h.recordsSkipped}")
            BlKeyValue("Duplicates", "${h.duplicatesFound}")
            BlText(h.summary, BlTheme.type.bodySm, color = BlTheme.colors.onSurfaceSecondary)
        }
    }
}

@Composable
fun ImportErrorScreen(nav: NavController, vm: ImportViewModel = hiltViewModel()) {
    val err by vm.session.error.collectAsStateWithLifecycle()
    BlScreen("Import failed", subtitle = "Unsupported file", onBack = { nav.popBackStack() }) {
        BlEmptyState("error_outline", err?.first ?: "Invalid CSV Format", err?.second ?: "Expected UTF-8 CSV with at least Date and Amount columns.",
            primaryAction = "Choose Another File", onPrimary = { nav.navigate(S225ImportCsvFile) { popUpTo<S225ImportCsvFile> { inclusive = true } } })
    }
}

package com.buildledger.feature.workforce

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.buildledger.core.common.IoDispatcher
import com.buildledger.core.common.TimeSource
import com.buildledger.core.data.files.FileStore
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BlButton
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlChip
import com.buildledger.core.designsystem.component.BlIcon
import com.buildledger.core.designsystem.component.BlIconButton
import com.buildledger.core.designsystem.component.BlInfoNote
import com.buildledger.core.designsystem.component.BlOverline
import com.buildledger.core.designsystem.component.BlScreen
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.reporting.DateRange
import com.buildledger.core.reporting.ExportFormat
import com.buildledger.core.reporting.ReportExporter
import com.buildledger.core.reporting.ReportKind
import com.buildledger.core.reporting.ReportRepository
import com.buildledger.core.ui.shareFile
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.YearMonth
import javax.inject.Inject

enum class ExportPeriod(val label: String) { THIS_MONTH("This month"), LAST_MONTH("Last month"), ALL("All dates") }

/** Formats offered on 070: the design's PDF muster roll and CSV, plus Excel and plain text. */
val ATTENDANCE_FORMATS = listOf(
    Triple(ExportFormat.PDF, "PDF Muster Roll", "Printable A4 attendance sheet") to "picture_as_pdf",
    Triple(ExportFormat.CSV, "CSV Spreadsheet", "Raw daily shift & wage rows") to "table_chart",
    Triple(ExportFormat.XLSX, "Excel Workbook", "Same rows as an .xlsx file") to "grid_on",
    Triple(ExportFormat.TEXT, "Plain Text", "Readable summary to paste or message") to "description",
)

@HiltViewModel
class AttendanceExportViewModel @Inject constructor(
    data: WorkforceData,
    private val reports: ReportRepository,
    private val files: FileStore,
    time: TimeSource,
    @IoDispatcher private val io: CoroutineDispatcher,
) : ViewModel() {
    val today: LocalDate = time.today()
    val snapshot = data.snapshot().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), WorkforceSnapshot(today = today))
    private val _period = MutableStateFlow(ExportPeriod.THIS_MONTH)
    val period = _period.asStateFlow()
    private val _format = MutableStateFlow(ExportFormat.PDF)
    val format = _format.asStateFlow()
    val busy = MutableStateFlow(false)
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)

    fun setPeriod(p: ExportPeriod) { _period.value = p }
    fun setFormat(f: ExportFormat) { _format.value = f }

    fun range(p: ExportPeriod = _period.value): DateRange = when (p) {
        ExportPeriod.THIS_MONTH -> YearMonth.from(today).let { DateRange(it.atDay(1), today) }
        ExportPeriod.LAST_MONTH -> YearMonth.from(today).minusMonths(1).let { DateRange(it.atDay(1), it.atEndOfMonth()) }
        ExportPeriod.ALL -> DateRange.ALL
    }

    /** "Sharma_Residence_Dec2026_Attendance" */
    fun baseName(s: WorkforceSnapshot, p: ExportPeriod = _period.value): String {
        val project = (s.project?.name ?: "BuildLedger").replace(Regex("[^A-Za-z0-9]+"), "_").trim('_')
        val period = when (p) {
            ExportPeriod.THIS_MONTH -> monthFile(today)
            ExportPeriod.LAST_MONTH -> monthFile(today.minusMonths(1))
            ExportPeriod.ALL -> "All"
        }
        return "${project}_${period}_Attendance"
    }

    private suspend fun build() = reports.build(ReportKind.ATTENDANCE_PAYROLL, snapshot.value.projectId, range())

    /** Writes to app cache and hands the file to [then] (share sheet). */
    fun share(then: (File, ExportFormat) -> Unit) = viewModelScope.launch {
        if (snapshot.value.project == null) { messages.tryEmit("Create a project first"); return@launch }
        busy.value = true
        val f = _format.value
        runCatching {
            withContext(io) {
                val r = build()
                File(files.cacheDir(), "${baseName(snapshot.value)}.${f.extension}").also { out -> out.outputStream().use { ReportExporter.write(r, f, it) } }
            }
        }.onSuccess { then(it, f) }.onFailure { messages.tryEmit("Couldn't create the file: ${it.message}") }
        busy.value = false
    }

    /** Saves to a location the user picked through the Storage Access Framework. */
    fun saveTo(uri: android.net.Uri, resolver: android.content.ContentResolver) = viewModelScope.launch {
        busy.value = true
        val f = _format.value
        runCatching { withContext(io) { val r = build(); resolver.openOutputStream(uri, "wt")!!.use { ReportExporter.write(r, f, it) } } }
            .onSuccess { messages.tryEmit("Saved ${f.label} to your device") }.onFailure { messages.tryEmit("Couldn't save: ${it.message}") }
        busy.value = false
    }
}

/** 070 — Attendance export: muster roll / payroll report (core:reporting) as PDF, CSV, XLSX or text; save via SAF or share. */
@Composable
fun AttendanceExportScreen(nav: NavController, vm: AttendanceExportViewModel = hiltViewModel()) {
    val s by vm.snapshot.collectAsStateWithLifecycle()
    val period by vm.period.collectAsStateWithLifecycle()
    val format by vm.format.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { vm.messages.collect { snack.showSnackbar(it) } }
    val c = BlTheme.colors
    // One SAF launcher per format, because the document MIME type is fixed when the launcher is registered.
    val launchers = ATTENDANCE_FORMATS.associate { (f, _) ->
        f.first to rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(f.first.mime)) { uri -> uri?.let { vm.saveTo(it, context.contentResolver) } }
    }
    val range = vm.range(period)
    val facts = s.facts.filter { range.contains(it.epochDay) }
    val workers = facts.map { it.workerId }.distinct().size
    val name = vm.baseName(s, period)
    BlScreen(
        "Export attendance", onBack = { nav.popBackStack() }, snackbar = snack,
        actions = { BlIconButton("share", "Share file", enabled = !busy) { vm.share { file, f -> shareFile(context, file, f.mime, "Share attendance") } } },
        bottomBar = {
            BlButton(if (busy) "Preparing…" else "Save to Device Storage", Modifier.fillMaxWidth(), enabled = !busy && s.project != null) {
                launchers.getValue(format).launch("$name.${format.extension}")
            }
        },
    ) {
        BlCard(Modifier.fillMaxWidth(), verticalSpacing = BlSpace.xs) {
            BlOverline("Offline document")
            BlText(name, BlTheme.type.titleMd)
            BlText("Generated locally on device. Includes $workers worker${if (workers == 1) "" else "s"}, ${facts.map { it.epochDay }.distinct().size} days of shifts, and wage totals (${range.label}).",
                BlTheme.type.bodySm, color = c.onSurfaceSecondary)
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(BlSpace.xs)) {
            ExportPeriod.entries.forEach { p -> BlChip(p.label, p == period) { vm.setPeriod(p) } }
        }
        ATTENDANCE_FORMATS.forEach { (f, icon) ->
            val sel = f.first == format
            BlCard(Modifier.fillMaxWidth(), onClick = { vm.setFormat(f.first) }, selected = sel, borderColor = if (sel) c.onSurfaceSecondary else c.border, padding = PaddingValues(BlSpace.md)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BlIcon(icon, size = 22.dp)
                    Spacer(Modifier.width(BlSpace.md))
                    Column(Modifier.weight(1f)) {
                        BlText(f.second, BlTheme.type.titleSm)
                        BlText(f.third, BlTheme.type.bodySm, color = c.onSurfaceSecondary)
                    }
                    if (sel) BlIcon("check_circle", size = 20.dp, tint = c.success)
                }
            }
        }
        BlInfoNote("Nothing leaves this device unless you save or share the file yourself.")
    }
}

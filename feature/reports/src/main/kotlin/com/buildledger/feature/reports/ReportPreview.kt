package com.buildledger.feature.reports

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.setValue
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import androidx.navigation.toRoute
import com.buildledger.core.common.IoDispatcher
import com.buildledger.core.data.files.FileStore
import com.buildledger.core.data.repo.ProjectRepository
import com.buildledger.core.designsystem.BlRadius
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.component.BlButton
import com.buildledger.core.designsystem.component.BlButtonStyle
import com.buildledger.core.designsystem.component.BlIconButton
import com.buildledger.core.designsystem.component.BlLoading
import com.buildledger.core.designsystem.component.BlOutline
import com.buildledger.core.designsystem.component.BlScreen
import com.buildledger.core.designsystem.component.BlSkeleton
import com.buildledger.core.navigation.S242PdfReportPreview
import com.buildledger.core.navigation.S243ExportCsvJson
import com.buildledger.core.reporting.ExportFormat
import com.buildledger.core.reporting.Report
import com.buildledger.core.reporting.ReportExporter
import com.buildledger.core.reporting.ReportKind
import com.buildledger.core.reporting.ReportRepository
import com.buildledger.core.ui.shareFile
import com.buildledger.core.ui.viewFile
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

/** Shared report generation state: builds the report off the main thread and keeps a rendered preview. */
@HiltViewModel
class ReportViewModel @Inject constructor(
    handle: SavedStateHandle,
    private val projects: ProjectRepository,
    private val reports: ReportRepository,
    private val files: FileStore,
    @IoDispatcher private val io: CoroutineDispatcher,
) : ViewModel() {
    private val route = runCatching { handle.toRoute<S242PdfReportPreview>() }.getOrDefault(S242PdfReportPreview())
    private val key = route.reportKey
    /** The period and account chosen on 232–240 / 244, carried into the PDF. */
    private val range = com.buildledger.core.reporting.DateRange(
        route.from.takeIf { it >= 0 }?.let(java.time.LocalDate::ofEpochDay), route.to.takeIf { it >= 0 }?.let(java.time.LocalDate::ofEpochDay))
    private val _report = MutableStateFlow<Report?>(null)
    val report = _report.asStateFlow()
    private val _preview = MutableStateFlow<Bitmap?>(null)
    val preview = _preview.asStateFlow()
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    /** Nothing to report on, so nothing to wait for. */
    val noProject = MutableStateFlow(false)

    init {
        viewModelScope.launch {
            if (key.startsWith(CUSTOM_PREFIX)) {
                val (kinds, opts) = key.removePrefix(CUSTOM_PREFIX).split("|").let { it[0] to it.drop(1) }
                val photos = opts.firstOrNull { it.startsWith("photos=") }?.removePrefix("photos=")?.toIntOrNull() ?: 0
                loadCustom(kinds.split(",").mapNotNull { k -> ReportKind.entries.firstOrNull { it.key == k } }, photos)
            }
            else load(ReportKind.of(key.ifBlank { ReportKind.PROJECT_SUMMARY.key }), route.accountId)
        }
    }

    /** 241: several report kinds in one document. */
    suspend fun loadCustom(kinds: List<ReportKind>, photos: Int = 0) {
        val p = projects.observeActiveProject().first() ?: run { noProject.value = true; return }
        val r = withContext(io) { reports.custom(kinds.ifEmpty { listOf(ReportKind.PROJECT_SUMMARY) }, p.id, range, photos) }
        _report.value = r
        _preview.value = withContext(io) { renderPreview(r) }
    }

    suspend fun load(kind: ReportKind, accountId: Long = 0) {
        val p = projects.observeActiveProject().first() ?: run { noProject.value = true; return }
        val r = withContext(io) { reports.build(kind, p.id, range, accountId) }
        _report.value = r
        _preview.value = withContext(io) { renderPreview(r) }
    }

    /**
     * On-screen preview: a long report shows only its first part (about four pages, marked as continuing) so the bitmap
     * stays well below the platform's drawing limit; the PDF itself always has every page.
     */
    private fun renderPreview(r: Report): Bitmap? = runCatching { ReportExporter.image(r, ReportExporter.PREVIEW_MAX_PIXELS) }
        .onFailure { messages.tryEmit("Preview unavailable: open or save the PDF instead") }.getOrNull()

    /** Writes the report to app cache in [format]; used for sharing / opening. */
    fun export(format: ExportFormat, then: (File) -> Unit) = viewModelScope.launch {
        val r = _report.value ?: return@launch
        val f = withContext(io) { ReportExporter.writeFile(r, format, files.cacheDir()) }
        then(f)
    }

    /** Saves to a user-chosen location via the Storage Access Framework. */
    fun saveTo(uri: android.net.Uri, format: ExportFormat, resolver: android.content.ContentResolver) = viewModelScope.launch {
        val r = _report.value ?: return@launch
        runCatching { withContext(io) { resolver.openOutputStream(uri, "wt")!!.use { ReportExporter.write(r, format, it) } } }
            .onSuccess { messages.tryEmit("Saved ${format.label} to your device") }.onFailure { messages.tryEmit("Couldn't save: ${it.message}") }
    }

    fun fileName(format: ExportFormat): String = (_report.value?.subtitle?.substringBefore(" ·") ?: "BuildLedger").replace(Regex("[^A-Za-z0-9]+"), "_") + "_Report." + format.extension
}

/** 242 — PDF report preview: renders the real report; saves it via SAF in any format, opens or shares it. */
@Composable
fun PdfReportPreview(nav: NavController, vm: ReportViewModel = hiltViewModel()) {
    val bmp by vm.preview.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { vm.messages.collect { snack.showSnackbar(it) } }
    var formats by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    var pending by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(ExportFormat.PDF) }
    // One launcher per MIME type is needed by CreateDocument; the chosen format is remembered while the picker is open.
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri -> uri?.let { vm.saveTo(it, pending, context.contentResolver) } }
    BlScreen("PDF preview", subtitle = vm.fileName(ExportFormat.PDF), onBack = { nav.popBackStack() }, snackbar = snack,
        actions = { BlIconButton("share", "Share PDF") { vm.export(ExportFormat.PDF) { shareFile(context, it, ExportFormat.PDF.mime) } } },
        bottomBar = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
                BlButton("Other formats", Modifier.weight(1f), style = BlButtonStyle.SECONDARY, horizontalPadding = 8.dp) { formats = true }
                BlButton("Save PDF to Device", Modifier.weight(1.4f)) { pending = ExportFormat.PDF; save.launch(vm.fileName(ExportFormat.PDF)) }
            }
        }) {
        val b = bmp; val none by vm.noProject.collectAsStateWithLifecycle()
        if (none) { NoProject(nav); return@BlScreen }
        if (b == null) BlSkeleton(BlOutline.PAPER, atOnce = true, says = "Generating report on this device…")
        else Image(b.asImageBitmap(), contentDescription = "Report preview", contentScale = ContentScale.FillWidth,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(BlRadius.default)))
        BlButton("Open in PDF viewer", Modifier.fillMaxWidth(), style = BlButtonStyle.OUTLINED, icon = "open_in_new") {
            vm.export(ExportFormat.PDF) { if (!viewFile(context, it, ExportFormat.PDF.mime)) shareFile(context, it, ExportFormat.PDF.mime) }
        }
        BlButton("Raw data exports (CSV / JSON)", Modifier.fillMaxWidth(), style = BlButtonStyle.GHOST) { nav.navigate(S243ExportCsvJson) }
    }
    if (formats) FormatsSheet("Save", "Files are created on this phone. Saving lets you choose the folder; sharing hands the file to an app you pick.", onSave = { pending = it; save.launch(vm.fileName(it)) }, onShare = { f -> vm.export(f) { file -> shareFile(context, file, f.mime) } }) { formats = false }
}

/** Every format a report can have, each to save or to share. [save]: what saving is called here, [hint]: where the file goes. */
@Composable
internal fun FormatsSheet(save: String, hint: String, onSave: (ExportFormat) -> Unit, onShare: (ExportFormat) -> Unit, onDismiss: () -> Unit) = com.buildledger.core.designsystem.component.BlBottomSheet("Export report", onDismiss = onDismiss) {
    androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.padding(horizontal = BlSpace.page), verticalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
        ExportFormat.entries.forEach { f ->
            Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                com.buildledger.core.designsystem.component.BlText(f.label, com.buildledger.core.designsystem.BlTheme.type.titleSm, Modifier.weight(1f))
                BlButton(save, style = BlButtonStyle.SECONDARY, height = 40.dp) { onDismiss(); onSave(f) }
                BlButton("Share", style = BlButtonStyle.OUTLINED, height = 40.dp) { onDismiss(); onShare(f) }
            }
        }
        com.buildledger.core.designsystem.component.BlText(hint, com.buildledger.core.designsystem.BlTheme.type.bodySm, color = com.buildledger.core.designsystem.BlTheme.colors.onSurfaceSecondary)
    }
}

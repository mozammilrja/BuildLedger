package com.buildledger.feature.reports

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import androidx.navigation.toRoute
import com.buildledger.core.common.IoDispatcher
import com.buildledger.core.common.TimeSource
import com.buildledger.core.data.files.FileStore
import com.buildledger.core.data.repo.FinanceRepository
import com.buildledger.core.data.repo.ProjectRepository
import com.buildledger.core.data.repo.WorkforceRepository
import com.buildledger.core.database.entity.ProjectEntity
import com.buildledger.core.database.entity.WorkCategoryEntity
import com.buildledger.core.database.entity.WorkerEntity
import com.buildledger.core.database.entity.kind
import com.buildledger.core.designsystem.BlRadius
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.component.BlButton
import com.buildledger.core.designsystem.component.BlButtonStyle
import com.buildledger.core.designsystem.component.BlChip
import com.buildledger.core.designsystem.component.BlDateField
import com.buildledger.core.designsystem.component.BlDropdown
import com.buildledger.core.designsystem.component.BlEmptyState
import com.buildledger.core.designsystem.component.BlFieldLabel
import com.buildledger.core.designsystem.component.BlLoading
import com.buildledger.core.designsystem.component.BlNavRow
import com.buildledger.core.designsystem.component.BlOutline
import com.buildledger.core.designsystem.component.BlScreen
import com.buildledger.core.designsystem.component.BlSkeleton
import com.buildledger.core.designsystem.component.BlSwitchRow
import com.buildledger.core.model.WorkerKind
import com.buildledger.core.navigation.S056DailyAttendanceSheet
import com.buildledger.core.navigation.S300PaymentPdf
import com.buildledger.core.reporting.DateRange
import com.buildledger.core.reporting.ExportFormat
import com.buildledger.core.reporting.Report
import com.buildledger.core.reporting.ReportExporter
import com.buildledger.core.reporting.ReportRepository
import com.buildledger.core.ui.KeptForm
import com.buildledger.core.ui.Storing
import com.buildledger.core.ui.shareFile
import com.buildledger.core.ui.viewFile
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.YearMonth
import javax.inject.Inject

enum class PdfPeriod(val text: Int) { ALL(R.string.pdf_period_all), WEEK(R.string.pdf_period_week), MONTH(R.string.pdf_period_month), LAST_MONTH(R.string.pdf_period_last), OWN(R.string.pdf_period_own) }

/** Somebody by number, or everybody (0); of them only one [kind] of worker, by its key; for one [category] of work or all (0); and for which days. */
data class PdfChoice(val who: Long, val kind: String, val category: Long, val period: PdfPeriod, val from: LocalDate, val to: LocalDate, val everyDay: Boolean) {
    fun range(today: LocalDate): DateRange = when (period) {
        PdfPeriod.ALL -> DateRange.ALL
        PdfPeriod.WEEK -> DateRange(today.minusDays(6), today)
        PdfPeriod.MONTH -> DateRange(today.withDayOfMonth(1), today)
        PdfPeriod.LAST_MONTH -> YearMonth.from(today).minusMonths(1).let { DateRange(it.atDay(1), it.atEndOfMonth()) }
        PdfPeriod.OWN -> DateRange(from, to)
    }
}

/** The project and everybody who worked for it or got money, with the categories of work it was for. */
data class PdfPeople(val project: ProjectEntity?, val workers: List<WorkerEntity>, val figures: Boolean, val categories: List<WorkCategoryEntity> = emptyList(), private val at: Map<Long, Set<Long>> = emptyMap()) {
    /** The kind of work that counts: the one asked for, or all of them (0) if nobody has worked for it or got money for it, as on a page opened from a work that has just begun. */
    fun counts(category: Long): Long = if (categories.any { it.id == category }) category else 0L
    fun on(category: Long): List<WorkerEntity> = counts(category).let { c -> if (c == 0L) workers else workers.filter { c in at[it.id].orEmpty() } }
}

/** What was made last: the same document on the page and in the file. [name]: whom or what it is for. */
class MadePdf(val report: Report, val picture: Bitmap?, val name: String?)

/** What a file was saved as, or why not. */
data class PdfNews(val saved: String? = null, val failed: String? = null)

/** 300: days, payments and what remains, as a document for one worker by name or for all of them, to download or to share. The figures come from the ledger; nothing is stored. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class PaymentPdfViewModel @Inject constructor(handle: SavedStateHandle, projects: ProjectRepository, finance: FinanceRepository, workforce: WorkforceRepository, private val reports: ReportRepository, private val files: FileStore, time: TimeSource, @IoDispatcher private val io: CoroutineDispatcher) : ViewModel() {
    private val asked = handle.toRoute<S300PaymentPdf>().workerId; private val work = handle.toRoute<S300PaymentPdf>().categoryId; private val kept = KeptForm(handle); private val storing = Storing(); val today: LocalDate = time.today()
    private val _choice = MutableStateFlow(PdfChoice(asked, "", work, PdfPeriod.ALL, today.withDayOfMonth(1), today, false).let { c -> kept.entries?.let { e -> PdfChoice(e.id("who") ?: c.who, e.text("kind", c.kind), e.id("category") ?: c.category, e.choice("period", c.period), e.date("from") ?: c.from, e.date("to") ?: c.to, e.yes("everyDay", false)) } ?: c })
    val choice = _choice.asStateFlow()
    init { kept.keep(viewModelScope, _choice) { mapOf("who" to it.who, "kind" to it.kind, "category" to it.category, "period" to it.period.name, "from" to it.from, "to" to it.to, "everyDay" to it.everyDay) } }

    val people: StateFlow<PdfPeople?> = projects.observeActiveProject().flatMapLatest { p ->
        if (p == null) flowOf(PdfPeople(null, emptyList(), false)) else combine(finance.observeFinance(p.id), workforce.observeWorkers(), projects.observeCategories()) { f, all, categories -> val work = f.ledger.accounts.associate { it.id to it.categoryId }
            val at = (f.ledger.attendance.map { it.workerId to work[it.workAccountId] } + FinanceRepository.workerPayments(f).map { it.workerId to work[it.accountId] }).groupBy({ it.first }, { it.second }).mapValues { (_, l) -> l.filterNotNull().toSet() }; val used = at.values.flatten().toSet()
            PdfPeople(p, all.filter { it.id in at || it.id == asked }.sortedBy { it.name.lowercase() }, all.any { it.id in at }, categories.filter { it.id in used }, at) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val made: StateFlow<MadePdf?> = combine(people.filterNotNull(), _choice, ::Pair).transformLatest { (h, c) ->
        emit(null); if (h.project != null && h.figures) emit(withContext(io) { val here = h.on(c.category); val one = here.firstOrNull { it.id == c.who }; val kind = here.map { it.kind }.firstOrNull { it.key == c.kind }; val category = h.categories.firstOrNull { it.id == c.category }
            val r = reports.wages(h.project.id, one?.id ?: 0, c.range(today), c.everyDay, kind, category?.id ?: 0); MadePdf(r, runCatching { ReportExporter.image(r, ReportExporter.PREVIEW_MAX_PIXELS) }.getOrNull(), listOfNotNull(one?.name ?: kind?.label, category?.name).joinToString(" ").ifEmpty { null }) })
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _news = MutableStateFlow<PdfNews?>(null); val news = _news.asStateFlow()
    fun told() { _news.value = null }

    fun edit(f: (PdfChoice) -> PdfChoice) = _choice.update(f)
    /** Whoever was chosen stays chosen if they are there too; else everybody on this kind of work. */
    fun category(id: Long) = edit { c -> val here = people.value?.on(id).orEmpty(); c.copy(category = id, who = c.who.takeIf { w -> here.any { it.id == w } } ?: 0, kind = c.kind.takeIf { k -> here.any { it.kind.key == k } }.orEmpty()) }
    /** One day is never after the other. */
    fun from(d: LocalDate) = edit { it.copy(from = d, to = maxOf(d, it.to)) }
    fun to(d: LocalDate) = edit { it.copy(to = d, from = minOf(d, it.from)) }

    /** "Ganesh_Mistri_payments_27-12-2026.pdf": a name one finds again, in any script. */
    private fun name(m: MadePdf, f: ExportFormat) = "${(m.name ?: "All workers").replace(Regex("[^\\p{L}\\p{M}\\p{N}]+"), "_").trim('_').ifEmpty { "Worker" }.take(60)}_payments_${com.buildledger.core.model.IndianFormat.date(today).replace('/', '-')}.${f.extension}"

    /** Into the phone's Downloads, in one step, and once for each press. */
    fun download(f: ExportFormat) = viewModelScope.launch { storing.once("download $f") { val m = made.value ?: return@launch
        runCatching { files.toDownloads(name(m, f), f.mime) { ReportExporter.write(m.report, f, it) } }.onSuccess { _news.value = PdfNews(saved = it) }.onFailure { _news.value = PdfNews(failed = it.message.orEmpty()) } } }

    /** For the app the user chooses next. The copy is only in this app's own temporary folder. */
    fun file(f: ExportFormat, then: (File) -> Unit) = viewModelScope.launch { val m = made.value ?: return@launch
        runCatching { withContext(io) { File(files.cacheDir(), name(m, f)).also { o -> o.outputStream().use { ReportExporter.write(m.report, f, it) } } } }.onSuccess(then).onFailure { _news.value = PdfNews(failed = it.message.orEmpty()) } }
}

/** 300 — Payment PDF: choose a name or all workers and the days, look at it, download it or send it. */
@Composable
fun PaymentPdfScreen(nav: NavController, vm: PaymentPdfViewModel = hiltViewModel()) {
    val people by vm.people.collectAsStateWithLifecycle(); val c by vm.choice.collectAsStateWithLifecycle(); val made by vm.made.collectAsStateWithLifecycle(); val news by vm.news.collectAsStateWithLifecycle()
    val context = LocalContext.current; val texts = LocalResources.current; val snack = remember { SnackbarHostState() }; var formats by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(news) { news?.let { n -> snack.showSnackbar(if (n.saved != null) texts.getString(R.string.pdf_saved, n.saved) else texts.getString(R.string.pdf_failed, n.failed.orEmpty())); vm.told() } }
    val s = people; val ready = made != null
    BlScreen(stringResource(R.string.pdf_title), subtitle = s?.project?.name, onBack = { nav.popBackStack() }, snackbar = snack, loading = s == null, bottomBar = if (s?.figures != true) null else ({
        BlButton(stringResource(R.string.pdf_download), Modifier.weight(1f), style = BlButtonStyle.SECONDARY, icon = "download", horizontalPadding = BlSpace.sm, enabled = ready) { vm.download(ExportFormat.PDF) }
        BlButton(stringResource(R.string.pdf_share), Modifier.weight(1f), icon = "share", horizontalPadding = BlSpace.sm, enabled = ready) { vm.file(ExportFormat.PDF) { shareFile(context, it, ExportFormat.PDF.mime) } }
    })) {
        if (s == null) return@BlScreen
        if (!s.figures) { BlEmptyState("payments", stringResource(R.string.pdf_none), stringResource(R.string.pdf_none_body), primaryAction = stringResource(R.string.pdf_none_button), onPrimary = { nav.navigate(S056DailyAttendanceSheet()) }); return@BlScreen }
        val every = stringResource(R.string.pdf_every_work); val here = s.on(c.category); val kinds = here.groupBy { it.kind }.toSortedMap(WorkerKind.ORDER)
        if (s.categories.size > 1) BlDropdown(listOf(0L) + s.categories.map { it.id }, s.counts(c.category), { id -> s.categories.firstOrNull { it.id == id }?.name ?: every }, vm::category, fieldLabel = stringResource(R.string.pdf_work))
        // Everybody, all of one kind ("Plumber"), or one by name.
        val everybody = stringResource(R.string.pdf_all, here.size); val names = here.associate { "${it.id}" to stringResource(R.string.pdf_one, it.name, it.kind.label) } + kinds.entries.associate { (k, l) -> k.key to stringResource(R.string.pdf_kind, k.label, l.size) }
        BlDropdown(listOf("") + kinds.keys.map { it.key }.takeIf { it.size > 1 }.orEmpty() + here.map { "${it.id}" }, (if (here.any { it.id == c.who }) "${c.who}" else c.kind.takeIf { k -> kinds.keys.any { it.key == k } }).orEmpty(), { names[it] ?: everybody }, { w -> vm.edit { it.copy(who = w.toLongOrNull() ?: 0, kind = if (w.toLongOrNull() == null) w else "") } }, fieldLabel = stringResource(R.string.pdf_who))
        Column(verticalArrangement = Arrangement.spacedBy(BlSpace.xs)) { BlFieldLabel(stringResource(R.string.pdf_period))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(BlSpace.xs), verticalArrangement = Arrangement.spacedBy(BlSpace.xs)) { PdfPeriod.entries.forEach { p -> BlChip(stringResource(p.text), c.period == p) { vm.edit { it.copy(period = p) } } } } }
        if (c.period == PdfPeriod.OWN) Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
            BlDateField(c.from, vm::from, Modifier.weight(1f), label = stringResource(R.string.pdf_from), maxDate = vm.today); BlDateField(c.to, vm::to, Modifier.weight(1f), label = stringResource(R.string.pdf_to), maxDate = vm.today) }
        if (here.none { it.id == c.who }) BlSwitchRow(stringResource(R.string.pdf_days), c.everyDay, { on -> vm.edit { it.copy(everyDay = on) } }, subtitle = stringResource(R.string.pdf_days_hint))
        val m = made; if (m == null) { BlSkeleton(BlOutline.PAPER, atOnce = true, says = stringResource(R.string.pdf_making)); return@BlScreen }
        ReportSections(m.report.sections.take(1))
        m.picture?.let { Image(it.asImageBitmap(), stringResource(R.string.pdf_preview), Modifier.fillMaxWidth().clip(RoundedCornerShape(BlRadius.default)), contentScale = ContentScale.FillWidth) }
        BlButton(stringResource(R.string.pdf_open), Modifier.fillMaxWidth(), style = BlButtonStyle.OUTLINED, icon = "open_in_new") { vm.file(ExportFormat.PDF) { if (!viewFile(context, it, ExportFormat.PDF.mime)) shareFile(context, it, ExportFormat.PDF.mime) } }
        BlNavRow(stringResource(R.string.pdf_formats), icon = "image", subtitle = stringResource(R.string.pdf_formats_hint)) { formats = true }
    }
    if (formats) FormatsSheet(stringResource(R.string.pdf_download), stringResource(R.string.pdf_where), onSave = { vm.download(it) }, onShare = { f -> vm.file(f) { shareFile(context, it, f.mime) } }) { formats = false }
}

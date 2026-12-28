package com.buildledger.feature.settings

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.buildledger.core.common.Outcome
import com.buildledger.core.common.TimeSource
import com.buildledger.core.data.files.FileStore
import com.buildledger.core.data.prefs.AppPreferences
import com.buildledger.core.data.prefs.UserPreferencesRepository
import com.buildledger.core.data.reminders.DailyAlerts
import com.buildledger.core.data.repo.LocalDataReset
import com.buildledger.core.data.repo.ProjectRepository
import com.buildledger.core.data.repo.Recorder
import com.buildledger.core.data.repo.ReminderRepository
import com.buildledger.core.data.repo.SearchRepository
import com.buildledger.core.data.repo.SearchResult
import com.buildledger.core.data.repo.VaultRepository
import com.buildledger.core.database.entity.ReminderEntity
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BlMessages
import com.buildledger.core.designsystem.component.BadgeTone
import com.buildledger.core.designsystem.component.BlAlertBanner
import com.buildledger.core.designsystem.component.BlBadge
import com.buildledger.core.designsystem.component.BlBottomSheet
import com.buildledger.core.designsystem.component.BlButton
import com.buildledger.core.designsystem.component.BlButtonStyle
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlChip
import com.buildledger.core.designsystem.component.BlDateField
import com.buildledger.core.designsystem.component.BlDropdown
import com.buildledger.core.designsystem.component.BlEmptyState
import com.buildledger.core.designsystem.component.BlFieldLabel
import com.buildledger.core.designsystem.component.BlIcon
import com.buildledger.core.designsystem.component.BlIconButton
import com.buildledger.core.designsystem.component.BlKeyValue
import com.buildledger.core.designsystem.component.BlListCard
import com.buildledger.core.designsystem.component.BlListScreen
import com.buildledger.core.designsystem.component.BlNavRow
import com.buildledger.core.designsystem.component.BlOverline
import com.buildledger.core.designsystem.component.BlScreen
import com.buildledger.core.designsystem.component.BlSearchField
import com.buildledger.core.designsystem.component.BlSegmented
import com.buildledger.core.designsystem.component.BlSwitchRow
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.designsystem.component.BlTextField
import com.buildledger.core.designsystem.component.FieldStyle
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.ReminderRepeat
import com.buildledger.core.model.ThemePreference
import com.buildledger.core.model.AttachmentKind
import com.buildledger.core.navigation.S014ProjectOverview
import com.buildledger.core.navigation.S031WorkOverview
import com.buildledger.core.navigation.S044WorkerProfile
import com.buildledger.core.navigation.S050ContractorProfile
import com.buildledger.core.navigation.S075PaymentDetail
import com.buildledger.core.navigation.S094ExpenseDetail
import com.buildledger.core.navigation.S108MeasurementDetail
import com.buildledger.core.navigation.S176MaterialsInventoryHub
import com.buildledger.core.navigation.S178MaterialDetail
import com.buildledger.core.navigation.S184SupplierDetail
import com.buildledger.core.navigation.S299Purchase
import com.buildledger.core.navigation.S196ProgressSiteDiaryHub
import com.buildledger.core.navigation.S200SiteDiaryDetail
import com.buildledger.core.navigation.S204ReportSnagIssue
import com.buildledger.core.navigation.S206PhotosDocumentsVault
import com.buildledger.core.navigation.S208PhotoDetailViewer
import com.buildledger.core.navigation.S212BillDocumentDetail
import com.buildledger.core.navigation.S215OfflineDrawingViewer
import com.buildledger.core.navigation.S221SmartImportOfflineOcr
import com.buildledger.core.navigation.S231ReportsAnalyticsHub
import com.buildledger.core.navigation.S247GlobalOfflineSearch
import com.buildledger.core.navigation.S248SearchResults
import com.buildledger.core.navigation.S249RemindersAlerts
import com.buildledger.core.navigation.S250AddSiteReminder
import com.buildledger.core.navigation.S251NotificationPreferences
import com.buildledger.core.navigation.S252AppSettings
import com.buildledger.core.navigation.S253ThemeAppearance
import com.buildledger.core.navigation.S254LocalBackupRestore
import com.buildledger.core.navigation.S255AppLockBiometrics
import com.buildledger.core.navigation.S256CurrencyNumberFormat
import com.buildledger.core.navigation.S257OnDeviceStorage
import com.buildledger.core.navigation.S258AboutBuildledger
import com.buildledger.core.navigation.S259ResetLocalDataDialog
import com.buildledger.core.security.PinHasher
import com.buildledger.core.ui.Storing
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val prefs: UserPreferencesRepository,
    private val reminders: ReminderRepository,
    private val search: SearchRepository,
    private val vault: VaultRepository,
    private val files: FileStore,
    private val reset: LocalDataReset,
    private val time: TimeSource,
    account: java.util.Optional<com.buildledger.core.backup.CloudAccount>,
) : ViewModel() {
    /** Only the Google edition has this. */
    val hasCloud = account.isPresent
    private val storing = Storing()
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val today: LocalDate get() = time.today()
    val preferences = prefs.preferences.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppPreferences())
    val reminderList = reminders.observeReminders().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null as List<ReminderEntity>?)
    val attachmentBytes = vault.observeBytes().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0L)

    suspend fun find(q: String): List<SearchResult> = search.search(q)

    /**
     * Opens a search hit (248). Diary, snag and other project-scoped screens show the active project's records, so the
     * hit's project becomes active first. Attachments open the viewer that matches their kind.
     */
    fun open(r: SearchResult, navigate: (Any) -> Unit) = viewModelScope.launch {
        val route = if (r.type == Recorder.ATTACHMENT) {
            val a = vault.observeAttachment(r.id).first() ?: run { messages.tryEmit("This file is no longer in the vault"); return@launch }
            attachmentRoute(a.kind, a.id)
        } else searchRoute(r) ?: return@launch
        val project = r.projectId
        if (project != null && project > 0 && project != prefs.current().activeProjectId) prefs.setActiveProject(project)
        navigate(route)
    }

    fun setTheme(t: ThemePreference) = viewModelScope.launch { prefs.setTheme(t) }
    fun setDotMatrix(v: Boolean) = viewModelScope.launch { prefs.setDotMatrix(v) }

    fun setNotifyPrivately(v: Boolean) = viewModelScope.launch { prefs.setNotifyPrivately(v) }
    fun setNotifications(reminders: Boolean? = null, siteCheck: Boolean? = null, attendance: Boolean? = null, hour: Int? = null) = viewModelScope.launch {
        prefs.setNotifications(reminders = reminders, lowStock = siteCheck, attendance = attendance, hour = hour)
        val p = prefs.current()
        DailyAlerts.update(context, p.notifyDailyAttendance, p.dailyAttendanceHour, p.notifyLowStock)
        if (reminders != null) this@SettingsViewModel.reminders.rescheduleAll()
    }

    fun saveReminder(r: ReminderEntity, done: () -> Unit) = viewModelScope.launch { storing.once("saveReminder") {
        when (val o = reminders.save(r)) { is Outcome.Success -> done(); is Outcome.Invalid -> messages.tryEmit(o.errors.values.first()); is Outcome.Failure -> messages.tryEmit(o.message) }
    } }
    fun setDone(r: ReminderEntity, done: Boolean) = viewModelScope.launch { reminders.setDone(r, done) }
    fun deleteReminder(r: ReminderEntity, then: () -> Unit) = viewModelScope.launch { reminders.delete(r); then() }
    suspend fun reminder(id: Long) = reminders.reminder(id)

    /** 255: turning the lock on needs a new PIN of as many digits as chosen (stored only as a salted hash); changing it and turning the lock off need the current one. */
    fun enableLock(pin: String, confirm: String, digits: Int, done: () -> Unit) = viewModelScope.launch { storing.once("pin") { if (newPin(pin, confirm, digits)) { messages.tryEmit("App lock is on"); done() } } }
    fun changePin(current: String, pin: String, confirm: String, digits: Int, done: () -> Unit) = viewModelScope.launch { storing.once("pin") {
        if (!isPin(current)) messages.tryEmit(context.getString(R.string.pin_wrong)) else if (newPin(pin, confirm, digits)) { messages.tryEmit(context.getString(R.string.pin_changed)); done() }
    } }
    fun disableLock(pin: String, done: () -> Unit) = viewModelScope.launch { if (isPin(pin)) { prefs.setAppLock(false, ""); messages.tryEmit("App lock is off"); done() } else messages.tryEmit("Wrong PIN") }

    private suspend fun newPin(pin: String, confirm: String, digits: Int): Boolean {
        if (pin.length != digits || !PinHasher.isValidPin(pin)) { messages.tryEmit(context.getString(R.string.pin_use, digits)); return false }
        if (pin != confirm) { messages.tryEmit("The two PINs don't match"); return false }
        // Working it out takes long on purpose, so never on the thread that draws.
        val hash = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { PinHasher.hash(pin) }
        prefs.setAppLock(true, hash, digits); prefs.resetPinFailures(); return true
    }
    private suspend fun isPin(pin: String): Boolean { val stored = prefs.current().pinHash; return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { PinHasher.verify(pin, stored) } }
    fun setBiometric(v: Boolean) = viewModelScope.launch { prefs.setBiometric(v) }
    fun setLockAfter(s: Int) = viewModelScope.launch { prefs.setLockAfter(s) }

    fun databaseBytes() = reset.databaseBytes()
    suspend fun cacheBytes() = files.cacheBytes()
    suspend fun thumbnailBytes() = files.thumbnailBytes()
    fun clearCache(then: () -> Unit) = viewModelScope.launch { files.clearCache(); files.clearThumbnails(); messages.tryEmit("Cache cleared"); then() }
    fun resetAll(then: () -> Unit) = viewModelScope.launch { reset.resetAll(); then() }
}

@Composable
private fun Messages(vm: SettingsViewModel, snack: SnackbarHostState) { BlMessages(vm.messages, snack) }

internal fun mb(bytes: Long): String = IndianFormat.quantity(java.math.BigDecimal(bytes).divide(java.math.BigDecimal(1_048_576), 1, java.math.RoundingMode.HALF_UP)) + " MB"

// ---------------------------------------------------------------------------------------------------------------------
// 246 — More hub

@Composable
fun MoreHubScreen(nav: NavController, vm: SettingsViewModel = hiltViewModel()) {
    val reminders by vm.reminderList.collectAsStateWithLifecycle()
    val active = reminders.orEmpty().count { !it.isDone }
    BlScreen("More", subtitle = "BuildLedger • Offline", actions = { BlIconButton("search", "Search") { nav.navigate(S247GlobalOfflineSearch) } }) {
        listOf(
            listOf(Triple("inventory_2", "Materials & Stock", S176MaterialsInventoryHub), Triple("event_note", "Progress & Diary", S196ProgressSiteDiaryHub)),
            listOf(Triple("photo_library", "Photos & Vault", S206PhotosDocumentsVault), Triple("document_scanner", "Smart Import OCR", S221SmartImportOfflineOcr)),
        ).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
                row.forEach { (icon, label, route) ->
                    BlCard(Modifier.weight(1f), onClick = { nav.navigate(route) }, padding = PaddingValues(BlSpace.md)) { BlIcon(icon, size = 24.dp); BlText(label, BlTheme.type.titleSm) }
                }
            }
        }
        BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = BlSpace.md, vertical = 0.dp), verticalSpacing = 0.dp) {
            BlNavRow(androidx.compose.ui.res.stringResource(R.string.more_plan)) { nav.navigate(com.buildledger.core.navigation.S272PlanHub) }
            BlNavRow("Reports & PDF Analytics") { nav.navigate(S231ReportsAnalyticsHub) }
            BlNavRow("Reminders & Alerts ($active)") { nav.navigate(S249RemindersAlerts) }
            BlNavRow("App Settings & Local Backup") { nav.navigate(S252AppSettings) }
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// 247 — Search, 248 — results, 260 — no results

const val SEARCH_QUERY = "search.query"

/** Where a search hit opens; null when the record has no screen of its own. */
fun searchRoute(r: SearchResult): Any? = when (r.type) {
    Recorder.PROJECT -> S014ProjectOverview(r.id)
    Recorder.ACCOUNT -> S031WorkOverview(r.id)
    Recorder.WORKER -> S044WorkerProfile(r.id)
    Recorder.CONTRACTOR -> S050ContractorProfile(r.id)
    Recorder.PAYMENT -> S075PaymentDetail(r.id)
    Recorder.EXPENSE -> S094ExpenseDetail(r.id)
    Recorder.MATERIAL -> S178MaterialDetail(r.id)
    Recorder.SUPPLIER -> S184SupplierDetail(r.id)
    Recorder.PURCHASE -> S299Purchase(r.id)
    Recorder.MEASUREMENT -> S108MeasurementDetail(r.id)
    Recorder.DIARY -> S200SiteDiaryDetail(r.id)
    Recorder.ISSUE -> S204ReportSnagIssue(r.id)
    Recorder.ATTACHMENT -> S208PhotoDetailViewer(r.id)
    Recorder.REMINDER -> S250AddSiteReminder(r.id)
    else -> null
}

/** Attachment viewers by kind: photos 208, drawings 215, bills and other documents 212. */
fun attachmentRoute(kind: AttachmentKind, id: Long): Any = when (kind) {
    AttachmentKind.PHOTO -> S208PhotoDetailViewer(id)
    AttachmentKind.DRAWING -> S215OfflineDrawingViewer(id)
    else -> S212BillDocumentDetail(id)
}

private fun typeLabel(t: String) = when (t) {
    Recorder.ACCOUNT -> "Work account"; Recorder.ATTACHMENT -> "Photo / document"; Recorder.DIARY -> "Site diary"; Recorder.ISSUE -> "Snag"
    else -> t.replace('_', ' ').replaceFirstChar { it.uppercase() }
}

@Composable
fun SearchScreen(nav: NavController) {
    var q by rememberSaveable { mutableStateOf("") }
    fun go(text: String) { if (text.isNotBlank()) { nav.currentBackStackEntry?.savedStateHandle?.set(SEARCH_QUERY, text.trim()); nav.navigate(S248SearchResults) } }
    BlScreen("Search project", subtitle = "Instant on-device index", onBack = { nav.popBackStack() }) {
        BlSearchField(q, { q = it }, placeholder = "Search workers, bills, measurements...", onSearch = { go(q) })
        BlButton("Search", Modifier.fillMaxWidth(), enabled = q.isNotBlank()) { go(q) }
        BlOverline("Try")
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(BlSpace.xs), verticalArrangement = Arrangement.spacedBy(BlSpace.xs)) {
            listOf("Plaster", "Account A", "Cement").forEach { s -> BlChip(s, false) { q = s; go(s) } }
        }
        BlText("Searches every project on this phone: workers, accounts, payments, bills, materials, diary, photos. Nothing is sent anywhere.", BlTheme.type.bodySm, color = BlTheme.colors.onSurfaceMuted)
    }
}

@Composable
fun SearchResultsScreen(nav: NavController, vm: SettingsViewModel = hiltViewModel()) {
    val q = nav.previousBackStackEntry?.savedStateHandle?.get<String>(SEARCH_QUERY).orEmpty()
    val results by produceState<List<SearchResult>?>(null, q) { value = if (q.isBlank()) emptyList() else vm.find(q) }
    val list = results
    val snack = remember { SnackbarHostState() }; Messages(vm, snack)
    if (list != null && list.isEmpty()) { SearchNoResultsScreen(nav, q); return }
    BlListScreen("Results: \"$q\"", subtitle = list?.let { "${it.size} match${if (it.size == 1) "" else "es"} found" } ?: "Searching…", onBack = { nav.popBackStack() }, snackbar = snack) {
        items(list.orEmpty(), key = { "${it.type}:${it.id}" }) { r ->
            val route = searchRoute(r)
            BlListCard(r.title, subtitle = listOf(typeLabel(r.type), r.subtitle).filter { it.isNotBlank() }.joinToString(" • "),
                onClick = route?.let { { vm.open(r) { dest -> nav.navigate(dest) } } })
        }
    }
}

@Composable
fun SearchNoResultsScreen(nav: NavController, query: String = "") = BlScreen("Search project", subtitle = if (query.isBlank()) "No matches" else "No matches for \"$query\"", onBack = { nav.popBackStack() }) {
    BlEmptyState("search_off", "No matching records", "Try searching for a worker name, account code, or bill number.",
        primaryAction = "New search", onPrimary = { nav.navigate(S247GlobalOfflineSearch) { popUpTo<S247GlobalOfflineSearch> { inclusive = true } } })
}

// ---------------------------------------------------------------------------------------------------------------------
// 249 — Reminders, 250 — add / edit

@Composable
fun RemindersScreen(nav: NavController, vm: SettingsViewModel = hiltViewModel()) {
    val read by vm.reminderList.collectAsStateWithLifecycle(); val list = read.orEmpty()
    val c = BlTheme.colors
    val active = list.filter { !it.isDone }
    BlListScreen("Reminders & alerts", loading = read == null, subtitle = "${active.size} active", onBack = { nav.popBackStack() },
        actions = { BlIconButton("add", "New reminder", primary = true) { nav.navigate(S250AddSiteReminder()) } }) {
        if (list.isEmpty()) item { BlEmptyState("notifications", "No reminders", "Set offline reminders for curing, payments and deliveries.", primaryAction = "New reminder", onPrimary = { nav.navigate(S250AddSiteReminder()) }) }
        items(list, key = { it.id }) { r ->
            // Repeating reminders show their next occurrence (a monthly one keeps its original day as the stored anchor).
            val shown = if (r.repeat != ReminderRepeat.NONE && !r.isDone)
                com.buildledger.core.data.reminders.ReminderScheduler.nextTrigger(r, System.currentTimeMillis()) ?: r.dueAt else r.dueAt
            val at = Instant.ofEpochMilli(shown).atZone(ZoneId.systemDefault())
            val day = when (at.toLocalDate()) { vm.today -> "Today"; vm.today.plusDays(1) -> "Tomorrow"; else -> IndianFormat.date(at.toLocalDate()) }
            BlCard(Modifier.fillMaxWidth(), onClick = { nav.navigate(S250AddSiteReminder(r.id)) }, padding = PaddingValues(BlSpace.md)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        BlText(r.title, BlTheme.type.titleMd, color = if (r.isDone) c.onSurfaceMuted else c.onSurface)
                        BlText(listOfNotNull("$day ${at.toLocalTime().format(java.time.format.DateTimeFormatter.ofPattern("hh:mm a", java.util.Locale.ENGLISH))}",
                            if (r.notify) "Local Alarm" else "No alert", r.repeat.takeIf { it != ReminderRepeat.NONE }?.label, r.notes.ifBlank { null }).joinToString(" • "),
                            BlTheme.type.monoSm, color = c.onSurfaceSecondary)
                    }
                    BlIconButton(if (r.isDone) "undo" else "check_circle", if (r.isDone) "Mark not done" else "Mark done") { vm.setDone(r, !r.isDone) }
                }
            }
        }
        item { BlText("Alerts use Android alarms on this phone and are restored after a restart.", BlTheme.type.bodySm, color = c.onSurfaceMuted) }
    }
}

@Composable
fun AddReminderScreen(nav: NavController, reminderId: Long, vm: SettingsViewModel = hiltViewModel()) {
    val snack = remember { SnackbarHostState() }; Messages(vm, snack)
    var existing by remember { mutableStateOf<ReminderEntity?>(null) }
    var title by rememberSaveable { mutableStateOf("") }
    var notes by rememberSaveable { mutableStateOf("") }
    var date by rememberSaveable { mutableStateOf(vm.today) }
    var time by rememberSaveable { mutableStateOf("09:00") }
    var repeat by rememberSaveable { mutableStateOf(ReminderRepeat.NONE) }
    var notify by rememberSaveable { mutableStateOf(true) }
    var confirmDelete by remember { mutableStateOf(false) }
    var loaded by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(reminderId) {
        if (reminderId > 0) vm.reminder(reminderId)?.let { r ->
            existing = r; if (loaded) return@let; loaded = true   // what was changed on this screen meanwhile stays
            title = r.title; notes = r.notes; repeat = r.repeat; notify = r.notify
            val at = Instant.ofEpochMilli(r.dueAt).atZone(ZoneId.systemDefault()); date = at.toLocalDate(); time = "%02d:%02d".format(java.util.Locale.ROOT, at.hour, at.minute)
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> if (!granted) vm.messages.tryEmit("Notifications are off for BuildLedger; the reminder is saved but won't alert.") }
    BlScreen(if (existing == null) "New reminder" else "Edit reminder", subtitle = "Offline Android notification", onBack = { nav.popBackStack() }, snackbar = snack, bottomBar = {
        if (existing != null) BlButton("Delete", Modifier.weight(1f), style = BlButtonStyle.OUTLINED) { confirmDelete = true }
        BlButton("Schedule Offline Reminder", Modifier.weight(2f)) {
            val t = runCatching { LocalTime.parse(time.trim().padStart(5, '0')) }.getOrNull()
            if (t == null) { vm.messages.tryEmit("Enter the time as HH:MM (24-hour)"); return@BlButton }
            if (notify && Build.VERSION.SDK_INT >= 33) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
            val at = date.atTime(t).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            vm.saveReminder((existing ?: ReminderEntity(title = "", dueAt = 0, createdAt = 0)).copy(title = title.trim(), notes = notes.trim(), dueAt = at, repeat = repeat, notify = notify, isDone = false)) { nav.popBackStack() }
        }
    }) {
        BlTextField(title, { title = it }, label = "Reminder Title", required = true, placeholder = "e.g. Order 50 bags cement")
        Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
            BlDateField(date, { date = it }, Modifier.weight(1.4f), label = "Date")
            BlTextField(time, { time = it }, Modifier.weight(1f), label = "Time (24h)", style = FieldStyle.MONO, placeholder = "09:00")
        }
        BlDropdown(ReminderRepeat.entries, repeat, { it.label }, { repeat = it }, fieldLabel = "Repeat")
        BlTextField(notes, { notes = it }, label = "Notes", placeholder = "Optional")
        BlSwitchRow("Alert with a notification", notify, { notify = it }, subtitle = "Uses an Android alarm; works offline")
    }
    if (confirmDelete && existing != null) com.buildledger.core.designsystem.component.BlConfirmDialog("Delete this reminder?", "\"${existing!!.title}\" and its alarm are removed.", "Delete",
        onConfirm = { confirmDelete = false; vm.deleteReminder(existing!!) { nav.popBackStack() } }, onDismiss = { confirmDelete = false })
}

// ---------------------------------------------------------------------------------------------------------------------
// 251 — Notifications

@Composable
fun NotificationPrefsScreen(nav: NavController, vm: SettingsViewModel = hiltViewModel()) {
    val p by vm.preferences.collectAsStateWithLifecycle()
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    fun ask() { if (Build.VERSION.SDK_INT >= 33) permission.launch(Manifest.permission.POST_NOTIFICATIONS) }
    BlScreen("Notifications", subtitle = "On-device alerts", onBack = { nav.popBackStack() }) {
        BlCard(Modifier.fillMaxWidth(), verticalSpacing = 0.dp) {
            BlSwitchRow("Daily Attendance Reminder (${"%d %s".format(java.util.Locale.ROOT, if (p.dailyAttendanceHour % 12 == 0) 12 else p.dailyAttendanceHour % 12, if (p.dailyAttendanceHour < 12) "AM" else "PM")})",
                p.notifyDailyAttendance, { on -> if (on) ask(); vm.setNotifications(attendance = on) }, subtitle = "Only when today's attendance isn't marked yet")
            if (p.notifyDailyAttendance) BlDropdown((16..22).toList(), p.dailyAttendanceHour, { h -> "%d PM".format(java.util.Locale.ROOT, h - 12) }, { vm.setNotifications(hour = it) }, fieldLabel = "Time")
            BlSwitchRow("Curing & Low-Stock Alerts", p.notifyLowStock, { on -> if (on) ask(); vm.setNotifications(siteCheck = on) }, subtitle = "7 AM check: curing due today, materials below their alert level")
            BlSwitchRow("Reminder alarms", p.notifyReminders, { vm.setNotifications(reminders = it) }, subtitle = "Alerts for reminders you schedule")
            BlSwitchRow(androidx.compose.ui.res.stringResource(R.string.notify_private), p.notifyPrivately, { vm.setNotifyPrivately(it) }, subtitle = androidx.compose.ui.res.stringResource(R.string.notify_private_hint))
        }
        BlNavRow("Manage reminders", icon = "notifications") { nav.navigate(S249RemindersAlerts) }
        BlText("Everything is checked on this phone with WorkManager and Android alarms. No push service is used.", BlTheme.type.bodySm, color = BlTheme.colors.onSurfaceMuted)
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// 252 — Settings, 253 — theme, 256 — numbering, 257 — storage, 258 — about

@Composable
fun AppSettingsScreen(nav: NavController, vm: SettingsViewModel = hiltViewModel()) {
    val p by vm.preferences.collectAsStateWithLifecycle()
    val bytes by vm.attachmentBytes.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val version = remember { runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "1.0.0" }
    BlScreen("Settings", subtitle = "BuildLedger v$version", onBack = { nav.popBackStack() }) {
        BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = BlSpace.md, vertical = 0.dp), verticalSpacing = 0.dp) {
            BlNavRow("Theme & Dot-Matrix Display", value = when (p.theme) { ThemePreference.DARK -> "AMOLED Dark"; ThemePreference.LIGHT -> "Daylight Paper"; ThemePreference.SYSTEM -> "System" }) { nav.navigate(S253ThemeAppearance) }
            BlNavRow(androidx.compose.ui.res.stringResource(R.string.ease_title), value = androidx.compose.ui.res.stringResource(if (p.simpleMode) R.string.ease_simple else R.string.ease_advanced)) { nav.navigate(com.buildledger.core.navigation.S268EaseOfUse) }
            BlNavRow("Local Backup & Restore") { nav.navigate(S254LocalBackupRestore) }
            BlNavRow("App Lock (Biometric / PIN)", value = if (p.appLockEnabled) "On" else "Off") { nav.navigate(S255AppLockBiometrics) }
            BlNavRow("Currency & Number Format", value = "₹ INR") { nav.navigate(S256CurrencyNumberFormat) }
            BlNavRow("Offline Reminders") { nav.navigate(S249RemindersAlerts) }
            BlNavRow("Notifications") { nav.navigate(S251NotificationPreferences) }
            BlNavRow("On-Device Storage (${mb(bytes + vm.databaseBytes())})") { nav.navigate(S257OnDeviceStorage) }
            BlNavRow("About BuildLedger") { nav.navigate(S258AboutBuildledger) }
            BlNavRow("Reset Local Data", icon = "delete_forever", danger = true) { nav.navigate(S259ResetLocalDataDialog) }
        }
    }
}

@Composable
fun ThemeScreen(nav: NavController, vm: SettingsViewModel = hiltViewModel()) {
    val p by vm.preferences.collectAsStateWithLifecycle()
    val c = BlTheme.colors
    BlScreen("Theme & appearance", subtitle = "Display", onBack = { nav.popBackStack() }) {
        listOf(Triple(ThemePreference.DARK, "AMOLED Dark (#0B0B0B)", "Default battery-saving dark mode"), Triple(ThemePreference.LIGHT, "Daylight Paper (#F5F5F3)", "High-contrast outdoor site view"),
            Triple(ThemePreference.SYSTEM, "Follow phone setting", "Switches with Android's dark theme")).forEach { (t, title, sub) ->
            BlCard(Modifier.fillMaxWidth(), onClick = { vm.setTheme(t) }, selected = p.theme == t, borderColor = if (p.theme == t) c.primary else c.border) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { BlText(title, BlTheme.type.titleMd); BlText(sub, BlTheme.type.bodySm, color = c.onSurfaceSecondary) }
                    if (p.theme == t) BlIcon("check_circle", size = 22.dp, tint = c.primary, filled = true)
                }
            }
        }
        BlSwitchRow("Dot-matrix numbers", p.dotMatrixNumbers, { vm.setDotMatrix(it) }, subtitle = "Large totals in the DotGothic display font")
    }
}

/**
 * 256 — As designed: the three formats BuildLedger uses, shown as fixed values. They are mandated (AGENTS.md) so totals,
 * PDFs and exports read the same everywhere; there are deliberately no options. Paise are always shown when present.
 */
@Composable
fun NumberFormatScreen(nav: NavController) = BlScreen("Numbering & currency", subtitle = "Indian Standard", onBack = { nav.popBackStack() }) {
    listOf("Currency Symbol" to "₹ (INR)", "Grouping" to "2,81,835 (Lakhs)", "Date Format" to "DD/MM/YYYY").forEach { (k, v) ->
        BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = BlSpace.md, vertical = BlSpace.md)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BlText(k, BlTheme.type.bodyLg, Modifier.weight(1f).padding(end = BlSpace.sm))
                BlText(v, BlTheme.type.monoMd)
            }
        }
    }
    BlText("Amounts are stored as exact paise and shown with paise whenever they have any (₹8,650.50).", BlTheme.type.bodySm, color = BlTheme.colors.onSurfaceMuted)
}

@Composable
fun StorageScreen(nav: NavController, vm: SettingsViewModel = hiltViewModel()) {
    val attachments by vm.attachmentBytes.collectAsStateWithLifecycle()
    var refresh by remember { mutableLongStateOf(0L) }
    val db = remember(refresh) { vm.databaseBytes() }
    val cache by produceState(0L, refresh) { value = vm.cacheBytes() + vm.thumbnailBytes() }
    BlScreen("On-device storage", subtitle = "${mb(db + attachments + cache)} total", onBack = { nav.popBackStack() }) {
        BlCard(Modifier.fillMaxWidth(), verticalSpacing = 2.dp) {
            BlKeyValue("Encrypted SQLite ledger database", mb(db))
            BlKeyValue("Site Photos & Bills", mb(attachments))
            BlKeyValue("Thumbnails & cached exports", mb(cache))
        }
        BlButton("Clear cache", Modifier.fillMaxWidth(), style = BlButtonStyle.SECONDARY, enabled = cache > 0) { vm.clearCache { refresh++ } }
        BlText("Thumbnails are recreated when needed; cached PDFs and CSVs are only temporary copies. Your records and original photos are not affected.",
            BlTheme.type.bodySm, color = BlTheme.colors.onSurfaceSecondary)
    }
}

@Composable
fun AboutScreen(nav: NavController, vm: SettingsViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val version = remember { runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "1.0.0" }
    val licences = remember { runCatching { context.assets.list("licenses")?.sorted() }.getOrNull().orEmpty() }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    BlScreen("About BuildLedger", subtitle = "Every work. Every rupee.", onBack = { nav.popBackStack() }) {
        BlCard(Modifier.fillMaxWidth()) {
            BlText("BuildLedger v$version", BlTheme.type.titleMd)
            BlText(androidx.compose.ui.res.stringResource(if (vm.hasCloud) R.string.about_google else R.string.about_offline),
                BlTheme.type.bodyMd, color = BlTheme.colors.onSurfaceSecondary)
        }
        BlOverline("Open-source licences")
        licences.forEach { f -> BlNavRow(f.removeSuffix(".txt").replace('-', ' ')) { open = f } }
    }
    open?.let { f ->
        val text = remember(f) { runCatching { context.assets.open("licenses/$f").bufferedReader().readText() }.getOrDefault("") }
        com.buildledger.core.designsystem.component.BlBottomSheet(f.removeSuffix(".txt"), onDismiss = { open = null }) {
            BlText(text.take(20_000), BlTheme.type.monoSm, Modifier.padding(horizontal = BlSpace.page))
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// 255 — App lock, 259 — reset

@Composable
fun AppLockScreen(nav: NavController, vm: SettingsViewModel = hiltViewModel()) {
    val p by vm.preferences.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }; Messages(vm, snack)
    // PINs are never kept when Android closes the app, only how long the new one shall be.
    var pin by remember { mutableStateOf("") }; var confirm by remember { mutableStateOf("") }; var current by remember { mutableStateOf("") }; var digits by rememberSaveable { mutableStateOf(4) }; var changing by rememberSaveable { mutableStateOf(false) }
    fun clear() { pin = ""; confirm = ""; current = "" }
    val new = @Composable {
        Column(verticalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
            BlFieldLabel(stringResource(R.string.pin_length)); BlSegmented(PIN_LENGTHS.map { it to stringResource(R.string.pin_digits, it) }, digits, { digits = it; pin = ""; confirm = "" })
        }
        PinField(pin, { pin = it }, digits, "New PIN"); PinField(confirm, { confirm = it }, digits, "Confirm PIN")
    }
    val context = LocalContext.current
    val biometricAvailable = remember { androidx.biometric.BiometricManager.from(context).canAuthenticate(androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG) == androidx.biometric.BiometricManager.BIOMETRIC_SUCCESS }
    BlScreen("App lock", subtitle = "Android Keystore", onBack = { nav.popBackStack() }, snackbar = snack) {
        if (!p.appLockEnabled) {
            BlText(stringResource(R.string.pin_intro), BlTheme.type.bodyMd)
            new()
            BlButton("Turn on App Lock", Modifier.fillMaxWidth()) { vm.enableLock(pin, confirm, digits) { clear() } }
        } else {
            BlCard(Modifier.fillMaxWidth(), verticalSpacing = 0.dp) {
                BlSwitchRow("Require Fingerprint on Launch", p.biometricEnabled && biometricAvailable, { vm.setBiometric(it) },
                    subtitle = if (biometricAvailable) "Falls back to your PIN" else "No fingerprint enrolled on this phone")
                BlSwitchRow(if (p.pinLength > 0) stringResource(R.string.pin_fallback, p.pinLength) else "Offline Fallback PIN", true, {}, subtitle = "Always on while the lock is on")
                BlNavRow(stringResource(R.string.pin_change), subtitle = stringResource(R.string.pin_change_hint)) { clear(); if (p.pinLength in PIN_LENGTHS) digits = p.pinLength; changing = true }
            }
            BlDropdown(listOf(0, 60, 300, 900), p.lockAfterSeconds, { s -> if (s == 0) "Immediately" else "After ${s / 60} min in background" }, { vm.setLockAfter(it) }, fieldLabel = "Lock when leaving the app")
            var off by remember { mutableStateOf("") }
            PinField(off, { off = it }, PIN_LENGTHS.last(), "Current PIN to turn off")
            BlButton("Turn off App Lock", Modifier.fillMaxWidth(), style = BlButtonStyle.OUTLINED) { vm.disableLock(off) { off = ""; clear() } }
        }
    }
    if (changing && p.appLockEnabled) BlBottomSheet(stringResource(R.string.pin_change), { changing = false; clear() }) {
        Column(Modifier.padding(horizontal = BlSpace.page), verticalArrangement = Arrangement.spacedBy(BlSpace.md)) {
            PinField(current, { current = it }, PIN_LENGTHS.last(), stringResource(R.string.pin_current)); new()
            BlButton(stringResource(R.string.pin_save), Modifier.fillMaxWidth()) { vm.changePin(current, pin, confirm, digits) { changing = false; clear() } }
        }
    }
}

/** Four digits as in the design, or more for whoever wants it. PINs of five and seven digits from earlier versions keep working. */
private val PIN_LENGTHS = listOf(4, 6, 8)

@Composable
private fun PinField(value: String, onValue: (String) -> Unit, digits: Int, label: String) = BlTextField(value, { v -> v.filter(Char::isDigit).let { if (it.length <= digits) onValue(it) } }, label = label, style = FieldStyle.MONO,
    keyboardType = KeyboardType.NumberPassword, visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation())

@Composable
fun ResetDataScreen(nav: NavController, vm: SettingsViewModel = hiltViewModel()) {
    var typed by remember { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }
    val context = LocalContext.current
    BlScreen("Reset local data", subtitle = "Danger zone", onBack = { nav.popBackStack() }) {
        BlCard(Modifier.fillMaxWidth()) {
            BlText("Erase all offline data?", BlTheme.type.headlineSm)
            BlText("Every project, payment, attendance record, photo, document and setting on this phone is deleted. Create a local backup first. This cannot be undone.",
                BlTheme.type.bodyMd, color = BlTheme.colors.onSurfaceSecondary)
            BlButton("Create backup first", Modifier.fillMaxWidth(), style = BlButtonStyle.SECONDARY) { nav.navigate(S254LocalBackupRestore) }
            BlTextField(typed, { typed = it }, label = "Type RESET to confirm", style = FieldStyle.MONO)
            Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
                BlButton("Cancel", Modifier.weight(1f), style = BlButtonStyle.SECONDARY) { nav.popBackStack() }
                BlButton(if (working) "Erasing…" else "Reset", Modifier.weight(1f), style = BlButtonStyle.DANGER, enabled = typed.trim() == "RESET" && !working) {
                    working = true
                    vm.resetAll {
                        // Start again from onboarding with a fresh task.
                        context.packageManager.getLaunchIntentForPackage(context.packageName)?.let { i ->
                            context.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
                        }
                        (context as? Activity)?.finishAffinity()
                    }
                }
            }
        }
    }
}

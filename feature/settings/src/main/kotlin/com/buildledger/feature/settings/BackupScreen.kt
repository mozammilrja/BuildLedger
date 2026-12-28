package com.buildledger.feature.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.buildledger.core.backup.BackupManager
import com.buildledger.core.backup.BackupManifest
import com.buildledger.core.backup.RestoreResult
import com.buildledger.core.data.prefs.UserPreferencesRepository
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BlMessages
import com.buildledger.core.designsystem.component.BadgeTone
import com.buildledger.core.designsystem.component.BlAlertBanner
import com.buildledger.core.designsystem.component.BlButton
import com.buildledger.core.designsystem.component.BlButtonStyle
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlConfirmDialog
import com.buildledger.core.designsystem.component.BlEmptyState
import com.buildledger.core.designsystem.component.BlInfoNote
import com.buildledger.core.designsystem.component.BlKeyValue
import com.buildledger.core.designsystem.component.BlLoading
import com.buildledger.core.designsystem.component.BlNavRow
import com.buildledger.core.designsystem.component.BlOverline
import com.buildledger.core.designsystem.component.BlScreen
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.designsystem.component.BlTextField
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.security.BackupCrypto
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class BackupViewModel @Inject constructor(
    @dagger.hilt.android.qualifiers.ApplicationContext private val context: Context,
    private val backup: BackupManager,
    /** Demo loading is a verification feature: bound in debug/verify builds only, so release builds don't contain it. */
    private val seeder: java.util.Optional<com.buildledger.core.data.repo.DemoProjectLoader>,
    prefs: UserPreferencesRepository,
    account: java.util.Optional<com.buildledger.core.backup.CloudAccount>,
) : ViewModel() {
    /** Only the build with Google libraries has this. */
    val hasCloud = account.isPresent
    val lastBackup = prefs.preferences.map { it.lastBackupAt }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0L)
    private val _busy = MutableStateFlow<String?>(null)
    val busy = _busy.asStateFlow()
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    private val _restored = MutableStateFlow<BackupManifest?>(null)
    val restored = _restored.asStateFlow()
    /** Set when a restore failed after the database was closed: the app must restart before anything else runs. */
    private val _restartNotice = MutableStateFlow<String?>(null)
    val restartNotice = _restartNotice.asStateFlow()
    /** Why the last restore was rolled back at startup (written by RestoreJournal), shown until dismissed. */
    private val _restoreFailure = MutableStateFlow(backup.lastRestoreFailure())
    val restoreFailure = _restoreFailure.asStateFlow()
    /** Whether a finished restore can be looked at (screen 292). */
    val restoreCheck = backup.restoreCheck()
    fun recoveryReady() = com.buildledger.core.security.RecoveryVault.get(context).exists()
    fun dismissRestoreFailure() { backup.clearRestoreFailure(); _restoreFailure.value = null }

    fun create(uri: Uri, password: String, appVersion: String) = viewModelScope.launch {
        _busy.value = "Encrypting backup on this device…"
        // With recovery set up, the vault locks the backup and [password] is empty.
        val vault = runCatching { com.buildledger.core.security.RecoveryVault.get(context).load() }.getOrNull()
        (if (vault != null) backup.createBackup(uri, vault, appVersion) else backup.createBackup(uri, password.toCharArray(), appVersion))
            .onSuccess { messages.tryEmit("Backup saved: ${it.projectCount} project(s), ${it.attachmentCount} file(s)") }
            .onFailure { messages.tryEmit("Backup failed: ${it.message}") }
        _busy.value = null
    }

    fun restore(uri: Uri, password: String) = viewModelScope.launch {
        dismissRestoreFailure()
        _busy.value = "Verifying and restoring backup…"
        when (val r = backup.restore(uri, password.toCharArray())) {
            is RestoreResult.Success -> _restored.value = r.manifest
            is RestoreResult.Error -> if (r.restartRequired) _restartNotice.value = r.message else messages.tryEmit(r.message)
        }
        _busy.value = null
    }

    val demoEnabled: Boolean get() = seeder.isPresent
    fun loadDemo(then: () -> Unit) = viewModelScope.launch {
        val loader = seeder.orElse(null) ?: return@launch
        _busy.value = "Loading Sharma Residence demo project…"
        runCatching { loader.seed() }.onSuccess { messages.tryEmit("Demo project loaded"); then() }.onFailure { messages.tryEmit("Couldn't load demo: ${it.message}") }
        _busy.value = null
    }
}

/** Restarts the app process so the restored database and settings are opened fresh. */
fun restartApp(context: Context) {
    val launch = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return
    context.startActivity(Intent.makeRestartActivityTask(launch.component))
    Runtime.getRuntime().exit(0)
}

/** 254 — Local backup & restore: encrypted .blbak files, saved/opened through the Storage Access Framework. */
@Composable
fun LocalBackupRestore(nav: NavController, vm: BackupViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val last by vm.lastBackup.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val restored by vm.restored.collectAsStateWithLifecycle()
    val restartNotice by vm.restartNotice.collectAsStateWithLifecycle()
    val restoreFailure by vm.restoreFailure.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    BlMessages(vm.messages, snack)
    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var pendingRestore by remember { mutableStateOf<Uri?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val version = remember { runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "1.0.0" }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri -> uri?.let { vm.create(it, password, version) } }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> pendingRestore = uri }
    val c = BlTheme.colors
    BlScreen("Local backup", subtitle = if (vm.hasCloud) "Encrypted on this phone" else "100% On-Device • Zero Cloud", onBack = { nav.popBackStack() }, snackbar = snack) {
        if (busy != null || restartNotice != null || restored != null) { BlLoading(busy ?: "Restarting BuildLedger…"); return@BlScreen }
        restoreFailure?.let { BlAlertBanner("Last restore didn't complete", "$it Tap to dismiss.", tone = BadgeTone.ERROR, icon = "error", onClick = vm::dismissRestoreFailure) }
        BlCard(Modifier.fillMaxWidth()) {
            BlOverline("Last local backup")
            BlText(if (last > 0) IndianFormat.dateTime(last) else "No backup yet", BlTheme.type.titleMd)
            BlText("Backups include every project, payment, attendance record, photo, document and setting.", BlTheme.type.bodySm, color = c.onSurfaceSecondary)
        }
        BlCard(Modifier.fillMaxWidth()) {
            BlNavRow("Recovery password and key", icon = "key", subtitle = if (vm.recoveryReady()) "Set up" else "Not set up yet") { nav.navigate(com.buildledger.core.navigation.S261RecoverySetup) }
            vm.restoreCheck?.let { BlNavRow(androidx.compose.ui.res.stringResource(R.string.rc_title), icon = "fact_check", subtitle = androidx.compose.ui.res.stringResource(if (it.same) R.string.rc_same else R.string.rc_different)) { nav.navigate(com.buildledger.core.navigation.S292RestoreCheck) } }
            BlNavRow("Automatic backup", icon = "schedule", subtitle = "Daily or weekly, into a folder you choose") { nav.navigate(com.buildledger.core.navigation.S262AutomaticBackup) }
            if (vm.hasCloud) BlNavRow(androidx.compose.ui.res.stringResource(R.string.cloud_title), icon = "cloud", subtitle = androidx.compose.ui.res.stringResource(R.string.cloud_nav_subtitle)) { nav.navigate(com.buildledger.core.navigation.S263CloudBackup) }
            if (vm.hasCloud) BlNavRow(androidx.compose.ui.res.stringResource(R.string.sync_title), icon = "compare", subtitle = androidx.compose.ui.res.stringResource(R.string.sync_nav_subtitle)) { nav.navigate(com.buildledger.core.navigation.S265Sync) }
        }
        if (vm.recoveryReady()) BlCard(Modifier.fillMaxWidth()) {
            BlText("Create encrypted backup", BlTheme.type.titleMd)
            BlText("Locked with your recovery password and recovery key.", BlTheme.type.bodySm, color = c.onSurfaceSecondary)
            BlButton("Create Encrypted Local Backup", Modifier.fillMaxWidth(), icon = "backup") { create.launch("BuildLedger_${IndianFormat.date(java.time.LocalDate.now()).replace('/', '-')}.blbak") }
        } else BlCard(Modifier.fillMaxWidth()) {
            BlText("Create encrypted backup", BlTheme.type.titleMd)
            BlText("Choose a recovery password. You need it to restore on this or any other phone. It can't be recovered if forgotten.", BlTheme.type.bodySm, color = c.onSurfaceSecondary)
            BlTextField(password, { password = it; error = null }, label = "Recovery password", placeholder = "At least ${BackupCrypto.MIN_PASSWORD_LENGTH} characters",
                keyboardType = KeyboardType.Password, visualTransformation = PasswordVisualTransformation())
            BlTextField(confirmPassword, { confirmPassword = it; error = null }, label = "Confirm password", keyboardType = KeyboardType.Password,
                visualTransformation = PasswordVisualTransformation(), error = error)
            BlButton("Create Encrypted Local Backup", Modifier.fillMaxWidth(), icon = "backup") {
                error = when {
                    password.length < BackupCrypto.MIN_PASSWORD_LENGTH -> "Use at least ${BackupCrypto.MIN_PASSWORD_LENGTH} characters"
                    password != confirmPassword -> "Passwords don't match"
                    else -> null
                }
                if (error == null) create.launch("BuildLedger_${IndianFormat.date(java.time.LocalDate.now()).replace('/', '-')}.blbak")
            }
        }
        BlCard(Modifier.fillMaxWidth()) {
            BlText("Restore from backup", BlTheme.type.titleMd)
            BlText("Replaces all data on this phone with the backup. The backup is fully verified before anything changes; if anything fails, your current data stays as it is.",
                BlTheme.type.bodySm, color = c.onSurfaceSecondary)
            BlButton("Choose .blbak file", Modifier.fillMaxWidth(), style = BlButtonStyle.SECONDARY, icon = "restore") { open.launch(arrayOf("*/*")) }
        }
        if (vm.demoEnabled) {
        BlCard(Modifier.fillMaxWidth()) {
            BlText("Demo data", BlTheme.type.titleMd)
            BlText("Load the Sharma Residence sample project to explore the app. It is added alongside your own projects.", BlTheme.type.bodySm, color = c.onSurfaceSecondary)
            BlButton("Load demo project", Modifier.fillMaxWidth(), style = BlButtonStyle.OUTLINED) { vm.loadDemo { nav.popBackStack() } }
        }
        }
        BlInfoNote("Android cloud backup is turned off for BuildLedger. Only these encrypted files leave the app, and only where you save them" + if (vm.hasCloud) ", or in your own account if you connect one." else ".")
    }
    RestoreDialogs(vm, pendingRestore) { pendingRestore = null }
}

/** The password for a chosen backup file, what came out of it, and the restart. */
@Composable
private fun RestoreDialogs(vm: BackupViewModel, pendingRestore: Uri?, onAnswered: () -> Unit) {
    val context = LocalContext.current; val restored by vm.restored.collectAsStateWithLifecycle(); val restartNotice by vm.restartNotice.collectAsStateWithLifecycle(); var restorePassword by remember { mutableStateOf("") }
    pendingRestore?.let { uri ->
        BlConfirmDialog("Restore this backup?", "All current projects and records on this phone will be replaced. Enter the backup's recovery password or recovery key.", "Restore",
            onConfirm = { onAnswered(); vm.restore(uri, restorePassword); restorePassword = "" }, onDismiss = onAnswered,
            icon = "restore", confirmEnabled = restorePassword.length >= BackupCrypto.MIN_PASSWORD_LENGTH,
            extraContent = { BlTextField(restorePassword, { restorePassword = it }, label = "Recovery password or key", keyboardType = KeyboardType.Password, visualTransformation = PasswordVisualTransformation()) })
    }
    restored?.let { m ->
        BlConfirmDialog("Backup verified", "${m.projectCount} project(s) and ${m.attachmentCount} file(s) from ${IndianFormat.dateTime(m.createdAt)} are ready. BuildLedger will restart and replace the data on this phone with them.",
            "Restart now", onConfirm = { restartApp(context) }, onDismiss = { restartApp(context) }, icon = "check_circle", destructive = false)
    }
    restartNotice?.let { msg ->
        BlConfirmDialog("Restore didn't complete", msg, "Restart now", onConfirm = { restartApp(context) }, onDismiss = { restartApp(context) },
            icon = "error", destructive = false)
    }
}

/**
 * In the place of the whole app when the database can't be opened: after a fault of the storage, or when the phone has lost the key. Nothing is deleted. The records may
 * be there again after a restart of the phone; if not, a backup takes their place. Needs nothing of the database, neither here nor for the restore.
 */
@Composable
fun RecordsUnreadable(onRetry: () -> Unit, vm: BackupViewModel = hiltViewModel()) {
    val busy by vm.busy.collectAsStateWithLifecycle(); val restored by vm.restored.collectAsStateWithLifecycle(); var pending by remember { mutableStateOf<Uri?>(null) }
    // Why a restore didn't work stays on the page until the next try.
    var problem by rememberSaveable { mutableStateOf<String?>(null) }; LaunchedEffect(Unit) { vm.messages.collect { problem = it } }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> pending = uri }
    BlScreen("BuildLedger") {
        if (busy != null || restored != null) { BlLoading(busy.orEmpty()); return@BlScreen }
        problem?.let { BlAlertBanner(stringResource(R.string.unreadable_failed), it, tone = BadgeTone.ERROR, icon = "error") }
        BlEmptyState("error", stringResource(R.string.unreadable_title), stringResource(R.string.unreadable_body), primaryAction = stringResource(R.string.unreadable_retry), primaryIcon = "refresh", onPrimary = onRetry,
            secondaryAction = stringResource(R.string.unreadable_restore), onSecondary = { open.launch(arrayOf("*/*")) })
        BlInfoNote(stringResource(R.string.unreadable_note), icon = "info")
    }
    RestoreDialogs(vm, pending) { pending = null; problem = null }
}

package com.buildledger.feature.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.buildledger.core.backup.AutoBackup
import com.buildledger.core.backup.AutoBackupResult
import com.buildledger.core.data.prefs.AppPreferences
import com.buildledger.core.data.prefs.UserPreferencesRepository
import com.buildledger.core.database.dao.SyncDao
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BadgeTone
import com.buildledger.core.designsystem.component.BlAlertBanner
import com.buildledger.core.designsystem.component.BlButton
import com.buildledger.core.designsystem.component.BlButtonStyle
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlInfoNote
import com.buildledger.core.designsystem.component.BlListCard
import com.buildledger.core.designsystem.component.BlLoading
import com.buildledger.core.designsystem.component.BlNavRow
import com.buildledger.core.designsystem.component.BlOverline
import com.buildledger.core.designsystem.component.BlScreen
import com.buildledger.core.designsystem.component.BlSegmented
import com.buildledger.core.designsystem.component.BlSwitchRow
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.designsystem.component.BlTextField
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.navigation.S261RecoverySetup
import com.buildledger.core.security.BackupCrypto
import com.buildledger.core.security.RecoveryVault
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

@HiltViewModel
class RecoveryViewModel @Inject constructor(@ApplicationContext context: Context, val prefs: UserPreferencesRepository, private val account: java.util.Optional<com.buildledger.core.backup.CloudAccount>, private val sync: com.buildledger.core.backup.CloudSync) : ViewModel() {
    private val vault = RecoveryVault.get(context)
    private val _ready = MutableStateFlow(vault.exists()); val ready = _ready.asStateFlow()
    private val _busy = MutableStateFlow(false); val busy = _busy.asStateFlow()
    /** A new recovery key, in memory only and only until the owner confirms having it. */
    private val _newKey = MutableStateFlow<String?>(null); val newKey = _newKey.asStateFlow()
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)

    private fun work(block: suspend () -> Unit) = viewModelScope.launch {
        if (_busy.value) return@launch
        _busy.value = true
        // Deriving a key from a password takes a moment on purpose.
        try { withContext(Dispatchers.Default) { block() } } catch (e: Exception) { messages.tryEmit(e.message ?: "That didn't work") } finally { _busy.value = false; _ready.value = vault.exists() }
    }
    fun create(password: String) = work { _newKey.value = vault.create(password.toCharArray()) }
    /** New password, new recovery key, new encryption key. */
    fun change(password: String, done: () -> Unit) = work { _newKey.value = vault.beginChange(password.toCharArray()); withContext(Dispatchers.Main) { done() } }
    val pending = MutableStateFlow(vault.pending() != null)
    /** After the owner confirmed having the new key. With an account, the cloud data is protected anew first. */
    private fun finish() = work {
        val a = account.orElse(null); val connected = a != null && prefs.current().cloudAccount.isNotEmpty()
        val problem = if (connected) sync.applyRecoveryChange(a!!.store()) else { vault.finishChange(); null }
        pending.value = vault.pending() != null
        messages.tryEmit(problem ?: "The new password and key apply from now on")
    }
    fun goOn() = finish()
    fun check(secret: String) = work { messages.tryEmit(if (vault.verify(secret.toCharArray())) "Correct. This opens your backups." else "That is not your recovery password or key.") }
    fun keyConfirmed() { _newKey.value = null; if (vault.pending() != null) { pending.value = true; finish() } else messages.tryEmit("Recovery is set up") }
    fun saveKey(context: Context, uri: Uri) = work {
        val key = checkNotNull(_newKey.value)
        withContext(Dispatchers.IO) { context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write("BuildLedger recovery key\n\n$key\n\nThis key opens your BuildLedger backups without the password. Keep it apart from the backups.\n".toByteArray()) } }
        messages.tryEmit("Recovery key saved")
    }
}

/** 261 — Recovery password and recovery key: what opens a backup on another phone. */
@Composable
fun RecoverySetupScreen(nav: NavController, vm: RecoveryViewModel = hiltViewModel()) {
    val ready by vm.ready.collectAsStateWithLifecycle(); val busy by vm.busy.collectAsStateWithLifecycle(); val key by vm.newKey.collectAsStateWithLifecycle()
    val pending by vm.pending.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }; LaunchedEffect(Unit) { vm.messages.collect { snack.showSnackbar(it) } }
    val c = BlTheme.colors
    var password by remember { mutableStateOf("") }; var confirm by remember { mutableStateOf("") }; var error by remember { mutableStateOf<String?>(null) }
    var changing by remember { mutableStateOf(false) }; var secret by remember { mutableStateOf("") }
    fun valid(): Boolean { error = when { password.length < BackupCrypto.MIN_PASSWORD_LENGTH -> "Use at least ${BackupCrypto.MIN_PASSWORD_LENGTH} characters"; password != confirm -> "Passwords don't match"; else -> null }; return error == null }
    @Composable fun PasswordFields() {
        BlTextField(password, { password = it; error = null }, label = "Recovery password", placeholder = "At least ${BackupCrypto.MIN_PASSWORD_LENGTH} characters", keyboardType = KeyboardType.Password, visualTransformation = PasswordVisualTransformation())
        BlTextField(confirm, { confirm = it; error = null }, label = "Confirm password", keyboardType = KeyboardType.Password, visualTransformation = PasswordVisualTransformation(), error = error)
    }
    BlScreen("Recovery", subtitle = "Password and key for your backups", onBack = { nav.popBackStack() }, snackbar = snack) {
        val k = key
        when {
            busy -> BlLoading("Working…")
            k != null -> NewRecoveryKey(k, vm)
            !ready -> {
                BlCard(Modifier.fillMaxWidth()) {
                    BlText("Set a recovery password", BlTheme.type.titleMd)
                    BlText("It opens your backups on another phone if this one is lost. You also get a recovery key to write down, in case you forget the password.", BlTheme.type.bodySm, color = c.onSurfaceSecondary)
                    PasswordFields()
                    BlButton("Set up recovery", Modifier.fillMaxWidth(), icon = "key") { if (valid()) { vm.create(password); password = ""; confirm = "" } }
                }
                BlInfoNote("Nobody can reset these for you, not even the developer. Without the password and the key, a backup can't be opened.")
            }
            else -> {
                BlAlertBanner("Recovery is set up", "Your password or your recovery key opens every backup made from now on.", tone = BadgeTone.SUCCESS, icon = "verified_user")
                if (pending) BlAlertBanner("The change isn't finished", "Until your cloud data is protected anew, the old password applies. It goes on by itself when there is a connection. Tap to try now.", icon = "sync_problem") { vm.goOn() }
                BlCard(Modifier.fillMaxWidth()) {
                    BlText("Test it", BlTheme.type.titleMd)
                    BlText("Type your password or recovery key to make sure you still have it.", BlTheme.type.bodySm, color = c.onSurfaceSecondary)
                    BlTextField(secret, { secret = it }, label = "Password or recovery key", keyboardType = KeyboardType.Password, visualTransformation = PasswordVisualTransformation())
                    BlButton("Check", Modifier.fillMaxWidth(), style = BlButtonStyle.SECONDARY, enabled = secret.isNotBlank()) { vm.check(secret); secret = "" }
                }
                BlCard(Modifier.fillMaxWidth()) {
                    BlText("Change", BlTheme.type.titleMd)
                    if (changing) {
                        PasswordFields()
                        BlButton("Change password and key", Modifier.fillMaxWidth(), icon = "key") { if (valid()) vm.change(password) { changing = false; password = ""; confirm = "" } }
                    } else BlButton("Change password and key", Modifier.fillMaxWidth(), style = BlButtonStyle.SECONDARY, icon = "password") { changing = true }
                    BlText("You get a new recovery key too. Cloud data is encrypted anew, and your other phones ask for the new password. Backup files made before keep their old password and key.", BlTheme.type.bodySm, color = c.onSurfaceSecondary)
                }
            }
        }
    }
}

@Composable
private fun NewRecoveryKey(key: String, vm: RecoveryViewModel) {
    val c = BlTheme.colors; val context = LocalContext.current; val activity = LocalActivity.current
    val prefs by vm.prefs.preferences.collectAsStateWithLifecycle(AppPreferences())
    // Not in screenshots, screen recordings or the recent apps view.
    DisposableEffect(prefs.appLockEnabled) {
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { if (!prefs.appLockEnabled) activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
    var last by remember { mutableStateOf("") }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri -> uri?.let { vm.saveKey(context, it) } }
    BlCard(Modifier.fillMaxWidth()) {
        BlOverline("Your recovery key")
        key.split('-').chunked(3).forEach { row -> BlText(row.joinToString("  "), BlTheme.type.displayMdMobile) }
        BlText("Write it down now and keep it apart from your phone and your backups. It is shown only this once.", BlTheme.type.bodySm, color = c.onSurfaceSecondary)
        BlButton("Save as a text file", Modifier.fillMaxWidth(), style = BlButtonStyle.SECONDARY, icon = "save") { save.launch("BuildLedger recovery key.txt") }
    }
    BlCard(Modifier.fillMaxWidth()) {
        BlText("Confirm", BlTheme.type.titleMd)
        BlTextField(last, { last = it }, label = "Type the last four characters of the key")
        BlButton("I have written it down", Modifier.fillMaxWidth(), enabled = last.trim().equals(key.takeLast(4), ignoreCase = true)) { vm.keyConfirmed() }
    }
}

@HiltViewModel
class AutoBackupViewModel @Inject constructor(@ApplicationContext private val context: Context, private val prefs: UserPreferencesRepository, private val auto: AutoBackup, dao: SyncDao) : ViewModel() {
    val settings = prefs.preferences.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppPreferences())
    val history = dao.observeBackups().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    private val _busy = MutableStateFlow(false); val busy = _busy.asStateFlow()
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    fun recoveryReady() = RecoveryVault.get(context).exists()

    private fun change(block: suspend () -> Unit) = viewModelScope.launch { block(); auto.schedule(prefs.current()) }
    fun enable(v: Boolean) = change { prefs.setAutoBackup(enabled = v) }
    fun days(v: Int) = change { prefs.setAutoBackup(days = v) }
    fun keep(v: Int) = change { prefs.setAutoBackup(keep = v) }
    fun chargingOnly(v: Boolean) = change { prefs.setAutoBackup(chargingOnly = v) }
    fun folder(uri: Uri) = change {
        runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
            .onSuccess { prefs.setAutoBackup(folder = uri.toString(), enabled = true, seq = -1) }.onFailure { messages.tryEmit("This folder can't be used. Choose another one.") }
    }
    fun runNow() = viewModelScope.launch {
        if (_busy.value) return@launch
        _busy.value = true
        messages.tryEmit(when (val r = auto.run(onlyIfChanged = false)) { is AutoBackupResult.Done -> "Backup made and checked"; AutoBackupResult.NothingNew -> "Nothing new to back up"; is AutoBackupResult.Failed -> r.message })
        _busy.value = false
    }
}

/** 262 — Automatic encrypted backups into a folder the owner picks, with history. */
@Composable
fun AutomaticBackupScreen(nav: NavController, vm: AutoBackupViewModel = hiltViewModel()) {
    val s by vm.settings.collectAsStateWithLifecycle(); val history by vm.history.collectAsStateWithLifecycle(); val busy by vm.busy.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }; LaunchedEffect(Unit) { vm.messages.collect { snack.showSnackbar(it) } }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri -> uri?.let(vm::folder) }
    val c = BlTheme.colors; val ready = vm.recoveryReady()
    BlScreen("Automatic backup", subtitle = "Encrypted, into a folder you choose", onBack = { nav.popBackStack() }, snackbar = snack) {
        if (!ready) {
            BlAlertBanner("Set up recovery first", "Automatic backups are locked with your recovery password and key. Tap to set them up.", icon = "key") { nav.navigate(S261RecoverySetup) }
            return@BlScreen
        }
        val lastFailed = history.firstOrNull()?.takeIf { it.error.isNotEmpty() }
        lastFailed?.let { BlAlertBanner("The last backup failed", it.error, tone = BadgeTone.ERROR, icon = "error") }
        BlCard(Modifier.fillMaxWidth()) {
            BlSwitchRow("Back up automatically", s.autoBackup && s.autoBackupFolder.isNotEmpty(), { on -> if (on && s.autoBackupFolder.isEmpty()) pick.launch(null) else vm.enable(on) })
            BlNavRow("Folder", icon = "folder", value = folderName(s.autoBackupFolder)) { pick.launch(null) }
            BlOverline("How often")
            BlSegmented(listOf(1 to "Daily", 3 to "3 days", 7 to "Weekly"), s.autoBackupDays, vm::days)
            BlOverline("Keep the latest")
            BlSegmented(listOf(3 to "3", 7 to "7", 14 to "14", 30 to "30"), s.autoBackupKeep, vm::keep)
            BlSwitchRow("Only while charging", s.autoBackupChargingOnly, vm::chargingOnly)
        }
        if (busy) BlLoading("Making and checking a backup…") else BlButton("Back up now", Modifier.fillMaxWidth(), icon = "backup", enabled = s.autoBackupFolder.isNotEmpty()) { vm.runNow() }
        BlText("Android picks the exact time. A backup is skipped when nothing changed, and counts only after it was read back and checked. Pick a folder on an SD card or one that another app copies elsewhere: a backup on a lost phone is lost too.",
            BlTheme.type.bodySm, color = c.onSurfaceSecondary)
        if (history.isNotEmpty()) BlOverline("History")
        history.take(30).forEach { b ->
            BlListCard(IndianFormat.dateTime(b.startedAt), subtitle = if (b.error.isNotEmpty()) b.error else "${b.projectCount} project(s), ${b.fileCount} file(s) · ${size(b.sizeBytes)}" + if (b.removedAt != null) " · removed" else "",
                leadingIcon = if (b.error.isNotEmpty()) "error" else "check_circle", trailing = if (b.error.isNotEmpty()) "Failed" else "Checked", trailingColor = if (b.error.isNotEmpty()) c.error else c.success)
        }
    }
}

internal fun size(bytes: Long) = if (bytes < 1_000_000) "${(bytes + 999) / 1000} KB" else "${IndianFormat.quantity(java.math.BigDecimal(bytes).divide(java.math.BigDecimal(1_000_000), 1, java.math.RoundingMode.HALF_UP))} MB"
private fun folderName(tree: String): String = if (tree.isEmpty()) "Choose" else Uri.parse(tree).lastPathSegment.orEmpty().substringAfterLast(':').substringAfterLast('/').ifEmpty { "Chosen" }

package com.buildledger.feature.settings

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import com.buildledger.core.backup.BackupManifest
import com.buildledger.core.backup.CloudAccount
import com.buildledger.core.backup.CloudBackup
import com.buildledger.core.backup.CloudBackupResult
import com.buildledger.core.backup.CloudSnapshot
import com.buildledger.core.backup.RestoreResult
import com.buildledger.core.common.ApplicationScope
import com.buildledger.core.data.prefs.AppPreferences
import com.buildledger.core.data.prefs.UserPreferencesRepository
import com.buildledger.core.database.dao.SyncDao
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BadgeTone
import com.buildledger.core.designsystem.component.BlAlertBanner
import com.buildledger.core.designsystem.component.BlButton
import com.buildledger.core.designsystem.component.BlButtonStyle
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlConfirmDialog
import com.buildledger.core.designsystem.component.BlEmptyState
import com.buildledger.core.designsystem.component.BlInfoNote
import com.buildledger.core.designsystem.component.BlKeyValue
import com.buildledger.core.designsystem.component.BlListCard
import com.buildledger.core.designsystem.component.BlLoading
import com.buildledger.core.designsystem.component.BlNavRow
import com.buildledger.core.designsystem.component.BlOverline
import com.buildledger.core.designsystem.component.BlScreen
import com.buildledger.core.designsystem.component.BlSwitchRow
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.designsystem.component.BlTextField
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.navigation.S261RecoverySetup
import com.buildledger.core.navigation.S264CloudBackups
import com.buildledger.core.security.BackupCrypto
import com.buildledger.core.security.RecoveryVault
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Optional
import javax.inject.Inject

@HiltViewModel
class CloudViewModel @Inject constructor(
    @ApplicationContext private val context: Context, private val cloud: CloudBackup, accounts: Optional<CloudAccount>, private val prefs: UserPreferencesRepository, dao: SyncDao,
    @ApplicationScope private val app: CoroutineScope, private val sync: com.buildledger.core.backup.CloudSync,
) : ViewModel() {
    val account: CloudAccount? = accounts.orElse(null)
    val settings = prefs.preferences.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val history = dao.observeCloudBackups().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val progress = cloud.progress
    private val _busy = MutableStateFlow(false); val busy = _busy.asStateFlow()
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    private val _list = MutableStateFlow<Result<List<CloudSnapshot>>?>(null); val list = _list.asStateFlow()
    private val _restored = MutableStateFlow<BackupManifest?>(null); val restored = _restored.asStateFlow()
    private val _changed = MutableStateFlow(false)
    /** The recovery password was changed on another phone. */
    val changed = _changed.asStateFlow()
    fun join(secret: String) = work { a -> val problem = sync.join(a.store(), secret.toCharArray()); if (problem == null) _changed.value = false; messages.tryEmit(problem ?: text(R.string.cloud_joined)) }
    fun recoveryReady() = RecoveryVault.get(context).exists()
    private fun text(id: Int, vararg args: Any) = context.getString(id, *args)
    private fun work(scope: CoroutineScope = viewModelScope, block: suspend (CloudAccount) -> Unit) = scope.launch {
        val a = account ?: return@launch
        if (!_busy.compareAndSet(expect = false, update = true)) return@launch
        try { block(a) } finally { _busy.value = false }
    }

    fun connect(activity: Activity, ask: suspend (IntentSender) -> Intent?) = work { a ->
        a.connect(activity, ask).onSuccess { messages.tryEmit(text(R.string.cloud_connected)) }.onFailure { messages.tryEmit(it.message.orEmpty()) }
        cloud.schedule(prefs.current())
    }
    fun disconnect() = work { a -> a.disconnect(); cloud.schedule(prefs.current()); messages.tryEmit(text(R.string.cloud_disconnected)) }
    fun daily(v: Boolean) = viewModelScope.launch { prefs.setCloud(enabled = v); cloud.schedule(prefs.current()) }
    fun wifiOnly(v: Boolean) = viewModelScope.launch { prefs.setCloud(wifiOnly = v); cloud.schedule(prefs.current()) }
    /** Goes on when the screen is left; the upload has its own lock, so a second one can't start beside it. */
    fun backUp() = work(app) { a ->
        messages.tryEmit(when (val r = cloud.run(a.store(), onlyIfChanged = false)) {
            is CloudBackupResult.Done -> text(R.string.cloud_done, r.uploadedFiles); CloudBackupResult.NothingNew -> text(R.string.cloud_nothing_new); is CloudBackupResult.Failed -> { if (r.problem == com.buildledger.core.cloud.CloudProblem.RECOVERY_CHANGED) _changed.value = true; r.message }
        })
    }
    fun load() = work { a -> _list.value = null; _list.value = runCatching { cloud.snapshots(a.store()) } }
    fun restore(s: CloudSnapshot, secret: String) = work { a ->
        when (val r = cloud.restore(a.store(), s, secret.toCharArray())) { is RestoreResult.Success -> _restored.value = r.manifest; is RestoreResult.Error -> messages.tryEmit(r.message) }
    }
}

/** Shows a dialog of the account service and waits for the answer. */
@Composable
private fun rememberAsk(): suspend (IntentSender) -> Intent? {
    val waiting = remember { arrayOfNulls<CompletableDeferred<Intent?>>(1) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { waiting[0]?.complete(it.data.takeIf { _ -> it.resultCode == Activity.RESULT_OK }) }
    return remember(launcher) { { sender -> CompletableDeferred<Intent?>().also { waiting[0] = it; launcher.launch(IntentSenderRequest.Builder(sender).build()) }.await() } }
}

/** 263 — Optional encrypted backup in the owner's own cloud storage. */
@Composable
fun CloudBackupScreen(nav: NavController, vm: CloudViewModel = hiltViewModel()) {
    val account = vm.account; val settings by vm.settings.collectAsStateWithLifecycle(); val history by vm.history.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle(); val progress by vm.progress.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }; LaunchedEffect(Unit) { vm.messages.collect { snack.showSnackbar(it) } }
    val ask = rememberAsk(); val activity = LocalActivity.current; val c = BlTheme.colors
    var leaving by remember { mutableStateOf(false) }; val changed by vm.changed.collectAsStateWithLifecycle(); var entering by remember { mutableStateOf(false) }; var secret by remember { mutableStateOf("") }
    BlScreen(stringResource(R.string.cloud_title), subtitle = account?.let { stringResource(R.string.cloud_subtitle, it.service) }, onBack = { nav.popBackStack() }, snackbar = snack, loading = settings == null) {
        if (account == null) { BlEmptyState("cloud_off", stringResource(R.string.cloud_offline_title), stringResource(R.string.cloud_offline_body)); return@BlScreen }
        val s = settings ?: return@BlScreen
        if (s.cloudAccount.isEmpty()) {
            account.unavailable?.let { BlAlertBanner(stringResource(R.string.cloud_unavailable), it, icon = "cloud_off") }
            BlCard(Modifier.fillMaxWidth()) {
                BlText(stringResource(R.string.cloud_connect_title), BlTheme.type.titleMd)
                BlText(stringResource(R.string.cloud_connect_body), BlTheme.type.bodySm, color = c.onSurfaceSecondary)
                if (busy) BlLoading(stringResource(R.string.cloud_working))
                else BlButton(stringResource(R.string.cloud_connect, account.service), Modifier.fillMaxWidth(), icon = "cloud", enabled = account.unavailable == null) { activity?.let { vm.connect(it, ask) } }
            }
            BlInfoNote(stringResource(R.string.cloud_privacy)); return@BlScreen
        }
        val ready = vm.recoveryReady()
        // A new phone has nothing to lock yet: it can still fetch a backup.
        if (!ready) BlAlertBanner(stringResource(R.string.cloud_setup_first), stringResource(R.string.cloud_setup_first_body), icon = "key") { nav.navigate(S261RecoverySetup) }
        if (changed) BlAlertBanner(stringResource(R.string.sync_changed), stringResource(R.string.sync_changed_body), icon = "key") { entering = true }
        history.firstOrNull()?.takeIf { it.error.isNotEmpty() }?.let { BlAlertBanner(stringResource(R.string.cloud_failed_title), it.error, tone = BadgeTone.ERROR, icon = "error") }
        BlCard(Modifier.fillMaxWidth()) {
            BlKeyValue(stringResource(R.string.cloud_account), s.cloudAccount, mono = false)
            BlKeyValue(stringResource(R.string.cloud_last), if (s.cloudLastAt > 0) IndianFormat.dateTime(s.cloudLastAt) else stringResource(R.string.cloud_never), mono = false)
            BlSwitchRow(stringResource(R.string.cloud_daily), s.cloudBackup, vm::daily, enabled = ready)
            BlSwitchRow(stringResource(R.string.cloud_wifi), s.cloudWifiOnly, vm::wifiOnly, subtitle = stringResource(R.string.cloud_wifi_hint))
        }
        if (busy || progress != null) BlLoading(progress ?: stringResource(R.string.cloud_working))
        else BlButton(stringResource(R.string.cloud_now), Modifier.fillMaxWidth(), icon = "backup", enabled = ready) { vm.backUp() }
        BlCard(Modifier.fillMaxWidth()) {
            BlNavRow(stringResource(R.string.cloud_restore_row), icon = "restore", subtitle = stringResource(R.string.cloud_restore_row_hint)) { nav.navigate(S264CloudBackups) }
        }
        if (history.isNotEmpty()) BlOverline(stringResource(R.string.cloud_history))
        history.forEach { b ->
            val failed = b.error.isNotEmpty()
            BlListCard(IndianFormat.dateTime(b.startedAt), subtitle = if (failed) b.error else stringResource(R.string.cloud_history_ok, b.projectCount, b.fileCount, size(b.sizeBytes)),
                leadingIcon = if (failed) "error" else "check_circle", trailing = stringResource(if (failed) R.string.cloud_failed else R.string.cloud_checked), trailingColor = if (failed) c.error else c.success)
        }
        BlInfoNote(stringResource(R.string.cloud_privacy))
        BlButton(stringResource(R.string.cloud_disconnect), Modifier.fillMaxWidth(), style = BlButtonStyle.OUTLINED, enabled = !busy) { leaving = true }
    }
    if (entering) BlConfirmDialog(stringResource(R.string.sync_changed), stringResource(R.string.sync_changed_body), stringResource(R.string.cloud_continue), onConfirm = { entering = false; vm.join(secret); secret = "" }, onDismiss = { entering = false; secret = "" },
        icon = "key", destructive = false, confirmEnabled = secret.length >= BackupCrypto.MIN_PASSWORD_LENGTH,
        extraContent = { BlTextField(secret, { secret = it }, label = stringResource(R.string.cloud_secret), keyboardType = KeyboardType.Password, visualTransformation = PasswordVisualTransformation()) })
    if (leaving) BlConfirmDialog(stringResource(R.string.cloud_disconnect_title), stringResource(R.string.cloud_disconnect_body), stringResource(R.string.cloud_disconnect),
        onConfirm = { leaving = false; vm.disconnect() }, onDismiss = { leaving = false }, icon = "cloud_off")
}

/** 264 — Backups in the connected account, of any phone, and restoring one. */
@Composable
fun CloudBackupsScreen(nav: NavController, vm: CloudViewModel = hiltViewModel()) {
    val list by vm.list.collectAsStateWithLifecycle(); val busy by vm.busy.collectAsStateWithLifecycle(); val progress by vm.progress.collectAsStateWithLifecycle(); val restored by vm.restored.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle(); val context = LocalContext.current
    val snack = remember { SnackbarHostState() }; LaunchedEffect(Unit) { vm.messages.collect { snack.showSnackbar(it) } }
    LaunchedEffect(settings?.cloudAccount) { if (settings?.cloudAccount.orEmpty().isNotEmpty()) vm.load() }
    var chosen by remember { mutableStateOf<CloudSnapshot?>(null) }; var secret by remember { mutableStateOf("") }
    BlScreen(stringResource(R.string.cloud_list_title), subtitle = settings?.cloudAccount?.ifEmpty { null }, onBack = { nav.popBackStack() }, snackbar = snack) {
        val l = list
        when {
            vm.account == null || settings?.cloudAccount?.isEmpty() == true -> BlEmptyState("cloud_off", stringResource(R.string.cloud_connect_title), stringResource(R.string.cloud_connect_body))
            busy || l == null -> BlLoading(progress ?: stringResource(R.string.cloud_working))
            l.isFailure -> {
                BlAlertBanner(stringResource(R.string.cloud_list_error), l.exceptionOrNull()?.message.orEmpty(), tone = BadgeTone.ERROR, icon = "error")
                BlButton(stringResource(R.string.cloud_retry), Modifier.fillMaxWidth(), style = BlButtonStyle.SECONDARY) { vm.load() }
            }
            l.getOrThrow().isEmpty() -> BlEmptyState("cloud", stringResource(R.string.cloud_list_empty_title), stringResource(R.string.cloud_list_empty_body))
            else -> l.getOrThrow().forEach { s ->
                BlListCard(IndianFormat.dateTime(s.createdAt), subtitle = if (s.thisPhone) stringResource(R.string.cloud_this_phone) else stringResource(R.string.cloud_other_phone, s.device.take(4).uppercase()),
                    leadingIcon = "backup", trailing = stringResource(R.string.cloud_restore), onClick = { chosen = s })
            }
        }
    }
    chosen?.let { s ->
        BlConfirmDialog(stringResource(R.string.cloud_restore_title), stringResource(R.string.cloud_restore_body, IndianFormat.dateTime(s.createdAt)), stringResource(R.string.cloud_restore),
            onConfirm = { chosen = null; vm.restore(s, secret); secret = "" }, onDismiss = { chosen = null; secret = "" }, icon = "restore", confirmEnabled = secret.length >= BackupCrypto.MIN_PASSWORD_LENGTH,
            extraContent = { BlTextField(secret, { secret = it }, label = stringResource(R.string.cloud_secret), keyboardType = KeyboardType.Password, visualTransformation = PasswordVisualTransformation()) })
    }
    restored?.let { m ->
        BlConfirmDialog(stringResource(R.string.cloud_ready_title), stringResource(R.string.cloud_ready_body, m.projectCount, m.attachmentCount), stringResource(R.string.cloud_restart),
            onConfirm = { restartApp(context) }, onDismiss = { restartApp(context) }, icon = "check_circle", destructive = false)
    }
}

package com.buildledger.feature.settings

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.buildledger.core.backup.CloudAccount
import com.buildledger.core.backup.CloudSync
import com.buildledger.core.backup.SyncResult
import com.buildledger.core.cloud.CloudProblem
import com.buildledger.core.common.ApplicationScope
import com.buildledger.core.data.prefs.UserPreferencesRepository
import com.buildledger.core.data.sync.Decision
import com.buildledger.core.data.sync.SyncEngine
import com.buildledger.core.database.dao.SyncDao
import com.buildledger.core.database.entity.SyncConflictEntity
import com.buildledger.core.designsystem.BlSpace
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
import com.buildledger.core.designsystem.component.BlOutline
import com.buildledger.core.designsystem.component.BlOverline
import com.buildledger.core.designsystem.component.BlScreen
import com.buildledger.core.designsystem.component.BlSwitchRow
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.designsystem.component.BlTextField
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.navigation.S261RecoverySetup
import com.buildledger.core.navigation.S263CloudBackup
import com.buildledger.core.navigation.S266SyncQuestions
import com.buildledger.core.navigation.S267SyncDecision
import com.buildledger.core.security.BackupCrypto
import com.buildledger.core.security.RecoveryVault
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.util.Optional
import javax.inject.Inject

@HiltViewModel
class SyncViewModel @Inject constructor(
    @ApplicationContext private val context: Context, private val sync: CloudSync, private val engine: SyncEngine, accounts: Optional<CloudAccount>, private val prefs: UserPreferencesRepository, dao: SyncDao,
    @ApplicationScope private val app: CoroutineScope,
) : ViewModel() {
    val account: CloudAccount? = accounts.orElse(null)
    val settings = prefs.preferences.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val pending = dao.observePendingCount().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)
    val questions = dao.observeConflicts().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val running = sync.running; val last = sync.last
    private val _busy = MutableStateFlow(false); val busy = _busy.asStateFlow()
    /** The account belongs to another phone's vault: its password or key is needed once. */
    private val _join = MutableStateFlow(false); val join = _join.asStateFlow()
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    private fun recoveryReady() = RecoveryVault.get(context).exists()

    fun askJoin() { _join.value = true }
    fun dismissJoin() { _join.value = false }
    /** [setUp] opens the recovery screen when this would be the first phone and it has no vault yet. */
    fun enable(on: Boolean, setUp: () -> Unit) = viewModelScope.launch {
        val a = account ?: return@launch; if (_busy.value) return@launch
        if (!on) { prefs.setSync(enabled = false); sync.schedule(prefs.current()); return@launch }
        _busy.value = true
        val other = runCatching { sync.canJoin(a.store()) }.onFailure { messages.tryEmit(it.message.orEmpty()) }.getOrNull(); _busy.value = false
        when { other == null -> Unit; other -> _join.value = true; !recoveryReady() -> setUp(); else -> start() }
    }
    fun join(secret: String) = viewModelScope.launch {
        val a = account ?: return@launch; _join.value = false; _busy.value = true
        val problem = sync.join(a.store(), secret.toCharArray()); _busy.value = false
        if (problem != null) messages.tryEmit(problem) else { messages.tryEmit(context.getString(R.string.sync_joined)); start() }
    }
    private suspend fun start() { prefs.setSync(enabled = true); sync.schedule(prefs.current()); now() }
    fun now() { val a = account ?: return; app.launch { val r = sync.run(a.store()); messages.tryEmit(when (r) { is SyncResult.Done -> context.getString(R.string.sync_done, r.sent, r.received); is SyncResult.Failed -> r.message }) } }

    fun decide(id: Long, d: Decision, done: () -> Unit) = viewModelScope.launch {
        if (_busy.value) return@launch
        _busy.value = true; val problem = sync.resolve(id, d); _busy.value = false
        if (problem != null) messages.tryEmit(problem) else { sync.soon(prefs.current()); done() }
    }

    class Line(val label: String, val here: String, val there: String)
    suspend fun compare(c: SyncConflictEntity): List<Line> {
        val local = SyncText.parse(c.localJson); val remote = SyncText.parse(c.remoteJson); val none = context.getString(R.string.value_none); val yes = context.getString(R.string.yes); val no = context.getString(R.string.no)
        return SyncText.columns(c.tableName, local, remote).map { k ->
            suspend fun show(o: kotlinx.serialization.json.JsonObject?): String { val v = (o?.get(k) as? JsonPrimitive)?.contentOrNull; val ref = engine.isReference(c.tableName, k); return SyncText.value(k, v, ref, if (ref && v != null) engine.describe(v) else null, none, yes, no) }
            Line(SyncText.label(k), if (local == null) none else show(local), if (remote == null) none else show(remote))
        }
    }
}

/** 265 — Sync between the owner's phones, off until switched on. */
@Composable
fun SyncScreen(nav: NavController, vm: SyncViewModel = hiltViewModel()) {
    val settings by vm.settings.collectAsStateWithLifecycle(); val pending by vm.pending.collectAsStateWithLifecycle(); val questions by vm.questions.collectAsStateWithLifecycle()
    val running by vm.running.collectAsStateWithLifecycle(); val last by vm.last.collectAsStateWithLifecycle(); val busy by vm.busy.collectAsStateWithLifecycle(); val join by vm.join.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }; LaunchedEffect(Unit) { vm.messages.collect { snack.showSnackbar(it) } }
    var secret by remember { mutableStateOf("") }; val c = BlTheme.colors
    BlScreen(stringResource(R.string.sync_title), subtitle = stringResource(R.string.sync_subtitle), onBack = { nav.popBackStack() }, snackbar = snack, loading = settings == null) {
        if (vm.account == null) { BlEmptyState("cloud_off", stringResource(R.string.cloud_offline_title), stringResource(R.string.cloud_offline_body)); return@BlScreen }
        val s = settings ?: return@BlScreen
        if (s.cloudAccount.isEmpty()) { BlAlertBanner(stringResource(R.string.sync_need_account), stringResource(R.string.sync_need_account_body), icon = "cloud") { nav.navigate(S263CloudBackup) }; BlInfoNote(stringResource(R.string.sync_how)); return@BlScreen }
        val open = questions.orEmpty().size
        if (open > 0) BlAlertBanner(stringResource(R.string.sync_questions), stringResource(R.string.sync_questions_count, open), icon = "compare") { nav.navigate(S266SyncQuestions) }
        if ((last as? SyncResult.Failed)?.problem == CloudProblem.RECOVERY_CHANGED) BlAlertBanner(stringResource(R.string.sync_changed), stringResource(R.string.sync_changed_body), icon = "key") { vm.askJoin() }
        BlCard(Modifier.fillMaxWidth()) {
            BlSwitchRow(stringResource(R.string.sync_switch), s.cloudSync, { on -> vm.enable(on) { nav.navigate(S261RecoverySetup) } }, enabled = !busy)
            val l = last; val failed = l as? SyncResult.Failed
            val (text, tone) = when {
                !s.cloudSync -> R.string.sync_off to c.onSurfaceSecondary
                running -> R.string.sync_running to c.onSurface
                failed != null -> when (failed.problem) { CloudProblem.OFFLINE, CloudProblem.BUSY -> R.string.sync_offline to c.warning; CloudProblem.SIGN_IN_NEEDED -> R.string.sync_sign_in to c.error; CloudProblem.STORAGE_FULL -> R.string.sync_full to c.error; CloudProblem.RECOVERY_CHANGED -> R.string.sync_changed to c.error; else -> R.string.sync_failed to c.error }
                (l as? SyncResult.Done)?.let { it.waiting > 0 } == true -> R.string.sync_waiting to c.warning
                open > 0 -> R.string.sync_undecided to c.warning
                pending > 0 -> R.string.sync_pending to c.warning
                s.syncLastAt == 0L -> R.string.sync_never to c.onSurfaceSecondary
                else -> R.string.sync_up_to_date to c.success
            }
            BlOverline(stringResource(R.string.sync_status))
            BlText(if (text == R.string.sync_pending) stringResource(text, pending) else stringResource(text), BlTheme.type.titleMd, color = tone)
            if (failed != null && s.cloudSync && !failed.temporary) BlText(failed.message, BlTheme.type.bodySm, color = c.onSurfaceSecondary)
            if (s.syncLastAt > 0) BlKeyValue(stringResource(R.string.sync_last), IndianFormat.dateTime(s.syncLastAt), mono = false)
        }
        if (busy || running) BlLoading(stringResource(R.string.cloud_working)) else BlButton(stringResource(R.string.sync_now), Modifier.fillMaxWidth(), icon = "compare", enabled = s.cloudSync) { vm.now() }
        BlInfoNote(stringResource(R.string.sync_how))
    }
    if (join) BlConfirmDialog(stringResource(R.string.sync_join_title), stringResource(R.string.sync_join_body), stringResource(R.string.sync_join), onConfirm = { vm.join(secret); secret = "" }, onDismiss = { vm.dismissJoin(); secret = "" },
        icon = "key", destructive = false, confirmEnabled = secret.length >= BackupCrypto.MIN_PASSWORD_LENGTH,
        extraContent = { BlTextField(secret, { secret = it }, label = stringResource(R.string.cloud_secret), keyboardType = KeyboardType.Password, visualTransformation = PasswordVisualTransformation()) })
}

private fun kindText(kind: String) = when (kind) { "DELETED_THERE" -> R.string.kind_deleted_there; "DELETED_HERE" -> R.string.kind_deleted_here; "PARENT_DELETED" -> R.string.kind_parent_deleted; "DUPLICATE" -> R.string.kind_duplicate; else -> R.string.kind_edit }
private fun titleOf(c: SyncConflictEntity) = SyncText.title(c.tableName, SyncText.parse(c.localJson) ?: SyncText.parse(c.remoteJson))

/** 266 — Records that differ between the phones and wait for the owner. */
@Composable
fun SyncQuestionsScreen(nav: NavController, vm: SyncViewModel = hiltViewModel()) {
    val questions by vm.questions.collectAsStateWithLifecycle()
    BlScreen(stringResource(R.string.sync_questions), onBack = { nav.popBackStack() }, loading = questions == null, outline = BlOutline.LIST) {
        val q = questions ?: return@BlScreen
        if (q.isEmpty()) { BlEmptyState("check_circle", stringResource(R.string.questions_empty_title), stringResource(R.string.questions_empty_body)); return@BlScreen }
        BlInfoNote(stringResource(R.string.sync_questions_hint))
        q.forEach { c -> BlListCard(titleOf(c), subtitle = stringResource(kindText(c.kind)), leadingIcon = "compare", onClick = { nav.navigate(S267SyncDecision(c.id)) }) }
    }
}

/** 267 — One record, both versions side by side, and the owner's choice. */
@Composable
fun SyncDecisionScreen(nav: NavController, conflictId: Long, vm: SyncViewModel = hiltViewModel()) {
    val questions by vm.questions.collectAsStateWithLifecycle(); val busy by vm.busy.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }; LaunchedEffect(Unit) { vm.messages.collect { snack.showSnackbar(it) } }
    val c = questions?.firstOrNull { it.id == conflictId }; val colors = BlTheme.colors
    val lines by produceState<List<SyncViewModel.Line>?>(null, c) { value = c?.let { vm.compare(it) } }
    var confirm by remember { mutableStateOf<Decision?>(null) }
    BlScreen(stringResource(R.string.decide_title), subtitle = c?.let(::titleOf), onBack = { nav.popBackStack() }, snackbar = snack, loading = questions == null) {
        if (questions == null) return@BlScreen
        if (c == null) { BlEmptyState("check_circle", stringResource(R.string.questions_empty_title), stringResource(R.string.questions_empty_body)); return@BlScreen }
        BlAlertBanner(stringResource(kindText(c.kind)), stringResource(when (c.kind) { "DELETED_THERE" -> R.string.decide_deleted_there_body; "DELETED_HERE" -> R.string.decide_deleted_here_body; "PARENT_DELETED" -> R.string.decide_parent_deleted_body; "DUPLICATE" -> R.string.decide_duplicate_body; else -> R.string.decide_edit_body }), icon = "compare")
        val both = c.localJson.isNotEmpty() && c.remoteJson.isNotEmpty(); val here = stringResource(R.string.decide_this); val there = stringResource(R.string.decide_other)
        lines?.forEach { l ->
            BlCard(Modifier.fillMaxWidth()) {
                BlOverline(l.label)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(BlSpace.md)) {
                    if (both || c.localJson.isNotEmpty()) Side(here, l.here, Modifier.weight(1f)); if (both || c.localJson.isEmpty()) Side(there, l.there, Modifier.weight(1f))
                }
            }
        }
        if (busy) { BlLoading(stringResource(R.string.cloud_working)); return@BlScreen }
        fun decide(d: Decision) = vm.decide(c.id, d) { nav.popBackStack() }
        @Composable fun choice(text: Int, d: Decision, dangerous: Boolean = false) = BlButton(stringResource(text), Modifier.fillMaxWidth(), style = if (dangerous) BlButtonStyle.OUTLINED else BlButtonStyle.SECONDARY) { if (dangerous) confirm = d else decide(d) }
        when (c.kind) {
            "DELETED_THERE" -> { choice(R.string.keep_everything, Decision.THIS_PHONE); choice(R.string.delete_everywhere, Decision.OTHER_PHONE, dangerous = true) }
            "DELETED_HERE", "PARENT_DELETED" -> { choice(R.string.bring_back, Decision.OTHER_PHONE); choice(R.string.stay_deleted, Decision.THIS_PHONE) }
            else -> { choice(R.string.use_this, Decision.THIS_PHONE); choice(R.string.use_other, Decision.OTHER_PHONE); if (c.kind == "DUPLICATE") choice(R.string.two_bills, Decision.BOTH) }
        }
        confirm?.let { d -> BlConfirmDialog(stringResource(R.string.delete_everywhere), stringResource(R.string.decide_confirm_delete), stringResource(R.string.delete_everywhere), onConfirm = { confirm = null; decide(d) }, onDismiss = { confirm = null }, icon = "delete") }
    }
}

@Composable
private fun Side(who: String, value: String, modifier: Modifier) = androidx.compose.foundation.layout.Column(modifier, verticalArrangement = Arrangement.spacedBy(BlSpace.xs)) {
    BlText(who, BlTheme.type.bodySm, color = BlTheme.colors.onSurfaceSecondary); BlText(value, BlTheme.type.titleMd)
}

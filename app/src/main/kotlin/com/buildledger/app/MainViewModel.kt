package com.buildledger.app

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.viewModelScope
import com.buildledger.core.data.prefs.AppPreferences
import com.buildledger.core.data.prefs.UserPreferencesRepository
import com.buildledger.core.data.repo.ProjectRepository
import com.buildledger.core.database.BuildLedgerDatabase
import com.buildledger.core.security.LockoutPolicy
import com.buildledger.core.security.PinHasher
import com.buildledger.core.security.RelockPolicy
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** App-wide state: preferences (theme, onboarding), and the app-lock state machine. */
@HiltViewModel
class MainViewModel @Inject constructor(
    application: Application,
    private val prefs: UserPreferencesRepository,
    private val projects: ProjectRepository,
    private val sync: com.buildledger.core.backup.CloudSync,
    backup: com.buildledger.core.backup.BackupManager,
    private val db: BuildLedgerDatabase,
) : AndroidViewModel(application) {
    val preferences: StateFlow<AppPreferences?> = prefs.preferences.map<AppPreferences, AppPreferences?> { it }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Whether the records can be opened; null for the moment it takes to find out. No screen is built before, so none can stumble over a database that doesn't open. */
    private val _records = MutableStateFlow<Boolean?>(null)
    val records: StateFlow<Boolean?> = _records.asStateFlow()

    /** A restore has just finished: its comparison (screen 292) opens once. */
    var showRestoreCheck = backup.restoreCheck()?.seen == false

    // Locked until the saved preference says otherwise; the gate in MainActivity also requires appLockEnabled.
    private val _locked = MutableStateFlow(true)
    /** True until the user unlocks (only relevant when app lock is enabled). */
    val locked: StateFlow<Boolean> = _locked.asStateFlow()
    private var backgroundedAt = 0L
    private var externalActivityAt = 0L
    private var unlockedAt = 0L

    /** True when the content must stay hidden: locked, or not known yet. The page that says that the records can't be opened shows nothing of them. */
    val contentHidden: Boolean get() = _records.value != false && preferences.value?.let { it.appLockEnabled && _locked.value } ?: true

    /**
     * Registered once per ViewModel (not per activity instance), so a configuration change doesn't replay ON_START and
     * relock. Added on the main thread (the ViewModel is created by the activity).
     */
    private val processObserver = object : DefaultLifecycleObserver {
        override fun onStop(owner: LifecycleOwner) { onBackground(); syncSoon() }
        override fun onStart(owner: LifecycleOwner) { onForeground(); syncSoon() }
    }

    /** Changes go out when the app is left, others' come in when it is opened. Does nothing unless sync is on. */
    private fun syncSoon() { viewModelScope.launch { runCatching { sync.soon(prefs.current()) } } }

    /** The screen turning off always relocks (no grace period, no result-launch exception). */
    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF && preferences.value?.appLockEnabled == true) _locked.value = true
        }
    }

    init {
        ProcessLifecycleOwner.get().lifecycle.addObserver(processObserver)
        ContextCompat.registerReceiver(application, screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_NOT_EXPORTED)
        viewModelScope.launch {
            val opened = withContext(Dispatchers.IO) { runCatching { db.openHelper.writableDatabase } }; opened.exceptionOrNull()?.let { Log.e("BuildLedger", "The database can't be opened", it) }
            _records.value = opened.isSuccess; if (opened.isSuccess) projects.ensureDefaultCategories()
        }
        viewModelScope.launch {
            var first = true
            prefs.preferences.map { it.appLockEnabled }.distinctUntilChanged().collect { enabled ->
                // At startup the lock follows the saved preference. Turning the lock on while the app is open doesn't lock
                // immediately (the user just set it up); it applies from the next return to the app.
                if (first || !enabled) _locked.value = enabled && first
                first = false
            }
        }
    }

    /** The app started another activity for a result (file picker, camera): returning from it soon doesn't relock. */
    fun onExternalActivity() { externalActivityAt = SystemClock.elapsedRealtime() }

    /** The activity is in front again (after any result was delivered): a later background is a normal one. */
    fun onActivityResumed() { externalActivityAt = 0 }

    fun onBackground() { backgroundedAt = SystemClock.elapsedRealtime() }
    fun onForeground() {
        val now = SystemClock.elapsedRealtime()
        val bgAt = backgroundedAt
        val ext = externalActivityAt
        // Consumed by this return: neither may excuse a later one.
        backgroundedAt = 0
        externalActivityAt = 0
        val p = preferences.value ?: return
        if (p.appLockEnabled && RelockPolicy.shouldRelock(now, bgAt, p.lockAfterSeconds * 1000L, ext, unlockedAt)) _locked.value = true
    }

    override fun onCleared() {
        ProcessLifecycleOwner.get().lifecycle.removeObserver(processObserver)
        runCatching { getApplication<Application>().unregisterReceiver(screenOff) }
        super.onCleared()
    }
    fun unlock() { unlockedAt = SystemClock.elapsedRealtime(); _locked.value = false; viewModelScope.launch { prefs.resetPinFailures() } }

    private fun bootCount(): Int =
        runCatching { Settings.Global.getInt(getApplication<Application>().contentResolver, Settings.Global.BOOT_COUNT) }.getOrDefault(-1)

    /** Remaining lockout in ms. Uses the monotonic clock within the same boot, so changing the wall clock can't skip the wait. */
    private fun remainingLockout(p: AppPreferences, wallNow: Long, elapsedNow: Long, boot: Int): Long {
        if (p.lockedUntil <= 0 && p.lockedUntilElapsed <= 0) return 0
        if (boot >= 0 && p.lockBootCount == boot && p.lockedUntilElapsed > 0) return (p.lockedUntilElapsed - elapsedNow).coerceAtLeast(0)
        // After a reboot fall back to the wall clock; if it reads earlier than the failure itself, the clock was moved: stay locked.
        val maxWait = LockoutPolicy.lockoutMillis(Int.MAX_VALUE)
        if (wallNow < p.lockedUntil - maxWait) return maxWait
        return (p.lockedUntil - wallNow).coerceAtLeast(0)
    }

    /** Verifies the PIN with retry limits; returns an error message or null on success. */
    fun verifyPin(pin: String, onResult: (String?) -> Unit) = viewModelScope.launch {
        val p = prefs.current()
        val now = System.currentTimeMillis()
        val elapsed = SystemClock.elapsedRealtime()
        val boot = bootCount()
        val remaining = remainingLockout(p, now, elapsed, boot)
        if (remaining > 0) { onResult("Too many attempts. Try again in ${remaining / 1000 + 1} s or use your device lock."); return@launch }
        // PBKDF2 is deliberately slow: keep it off the main thread.
        val ok = p.pinHash.isNotEmpty() && withContext(Dispatchers.Default) { PinHasher.verify(pin, p.pinHash) }
        if (ok) { if (p.pinLength != pin.length) prefs.setPinLength(pin.length); unlock(); onResult(null) }
        else {
            val attempts = p.failedPinAttempts + 1
            val wait = LockoutPolicy.lockoutMillis(attempts)
            if (wait > 0) prefs.recordPinFailure(attempts, now + wait, elapsed + wait, boot) else prefs.recordPinFailure(attempts, 0)
            onResult(if (wait > 0) "Incorrect PIN. Locked for ${wait / 1000} s." else "Incorrect PIN. ${LockoutPolicy.FREE_ATTEMPTS - attempts} attempts left.")
        }
    }

}

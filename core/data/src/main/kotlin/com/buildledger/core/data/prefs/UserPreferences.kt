package com.buildledger.core.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.buildledger.core.model.ThemePreference
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(PreferencesFile.NAME)

data class AppPreferences(
    val onboardingComplete: Boolean = false,
    val activeProjectId: Long = 0,
    val theme: ThemePreference = ThemePreference.SYSTEM,
    val dotMatrixNumbers: Boolean = true,
    val language: String = "en-IN",
    val lengthUnit: String = "ft",
    val compactAmounts: Boolean = false,
    val showPaise: Boolean = false,
    val dateFormat: String = "DD/MM/YYYY",
    val appLockEnabled: Boolean = false,
    val biometricEnabled: Boolean = true,
    val pinHash: String = "",
    /** How many digits the PIN has: the lock shows as many dots and opens with the last one. 0 for a PIN of an earlier version, until it has been used once. */
    val pinLength: Int = 0,
    val failedPinAttempts: Int = 0,
    val lockedUntil: Long = 0,
    /** Same lockout end on the monotonic clock (SystemClock.elapsedRealtime), valid only while [lockBootCount] matches. */
    val lockedUntilElapsed: Long = 0,
    val lockBootCount: Int = -1,
    val lockAfterSeconds: Int = 0,
    val notifyReminders: Boolean = true,
    val notifyLowStock: Boolean = true,
    val notifyDues: Boolean = true,
    val notifyDailyAttendance: Boolean = false,
    val dailyAttendanceHour: Int = 19,
    val lastBackupAt: Long = 0,
    val wastageDefaultsJson: String = "",
    val ratePresetsJson: String = "",
    /** Unit for bulk sand / aggregate shown next to calculator results: "cft", "brass" or "m3" (screen 110). */
    val bulkUnit: String = "cft",
    val autoBackup: Boolean = false,
    /** Folder chosen with the system picker (tree URI). */
    val autoBackupFolder: String = "",
    val autoBackupDays: Int = 1,
    val autoBackupKeep: Int = 7,
    val autoBackupChargingOnly: Boolean = false,
    /** Position in the change log at the last good automatic backup: nothing new since then, nothing to back up. */
    val autoBackupSeq: Long = -1,
    val cloudBackup: Boolean = false,
    val cloudWifiOnly: Boolean = true,
    /** The connected account, for display (an e-mail address). It stays on this phone and in no backup. */
    val cloudAccount: String = "",
    /** Position in the change log at the last good cloud backup. */
    val cloudSeq: Long = -1,
    val cloudLastAt: Long = 0,
    val cloudSync: Boolean = false,
    val syncLastAt: Long = 0,
    /** Fewer choices, larger buttons, one question at a time. The records are the same in both modes. */
    val simpleMode: Boolean = false,
    /** Percent, on top of Android's own font size. */
    val textScale: Int = 100,
    val highContrast: Boolean = false,
    val reduceMotion: Boolean = false,
    /** Notices say only that there is something, never what. */
    val notifyPrivately: Boolean = false,
    /** A microphone in text fields; recognition on this phone only. */
    val voiceEntry: Boolean = false,
)

/** App settings in Jetpack DataStore (local only; excluded from Android cloud backup). */
@Singleton
class UserPreferencesRepository(private val store: DataStore<Preferences>) {
    @Inject constructor(@ApplicationContext context: Context) : this(context.dataStore)

    private object K {
        val onboarding = booleanPreferencesKey("onboarding_complete")
        val activeProject = longPreferencesKey("active_project_id")
        val theme = stringPreferencesKey("theme")
        val dotMatrix = booleanPreferencesKey("dot_matrix")
        val language = stringPreferencesKey("language")
        val lengthUnit = stringPreferencesKey("length_unit")
        val compact = booleanPreferencesKey("compact_amounts")
        val showPaise = booleanPreferencesKey("show_paise")
        val dateFormat = stringPreferencesKey("date_format")
        val lock = booleanPreferencesKey("app_lock")
        val biometric = booleanPreferencesKey("biometric")
        val pinHash = stringPreferencesKey("pin_hash")
        val pinLength = intPreferencesKey("pin_length")
        val failed = intPreferencesKey("failed_pin")
        val lockedUntil = longPreferencesKey("locked_until")
        val lockedUntilElapsed = longPreferencesKey("locked_until_elapsed")
        val lockBoot = intPreferencesKey("lock_boot_count")
        val lockAfter = intPreferencesKey("lock_after_seconds")
        val nReminders = booleanPreferencesKey("notify_reminders")
        val nLowStock = booleanPreferencesKey("notify_low_stock")
        val nDues = booleanPreferencesKey("notify_dues")
        val nAttendance = booleanPreferencesKey("notify_attendance")
        val attendanceHour = intPreferencesKey("attendance_hour")
        val lastBackup = longPreferencesKey("last_backup")
        val wastage = stringPreferencesKey("wastage_defaults")
        val presets = stringPreferencesKey("rate_presets")
        val bulkUnit = stringPreferencesKey("bulk_unit")
        val autoBackup = booleanPreferencesKey("auto_backup")
        val autoFolder = stringPreferencesKey("auto_backup_folder")
        val autoDays = intPreferencesKey("auto_backup_days")
        val autoKeep = intPreferencesKey("auto_backup_keep")
        val autoCharging = booleanPreferencesKey("auto_backup_charging")
        val autoSeq = longPreferencesKey("auto_backup_seq")
        val cloud = booleanPreferencesKey("cloud_backup")
        val cloudWifi = booleanPreferencesKey("cloud_wifi_only")
        val cloudAccount = stringPreferencesKey("cloud_account")
        val cloudSeq = longPreferencesKey("cloud_seq")
        val cloudLast = longPreferencesKey("cloud_last")
        val cloudSync = booleanPreferencesKey("cloud_sync")
        val syncLast = longPreferencesKey("sync_last")
        val simple = booleanPreferencesKey("simple_mode")
        val textScale = intPreferencesKey("text_scale")
        val contrast = booleanPreferencesKey("high_contrast")
        val stillness = booleanPreferencesKey("reduce_motion")
        val privately = booleanPreferencesKey("notify_privately")
        val voice = booleanPreferencesKey("voice_entry")
    }

    val preferences: Flow<AppPreferences> = store.data.map { p ->
        AppPreferences(
            onboardingComplete = p[K.onboarding] ?: false,
            activeProjectId = p[K.activeProject] ?: 0,
            theme = p[K.theme]?.let { runCatching { ThemePreference.valueOf(it) }.getOrNull() } ?: ThemePreference.SYSTEM,
            dotMatrixNumbers = p[K.dotMatrix] ?: true,
            language = p[K.language] ?: "en-IN",
            lengthUnit = p[K.lengthUnit] ?: "ft",
            compactAmounts = p[K.compact] ?: false,
            showPaise = p[K.showPaise] ?: false,
            dateFormat = p[K.dateFormat] ?: "DD/MM/YYYY",
            appLockEnabled = p[K.lock] ?: false,
            biometricEnabled = p[K.biometric] ?: true,
            pinHash = p[K.pinHash] ?: "", pinLength = p[K.pinLength] ?: 0,
            failedPinAttempts = p[K.failed] ?: 0,
            lockedUntil = p[K.lockedUntil] ?: 0,
            lockedUntilElapsed = p[K.lockedUntilElapsed] ?: 0,
            lockBootCount = p[K.lockBoot] ?: -1,
            lockAfterSeconds = p[K.lockAfter] ?: 0,
            notifyReminders = p[K.nReminders] ?: true,
            notifyLowStock = p[K.nLowStock] ?: true,
            notifyDues = p[K.nDues] ?: true,
            notifyDailyAttendance = p[K.nAttendance] ?: false,
            dailyAttendanceHour = p[K.attendanceHour] ?: 19,
            lastBackupAt = p[K.lastBackup] ?: 0,
            wastageDefaultsJson = p[K.wastage] ?: "",
            ratePresetsJson = p[K.presets] ?: "",
            bulkUnit = p[K.bulkUnit] ?: "cft",
            autoBackup = p[K.autoBackup] ?: false, autoBackupFolder = p[K.autoFolder] ?: "", autoBackupDays = p[K.autoDays] ?: 1, autoBackupKeep = p[K.autoKeep] ?: 7,
            autoBackupChargingOnly = p[K.autoCharging] ?: false, autoBackupSeq = p[K.autoSeq] ?: -1,
            cloudBackup = p[K.cloud] ?: false, cloudWifiOnly = p[K.cloudWifi] ?: true, cloudAccount = p[K.cloudAccount] ?: "", cloudSeq = p[K.cloudSeq] ?: -1, cloudLastAt = p[K.cloudLast] ?: 0,
            cloudSync = p[K.cloudSync] ?: false, syncLastAt = p[K.syncLast] ?: 0,
            simpleMode = p[K.simple] ?: false, textScale = (p[K.textScale] ?: 100).coerceIn(100, 150), highContrast = p[K.contrast] ?: false, reduceMotion = p[K.stillness] ?: false, notifyPrivately = p[K.privately] ?: false, voiceEntry = p[K.voice] ?: false,
        )
    }

    suspend fun current(): AppPreferences = preferences.first()

    suspend fun setOnboardingComplete(v: Boolean = true) = edit { it[K.onboarding] = v }
    suspend fun setActiveProject(id: Long) = edit { it[K.activeProject] = id }
    suspend fun setTheme(t: ThemePreference) = edit { it[K.theme] = t.name }
    suspend fun setDotMatrix(v: Boolean) = edit { it[K.dotMatrix] = v }
    suspend fun setLanguage(v: String) = edit { it[K.language] = v }
    suspend fun setLengthUnit(v: String) = edit { it[K.lengthUnit] = v }
    suspend fun setCompactAmounts(v: Boolean) = edit { it[K.compact] = v }
    suspend fun setShowPaise(v: Boolean) = edit { it[K.showPaise] = v }
    suspend fun setDateFormat(v: String) = edit { it[K.dateFormat] = v }
    suspend fun setAppLock(enabled: Boolean, pinHash: String? = null, pinLength: Int = 0) = edit {
        it[K.lock] = enabled
        if (pinHash != null) { it[K.pinHash] = pinHash; it[K.pinLength] = pinLength }
        if (!enabled) { it[K.pinHash] = ""; it[K.pinLength] = 0; it[K.failed] = 0; it[K.lockedUntil] = 0; it[K.lockedUntilElapsed] = 0; it[K.lockBoot] = -1 }
    }
    suspend fun setPinLength(digits: Int) = edit { it[K.pinLength] = digits }
    suspend fun setBiometric(v: Boolean) = edit { it[K.biometric] = v }
    suspend fun setLockAfter(seconds: Int) = edit { it[K.lockAfter] = seconds }
    suspend fun recordPinFailure(attempts: Int, lockedUntil: Long, lockedUntilElapsed: Long = 0, bootCount: Int = -1) = edit {
        it[K.failed] = attempts; it[K.lockedUntil] = lockedUntil; it[K.lockedUntilElapsed] = lockedUntilElapsed; it[K.lockBoot] = bootCount
    }
    suspend fun resetPinFailures() = edit { it[K.failed] = 0; it[K.lockedUntil] = 0; it[K.lockedUntilElapsed] = 0; it[K.lockBoot] = -1 }
    suspend fun setNotifications(reminders: Boolean? = null, lowStock: Boolean? = null, dues: Boolean? = null, attendance: Boolean? = null, hour: Int? = null) = edit {
        reminders?.let { v -> it[K.nReminders] = v }; lowStock?.let { v -> it[K.nLowStock] = v }
        dues?.let { v -> it[K.nDues] = v }; attendance?.let { v -> it[K.nAttendance] = v }; hour?.let { v -> it[K.attendanceHour] = v }
    }
    suspend fun setLastBackup(at: Long) = edit { it[K.lastBackup] = at }
    suspend fun setWastageDefaults(json: String) = edit { it[K.wastage] = json }
    suspend fun setRatePresets(json: String) = edit { it[K.presets] = json }
    suspend fun setAutoBackup(enabled: Boolean? = null, folder: String? = null, days: Int? = null, keep: Int? = null, chargingOnly: Boolean? = null, seq: Long? = null) = edit {
        enabled?.let { v -> it[K.autoBackup] = v }; folder?.let { v -> it[K.autoFolder] = v }; days?.let { v -> it[K.autoDays] = v }
        keep?.let { v -> it[K.autoKeep] = v }; chargingOnly?.let { v -> it[K.autoCharging] = v }; seq?.let { v -> it[K.autoSeq] = v }
    }
    suspend fun setCloud(enabled: Boolean? = null, wifiOnly: Boolean? = null, seq: Long? = null, lastAt: Long? = null) = edit {
        enabled?.let { v -> it[K.cloud] = v }; wifiOnly?.let { v -> it[K.cloudWifi] = v }; seq?.let { v -> it[K.cloudSeq] = v }; lastAt?.let { v -> it[K.cloudLast] = v }
    }
    /** Another account holds none of this phone's backups yet, so the next one is complete. Empty = signed out. */
    suspend fun setCloudAccount(v: String) = edit { if (it[K.cloudAccount] != v) { it[K.cloudSeq] = -1L; it[K.cloudLast] = 0L }; it[K.cloudAccount] = v; if (v.isEmpty()) { it[K.cloud] = false; it[K.cloudSync] = false } }
    suspend fun setSync(enabled: Boolean? = null, lastAt: Long? = null) = edit { enabled?.let { v -> it[K.cloudSync] = v }; lastAt?.let { v -> it[K.syncLast] = v } }
    suspend fun setVoiceEntry(v: Boolean) = edit { it[K.voice] = v }
    suspend fun setNotifyPrivately(v: Boolean) = edit { it[K.privately] = v }
    suspend fun setEase(simple: Boolean? = null, textScale: Int? = null, highContrast: Boolean? = null, reduceMotion: Boolean? = null) = edit {
        simple?.let { v -> it[K.simple] = v }; textScale?.let { v -> it[K.textScale] = v }; highContrast?.let { v -> it[K.contrast] = v }; reduceMotion?.let { v -> it[K.stillness] = v }
    }
    suspend fun setBulkUnit(v: String) = edit { it[K.bulkUnit] = v }

    /** Snapshot of all preferences for backup; written back by [PreferencesFile.merge]. Security values are excluded. */
    suspend fun exportAll(): Map<String, String> = store.data.first().asMap()
        .filterKeys { it.name !in PreferencesFile.SECURITY_KEYS && it.name !in PreferencesFile.NOT_CARRIED }
        .map { (k, v) -> k.name to "${typeTag(v)}:$v" }.toMap()

    suspend fun clearAll() = store.edit { it.clear() }


    private fun typeTag(v: Any) = when (v) { is Boolean -> "b"; is Int -> "i"; is Long -> "l"; else -> "s" }
    private suspend fun edit(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) { store.edit(block) }
}

package com.buildledger.core.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.io.File

/**
 * The settings file on disk. A backup restore replaces it together with the database, before DataStore opens it, so records
 * and settings always change (or roll back) as one.
 */
object PreferencesFile {
    const val NAME = "buildledger_prefs"
    private const val EXTENSION = ".preferences_pb"

    /** This device's app lock, PIN hash and lockout: never exported, and never set by a backup. */
    internal val SECURITY_KEYS = setOf(
        // Automatic backup belongs to this phone too: its folder permission doesn't exist elsewhere.
        "auto_backup", "auto_backup_folder", "auto_backup_days", "auto_backup_keep", "auto_backup_charging", "auto_backup_seq",
        "cloud_backup", "cloud_wifi_only", "cloud_account", "cloud_seq", "cloud_last",
        "pin_hash", "pin_length", "failed_pin", "locked_until", "locked_until_elapsed", "lock_boot_count", "app_lock")

    /**
     * In no backup, and off after a restore: the owner went back to earlier records on purpose, and sync would at once bring the later ones again.
     */
    internal val NOT_CARRIED = setOf("cloud_sync", "sync_last")

    fun of(context: Context) = File(context.filesDir, "datastore/$NAME$EXTENSION")

    /**
     * Writes [dest]: the settings of a [backup] (see [UserPreferencesRepository.exportAll]) plus the security keys of the
     * [live] file. Settings the backup doesn't have return to their defaults. [live] is only read. Throws if it is unreadable.
     */
    fun merge(live: File, backup: Map<String, String>, dest: File) = runBlocking {
        val security = if (!live.exists()) emptyMap() else {
            // DataStore allows one instance per path: read a copy, so the live path stays free.
            val copy = File(dest.parentFile, "live$EXTENSION")
            try { live.copyTo(copy, overwrite = true); withStore(copy) { it.data.first().asMap() } } finally { copy.delete() }
        }.filterKeys { it.name in SECURITY_KEYS }
        withStore(dest) { store ->
            store.edit { p ->
                p.clear()
                security.forEach { (k, v) -> @Suppress("UNCHECKED_CAST") p.set(k as Preferences.Key<Any>, v) }
                backup.filterKeys { it !in SECURITY_KEYS && it !in NOT_CARRIED }.forEach { (name, tagged) ->
                    val v = tagged.substringAfter(':')
                    when (tagged.substringBefore(':')) {
                        "b" -> p[booleanPreferencesKey(name)] = v.toBoolean()
                        "i" -> v.toIntOrNull()?.let { p[intPreferencesKey(name)] = it }
                        "l" -> v.toLongOrNull()?.let { p[longPreferencesKey(name)] = it }
                        else -> p[stringPreferencesKey(name)] = v
                    }
                }
            }
        }
        Unit
    }

    private suspend fun <T> withStore(file: File, block: suspend (DataStore<Preferences>) -> T): T {
        val job = Job()
        return try { block(PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) { file }) } finally { job.cancelAndJoin() }
    }
}

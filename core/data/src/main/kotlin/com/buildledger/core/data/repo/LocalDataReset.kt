package com.buildledger.core.data.repo

import android.content.Context
import androidx.work.WorkManager
import com.buildledger.core.data.files.FileStore
import com.buildledger.core.data.prefs.UserPreferencesRepository
import com.buildledger.core.data.reminders.ReminderScheduler
import com.buildledger.core.data.sync.DeviceId
import com.buildledger.core.database.BuildLedgerDatabase
import com.buildledger.core.database.SyncSchema
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Screen 259 — erases everything BuildLedger stores on this phone: every table, attachments, thumbnails, cached exports,
 * scheduled reminders and daily alerts, and preferences (the app returns to onboarding). Encrypted backup files the user
 * saved elsewhere are not touched. Irreversible; the UI requires a typed confirmation.
 */
@Singleton
class LocalDataReset @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: BuildLedgerDatabase,
    private val files: FileStore,
    private val prefs: UserPreferencesRepository,
    private val scheduler: ReminderScheduler,
) {
    suspend fun resetAll() = withContext(Dispatchers.IO) {
        db.siteDao().pendingReminders().forEach { scheduler.cancel(it.id) }
        WorkManager.getInstance(context).cancelAllWork()
        db.clearAllTables()
        // Emptying the tables left tombstones: an emptied phone must not ask others to delete the same data.
        db.openHelper.writableDatabase.let { SyncSchema.forgetEverything(it); DeviceId.renew(context); SyncSchema.onOpen(it, DeviceId.get(context)) }
        files.deleteEverything()
        com.buildledger.core.security.RecoveryVault.get(context).forget()
        prefs.clearAll()
    }

    /** Size of the encrypted database files (screen 257). */
    fun databaseBytes(): Long = listOf("", "-wal", "-shm", "-journal").sumOf { File(context.getDatabasePath(BuildLedgerDatabase.NAME).path + it).takeIf(File::exists)?.length() ?: 0L }
}

package com.buildledger.core.backup

import android.content.Context
import com.buildledger.core.data.files.FileStore
import com.buildledger.core.data.prefs.PreferencesFile
import com.buildledger.core.database.BuildLedgerDatabase
import java.io.File

/**
 * Crash-safe second phase of a backup restore (screen 254), bound to the app's own files.
 *
 * 1. [BackupManager.restore] only *stages* a verified backup (re-encrypted database, attachments, settings) in
 *    `noBackupFilesDir/restore/staged` and writes a journal. The live data is not touched; the app then restarts.
 * 2. [recover] runs at the start of `Application.onCreate`, before Hilt, Room or DataStore can open anything, and swaps the
 *    database, attachments and settings file in as one unit ([RestoreSwap]), or rolls all of them back.
 * 3. [BackupManager.confirmPendingRestore] deletes the previous data once the restored database has answered a query. If it
 *    can't be opened, the next start puts the previous data and settings back.
 */
object RestoreJournal {
    /** True when the original data couldn't be put back yet; the activity then shows only a retry screen. */
    @Volatile var blocked: Boolean = false
        private set

    internal fun swap(context: Context) = RestoreSwap(
        RestorePaths(context.noBackupFilesDir, context.getDatabasePath(BuildLedgerDatabase.NAME), File(context.filesDir, FileStore.ROOT), PreferencesFile.of(context)),
        mergePreferences = PreferencesFile::merge,
    )

    /** Call before `super.onCreate()` of the Application. Never throws. */
    fun recover(context: Context) { blocked = !swap(context).recover() }

    /** Restored data is in place but not confirmed yet. */
    fun isPending(context: Context): Boolean = swap(context).isSwapped()

    /** Why the last restore was rolled back, or null. */
    fun lastFailure(context: Context): String? = swap(context).lastFailure()
    fun clearFailure(context: Context) = swap(context).clearFailure()
}

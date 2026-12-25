package com.buildledger.app

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.buildledger.core.backup.BackupManager
import com.buildledger.core.backup.RestoreJournal
import com.buildledger.core.common.ApplicationScope
import com.buildledger.core.data.prefs.UserPreferencesRepository
import com.buildledger.core.data.reminders.DailyAlerts
import com.buildledger.core.data.repo.ReminderRepository
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import javax.inject.Inject

@HiltAndroidApp
class BuildLedgerApp : Application(), Configuration.Provider {
    @Inject lateinit var workerFactory: HiltWorkerFactory
    @Inject lateinit var prefs: UserPreferencesRepository
    @Inject lateinit var reminders: ReminderRepository
    @Inject @ApplicationScope lateinit var scope: CoroutineScope
    @Inject lateinit var backup: BackupManager
    @Inject lateinit var autoBackup: com.buildledger.core.backup.AutoBackup
    @Inject lateinit var cloudBackup: com.buildledger.core.backup.CloudBackup
    @Inject lateinit var cloudSync: com.buildledger.core.backup.CloudSync
    @Inject lateinit var files: com.buildledger.core.data.files.FileStore
    override val workManagerConfiguration: Configuration get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

    override fun onCreate() {
        // A staged backup restore is swapped in, settings included (or an interrupted one rolled back), and leftover plaintext staging is deleted
        // here, before Hilt injection: nothing can have opened the database yet. Plain java.io, no DI.
        RestoreJournal.recover(this)
        super.onCreate()
        // The original data couldn't be put back yet: MainActivity offers a retry; nothing may use what is in place.
        if (RestoreJournal.blocked) return
        // Once per restore: confirmed before any screen opens, so nothing can be entered into data that may be rolled back.
        if (RestoreJournal.isPending(this)) runBlocking { runCatching { backup.confirmPendingRestore() } }
        // Daily on-device checks (screen 251) follow the saved preferences; nothing runs until onboarding is complete.
        scope.launch {
            // Photos and documents stored by 1.0.0 are plain files: encrypt them once. Reading works before, during and after.
            runCatching { files.encryptExisting() }
            runCatching { backup.rebuildThumbnailsIfNeeded() }
            val p = prefs.current()
            if (p.onboardingComplete) DailyAlerts.update(this@BuildLedgerApp, p.notifyDailyAttendance, p.dailyAttendanceHour, p.notifyLowStock)
            // Alarms are cancelled before a restore swaps the database and lost when the app is updated or force-stopped:
            // reschedule pending reminders (or cancel them all while "Reminder alarms" is off) on every start.
            runCatching { reminders.rescheduleAll() }
            runCatching { autoBackup.schedule(p) }
            runCatching { cloudBackup.schedule(p); cloudSync.schedule(p) }
        }
    }
}

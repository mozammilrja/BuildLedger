package com.buildledger.core.backup

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.buildledger.core.common.TimeSource
import com.buildledger.core.data.prefs.AppPreferences
import com.buildledger.core.data.prefs.UserPreferencesRepository
import com.buildledger.core.data.reminders.ReminderScheduler
import com.buildledger.core.data.reminders.publicNotification
import com.buildledger.core.database.dao.SyncDao
import com.buildledger.core.database.entity.BackupHistoryEntity
import com.buildledger.core.security.RecoveryVault
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** Where backups go. The system folder picker in the app; a plain folder in tests; later also cloud storage. */
interface BackupPlace {
    /** A new, empty file. Throws if the place is gone or can't be written. */
    fun create(name: String): Uri
    fun size(file: Uri): Long
    fun delete(file: Uri): Boolean
}

class FolderPlace(private val context: Context, private val tree: Uri) : BackupPlace {
    override fun create(name: String): Uri {
        val held = context.contentResolver.persistedUriPermissions.any { it.uri == tree && it.isWritePermission }
        check(held) { GONE }
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        return runCatching { DocumentsContract.createDocument(context.contentResolver, parent, BackupManager.MIME, name) }.getOrNull() ?: throw IllegalStateException(GONE)
    }
    override fun size(file: Uri) = context.contentResolver.openAssetFileDescriptor(file, "r")?.use { it.length } ?: 0L
    override fun delete(file: Uri) = DocumentsContract.deleteDocument(context.contentResolver, file)
    private companion object { const val GONE = "The backup folder can't be used any more. Choose it again." }
}

sealed interface AutoBackupResult {
    data class Done(val fileName: String, val removed: Int) : AutoBackupResult
    /** Nothing changed since the last good automatic backup. */
    data object NothingNew : AutoBackupResult
    data class Failed(val message: String) : AutoBackupResult
}

/**
 * Makes one backup without asking for a password, using the recovery vault. It counts only after the finished file was read back completely and every
 * checksum matched. Older automatic backups are removed only after a new good one exists; files the owner made by hand are never touched.
 */
@Singleton
class AutoBackup @Inject constructor(
    @ApplicationContext private val context: Context,
    private val backups: BackupManager,
    private val prefs: UserPreferencesRepository,
    private val dao: SyncDao,
    private val time: TimeSource,
) {
    private val version by lazy { runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?" }

    suspend fun run(place: BackupPlace? = null, vault: RecoveryVault = RecoveryVault.get(context), onlyIfChanged: Boolean = true): AutoBackupResult {
        val p = prefs.current(); val started = time.nowMillis()
        // Read before the backup: a change made meanwhile is then still "new" next time.
        val position = dao.changePosition()
        if (onlyIfChanged && position == p.autoBackupSeq && dao.keptAutomatic().isNotEmpty()) return AutoBackupResult.NothingNew
        val name = "BuildLedger_" + NAME.format(Instant.ofEpochMilli(started).atZone(time.zone())) + ".blbak"
        suspend fun failed(message: String, uri: Uri?): AutoBackupResult {
            dao.insertBackup(BackupHistoryEntity(startedAt = started, automatic = true, fileName = name, uri = uri?.toString().orEmpty(), error = message.take(300)))
            return AutoBackupResult.Failed(message)
        }
        val open = runCatching { vault.load() }.getOrNull() ?: return failed("Recovery isn't set up. Set a recovery password first.", null)
        val target: BackupPlace; val file: Uri
        try {
            target = place ?: FolderPlace(context, Uri.parse(p.autoBackupFolder.ifEmpty { return failed("No backup folder is chosen.", null) }))
            file = target.create(name)
        } catch (e: Exception) { return failed(e.message ?: "The backup folder can't be used.", null) }
        val made = backups.createBackup(file, open, version).getOrElse { runCatching { target.delete(file) }; return failed("The backup couldn't be written: ${it.message ?: it.javaClass.simpleName}", null) }
        backups.verify(file, open).getOrElse { runCatching { target.delete(file) }; return failed("The finished backup didn't pass its check and was removed: ${it.message}", null) }
        dao.insertBackup(BackupHistoryEntity(startedAt = started, automatic = true, fileName = name, uri = file.toString(), sizeBytes = runCatching { target.size(file) }.getOrDefault(0),
            projectCount = made.projectCount, fileCount = made.attachmentCount, verified = true))
        prefs.setAutoBackup(seq = position)
        var removed = 0
        dao.keptAutomatic().drop(p.autoBackupKeep.coerceAtLeast(1)).forEach { old ->
            // Moved or deleted by the owner, or in a folder used before: then it is no longer ours to manage.
            if (runCatching { target.delete(Uri.parse(old.uri)) }.getOrDefault(false)) removed++
            dao.markBackupRemoved(old.id, time.nowMillis())
        }
        return AutoBackupResult.Done(name, removed)
    }

    /** Matches the schedule to the settings; safe to call at every start. */
    fun schedule(p: AppPreferences) {
        val wm = WorkManager.getInstance(context)
        if (!p.autoBackup || p.autoBackupFolder.isEmpty()) { wm.cancelUniqueWork(WORK); return }
        wm.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.UPDATE, PeriodicWorkRequestBuilder<AutoBackupWorker>(p.autoBackupDays.coerceIn(1, 30).toLong(), TimeUnit.DAYS)
            .setConstraints(Constraints.Builder().setRequiresCharging(p.autoBackupChargingOnly).setRequiresBatteryNotLow(true).setRequiresStorageNotLow(true).build()).build())
    }

    companion object {
        const val WORK = "automatic_backup"
        private val NAME = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss")
    }
}

@HiltWorker
class AutoBackupWorker @AssistedInject constructor(@Assisted context: Context, @Assisted params: WorkerParameters, private val auto: AutoBackup, private val prefs: UserPreferencesRepository) :
    CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        if (!prefs.current().autoBackup) return Result.success()
        return when (val r = auto.run()) {
            is AutoBackupResult.Failed -> if (runAttemptCount < 2) Result.retry() else { notifyBackupFailed(applicationContext, "Automatic backup failed", r.message, 9_001); Result.success() } // success: the next regular run stays scheduled
            else -> Result.success()
        }
    }
}

/** One notice for a backup the owner has to know about. */
@android.annotation.SuppressLint("MissingPermission") // canPost has asked
internal fun notifyBackupFailed(ctx: Context, title: String, message: String, id: Int) {
    if (!ReminderScheduler.canPost(ctx)) return
    ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(CHANNEL, "Backup problems", NotificationManager.IMPORTANCE_DEFAULT).apply { description = "Tells you when an automatic backup didn't work" })
    val open = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)
    NotificationManagerCompat.from(ctx).notify(id, NotificationCompat.Builder(ctx, CHANNEL).setSmallIcon(android.R.drawable.stat_notify_error).setContentTitle(title).setContentText(message)
        .setStyle(NotificationCompat.BigTextStyle().bigText(message)).setAutoCancel(true).setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(publicNotification(ctx, CHANNEL))
        .setContentIntent(PendingIntent.getActivity(ctx, id, open, PendingIntent.FLAG_IMMUTABLE)).build())
}
private const val CHANNEL = "backup_problems"

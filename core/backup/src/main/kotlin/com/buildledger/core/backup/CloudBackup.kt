package com.buildledger.core.backup

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.net.Uri
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.buildledger.core.cloud.CloudException
import com.buildledger.core.cloud.CloudFile
import com.buildledger.core.cloud.CloudProblem
import com.buildledger.core.cloud.CloudStore
import com.buildledger.core.common.TimeSource
import com.buildledger.core.data.files.FileStore
import com.buildledger.core.data.prefs.AppPreferences
import com.buildledger.core.data.prefs.UserPreferencesRepository
import com.buildledger.core.data.sync.DeviceId
import com.buildledger.core.database.dao.SyncDao
import com.buildledger.core.database.entity.BackupHistoryEntity
import com.buildledger.core.security.CloudKeys
import com.buildledger.core.security.RecoveryVault
import dagger.BindsOptionalOf
import dagger.Module
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Optional
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** The owner's cloud account. Only the build with Google libraries has one; the offline build has no such thing and no network permission. */
interface CloudAccount {
    /** "Google Drive" */
    val service: String
    /** Null when it can be used, else why not (for example a build without the project's client id). */
    val unavailable: String?
    /** Lets the owner choose an account and agree to the hidden app folder; [ask] shows the service's own dialog. Returns the account's name. */
    suspend fun connect(activity: Activity, ask: suspend (IntentSender) -> Intent?): Result<String>
    /** Signs out on this phone. Nothing is deleted, here or there. */
    suspend fun disconnect()
    fun store(): CloudStore
}

@Module
@InstallIn(SingletonComponent::class)
internal abstract class CloudModule { @BindsOptionalOf abstract fun account(): CloudAccount }

sealed interface CloudBackupResult {
    data class Done(val uploadedFiles: Int, val uploadedBytes: Long) : CloudBackupResult
    data object NothingNew : CloudBackupResult
    data class Failed(val problem: CloudProblem, val message: String) : CloudBackupResult { val temporary get() = problem == CloudProblem.OFFLINE || problem == CloudProblem.BUSY }
}

/** A complete backup in the cloud. */
data class CloudSnapshot(val file: CloudFile, val vaultId: String, val device: String, val createdAt: Long, val thisPhone: Boolean)

/**
 * Encrypted backups in the owner's own cloud storage.
 *
 * ```
 * v1/<vault>/file/<id>               one photo or document, uploaded once
 * v1/<vault>/snap/<time>-<device>    database, settings and the list of files, written last
 * ```
 * A snapshot appears only after every file it needs is stored, so whatever is listed can be restored. An interrupted backup leaves files that the next
 * one finds and uses. Names and contents are encrypted with the recovery vault: the storage service can read neither.
 */
@Singleton
class CloudBackup @Inject constructor(
    @ApplicationContext private val context: Context,
    private val backups: BackupManager,
    private val files: FileStore,
    private val prefs: UserPreferencesRepository,
    private val dao: SyncDao,
    private val time: TimeSource,
    private val engine: com.buildledger.core.data.sync.SyncEngine,
) {
    private val mutex = VaultMover.oneAtATime
    private val _progress = MutableStateFlow<String?>(null)
    /** What is going on right now, or null. */
    val progress = _progress.asStateFlow()
    private val version by lazy { runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?" }
    private val work get() = File(context.cacheDir, "cloud").apply { mkdirs() }

    suspend fun run(store: CloudStore, vault: RecoveryVault = RecoveryVault.get(context), onlyIfChanged: Boolean = true): CloudBackupResult = mutex.withLock { withContext(Dispatchers.IO) {
        val started = time.nowMillis(); val position = dao.changePosition(); val device = DeviceId.get(context).take(8)
        if (onlyIfChanged && position == prefs.current().cloudSeq) return@withContext CloudBackupResult.NothingNew
        val dir = File(work, "up").apply { deleteRecursively(); mkdirs() }
        try {
            _progress.value = "Preparing the backup…"
            val open = VaultMover(context, store, vault).ready()
            val keys = CloudKeys(open.master); val root = "$VERSION/${keys.vaultId}"
            val snapshot = File(dir, "snapshot"); val manifest = backups.createSnapshot(snapshot, open, version).getOrThrow()
            val stored = store.list("$root/file/").mapTo(HashSet()) { it.name.substringAfterLast('/') }
            val wanted = manifest.external.values.mapTo(HashSet()) { keys.fileId(it) }; stored -= CloudCleanup.rescue(store, root, wanted)
            // Local names stay behind: the cloud only gets the id.
            val missing = manifest.external.entries.distinctBy { it.value }.filter { keys.fileId(it.value) !in stored }
            var bytes = 0L
            missing.forEachIndexed { i, (name, sum) ->
                _progress.value = "Uploading photo or document ${i + 1} of ${missing.size}…"
                val id = keys.fileId(sum); val sealed = File(dir, "file")
                files.open(File(files.root, name.removePrefix(BackupManager.FILES_PREFIX))).use { input -> sealed.outputStream().use { keys.encrypt("file/$id", input, it) } }
                store.upload("$root/file/$id", sealed); bytes += sealed.length(); sealed.delete()
            }
            _progress.value = "Uploading records…"
            val up = store.upload("$root/snap/$started-$device", snapshot); bytes += snapshot.length(); snapshot.delete()
            // Counts only after it was fetched back, opened and found complete.
            _progress.value = "Checking the backup…"
            val back = File(dir, "check"); store.download(up, back)
            val now = store.list("$root/file/").mapTo(HashSet()) { it.name.substringAfterLast('/') }
            backups.verifySnapshot(back, open) { _, sum, _ -> check(keys.fileId(sum) in now) { "A photo or document is missing" }; false }
                .onFailure { runCatching { store.delete(up) }; throw CloudException(CloudProblem.DAMAGED, "The finished backup didn't pass its check and was removed", it) }
            dao.insertBackup(BackupHistoryEntity(startedAt = started, automatic = true, fileName = "Cloud backup", uri = "$HISTORY${up.name}", sizeBytes = bytes, projectCount = manifest.projectCount, fileCount = manifest.attachmentCount, verified = true))
            prefs.setCloud(seq = position, lastAt = started)
            // Only this phone's own older snapshots, and only after a new good one exists. The files stay: other snapshots or phones may need them.
            runCatching { snapshots(store).filter { it.thisPhone && it.vaultId == keys.vaultId }.drop(KEEP).forEach { store.delete(it.file) } }
            // Without sync this phone doesn't know the others' records; their backups still protect what they need.
            _progress.value = "Tidying up…"; runCatching { CloudCleanup(context, store, open, engine, time.nowMillis()).run() }
            CloudBackupResult.Done(missing.size, bytes)
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            val problem = (e as? CloudException)?.problem ?: CloudProblem.OTHER; val message = e.message ?: "The cloud backup didn't work"
            val r = CloudBackupResult.Failed(problem, message)
            if (!r.temporary) dao.insertBackup(BackupHistoryEntity(startedAt = started, automatic = true, fileName = "Cloud backup", uri = HISTORY, error = message.take(300)))
            r
        } finally { _progress.value = null; dir.deleteRecursively() }
    } }

    /** Every backup in the account, newest first, also of other phones and other vaults. Nothing needs to be unlocked for this. */
    suspend fun snapshots(store: CloudStore): List<CloudSnapshot> {
        val me = DeviceId.get(context).take(8)
        return store.list("$VERSION/").mapNotNull { f -> SNAPSHOT.matchEntire(f.name)?.destructured?.let { (vault, at, device) -> CloudSnapshot(f, vault, device, at.toLong(), device == me) } }.distinctBy { it.file.name }.sortedByDescending { it.createdAt }
    }

    /** Downloads and stages [snapshot]. As with a file, nothing on this phone changes before everything has been checked and the app restarts. */
    suspend fun restore(store: CloudStore, snapshot: CloudSnapshot, secret: CharArray): RestoreResult = mutex.withLock { withContext(Dispatchers.IO) {
        val dir = File(work, "down").apply { deleteRecursively(); mkdirs() }
        try {
            _progress.value = "Downloading the backup…"
            val file = File(dir, "snapshot"); store.download(snapshot.file, file)
            val stored by lazy { kotlinx.coroutines.runBlocking { store.list("$VERSION/${snapshot.vaultId}/file/") }.associateBy { it.name.substringAfterLast('/') } }
            var n = 0
            backups.restore(Uri.fromFile(file), secret) { vault ->
                val keys = CloudKeys(vault.master)
                ExternalFiles { _, sum, target ->
                    _progress.value = "Downloading photo or document ${++n}…"
                    val id = keys.fileId(sum); val sealed = File(dir, "file")
                    store.download(checkNotNull(stored[id]) { "A photo or document is missing from the backup" }, sealed)
                    sealed.inputStream().use { input -> target.outputStream().use { keys.decrypt("file/$id", input, it) } }; sealed.delete()
                }
            }
        } catch (e: CancellationException) { throw e } catch (e: Exception) { RestoreResult.Error("${e.message ?: "The download didn't work"}. Nothing on this phone was changed.") }
        finally { _progress.value = null; dir.deleteRecursively() }
    } }

    /** Matches the schedule to the settings; safe to call at every start. */
    fun schedule(p: AppPreferences) {
        val wm = WorkManager.getInstance(context)
        if (!p.cloudBackup || p.cloudAccount.isEmpty()) { wm.cancelUniqueWork(WORK); return }
        wm.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.UPDATE, PeriodicWorkRequestBuilder<CloudBackupWorker>(1, TimeUnit.DAYS)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 5, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(if (p.cloudWifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED).setRequiresBatteryNotLow(true).setRequiresStorageNotLow(true).build()).build())
    }

    companion object {
        const val WORK = "cloud_backup"
        const val KEEP = 7
        const val HISTORY = "cloud:"
        private const val VERSION = "v1"
        private val SNAPSHOT = Regex("v1/([0-9a-f]{32})/snap/(\\d{1,15})-([0-9a-f]{8})")
    }
}

@HiltWorker
class CloudBackupWorker @AssistedInject constructor(@Assisted context: Context, @Assisted params: WorkerParameters, private val cloud: CloudBackup, private val account: Optional<CloudAccount>, private val prefs: UserPreferencesRepository) :
    CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val a = account.orElse(null) ?: return Result.success(); val p = prefs.current()
        if (!p.cloudBackup || p.cloudAccount.isEmpty()) return Result.success()
        val r = cloud.run(a.store())
        if (r is CloudBackupResult.Failed) {
            if (r.temporary && runAttemptCount < 5) return Result.retry()
            notifyBackupFailed(applicationContext, "Cloud backup failed", r.message, 9_002)
        }
        return Result.success() // the next regular run stays scheduled
    }
}

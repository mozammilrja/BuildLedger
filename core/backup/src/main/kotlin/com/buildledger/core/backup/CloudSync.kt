package com.buildledger.core.backup

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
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
import com.buildledger.core.data.repo.LedgerRepository
import com.buildledger.core.data.repo.ReminderRepository
import com.buildledger.core.data.sync.ApplyOutcome
import com.buildledger.core.data.sync.ApplyReport
import com.buildledger.core.data.sync.Decision
import com.buildledger.core.data.sync.DeviceId
import com.buildledger.core.data.sync.OutgoingBatch
import com.buildledger.core.data.sync.SyncEngine
import com.buildledger.core.database.dao.LedgerDao
import com.buildledger.core.security.CloudKeys
import com.buildledger.core.security.RecoveryVault
import com.buildledger.core.security.SecureFiles
import com.buildledger.core.security.VaultLocks
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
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

sealed interface SyncResult {
    /** [waiting] batches can't be used yet: another phone's earlier ones haven't shown up. */
    data class Done(val sent: Int, val received: Int, val conflicts: Int, val waiting: Int) : SyncResult
    data class Failed(val problem: CloudProblem, val message: String) : SyncResult { val temporary get() = problem == CloudProblem.OFFLINE || problem == CloudProblem.BUSY }
}

/**
 * Carries [SyncEngine]'s batches between the owner's phones through their cloud storage, encrypted with the recovery vault.
 *
 * `v1/<vault>/sync/<phone>/<number>`: written once by that phone and never changed. Photos use the same files as cloud backups. Receiving comes first,
 * so a phone's own changes usually build on the others' and fewer decisions are needed.
 */
@Singleton
class CloudSync @Inject constructor(
    @ApplicationContext private val context: Context,
    private val engine: SyncEngine,
    private val files: FileStore,
    private val prefs: UserPreferencesRepository,
    private val ledger: LedgerRepository,
    private val ledgerDao: LedgerDao,
    private val reminders: ReminderRepository,
    private val time: TimeSource,
) {
    private val mutex = VaultMover.oneAtATime
    private val _running = MutableStateFlow(false); val running = _running.asStateFlow()
    private val _last = MutableStateFlow<SyncResult?>(null)
    /** Result of the latest attempt since the app started. */
    val last = _last.asStateFlow()

    suspend fun run(store: CloudStore, vault: RecoveryVault = RecoveryVault.get(context)): SyncResult = mutex.withLock { withContext(Dispatchers.IO) {
        _running.value = true
        val dir = File(context.cacheDir, "sync").apply { deleteRecursively(); mkdirs() }; val report = ApplyReport()
        try {
            val open = VaultMover(context, store, vault).ready()
            val session = Session(store, CloudKeys(open.master), dir)
            session.publishLocks(open.locks)
            session.checkIdentity()
            // Left from an interrupted run: unchanged, so storing them twice does no harm.
            var sent = session.send()
            val (received, waiting) = session.receive(report)
            session.fetchFiles()
            after(report)
            if (engine.collect()) sent += session.send()
            if (waiting == 0 && report.conflicts == 0) runCatching { CloudCleanup(context, store, open, engine, time.nowMillis()).run() }
            prefs.setSync(lastAt = time.nowMillis())
            SyncResult.Done(sent, received, report.conflicts, waiting)
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            // What was received so far is complete in itself; its follow-ups still have to run.
            runCatching { after(report) }
            SyncResult.Failed((e as? CloudException)?.problem ?: CloudProblem.OTHER, e.message ?: "Sync didn't work")
        } finally { dir.deleteRecursively(); _running.value = false }.also { _last.value = it }
    } }

    /** Does the account hold the synced records of another phone's vault, and none of this phone's? Then this phone should join instead of starting its own. */
    suspend fun canJoin(store: CloudStore, vault: RecoveryVault = RecoveryVault.get(context)): Boolean = withContext(Dispatchers.IO) {
        val mine = runCatching { vault.load() }.getOrNull()?.let { CloudKeys(it.master).vaultId }; val all = store.list("v1/")
        val moved = all.mapNotNull { MOVED.find(it.name)?.groupValues?.get(1) }.toSet()
        all.mapNotNull { LOCKS.find(it.name)?.groupValues?.get(1) }.toSet().let { (it - moved).isNotEmpty() && (mine !in it || mine in moved) }
    }
    /** Opens the account's vault with its recovery password or key; from then on both phones use it. Null = joined. */
    suspend fun join(store: CloudStore, secret: CharArray, vault: RecoveryVault = RecoveryVault.get(context)): String? = withContext(Dispatchers.IO) {
        val f = File(context.cacheDir, "locks")
        try {
            val all = store.list("v1/"); val moved = all.mapNotNull { MOVED.find(it.name)?.groupValues?.get(1) }.toSet()
            for (l in all.filter { LOCKS.find(it.name)?.groupValues?.get(1) !in moved }.filter { LOCKS.containsMatchIn(it.name) }.sortedByDescending { it.createdAt }) {
                store.download(l, f); val locks = VaultLocks.parse(f.readBytes()); val master = locks.open(secret) ?: continue
                if (CloudKeys(master).vaultId == LOCKS.find(l.name)!!.groupValues[1]) { vault.join(RecoveryVault.Open(master, locks)); return@withContext null }
            }
            "That is not the recovery password or key used on the other phone."
        } catch (e: CloudException) { e.message } finally { f.delete() }
    }

    /** Finishes a change of the recovery password in the cloud. Null = done; else it goes on with the next backup or sync. */
    suspend fun applyRecoveryChange(store: CloudStore, vault: RecoveryVault = RecoveryVault.get(context)): String? = mutex.withLock { withContext(Dispatchers.IO) {
        try { VaultMover(context, store, vault).ready(); null } catch (e: CancellationException) { throw e } catch (e: Exception) { e.message ?: "The cloud data couldn't be changed" }
    } }

    /** The owner's decision about a conflict. Null = done. */
    suspend fun resolve(conflictId: Long, decision: Decision): String? { val r = ApplyReport(); return engine.resolve(conflictId, decision, r).also { after(r) } }

    private suspend fun after(r: ApplyReport) {
        r.orphanFiles.forEach { (f, t) -> files.delete(f, t) }; r.orphanFiles.clear()
        val accounts = r.accounts.toList(); r.accounts.clear()
        // A check that fails must not stop the records themselves from being exchanged; it runs again with the next change.
        accounts.forEach { id -> runCatching { ledgerDao.projectOfAccount(id)?.let { p -> ledger.detectDiscrepancies(p, id) } } }
        if (r.written + r.deleted > 0) runCatching { reminders.rescheduleAll() }
    }

    private inner class Session(val store: CloudStore, val keys: CloudKeys, val dir: File) {
        private val root = "v1/${keys.vaultId}"
        private var stored: MutableMap<String, CloudFile>? = null
        private suspend fun storedFiles() = stored ?: store.list("$root/file/").associateByTo(HashMap()) { it.name.substringAfterLast('/') }.also { stored = it }
        private suspend fun batches(): Map<String, Map<Long, CloudFile>> = store.list("$root/sync/").mapNotNull { f -> BATCH.find(f.name)?.destructured?.let { (d, n) -> Triple(d, n.toLong(), f) } }
            .groupBy { it.first }.mapValues { (_, l) -> l.associate { it.second to it.third } }

        /** Batches under this phone's id that it never made: its data is a copy (phone cloned, files put back). From here on it counts as a phone of its own. */
        suspend fun checkIdentity() {
            val me = DeviceId.get(context); val mine = engine.positions()[me] ?: 0
            if ((batches()[me]?.keys?.maxOrNull() ?: 0) > mine) { DeviceId.renew(context); prefs.setSync(lastAt = 0) }
        }

        /** What a further phone needs to join: useless without the password or recovery key. */
        suspend fun publishLocks(locks: VaultLocks) {
            val b = locks.toBytes(); val name = "$root/locks/${BackupManager.sha256(b).take(16)}"
            if (store.list(name).isEmpty()) { val f = File(dir, "locks"); f.writeBytes(b); store.upload(name, f); f.delete() }
        }

        suspend fun send(): Int { val out = engine.outbox(); if (out.isNotEmpty()) { sendFiles(); out.forEach { sendBatch(it) } }; return out.size }

        private suspend fun sendBatch(b: OutgoingBatch) {
            val f = File(dir, "out"); f.outputStream().use { keys.encrypt("sync/${b.device}/${b.number}", b.body.inputStream(), it) }
            store.upload("$root/sync/${b.device}/${b.number.toString().padStart(8, '0')}", f); f.delete(); engine.stored(b)
        }

        /** Photos first, so nobody receives a record whose photo isn't there. */
        private suspend fun sendFiles() {
            val have = storedFiles(); CloudCleanup.rescue(store, root, engine.attachments().mapTo(HashSet()) { keys.fileId(it.third) }).forEach(have::remove)
            engine.attachments().distinctBy { it.third }.forEach { (_, path, sum) ->
                val id = keys.fileId(sum); val local = files.resolve(path); if (id in have || !local.exists()) return@forEach
                val f = File(dir, "file"); files.open(local).use { i -> f.outputStream().use { keys.encrypt("file/$id", i, it) } }
                have[id] = store.upload("$root/file/$id", f); f.delete()
            }
        }

        /** Takes in every batch that can be used, in an order that respects what each phone knew when it made it. */
        suspend fun receive(report: ApplyReport): Pair<Int, Int> {
            var received = 0; val all = batches() - DeviceId.get(context); val downloaded = HashMap<String, ByteArray>()
            do {
                var moved = false; val positions = engine.positions()
                for ((phone, list) in all) {
                    var n = (positions[phone] ?: 0) + 1
                    while (true) {
                        val file = list[n] ?: break; val key = "sync/$phone/$n"
                        val body = downloaded.getOrPut(key) { val f = File(dir, "in"); store.download(file, f); java.io.ByteArrayOutputStream().also { o -> f.inputStream().use { keys.decrypt(key, it, o) } }.toByteArray() }
                        when (engine.apply(phone, n, body, report)) {
                            ApplyOutcome.APPLIED -> { received++; moved = true }
                            ApplyOutcome.ALREADY_KNOWN -> Unit
                            ApplyOutcome.WAITS_FOR_ANOTHER -> break
                            ApplyOutcome.NEEDS_NEWER_APP -> throw CloudException(CloudProblem.OTHER, "Another phone uses a newer BuildLedger. Update the app on this phone.")
                            ApplyOutcome.BROKEN_CHAIN -> throw CloudException(CloudProblem.DAMAGED, "The changes of another phone don't fit together. Nothing of them was taken over.")
                        }
                        downloaded.remove(key); n++
                    }
                }
            } while (moved)
            val now = engine.positions(); return received to all.entries.sumOf { (p, l) -> l.keys.count { it > (now[p] ?: 0) } }
        }

        /** Photos of received records. A missing one is tried again next time and doesn't hold up the records. */
        suspend fun fetchFiles() {
            val missing = engine.attachments().filter { !files.resolve(it.second).exists() }; if (missing.isEmpty()) return
            val have = storedFiles(); val secure = SecureFiles.get(context)
            missing.forEach { (row, path, sum) ->
                val id = keys.fileId(sum); val file = have[id] ?: return@forEach; val sealed = File(dir, "file"); val plain = File(dir, "plain")
                store.download(file, sealed); sealed.inputStream().use { i -> plain.outputStream().use { keys.decrypt("file/$id", i, it) } }
                if (BackupManager.sha256(plain) != sum) throw CloudException(CloudProblem.DAMAGED, "A photo or document arrived damaged")
                val target = files.resolve(path); plain.inputStream().use { secure.write(it, target) }; plain.delete(); sealed.delete()
                runCatching { files.makeThumbnail(target) }.getOrNull()?.let { engine.setThumbnail(row, it) }
            }
        }
    }

    // ---- When it runs

    fun schedule(p: AppPreferences) {
        val wm = WorkManager.getInstance(context)
        if (!p.cloudSync || p.cloudAccount.isEmpty()) { wm.cancelUniqueWork(REGULAR); wm.cancelUniqueWork(SOON); return }
        wm.enqueueUniquePeriodicWork(REGULAR, ExistingPeriodicWorkPolicy.UPDATE, PeriodicWorkRequestBuilder<CloudSyncWorker>(1, TimeUnit.HOURS).setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES).setConstraints(network(p)).build())
    }
    /** As soon as there is a connection: when the app is opened, and when it is left after changes. */
    fun soon(p: AppPreferences) {
        if (p.cloudSync && p.cloudAccount.isNotEmpty()) WorkManager.getInstance(context).enqueueUniqueWork(SOON, ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<CloudSyncWorker>().setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS).setConstraints(network(p)).build())
    }
    private fun network(p: AppPreferences) = Constraints.Builder().setRequiredNetworkType(if (p.cloudWifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED).build()

    private companion object { const val REGULAR = "cloud_sync"; const val SOON = "cloud_sync_soon"; val MOVED = Regex("^v1/([0-9a-f]{32})/moved/"); val LOCKS = Regex("^v1/([0-9a-f]{32})/locks/"); val BATCH = Regex("/sync/([0-9a-f]{32})/(\\d{8,})$") }
}

@HiltWorker
class CloudSyncWorker @AssistedInject constructor(@Assisted context: Context, @Assisted params: WorkerParameters, private val sync: CloudSync, private val account: Optional<CloudAccount>, private val prefs: UserPreferencesRepository) :
    CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val a = account.orElse(null) ?: return Result.success(); val p = prefs.current()
        if (!p.cloudSync || p.cloudAccount.isEmpty()) return Result.success()
        return when (val r = sync.run(a.store())) {
            is SyncResult.Done -> { if (r.conflicts > 0) notifyBackupFailed(applicationContext, "Your decision is needed", "${r.conflicts} record(s) were changed on two phones. Open More, Settings, Local Backup, Sync.", 9_003); Result.success() }
            is SyncResult.Failed -> if (r.temporary && runAttemptCount < 5) Result.retry() else { if (!r.temporary) notifyBackupFailed(applicationContext, "Sync stopped", r.message, 9_003); Result.success() }
        }
    }
}

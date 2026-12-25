package com.buildledger.core.backup

import android.content.Context
import com.buildledger.core.cloud.CloudFile
import com.buildledger.core.cloud.CloudStore
import com.buildledger.core.data.sync.SyncEngine
import com.buildledger.core.security.BackupCrypto
import com.buildledger.core.security.CloudKeys
import com.buildledger.core.security.RecoveryVault
import java.io.File

/**
 * Removes photos and documents from the cloud that nothing needs any more.
 *
 * Needed is: whatever a record on this phone uses; whatever was deleted less than [KEEP_DELETED_DAYS] days ago (a deletion can still turn out to be a question
 * between two phones); and whatever any kept backup of any phone lists. A file nobody needs is only marked. It goes [WAIT_DAYS] days later, if it is still
 * not needed then. A phone that needs a marked file stores it again and takes the mark away, so one that was offline loses nothing.
 */
internal class CloudCleanup(context: Context, private val store: CloudStore, private val vault: RecoveryVault.Open, private val engine: SyncEngine, private val now: Long) {
    private val keys = CloudKeys(vault.master); private val root = "v1/${keys.vaultId}"
    private val dir = File(context.cacheDir, "clean").apply { deleteRecursively(); mkdirs() }
    /** What each backup lists never changes: read once per backup. */
    private val cache = File(context.noBackupFilesDir, "backup-contents").apply { mkdirs() }

    class Result(val marked: Int, val removed: Int)

    /** Call only when every set of changes has been received. Does nothing while a decision is open. */
    suspend fun run(): Result = try {
        val files = store.list("$root/file/"); val marks = marks(store, root)
        // Another phone's records may use photos this one has never heard of.
        val known = engine.positions(); val behind = store.list("$root/sync/").any { f -> val (phone, n) = f.name.removePrefix("$root/sync/").split('/'); n.toLong() > (known[phone] ?: 0) }
        if (behind || engine.undecided() || files.isEmpty()) Result(0, 0) else {
            val needed = engine.neededFiles(now - KEEP_DELETED_DAYS * DAY).mapTo(HashSet()) { keys.fileId(it) }
            val snapshots = store.list("$root/snap/")
            snapshots.forEach { needed += contents(it) }
            cache.listFiles().orEmpty().filter { c -> snapshots.none { cacheName(it) == c.name } }.forEach { it.delete() }
            var marked = 0; var removed = 0
            for ((id, copies) in files.groupBy { it.name.substringAfterLast('/') }) {
                val m = marks[id].orEmpty()
                if (id in needed) { m.forEach { store.delete(it.file) }; continue }
                val first = m.minByOrNull { it.at }
                if (first == null) { val f = File(dir, "mark").apply { writeText("x") }; store.upload("$root/gone/$id-$now", f); marked++ }
                else if (now - first.at >= WAIT_DAYS * DAY) { copies.forEach { store.delete(it) }; m.forEach { store.delete(it.file) }; removed++ }
            }
            // Marks of files that are gone already.
            val present = files.mapTo(HashSet()) { it.name.substringAfterLast('/') }; marks.filterKeys { it !in present }.values.flatten().forEach { store.delete(it.file) }
            Result(marked, removed)
        }
    } finally { dir.deleteRecursively() }

    private fun cacheName(s: CloudFile) = s.name.substringAfterLast('/')
    /** Ids of the files a backup lists. An unreadable backup stops the cleanup: what it needs isn't known. */
    private suspend fun contents(s: CloudFile): Collection<String> {
        val c = File(cache, cacheName(s)); if (c.exists()) return c.readLines()
        val f = File(dir, "snapshot"); store.download(s, f)
        val m = f.inputStream().use { i -> BackupCrypto.decrypt(vault, i) { BackupManager.readManifest(it) } }; f.delete()
        return m.external.values.map(keys::fileId).also { ids -> val t = File(cache, c.name + ".tmp"); t.writeText(ids.joinToString("\n")); t.renameTo(c) }
    }

    class Mark(val file: CloudFile, val at: Long)
    companion object {
        const val WAIT_DAYS = 7L; const val KEEP_DELETED_DAYS = 30L; private const val DAY = 86_400_000L
        suspend fun marks(store: CloudStore, root: String): Map<String, List<Mark>> = store.list("$root/gone/").mapNotNull { f -> val n = f.name.substringAfterLast('/'); n.substringAfterLast('-').toLongOrNull()?.let { n.substringBeforeLast('-') to Mark(f, it) } }.groupBy({ it.first }, { it.second })
        /** Before relying on stored files: marked ones count as not stored, unless the mark can be taken away, which protects them. */
        suspend fun rescue(store: CloudStore, root: String, ids: Set<String>): Set<String> { val m = marks(store, root).filterKeys { it in ids }; m.values.flatten().forEach { store.delete(it.file) }; return m.keys }
    }
}

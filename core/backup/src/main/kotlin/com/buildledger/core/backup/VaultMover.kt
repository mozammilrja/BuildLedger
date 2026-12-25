package com.buildledger.core.backup

import android.content.Context
import com.buildledger.core.cloud.CloudException
import com.buildledger.core.cloud.CloudFile
import com.buildledger.core.cloud.CloudProblem
import com.buildledger.core.cloud.CloudStore
import com.buildledger.core.security.BackupCrypto
import com.buildledger.core.security.CloudKeys
import com.buildledger.core.security.RecoveryVault
import java.io.File

/**
 * Which vault this phone uses in the cloud, and the move to a new one when the recovery password is changed.
 *
 * 1. Everything in the old vault is stored again, encrypted with the new master key.
 * 2. `v1/<old>/moved/<new>` tells the other phones. It holds no secret: they need the new password. (Handing them the new key under the old one would leave
 *    it open to the old password, which is what the change is meant to end.)
 * 3. This phone switches over.
 * 4. The old vault is emptied, its locks first. What a phone that hasn't noticed yet still puts there is moved by whoever comes next.
 *
 * Every step can be repeated, and nothing is removed from the old vault before its counterpart is stored in the new one.
 */
internal class VaultMover(private val context: Context, private val store: CloudStore, private val vault: RecoveryVault) {
    private val dir = File(context.cacheDir, "move").apply { deleteRecursively(); mkdirs() }

    /** The vault to work with now. Finishes a move that was begun. Throws RECOVERY_CHANGED when another phone has moved on. */
    suspend fun ready(): RecoveryVault.Open = try {
        var current = runCatching { vault.load() }.getOrNull() ?: throw CloudException(CloudProblem.OTHER, "Recovery isn't set up. Set a recovery password first.")
        val next = runCatching { vault.pending() }.getOrNull()
        if (next != null) {
            if (targets(id(current)).any { it != id(next) }) { vault.cancelChange(); changed() } // another phone was first
            move(current, next, empty = false)
            mark(id(current), id(next)); vault.finishChange(); current = next
        }
        // Changed while no account was connected: what is in the cloud follows now.
        runCatching { vault.previous() }.getOrNull()?.let { old -> if (vault.changedHere() && id(old) != id(current) && targets(id(old)).isEmpty() && store.list("v1/${id(old)}/").isNotEmpty()) mark(id(old), id(current)) }
        // Two phones may have changed the password at the same moment: all settle on the same one of the two.
        val before = runCatching { vault.previous() }.getOrNull()?.takeIf { id(it) != id(current) }
        if (before != null) targets(id(before)).minOrNull()?.let { winner -> if (winner != id(current) && id(current) in targets(id(before))) mark(id(current), winner) }
        if (targets(id(current)).isNotEmpty()) changed()
        if (before != null && id(current) in targets(id(before))) { store.list("v1/${id(before)}/locks/").forEach { store.delete(it) }; move(before, current, empty = true) }
        current
    } finally { dir.deleteRecursively() }

    private fun changed(): Nothing = throw CloudException(CloudProblem.RECOVERY_CHANGED, "The recovery password was changed on another phone. Enter the new one.")
    private fun id(v: RecoveryVault.Open) = CloudKeys(v.master).vaultId
    private suspend fun targets(id: String) = movedTo(store, id)
    private suspend fun mark(from: String, to: String) { if (to !in targets(from)) { val f = File(dir, "mark"); f.writeText(to); store.upload("v1/$from/moved/$to", f) } }

    private suspend fun move(from: RecoveryVault.Open, to: RecoveryVault.Open, empty: Boolean) {
        val a = CloudKeys(from.master); val b = CloudKeys(to.master); val old = "v1/${a.vaultId}"; val new = "v1/${b.vaultId}"
        val locks = File(dir, "locks").apply { writeBytes(to.locks.toBytes()) }; val name = "$new/locks/${BackupManager.sha256(locks).take(16)}"
        if (store.list(name).isEmpty()) store.upload(name, locks)
        val there = store.list("$new/").mapTo(HashSet()) { it.name.removePrefix("$new/") }
        // A file's name depends on the key, so its new name is known only once it was opened. Remembered for the case that this is interrupted.
        val notes = File(context.noBackupFilesDir, "moved-${a.vaultId.take(12)}-${b.vaultId.take(12)}")
        val known = if (notes.exists()) notes.readLines().mapNotNull { l -> l.split(' ').takeIf { it.size == 2 && it[1].length == 40 } }.associateTo(HashMap()) { it[0] to it[1] } else HashMap()
        val sealed = File(dir, "in"); val plain = File(dir, "plain"); val out = File(dir, "out")
        suspend fun upload(target: String, encrypt: () -> Unit) { if (target !in there) { encrypt(); store.upload("$new/$target", out); there += target } }
        // Snapshots last: one that is listed must be complete.
        for (o in store.list("$old/").sortedBy { if ("/snap/" in it.name) 1 else 0 }) {
            val n = o.name.removePrefix("$old/")
            when (n.substringBefore('/')) {
                "file" -> {
                    val oldId = n.substringAfter('/')
                    if (known[oldId]?.let { "file/$it" in there } != true) {
                        store.download(o, sealed); sealed.inputStream().use { i -> plain.outputStream().use { a.decrypt("file/$oldId", i, it) } }
                        val newId = b.fileId(BackupManager.sha256(plain))
                        upload("file/$newId") { plain.inputStream().use { i -> out.outputStream().use { b.encrypt("file/$newId", i, it) } } }
                        known[oldId] = newId; notes.appendText("$oldId $newId\n")
                    }
                }
                "sync" -> if (n !in there) { store.download(o, sealed); sealed.inputStream().use { i -> plain.outputStream().use { a.decrypt(purpose(n), i, it) } }; upload(n) { plain.inputStream().use { i -> out.outputStream().use { b.encrypt(purpose(n), i, it) } } } }
                "snap" -> if (n !in there) {
                    store.download(o, sealed); sealed.inputStream().use { i -> BackupCrypto.decrypt(from, i) { body -> plain.outputStream().use { body.copyTo(it) } } }
                    upload(n) { out.outputStream().use { o2 -> BackupCrypto.encrypt(to, o2) { e -> plain.inputStream().use { it.copyTo(e) } } } }
                }
                else -> continue
            }
            if (empty) store.delete(o)
        }
        listOf(sealed, plain, out).forEach { it.delete() }
        if (empty) { store.list("$old/gone/").forEach { store.delete(it) }; notes.delete() }
    }

    internal companion object {
        /** `sync/<phone>/00000012` is sealed as "sync/<phone>/12". */
        fun purpose(n: String) = n.substringBeforeLast('/') + "/" + n.substringAfterLast('/').toLong()
        suspend fun movedTo(store: CloudStore, id: String): Set<String> = store.list("v1/$id/moved/").mapTo(HashSet()) { it.name.substringAfterLast('/') }
        /** Cloud backup, sync and moving never run at the same time on one phone. */
        val oneAtATime = kotlinx.coroutines.sync.Mutex()
    }
}

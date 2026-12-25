package com.buildledger.core.security

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * This phone's backup vault: the master key wrapped by the Android Keystore, so automatic backups need no password, and its [VaultLocks], which go
 * into every backup so another phone can open it with the password or the recovery key. Neither secret is stored, here or anywhere.
 */
class RecoveryVault(private val dir: File, private val wrap: (ByteArray) -> ByteArray, private val unwrap: (ByteArray) -> ByteArray) {
    /** Both parts in one file: they can't get out of step. */
    private val file = File(dir, "vault.enc")
    private val next = File(dir, "vault.next.enc")
    private val previous = File(dir, "vault.previous.enc")
    private val mine = File(dir, "vault.changed")

    class Open(val master: ByteArray, val locks: VaultLocks)

    fun exists(): Boolean = file.exists()

    @Synchronized
    fun load(): Open? = read(file)

    private fun read(f: File): Open? {
        if (!f.exists()) return null
        val b = unwrap(f.readBytes())
        return Open(b.copyOf(VaultLocks.MASTER_BYTES), VaultLocks.parse(b.copyOfRange(VaultLocks.MASTER_BYTES, b.size)))
    }

    /** Creates the vault and returns the recovery key, which is shown once. */
    @Synchronized
    fun create(password: CharArray): String {
        check(!exists()) { "Recovery is already set up" }
        val master = VaultLocks.newMaster(); val key = RecoveryKey.generate()
        store(Open(master, VaultLocks.EMPTY.withPassword(master, password).withRecoveryKey(master, key)))
        return key
    }

    /**
     * New password, new recovery key and, what matters, a new master key: the old secrets open nothing that is protected from then on. Backups made before
     * keep their old ones; a file somebody already has can't be locked again. The new vault takes effect with [finishChange], after cloud data has been moved.
     */
    @Synchronized
    fun beginChange(password: CharArray): String {
        checkNotNull(load()); val master = VaultLocks.newMaster(); val key = RecoveryKey.generate()
        store(Open(master, VaultLocks.EMPTY.withPassword(master, password).withRecoveryKey(master, key)), next); return key
    }
    /** The vault that is being changed to, or null. */
    @Synchronized fun pending(): Open? = read(next)
    @Synchronized fun cancelChange() { next.delete() }
    /** Safe to interrupt: the old vault is written aside first, then the new one replaces it in one step. */
    @Synchronized fun finishChange() { if (!next.exists()) return; store(load()!!, previous); mine.writeText("1"); if (!next.renameTo(file)) throw IOException("Could not store the recovery settings") }
    /** The change came from this phone, not from joining another one. */
    fun changedHere(): Boolean = mine.exists()
    /** The vault used before, kept (wrapped by the Keystore) so that what other phones still put there isn't lost. Its password is no longer known to the app. */
    @Synchronized fun previous(): Open? = read(previous)

    /** Does [secret] (password or recovery key) open this vault? */
    fun verify(secret: CharArray): Boolean = load()?.let { v -> v.locks.open(secret)?.contentEquals(v.master) } == true

    /** After recovery on a new phone: it carries on with the vault its data came from. An existing vault is never replaced. */
    @Synchronized
    fun adopt(vault: Open): Boolean { if (exists() || !vault.locks.hasRecoveryKey) return false; store(vault); return true }

    /** The owner joined this phone to a vault of another one with its password or key. Backups made here before still open with their old ones. */
    @Synchronized
    fun join(vault: Open) { load()?.let { if (!it.master.contentEquals(vault.master)) { mine.delete(); store(it, previous) } }; next.delete(); store(vault) }

    /** "Reset local data" only. Backups already made still open with their password or key. */
    @Synchronized
    fun forget() { file.delete(); next.delete(); previous.delete(); mine.delete() }

    private fun store(v: Open, to: File = file) {
        dir.mkdirs()
        val tmp = File(to.path + ".tmp")
        FileOutputStream(tmp).use { it.write(wrap(v.master + v.locks.toBytes())); it.fd.sync() }
        if (!tmp.renameTo(to)) throw IOException("Could not store the recovery settings")
    }

    companion object {
        fun get(context: Context): RecoveryVault { val k = KeystoreCipher(); return RecoveryVault(context.noBackupFilesDir, k::encrypt, k::decrypt) }
    }
}

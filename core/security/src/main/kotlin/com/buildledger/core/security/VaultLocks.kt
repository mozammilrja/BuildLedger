package com.buildledger.core.security

import com.google.crypto.tink.subtle.Hkdf
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * The master key of a backup vault, locked twice: by the recovery password and by the recovery key. Either opens it, neither is contained in it, and
 * the bytes are safe to store next to a backup. Changing the password only replaces a lock; the master key stays.
 */
class VaultLocks private constructor(private val locks: List<Lock>) {
    private class Lock(val kind: Int, val iterations: Int, val salt: ByteArray, val iv: ByteArray, val sealed: ByteArray)

    val hasRecoveryKey: Boolean get() = locks.any { it.kind == RECOVERY }

    /** The master key, or null when [secret] is neither the password nor the recovery key. */
    fun open(secret: CharArray): ByteArray? {
        RecoveryKey.parse(String(secret))?.let { r -> locks.firstOrNull { it.kind == RECOVERY }?.let { unseal(it, recoveryKek(r, it.salt)) }?.let { return it } }
        return locks.firstOrNull { it.kind == PASSWORD }?.let { unseal(it, BackupCrypto.deriveKey(secret, it.salt, it.iterations)) }
    }

    fun withPassword(master: ByteArray, password: CharArray): VaultLocks {
        require(password.size >= BackupCrypto.MIN_PASSWORD_LENGTH) { "Recovery password must be at least ${BackupCrypto.MIN_PASSWORD_LENGTH} characters" }
        val salt = random(16); return VaultLocks(locks.filter { it.kind != PASSWORD } + seal(PASSWORD, ITERATIONS, salt, BackupCrypto.deriveKey(password, salt, ITERATIONS), master))
    }

    fun withRecoveryKey(master: ByteArray, key: String): VaultLocks {
        val secret = requireNotNull(RecoveryKey.parse(key)) { "Not a recovery key" }
        val salt = random(16); return VaultLocks(locks.filter { it.kind != RECOVERY } + seal(RECOVERY, 0, salt, recoveryKek(secret, salt), master))
    }

    fun toBytes(): ByteArray = ByteArrayOutputStream().also { o -> DataOutputStream(o).run {
        writeByte(locks.size); locks.forEach { writeByte(it.kind); writeInt(it.iterations); write(it.salt); write(it.iv); writeByte(it.sealed.size); write(it.sealed) }
    } }.toByteArray()

    companion object {
        /** OWASP's 2023 minimum for PBKDF2-HMAC-SHA256. Stored with the lock, so it can be raised later. */
        const val ITERATIONS = 600_000
        private const val PASSWORD = 1
        private const val RECOVERY = 2
        const val MASTER_BYTES = 32

        val EMPTY = VaultLocks(emptyList())
        fun newMaster(): ByteArray = random(MASTER_BYTES)
        private fun random(n: Int) = ByteArray(n).also { SecureRandom().nextBytes(it) }
        private fun recoveryKek(secret: ByteArray, salt: ByteArray) = Hkdf.computeHkdf("HMACSHA256", secret, salt, "BuildLedger vault recovery".toByteArray(), 32)
        private fun aad(kind: Int, iterations: Int) = "BLVAULT1|$kind|$iterations".toByteArray()

        private fun seal(kind: Int, iterations: Int, salt: ByteArray, kek: ByteArray, master: ByteArray): Lock {
            val iv = random(12)
            val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, SecretKeySpec(kek, "AES"), GCMParameterSpec(128, iv)); updateAAD(aad(kind, iterations)) }
            return Lock(kind, iterations, salt, iv, c.doFinal(master)).also { kek.fill(0) }
        }
        private fun unseal(l: Lock, kek: ByteArray): ByteArray? = try {
            Cipher.getInstance("AES/GCM/NoPadding").run { init(Cipher.DECRYPT_MODE, SecretKeySpec(kek, "AES"), GCMParameterSpec(128, l.iv)); updateAAD(aad(l.kind, l.iterations)); doFinal(l.sealed) }
        } catch (e: AEADBadTagException) { null } finally { kek.fill(0) }

        /** Throws [BackupCrypto.NotABackupException] when the bytes make no sense (limits keep a hostile file from costing time or memory). */
        fun parse(bytes: ByteArray): VaultLocks = try {
            DataInputStream(ByteArrayInputStream(bytes)).run {
                VaultLocks(List(readUnsignedByte().also { require(it in 1..4) }) {
                    val kind = readUnsignedByte(); val iterations = readInt().also { n -> require(if (kind == PASSWORD) n in 100_000..5_000_000 else n == 0) }
                    Lock(kind, iterations, readNBytes(16), readNBytes(12), readNBytes(readUnsignedByte().also { n -> require(n == MASTER_BYTES + 16) }).also { b -> require(b.size == MASTER_BYTES + 16) })
                }).also { require(read() < 0) }
            }
        } catch (e: Exception) { throw BackupCrypto.NotABackupException() }
    }
}

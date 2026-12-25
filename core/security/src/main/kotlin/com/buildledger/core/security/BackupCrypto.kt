package com.buildledger.core.security

import java.io.InputStream
import java.io.OutputStream
import com.google.crypto.tink.subtle.AesGcmHkdfStreaming
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Encryption of portable `.blbak` backups. They open on any Android device with the recovery password or the recovery key.
 *
 * Version 2 (from 1.2.0): MAGIC(6) | 2 | locks length(2) | [VaultLocks] | Google Tink streaming AEAD (AES-256-GCM-HKDF, 1 MB segments) under the vault's
 * master key, with everything before it authenticated. Memory use doesn't grow with the size of the backup.
 *
 * Version 1 (1.0.0 and 1.1.0) is still read: PBKDF2-HMAC-SHA256 → one AES-256-GCM message.
 * MAGIC(6) | 1 | iterations(4) | salt(16) | iv(12). Android's cipher holds such a message in memory as a whole, so those versions couldn't make
 * backups beyond roughly 130 MB.
 */
object BackupCrypto {
    val MAGIC = "BLBAK1".toByteArray()
    /** The old format, still read. */
    const val FORMAT_VERSION: Byte = 1
    const val MIN_PASSWORD_LENGTH = 8

    class WrongPasswordException : Exception("The recovery password is incorrect or the backup is damaged")
    class NotABackupException : Exception("This file is not a BuildLedger backup")

    fun deriveKey(password: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(password, salt, iterations, 256)
        return try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded } finally { spec.clearPassword() }
    }

    /** A backup outside the vault, locked by [password] only. */
    fun encrypt(password: CharArray, out: OutputStream, writeBody: (OutputStream) -> Unit) {
        val master = VaultLocks.newMaster()
        encrypt(RecoveryVault.Open(master, VaultLocks.EMPTY.withPassword(master, password)), out, writeBody)
    }

    fun encrypt(vault: RecoveryVault.Open, out: OutputStream, writeBody: (OutputStream) -> Unit) {
        val header = header(vault.locks.toBytes())
        out.write(header)
        streaming(vault.master).newEncryptingStream(NonClosing(out), header).use(writeBody)
        out.flush()
    }

    private fun header(locks: ByteArray) = MAGIC + byteArrayOf(2, (locks.size ushr 8).toByte(), locks.size.toByte()) + locks
    private fun streaming(master: ByteArray) = AesGcmHkdfStreaming(master, "HmacSha256", 32, 1 shl 20, 0)

    /**
     * Decrypts the stream. GCM authenticates the whole body, so [readBody] receives verified bytes only when the
     * stream is read to the end; callers must stage the plaintext and treat it as valid only after this returns.
     */
    fun <T> decrypt(password: CharArray, input: InputStream, readBody: (InputStream) -> T): T = open({ it.open(password) }, password, input, { }, readBody)

    /** [secret] is the password or the recovery key. [onVault] receives the opened vault of a version 2 backup. */
    fun <T> decrypt(secret: CharArray, input: InputStream, onVault: (RecoveryVault.Open) -> Unit, readBody: (InputStream) -> T): T = open({ it.open(secret) }, secret, input, onVault, readBody)

    /** With this phone's own master key: to check a backup right after making it, without asking for the password. */
    fun <T> decrypt(vault: RecoveryVault.Open, input: InputStream, readBody: (InputStream) -> T): T = open({ vault.master }, CharArray(0), input, { }, readBody)

    private fun <T> open(master: (VaultLocks) -> ByteArray?, password: CharArray, input: InputStream, onVault: (RecoveryVault.Open) -> Unit, readBody: (InputStream) -> T): T {
        val magic = input.readNBytes(MAGIC.size)
        if (!magic.contentEquals(MAGIC)) throw NotABackupException()
        val version = input.read()
        if (version == 2) {
            val size = input.readNBytes(2).let { if (it.size < 2) throw NotABackupException() else ((it[0].toInt() and 0xFF) shl 8) or (it[1].toInt() and 0xFF) }
            val locks = input.readNBytes(size); if (locks.size != size) throw NotABackupException()
            val parsed = VaultLocks.parse(locks)
            val key = master(parsed) ?: throw WrongPasswordException()
            return try {
                val s = streaming(key).newDecryptingStream(input, header(locks))
                val result = readBody(s)
                val rest = ByteArray(1 shl 16); while (s.read(rest) >= 0) Unit // to the end: a cut backup is refused
                onVault(RecoveryVault.Open(key, parsed))
                result
            } catch (e: java.io.IOException) { throw WrongPasswordException() }
        }
        if (version != FORMAT_VERSION.toInt()) throw NotABackupException()
        val iterations = bytesInt(input.readNBytes(4))
        if (iterations !in 10_000..5_000_000) throw NotABackupException()
        val salt = input.readNBytes(16)
        val iv = input.readNBytes(12)
        val key = deriveKey(password, salt, iterations)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
            updateAAD(MAGIC)
        }
        key.fill(0)
        return try {
            CipherInputStream(input, cipher).use { s ->
                val result = readBody(s)
                s.readAllBytes() // drain so the tag is verified
                result
            }
        } catch (e: java.io.IOException) {
            // CipherInputStream wraps the GCM tag failure in an IOException.
            throw WrongPasswordException()
        } catch (e: AEADBadTagException) {
            throw WrongPasswordException()
        }
    }

    private fun bytesInt(b: ByteArray) = ((b[0].toInt() and 0xFF) shl 24) or ((b[1].toInt() and 0xFF) shl 16) or ((b[2].toInt() and 0xFF) shl 8) or (b[3].toInt() and 0xFF)

    private class NonClosing(private val o: OutputStream) : java.io.FilterOutputStream(o) {
        override fun write(b: ByteArray, off: Int, len: Int) = o.write(b, off, len)
        override fun close() { o.flush() }
    }
}

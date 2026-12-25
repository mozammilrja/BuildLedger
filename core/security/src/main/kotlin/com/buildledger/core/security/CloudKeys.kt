package com.buildledger.core.security

import com.google.crypto.tink.subtle.AesGcmHkdfStreaming
import com.google.crypto.tink.subtle.Hkdf
import java.io.InputStream
import java.io.OutputStream
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Names and encryption of what a vault keeps in the cloud. Everything comes from the vault's master key, so two phones of one owner produce the same
 * names, and the storage service learns neither contents nor real file names.
 */
class CloudKeys(private val master: ByteArray) {
    /** Tells vaults in one account apart. */
    val vaultId: String = Hkdf.computeHkdf("HMACSHA256", master, ByteArray(0), "BuildLedger vault id".toByteArray(), 16).hex()
    private val names = SecretKeySpec(Hkdf.computeHkdf("HMACSHA256", master, ByteArray(0), "BuildLedger file names".toByteArray(), 32), "HmacSHA256")

    /** The same content always gets the same id, so a photo is uploaded once, however often a backup is repeated. */
    fun fileId(sha256: String): String = Mac.getInstance("HmacSHA256").apply { init(names) }.doFinal(sha256.toByteArray()).copyOf(20).hex()

    /** [purpose] is authenticated: a file can't be passed off as another one. */
    fun encrypt(purpose: String, input: InputStream, out: OutputStream) { stream().newEncryptingStream(out, purpose.toByteArray()).use { input.copyTo(it, 64 * 1024) } }
    /** Throws an IOException when anything was changed, cut off or belongs to another vault. */
    fun decrypt(purpose: String, input: InputStream, out: OutputStream) { stream().newDecryptingStream(input, purpose.toByteArray()).use { it.copyTo(out, 64 * 1024) } }

    private fun stream() = AesGcmHkdfStreaming(master, "HmacSha256", 32, 1 shl 16, 0)
    private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }
}

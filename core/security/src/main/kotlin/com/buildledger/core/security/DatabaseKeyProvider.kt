package com.buildledger.core.security

import android.content.Context
import java.io.File
import java.security.SecureRandom

/**
 * Supplies the SQLCipher passphrase. A random 256-bit key (hex text) is generated on first launch, wrapped with the
 * Keystore key and stored in no-backup app storage. The raw key never touches disk.
 */
class DatabaseKeyProvider(context: Context, private val cipher: KeystoreCipher = KeystoreCipher()) {
    private val file = File(context.noBackupFilesDir, "db.key.enc")

    @Synchronized
    fun passphrase(): ByteArray {
        if (file.exists()) return cipher.decrypt(file.readBytes())
        // 32 random bytes as a 64-char hex string: ASCII-safe, so it can also be used in SQL ATTACH ... KEY for backup restore.
        val key = ByteArray(32).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }.toByteArray(Charsets.US_ASCII)
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeBytes(cipher.encrypt(key))
        check(tmp.renameTo(file)) { "Could not store database key" }
        return key
    }

    fun exists(): Boolean = file.exists()
}

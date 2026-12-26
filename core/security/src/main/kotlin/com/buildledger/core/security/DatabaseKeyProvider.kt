package com.buildledger.core.security

import android.content.Context
import java.io.DataInputStream
import java.io.File
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Supplies the SQLCipher passphrase. A random 256-bit key (hex text) is generated on first launch, wrapped with the
 * Keystore key and stored in no-backup app storage. The raw key never touches disk.
 */
class DatabaseKeyProvider(context: Context, private val cipher: KeystoreCipher = KeystoreCipher()) {
    private val file = File(context.noBackupFilesDir, "db.key.enc")
    private val derived = File(context.noBackupFilesDir, "db.derived.enc")

    @Synchronized
    fun passphrase(): ByteArray {
        if (file.exists()) return cipher.decrypt(file.readBytes())
        // 32 random bytes as a 64-char hex string: ASCII-safe, so it can also be used in SQL ATTACH ... KEY for backup restore.
        val key = ByteArray(32).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }.toByteArray(Charsets.US_ASCII)
        store(file, key)
        return key
    }

    /**
     * What opens the database file [db] at once, for every connection.
     *
     * SQLCipher makes the key of a file out of the passphrase and the salt in the file's first 16 bytes with 256,000 rounds of PBKDF2, and does so again for every
     * connection. The app opens about five when it starts: seconds until the records appear. The rounds protect short passwords; this passphrase is 256 random bits.
     * So the same key is made once here and kept like the passphrase itself, wrapped by the Keystore. The file isn't changed, and the passphrase opens it as before:
     * backup, restore and older versions of the app use that.
     *
     * A restored database has another salt, which is noticed. [opens] tries a key on the file before it is ever kept; should it not fit, the passphrase is returned.
     */
    @Synchronized
    fun opener(db: File, opens: (ByteArray) -> Boolean): ByteArray {
        val exists = db.length() >= SALT; val salt = ByteArray(SALT)
        if (exists) DataInputStream(db.inputStream()).use { it.readFully(salt) } else SecureRandom().nextBytes(salt)
        if (exists && derived.exists()) runCatching { cipher.decrypt(derived.readBytes()) }.getOrNull()?.takeIf { it.size == SALT + KEY && it.copyOf(SALT).contentEquals(salt) }?.let { return asSql(it) }
        val passphrase = passphrase(); val both = salt + derive(passphrase, salt); val key = asSql(both)
        if (exists && !opens(key)) return passphrase
        store(derived, both)
        return key
    }

    fun exists(): Boolean = file.exists()

    private fun store(to: File, secret: ByteArray) {
        to.parentFile?.mkdirs()
        val tmp = File(to.parentFile, to.name + ".tmp")
        tmp.writeBytes(cipher.encrypt(secret))
        check(tmp.renameTo(to)) { "Could not store database key" }
    }

    companion object {
        private const val SALT = 16; private const val KEY = 32
        /** What SQLCipher 4 does with a passphrase: `PRAGMA cipher_default_settings`. */
        fun derive(passphrase: ByteArray, salt: ByteArray): ByteArray {
            val spec = PBEKeySpec(String(passphrase, Charsets.US_ASCII).toCharArray(), salt, 256_000, KEY * 8)
            return try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA512").generateSecret(spec).encoded } finally { spec.clearPassword() }
        }
        /** Salt and key in the form SQLCipher takes as they are: x'key salt'. */
        private fun asSql(saltAndKey: ByteArray): ByteArray = (saltAndKey.drop(SALT) + saltAndKey.take(SALT)).joinToString("", "x'", "'") { "%02x".format(it) }.toByteArray(Charsets.US_ASCII)
    }
}

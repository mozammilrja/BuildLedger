package com.buildledger.core.security

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/** Salted PBKDF2 hashing for the optional app PIN. The PIN itself is never stored. */
object PinHasher {
    private const val ITERATIONS = 120_000

    fun hash(pin: String): String {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val hash = BackupCrypto.deriveKey(pin.toCharArray(), salt, ITERATIONS)
        val enc = Base64.getEncoder()
        return "pbkdf2:$ITERATIONS:${enc.encodeToString(salt)}:${enc.encodeToString(hash)}"
    }

    fun verify(pin: String, stored: String): Boolean {
        val parts = stored.split(':')
        if (parts.size != 4 || parts[0] != "pbkdf2") return false
        val dec = Base64.getDecoder()
        val expected = dec.decode(parts[3])
        val actual = BackupCrypto.deriveKey(pin.toCharArray(), dec.decode(parts[2]), parts[1].toInt())
        return MessageDigest.isEqual(expected, actual)
    }

    fun isValidPin(pin: String) = pin.length in 4..8 && pin.all(Char::isDigit)
}

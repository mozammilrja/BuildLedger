package com.buildledger.core.security

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.random.Random

class BackupCryptoTest {
    private val payload = Random(42).nextBytes(200_000)

    private fun encrypt(password: String): ByteArray = ByteArrayOutputStream().also { out ->
        BackupCrypto.encrypt(password.toCharArray(), out) { it.write(payload) }
    }.toByteArray()

    @Test fun roundTrip_restoresExactBytes() {
        val blob = encrypt("correct horse")
        val back = BackupCrypto.decrypt("correct horse".toCharArray(), ByteArrayInputStream(blob)) { it.readBytes() }
        assertArrayEquals(payload, back)
        assertTrue(blob.copyOfRange(0, 6).contentEquals(BackupCrypto.MAGIC))
    }

    @Test(expected = BackupCrypto.WrongPasswordException::class)
    fun wrongPassword_isRejected() {
        BackupCrypto.decrypt("wrong password".toCharArray(), ByteArrayInputStream(encrypt("correct horse"))) { it.readBytes() }
    }

    @Test(expected = BackupCrypto.WrongPasswordException::class)
    fun tamperedCiphertext_isRejected() {
        val blob = encrypt("correct horse")
        blob[blob.size / 2] = (blob[blob.size / 2].toInt() xor 0x01).toByte()
        BackupCrypto.decrypt("correct horse".toCharArray(), ByteArrayInputStream(blob)) { it.readBytes() }
    }

    @Test(expected = BackupCrypto.NotABackupException::class)
    fun randomFile_isNotABackup() {
        BackupCrypto.decrypt("correct horse".toCharArray(), ByteArrayInputStream(Random(1).nextBytes(4096))) { it.readBytes() }
    }

    @Test(expected = IllegalArgumentException::class)
    fun shortPassword_isRefused() { encrypt("short") }

    @Test fun sameInput_producesDifferentCiphertext() {
        assertFalse(encrypt("correct horse").contentEquals(encrypt("correct horse"))) // random salt + IV
    }
}

class PinAndLockoutTest {
    @Test fun pinHash_verifiesOnlyTheRightPin() {
        val h = PinHasher.hash("2580")
        assertTrue(PinHasher.verify("2580", h)); assertFalse(PinHasher.verify("2581", h))
        assertFalse(h.contains("2580"))
        assertFalse(PinHasher.verify("2580", "garbage"))
    }

    @Test fun pinRules() {
        assertTrue(PinHasher.isValidPin("1234")); assertTrue(PinHasher.isValidPin("12345678"))
        assertFalse(PinHasher.isValidPin("123")); assertFalse(PinHasher.isValidPin("12a4")); assertFalse(PinHasher.isValidPin("123456789"))
    }

    @Test fun lockoutEscalates() {
        assertEquals(0L, LockoutPolicy.lockoutMillis(4))
        assertEquals(30_000L, LockoutPolicy.lockoutMillis(5))
        assertEquals(60_000L, LockoutPolicy.lockoutMillis(6))
        assertEquals(30 * 60_000L, LockoutPolicy.lockoutMillis(50))
    }
}

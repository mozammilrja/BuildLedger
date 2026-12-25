package com.buildledger.core.security

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.CipherOutputStream
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

class RecoveryVaultTest {
    @get:Rule val tmp = TemporaryFolder()
    private val x = { b: ByteArray -> b.map { (it.toInt() xor 0x5A).toByte() }.toByteArray() }
    private fun vault(name: String) = RecoveryVault(File(tmp.root, name), x, x)
    private val body = ByteArray(3_000_000) { (it * 13 + it / 251).toByte() }
    private fun backup(v: RecoveryVault) = ByteArrayOutputStream().also { o -> BackupCrypto.encrypt(v.load()!!, o) { it.write(body) } }.toByteArray()
    private fun open(secret: String, b: ByteArray) = BackupCrypto.decrypt(secret.toCharArray(), b.inputStream()) { it.readBytes() }

    @Test fun recoveryKey_survivesWriting_andNoticesMistakes() {
        repeat(200) {
            val k = RecoveryKey.generate(); assertEquals(44, k.length); val secret = RecoveryKey.parse(k)!!
            assertArrayEquals(secret, RecoveryKey.parse(k.lowercase().replace("-", "  "))); assertEquals(k, RecoveryKey.format(secret))
            assertArrayEquals(secret, RecoveryKey.parse(k.replace('1', 'l').replace('0', 'O')))
            val at = SecureRandom().nextInt(k.length).let { i -> if (k[i] == '-') i + 1 else i }; val other = if (k[at] == '7') '8' else '7'
            assertNull("changed at $at", RecoveryKey.parse(k.replaceRange(at, at + 1, other.toString())))
        }
        assertNull(RecoveryKey.parse("")); assertNull(RecoveryKey.parse("correct horse battery")); assertNull(RecoveryKey.parse("U".repeat(36)))
    }

    @Test fun passwordOrRecoveryKey_opensABackup_onAnotherPhone() {
        val phone = vault("a"); val key = phone.create("correct horse".toCharArray()); val b = backup(phone)
        assertArrayEquals(body, open("correct horse", b)); assertArrayEquals(body, open(key, b)); assertArrayEquals(body, open(key.lowercase(), b))
        for (bad in listOf("correct horsf", "", RecoveryKey.generate())) assertThrows(bad, BackupCrypto.WrongPasswordException::class.java) { open(bad, b) }
        // The new phone continues with the same vault, once.
        val new = vault("b"); var opened: RecoveryVault.Open? = null
        BackupCrypto.decrypt(key.toCharArray(), b.inputStream(), { opened = it }) { it.readBytes() }
        assertTrue(new.adopt(opened!!)); assertFalse("never replaced", new.adopt(opened!!)); assertTrue(new.verify("correct horse".toCharArray())); assertTrue(new.verify(key.toCharArray()))
        assertArrayEquals(body, open(key, backup(new)))
    }

    @Test fun changingSecrets_appliesToNewBackups_only() {
        val v = vault("a"); val key1 = v.create("correct horse".toCharArray()); val old = backup(v)
        val before = v.load()!!.master
        val key2 = v.beginChange("battery staple".toCharArray()); assertTrue("not before it is finished", v.verify("correct horse".toCharArray())); v.finishChange(); v.finishChange(); val new = backup(v)
        assertFalse("a new master key, not only a new lock", before.contentEquals(v.load()!!.master)); assertArrayEquals(before, v.previous()!!.master); assertTrue(v.pending() == null && v.changedHere())
        assertNotEquals(key1, key2); assertArrayEquals(body, open("battery staple", new)); assertArrayEquals(body, open(key2, new))
        assertThrows(BackupCrypto.WrongPasswordException::class.java) { open("correct horse", new) }; assertThrows(BackupCrypto.WrongPasswordException::class.java) { open(key1, new) }
        assertArrayEquals(body, open("correct horse", old)); assertArrayEquals(body, open(key1, old))
        assertThrows(IllegalStateException::class.java) { v.create("another one".toCharArray()) }
        assertThrows(IllegalArgumentException::class.java) { v.beginChange("short".toCharArray()) }; assertTrue(v.verify("battery staple".toCharArray()))
    }

    @Test fun aCancelledChange_leavesEverythingAsItWas() {
        val v = vault("a"); val key = v.create("correct horse".toCharArray()); v.beginChange("battery staple".toCharArray()); v.cancelChange(); v.finishChange()
        assertTrue(v.verify(key.toCharArray())); assertFalse(v.verify("battery staple".toCharArray())); assertTrue(v.previous() == null)
    }

    @Test fun changedOrCutBackups_areRefused_everywhere() {
        val v = vault("a"); v.create("correct horse".toCharArray()); val b = backup(v)
        for (at in listOf(8, 12, 30, 60, 200, b.size / 2, b.size - 1)) assertThrows("changed at $at", Exception::class.java) { open("correct horse", b.copyOf().also { it[at] = (it[at] + 1).toByte() }) }
        for (n in listOf(5, 7, 9, 100, b.size - 1, b.size - (1 shl 20))) assertThrows("cut to $n", Exception::class.java) { open("correct horse", b.copyOf(n)) }
    }

    @Test fun secretsAreNotOnDisk() {
        val v = vault("a"); val key = v.create("correct horse".toCharArray()); val files = File(tmp.root, "a").listFiles()!!; assertEquals(listOf("vault.enc"), files.map { it.name })
        val raw = String(files.single().readBytes(), Charsets.ISO_8859_1) + String(x(files.single().readBytes()), Charsets.ISO_8859_1)
        assertFalse(raw.contains("correct horse")); assertFalse(raw.contains(key)); assertFalse(raw.contains(String(RecoveryKey.parse(key)!!, Charsets.ISO_8859_1)))
        assertNotNull(v.load())
    }

    /** Written the way 1.0.0 and 1.1.0 wrote it: those files must stay readable for good. */
    @Test fun version1Backups_stillOpen() {
        val salt = ByteArray(16) { 3 }; val iv = ByteArray(12) { 5 }; val it310 = byteArrayOf(0, 4, 0xBA.toByte(), 0xF0.toByte()); val o = ByteArrayOutputStream()
        o.write("BLBAK1".toByteArray()); o.write(1); o.write(it310); o.write(salt); o.write(iv)
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, SecretKeySpec(BackupCrypto.deriveKey("correct horse".toCharArray(), salt, 310_000), "AES"), GCMParameterSpec(128, iv)); updateAAD("BLBAK1".toByteArray()) }
        CipherOutputStream(o, c).use { it.write(body) }
        assertArrayEquals(body, open("correct horse", o.toByteArray())); assertThrows(BackupCrypto.WrongPasswordException::class.java) { open("wrong horse", o.toByteArray()) }
    }
}

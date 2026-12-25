package com.buildledger.core.security

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException

class CloudKeysTest {
    private val a = CloudKeys(ByteArray(32) { 1 }); private val b = CloudKeys(ByteArray(32) { 2 })
    private fun seal(k: CloudKeys, purpose: String, d: ByteArray) = ByteArrayOutputStream().also { k.encrypt(purpose, d.inputStream(), it) }.toByteArray()
    private fun open(k: CloudKeys, purpose: String, d: ByteArray) = ByteArrayOutputStream().also { k.decrypt(purpose, d.inputStream(), it) }.toByteArray()

    @Test fun namesAreStablePerVault_andDifferBetweenVaults() {
        assertEquals(a.vaultId, CloudKeys(ByteArray(32) { 1 }).vaultId); assertNotEquals(a.vaultId, b.vaultId)
        assertEquals(a.fileId("x"), CloudKeys(ByteArray(32) { 1 }).fileId("x")); assertNotEquals(a.fileId("x"), b.fileId("x")); assertNotEquals(a.fileId("x"), a.fileId("y"))
        // Names stored in the cloud must never change, or every photo would be uploaded again.
        assertEquals(32, a.vaultId.length); assertEquals(40, a.fileId("x").length)
    }
    @Test fun roundTrip_andEveryKindOfTampering() {
        val d = ByteArray(200_000) { (it * 7).toByte() }; val s = seal(a, "one", d); assertArrayEquals(d, open(a, "one", s)); assertArrayEquals(ByteArray(0), open(a, "e", seal(a, "e", ByteArray(0))))
        assertThrows(IOException::class.java) { open(a, "two", s) }; assertThrows(IOException::class.java) { open(b, "one", s) }
        assertThrows(IOException::class.java) { open(a, "one", s.copyOf(s.size - 70_000)) }; assertThrows(IOException::class.java) { open(a, "one", s.copyOf().also { it[100_000] = (it[100_000] + 1).toByte() }) }
    }
}

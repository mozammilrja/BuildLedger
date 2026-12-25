package com.buildledger.core.security

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.security.MessageDigest

class SecureFilesTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var dir: File
    /** Stands in for the Keystore: changes the bytes, so a key stored unwrapped would be noticed. */
    private val wrap = { b: ByteArray -> b.map { (it.toInt() xor 0x5A).toByte() }.toByteArray() }
    private fun files(key: String = "key") = SecureFiles(File(tmp.root, key), wrap, wrap)
    private val content = ByteArray(300_000) { (it * 31 + it / 977).toByte() }.also { "SECRET BILL 22400".toByteArray().copyInto(it, 1000) }
    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    private fun File.has(text: String) = String(readBytes(), Charsets.ISO_8859_1).contains(text)

    @Before fun setUp() { dir = tmp.newFolder("attachments") }

    @Test fun roundTrip_unreadableOnDisk_andReportsThePlainHash() {
        val f = File(dir, "a.jpg"); val w = files().write(content.inputStream(), f)
        assertEquals(content.size.toLong(), w.sizeBytes); assertEquals(sha(content), w.sha256)
        assertTrue(files().isEncrypted(f)); assertFalse(f.has("SECRET BILL"))
        assertArrayEquals(content, files().readBytes(f)) // a new instance: the stored key works after a restart
    }

    @Test fun sizesAroundTheSegmentLimits() = listOf(0, 1, 4095, 4096, 4097, 8192, 70_000).forEach { n ->
        val f = File(dir, "s$n.bin"); val b = content.copyOf(n); files().write(b.inputStream(), f); assertArrayEquals("$n", b, files().readBytes(f))
    }

    @Test fun changedCutOrSwappedFiles_areRefused() {
        val s = files(); val f = File(dir, "a.jpg"); s.write(content.inputStream(), f); val good = f.readBytes()
        for (at in listOf(9, 60, good.size / 2, good.size - 1)) {
            f.writeBytes(good.copyOf().also { it[at] = (it[at] + 1).toByte() }); assertThrows("changed at $at", IOException::class.java) { s.readBytes(f) }
        }
        f.writeBytes(good.copyOf(good.size - 5000)); assertThrows("cut", IOException::class.java) { s.readBytes(f) }
        File(dir, "b.jpg").writeBytes(good); assertThrows("swapped", IOException::class.java) { s.readBytes(File(dir, "b.jpg")) }
        f.writeBytes(good); assertThrows("other key", IOException::class.java) { files("other").readBytes(f) }
    }

    @Test fun plainFileFrom100_isReadable_thenConverted_once() {
        val s = files(); val f = File(dir, "old.pdf").apply { writeBytes(content) }
        assertArrayEquals(content, s.readBytes(f)); assertEquals(content.size.toLong(), s.channel(f).use { it.size() })
        assertTrue(s.encryptInPlace(f)); assertTrue(s.isEncrypted(f)); assertFalse(f.has("SECRET BILL")); assertArrayEquals(content, s.readBytes(f))
        assertFalse("already done", s.encryptInPlace(f)); assertEquals(listOf("old.pdf"), dir.list()!!.toList())
    }

    @Test fun failedConversion_leavesTheOriginal() {
        val f = File(dir, "old.pdf").apply { writeBytes(content) }
        val broken = SecureFiles(File(tmp.root, "nokey"), { throw IllegalStateException("keystore") }, wrap)
        assertThrows(IllegalStateException::class.java) { broken.encryptInPlace(f) }
        assertArrayEquals(content, f.readBytes()); assertEquals(listOf("old.pdf"), dir.list()!!.toList())
    }

    @Test fun failedWrite_leavesNothing() {
        val bad = object : InputStream() { var n = 0; override fun read(): Int = if (n++ < 9000) 1 else throw IOException("disk") }
        assertThrows(IOException::class.java) { files().write(bad, File(dir, "x.jpg")) }; assertEquals(0, dir.list()!!.size)
    }

    @Test fun anyPartCanBeRead_asPdfViewersDo() {
        val s = files(); val f = File(dir, "a.pdf"); s.write(content.inputStream(), f)
        s.channel(f).use { ch ->
            assertEquals(content.size.toLong(), ch.size())
            for ((at, n) in listOf(299_990 to 10, 0 to 20, 4090 to 20, 150_000 to 9000)) {
                ch.position(at.toLong()); val b = ByteBuffer.allocate(n); while (b.hasRemaining() && ch.read(b) >= 0) Unit
                assertArrayEquals("$at", content.copyOfRange(at, at + n), b.array())
            }
        }
    }

    @Test fun manyThreadsAtFirstUse_shareOneKey() {
        val s = files(); val pool = java.util.concurrent.Executors.newFixedThreadPool(8)
        (0 until 40).map { i -> pool.submit { s.write("file $i".byteInputStream(), File(dir, "$i.txt")) } }.forEach { it.get() }; pool.shutdown()
        repeat(40) { assertEquals("file $it", String(files().readBytes(File(dir, "$it.txt")))) }
    }

    @Test fun theKeyIsStoredWrapped() {
        files().write(content.inputStream(), File(dir, "a.jpg"))
        assertFalse(File(tmp.root, "key").has("type.googleapis.com"))
    }
}

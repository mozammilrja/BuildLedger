package com.buildledger.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.media.ExifInterface
import android.provider.OpenableColumns
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.buildledger.core.data.files.FileStore
import com.buildledger.core.security.SecureFiles
import com.buildledger.core.ui.AttachmentProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/** Encrypted photos and documents with the real Keystore, image decoder, PDF renderer and content provider. Removes only its own files. */
@RunWith(AndroidJUnit4::class)
class SecureAttachmentsTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val store = FileStore(ctx, Dispatchers.IO)
    private val made = mutableListOf<String?>()
    @After fun tearDown() = runBlocking { made.forEach { store.delete(it, null) } }

    private fun pdf(): ByteArray = java.io.ByteArrayOutputStream().also { out ->
        PdfDocument().apply { repeat(3) { i -> val p = startPage(PdfDocument.PageInfo.Builder(595, 842, i + 1).create()); p.canvas.drawText("SECRET PAGE $i", 50f, 80f, Paint().apply { textSize = 30f }); finishPage(p) }; writeTo(out); close() }
    }.toByteArray()
    private fun jpeg(): ByteArray = java.io.ByteArrayOutputStream().also { Bitmap.createBitmap(1600, 1200, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED); compress(Bitmap.CompressFormat.JPEG, 90, it) } }.toByteArray()
    private fun import(bytes: ByteArray, name: String, mime: String) = runBlocking {
        val src = File(ctx.cacheDir, name).apply { writeBytes(bytes) }
        store.importFile(src, name, mime).also { src.delete(); made += it.relativePath; made += it.thumbnailPath }
    }

    @Test fun photo_andThumbnail_areEncrypted_andDecode() {
        val bytes = jpeg(); val s = import(bytes, "t.jpg", "image/jpeg"); val secure = SecureFiles.get(ctx)
        assertEquals(1600, s.width); assertEquals(1200, s.height); assertNotNull(s.thumbnailPath)
        listOf(s.relativePath, s.thumbnailPath!!).forEach { p ->
            val f = store.resolve(p); assertTrue(secure.isEncrypted(f)); assertNull("not an image to anyone else", BitmapFactory.decodeFile(f.path)); assertNotNull(store.open(f).use { BitmapFactory.decodeStream(it) })
        }
        assertArrayEquals(bytes, secure.readBytes(store.resolve(s.relativePath)))
    }

    /** The time a camera wrote into the photo: with its time zone that moment, without one the time here. (It used to be taken for London time, so an evening here became the next day.) */
    @Test fun whenAPhotoWasTaken() {
        fun taken(at: String?, zone: String?): Long? { val f = File(ctx.cacheDir, "exif.jpg").apply { writeBytes(jpeg()) }
            ExifInterface(f.path).apply { setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, at); if (zone != null) setAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL, zone); saveAttributes() }; return import(f.readBytes(), "exif.jpg", "image/jpeg").takenAt }
        val evening = LocalDateTime.of(2026, 12, 24, 20, 15); assertEquals(evening.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), taken("2026:12:24 20:15:00", null)); assertEquals(evening.toInstant(ZoneOffset.ofHoursMinutes(5, 30)).toEpochMilli(), taken("2026:12:24 20:15:00", "+05:30"))
        assertNull(taken(null, null)); assertNull("a camera whose clock was never set", taken("0000:00:00 00:00:00", null))
    }

    @Test fun pdf_rendersFromTheEncryptedFile() {
        val f = store.resolve(import(pdf(), "t.pdf", "application/pdf").relativePath)
        SecureFiles.get(ctx).descriptor(ctx, f).use { fd -> PdfRenderer(fd).use { r ->
            assertEquals(3, r.pageCount)
            r.openPage(2).use { p -> val b = Bitmap.createBitmap(595, 842, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }; p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                assertTrue("text was drawn", (0 until 595 step 1).any { x -> (50 until 90).any { y -> b.getPixel(x, y) != Color.WHITE } }) }
        } }
    }

    @Test fun sharing_givesTheOriginal_toTheGrantedAppOnly() {
        val bytes = pdf(); val f = store.resolve(import(bytes, "s.pdf", "application/pdf").relativePath)
        val uri = AttachmentProvider.uriFor(ctx, f)!!
        assertArrayEquals(bytes, ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() })
        ctx.contentResolver.query(uri, null, null, null, null)!!.use { c -> c.moveToFirst(); assertEquals(bytes.size.toLong(), c.getLong(c.getColumnIndexOrThrow(OpenableColumns.SIZE))) }
        assertEquals("application/pdf", ctx.contentResolver.getType(uri))
        val info = ctx.packageManager.resolveContentProvider(ctx.packageName + ".attachments", 0)!!
        assertFalse(info.exported); assertTrue(info.grantUriPermissions)
        // Only stored attachments, never the database, keys or settings.
        val base = uri.buildUpon().path("/").build()
        for (bad in listOf("../databases/buildledger.db", "..", "x/y", "missing.pdf")) assertTrue(bad, runCatching { ctx.contentResolver.openInputStream(base.buildUpon().appendPath(bad).build())!!.close() }.isFailure)
        for (key in listOf("db.key.enc", "db.derived.enc", "files.key.enc")) assertNull(AttachmentProvider.uriFor(ctx, File(ctx.noBackupFilesDir, key)))
        assertTrue("write refused", runCatching { ctx.contentResolver.openOutputStream(uri)!!.close() }.isFailure)
    }

    @Test fun filesFromVersion100_areConvertedOnce() = runBlocking {
        val old = File(store.root, "old-${System.nanoTime()}.pdf").apply { writeBytes(pdf()) }; made += old.relativeTo(ctx.filesDir).path; val before = old.readBytes()
        assertTrue(store.encryptExisting().first >= 1); assertTrue(SecureFiles.get(ctx).isEncrypted(old)); assertArrayEquals(before, SecureFiles.get(ctx).readBytes(old))
        assertEquals(0 to 0, store.encryptExisting())
    }
}

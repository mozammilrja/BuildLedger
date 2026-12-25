package com.buildledger.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.buildledger.core.data.ocr.OcrService
import com.buildledger.core.model.Money
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate

/** The bundled ML Kit model reads a printed bill on the device, with no network and no telemetry uploader packaged. */
@RunWith(AndroidJUnit4::class)
class OfflineOcrTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun readsVendorDateAndTotalFromAPrintedBill(): Unit = runBlocking {
        val bmp = Bitmap.createBitmap(1200, 900, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp).apply { drawColor(Color.WHITE) }
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 54f; typeface = Typeface.DEFAULT_BOLD }
        listOf("GUPTA BUILDING MATERIALS", "Bill No: INV-408", "Date: 01/12/2026", "Cement 50kg bags  56550", "Grand Total 56550")
            .forEachIndexed { i, line -> c.drawText(line, 60f, 140f + i * 150f, p) }
        val f = File(ctx.cacheDir, "ocr-bill.jpg"); f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        val t0 = System.nanoTime()
        val r = OcrService(ctx, Dispatchers.IO).recognize(f)
        android.util.Log.i("BLPerf", "OCR first run incl. model load: ${(System.nanoTime() - t0) / 1_000_000} ms")
        f.delete()
        assertTrue("lines: ${r.lines}", r.lines.isNotEmpty())
        assertEquals(Money.rupees(56_550), r.fields.total.value)
        assertEquals(LocalDate.of(2026, 12, 1), r.fields.date.value)
        assertTrue(r.fields.vendor.value.orEmpty().contains("GUPTA", ignoreCase = true))
        // ML Kit's usage logger must not even keep a local queue (its sending backend is removed from the manifest).
        Thread.sleep(3_000)
        val queue = ctx.databaseList().filter { "datatransport" in it && !it.endsWith("-journal") }
        val events = queue.sumOf { n -> android.database.sqlite.SQLiteDatabase.openDatabase(ctx.getDatabasePath(n).path, null, android.database.sqlite.SQLiteDatabase.OPEN_READONLY).use { d ->
            d.rawQuery("SELECT COUNT(*) FROM events", null).use { it.moveToFirst(); it.getInt(0) } } }
        android.util.Log.i("BLPerf", "ML Kit log databases: $queue, queued events: $events")
        assertEquals("queued usage events", 0, events)
    }
}

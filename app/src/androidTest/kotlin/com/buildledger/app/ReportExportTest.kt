package com.buildledger.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.media.ExifInterface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.buildledger.core.reporting.ExportFormat
import com.buildledger.core.reporting.Photo
import com.buildledger.core.reporting.Report
import com.buildledger.core.reporting.ReportExporter
import com.buildledger.core.reporting.ReportSection
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.zip.ZipFile

/** Every export format offline, with Sharma totals, a large table (pagination) and photos (orientation). */
@RunWith(AndroidJUnit4::class)
class ReportExportTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val dir = File(ctx.cacheDir, "export-test").apply { mkdirs() }
    @After fun clean() { dir.deleteRecursively() }

    private fun sharma(extraRows: Int = 0, photos: List<Photo> = emptyList()) = Report(
        "Project financial summary", "Sharma Residence · All dates", "25/12/2026 · 10:00",
        listOf(
            ReportSection.KeyValues("Totals", listOf("Total cost" to "₹2,81,835", "Total paid" to "₹2,63,800", "Gross dues" to "₹25,085",
                "Unverified overpayment" to "₹7,050", "Net difference" to "₹18,035"), highlight = setOf(4)),
            ReportSection.Table("Accounts", listOf("Account", "Cost", "Paid", "Due", "Overpaid", "Status"),
                listOf(listOf("A — Labour + Mistri", "₹12,250", "₹19,300", "₹0", "₹7,050", "Overpaid"),
                    listOf("B — Mistri work", "₹7,000", "₹4,500", "₹2,500", "₹0", "Due")) +
                    List(extraRows) { i -> listOf("Line ${i + 1}", "₹1,23,45,678.50", "₹${i},000", "₹0", "₹0", "Due") },
                numeric = setOf(1, 2, 3, 4), totals = listOf("Total", "₹2,81,835", "₹2,63,800", "₹25,085", "₹7,050", "")),
        ) + if (photos.isEmpty()) emptyList() else listOf(ReportSection.Photos("Site photos", photos)),
    )

    private fun file(r: Report, f: ExportFormat) = ReportExporter.writeFile(r, f, dir)

    @Test fun pdf_isPaginatedAndReadable() {
        val r = sharma(extraRows = 400)
        val pages = ReportExporter.countPages(r)
        assertTrue("expected several pages, got $pages", pages > 5)
        val f = file(r, ExportFormat.PDF)
        PdfRenderer(ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)).use { assertEquals(pages, it.pageCount) }
    }

    @Test fun xlsx_hasExactNumbersAndIndianFormat() {
        val f = file(sharma(), ExportFormat.XLSX)
        ZipFile(f).use { z ->
            val sheet = z.getInputStream(z.getEntry("xl/worksheets/sheet1.xml")).bufferedReader().readText()
            val styles = z.getInputStream(z.getEntry("xl/styles.xml")).bufferedReader().readText()
            assertTrue(sheet.contains("<v>281835</v>")); assertTrue(sheet.contains("<v>7050</v>"))
            assertTrue(styles.contains("##\\,##\\,##0.00"))
        }
    }

    @Test fun csv_json_text_keepRupeeFormatting() {
        val csv = file(sharma(), ExportFormat.CSV).readText()
        assertTrue(csv.contains("₹2,81,835") && csv.contains("₹18,035"))
        val json = JSONObject(file(sharma(), ExportFormat.JSON).readText())
        assertEquals("₹2,63,800", json.getJSONArray("sections").getJSONObject(0).getJSONObject("values").getString("Total paid"))
        assertTrue(file(sharma(), ExportFormat.TEXT).readText().contains("Unverified overpayment"))
    }

    @Test fun png_and_jpeg_decode_evenForLongReports() {
        listOf(ExportFormat.PNG, ExportFormat.JPEG).forEach { fmt ->
            val bmp = BitmapFactory.decodeFile(file(sharma(extraRows = 2000), fmt).path)
            assertNotNull(bmp); assertTrue(bmp!!.width >= 595); assertTrue(bmp.width.toLong() * bmp.height <= 21_000_000L)
        }
    }

    @Test fun photos_areEmbedded_rotatedAndCaptioned() {
        // A landscape JPEG whose EXIF says "rotate 90": it must come out portrait.
        val src = Bitmap.createBitmap(1600, 800, Bitmap.Config.ARGB_8888).apply { Canvas(this).drawColor(Color.rgb(200, 80, 40)) }
        val jpg = File(dir, "p.jpg"); jpg.outputStream().use { src.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        ExifInterface(jpg.path).apply { setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString()); saveAttributes() }
        val loaded = ReportExporter.loadPhoto(1000) { jpg.inputStream() }!!
        assertTrue("rotated to portrait", loaded.height > loaded.width); assertTrue(maxOf(loaded.width, loaded.height) <= 1000)
        val r = sharma(photos = List(6) { Photo(jpg.name, "North wall plaster $it", "22/12/2026") { jpg.inputStream() } })
        assertTrue(ReportExporter.countPages(r) >= 3) // photos paginate
        val pdf = file(r, ExportFormat.PDF)
        assertTrue("compressed PDF size ${pdf.length()}", pdf.length() < 25_000_000)
        assertTrue(file(r, ExportFormat.CSV).readText().contains("North wall plaster 0"))
    }
}

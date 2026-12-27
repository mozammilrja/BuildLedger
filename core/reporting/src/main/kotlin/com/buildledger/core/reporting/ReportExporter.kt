package com.buildledger.core.reporting

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.OutputStream
import java.math.BigDecimal
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Renders a [Report] in every supported format using only platform APIs:
 * PdfDocument for PDF, Canvas for PNG/JPEG, hand-written SpreadsheetML for XLSX. No network, no third-party SDKs.
 */
object ReportExporter {

    fun write(report: Report, format: ExportFormat, out: OutputStream) = when (format) {
        ExportFormat.PDF -> pdf(report, out)
        ExportFormat.CSV -> out.write(csv(report).toByteArray(Charsets.UTF_8))
        ExportFormat.XLSX -> xlsx(report, out)
        ExportFormat.JSON -> out.write(json(report).toByteArray(Charsets.UTF_8))
        ExportFormat.TEXT -> out.write(text(report).toByteArray(Charsets.UTF_8))
        ExportFormat.PNG -> image(report).let { it.compress(Bitmap.CompressFormat.PNG, 100, out); it.recycle() }
        ExportFormat.JPEG -> image(report).let { it.compress(Bitmap.CompressFormat.JPEG, 90, out); it.recycle() }
    }

    fun writeFile(report: Report, format: ExportFormat, dir: File): File {
        val safe = report.title.replace(Regex("[^A-Za-z0-9]+"), "_").trim('_').take(40)
        val f = File(dir, "${safe}_${System.currentTimeMillis() / 1000}.${format.extension}")
        f.outputStream().use { write(report, format, it) }
        return f
    }

    private fun photoLine(p: Photo) = listOf(p.caption.ifBlank { "Site photo" }, p.date, p.name)

    // ---------- CSV (RFC 4180, UTF-8 with BOM so Excel shows ₹ correctly) ----------
    fun csv(r: Report): String = buildString {
        append('\uFEFF')
        fun row(cells: List<String>) = appendLine(cells.joinToString(",") { c -> if (c.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + c.replace("\"", "\"\"") + "\"" else c })
        row(listOf(r.title)); row(listOf(r.subtitle)); row(listOf("Generated", r.generatedAt)); appendLine()
        r.sections.forEach { s ->
            row(listOf(s.heading))
            when (s) {
                is ReportSection.KeyValues -> s.rows.forEach { row(listOf(it.first, it.second)) }
                is ReportSection.Table -> { row(s.columns); s.rows.forEach(::row); s.totals?.let(::row) }
                is ReportSection.Paragraph -> row(listOf(s.text))
                is ReportSection.Photos -> { row(listOf("Caption", "Date", "File")); s.items.forEach { row(photoLine(it)) } }
            }
            appendLine()
        }
    }

    // ---------- Plain text ----------
    fun text(r: Report): String = buildString {
        appendLine(r.title.uppercase()); appendLine(r.subtitle); appendLine("Generated ${r.generatedAt}"); appendLine("=".repeat(48))
        r.sections.forEach { s ->
            appendLine(); appendLine(s.heading); appendLine("-".repeat(s.heading.length))
            when (s) {
                is ReportSection.KeyValues -> { val w = s.rows.maxOfOrNull { it.first.length } ?: 0; s.rows.forEach { appendLine(it.first.padEnd(w + 2) + it.second) } }
                is ReportSection.Table -> {
                    val all = listOf(s.columns) + s.rows + listOfNotNull(s.totals)
                    val widths = s.columns.indices.map { i -> all.maxOf { it.getOrElse(i) { "" }.length } }
                    all.forEachIndexed { ri, row ->
                        appendLine(row.mapIndexed { i, c -> if (i in s.numeric) c.padStart(widths.getOrElse(i) { 0 }) else c.padEnd(widths.getOrElse(i) { 0 }) }.joinToString("  ").trimEnd())
                        if (ri == 0) appendLine(widths.joinToString("  ") { "-".repeat(it) })
                    }
                }
                is ReportSection.Paragraph -> appendLine(s.text)
                is ReportSection.Photos -> s.items.forEach { appendLine(photoLine(it).joinToString(" · ")) }
            }
        }
        appendLine(); appendLine(r.footer)
    }

    // ---------- JSON ----------
    fun json(r: Report): String {
        fun q(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t") + "\""
        return buildString {
            append("{\"title\":${q(r.title)},\"subtitle\":${q(r.subtitle)},\"generatedAt\":${q(r.generatedAt)},\"sections\":[")
            append(r.sections.joinToString(",") { s ->
                when (s) {
                    is ReportSection.KeyValues -> "{\"heading\":${q(s.heading)},\"values\":{" + s.rows.joinToString(",") { "${q(it.first)}:${q(it.second)}" } + "}}"
                    is ReportSection.Table -> "{\"heading\":${q(s.heading)},\"rows\":[" + (s.rows + listOfNotNull(s.totals)).joinToString(",") { row ->
                        "{" + s.columns.mapIndexed { i, c -> "${q(c)}:${q(row.getOrElse(i) { "" })}" }.joinToString(",") + "}" } + "]}"
                    is ReportSection.Paragraph -> "{\"heading\":${q(s.heading)},\"text\":${q(s.text)}}"
                    is ReportSection.Photos -> "{\"heading\":${q(s.heading)},\"photos\":[" + s.items.joinToString(",") { p ->
                        "{\"caption\":${q(p.caption)},\"date\":${q(p.date)},\"file\":${q(p.name)}}" } + "]}"
                }
            })
            append("]}")
        }
    }

    // ---------- XLSX (Office Open XML workbook, inline strings, exact numbers) ----------

    /**
     * Exact numeric value of a formatted cell ("₹2,81,835.50", "−₹7,050", "1,239 sq ft", "75.4%"), or null for text.
     * Never goes through floating point: the cell value is the decimal text itself.
     */
    fun numericValue(text: String): BigDecimal? {
        val t = text.trim().replace('−', '-').replace("₹", "").replace(",", "").removeSuffix("%").trim()
        val m = Regex("""^(-?\d+(?:\.\d+)?)(?:\s*(?:sq ft|cu ft|cft|kg|bags?|boxes?|days?|d|nos|m³|m))?$""").matchEntire(t) ?: return null
        return m.groupValues[1].toBigDecimalOrNull()
    }

    fun xlsx(r: Report, out: OutputStream) {
        fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
        // style 0 = text, 1 = bold heading, 2 = rupees with Indian grouping, 3 = plain number
        data class Cell(val text: String, val style: Int = 0, val number: BigDecimal? = null)
        val rows = mutableListOf<List<Cell>>()
        rows += listOf(Cell(r.title, 1)); rows += listOf(Cell(r.subtitle)); rows += listOf(Cell("Generated ${r.generatedAt}")); rows += emptyList<Cell>()
        r.sections.forEach { s ->
            rows += listOf(Cell(s.heading, 1))
            when (s) {
                is ReportSection.KeyValues -> s.rows.forEach { (k, v) -> rows += listOf(Cell(k), Cell(v, if (v.contains('₹')) 2 else 3, numericValue(v))) }
                is ReportSection.Table -> {
                    rows += s.columns.map { Cell(it, 1) }
                    (s.rows + listOfNotNull(s.totals)).forEach { row ->
                        rows += row.mapIndexed { ci, c -> if (ci in s.numeric) Cell(c, if (c.contains('₹')) 2 else 3, numericValue(c)) else Cell(c) }
                    }
                }
                is ReportSection.Paragraph -> rows += listOf(Cell(s.text))
                is ReportSection.Photos -> { rows += listOf(Cell("Caption", 1), Cell("Date", 1), Cell("File", 1)); s.items.forEach { p -> rows += photoLine(p).map { Cell(it) } } }
            }
            rows += emptyList<Cell>()
        }
        fun col(i: Int): String { var n = i + 1; var s = ""; while (n > 0) { val m = (n - 1) % 26; s = ('A' + m) + s; n = (n - 1) / 26 }; return s }
        val widths = (0 until (rows.maxOfOrNull { it.size } ?: 1)).map { i -> (rows.maxOfOrNull { it.getOrNull(i)?.text?.length ?: 0 } ?: 10).coerceIn(10, 60) }
        val sheet = buildString {
            append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?><worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><cols>""")
            widths.forEachIndexed { i, w -> append("<col min=\"${i + 1}\" max=\"${i + 1}\" width=\"${w + 2}\" customWidth=\"1\"/>") }
            append("</cols><sheetData>")
            rows.forEachIndexed { ri, row ->
                append("<row r=\"${ri + 1}\">")
                row.forEachIndexed { ci, cell ->
                    val ref = "${col(ci)}${ri + 1}"
                    if (cell.number != null) append("<c r=\"$ref\" s=\"${cell.style}\"><v>${cell.number.toPlainString()}</v></c>")
                    else append("<c r=\"$ref\" s=\"${if (cell.style == 1) 1 else 0}\" t=\"inlineStr\"><is><t xml:space=\"preserve\">${esc(cell.text)}</t></is></c>")
                }
                append("</row>")
            }
            append("</sheetData></worksheet>")
        }
        // Indian grouping (1,23,45,678.00): Excel conditional sections for crores, lakhs and the rest.
        val inr = esc("""[>=10000000]"₹"##\,##\,##\,##0.00;[>=100000]"₹"##\,##\,##0.00;"₹"#,##0.00""")
        val styles = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><numFmts count="1"><numFmt numFmtId="164" formatCode="$inr"/></numFmts><fonts count="2"><font><sz val="11"/><name val="Calibri"/></font><font><b/><sz val="11"/><name val="Calibri"/></font></fonts><fills count="2"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill></fills><borders count="1"><border/></borders><cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs><cellXfs count="4"><xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/><xf numFmtId="0" fontId="1" fillId="0" borderId="0" xfId="0" applyFont="1"/><xf numFmtId="164" fontId="0" fillId="0" borderId="0" xfId="0" applyNumberFormat="1"/><xf numFmtId="4" fontId="0" fillId="0" borderId="0" xfId="0" applyNumberFormat="1"/></cellXfs></styleSheet>"""
        ZipOutputStream(out).use { z ->
            fun put(name: String, content: String) { z.putNextEntry(ZipEntry(name)); z.write(content.toByteArray(Charsets.UTF_8)); z.closeEntry() }
            put("[Content_Types].xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/><Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/></Types>""")
            put("_rels/.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>""")
            put("xl/workbook.xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets><sheet name="${esc(r.title.take(31).replace(Regex("[\\\\/*?:\\[\\]]"), " "))}" sheetId="1" r:id="rId1"/></sheets></workbook>""")
            put("xl/_rels/workbook.xml.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/><Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/></Relationships>""")
            put("xl/styles.xml", styles)
            put("xl/worksheets/sheet1.xml", sheet)
        }
    }

    // ---------- Layout shared by PDF and image ----------
    private const val PAGE_W = 595 // A4 at 72 dpi
    private const val PAGE_H = 842
    private const val MARGIN = 40f
    private const val FOOTER = 24f
    /** Photos are downscaled to about 150 dpi at their printed size (compression; keeps PDFs small). */
    private const val PHOTO_DPI = 150f
    private const val PHOTO_MAX_H = 330f
    private const val MIN_NUMERIC_PT = 6f
    /** ARGB_8888 budget for [image]: 20 MP = 80 MB, below the 100 MB limit for drawing one bitmap. */
    const val IMAGE_MAX_PIXELS = 20_000_000f
    /** Smaller budget for on-screen previews (about four A4 pages at 2×). */
    const val PREVIEW_MAX_PIXELS = 8_000_000f

    private class Painter(val canvasProvider: () -> Canvas, val newPage: () -> Unit, val pageHeight: Float) {
        var y = MARGIN
        val title = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 18f; typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD); color = Color.BLACK }
        val heading = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 12f; typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD); color = Color.BLACK }
        val small = Paint(heading).apply { textSize = 9f }
        val body = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 9f; typeface = Typeface.SANS_SERIF; color = Color.rgb(40, 40, 40) }
        val mono = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 9f; typeface = Typeface.MONOSPACE; color = Color.BLACK }
        val muted = Paint(body).apply { color = Color.rgb(98, 98, 98) }
        val accent = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(215, 25, 41) }
        val line = Paint().apply { color = Color.rgb(221, 221, 221); strokeWidth = 0.7f }
        val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
        /** Called after a page break (e.g. to repeat a table header). */
        var onBreak: (() -> Unit)? = null
        fun ensure(h: Float) { if (y + h > pageHeight - MARGIN - FOOTER) { newPage(); y = MARGIN; onBreak?.invoke() } }
        fun text(s: String, x: Float, p: Paint) = canvasProvider().drawText(s, x, y, p)
    }

    /** Decodes a photo bounded to [maxPx] on its long side and applies its EXIF orientation. Null if unreadable. */
    fun loadPhoto(maxPx: Int, open: () -> java.io.InputStream): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open().use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxPx) sample *= 2
        val raw = open().use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) } ?: return null
        val m = Matrix()
        when (open().use { ExifInterface(it) }.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f); ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f); ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { m.postRotate(90f); m.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSVERSE -> { m.postRotate(270f); m.postScale(-1f, 1f) }
        }
        val scale = maxPx.toFloat() / maxOf(raw.width, raw.height)
        if (scale < 1f) m.postScale(scale, scale)
        if (m.isIdentity) raw else Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true).also { if (it !== raw) raw.recycle() }
    }.getOrNull()

    private fun draw(r: Report, p: Painter) {
        val width = PAGE_W - 2 * MARGIN
        p.canvasProvider().drawRect(MARGIN, p.y, MARGIN + 28f, p.y + 3f, p.accent); p.y += 20f
        p.text(r.title, MARGIN, p.title); p.y += 16f
        wrap(r.subtitle, p.muted, width).forEach { p.text(it, MARGIN, p.muted); p.y += 12f }
        p.text("Generated ${r.generatedAt}", MARGIN, p.muted); p.y += 18f
        r.sections.forEach { s ->
            p.ensure(40f)
            wrap(s.heading, p.heading, width).forEach { p.text(it, MARGIN, p.heading); p.y += 14f }
            p.y -= 8f
            p.canvasProvider().drawLine(MARGIN, p.y, MARGIN + width, p.y, p.line); p.y += 12f
            when (s) {
                is ReportSection.KeyValues -> s.rows.forEachIndexed { i, (k, v) ->
                    val vw = p.mono.measureText(v)
                    val keyLines = wrap(k, if (i in s.highlight) p.small else p.body, width - vw - 12f)
                    p.ensure(13f * keyLines.size + 1f)
                    keyLines.forEachIndexed { li, kl ->
                        p.text(kl, MARGIN, if (i in s.highlight) p.small else p.body)
                        if (li == 0) p.canvasProvider().drawText(v, MARGIN + width - vw, p.y, p.mono)
                        p.y += 13f
                    }
                }
                is ReportSection.Table -> {
                    val weights = s.widths?.takeIf { it.size == s.columns.size } ?: s.columns.indices.map { i -> if (i == 0) 2.2f else 1f }
                    val total = weights.sum().coerceAtLeast(1f)
                    val xs = weights.runningFold(0f) { a, w -> a + w / total * width }
                    fun row(cells: List<String>, paint: Paint) {
                        // A second line where the text needs it, if the table says how wide its columns are.
                        val lines = cells.mapIndexed { i, c -> if (s.widths == null || i in s.numeric || i >= xs.size - 1) listOf(c) else wrap(c, paint, xs[i + 1] - xs[i] - 4f) }; val more = 11f * ((lines.maxOfOrNull { it.size } ?: 1) - 1)
                        p.ensure(14f + more)
                        cells.forEachIndexed { i, c ->
                            if (i >= xs.size - 1) return@forEachIndexed
                            val numeric = i in s.numeric
                            val maxW = (xs[i + 1] - xs[i]) - 4f
                            if (numeric) {
                                // Amounts are never cut: shrink the font for this cell (down to 6 pt) until it fits.
                                var font = p.mono
                                if (font.measureText(c) > maxW) {
                                    font = Paint(p.mono)
                                    while (font.textSize > MIN_NUMERIC_PT && font.measureText(c) > maxW) font.textSize = (font.textSize - 0.5f).coerceAtLeast(MIN_NUMERIC_PT)
                                }
                                p.canvasProvider().drawText(c, MARGIN + xs[i + 1] - font.measureText(c) - 2f, p.y, font)
                            } else {
                                lines[i].forEachIndexed { li, l -> var t = l; while (t.length > 1 && paint.measureText(t) > maxW) t = t.dropLast(2) + "…"
                                    p.canvasProvider().drawText(t, MARGIN + xs[i], p.y + 11f * li, paint) }
                            }
                        }
                        p.y += 13f + more
                    }
                    row(s.columns, p.small)
                    // A table that continues on the next page repeats its header.
                    p.onBreak = { p.text("${s.heading} (continued)", MARGIN, p.muted); p.y += 13f; row(s.columns, p.small) }
                    s.rows.forEach { row(it, p.body) }
                    s.totals?.let { p.ensure(16f); p.canvasProvider().drawLine(MARGIN, p.y - 9f, MARGIN + width, p.y - 9f, p.line); row(it, p.small) }
                    p.onBreak = null
                }
                is ReportSection.Paragraph -> s.text.split("\n").flatMap { wrap(it, p.body, width) }.forEach { p.ensure(13f); p.text(it, MARGIN, p.body); p.y += 13f }
                is ReportSection.Photos -> s.items.forEach { ph ->
                    val maxPx = (maxOf(width, PHOTO_MAX_H) * PHOTO_DPI / 72f).toInt()
                    val bmp = loadPhoto(maxPx, ph.open)
                    if (bmp == null) { p.ensure(13f); p.text("${ph.caption.ifBlank { ph.name }} — photo file unavailable", MARGIN, p.muted); p.y += 13f; return@forEach }
                    val scale = minOf(width / bmp.width, PHOTO_MAX_H / bmp.height)
                    val w = bmp.width * scale; val h = bmp.height * scale
                    p.ensure(h + 30f)
                    p.canvasProvider().drawBitmap(bmp, Rect(0, 0, bmp.width, bmp.height), RectF(MARGIN, p.y, MARGIN + w, p.y + h), p.bitmapPaint)
                    bmp.recycle()
                    p.y += h + 12f
                    wrap("${ph.caption.ifBlank { "Site photo" }} · ${ph.date}", p.body, width).forEach { p.text(it, MARGIN, p.body); p.y += 12f }
                    p.y += 8f
                }
            }
            p.y += 12f
        }
        p.ensure(20f)
        wrap(r.footer, p.muted, width).forEach { p.ensure(12f); p.text(it, MARGIN, p.muted); p.y += 12f }
    }

    internal fun wrap(text: String, paint: Paint, width: Float): List<String> {
        val lines = mutableListOf<String>(); var cur = ""
        text.split(" ").forEach { w -> val t = if (cur.isEmpty()) w else "$cur $w"; if (paint.measureText(t) > width && cur.isNotEmpty()) { lines += cur; cur = w } else cur = t }
        if (cur.isNotEmpty()) lines += cur
        return lines.ifEmpty { listOf("") }
    }

    /** A4 PDF, paginated, with "Page n of m" and the report title on every page. */
    fun pdf(r: Report, out: OutputStream) {
        // First pass counts pages so every footer can say "of m".
        val pages = countPages(r)
        val doc = PdfDocument()
        var pageNo = 0
        var page: PdfDocument.Page? = null
        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 8f; color = Color.rgb(120, 120, 120) }
        fun finish() = page?.let { pg ->
            val c = pg.canvas; val label = "Page $pageNo of $pages"
            c.drawText(r.title.take(70), MARGIN, PAGE_H - MARGIN + 6f, footerPaint)
            c.drawText(label, PAGE_W - MARGIN - footerPaint.measureText(label), PAGE_H - MARGIN + 6f, footerPaint)
            doc.finishPage(pg)
        }
        fun start() { finish(); pageNo++; page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_W, PAGE_H, pageNo).create()) }
        start()
        draw(r, Painter({ page!!.canvas }, ::start, PAGE_H.toFloat()))
        finish()
        doc.writeTo(out); doc.close()
    }

    /** Number of A4 pages [pdf] produces (also used by tests). */
    fun countPages(r: Report): Int {
        val probe = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        var n = 1
        draw(r, Painter({ Canvas(probe) }, { n++ }, PAGE_H.toFloat()))
        probe.recycle()
        return n
    }

    /**
     * Single tall image of the whole report for messaging apps. Rendered at 2× when it fits in [maxPixels] (20 MP by
     * default), otherwise at a smaller scale; reports too long even at 1× end with a note pointing to the PDF instead of
     * being cut silently.
     */
    fun image(r: Report, maxPixels: Float = IMAGE_MAX_PIXELS): Bitmap {
        val probe = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        val measure = Painter({ Canvas(probe) }, {}, Float.MAX_VALUE).also { draw(r, it) }
        probe.recycle()
        val fullH = measure.y + MARGIN
        val scale = minOf(2f, kotlin.math.sqrt(maxPixels / (PAGE_W * fullH))).coerceAtLeast(1f)
        val maxH = maxPixels / (PAGE_W * scale * scale)
        val truncated = fullH > maxH
        val h = if (truncated) maxH else fullH
        val bmp = Bitmap.createBitmap((PAGE_W * scale).toInt(), (h * scale).toInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp).apply { drawColor(Color.WHITE); scale(scale, scale) }
        draw(r, Painter({ canvas }, {}, Float.MAX_VALUE))
        if (truncated) {
            val band = Paint().apply { color = Color.WHITE }
            canvas.drawRect(0f, h - 40f, PAGE_W.toFloat(), h, band)
            canvas.drawText("Report continues — export as PDF for every page.", MARGIN, h - 16f, Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 10f; color = Color.rgb(215, 25, 41) })
        }
        return bmp
    }
}

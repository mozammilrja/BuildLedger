package com.buildledger.core.parsing

import com.buildledger.core.model.AttendanceStatus
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import com.buildledger.core.model.PaymentMode
import java.math.BigDecimal
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.format.ResolverStyle
import java.time.temporal.ChronoField
import java.util.Locale

/*
 * Smart Import parsing (screens 221–230). Everything here produces *candidates* with a confidence and the source line.
 * Nothing is saved without the user reviewing it, and missing information is reported as missing, never guessed.
 */

enum class Confidence { HIGH, MEDIUM, LOW }

/** A parsed value with where it came from, so the review screen can show the original text. */
data class Field<T>(val value: T?, val confidence: Confidence, val source: String = "") {
    val isMissing get() = value == null
    companion object { fun <T> missing(source: String = "") = Field<T>(null, Confidence.LOW, source) }
}

sealed interface ParsedEntry {
    val line: String
    val lineNumber: Int
    data class Attendance(
        override val line: String, override val lineNumber: Int,
        val date: Field<LocalDate>, val workerName: Field<String>, val status: Field<AttendanceStatus>,
        val fraction: Field<BigDecimal>, val overtimeHours: Field<BigDecimal>,
    ) : ParsedEntry
    data class Payment(
        override val line: String, override val lineNumber: Int,
        val date: Field<LocalDate>, val payee: Field<String>, val amount: Field<Money>, val mode: Field<PaymentMode>, val reference: Field<String>,
    ) : ParsedEntry
    data class Measurement(
        override val line: String, override val lineNumber: Int,
        val label: Field<String>, val length: Field<BigDecimal>, val breadth: Field<BigDecimal>, val count: Field<BigDecimal>, val unit: String,
    ) : ParsedEntry
    data class Unrecognised(override val line: String, override val lineNumber: Int) : ParsedEntry
}

object DateParsing {
    private val formats: List<DateTimeFormatter> = listOf("d/M/uuuu", "d-M-uuuu", "d.M.uuuu", "d/M/uu", "d-M-uu", "uuuu-M-d").map {
        DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern(it).toFormatter(Locale.ENGLISH).withResolverStyle(ResolverStyle.STRICT)
    } + listOf("d MMM uuuu", "d MMM", "d MMMM uuuu", "MMM d uuuu").map {
        DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern(it).parseDefaulting(ChronoField.YEAR, LocalDate.now().year.toLong()).toFormatter(Locale.ENGLISH).withResolverStyle(ResolverStyle.STRICT)
    }
    private val datePattern = Regex("""\b(\d{1,2}[/.-]\d{1,2}[/.-]\d{2,4}|\d{4}-\d{1,2}-\d{1,2}|\d{1,2}\s+(?:jan|feb|mar|apr|may|jun|jul|aug|sep|sept|oct|nov|dec)[a-z]*(?:\s+\d{4})?)\b""", RegexOption.IGNORE_CASE)

    /** Parses DD/MM/YYYY-style dates (Indian day-first order). Returns null rather than guessing on ambiguous text. */
    fun parse(text: String): LocalDate? {
        val t = text.trim().replace("sept", "sep", ignoreCase = true)
        return formats.firstNotNullOfOrNull { f -> runCatching { LocalDate.parse(t, f) }.getOrNull() }
    }

    fun find(line: String): Pair<LocalDate, String>? = datePattern.find(line)?.let { m -> parse(m.value)?.let { it to m.value } }
}

object AmountParsing {
    private val amount = Regex("""(?:₹|rs\.?|inr)\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)|([0-9][0-9,]*(?:\.[0-9]{1,2})?)\s*(?:/-|rs|rupees|₹)""", RegexOption.IGNORE_CASE)
    private val bareNumber = Regex("""(?<![\d/.-])([0-9]{1,3}(?:,[0-9]{2,3})+|[0-9]{3,})(?:\.[0-9]{1,2})?(?![\d/.-])""")

    /** Amount with an explicit currency marker → HIGH; a plausible bare number → MEDIUM. */
    fun find(line: String): Field<Money> {
        amount.find(line)?.let { m -> Money.parse(m.groupValues[1].ifEmpty { m.groupValues[2] })?.let { return Field(it, Confidence.HIGH, m.value) } }
        bareNumber.findAll(line).lastOrNull()?.let { m -> Money.parse(m.value)?.takeIf { it.isPositive }?.let { return Field(it, Confidence.MEDIUM, m.value) } }
        return Field.missing()
    }
}

/**
 * Parses free text from contractors / WhatsApp (screen 224), one entry per line, e.g.
 * "18/12 Ramesh full", "Suresh half day 19-12-2026", "Paid Ramesh 8650 cash 15/12", "Hall wall 12.5 x 10 x 2".
 */
object TextImportParser {
    private val payWords = Regex("""\b(paid|payment|advance|given|gave|transfer|upi|gpay|phonepe|paytm|cash|neft|imps)\b""", RegexOption.IGNORE_CASE)
    private val fullWords = Regex("""\b(full|present|p|1\.0|1 day)\b""", RegexOption.IGNORE_CASE)
    private val halfWords = Regex("""\b(half|1/2|½|0\.5|h)\b""", RegexOption.IGNORE_CASE)
    private val absentWords = Regex("""\b(absent|a|leave|off|nahi aaya)\b""", RegexOption.IGNORE_CASE)
    private val otWords = Regex("""(?:ot|overtime)\s*(?:of\s*)?([0-9]+(?:\.[0-9]+)?)\s*(?:h|hr|hrs|hours)?|([0-9]+(?:\.[0-9]+)?)\s*(?:h|hr|hrs|hours)\s*(?:ot|overtime)""", RegexOption.IGNORE_CASE)
    private val dims = Regex("""([0-9]+(?:\.[0-9]+)?)\s*[x×*]\s*([0-9]+(?:\.[0-9]+)?)(?:\s*[x×*]\s*([0-9]+(?:\.[0-9]+)?))?""")

    /** [others]: who can be paid without being a worker (contractors). A day of attendance never means them, so a name they share with a worker stays clear there. */
    fun parse(text: String, knownWorkers: List<String>, today: LocalDate = LocalDate.now(), others: List<String> = emptyList()): List<ParsedEntry> =
        text.lines().mapIndexedNotNull { i, raw ->
            val line = raw.trim().removePrefix("-").trim()
            if (line.isBlank()) null else parseLine(stripWhatsAppPrefix(line), i + 1, knownWorkers, today, others)
        }

    /** WhatsApp exports start lines with "[18/12/26, 7:41 PM] Name: …" or "18/12/2026, 19:41 - Name: …". */
    private fun stripWhatsAppPrefix(line: String): String =
        line.replace(Regex("""^\[?\d{1,2}/\d{1,2}/\d{2,4},?\s+\d{1,2}:\d{2}(?:\s*[ap]m)?\]?\s*-?\s*[^:]{1,40}:\s*""", RegexOption.IGNORE_CASE), "")

    /** "18/12" or "18/12:" at the start of a message: day and month without a year (the latest such date not in the future). */
    private val leadingDayMonth = Regex("""^(\d{1,2})[/.-](\d{1,2})(?![/.-]?\d)""")

    private fun shortDate(line: String, today: LocalDate): Pair<LocalDate, String>? = leadingDayMonth.find(line)?.let { m ->
        runCatching { LocalDate.of(today.year, m.groupValues[2].toInt(), m.groupValues[1].toInt()) }.getOrNull()?.let { it to m.value }
    }

    fun parseLine(line: String, n: Int, knownWorkers: List<String>, today: LocalDate, others: List<String> = emptyList()): ParsedEntry {
        val date = DateParsing.find(line) ?: shortDate(line, today)
        val dateField = date?.let { (d, src) -> Field(if (d.isAfter(today)) d.minusYears(1) else d, Confidence.HIGH, src) } ?: Field.missing()
        val worker = matchWorker(line, knownWorkers)
        val rest = date?.let { line.replace(it.second, " ") } ?: line
        dims.find(rest)?.let { m ->
            if (!payWords.containsMatchIn(line)) {
                val label = rest.substring(0, m.range.first).trim().trimEnd(':', '-').ifBlank { null }
                return ParsedEntry.Measurement(line, n, label?.let { Field(it, Confidence.MEDIUM, it) } ?: Field.missing(),
                    Field(BigDecimal(m.groupValues[1]), Confidence.HIGH, m.value), Field(BigDecimal(m.groupValues[2]), Confidence.HIGH, m.value),
                    m.groupValues[3].takeIf { it.isNotEmpty() }?.let { Field(BigDecimal(it), Confidence.MEDIUM, m.value) } ?: Field(BigDecimal.ONE, Confidence.MEDIUM, ""), "ft")
            }
        }
        if (payWords.containsMatchIn(rest)) {
            val mode = when {
                Regex("""\b(upi|gpay|phonepe|paytm)\b""", RegexOption.IGNORE_CASE).containsMatchIn(rest) -> PaymentMode.UPI
                Regex("""\b(neft|imps|rtgs|bank|transfer)\b""", RegexOption.IGNORE_CASE).containsMatchIn(rest) -> PaymentMode.BANK_TRANSFER
                Regex("""\bcheque|chq\b""", RegexOption.IGNORE_CASE).containsMatchIn(rest) -> PaymentMode.CHEQUE
                Regex("""\bcash\b""", RegexOption.IGNORE_CASE).containsMatchIn(rest) -> PaymentMode.CASH
                else -> null
            }
            val ref = Regex("""(?:ref|utr|txn|upi ref)[#:\s]*([A-Za-z0-9]{6,})""", RegexOption.IGNORE_CASE).find(rest)?.groupValues?.get(1)
            return ParsedEntry.Payment(line, n, dateField, if (others.isEmpty()) worker else matchWorker(line, (knownWorkers + others).distinctBy { it.lowercase() }), AmountParsing.find(rest),
                mode?.let { Field(it, Confidence.HIGH) } ?: Field.missing(), ref?.let { Field(it, Confidence.HIGH, it) } ?: Field.missing())
        }
        val status = when {
            absentWords.containsMatchIn(rest) -> AttendanceStatus.ABSENT
            halfWords.containsMatchIn(rest) -> AttendanceStatus.HALF_DAY
            fullWords.containsMatchIn(rest) -> AttendanceStatus.PRESENT
            else -> null
        }
        if (status != null || (worker.value != null && date != null)) {
            val ot = otWords.find(rest)?.let { m -> (m.groupValues[1].ifEmpty { m.groupValues[2] }).toBigDecimalOrNull() }
            return ParsedEntry.Attendance(line, n, dateField, worker,
                status?.let { Field(it, Confidence.HIGH) } ?: Field.missing(),
                status?.let { Field(BigDecimal(it.defaultFraction), Confidence.HIGH) } ?: Field.missing(),
                ot?.let { Field(it, Confidence.HIGH) } ?: Field(BigDecimal.ZERO, Confidence.MEDIUM))
        }
        return ParsedEntry.Unrecognised(line, n)
    }

    /** Exact (case-insensitive) full-name match → HIGH; unique first-name match → MEDIUM; otherwise missing. */
    fun matchWorker(line: String, known: List<String>): Field<String> {
        val lower = line.lowercase()
        known.filter { lower.contains(it.lowercase()) }.maxByOrNull { it.length }?.let { return Field(it, Confidence.HIGH, it) }
        val byFirst = known.filter { k -> k.split(' ').firstOrNull()?.lowercase()?.let { f -> f.length >= 3 && Regex("""\b${Regex.escape(f)}\b""").containsMatchIn(lower) } == true }
        return if (byFirst.size == 1) Field(byFirst.single(), Confidence.MEDIUM, byFirst.single().split(' ').first()) else Field.missing()
    }
}

/** RFC 4180 CSV reader (quoted fields, embedded commas/quotes/newlines, BOM, `;` or tab delimiters auto-detected). */
object Csv {
    fun parse(text: String): List<List<String>> {
        val t = text.removePrefix("\uFEFF")
        val firstLine = t.lineSequence().firstOrNull().orEmpty()
        val delim = listOf(',', ';', '\t').maxBy { d -> firstLine.count { it == d } }
        val rows = mutableListOf<List<String>>(); var row = mutableListOf<String>(); val cell = StringBuilder()
        var quoted = false; var i = 0
        while (i < t.length) {
            val ch = t[i]
            when {
                quoted && ch == '"' && i + 1 < t.length && t[i + 1] == '"' -> { cell.append('"'); i++ }
                ch == '"' -> quoted = !quoted
                !quoted && ch == delim -> { row.add(cell.toString().trim()); cell.clear() }
                !quoted && (ch == '\n' || ch == '\r') -> {
                    if (ch == '\r' && i + 1 < t.length && t[i + 1] == '\n') i++
                    row.add(cell.toString().trim()); cell.clear()
                    if (row.any { it.isNotEmpty() }) rows.add(row)
                    row = mutableListOf()
                }
                else -> cell.append(ch)
            }
            i++
        }
        row.add(cell.toString().trim()); if (row.any { it.isNotEmpty() }) rows.add(row)
        return rows
    }
}

/** Target fields a CSV column can map to (screen 226). */
enum class ImportField(val label: String, val required: Boolean) {
    DATE("Date", true), NAME("Worker / payee", false), AMOUNT("Amount (₹)", false), MODE("Payment mode", false),
    STATUS("Attendance", false), DAYS("Days", false), REFERENCE("Reference", false), NOTE("Note", false), ACCOUNT("Work account", false), IGNORE("Ignore", false),
}

enum class ImportKind(val label: String) { PAYMENTS("Payments"), ATTENDANCE("Attendance"), EXPENSES("Expenses") }

data class RowIssue(val row: Int, val message: String)

data class CsvPreview(val header: List<String>, val rows: List<List<String>>, val mapping: Map<Int, ImportField>, val issues: List<RowIssue>, val validRows: List<Int>)

object CsvImport {
    private val hints = mapOf(
        ImportField.DATE to listOf("date", "day", "dt"), ImportField.NAME to listOf("name", "worker", "payee", "paid to", "vendor", "party"),
        ImportField.AMOUNT to listOf("amount", "amt", "rs", "₹", "total", "paid"), ImportField.MODE to listOf("mode", "method", "via"),
        ImportField.STATUS to listOf("status", "attendance", "present"), ImportField.DAYS to listOf("days", "qty"),
        ImportField.REFERENCE to listOf("ref", "reference", "utr", "txn", "cheque"), ImportField.NOTE to listOf("note", "remark", "description", "details", "particular", "narration", "title", "item"),
        ImportField.ACCOUNT to listOf("account", "work"),
    )

    /** Whole words only: "rs" is not in "particulars", and "day" is not "days". Longer hints also match a longer word ("remarks"). */
    private fun matches(header: String, hint: String): Boolean = when {
        hint == "₹" -> hint in header
        ' ' in hint -> " $hint " in " ${words(header).joinToString(" ")} "
        else -> words(header).any { it == hint || (hint.length > 3 && it.startsWith(hint)) }
    }
    private fun words(header: String) = header.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }

    /** Suggests a mapping from header names; the user confirms or changes it on screen 226. */
    fun suggestMapping(header: List<String>): Map<Int, ImportField> {
        val used = mutableSetOf<ImportField>()
        return header.mapIndexed { i, h ->
            val f = hints.entries.firstOrNull { (f, keys) -> f !in used && keys.any { matches(h.lowercase(), it) } }?.key ?: ImportField.IGNORE
            if (f != ImportField.IGNORE) used += f
            i to f
        }.toMap()
    }

    /** Validates every row against the mapping and kind. Invalid rows are reported, not silently dropped. */
    fun preview(rows: List<List<String>>, mapping: Map<Int, ImportField>, kind: ImportKind): CsvPreview {
        val header = rows.firstOrNull().orEmpty(); val data = rows.drop(1)
        val col = mapping.entries.associate { it.value to it.key }
        val issues = mutableListOf<RowIssue>(); val valid = mutableListOf<Int>()
        if (ImportField.DATE !in col) issues += RowIssue(0, "Map a column to Date")
        if (kind != ImportKind.ATTENDANCE && ImportField.AMOUNT !in col) issues += RowIssue(0, "Map a column to Amount")
        if (kind == ImportKind.ATTENDANCE && ImportField.NAME !in col) issues += RowIssue(0, "Map a column to Worker")
        if (issues.isNotEmpty()) return CsvPreview(header, data, mapping, issues, emptyList())
        data.forEachIndexed { i, r ->
            val rowNo = i + 2
            fun cell(f: ImportField) = col[f]?.let { r.getOrNull(it) }.orEmpty()
            val problems = buildList {
                if (DateParsing.parse(cell(ImportField.DATE)) == null) add("date '${cell(ImportField.DATE)}' isn't DD/MM/YYYY")
                if (kind != ImportKind.ATTENDANCE && Money.parse(cell(ImportField.AMOUNT))?.isPositive != true) add("amount '${cell(ImportField.AMOUNT)}' is not a valid ₹ amount")
                if (kind == ImportKind.ATTENDANCE && cell(ImportField.NAME).isBlank()) add("worker name is empty")
                if (kind == ImportKind.ATTENDANCE && attendanceStatus(cell(ImportField.STATUS), cell(ImportField.DAYS)) == null) add("attendance '${cell(ImportField.STATUS)}${cell(ImportField.DAYS)}' not understood")
            }
            if (problems.isEmpty()) valid += i else issues += RowIssue(rowNo, problems.joinToString("; "))
        }
        return CsvPreview(header, data, mapping, issues, valid)
    }

    fun attendanceStatus(status: String, days: String): Pair<AttendanceStatus, BigDecimal>? {
        days.replace(",", ".").toBigDecimalOrNull()?.let { d ->
            return when { d.signum() == 0 -> AttendanceStatus.ABSENT to d; d.compareTo(BigDecimal("0.5")) == 0 -> AttendanceStatus.HALF_DAY to d
                d.compareTo(BigDecimal.ONE) == 0 -> AttendanceStatus.PRESENT to d; d > BigDecimal.ZERO && d <= BigDecimal("1.5") -> AttendanceStatus.CUSTOM to d; else -> null }
        }
        return when (status.trim().lowercase()) {
            "p", "present", "full", "1" -> AttendanceStatus.PRESENT to BigDecimal.ONE
            "h", "half", "half day", "0.5", "½" -> AttendanceStatus.HALF_DAY to BigDecimal("0.5")
            "a", "absent", "0", "leave" -> AttendanceStatus.ABSENT to BigDecimal.ZERO
            else -> null
        }
    }

    fun mode(text: String): PaymentMode? = when (text.trim().lowercase()) {
        "", "-" -> null
        "cash" -> PaymentMode.CASH; "upi", "gpay", "phonepe", "paytm" -> PaymentMode.UPI
        "bank", "neft", "imps", "rtgs", "transfer", "bank transfer" -> PaymentMode.BANK_TRANSFER; "cheque", "check", "chq" -> PaymentMode.CHEQUE
        else -> PaymentMode.OTHER
    }
}

/** Fields extracted from OCR text of a bill (screens 222, 223, 229). Low-confidence fields must be confirmed by the user. */
data class BillFields(
    val vendor: Field<String>, val billNumber: Field<String>, val date: Field<LocalDate>, val total: Field<Money>, val gstin: Field<String>,
    val items: List<Pair<String, Money>>, val overall: Confidence,
    /** Tax contained in the total, when the bill shows it. For information: the total already includes it. */
    val tax: Field<Money> = Field.missing(),
)

object BillOcrParser {
    private val totalWords = Regex("""\b(grand\s*total|net\s*amount|total\s*amount|amount\s*payable|total|net\s*payable)\b""", RegexOption.IGNORE_CASE)
    private val billNo = Regex("""\b(?:bill|invoice|inv|receipt)\s*(?:no\.?|number|#)\s*[:\-]?\s*([A-Za-z0-9/\-]{2,20})""", RegexOption.IGNORE_CASE)
    private val gstin = Regex("""\b(\d{2}[A-Z]{5}\d{4}[A-Z][0-9A-Z]Z[0-9A-Z])\b""")
    private val itemLine = Regex("""^(.{3,40}?)\s+([0-9][0-9,]*\.?[0-9]{0,2})\s*$""")

    private val taxLine = Regex("""\b([CSIU]?GST|UTGST|VAT|total\s*tax|tax)\b(?!\s*(?:in\b|no|number|invoice))""", RegexOption.IGNORE_CASE)
    private val notTax = Regex("""taxable|gstin|before\s+tax|tax\s*invoice|incl""", RegexOption.IGNORE_CASE)
    private val taxAmount = Regex("""([0-9][0-9,]*(?:\.[0-9]{1,2})?)\s*$""")

    /** Adds up CGST and SGST, or takes the one line that already is the sum. Missing when it isn't plausible: tax on building material is at most 28 %. */
    internal fun tax(lines: List<String>, total: Money?): Field<Money> {
        val found = lines.filter { taxLine.containsMatchIn(it) && !notTax.containsMatchIn(it) && !gstin.containsMatchIn(it.uppercase().replace(" ", "")) }
            .mapNotNull { l -> taxAmount.find(l)?.let { m -> Money.parse(m.groupValues[1]) }?.takeIf { it.isPositive }?.let { l to it } }
        if (found.isEmpty()) return Field.missing()
        val sum = found.firstOrNull { it.first.contains("total", true) }?.second ?: found.distinctBy { it.first.lowercase().filter(Char::isLetter) }.fold(Money.ZERO) { a, x -> a + x.second }
        return if (total == null || sum.paise * 128 > total.paise * 28) Field.missing() else Field(sum, Confidence.MEDIUM, found.joinToString(" + ") { it.first })
    }

    fun parse(lines: List<String>): BillFields {
        val clean = lines.map { it.trim() }.filter { it.isNotEmpty() }
        val vendor = clean.firstOrNull { l -> l.count(Char::isLetter) >= 4 && !totalWords.containsMatchIn(l) && DateParsing.find(l) == null && !l.contains("GST", true) }
        val date = clean.firstNotNullOfOrNull { DateParsing.find(it) }
        val number = clean.firstNotNullOfOrNull { billNo.find(it)?.groupValues?.get(1) }
        val gst = clean.firstNotNullOfOrNull { gstin.find(it.uppercase().replace(" ", ""))?.groupValues?.get(1) }
        // Total: the amount on (or right after) the last "total" line; fall back to the largest amount, flagged LOW.
        val totalIdx = clean.indexOfLast { totalWords.containsMatchIn(it) }
        val totalField = if (totalIdx >= 0) {
            val same = AmountParsing.find(clean[totalIdx].replace(totalWords, " "))
            if (!same.isMissing) same.copy(confidence = Confidence.HIGH)
            else clean.getOrNull(totalIdx + 1)?.let { AmountParsing.find(it).takeIf { f -> !f.isMissing }?.copy(confidence = Confidence.MEDIUM) } ?: Field.missing()
        } else {
            clean.mapNotNull { AmountParsing.find(it).value }.maxOrNull()?.let { Field(it, Confidence.LOW, "largest amount on bill") } ?: Field.missing()
        }
        val items = clean.filterIndexed { i, l -> i != totalIdx && !billNo.containsMatchIn(l) && !l.contains("GST", true) && !taxLine.containsMatchIn(l) && DateParsing.find(l) == null }.mapNotNull { l ->
            itemLine.find(l)?.let { m -> Money.parse(m.groupValues[2])?.takeIf { it.isPositive && !totalWords.containsMatchIn(m.groupValues[1]) }?.let { m.groupValues[1].trim() to it } }
        }.take(30)
        val fields = listOf(vendor != null, date != null, totalField.confidence == Confidence.HIGH)
        val overall = when (fields.count { it }) { 3 -> Confidence.HIGH; 2 -> Confidence.MEDIUM; else -> Confidence.LOW }
        return BillFields(
            vendor?.let { Field(it.take(60), Confidence.MEDIUM, it) } ?: Field.missing(),
            number?.let { Field(it, Confidence.HIGH, it) } ?: Field.missing(),
            date?.let { Field(it.first, Confidence.HIGH, it.second) } ?: Field.missing(),
            totalField, gst?.let { Field(it, Confidence.HIGH, it) } ?: Field.missing(), items, overall, tax(clean, totalField.value),
        )
    }
}

/** Duplicate check used by every import path: same amount, same payee/account and dates within [windowDays]. */
object ImportDuplicates {
    data class Existing(val id: Long, val epochDay: Long, val amount: Money, val name: String)
    fun matches(candidateDay: Long, amount: Money, name: String?, existing: List<Existing>, windowDays: Long = 3): List<Existing> =
        existing.filter { e -> e.amount == amount && kotlin.math.abs(e.epochDay - candidateDay) <= windowDays && (name == null || e.name.isBlank() || e.name.equals(name, true)) }

    fun describe(e: Existing) = "${IndianFormat.rupees(e.amount)} on ${IndianFormat.date(e.epochDay)}${if (e.name.isNotBlank()) " to ${e.name}" else ""}"
}

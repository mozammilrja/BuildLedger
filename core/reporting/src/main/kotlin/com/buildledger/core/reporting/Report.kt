package com.buildledger.core.reporting

/** Format-neutral report: rendered to PDF, CSV, XLSX, plain text, PNG or JPEG by [ReportExporter]. */
data class Report(
    val title: String,
    val subtitle: String,
    val generatedAt: String,
    val sections: List<ReportSection>,
    val footer: String = "Generated offline by BuildLedger. Figures are derived from records stored on this device.",
)

sealed interface ReportSection {
    val heading: String

    /** Label → value pairs (summary block). */
    data class KeyValues(override val heading: String, val rows: List<Pair<String, String>>, val highlight: Set<Int> = emptySet()) : ReportSection

    /** Tabular data. [numeric] marks columns that are right-aligned. Values are pre-formatted strings. */
    data class Table(
        override val heading: String,
        val columns: List<String>,
        val rows: List<List<String>>,
        val numeric: Set<Int> = emptySet(),
        val totals: List<String>? = null,
        /** How wide the columns are to each other on paper. With it long text goes on in the next line; without it the first column is the widest and long text is cut. */
        val widths: List<Float>? = null,
    ) : ReportSection

    data class Paragraph(override val heading: String, val text: String) : ReportSection

    /** Site photos (custom report, screen 241): embedded in PDF and image exports, listed in the data formats. */
    data class Photos(override val heading: String, val items: List<Photo>) : ReportSection
}

/** One photo for a report: its file name, caption, the date it was taken (DD/MM/YYYY) and its content (stored files are encrypted). */
data class Photo(val name: String, val caption: String, val date: String, val open: () -> java.io.InputStream)

enum class ExportFormat(val label: String, val extension: String, val mime: String) {
    PDF("PDF", "pdf", "application/pdf"),
    CSV("CSV", "csv", "text/csv"),
    XLSX("Excel (XLSX)", "xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"),
    JSON("JSON", "json", "application/json"),
    TEXT("Plain text", "txt", "text/plain"),
    PNG("PNG image", "png", "image/png"),
    JPEG("JPEG image", "jpg", "image/jpeg"),
}

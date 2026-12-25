package com.buildledger.core.parsing

import org.junit.Assert.assertEquals
import org.junit.Test

/** Measured: parsing and validating a 50,000-row CSV (results in build/perf/csv.txt). */
class CsvPerformanceTest {
    @Test fun fiftyThousandRows() {
        val text = buildString {
            appendLine("Date,Paid to,Amount,Mode,Notes")
            repeat(50_000) { i -> appendLine("${(i % 28) + 1}/12/2026,\"Worker, $i\",\"${1_000 + i}\",UPI,row $i") }
        }
        val t0 = System.nanoTime()
        val rows = Csv.parse(text)
        val t1 = System.nanoTime()
        val preview = CsvImport.preview(rows, CsvImport.suggestMapping(rows.first()), ImportKind.PAYMENTS)
        val t2 = System.nanoTime()
        assertEquals(50_001, rows.size); assertEquals(50_000, preview.validRows.size)
        val report = "Csv.parse 50,000 rows (${text.length / 1024} KB): ${(t1 - t0) / 1_000_000} ms\nCsvImport.preview 50,000 rows: ${(t2 - t1) / 1_000_000} ms\n"
        println("PERF $report"); java.io.File("build/perf").mkdirs(); java.io.File("build/perf/csv.txt").writeText(report)
    }
}

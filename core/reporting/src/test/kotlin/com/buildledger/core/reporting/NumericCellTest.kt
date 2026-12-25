package com.buildledger.core.reporting

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal

class NumericCellTest {
    @Test fun indianRupeeTextBecomesExactDecimal() {
        assertEquals(BigDecimal("281835"), ReportExporter.numericValue("₹2,81,835"))
        assertEquals(BigDecimal("8650.50"), ReportExporter.numericValue("₹8,650.50"))
        assertEquals(BigDecimal("-7050"), ReportExporter.numericValue("−₹7,050"))
        assertEquals(BigDecimal("1239"), ReportExporter.numericValue("1,239 sq ft"))
        assertEquals(BigDecimal("75.4"), ReportExporter.numericValue("75.4%"))
        assertEquals(BigDecimal("12345678.91"), ReportExporter.numericValue("₹1,23,45,678.91"))
    }

    @Test fun textStaysText() {
        assertNull(ReportExporter.numericValue("Settled"))
        assertNull(ReportExporter.numericValue("A — Labour"))
        assertNull(ReportExporter.numericValue(""))
        assertNull(ReportExporter.numericValue("18/12/2026"))
    }
}

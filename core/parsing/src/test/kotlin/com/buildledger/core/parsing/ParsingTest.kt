package com.buildledger.core.parsing

import com.buildledger.core.model.AttendanceStatus
import com.buildledger.core.model.Money
import com.buildledger.core.model.PaymentMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate

class ParsingTest {
    private val today = LocalDate.of(2026, 12, 23)
    private val workers = listOf("Ramesh Mistri", "Suresh Labour", "Ganesh Mistri")

    @Test fun dates_areDayFirst() {
        assertEquals(LocalDate.of(2026, 12, 18), DateParsing.parse("18/12/2026"))
        assertEquals(LocalDate.of(2026, 3, 4), DateParsing.parse("04-03-26"))
        assertEquals(LocalDate.of(2026, 12, 5), DateParsing.parse("5 Dec 2026"))
        assertNull(DateParsing.parse("31/02/2026"))
        assertNull(DateParsing.parse("hello"))
    }

    @Test fun amounts() {
        assertEquals(Money.rupees(8_650), AmountParsing.find("paid ₹8,650 cash").value)
        assertEquals(Confidence.HIGH, AmountParsing.find("Rs. 2,500/-").confidence)
        assertEquals(Money.rupees(2_500), AmountParsing.find("Rs. 2,500/-").value)
        assertEquals(Confidence.MEDIUM, AmountParsing.find("gave 4500 to ganesh").confidence)
        assertTrue(AmountParsing.find("no money here").isMissing)
    }

    @Test fun textImport_attendancePaymentsMeasurements() {
        val text = """
            [18/12/26, 7:41 PM] Contractor: 18/12/2026 Ramesh full
            Suresh half day 19-12-2026
            Paid Ramesh Mistri 8650 cash 15/12/2026
            UPI 2000 to Suresh ref 4417ABCDE 18/12/2026
            Hall wall 26.5 x 53 x 2
            good morning
        """.trimIndent()
        val e = TextImportParser.parse(text, workers, today)
        val a1 = e[0] as ParsedEntry.Attendance
        assertEquals("Ramesh Mistri", a1.workerName.value); assertEquals(Confidence.MEDIUM, a1.workerName.confidence)
        assertEquals(AttendanceStatus.PRESENT, a1.status.value); assertEquals(LocalDate.of(2026, 12, 18), a1.date.value)
        val a2 = e[1] as ParsedEntry.Attendance
        assertEquals(AttendanceStatus.HALF_DAY, a2.status.value); assertEquals(BigDecimal("0.5"), a2.fraction.value)
        val p1 = e[2] as ParsedEntry.Payment
        assertEquals(Money.rupees(8_650), p1.amount.value); assertEquals(PaymentMode.CASH, p1.mode.value); assertEquals("Ramesh Mistri", p1.payee.value)
        val p2 = e[3] as ParsedEntry.Payment
        assertEquals(PaymentMode.UPI, p2.mode.value); assertEquals("4417ABCDE", p2.reference.value)
        val m = e[4] as ParsedEntry.Measurement
        assertEquals(BigDecimal("26.5"), m.length.value); assertEquals(BigDecimal("2"), m.count.value)
        assertTrue(e[5] is ParsedEntry.Unrecognised)
    }

    @Test fun missingInformation_isNotInvented() {
        val p = TextImportParser.parseLine("paid 5000", 1, workers, today) as ParsedEntry.Payment
        assertTrue(p.date.isMissing); assertTrue(p.payee.isMissing); assertTrue(p.mode.isMissing)
    }

    @Test fun ambiguousFirstName_isNotGuessed() {
        assertTrue(TextImportParser.matchWorker("paid mistri 500", listOf("Ramesh Mistri", "Ganesh Mistri")).isMissing)
    }

    @Test fun csv_rfc4180() {
        val rows = Csv.parse("\uFEFFDate,Name,Amount,Note\r\n15/12/2026,\"Ramesh, Mistri\",\"8,650\",\"said \"\"advance\"\"\"\n16/12/2026,Suresh,2000,\n")
        assertEquals(3, rows.size)
        assertEquals("Ramesh, Mistri", rows[1][1]); assertEquals("8,650", rows[1][2]); assertEquals("said \"advance\"", rows[1][3])
        assertEquals(3, Csv.parse("a;b;c\n1;2;3").first().size)
    }

    @Test fun csv_mappingAndValidation() {
        val rows = Csv.parse("Date,Paid to,Amount (Rs),Mode\n15/12/2026,Ramesh,8650,cash\n32/12/2026,Suresh,abc,upi\n")
        val mapping = CsvImport.suggestMapping(rows.first())
        assertEquals(ImportField.DATE, mapping[0]); assertEquals(ImportField.NAME, mapping[1]); assertEquals(ImportField.AMOUNT, mapping[2]); assertEquals(ImportField.MODE, mapping[3])
        val p = CsvImport.preview(rows, mapping, ImportKind.PAYMENTS)
        assertEquals(listOf(0), p.validRows)
        assertEquals(3, p.issues.single().row)
        assertTrue(p.issues.single().message.contains("date")); assertTrue(p.issues.single().message.contains("amount"))
    }

    @Test fun csv_missingRequiredMapping_blocksImport() {
        val p = CsvImport.preview(listOf(listOf("x", "y"), listOf("1", "2")), mapOf(0 to ImportField.IGNORE, 1 to ImportField.IGNORE), ImportKind.PAYMENTS)
        assertTrue(p.validRows.isEmpty()); assertTrue(p.issues.any { it.message.contains("Date") })
    }

    @Test fun billOcr_extractsFieldsWithConfidence() {
        val b = BillOcrParser.parse(listOf("SHREE BALAJI CEMENT STORE", "GSTIN: 06ABCDE1234F1Z5", "Bill No: 4471", "Date: 12/12/2026",
            "OPC 53 Cement 50 bags  19,750", "Transport  1,200", "Grand Total  20,950"))
        assertEquals("SHREE BALAJI CEMENT STORE", b.vendor.value); assertEquals("4471", b.billNumber.value)
        assertEquals(LocalDate.of(2026, 12, 12), b.date.value); assertEquals(Money.rupees(20_950), b.total.value)
        assertEquals(Confidence.HIGH, b.total.confidence); assertEquals("06ABCDE1234F1Z5", b.gstin.value)
        assertEquals(Confidence.HIGH, b.overall)
        assertEquals(2, b.items.size)
    }

    @Test fun billOcr_withoutTotal_isLowConfidence() {
        val b = BillOcrParser.parse(listOf("blurry", "1,200", "3,400"))
        assertEquals(Confidence.LOW, b.total.confidence); assertEquals(Confidence.LOW, b.overall)
    }

    @Test fun duplicates() {
        val existing = listOf(ImportDuplicates.Existing(1, 100, Money.rupees(8_650), "Ramesh Mistri"))
        assertEquals(1, ImportDuplicates.matches(101, Money.rupees(8_650), "ramesh mistri", existing).size)
        assertTrue(ImportDuplicates.matches(110, Money.rupees(8_650), null, existing).isEmpty())
        assertTrue(ImportDuplicates.matches(100, Money.rupees(8_651), null, existing).isEmpty())
    }

    @Test fun csvAttendanceStatus() {
        assertEquals(AttendanceStatus.HALF_DAY, CsvImport.attendanceStatus("", "0.5")!!.first)
        assertEquals(AttendanceStatus.PRESENT, CsvImport.attendanceStatus("P", "")!!.first)
        assertNull(CsvImport.attendanceStatus("maybe", ""))
    }
}

class ShortDateTest {
    private val today = java.time.LocalDate.of(2026, 12, 24)
    @org.junit.Test fun leadingDayMonth_isADate_butHalfDayFractionIsNot() {
        val e = TextImportParser.parseLine("18/12: Paid Ramesh 1500 UPI", 1, listOf("Ramesh"), today) as ParsedEntry.Payment
        org.junit.Assert.assertEquals(java.time.LocalDate.of(2026, 12, 18), e.date.value)
        val a = TextImportParser.parseLine("Ramesh 1/2 day", 2, listOf("Ramesh"), today) as ParsedEntry.Attendance
        org.junit.Assert.assertEquals(null, a.date.value)
        val prev = TextImportParser.parseLine("28/12 Ramesh full", 3, listOf("Ramesh"), today) as ParsedEntry.Attendance
        org.junit.Assert.assertEquals(java.time.LocalDate.of(2025, 12, 28), prev.date.value) // future → last year
    }

    @Test fun billTax_isReadOnlyWhenItIsPlausible() {
        fun tax(vararg l: String) = BillOcrParser.parse(listOf("Gupta Traders", "Date 12/12/2026") + l).tax.value
        assertEquals(com.buildledger.core.model.Money(3_600_00), tax("Cement 20000.00", "CGST 9% 1800.00", "SGST @9 % 1,800.00", "Grand Total 23600.00")); assertEquals("the sum isn't added again", com.buildledger.core.model.Money(3_600_00), tax("CGST 1800", "SGST 1800", "Total tax 3600", "Grand Total 23600"))
        assertEquals(com.buildledger.core.model.Money(500_00), tax("IGST 5% 500", "Total 10500")); assertEquals(null, tax("GSTIN 07ABCDE1234F1Z5", "Taxable value 20000", "Tax invoice 77", "Total 20000")); assertEquals("a misread figure isn't believed", null, tax("GST 9000", "Total 10000")); assertEquals(null, tax("CGST 9%", "Total 100"))
        assertTrue(BillOcrParser.parse(listOf("Gupta Traders", "Cement 20000", "Tax 100", "Total 20100")).items.map { it.first } == listOf("Cement"))
    }
}

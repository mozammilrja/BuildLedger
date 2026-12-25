package com.buildledger.core.parsing

import com.buildledger.core.parsing.ImportField.ACCOUNT
import com.buildledger.core.parsing.ImportField.AMOUNT
import com.buildledger.core.parsing.ImportField.DATE
import com.buildledger.core.parsing.ImportField.DAYS
import com.buildledger.core.parsing.ImportField.IGNORE
import com.buildledger.core.parsing.ImportField.MODE
import com.buildledger.core.parsing.ImportField.NAME
import com.buildledger.core.parsing.ImportField.NOTE
import com.buildledger.core.parsing.ImportField.REFERENCE
import com.buildledger.core.parsing.ImportField.STATUS
import org.junit.Assert.assertEquals
import org.junit.Test

/** Suggested columns for the headings people use, including the ones in design 226. */
class CsvMappingTest {
    private fun map(vararg h: String) = CsvImport.suggestMapping(h.toList()).toSortedMap().values.toList()

    @Test fun design226_particularsIsTheTitle_notTheAmount() = assertEquals(listOf(DATE, NOTE, AMOUNT), map("Date", "Particulars", "Amount"))
    @Test fun daysBeforeDate() = assertEquals(listOf(NAME, DAYS, DATE), map("Worker", "Days", "Date"))
    @Test fun amountSpellings() = listOf("Amount (₹)", "Rs.", "Amt", "AMOUNT PAID", "Total", "₹").forEach { assertEquals(it, listOf(DATE, AMOUNT), map("Date", it)) }
    @Test fun payments() = assertEquals(listOf(DATE, NAME, AMOUNT, MODE, REFERENCE, NOTE, ACCOUNT), map("Payment Date", "Paid to", "Amount", "Mode", "UTR / Reference", "Remarks", "Work account"))
    @Test fun attendance() = assertEquals(listOf(DATE, NAME, STATUS), map("Date", "Worker name", "Attendance"))
    @Test fun unknownStaysUnmapped() = assertEquals(listOf(IGNORE, IGNORE, DATE), map("Category", "Updated by", "Date"))
}

package com.buildledger.feature.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class SyncTextTest {
    private fun v(c: String, x: String?, ref: Boolean = false, name: String? = null) = SyncText.value(c, x, ref, name, "—", "Yes", "No")
    @Test fun valuesAreShownAsTheOwnerKnowsThem() {
        assertEquals("₹2,81,835", v("amountPaise", "28183500")); assertEquals("25/12/2026", v("epochDay", "${java.time.LocalDate.of(2026, 12, 25).toEpochDay()}"))
        assertEquals("Half day", v("status", "HALF_DAY")); assertEquals("Yes", v("isDone", "1")); assertEquals("—", v("notes", "")); assertEquals("Ramesh", v("workerId", "abc", true, "Ramesh")); assertEquals("—", v("workerId", "abc", true, null)); assertEquals("77", v("billNumber", "77"))
    }
    @Test fun labelsReadLikeText() { assertEquals("Amount", SyncText.label("amountPaise")); assertEquals("Date", SyncText.label("epochDay")); assertEquals("Contract amount", SyncText.label("contractAmountPaise")); assertEquals("Work account", SyncText.label("workAccountId")); assertEquals("Target end", SyncText.label("targetEndEpochDay")) }
    @Test fun everySyncedTableHasAName() = assertEquals(com.buildledger.core.database.SyncSchema.TABLES.toSet(), SyncText.knownTables)
    @Test fun onlyDifferencesAreCompared_moneyFirst() {
        val a = SyncText.parse("""{"title":"Sand","amountPaise":100,"notes":"","updatedAt":1}"""); val b = SyncText.parse("""{"title":"Sand 2","amountPaise":200,"notes":"","updatedAt":2}""")
        assertEquals(listOf("amountPaise", "title"), SyncText.columns("expenses", a, b)); assertEquals(listOf("amountPaise", "title"), SyncText.columns("expenses", a, null)); assertEquals("Expense: Sand", SyncText.title("expenses", a))
    }
}

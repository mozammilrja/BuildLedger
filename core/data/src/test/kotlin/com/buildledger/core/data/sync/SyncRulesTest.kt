package com.buildledger.core.data.sync

import com.buildledger.core.data.sync.VersionVector.Order
import com.buildledger.core.database.SyncSchema
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncRulesTest {
    private fun v(s: String) = VersionVector.parse(s)
    private fun o(vararg p: Pair<String, String>) = JsonObject(p.associate { it.first to JsonPrimitive(it.second) })

    @Test fun vectors_tellOlderNewerAndApart() {
        assertEquals(Order.SAME, v("a:1").compare(v("a:1"))); assertEquals(Order.NEWER, v("a:2").compare(v("a:1"))); assertEquals(Order.OLDER, v("a:1").compare(v("a:1,b:1")))
        assertEquals(Order.APART, v("a:2").compare(v("a:1,b:1"))); assertEquals(Order.OLDER, v("").compare(v("a:1"))); assertEquals("a:2,b:1", "${v("a:2").max(v("a:1,b:1"))}"); assertEquals("a:1,b:1", "${v("a:1").next("b")}")
        // A decision contains both sides, so nobody is asked again.
        val decided = v("a:2").max(v("a:1,b:1")).next("a"); assertEquals(Order.NEWER, decided.compare(v("a:2"))); assertEquals(Order.NEWER, decided.compare(v("a:1,b:1")))
    }
    @Test fun differentFields_areMerged_theSameFieldIsNot() {
        val base = o("name" to "Wall", "notes" to "", "updatedAt" to "1")
        assertEquals(o("name" to "Wall 2", "notes" to "n", "updatedAt" to "3"), SyncRules.merge("rooms", base, o("name" to "Wall 2", "notes" to "", "updatedAt" to "2"), o("name" to "Wall", "notes" to "n", "updatedAt" to "3")))
        assertNull(SyncRules.merge("rooms", base, o("name" to "A", "notes" to "", "updatedAt" to "2"), o("name" to "B", "notes" to "", "updatedAt" to "2")))
        assertNull("without a common origin nothing is guessed", SyncRules.merge("rooms", null, base, o("name" to "X")))
    }
    /** One phone decides about an overpayment while the other records one more payment: decided is what the owner saw, not what the other phone has worked out meanwhile. */
    @Test fun aDecision_holdsForTheAmountItWasAbout() {
        fun finding(status: String, amount: String) = o("status" to status, "amountPaise" to amount, "description" to "over by $amount")
        val base = finding("OPEN", "705000"); val more = finding("OPEN", "805000")
        for (d in listOf("VERIFIED", "RESOLVED", "DISMISSED")) { val decided = finding(d, "705000"); assertEquals(decided, SyncRules.merge("reconciliation_issues", base, decided, more)); assertEquals(decided, SyncRules.merge("reconciliation_issues", base, more, decided)) }
        assertEquals("both decided: the smaller amount", finding("VERIFIED", "705000"), SyncRules.merge("reconciliation_issues", base, finding("VERIFIED", "805000"), finding("VERIFIED", "705000")))
        assertNull("two different decisions: the owner says which", SyncRules.merge("reconciliation_issues", base, finding("VERIFIED", "705000"), finding("DISMISSED", "705000")))
        assertEquals("nobody has decided", more, SyncRules.merge("reconciliation_issues", base, base, more))
    }
    @Test fun money_isNeverMerged() {
        val base = o("amountPaise" to "100", "notes" to "")
        SyncRules.FINANCIAL.forEach { assertTrue(it, it in SyncSchema.TABLES); assertNull(it, SyncRules.merge(it, base, o("amountPaise" to "100", "notes" to "a"), o("amountPaise" to "200", "notes" to ""))) }
        assertTrue(SyncRules.differences("payments", o("updatedAt" to "1"), o("updatedAt" to "2")).isEmpty())
    }
}

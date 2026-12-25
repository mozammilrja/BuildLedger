package com.buildledger.core.finance

import com.buildledger.core.finance.RetentionMath.Check
import com.buildledger.core.model.Money
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RetentionTest {
    private fun r(v: Long) = Money.rupees(v)
    private val holdback = Holdback(id = 1, amount = r(10_000), contractId = 7)
    private fun release(id: Long, amount: Long, op: String = "op$id") = RetentionRelease(id, 1, r(amount), 100 + id, op)

    /** The approved acceptance scenario, step by step. */
    @Test fun acceptanceScenario_releaseAndPayInStages() {
        val releases = mutableListOf<RetentionRelease>()
        var paid = r(90_000)
        fun pos() = RetentionMath.position(r(100_000), r(100_000), listOf(holdback), releases, paid)

        pos().let { // before release
            assertEquals(r(10_000), it.heldRetention); assertEquals(r(0), it.payableNowOutstanding); assertEquals(r(10_000), it.earnedOutstanding)
        }
        releases += release(1, 4_000)
        pos().let {
            assertEquals(r(4_000), it.releasedRetention); assertEquals(r(6_000), it.heldRetention)
            assertEquals(r(4_000), it.payableNowOutstanding); assertEquals(r(10_000), it.earnedOutstanding); assertEquals(r(90_000), it.actualPaid)
        }
        paid += r(4_000)
        pos().let { assertEquals(r(94_000), it.actualPaid); assertEquals(r(0), it.payableNowOutstanding); assertEquals(r(6_000), it.earnedOutstanding) }
        releases += release(2, 6_000)
        pos().let { assertEquals(r(0), it.heldRetention); assertEquals(r(6_000), it.payableNowOutstanding) }
        paid += r(6_000)
        pos().let {
            assertEquals(r(100_000), it.actualPaid); assertEquals(r(0), it.payableNowOutstanding); assertEquals(r(0), it.earnedOutstanding)
            assertTrue(it.isSettled)
            assertEquals(r(100_000), it.contractValue) // contract value never changed
        }
    }

    @Test fun partiallyEarnedMilestoneContract() {
        // ₹1,00,000 contract, ₹60,000 of milestones complete, 10% held on the earned work, ₹50,000 paid.
        val hb = Holdback(1, r(6_000), contractId = 7, milestoneId = 3)
        val p = RetentionMath.position(r(100_000), r(60_000), listOf(hb), emptyList(), r(50_000))
        assertEquals(r(40_000), p.unearnedValue)
        assertEquals(r(54_000), p.cumulativePayable)
        assertEquals(r(4_000), p.payableNowOutstanding)
        assertEquals(r(10_000), p.earnedOutstanding)
        assertFalse(p.isSettled)
    }

    @Test fun multiplePartialReleases_thenFullyReleasedIsRejected() {
        val rel = listOf(release(1, 2_500), release(2, 2_500), release(3, 5_000))
        assertEquals(r(0), RetentionMath.remaining(holdback, rel))
        val c = RetentionMath.validate(holdback, 7, r(1), "op4", null, rel)
        assertTrue(c is Check.Rejected && c.reason.contains("fully released"))
    }

    @Test fun invalidAmounts_areRejected() {
        assertTrue(RetentionMath.validate(holdback, 7, r(0), "a", null, emptyList()) is Check.Rejected)
        assertTrue(RetentionMath.validate(holdback, 7, Money(-100), "b", null, emptyList()) is Check.Rejected)
        assertTrue(RetentionMath.validate(holdback, 7, r(10_001), "c", null, emptyList()) is Check.Rejected)
        assertTrue(RetentionMath.validate(holdback, 7, r(6_001), "d", null, listOf(release(1, 4_000))) is Check.Rejected)
        assertEquals(Check.Ok, RetentionMath.validate(holdback, 7, r(6_000), "e", null, listOf(release(1, 4_000))))
    }

    @Test fun missingOrUnrelatedHoldback_isRejected() {
        assertTrue((RetentionMath.validate(null, 7, r(100), "x", null, emptyList()) as Check.Rejected).reason.contains("doesn't exist"))
        assertTrue((RetentionMath.validate(holdback, 8, r(100), "y", null, emptyList()) as Check.Rejected).reason.contains("different contract"))
    }

    @Test fun idempotency_sameDetailsReturnsExisting_differentDetailsRejected() {
        val existing = release(1, 4_000, op = "release-uuid")
        val same = RetentionMath.validate(holdback, 7, r(4_000), "release-uuid", existing, listOf(existing))
        assertEquals(Check.AlreadyApplied(existing), same)
        assertTrue(RetentionMath.validate(holdback, 7, r(3_000), "release-uuid", existing, listOf(existing)) is Check.Rejected)
        assertTrue(RetentionMath.validate(Holdback(2, r(5_000)), null, r(4_000), "release-uuid", existing, listOf(existing)) is Check.Rejected)
    }

    @Test fun releaseIsNotAPayment_andNeverChangesCostOrContractValue() {
        val before = RetentionMath.position(r(100_000), r(100_000), listOf(holdback), emptyList(), r(90_000))
        val after = RetentionMath.position(r(100_000), r(100_000), listOf(holdback), listOf(release(1, 10_000)), r(90_000))
        assertEquals(before.actualPaid, after.actualPaid)
        assertEquals(before.contractValue, after.contractValue)
        assertEquals(before.earnedValue, after.earnedValue)
        assertEquals(r(10_000), after.payableNowOutstanding)
    }

    @Test fun overReleasedHistory_isCappedPerHoldback() {
        // Even if bad historical data released more than was held, released retention never exceeds the holdback.
        val p = RetentionMath.position(r(100_000), r(100_000), listOf(holdback), listOf(release(1, 8_000), release(2, 8_000)), r(90_000))
        assertEquals(r(10_000), p.releasedRetention); assertEquals(r(0), p.heldRetention)
    }

    @Test fun paidBeyondEarned_isAnAdvanceNotOffset() {
        val p = RetentionMath.position(r(100_000), r(40_000), listOf(Holdback(1, r(4_000))), emptyList(), r(45_000))
        assertEquals(r(5_000), p.paidBeyondEarned); assertEquals(r(0), p.payableNowOutstanding)
    }
}

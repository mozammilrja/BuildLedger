package com.buildledger.core.finance

import com.buildledger.core.finance.AllocationMath.Check
import com.buildledger.core.model.Money
import com.buildledger.core.model.PaymentType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PaymentAllocationsTest {
    private fun r(v: Long) = Money.rupees(v)
    private val ramesh = Recipient.worker(1)
    private val suresh = Recipient.worker(2)
    private val ganesh = Recipient.worker(3)
    private val gupta = Recipient.contractor(9)
    private val eligible = setOf(ramesh, suresh, ganesh, gupta)
    private val pay = AllocatablePayment(10, accountId = 1, type = PaymentType.PAYMENT, amount = r(10_000), effective = true)

    private val entries = mutableListOf<AllocationEntry>()
    private var nextId = 1L

    /** Validates and, when Ok, appends rows like the repository does. */
    private fun apply(targets: Map<Recipient, Money>, op: String, reason: String = "", p: AllocatablePayment = pay): Check {
        val c = AllocationMath.validate(p, eligible, targets, reason, op, entries.filter { it.operationId == op }, entries.toList())
        if (c is Check.Ok) c.changes.forEach { (rcp, delta, target) -> entries += AllocationEntry(nextId++, p.id, rcp, delta, target, op, reason) }
        return c
    }

    @Test fun partialAllocation_leavesRestUnallocated() {
        assertTrue(apply(mapOf(ramesh to r(6_000)), "op1") is Check.Ok)
        assertEquals(r(6_000), AllocationMath.allocated(entries, pay.id))
        assertEquals(r(4_000), AllocationMath.unallocated(pay, entries))
    }

    @Test fun groupPayment_multipleRecipients_andOverAllocationRejected() {
        assertTrue(apply(mapOf(ramesh to r(4_000), suresh to r(3_000), ganesh to r(2_000)), "group") is Check.Ok)
        assertEquals(r(1_000), AllocationMath.unallocated(pay, entries))
        val over = apply(mapOf(gupta to r(1_500)), "over")
        assertTrue(over is Check.Rejected)
        assertEquals(r(1_000), AllocationMath.unallocated(pay, entries))
        assertTrue(apply(mapOf(gupta to r(1_000)), "rest") is Check.Ok)
        assertEquals(Money.ZERO, AllocationMath.unallocated(pay, entries))
    }

    @Test fun correction_appendsDeltasAndKeepsHistory() {
        apply(mapOf(ramesh to r(10_000)), "first")
        assertTrue("reason required", apply(mapOf(ramesh to r(6_000), suresh to r(4_000)), "fix") is Check.Rejected)
        assertTrue(apply(mapOf(ramesh to r(6_000), suresh to r(4_000)), "fix", reason = "Split was wrong") is Check.Ok)
        assertEquals(mapOf(ramesh to r(6_000), suresh to r(4_000)), AllocationMath.current(entries, pay.id))
        // History: original +10,000 row kept, correction −4,000 for Ramesh and +4,000 for Suresh appended.
        assertEquals(listOf(r(10_000), r(-4_000), r(4_000)), entries.map { it.delta })
        assertTrue(apply(mapOf(ramesh to Money.ZERO), "remove", reason = "Not Ramesh") is Check.Ok)
        assertEquals(mapOf(suresh to r(4_000)), AllocationMath.current(entries, pay.id))
        assertEquals(r(6_000), AllocationMath.unallocated(pay, entries))
    }

    @Test fun duplicateOperation_sameDetailsIsNoOp_differentDetailsRejected() {
        assertTrue(apply(mapOf(ramesh to r(5_000)), "op") is Check.Ok)
        val again = apply(mapOf(ramesh to r(5_000)), "op")
        assertTrue(again is Check.AlreadyApplied)
        assertEquals(1, entries.size)
        assertTrue(apply(mapOf(ramesh to r(6_000)), "op") is Check.Rejected)
        assertTrue(apply(mapOf(suresh to r(5_000)), "op") is Check.Rejected)
        assertEquals(r(5_000), AllocationMath.allocated(entries, pay.id))
    }

    @Test fun ineligibleRecipient_negative_reversalAndDeletedRejected() {
        assertTrue(apply(mapOf(Recipient.worker(99) to r(100)), "a") is Check.Rejected)
        assertTrue(apply(mapOf(ramesh to r(-100)), "b") is Check.Rejected)
        assertTrue(apply(mapOf(ramesh to r(100)), "c", p = pay.copy(type = PaymentType.REVERSAL)) is Check.Rejected)
        assertTrue(apply(mapOf(ramesh to r(100)), "d", p = pay.copy(effective = false)) is Check.Rejected)
        assertTrue(apply(emptyMap(), "e") is Check.Rejected)
        assertTrue(entries.isEmpty())
    }

    @Test fun concurrentAttempts_secondSeesFirstAndCannotExceed() {
        // Two requests prepared against the same empty state; the repository validates each inside its own write
        // transaction, so the second one is checked against the rows the first one committed.
        val first = apply(mapOf(ramesh to r(7_000)), "tap-1")
        val second = apply(mapOf(suresh to r(7_000)), "tap-2")
        assertTrue(first is Check.Ok); assertTrue(second is Check.Rejected)
        assertEquals(r(3_000), AllocationMath.unallocated(pay, entries))
    }

    @Test fun workerLevelPaid_comesOnlyFromAllocations_andReversalsRemoveThem() {
        val p1 = PaymentLine(10, PaymentType.PAYMENT, r(10_000), 1)
        val p2 = PaymentLine(11, PaymentType.PAYMENT, r(5_000), 2) // account-level, never allocated
        apply(mapOf(ramesh to r(6_000)), "x")
        val lines = listOf(p1 to 1L, p2 to 1L)
        val wp = AllocationMath.workerPayments(lines, entries)
        assertEquals(1, wp.size)
        assertEquals(r(6_000), WorkforceMath.paid(wp.filter { it.workerId == 1L }.map { it.line }))
        assertEquals(Money.ZERO, WorkforceMath.paid(wp.filter { it.workerId == 2L }.map { it.line }))
        // Reverse p1: the allocation stays on record but no longer counts.
        val rev = PaymentLine(12, PaymentType.REVERSAL, r(10_000), 3, reversesPaymentId = 10)
        val after = AllocationMath.workerPayments(lines + (rev to 1L), entries)
        assertEquals(1, after.size); assertTrue(after[0].line.deleted)
        assertEquals(Money.ZERO, WorkforceMath.paid(after.map { it.line }))
        // Deleted payment: same.
        val del = AllocationMath.workerPayments(listOf(p1.copy(deleted = true) to 1L), entries)
        assertEquals(Money.ZERO, WorkforceMath.paid(del.map { it.line }))
    }

    @Test fun refundAllocatedToWorker_reducesTheirPaid() {
        val refund = AllocatablePayment(20, 1, PaymentType.REFUND, r(1_500), true)
        apply(mapOf(ramesh to r(10_000)), "pay")
        apply(mapOf(ramesh to r(1_500)), "refund", p = refund)
        val lines = listOf(PaymentLine(10, PaymentType.PAYMENT, r(10_000), 1) to 1L, PaymentLine(20, PaymentType.REFUND, r(1_500), 2) to 1L)
        assertEquals(r(8_500), WorkforceMath.paid(AllocationMath.workerPayments(lines, entries).map { it.line }))
    }

    @Test fun allocatedPlusUnallocated_equalsNetRecordedPayments() {
        val lines = listOf(
            PaymentLine(10, PaymentType.PAYMENT, r(10_000), 1),
            PaymentLine(11, PaymentType.ADVANCE, r(2_000), 2),
            PaymentLine(20, PaymentType.REFUND, r(1_500), 3),
            PaymentLine(30, PaymentType.PAYMENT, r(7_000), 4),
            PaymentLine(31, PaymentType.REVERSAL, r(7_000), 5, reversesPaymentId = 30),
            PaymentLine(40, PaymentType.PAYMENT, r(999), 6, deleted = true),
        )
        apply(mapOf(ramesh to r(6_000), suresh to r(1_000)), "a")
        apply(mapOf(ganesh to r(2_000)), "b", p = AllocatablePayment(11, 1, PaymentType.ADVANCE, r(2_000), true))
        apply(mapOf(ramesh to r(500)), "c", p = AllocatablePayment(20, 1, PaymentType.REFUND, r(1_500), true))
        apply(mapOf(suresh to r(7_000)), "d", p = AllocatablePayment(30, 1, PaymentType.PAYMENT, r(7_000), true)) // later reversed
        val b = AllocationMath.balance(lines, entries)
        val enginePaid = FinancialEngine.effectivePayments(lines).let { e ->
            e.filter { it.type == PaymentType.PAYMENT || it.type == PaymentType.ADVANCE }.fold(Money.ZERO) { a, l -> a + l.amount } -
                e.filter { it.type == PaymentType.REFUND }.fold(Money.ZERO) { a, l -> a + l.amount }
        }
        assertEquals(enginePaid, b.netRecorded)
        assertEquals(r(10_500), b.netRecorded)
        assertEquals(r(6_000 + 1_000 + 2_000 - 500), b.allocated)
        assertEquals(b.netRecorded, b.allocated + b.unallocated)
    }

    @Test fun oneWhoGotAllOfIt() {
        assertEquals(ramesh, AllocationMath.wholeTo(r(500), mapOf(ramesh to r(500)))); assertEquals(null, AllocationMath.wholeTo(r(500), mapOf(ramesh to r(400)))); assertEquals(null, AllocationMath.wholeTo(r(500), mapOf(ramesh to r(400), suresh to r(100))))
        assertEquals(null, AllocationMath.wholeTo(r(500), emptyMap())); assertEquals("counted twice", null, AllocationMath.wholeTo(r(500), mapOf(ramesh to r(500), suresh to r(500))))
    }

    @Test fun recipientKeyRoundTrip() {
        assertEquals(ramesh, Recipient.parse(ramesh.key)); assertEquals(gupta, Recipient.parse("C:9"))
        assertEquals(null, Recipient.parse("X:1")); assertEquals(null, Recipient.parse("W:"))
    }
}

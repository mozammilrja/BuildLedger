package com.buildledger.core.data.repo

import com.buildledger.core.database.entity.PaymentEntity
import com.buildledger.core.database.entity.PaymentRecipientAllocationEntity
import com.buildledger.core.finance.Recipient
import com.buildledger.core.model.Money
import com.buildledger.core.model.PaymentMode
import com.buildledger.core.model.PaymentType
import com.buildledger.core.model.sumOfMoney
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** Payments that don't say who got them, and who got the others. */
class OpenPaymentsTest {
    private fun r(v: Long) = Money.rupees(v)
    private fun pay(id: Long, rupees: Long, account: Long = 1, day: Long = 100, type: PaymentType = PaymentType.PAYMENT, worker: Long? = null, contractor: Long? = null, reverses: Long? = null, deleted: Boolean = false) =
        PaymentEntity(id = id, projectId = 1, workAccountId = account, workerId = worker, contractorId = contractor, type = type, amountPaise = rupees * 100, epochDay = day, mode = PaymentMode.CASH, reversesPaymentId = reverses, createdAt = 0, updatedAt = 0, deletedAt = if (deleted) 1 else null)
    private fun got(payment: Long, worker: Long, rupees: Long, id: Long = payment * 100 + worker) = PaymentRecipientAllocationEntity(id = id, paymentId = payment, workerId = worker, recipientKey = "W:$worker", deltaPaise = rupees * 100, targetPaise = rupees * 100, operationId = "op$id", createdAt = 0)
    private fun finance(payments: List<PaymentEntity>, got: List<PaymentRecipientAllocationEntity>) = FinanceRepository.empty().let { it.copy(ledger = it.ledger.copy(payments = payments, allocations = got)) }

    @Test fun onlyWhatIsOpen_andStillCounts_newestFirst() {
        val f = finance(listOf(pay(1, 500, day = 100), pay(2, 800, day = 103), pay(3, 300, day = 102), pay(4, 900, account = 2), pay(5, 700, deleted = true), pay(6, 600), pay(7, 600, type = PaymentType.REVERSAL, reverses = 6), pay(8, 50, day = 103, type = PaymentType.REFUND), pay(9, 400)),
            listOf(got(2, 1, 300), got(3, 1, 300), got(9, 1, 400), got(9, 2, 400)))
        assertEquals("shared in part, given completely, another work, deleted, reversed, counted twice", listOf(8L to r(50), 2L to r(500), 9L to r(-400), 1L to r(500)), FinanceRepository.openPayments(f, setOf(1)).map { it.first.id to it.second })
        assertEquals(listOf(4L), FinanceRepository.openPayments(f, setOf(2)).map { it.first.id }); assertTrue(FinanceRepository.openPayments(f, emptySet()).isEmpty())
    }

    @Test fun togetherItIsTheUnallocatedAmount() = repeat(300) { seed ->
        val x = Random(seed); val pays = List(x.nextInt(0, 25)) { i -> pay(i + 1L, x.nextLong(1, 90) * 100, x.nextLong(1, 3), 100L + x.nextInt(20), listOf(PaymentType.PAYMENT, PaymentType.ADVANCE, PaymentType.REFUND).random(x), deleted = x.nextInt(9) == 0) }
        val undone = pays.filter { x.nextInt(8) == 0 }.mapIndexed { i, p -> p.copy(id = 1_000L + i, type = PaymentType.REVERSAL, reversesPaymentId = p.id, deletedAt = null) }
        val given = pays.flatMap { p -> List(x.nextInt(0, 3)) { w -> got(p.id, w + 1L, p.amountPaise / 100 / x.nextLong(1, 4)) } }; val f = finance(pays + undone, given)
        for (a in 1L..2) assertEquals("ledger $seed", FinanceRepository.allocationBalance(f, a).unallocated, FinanceRepository.openPayments(f, setOf(a)).sumOfMoney { (p, open) -> if (p.type == PaymentType.REFUND) -open else open })
    }

    @Test fun whoGotAPayment() {
        val w = Recipient.worker(4); val v = Recipient.worker(5); val p = pay(1, 500)
        assertNull("nobody is known", FinanceRepository.person(p)); assertEquals("W:4", FinanceRepository.person(p.copy(workerId = 4))); assertEquals("C:2", FinanceRepository.person(p.copy(contractorId = 2)))
        assertEquals("said later", "W:4", FinanceRepository.person(p, mapOf(w to r(500)))); assertNull("shared", FinanceRepository.person(p, mapOf(w to r(200), v to r(300)))); assertNull("part of it is open", FinanceRepository.person(p, mapOf(w to r(200))))
        assertEquals("corrected later: what was said last counts", "W:5", FinanceRepository.person(p.copy(workerId = 4), mapOf(v to r(500))))
    }
}

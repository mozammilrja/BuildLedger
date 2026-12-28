package com.buildledger.core.data.repo

import com.buildledger.core.database.entity.MaterialEntity
import com.buildledger.core.database.entity.PurchaseEntity
import com.buildledger.core.database.entity.PurchaseItemEntity
import com.buildledger.core.database.entity.StockMovementEntity
import com.buildledger.core.model.Money
import com.buildledger.core.model.PurchaseStatus
import com.buildledger.core.model.StockMovementType
import com.buildledger.core.model.sumOfMoney
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import kotlin.random.Random

/** The list of materials with what they cost, for Home and the materials pages. It always agrees with the bills. */
class BoughtTest {
    private fun material(id: Long, name: String = "M$id") = MaterialEntity(id = id, projectId = 1, name = name, category = "", unit = "bag", createdAt = 0, updatedAt = 0)
    private fun bill(id: Long, status: PurchaseStatus = PurchaseStatus.DELIVERED, order: Boolean = false, transport: Long = 0) = PurchaseEntity(id = id, projectId = 1, supplierId = 1, status = status, isPurchaseOrder = order, transportPaise = transport, epochDay = 100, createdAt = 0, updatedAt = 0)
    private fun line(id: Long, bill: Long, material: Long, quantity: String, rupees: Long) = PurchaseItemEntity(id = id, purchaseId = bill, materialId = material, quantity = BigDecimal(quantity), ratePaise = rupees * 100)
    private fun used(material: Long, work: Long, quantity: String, line: Long? = null, type: StockMovementType = StockMovementType.OUT_CONSUMPTION) = StockMovementEntity(materialId = material, type = type, quantity = BigDecimal(quantity), epochDay = 100, workAccountId = work, purchaseItemId = line, createdAt = 0)

    @Test fun oneLineForEachMaterial_withItsWorks_theMostExpensiveFirst() {
        val bills = listOf(bill(1, transport = 50_000), bill(2), bill(3, PurchaseStatus.CANCELLED), bill(4, PurchaseStatus.ORDERED, order = true)); val lines = listOf(line(1, 1, 1, "10", 300), line(2, 2, 1, "30", 340), line(3, 2, 2, "2", 9_000), line(4, 3, 2, "9", 9_000), line(5, 4, 3, "5", 700), line(6, 1, 4, "7", 10))
        val all = Bought.of(listOf(material(1), material(2), material(3), material(4)), lines, bills, listOf(used(1, 7, "10", 1), used(1, 8, "25", 2), used(1, 8, "20", type = StockMovementType.IN_RETURN_FROM_SITE), used(2, 7, "2", 3)))
        assertEquals("taken back and only ordered costs nothing", listOf(2L, 1L, 4L), all.map { it.material.id }); assertEquals(listOf(18_000L, 13_200L, 70L).map(Money::rupees), all.map { it.amount })
        all[1].let { assertEquals(0, BigDecimal(40).compareTo(it.quantity)); assertEquals("two prices: the average", Money.rupees(330), it.rate); assertEquals("ten here, five there after what came back", listOf(7L, 8L), it.works) }; assertTrue("still in the store", all[2].works.isEmpty())
    }

    /** Whatever was bought: the list, with the transport, is what the suppliers' accounts say; and what the works cost is all of it when nothing is left over. */
    @Test fun itAlwaysAddsUpToTheBills() = repeat(300) { seed ->
        val x = Random(seed); val materials = List(x.nextInt(1, 7)) { material(it + 1L) }; val bills = List(x.nextInt(0, 9)) { i -> bill(i + 1L, if (x.nextInt(6) == 0) PurchaseStatus.CANCELLED else PurchaseStatus.DELIVERED, transport = if (x.nextInt(3) == 0) x.nextLong(1, 90_000) else 0) }
        val lines = bills.flatMap { b -> List(x.nextInt(1, 5)) { b.id } }.mapIndexed { i, b -> PurchaseItemEntity(id = i + 1L, purchaseId = b, materialId = materials.random(x).id, quantity = BigDecimal.valueOf(x.nextLong(1, 4_000), x.nextInt(0, 3)), ratePaise = x.nextLong(1, 900_000)) }
        val counted = bills.filter(FinanceRepository::countsAsCost); val billed = counted.sumOfMoney { FinanceRepository.purchaseTotal(it, lines) }; val moves = lines.filter { l -> counted.any { it.id == l.purchaseId } }.map { l -> used(l.materialId, x.nextLong(1, 5), l.quantity.toPlainString(), l.id) }
        val list = Bought.of(materials, lines, bills, moves); fun near(what: String, a: Money, b: Money, paise: Int) = assertTrue("ledger $seed: $what $a, $b", kotlin.math.abs(a.paise - b.paise) <= paise)
        near("the bills", billed, list.sumOfMoney { it.amount } + Money(counted.sumOf { it.transportPaise }), lines.size); assertEquals("most expensive first", list.map { it.amount.paise }.sortedDescending(), list.map { it.amount.paise })
        val f = FinanceRepository.empty().let { it.copy(ledger = it.ledger.copy(purchases = bills, purchaseItems = lines)) }; near("the works", billed, materialByWork(f, materials, moves).values.sumOfMoney { it }, 2 * lines.size + 4)
        assertEquals("each work alone as together", moves.groupBy { it.workAccountId!! }.mapValues { (_, l) -> MaterialUse.of(l, materials, lines, bills, moves).totalValue }.filterValues { it.isPositive }, materialByWork(f, materials, moves))
    }
}

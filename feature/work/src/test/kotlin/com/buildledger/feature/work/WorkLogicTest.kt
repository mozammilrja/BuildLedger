package com.buildledger.feature.work

import com.buildledger.core.data.repo.MaterialUse
import com.buildledger.core.database.entity.MaterialEntity
import com.buildledger.core.database.entity.PurchaseEntity
import com.buildledger.core.database.entity.PurchaseItemEntity
import com.buildledger.core.database.entity.StockMovementEntity
import com.buildledger.core.model.Money
import com.buildledger.core.model.PricingMethod
import com.buildledger.core.model.PurchaseStatus
import com.buildledger.core.model.StockMovementType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal

class WorkLogicTest {
    private val cement = MaterialEntity(id = 1, projectId = 1, name = "OPC 53 Cement", category = "Cement", unit = "bags", createdAt = 0, updatedAt = 0)
    private val sand = MaterialEntity(id = 2, projectId = 1, name = "River sand", category = "Sand", unit = "cu ft", defaultRatePaise = 6_800, createdAt = 0, updatedAt = 0)
    private val waterproof = MaterialEntity(id = 3, projectId = 1, name = "LW+", category = "Chemicals", unit = "L", createdAt = 0, updatedAt = 0)
    private fun purchase(id: Long, status: PurchaseStatus = PurchaseStatus.DELIVERED, po: Boolean = false) =
        PurchaseEntity(id = id, projectId = 1, supplierId = 1, epochDay = 0, status = status, isPurchaseOrder = po, createdAt = 0, updatedAt = 0)
    private fun move(material: Long, qty: String, type: StockMovementType = StockMovementType.OUT_CONSUMPTION) =
        StockMovementEntity(materialId = material, type = type, quantity = BigDecimal(qty), epochDay = 0, workAccountId = 4, createdAt = 0)

    @Test fun materialUse_valuesConsumptionAtWeightedPurchaseRate() {
        val purchases = listOf(purchase(1), purchase(2), purchase(3, PurchaseStatus.CANCELLED), purchase(4, po = true))
        val items = listOf(
            PurchaseItemEntity(purchaseId = 1, materialId = 1, quantity = BigDecimal(100), ratePaise = 38_000),
            PurchaseItemEntity(purchaseId = 2, materialId = 1, quantity = BigDecimal(100), ratePaise = 40_000),
            // Cancelled bill and purchase order don't set the rate.
            PurchaseItemEntity(purchaseId = 3, materialId = 1, quantity = BigDecimal(100), ratePaise = 99_900),
            PurchaseItemEntity(purchaseId = 4, materialId = 1, quantity = BigDecimal(100), ratePaise = 99_900),
        )
        val use = MaterialUse.of(
            listOf(move(1, "100"), move(1, "50"), move(1, "5", StockMovementType.IN_RETURN_FROM_SITE), move(2, "450"), move(3, "15")),
            listOf(cement, sand, waterproof), items, purchases,
        )
        val c = use.lines.first { it.materialId == 1L }
        assertEquals(0, BigDecimal(145).compareTo(c.quantity))
        assertEquals(Money.rupees(390 * 145), c.value)             // avg ₹390/bag × 145 bags = ₹56,550
        val s = use.lines.first { it.materialId == 2L }
        assertEquals(Money.rupees(68 * 450), s.value)              // no purchases: default rate ₹68
        val w = use.lines.first { it.materialId == 3L }
        assertNull(w.value)                                          // no rate known: not valued
        assertEquals(Money.rupees(56_550 + 30_600), use.totalValue)
        assertEquals(5, use.movements.size)
    }

    /** Tiles bought for this work at ₹850; later others buy the same at ₹900. What this work cost doesn't change any more. */
    @Test fun boughtForAWork_costsWhatItsBillSays() {
        val bills = listOf(purchase(1).copy(transportPaise = 80_000), purchase(2), purchase(3)); val items = listOf(PurchaseItemEntity(11, 1, 1, BigDecimal(24), 85_000), PurchaseItemEntity(12, 2, 1, BigDecimal(10), 90_000), PurchaseItemEntity(13, 3, 1, BigDecimal(5), 100_000))
        val own = move(1, "24").copy(id = 1, purchaseItemId = 11); val elsewhere = move(1, "5").copy(id = 2, purchaseItemId = 13, workAccountId = 9); fun use(vararg moves: StockMovementEntity) = MaterialUse.of(moves.toList(), listOf(cement), items, bills, moves.toList() + elsewhere)
        val one = use(own); assertEquals(Money.rupees(850 * 24), one.lines.single().value); assertEquals(0, BigDecimal(85_000).compareTo(one.lines.single().avgRatePaise)); assertEquals(Money.rupees(800), one.transport); assertEquals("with the transport on its bill", Money.rupees(850 * 24 + 800), one.totalValue)
        val more = use(own, move(1, "2")); assertEquals("two from the store: at the price of what is in the store, not of what others bought for themselves", Money.rupees(850 * 24 + 900 * 2), more.lines.single().value); assertEquals(0, BigDecimal(26).compareTo(more.lines.single().quantity))
        val less = use(own, move(1, "4", StockMovementType.IN_RETURN_FROM_SITE)); assertEquals("four went back into the store", Money.rupees(850 * 24 - 900 * 4), less.lines.single().value); val other = move(1, "3").copy(workAccountId = 9)
        MaterialUse.of(listOf(other), listOf(cement), items, bills, listOf(own, elsewhere, other)).let { assertEquals("another work takes three from the store", Money.rupees(900 * 3), it.lines.single().value); assertEquals(Money.ZERO, it.transport) }
        val broken = MaterialUse.of(listOf(own.copy(quantity = BigDecimal(22))), listOf(cement), items, bills); assertEquals("two arrived broken: they were paid for this work too", Money.rupees(850 * 24), broken.lines.single().value)
        // One paper bill, two works: tiles for 9,000 here, sand for 3,000 elsewhere, 400 for the lorry.
        val both = listOf(purchase(7).copy(transportPaise = 40_000)); val lines = listOf(PurchaseItemEntity(71, 7, 1, BigDecimal(10), 90_000), PurchaseItemEntity(72, 7, 2, BigDecimal(50), 6_000)); val here = move(1, "10").copy(purchaseItemId = 71); val there = move(2, "50").copy(purchaseItemId = 72, workAccountId = 9)
        fun part(m: StockMovementEntity) = MaterialUse.of(listOf(m), listOf(cement, sand), lines, both, listOf(here, there))
        assertEquals(Money.rupees(300) to Money.rupees(9_300), part(here).let { it.transport to it.totalValue }); assertEquals(Money.rupees(100) to Money.rupees(3_100), part(there).let { it.transport to it.totalValue })
    }

    @Test fun pricingChoice_mapsEveryMethod() {
        assertEquals(PricingChoice.UNIT, PricingChoice.of(PricingMethod.VOLUME))
        assertEquals(PricingChoice.DAILY, PricingChoice.of(PricingMethod.HOURLY))
        PricingChoice.entries.forEach { assertEquals(it, PricingChoice.of(it.pricing)) }
    }

    @Test fun defaultUnit_keepsCustomUnitForPerUnitPricing() {
        assertEquals("sq ft", defaultUnit(PricingMethod.AREA, "kg"))
        assertEquals("kg", defaultUnit(PricingMethod.QUANTITY, "kg"))
        assertEquals("rft", defaultUnit(PricingMethod.QUANTITY, "sq ft"))
    }

    @Test fun groupShort_labels() {
        assertEquals("Civil", groupShort("Civil & structural"))
        assertEquals("Solar", groupShort("Solar"))
    }
}

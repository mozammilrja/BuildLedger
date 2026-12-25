package com.buildledger.feature.work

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

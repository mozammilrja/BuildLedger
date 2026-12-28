package com.buildledger.feature.tiles

import com.buildledger.core.data.repo.tileMaterialName
import com.buildledger.core.model.Money
import org.junit.Assert.assertEquals
import org.junit.Test
import java.math.BigDecimal

class TileMathTest {
    @Test fun tileAndBoxCoverage() {
        assertEquals(0, BigDecimal("3.875").compareTo(TileMath.tileSqFt(600, 600).setScale(3, java.math.RoundingMode.HALF_UP)))
        assertEquals(0, BigDecimal("15.50").compareTo(TileMath.boxSqFt(600, 600, 4).setScale(2, java.math.RoundingMode.HALF_UP)))
    }

    @Test fun boxesRoundUpWithWastage() {
        // 352 sq ft + 10% = 387.2 sq ft; 387.2 / 15.5 = 24.98 → 25 boxes (design: Living & Dining, 25 boxes)
        assertEquals(25, TileMath.boxes(BigDecimal(352), BigDecimal(10), TileMath.boxSqFt(600, 600, 4)))
        assertEquals(1, TileMath.boxes(BigDecimal("0.1"), BigDecimal.ZERO, BigDecimal(16)))
        assertEquals(10, TileMath.boxes(BigDecimal(160), BigDecimal.ZERO, BigDecimal(16)))
    }

    @Test(expected = IllegalArgumentException::class) fun zeroCoverageRejected() { TileMath.boxes(BigDecimal.TEN, BigDecimal.ZERO, BigDecimal.ZERO) }

    @Test fun estimatesAndShortfall() {
        assertEquals(Money.rupees(25_000), TileMath.tileCost(25, Money.rupees(1_000)))
        assertEquals(Money.rupees(7_040), TileMath.labourCost(BigDecimal(352), Money.rupees(20)))
        assertEquals(3, TileMath.shortfall(25, 24, 2))
        assertEquals(0, TileMath.shortfall(25, 30, 1))
    }

    @Test fun materialName() = assertEquals("Tiles — Kajaria Glossy 600×600", tileMaterialName("Kajaria Glossy", 600, 600))
}

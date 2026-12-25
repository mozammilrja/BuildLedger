package com.buildledger.core.calculations

import com.buildledger.core.model.Money
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class GeometryTest {
    @Test fun bigMathAtanAndSqrt() {
        assertClose("0.785398163397", BigMath.atan(BigDecimal.ONE), 12)
        assertClose("34.992020198559", BigMath.toDegrees(BigMath.atan(BigDecimal("0.7"))), 12)
        assertClose("71.565051177078", BigMath.toDegrees(BigMath.atan(BigDecimal(3))), 12)
        assertClose("0", BigMath.atan(BigDecimal.ZERO))
        assertClose("12.206555615734", BigMath.hypot(BigDecimal(7), BigDecimal(10)), 12)
    }

    /** Matches design 144: 18 risers, 7.00 in, 17 treads @ 10", run 14'2", 35.0°. */
    @Test fun staircaseGeometry() {
        val r = run(StaircaseGeometryCalculator)
        r.assertPrimary("18", "risers")
        assertEquals("17 treads @ 10\" • run = 14'2\"", r.caption)
        assertEquals("7.00 in (178 mm)", r.value("Exact riser height"))
        assertEquals("35.0°", r.value("Pitch angle"))
        assertEquals("610 mm OK", r.value("2R + T"))
        assertTrue(r.warnings.isEmpty())
        // 10'6" typed as feet-inches gives the same answer
        assertEquals("18", run(StaircaseGeometryCalculator, "height" to "10'6\"").primaryValue)
    }

    @Test fun staircaseGeometryWarnings() {
        val r = run(StaircaseGeometryCalculator, "riser" to "8", "tread" to "9") // 126 / 8 → 16 risers of 7.875 in (200 mm)
        r.assertPrimary("16", "risers")
        assertEquals(2, r.warnings.size)
        assertTrue(r.warnings[0].startsWith("Riser 200 mm is above the 190 mm"))
    }

    /** 1,040 ÷ 0.84 = 1,238.1 built-up; walls 198; super × 1.2 = 1,486. */
    @Test fun carpetBuiltUp() {
        val r = run(CarpetBuiltUpCalculator)
        r.assertPrimary("1,238", "sq ft")
        assertEquals("Built-up area (198 sq ft walls)", r.caption)
        assertEquals("1,486 sq ft", r.value("Super built-up (+20%)"))
    }

    /** Matches design 147: 42 × 10 + 29.5 × 10 = 715 sq ft. */
    @Test fun dimensionSheet() {
        val r = run(DimensionSheetCalculator)
        r.assertPrimary("715", "sq ft")
        assertEquals("420 sq ft", r.value("Line 1"))
        assertEquals("295 sq ft", r.value("Line 2"))
        val vol = run(DimensionSheetCalculator, "mode" to "volume", "d1" to "0.75", "n1" to "2", "d2" to "1")
        vol.assertPrimary("925", "cu ft") // 42 × 10 × 0.75 × 2 + 29.5 × 10 × 1
    }

    @Test fun dimensionSheetValidation() {
        assertEquals("Enter line 3 height or width", errors(DimensionSheetCalculator, "l3" to "12")["b3"])
        assertEquals("Enter line 1 depth", errors(DimensionSheetCalculator, "mode" to "volume")["d1"])
        assertEquals("Enter at least one line with length and height", errors(DimensionSheetCalculator, "l1" to "", "b1" to "", "l2" to "", "b2" to "")["_"])
    }

    /** Matches design 150: 141 sq ft over, ₹1,91,750 vs ₹1,82,585, overcharge ₹9,165. */
    @Test fun discrepancyCheck() {
        val r = run(DiscrepancyCheckCalculator)
        r.assertPrimary("141", "sq ft")
        assertEquals("Over-claimed by 5.02% (tolerance 2%)", r.caption)
        assertEquals("2,950 sq ft (₹1,91,750)", r.value("Contractor claimed"))
        assertEquals("2,809 sq ft (₹1,82,585)", r.value("Site verified"))
        assertEquals("₹9,165", r.value("Potential overcharge"))
        assertEquals("Mismatch", r.value("Status"))
        assertEquals(Money.rupees(9_165), r.cost)
        val within = run(DiscrepancyCheckCalculator, "claimed" to "2820")
        assertEquals("Within tolerance", within.value("Status"))
        assertTrue(within.warnings.isEmpty())
        assertEquals("Under-claimed by 1.07% (tolerance 2%)", run(DiscrepancyCheckCalculator, "claimed" to "2779").caption)
    }

    /** 22 × 16 × 10: floor 352, perimeter 76, walls 760, volume 3,520. */
    @Test fun roomDimensions() {
        val r = run(RoomDimensionsCalculator)
        r.assertPrimary("352", "sq ft")
        assertEquals("22'0\" × 16'0\" × 10'0\"", r.caption)
        assertEquals("76 RFT", r.value("Perimeter"))
        assertEquals("760 sq ft", r.value("Wall area"))
        assertEquals("3,520 cu ft", r.value("Room volume"))
    }
}

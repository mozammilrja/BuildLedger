package com.buildledger.core.calculations

import com.buildledger.core.model.Money
import org.junit.Assert.assertEquals
import org.junit.Test

class PlasterMasonryTest {
    /** Design screen 111: 312 ft × 10 ft − 311 sq ft @ ₹65 → 2,809 sq ft, ₹1,82,585. */
    @Test fun wallPlasterReproducesDesignAreaAndLabour() {
        val r = run(WallPlasterCalculator)
        r.assertPrimary("2,809", "sq ft")
        assertEquals("Gross 3,120 sq ft − 311 sq ft deductions", r.caption)
        assertEquals("₹1,82,585", r.value("Labour cost (@ ₹65/sq ft)"))
        assertEquals(Money.rupees(182_585), r.cost)
        assertDec("2809", r.quantity)
    }

    /** Dry = 2,809 × (12/304.8) × 1.30 × 1.25 = 179.71 cu ft; 1:5 → 29.95 cu ft ÷ 1.226 → 25 bags; sand 149.76 → 150 CFT. */
    @Test fun wallPlasterMortarFollowsMandatedFormula() {
        val r = run(WallPlasterCalculator)
        assertEquals("25 bags", r.value("Cement for 12 mm plaster (1:5)"))
        assertEquals("150 CFT", r.value("River sand"))
        assertEquals("179.71 cu ft", r.value("Dry mortar volume"))
    }

    @Test fun wallPlasterAcceptsFeetInches() {
        val r = run(WallPlasterCalculator, "length" to "10'6\"", "height" to "10", "openings" to "0", "rate" to "")
        r.assertPrimary("105", "sq ft")
        assertEquals(null, r.cost)
    }

    /** Screen 151: openings ≥ gross area is a form-level error. */
    @Test fun wallPlasterDeductionsExceedGross() {
        val e = errors(WallPlasterCalculator, "length" to "32", "height" to "10", "openings" to "450")
        assertEquals(mapOf("_" to "Deductions (450 sq ft) can't exceed the gross wall area (320 sq ft)"), e)
        assertEquals("Deductions (320 sq ft) can't exceed the gross wall area (320 sq ft)",
            errors(WallPlasterCalculator, "length" to "32", "height" to "10", "openings" to "320")["_"])
    }

    /** 2 × (22 + 16) × 10 − 18 = 742 sq ft (design living hall). */
    @Test fun roomPlaster() {
        val r = run(RoomPlasterCalculator)
        r.assertPrimary("742", "sq ft")
        assertEquals("760 sq ft", r.value("Gross wall area"))
        val withCeiling = run(RoomPlasterCalculator, "ceiling" to "yes", "rate" to "20")
        withCeiling.assertPrimary("1,094", "sq ft")
        assertEquals(Money.rupees(21_880), withCeiling.cost)
    }

    @Test fun roomPlasterDeductionError() {
        assertEquals("Deductions (800 sq ft) can't exceed the gross wall area (760 sq ft)", errors(RoomPlasterCalculator, "openings" to "800")["_"])
    }

    @Test fun plasterMortarResult() {
        val r = run(PlasterMortarCalculator)
        r.assertPrimary("25", "bags")
        assertEquals("50 kg cement + 150 CFT river sand", r.caption)
        assertEquals("₹9,750", r.value("Cement (@ ₹390/bag)"))
        assertEquals("₹10,200", r.value("River sand (@ ₹68/CFT)"))
        assertEquals("₹19,950", r.value("Total material estimate"))
    }

    /** 1:4 mix on 1,000 sq ft, 20 mm: dry = 1,000 × 0.065617 × 1.625 = 106.63 → cement 21.33 cu ft → 18 bags, sand 86 CFT. */
    @Test fun plasterMortarOtherMix() {
        val r = run(PlasterMortarCalculator, "area" to "1000", "thickness" to "20", "mix" to "1:4")
        r.assertPrimary("18", "bags")
        assertEquals("106.63 cu ft", r.value("Dry mortar volume"))
        assertEquals("50 kg cement + 86 CFT river sand", r.caption)
    }

    /** 42 × 29.5 = 1,239; POP ⌈1,239 ÷ 22⌉ = 57; 6 mm 1:3 → 9 bags; cost 57 × 230 + 9 × 390 = ₹16,620. */
    @Test fun ceilingPop() {
        val r = run(CeilingPopCalculator)
        r.assertPrimary("1,239", "sq ft")
        assertEquals("57 bags", r.value("POP bags"))
        assertEquals("9 bags", r.value("Cement (6 mm, 1:3)"))
        assertEquals("30 CFT", r.value("Sand"))
        assertEquals("₹16,620", r.value("Estimated material cost"))
    }

    /** 114 × 10 × 9/12 = 855 CFT → 24.21 m³ × 500 × 1.05 → 12,711 bricks; mortar 284.29 dry → 34 bags, 244 CFT. */
    @Test fun brickwork() {
        val r = run(BrickworkCalculator)
        r.assertPrimary("12,711", "bricks")
        assertEquals("855 CFT masonry • 5% wastage included", r.caption)
        assertEquals("34 bags", r.value("Cement (1:6 mortar)"))
        assertEquals("244 CFT", r.value("Coarse sand"))
        assertEquals("₹1,08,044", r.value("Brick cost"))
    }

    @Test fun brickworkHalfBrickWallWithOpenings() {
        // (100 × 10 − 100) × 4.5/12 = 337.5 CFT → 9.5569 m³ × 500 × 1.05 = 5,017.4 → 5,018
        val r = run(BrickworkCalculator, "length" to "100", "thickness" to "4.5", "openings" to "100", "mix" to "1:4")
        r.assertPrimary("5,018", "bricks")
    }

    @Test fun brickMortarResult() {
        val r = run(BrickMortarCalculator)
        r.assertPrimary("34", "bags")
        assertEquals("244 CFT sand • 12,711 standard bricks", r.caption)
        assertEquals("641 CFT", r.value("Brick volume (75%)"))
        assertEquals("214 CFT", r.value("Wet mortar (25%)"))
        assertEquals("284 CFT", r.value("Dry mortar (×1.33)"))
    }

    /** 640 sq ft = 59.458 m² ÷ 0.12 × 1.05 → 521 blocks; 8.92 m³ × 48 kg ÷ 40 → 11 bags. */
    @Test fun aacBlocks() {
        val r = run(AacBlockCalculator)
        r.assertPrimary("521", "blocks")
        assertEquals("8.92 m³ • 3 mm polymer adhesive", r.caption)
        assertEquals("11 bags", r.value("Adhesive bags (40 kg)"))
        assertEquals("₹32,302", r.value("Block cost"))
        assertEquals("₹4,620", r.value("Adhesive cost"))
        run(AacBlockCalculator, "wastage" to "0").assertPrimary("496", "blocks")
    }

    /** 144 × 3.5 = 504 sq ft; 189 + 11.81 pillars = 200.81 CFT → 2,986 bricks, 10 bags; coping 144 × 0.5 × 0.25 = 18 CFT. */
    @Test fun parapetWall() {
        val r = run(ParapetWallCalculator)
        r.assertPrimary("504", "sq ft")
        assertEquals("4.5-inch wall + 12 pillars", r.caption)
        assertEquals("2,986 pcs", r.value("Bricks required"))
        assertEquals("10 bags", r.value("Cement (1:5)"))
        assertEquals("18 CFT", r.value("Coping concrete"))
    }
}

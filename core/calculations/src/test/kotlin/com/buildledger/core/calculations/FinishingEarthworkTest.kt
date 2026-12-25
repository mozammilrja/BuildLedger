package com.buildledger.core.calculations

import com.buildledger.core.model.Money
import org.junit.Assert.assertEquals
import org.junit.Test
import java.math.BigDecimal

class FinishingEarthworkTest {
    @Test fun paintPackSplit() {
        assertEquals("3 × 20 L + 4 L + 1 L", paintPacks(BigDecimal(65)))
        assertEquals("3 × 20 L + 4 L", paintPacks(BigDecimal(64)))
        assertEquals("20 L + 10 L + 4 L", paintPacks(BigDecimal(34)))
        assertEquals("2 × 1 L", paintPacks(BigDecimal("1.2")))
    }

    /** Emulsion ⌈4,048 × 2 ÷ 125⌉ = 65 L; primer ⌈4,048 ÷ 120⌉ = 34 L; putty ⌈4,048 × 2 ÷ 40⌉ = 203 kg → 6 bags. */
    @Test fun paintPutty() {
        val r = run(PaintPuttyCalculator)
        r.assertPrimary("65", "L")
        assertEquals("203 kg (6 bags)", r.value("Wall putty (2 coats)"))
        assertEquals("34 L", r.value("Interior primer"))
        assertEquals("65 L", r.value("Emulsion (2 coats)"))
        run(PaintPuttyCalculator, "coats" to "3").assertPrimary("98", "L") // 97.15 → 98
    }

    /** ₹5,400 + ₹4,930 + ₹19,520 = ₹29,850 material; 4,048 × ₹4.50 = ₹18,216 labour. */
    @Test fun paintCost() {
        val r = run(PaintCostCalculator)
        r.assertPrimary("₹48,066", "Total est.")
        assertEquals("Material ₹29,850 + labour ₹18,216", r.caption)
        assertEquals("₹5,400", r.value("Wall putty"))
        assertEquals("₹19,520", r.value("Emulsion (3 × 20 L + 4 L)"))
        assertEquals(Money.rupees(48_066), r.cost)
    }

    /** 1,410 sq ft = 130.99 m² × 2 × 0.45 = 117.89 kg → 118; liquid 48 L, powder 71 kg; ₹24,610. */
    @Test fun waterproofing() {
        val r = run(WaterproofingCalculator)
        r.assertPrimary("118", "kg / L")
        assertEquals("48 L", r.value("Polymer liquid"))
        assertEquals("71 kg", r.value("Cementitious powder"))
        assertEquals("₹24,610", r.value("Est. material cost"))
        // Upturn adds perimeter × height: 1,410 + 100 × 1 = 1,510 sq ft
        assertEquals("2-component elastomeric coating on 1,510 sq ft", run(WaterproofingCalculator, "perimeter" to "100").caption)
    }

    /** 14 × 6 × 6 × 5.5 = 2,772 CFT = 27.72 brass = 78.49 m³; loose 3,465 CFT → 35 trips; ₹38,808. */
    @Test fun excavation() {
        val r = run(ExcavationCalculator)
        r.assertPrimary("2,772", "CFT")
        assertEquals("27.72 brass • 78.49 m³ in situ (~98.12 m³ loose)", r.caption)
        assertEquals("₹38,808", r.value("Excavation (@ ₹14/CFT)"))
        assertEquals("35 trips", r.value("Tractor trips"))
        assertEquals("2,247 CFT", r.value("Backfill reusable"))
        assertEquals("Footing volume (3,000 CFT) can't be more than the excavation (2,772 CFT)", errors(ExcavationCalculator, "structure" to "3000")["structure"])
    }

    /** 1,239 × 1.5 × 1.15 = 2,137.28 → 2,138 CFT × ₹42 = ₹89,796; soling 115.11 m² ÷ 0.0253 × 1.05 → 4,778. */
    @Test fun sandFilling() {
        val r = run(SandFillingCalculator)
        r.assertPrimary("2,138", "CFT")
        assertEquals("21.38 brass filling sand", r.caption)
        assertEquals("4,778 bricks", r.value("Flat brick soling"))
        assertEquals("₹89,796", r.value("Sand cost"))
        assertEquals(2, run(SandFillingCalculator, "soling" to "no").lines.size)
    }

    /** 115.11 m² × 5 + 43.89 m × 2.25 = 674.29 L solution → ⌈÷ 20⌉ = 34 L concentrate → ₹12,240. */
    @Test fun antiTermite() {
        val r = run(AntiTermiteCalculator)
        r.assertPrimary("34", "L")
        assertEquals("Concentrate for 674 L of 1 : 19 solution", r.caption)
        assertEquals("₹12,240", r.value("Est. chemical cost"))
        run(AntiTermiteCalculator, "perimeter" to "").assertPrimary("29", "L") // 575.53 ÷ 20 = 28.8
    }
}

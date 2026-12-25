package com.buildledger.core.calculations

import com.buildledger.core.model.Money
import org.junit.Assert.assertEquals
import org.junit.Test
import java.math.BigDecimal

class ConcreteSteelTest {
    /** Dry = Wet × 1.54 and cement bag = 1.226 cu ft, tested directly. */
    @Test fun concreteDryFactorAndBag() {
        val m = ConcreteMaterials.ofWet(BigDecimal("100"), ConcreteGrade.M20)
        assertDec("154", m.dryCft)
        assertClose("28", m.cementCft) // 154 × 1/5.5
        assertDec("23", m.cementBags) // 28 ÷ 1.226 = 22.84 → 23
        assertDec("42", m.sandCft)
        assertDec("84", m.aggregateCft)
    }

    /** 42 × 29.5 × 5/12 = 516.25 CFT → 795.03 dry → 118 bags (matches design), 217 sand, 434 aggregate. */
    @Test fun concreteSlab() {
        val r = run(ConcreteSlabCalculator)
        r.assertPrimary("516.25", "CFT")
        assertEquals("14.62 m³ wet • 22.51 m³ dry volume", r.caption)
        assertEquals("118 bags", r.value("Cement (50 kg, M20"))
        assertEquals("217 CFT", r.value("River sand"))
        assertEquals("434 CFT", r.value("20 mm aggregate"))
    }

    @Test fun concreteSlabM15() {
        // 100 × 10 × 6/12 = 500 → 770 dry; 1:2:4 → 110 cu ft cement → 89.72 → 90 bags; sand 220, aggregate 440.
        val r = run(ConcreteSlabCalculator, "length" to "100", "width" to "10", "thickness" to "6", "grade" to "M15")
        assertEquals("90 bags", r.value("Cement"))
        assertEquals("220 CFT", r.value("River sand"))
        assertEquals("440 CFT", r.value("20 mm aggregate"))
    }

    /** 795 CFT dry M20: 118 × 390 + 217 × 68 + 434 × 52 = ₹83,344; water 118 × 50 × 0.48 = 2,832 L. */
    @Test fun concreteMix() {
        val r = run(ConcreteMixCalculator)
        r.assertPrimary("₹83,344", "Est. material")
        assertEquals("₹46,020", r.value("118 cement bags @ ₹390"))
        assertEquals("₹14,756", r.value("217 CFT sand"))
        assertEquals("₹22,568", r.value("434 CFT aggregate"))
        assertEquals("2,832 L", r.value("Mixing water"))
        assertEquals(Money.rupees(83_344), r.cost)
    }

    /** 14 × 5 × 5 × 1.5 = 525 CFT, 14.87 m³; M25 1:1:2 → 165 bags, 203 sand, 405 aggregate. */
    @Test fun columnFooting() {
        val r = run(ColumnFootingCalculator)
        r.assertPrimary("525", "CFT")
        assertEquals("14 isolated footings (14.87 m³)", r.caption)
        assertEquals("165 bags", r.value("Cement"))
        assertEquals("203 CFT", r.value("River sand"))
        assertEquals("405 CFT", r.value("20 mm aggregate"))
    }

    /** 265 × 9 × 12 / 144 = 198.75 CFT = 5.63 m³ → 46 bags. */
    @Test fun beamLintel() {
        val r = run(BeamLintelCalculator)
        r.assertPrimary("198.75", "CFT")
        assertEquals("5.63 m³ • M20 grade", r.caption)
        assertEquals("46 bags", r.value("Cement"))
        assertEquals("84 CFT", r.value("River sand"))
        assertEquals("167 CFT", r.value("20 mm aggregate"))
    }

    /** Waist 18 × √149/12 × 3.5 × 0.5 = 32.04 + steps 15.31 + landing 6.125 = 53.48 CFT. */
    @Test fun staircaseConcrete() {
        val r = run(StaircaseConcreteCalculator)
        r.assertPrimary("53.48", "CFT")
        assertEquals("1.51 m³ • M20 concrete", r.caption)
        assertEquals("13 bags", r.value("Cement"))
        run(StaircaseConcreteCalculator, "landing" to "").assertPrimary("47.35", "CFT")
    }

    /** kg/m = D² / 162.2, tested directly. */
    @Test fun steelUnitWeightFormula() {
        assertClose("0.394575", SteelWeights.kgPerMetre(8))
        assertClose("0.887793", SteelWeights.kgPerMetre(12))
        assertClose("3.853268", SteelWeights.kgPerMetre(25))
    }

    @Test fun steelTableData() {
        val expected = mapOf(6 to "0.222", 8 to "0.395", 10 to "0.617", 12 to "0.888", 16 to "1.578", 20 to "2.466", 25 to "3.853", 32 to "6.313")
        val rows = SteelWeights.table()
        assertEquals(expected.keys.toList(), rows.map { it.diameterMm })
        rows.forEach { assertEquals(expected[it.diameterMm], Fmt.fixed(it.kgPerMetre, 3)) }
        assertEquals("7.40", Fmt.fixed(rows.first { it.diameterMm == 10 }.kgPer12mRod, 2))
        assertEquals("46.24", Fmt.fixed(rows.first { it.diameterMm == 25 }.kgPer12mRod, 2))
    }

    /** 38.5 ft × 64 = 751.03 m × 0.8878 = 666.76 kg; 63 rods; ₹45,339. */
    @Test fun steelBbs() {
        val r = run(SteelBbsCalculator)
        r.assertPrimary("666.8", "kg")
        assertEquals("0.667 MT • 751 m total length", r.caption)
        assertEquals("0.888 kg/m", r.value("Unit weight (12 mm)"))
        assertEquals("63 rods", r.value("12 m rods needed"))
        assertEquals("₹45,339", r.value("Material cost"))
    }

    /** L = 2(178.6 + 254.8) + 160 − 48 = 978.8 mm; rings ⌊265 × 12 ÷ 6⌋ + 1 = 531; 519.74 m × 0.3946 = 205.08 kg. */
    @Test fun stirrups() {
        val r = run(StirrupsCalculator)
        r.assertPrimary("531", "rings")
        assertEquals("0.979 m", r.value("Cut length per ring"))
        assertEquals("205.08 kg", r.value("Total weight"))
        assertEquals("₹14,355", r.value("Est. cost"))
        assertEquals("Cover is too large for a 2 inch wide beam", errors(StirrupsCalculator, "width" to "2", "cover" to "30")["cover"])
    }

    /** Main: 85 × 32.45 ft; distribution: 60 × 46.2 ft. */
    @Test fun slabMesh() {
        val r = run(SlabMeshCalculator)
        r.assertPrimary("851.7", "kg")
        assertEquals("518.3 kg", r.value("10 mm main bars (85 nos)"))
        assertEquals("333.4 kg", r.value("8 mm distribution (60 nos)"))
        assertEquals("9 kg", r.value("Binding wire"))
    }

    @Test fun steelWeightTableCalculator() {
        val r = run(SteelWeightTableCalculator)
        r.assertPrimary("0.888", "kg/m")
        assertEquals("12 mm TMT • 1 × 12 m = 10.65 kg", r.caption)
        assertEquals(8, r.lines.size)
        assertEquals("1.578 kg/m • 18.94 kg per 12 m", r.value("16 mm"))
        assertDec("106.535142", run(SteelWeightTableCalculator, "bars" to "10").quantity!!.setScale(6, java.math.RoundingMode.HALF_UP))
    }
}

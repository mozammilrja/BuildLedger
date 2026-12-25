package com.buildledger.core.calculations

import com.buildledger.core.model.Money
import org.junit.Assert.assertEquals
import org.junit.Test
import java.math.BigDecimal

class TilesTest {
    /** Boxes = ⌈(Area × (1 + W%)) / BoxCoverage⌉, tested directly. */
    @Test fun tileBoxFormula() {
        assertDec("25", tileBoxes(BigDecimal(352), BigDecimal(10), BigDecimal(16))) // 387.2 / 16 = 24.2
        assertDec("22", tileBoxes(BigDecimal(352), BigDecimal.ZERO, BigDecimal(16))) // exactly 22, no extra box
        assertDec("83", tileBoxes(BigDecimal(1204), BigDecimal(10), BigDecimal(16)))
    }

    /** Matches design 157: 352 sq ft, 387.2 sq ft, 25 boxes, 97 tiles, ₹23,200. */
    @Test fun floorTile() {
        val r = run(FloorTileCalculator)
        r.assertPrimary("25", "boxes")
        assertEquals("97 tiles (4 pcs / 16 sq ft per box)", r.caption)
        assertEquals("352 sq ft", r.value("Net floor area"))
        assertEquals("387.2 sq ft", r.value("With 10% wastage"))
        assertEquals("₹23,200", r.value("Tile cost (@ ₹58/sq ft)"))
    }

    /** Matches design 158: 24 × 7 − 21 = 147 sq ft, 18 boxes, 108 tiles. Cost 18 × 9 × ₹48 = ₹7,776. */
    @Test fun wallTile() {
        val r = run(WallTileCalculator)
        r.assertPrimary("18", "boxes")
        assertEquals("108 tiles (300 × 450 mm (wall) • 6 pcs/box)", r.caption)
        assertEquals("147 sq ft", r.value("Net wall area"))
        assertEquals("161.7 sq ft", r.value("With 10% wastage"))
        assertEquals("₹7,776", r.value("Tile cost"))
        assertEquals("Deductions (200 sq ft) can't exceed the gross wall area (168 sq ft)", errors(WallTileCalculator, "door" to "200")["_"])
    }

    /** 72 RFT ÷ 2 ft = 36 strips; 6 strips per 2×2 tile; ⌈36 × 1.1 ÷ 6⌉ = 7 tiles; 24 sq ft. */
    @Test fun skirting() {
        val r = run(SkirtingTileCalculator)
        r.assertPrimary("36", "strips")
        assertEquals("24 sq ft • 6 strips per 600 × 600 mm (2×2 ft) tile", r.caption)
        assertEquals("7 tiles", r.value("Tiles needed"))
        assertEquals("Height can't be more than 12 inch", errors(SkirtingTileCalculator, "tile" to "T300X450", "height" to "12.5")["height"])
        run(SkirtingTileCalculator, "tile" to "T300X450", "height" to "12").assertPrimary("48", "strips") // 72 ÷ 1.5 ft
    }

    /** Matches design 160: diagonal 404.8 → 405 sq ft, 26 boxes, +2 vs straight; 24 / 25 / 26 boxes. */
    @Test fun tilePattern() {
        val r = run(TilePatternCalculator)
        r.assertPrimary("405", "sq ft")
        assertEquals("26 boxes (+2 boxes vs straight grid)", r.caption)
        assertEquals("24 boxes", r.value("Straight grid (8%)"))
        assertEquals("25 boxes", r.value("Brick staggered (10%)"))
        assertEquals("26 boxes", r.value("Diagonal 45° (15%)"))
        assertEquals("27 boxes", r.value("Herringbone (20%)"))
    }

    /** Matches design 161: 75.25 exact, 83 boxes, 1,328 sq ft ordered. */
    @Test fun tileBoxEstimator() {
        val r = run(TileBoxCalculator)
        r.assertPrimary("83", "boxes")
        assertEquals("1,328 sq ft ordered (incl. 10% wastage)", r.caption)
        assertEquals("75.25", r.value("Exact boxes needed"))
        assertEquals("0 tiles", r.value("Spare tiles left"))
        // 1,135 × 1.1 = 1,248.5 → 79 boxes = 316 tiles; ⌈1,248.5 ÷ 4⌉ = 313 needed → 3 spare
        assertEquals("3 tiles", run(TileBoxCalculator, "area" to "1135").value("Spare tiles left"))
    }

    /** Grout kg/m² = (L + W)/(L × W) × joint × depth × 1.6 = 0.10667 for 600 × 600, 2 mm, 10 mm. */
    @Test fun groutFormula() {
        assertClose("0.106667", TileSetting.groutKgPerSqm(TileSize.T600X600, BigDecimal(2), BigDecimal(10)))
        assertDec("35", TileSetting.adhesiveBags(BigDecimal(1204), BigDecimal(6)))
        assertDec("46", TileSetting.adhesiveBags(BigDecimal(1204), BigDecimal(8))) // coverage 26.25 → 45.87
    }

    /** Matches design 162: 35 bags ₹16,800; 12 kg grout ₹6,600. */
    @Test fun tileAdhesive() {
        val r = run(TileAdhesiveCalculator)
        r.assertPrimary("35", "bags")
        assertEquals("20 kg polymer adhesive + 12 kg grout", r.caption)
        assertEquals("₹16,800", r.value("Adhesive"))
        assertEquals("₹6,600", r.value("Epoxy grout (12 kg)"))
        assertEquals("7 packs", r.value("2 mm tile spacers"))
        assertEquals(Money.rupees(23_400), r.cost)
    }

    /** 14.5 × 2.25 = 32.6 sq ft × 1.1 = 35.89 → 36 billed; ₹13,680 + ₹2,683. */
    @Test fun granite() {
        val r = run(GraniteMarbleCalculator)
        r.assertPrimary("36", "sq ft")
        assertEquals("32.6 sq ft", r.value("Counter slab"))
        assertEquals("14.5 RFT", r.value("Edge moulding"))
        assertEquals("₹16,363", r.value("Granite + polish est."))
        run(GraniteMarbleCalculator, "backsplash" to "24").assertPrimary("68", "sq ft") // (32.625 + 29) × 1.1 = 67.79
    }

    /** Matches design 164: 168 sq ft, 8 boxes, 190 sq ft underlay, ₹21,275. */
    @Test fun laminate() {
        val r = run(LaminateFloorCalculator)
        r.assertPrimary("8", "boxes")
        assertEquals("190 sq ft", r.value("Foam underlay roll"))
        assertEquals("₹21,275", r.value("Est. cost"))
    }

    /** 280 × 3.25 × 1.05 = 955.5 → 956 blocks; sand ⌈46.67⌉ = 47 CFT. */
    @Test fun pavers() {
        val r = run(PaverBlockCalculator)
        r.assertPrimary("956", "blocks")
        assertEquals("₹17,208", r.value("Paver blocks"))
        assertEquals("₹3,196", r.value("Bedding sand (47 CFT)"))
        assertEquals("₹4,200", r.value("Laying labour"))
        assertEquals("₹24,604", r.value("Total"))
        run(PaverBlockCalculator, "wastage" to "0").assertPrimary("910", "blocks")
        // Thickness is informational: same count, shown on the result for the order.
        val thick = run(PaverBlockCalculator, "thickness" to "100")
        thick.assertPrimary("956", "blocks")
        assertEquals("100 mm", thick.value("Block thickness (for the order)"))
    }

    /** Matches design 166: 63 + 36.75 + 12.25 = 112 sq ft, 63 RFT bullnose; skirting ⌈2 × 18 × √149 / 12⌉ = 37. */
    @Test fun staircaseGranite() {
        val r = run(StaircaseGraniteCalculator)
        r.assertPrimary("112", "sq ft")
        assertEquals("63 sq ft treads + 37 sq ft risers", r.caption)
        assertEquals("63 RFT", r.value("Bullnose polishing"))
        assertEquals("37 RFT", r.value("Skirting"))
        assertEquals("₹38,620", r.value("Est. material & polish"))
    }

    /** 83 × 16 × ₹48 + ₹23,400 + 1,204 × ₹28 = ₹1,20,856. */
    @Test fun tileCost() {
        val r = run(TileCostCalculator)
        r.assertPrimary("₹1,20,856", "Total tiling budget")
        assertEquals("₹63,744", r.value("Tiles (83 boxes)"))
        assertEquals("₹23,400", r.value("Adhesive & epoxy grout"))
        assertEquals("₹33,712", r.value("Tile laying labour (@ ₹28/sq ft)"))
    }
}

package com.buildledger.feature.tiles

import com.buildledger.core.model.Money
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/*
 * Pure tile-planning maths for the schedule (167/172) and stock views. Estimates only: actual costs come from recorded
 * material purchases (tile material) and the tiling work account, never from these numbers.
 */
object TileMath {
    private val MM_PER_FT = BigDecimal("304.8")
    private val MC = MathContext.DECIMAL64

    /** Area of one tile in sq ft from its size in mm (600 × 600 mm = 3.875 sq ft). */
    fun tileSqFt(lengthMm: Int, widthMm: Int): BigDecimal =
        BigDecimal(lengthMm).divide(MM_PER_FT, MC) * BigDecimal(widthMm).divide(MM_PER_FT, MC)

    /** Coverage of one box in sq ft. */
    fun boxSqFt(lengthMm: Int, widthMm: Int, piecesPerBox: Int): BigDecimal = tileSqFt(lengthMm, widthMm) * BigDecimal(piecesPerBox)

    /** Boxes = Ceil((Area × (1 + Wastage%)) / BoxCoverageSqFt) — handover formula. */
    fun boxes(areaSqFt: BigDecimal, wastagePercent: BigDecimal, boxCoverageSqFt: BigDecimal): Int {
        require(boxCoverageSqFt.signum() > 0) { "Box coverage must be positive" }
        val withWastage = areaSqFt * (BigDecimal.ONE + wastagePercent.divide(BigDecimal(100), MC))
        return withWastage.divide(boxCoverageSqFt, MC).setScale(0, RoundingMode.CEILING).toInt()
    }

    /** Estimated tile cost = boxes × rate per box. */
    fun tileCost(boxes: Int, ratePerBox: Money): Money = ratePerBox * boxes.toLong()

    /** Estimated laying labour = area × labour rate per sq ft. */
    fun labourCost(areaSqFt: BigDecimal, ratePerSqFt: Money): Money = ratePerSqFt.times(areaSqFt)

    /** Boxes still needed for the schedule after deliveries net of breakage; never negative. */
    fun shortfall(requiredBoxes: Int, receivedBoxes: Int, brokenBoxes: Int): Int = (requiredBoxes - (receivedBoxes - brokenBoxes)).coerceAtLeast(0)
}

/** Name of the inventory material that carries a catalogue tile's purchases and stock ("Tiles — Kajaria 600×600"). */
fun tileMaterialName(name: String, lengthMm: Int, widthMm: Int): String = "Tiles — $name ${lengthMm}×$widthMm".trim()

package com.buildledger.core.calculations

import java.math.BigDecimal

/**
 * Exact unit conversions. Every factor is an exact BigDecimal derived from 1 ft = 0.3048 m (international foot).
 *
 * Indian land units: 1 gaj = 1 sq yd = 9 sq ft; 1 guntha = 1,089 sq ft (33 ft × 33 ft); 1 cent = 435.6 sq ft
 * (1/100 acre). Bigha is deliberately omitted: it ranges from roughly 14,400 to 27,000 sq ft depending on the state
 * (and even the district), so a single factor would be wrong for most users.
 * Volume: 1 brass = 100 cu ft (Maharashtra/Gujarat trade unit for sand, aggregate and earth).
 */
object Units {
    enum class Length(val label: String, val symbol: String, val metres: BigDecimal) {
        FOOT("Feet", "ft", BigDecimal("0.3048")),
        INCH("Inches", "in", BigDecimal("0.0254")),
        YARD("Yards", "yd", BigDecimal("0.9144")),
        METRE("Metres", "m", BigDecimal.ONE),
        CENTIMETRE("Centimetres", "cm", BigDecimal("0.01")),
        MILLIMETRE("Millimetres", "mm", BigDecimal("0.001")),
    }

    enum class Area(val label: String, val symbol: String, val squareMetres: BigDecimal) {
        SQ_FT("Square feet", "sq ft", BigDecimal("0.09290304")),
        SQ_M("Square metres", "m²", BigDecimal.ONE),
        SQ_YD("Square yards (gaj)", "gaj", BigDecimal("0.83612736")),
        GUNTHA("Guntha", "guntha", BigDecimal("101.17141056")),
        CENT("Cent", "cent", BigDecimal("40.468564224")),
        ACRE("Acre", "acre", BigDecimal("4046.8564224")),
        HECTARE("Hectare", "ha", BigDecimal("10000")),
    }

    enum class Volume(val label: String, val symbol: String, val cubicMetres: BigDecimal) {
        CU_FT("Cubic feet", "CFT", BigDecimal("0.028316846592")),
        CU_M("Cubic metres", "m³", BigDecimal.ONE),
        LITRE("Litres", "L", BigDecimal("0.001")),
        BRASS("Brass (100 CFT)", "brass", BigDecimal("2.8316846592")),
        CU_YD("Cubic yards", "cu yd", BigDecimal("0.764554857984")),
        US_GALLON("US gallons", "US gal", BigDecimal("0.003785411784")),
    }

    fun convert(value: BigDecimal, from: Length, to: Length): BigDecimal = value * from.metres over to.metres
    fun convert(value: BigDecimal, from: Area, to: Area): BigDecimal = value * from.squareMetres over to.squareMetres
    fun convert(value: BigDecimal, from: Volume, to: Volume): BigDecimal = value * from.cubicMetres over to.cubicMetres

    /** Common shortcuts used by the calculators. */
    val FT_TO_M: BigDecimal = Length.FOOT.metres
    val SQFT_TO_SQM: BigDecimal = Area.SQ_FT.squareMetres
    val CUFT_TO_CUM: BigDecimal = Volume.CU_FT.cubicMetres
    /** 1 cu ft = 28.316846592 L (exact). */
    val CUFT_TO_LITRE: BigDecimal = BigDecimal("28.316846592")
    val BRASS_CUFT: BigDecimal = BigDecimal(100)
    val MM_PER_FT: BigDecimal = BigDecimal("304.8")
    val MM_PER_INCH: BigDecimal = BigDecimal("25.4")

    fun feetToMetres(ft: BigDecimal): BigDecimal = ft * FT_TO_M
    fun sqftToSqm(sqft: BigDecimal): BigDecimal = sqft * SQFT_TO_SQM
    fun cuftToCum(cuft: BigDecimal): BigDecimal = cuft * CUFT_TO_CUM
    fun cuftToLitres(cuft: BigDecimal): BigDecimal = cuft * CUFT_TO_LITRE
    fun mmToFeet(mm: BigDecimal): BigDecimal = mm over MM_PER_FT
}

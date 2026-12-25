package com.buildledger.core.calculations

import com.buildledger.core.calculations.Units.Area
import com.buildledger.core.calculations.Units.Length
import com.buildledger.core.calculations.Units.Volume
import org.junit.Test
import java.math.BigDecimal

class UnitsTest {
    private val v = BigDecimal("123.456")

    @Test fun exactLengthFactors() {
        assertDec("0.3048", Units.convert(BigDecimal.ONE, Length.FOOT, Length.METRE))
        assertDec("12", Units.convert(BigDecimal.ONE, Length.FOOT, Length.INCH))
        assertDec("3", Units.convert(BigDecimal.ONE, Length.YARD, Length.FOOT))
        assertDec("304.8", Units.convert(BigDecimal.ONE, Length.FOOT, Length.MILLIMETRE))
        assertDec("2.54", Units.convert(BigDecimal.ONE, Length.INCH, Length.CENTIMETRE))
    }

    @Test fun exactAreaFactors() {
        assertDec("0.09290304", Units.convert(BigDecimal.ONE, Area.SQ_FT, Area.SQ_M))
        assertDec("9", Units.convert(BigDecimal.ONE, Area.SQ_YD, Area.SQ_FT))
        assertDec("43560", Units.convert(BigDecimal.ONE, Area.ACRE, Area.SQ_FT))
        assertDec("1089", Units.convert(BigDecimal.ONE, Area.GUNTHA, Area.SQ_FT))
        assertDec("435.6", Units.convert(BigDecimal.ONE, Area.CENT, Area.SQ_FT))
        assertDec("40", Units.convert(BigDecimal.ONE, Area.ACRE, Area.GUNTHA))
        assertDec("10000", Units.convert(BigDecimal.ONE, Area.HECTARE, Area.SQ_M))
    }

    @Test fun exactVolumeFactors() {
        assertDec("0.028316846592", Units.convert(BigDecimal.ONE, Volume.CU_FT, Volume.CU_M))
        assertDec("28.316846592", Units.convert(BigDecimal.ONE, Volume.CU_FT, Volume.LITRE))
        assertDec("100", Units.convert(BigDecimal.ONE, Volume.BRASS, Volume.CU_FT))
        assertDec("27", Units.convert(BigDecimal.ONE, Volume.CU_YD, Volume.CU_FT))
        assertDec("28.316846592", Units.cuftToLitres(BigDecimal.ONE))
    }

    @Test fun lengthRoundTrips() {
        for (a in Length.entries) for (b in Length.entries) assertClose("123.456", Units.convert(Units.convert(v, a, b), b, a), 10)
    }

    @Test fun areaRoundTrips() {
        for (a in Area.entries) for (b in Area.entries) assertClose("123.456", Units.convert(Units.convert(v, a, b), b, a), 10)
    }

    @Test fun volumeRoundTrips() {
        for (a in Volume.entries) for (b in Volume.entries) assertClose("123.456", Units.convert(Units.convert(v, a, b), b, a), 10)
    }
}

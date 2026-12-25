package com.buildledger.core.finance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal

class RoomGeometryTest {
    private fun d(s: String) = BigDecimal(s)
    private fun eq(expected: String, actual: BigDecimal?) = assertEquals(0, d(expected).compareTo(actual!!))

    @Test fun livingHall_16x22x10() {
        val g = RoomGeometry.derive(d("16"), d("22"), d("10"))
        eq("352", g.floorArea)
        eq("76", g.perimeter)
        eq("760", g.wallArea)
        eq("3520", g.volume)
    }

    @Test fun fractionalDimensions_stayExact() {
        val g = RoomGeometry.derive(d("26.5"), d("53"), d("10.5"))
        eq("1404.5", g.floorArea)
        eq("159", g.perimeter)
        eq("1669.5", g.wallArea)
    }

    @Test fun missingHeight_givesAreaButNoWalls() {
        val g = RoomGeometry.derive(d("10"), d("12"), null)
        eq("120", g.floorArea)
        eq("44", g.perimeter)
        assertNull(g.wallArea)
        assertNull(g.volume)
    }

    @Test fun missingWidth_givesNothing() {
        val g = RoomGeometry.derive(d("10"), null, d("10"))
        assertNull(g.floorArea); assertNull(g.perimeter); assertNull(g.wallArea)
    }

    @Test fun parseFeet_acceptsSiteFormats() {
        eq("12.5", RoomGeometry.parseFeet("12 ft 6 in"))
        eq("12.5", RoomGeometry.parseFeet("12ft 6in"))
        eq("12.5", RoomGeometry.parseFeet("12'6\""))
        eq("12.5", RoomGeometry.parseFeet("12' 6"))
        eq("10", RoomGeometry.parseFeet("10 ft 0 in"))
        eq("10", RoomGeometry.parseFeet("10 ft"))
        eq("0.5", RoomGeometry.parseFeet("6 in"))
        eq("26.5", RoomGeometry.parseFeet("26.5"))
        eq("1200", RoomGeometry.parseFeet("1,200"))
        eq("10.0833", RoomGeometry.parseFeet("10 ft 1 in"))
    }

    @Test fun parseFeet_rejectsInvalid() {
        assertNull(RoomGeometry.parseFeet(""))
        assertNull(RoomGeometry.parseFeet("abc"))
        assertNull(RoomGeometry.parseFeet("0"))
        assertNull(RoomGeometry.parseFeet("-5"))
        assertNull(RoomGeometry.parseFeet("10 ft 12 in"))
    }
}

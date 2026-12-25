package com.buildledger.core.calculations

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class CalcValuesTest {
    @Test fun metreLengthsConvertToFeet_andMetaKeysAreDropped() {
        val calc = CalculatorRegistry.byKey("brickwork")!!
        val out = CalcValues.engineValues(calc, mapOf("_lengthUnit" to "m", "_roomName" to "Hall", "length" to "3.048", "height" to "", "mix" to "1:6"))
        assertEquals("10", out["length"])
        assertEquals("", out["height"])
        assertEquals("1:6", out["mix"])
        assertFalse(out.keys.any { it.startsWith("_") })
    }

    @Test fun feetValuesPassThroughUnchanged() {
        val calc = CalculatorRegistry.byKey("brickwork")!!
        assertEquals(mapOf("length" to "10'6\""), CalcValues.engineValues(calc, mapOf("length" to "10'6\"")))
    }
}

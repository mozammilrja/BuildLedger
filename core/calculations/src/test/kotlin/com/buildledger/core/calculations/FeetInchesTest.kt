package com.buildledger.core.calculations

import org.junit.Assert.assertNull
import org.junit.Test

class FeetInchesTest {
    private fun ok(text: String, feet: String) = assertDec(feet, FeetInches.parse(text))

    @Test fun decimalFeet() { ok("10.5", "10.5"); ok("10", "10"); ok(" 42.0 ", "42"); ok(".5", "0.5"); ok("1,200", "1200") }
    @Test fun feetAndInchesWithQuotes() { ok("10'6\"", "10.5"); ok("22'0\"", "22"); ok("14'2\"", "14.1667") }
    @Test fun feetAndInchesWithSpace() { ok("10' 6", "10.5"); ok("10' 6\"", "10.5") }
    @Test fun feetAndInchesWithoutInchMark() { ok("10'6", "10.5"); ok("10'", "10") }
    @Test fun dashedFeetInches() { ok("10-6", "10.5"); ok("7-3", "7.25") }
    @Test fun inchesOnly() { ok("6\"", "0.5"); ok("18\"", "1.5"); ok("4''", "0.3333") }
    @Test fun fractionalInches() { ok("10'6.5\"", "10.5417") }
    @Test fun curlyQuotes() { ok("10’6”", "10.5"); ok("5′4″", "5.3333") }
    @Test fun scaleIsAtMostFour() { ok("1'1\"", "1.0833") }

    @Test fun rejectsNegativesAndGarbage() {
        listOf("-10", "-10'6\"", "abc", "", "  ", "10'14\"", "10-12", "10.5.5", "1e3", "10 ft 6", "'6", "10\"6").forEach {
            assertNull("'$it' should be rejected", FeetInches.parse(it))
        }
    }
}

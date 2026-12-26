package com.buildledger.core.calculations

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.math.BigInteger
import java.math.MathContext
import java.util.Random

/** The square root of the staircases, digit for digit what Java gives, which Android 12 doesn't have. */
class SquareRootTest {
    /** With the 16 digits of the calculators and the 34 of the owner's own formulas. */
    private fun same(x: BigDecimal) { assertEquals("√$x", x.sqrt(MC), BigMath.sqrt(x)); assertEquals("√$x", x.sqrt(MathContext.DECIMAL128), BigMath.sqrt(x, MathContext.DECIMAL128)) }

    @Test fun plainNumbers() {
        for (i in 0..5_000) same(BigDecimal(i)); for (s in listOf("0.00", "0.25", "2", "2.0", "2.25", "100", "1E+4", "1E+5", "1E-7", "0.0001", "0.5", "12.5", "1234567.89", "9999999999999999", "99999999999999999999", "1.000000000000001", "0.9999999999999999999")) same(BigDecimal(s))
        assertEquals("5", BigMath.sqrt(BigDecimal(25)).toPlainString()); assertEquals("1.5", BigMath.sqrt(BigDecimal("2.25")).toPlainString()); assertEquals("13", BigMath.hypot(BigDecimal(5), BigDecimal(12)).toPlainString())
        assertThrows(IllegalArgumentException::class.java) { BigMath.sqrt(BigDecimal(-1)) }
    }

    @Test fun anyNumber() { val r = Random(20261226); repeat(60_000) { same(BigDecimal(BigInteger(1 + r.nextInt(130), r), r.nextInt(45) - 12)) } }

    /** The nearest number of 16 digits, by definition: the root lies within half a last digit of it. Java itself misses that by one digit in rare cases (√33.68650859476087910615660886027024999999999999999999999999999). */
    private fun nearest(x: BigDecimal) { val r = BigMath.sqrt(x); val half = r.round(MC).let { BigDecimal(BigInteger.valueOf(5), it.scale() + (MC.precision - it.precision()) + 1) }
        assertTrue("√$x is not $r", (r - half).pow(2) <= x && x <= (r + half).pow(2) && r.precision() <= MC.precision) }

    /** Squares, and squares of numbers with one digit too many that ends in 5: there a wrong last digit would show. */
    @Test fun whereRoundingIsClose() { val r = Random(7); repeat(20_000) { val root = BigDecimal(BigInteger(1 + r.nextInt(53), r), r.nextInt(12)); same(root * root)
        val half = BigDecimal(BigInteger(56, r).multiply(BigInteger.TEN).add(BigInteger.valueOf(5)), r.nextInt(20)); same(half * half); nearest(half * half + BigDecimal(BigInteger.ONE, 60)); nearest((half * half - BigDecimal(BigInteger.ONE, 60)).abs()) } }
}

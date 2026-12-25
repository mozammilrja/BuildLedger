package com.buildledger.core.calculations

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class FormulaTest {
    private fun c(f: String, vararg v: Pair<String, String>) = Formula.parse(f).calculate(v.associate { it.first to BigDecimal(it.second) }).toPlainString()
    private fun fails(f: String, vararg v: Pair<String, String>) = assertThrows(f, Formula.Problem::class.java) { c(f, *v) }.message!!
    @Test fun usualRulesOfArithmetic() {
        assertEquals("14", c("2+3*4")); assertEquals("20", c("(2 + 3) × 4")); assertEquals("-9", c("-3^2")); assertEquals("0.3", c("0.1+0.2")); assertEquals("512", c("2^3^2")); assertEquals("2.5", c("10 ÷ 4")); assertEquals("1", c("8-4-3")); assertEquals("-2", c("4*-0.5")); assertEquals("0", c("1-1.00"))
        assertEquals("7", c("ceil(6.01)")); assertEquals("6.33", c("round(19/3, 2)")); assertEquals("5", c("sqrt(3^2+4^2)")); assertEquals("9", c("max(1, 9, 3)")); assertEquals("0.25", c("2^-2"))
    }
    @Test fun names_areAskedForInOrder() { val f = Formula.parse("ceil(length * width / 100) * rate + rate"); assertEquals(listOf("length", "width", "rate"), f.variables); assertEquals("1200", c("ceil(length*width/100)*rate", "length" to "20", "width" to "14.5", "rate" to "400")); assertTrue("min" in Formula.parse("min * 2").variables) }
    @Test fun mistakes_areExplained_andNeverCrash() {
        assertTrue(fails("").contains("Enter")); assertTrue(fails("2+").contains("missing")); assertTrue(fails("(2").contains("bracket")); assertTrue(fails("2 3").contains("wrong")); assertTrue(fails("1/0").contains("zero")); assertTrue(fails("a+1").contains("Enter a")); fails("1.2.3"); fails("sqrt(-1)"); fails("2^0.5"); fails("9^99"); fails("min(1)"); fails("2 $ 3"); fails("(".repeat(200)); fails("-".repeat(200) + "1"); fails("1".repeat(301))
        val r = kotlin.random.Random(1); repeat(5_000) { val t = (1..r.nextInt(1, 14)).map { "0123456789.+-*/^() ,abmin".random(r) }.joinToString(""); try { Formula.parse(t).calculate(mapOf("a" to BigDecimal.ONE, "b" to BigDecimal.TEN)) } catch (_: Formula.Problem) { } }
    }
}

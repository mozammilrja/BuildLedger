package com.buildledger.core.calculations

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import java.math.BigDecimal

/** Runs [calc] with its defaults overridden by [values]; fails the test if the outcome is invalid. */
internal fun run(calc: Calculator, vararg values: Pair<String, String>): CalcResult =
    when (val o = calc.calculate(values.toMap())) {
        is CalcOutcome.Success -> o.result
        is CalcOutcome.Invalid -> throw AssertionError("Expected success for ${calc.key}, got ${o.errors}")
    }

internal fun errors(calc: Calculator, vararg values: Pair<String, String>): Map<String, String> =
    when (val o = calc.calculate(values.toMap())) {
        is CalcOutcome.Invalid -> o.errors
        is CalcOutcome.Success -> throw AssertionError("Expected validation errors for ${calc.key}, got ${o.result.primaryValue}")
    }

/** Value of the first result line whose label starts with [labelPrefix]. */
internal fun CalcResult.value(labelPrefix: String): String =
    lines.firstOrNull { it.label.startsWith(labelPrefix) }?.value
        ?: throw AssertionError("No line starting with '$labelPrefix' in ${lines.map { it.label }}")

internal fun CalcResult.assertPrimary(value: String, unit: String) {
    assertEquals("primary value", value, primaryValue)
    assertEquals("primary unit", unit, primaryUnit)
}

internal fun assertDec(expected: String, actual: BigDecimal?) {
    assertTrue("expected $expected but was $actual", actual != null && BigDecimal(expected).compareTo(actual) == 0)
}

/** Asserts two decimals agree to [places] decimal places. */
internal fun assertClose(expected: String, actual: BigDecimal, places: Int = 6) {
    val e = BigDecimal(expected).setScale(places, java.math.RoundingMode.HALF_UP)
    val a = actual.setScale(places, java.math.RoundingMode.HALF_UP)
    assertEquals(e, a)
}

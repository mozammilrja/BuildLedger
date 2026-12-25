package com.buildledger.core.finance

import java.math.BigDecimal

/** Quantity of measurement sections: product of the given dimensions × count; deductions subtract. */
object MeasurementMath {
    data class Section(val length: BigDecimal, val breadth: BigDecimal?, val height: BigDecimal?, val count: BigDecimal, val isDeduction: Boolean)

    fun quantity(s: Section): BigDecimal {
        var q = s.length
        s.breadth?.let { q *= it }
        s.height?.let { q *= it }
        q *= s.count
        return if (s.isDeduction) q.negate() else q
    }

    fun total(sections: List<Section>): BigDecimal = sections.fold(BigDecimal.ZERO) { a, s -> a + quantity(s) }
    fun gross(sections: List<Section>): BigDecimal = sections.filterNot { it.isDeduction }.fold(BigDecimal.ZERO) { a, s -> a + quantity(s) }
    fun deductions(sections: List<Section>): BigDecimal = sections.filter { it.isDeduction }.fold(BigDecimal.ZERO) { a, s -> a - quantity(s) }

    /** Discrepancy between the contractor's claim and the site measurement, as an absolute and a percentage. */
    data class Discrepancy(val difference: BigDecimal, val percent: BigDecimal, val withinTolerance: Boolean)
    fun discrepancy(claimed: BigDecimal, measured: BigDecimal, tolerancePercent: BigDecimal = BigDecimal("2")): Discrepancy {
        val diff = claimed - measured
        val pct = if (measured.signum() == 0) BigDecimal.ZERO else diff.multiply(BigDecimal(100)).divide(measured, 2, java.math.RoundingMode.HALF_UP)
        return Discrepancy(diff, pct, pct.abs() <= tolerancePercent)
    }
}

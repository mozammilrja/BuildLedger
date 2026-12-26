package com.buildledger.core.finance

import com.buildledger.core.model.IndianFormat
import org.junit.Assert.assertEquals
import org.junit.Test

/** "₹390 / bag", not "₹390 / bags"; abbreviations and units without a plural stay as they are. */
class PerUnitTest {
    @Test fun oneOfThem() = assertEquals(listOf("bag", "box", "piece", "tile", "litre", "Bag"), listOf("bags", "boxes", "pieces", "tiles", "litres", "Bags").map(IndianFormat::perUnit))
    @Test fun unchanged() { val same = listOf("kg", "sq ft", "cu ft", "nos", "pcs", "brass", "RFT", "bag", ""); assertEquals(same, same.map(IndianFormat::perUnit)) }
}

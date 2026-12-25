package com.buildledger.core.finance.plan

import com.buildledger.core.model.Money
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal

class EstimatesTest {
    private fun rs(n: Long) = Money.rupees(n)
    private fun d(s: String) = BigDecimal(s)
    private fun l(n: String, q: String, r: Long, u: String = "bag") = QuoteLine(n, d(q), u, rs(r))

    @Test fun offer_taxesWhatIsLeftAfterTheDiscount() {
        val q = Quote(1, "A", listOf(l("Cement", "50", 400), l("Sand", "2.5", 6_000, "brass")), discount = rs(1_000), transport = rs(500), taxBasisPoints = 1_800)
        assertEquals(rs(35_000), q.items); assertEquals(rs(34_500), q.taxable); assertEquals(rs(6_210), q.tax); assertEquals(rs(40_710), q.total); assertEquals(Money.ZERO, q.copy(discount = rs(99_999)).total)
    }
    @Test fun comparison_isFairOnlyBetweenCompleteOffers() {
        val a = Quote(1, "A", listOf(l("Cement", "50", 400), l("Sand", "2", 6_000))); val b = Quote(2, "B", listOf(l(" cement ", "50", 390, "Bag"), l("Sand", "2", 6_500))); val c = Quote(3, "C", listOf(l("Cement", "50", 100)))
        val x = Comparison.of(listOf(a, b, c)); assertEquals(2, x.rows.size); assertEquals(rs(100), x.rows[0].cheapest); assertEquals(rs(6_000), x.rows[1].cheapest); assertEquals(1, x.missing(c)); assertEquals("C is cheap because the sand is missing", "A", x.best!!.party)
        assertNull(Comparison.of(listOf(a)).best); assertNull(Comparison.of(listOf(a, c)).best)
    }
    @Test fun room_takesDoorsAndWindowsOff() {
        val r = RoomShape(d("12"), d("10"), d("10"), listOf(Opening(true, d("3"), d("7"), 1), Opening(false, d("4"), d("4"), 2))); assertEquals(0, d("120").compareTo(r.floor)); assertEquals(0, d("387").compareTo(r.walls)); assertEquals(0, d("41").compareTo(r.skirting))
        assertEquals(0, BigDecimal.ZERO.compareTo(r.copy(height = d("1")).walls)); val e = RoomEstimator.lines(r).associate { it.description to it.quantity }; assertEquals(d("132.0"), e["Floor tiles, 10 % extra for cutting"]); assertEquals("507 sq ft at 60 per litre, rounded up", d("9"), e["Wall and ceiling paint, two coats"]); assertEquals(d("3"), e["Putty, 20 kg bags"]); assertEquals(d("387.0"), e["Plastering walls"])
    }
    @Test fun quantities_andRuleOfThumb() {
        assertEquals(120, QuantityCheck(d("50"), d("60")).percent); assertNull(QuantityCheck(d("50"), null).percent); assertNull(QuantityCheck(d("0"), d("1")).percent)
        assertEquals(100, HouseEstimate.SHARES.sumOf { it.second }); val p = HouseEstimate.parts(d("1234.5"), Money(1_799_33)); assertEquals(Money(1_799_33).times(d("1234.5")), p.fold(Money.ZERO) { a, x -> a + x.second })
    }
}

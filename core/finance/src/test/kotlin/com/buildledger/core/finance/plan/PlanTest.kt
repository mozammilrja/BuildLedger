package com.buildledger.core.finance.plan

import com.buildledger.core.model.Money
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth
import kotlin.random.Random

class PlanTest {
    private fun rs(n: Long) = Money.rupees(n)
    private fun st(id: Long, percent: Int = 0, vararg on: Long, budget: Long = 0, skipped: Boolean = false, ps: Long? = null, pe: Long? = null, started: Long? = null, done: Long? = null) = StageInput(id, "S$id", percent, skipped, ps, pe, started, done, rs(budget), on.toSet())

    @Test fun theHousePlan_isCompleteAndHasNoCircle() {
        assertEquals(25, HOUSE_STAGES.size); assertEquals(25, HOUSE_STAGES.map { it.name }.toSet().size); assertEquals("Planning and design", HOUSE_STAGES.first().name); assertEquals("Handover", HOUSE_STAGES.last().name)
        HOUSE_STAGES.forEachIndexed { i, s -> s.after.forEach { a -> assertTrue("${s.name} after $a", HOUSE_STAGES.indexOfFirst { it.name == a } in 0 until i) } }
        val ids = HOUSE_STAGES.withIndex().associate { it.value.name to it.index + 1L }; val all = HOUSE_STAGES.mapIndexed { i, s -> StageInput(i + 1L, s.name, 0, dependsOn = s.after.map(ids::getValue).toSet()) }
        val d = StagePlanner.schedule(all, 20_000) { HOUSE_STAGES[(it.id - 1).toInt()].days }; assertEquals(20_000L, d.getValue(1).start); assertEquals("nothing after the handover", d.values.maxOf { it.end }, d.getValue(25).end)
        all.forEach { s -> s.dependsOn.forEach { assertTrue(d.getValue(s.id).start > d.getValue(it).end) } }
    }
    @Test fun circles_areFoundBeforeTheyAreMade() {
        val s = listOf(st(1), st(2, 0, 1), st(3, 0, 2)); assertTrue(StagePlanner.makesCircle(s, 1, 3)); assertTrue(StagePlanner.makesCircle(s, 1, 1)); assertFalse(StagePlanner.makesCircle(s, 3, 1))
    }
    @Test fun schedule_keepsWhatHappened_andMovesTheRest() {
        val s = listOf(st(1, 100, started = 90, done = 95), st(2, 50, 1, started = 96), st(3, 0, 2), st(4, 0, 3, skipped = true), st(5, 0, 4), st(6))
        val d = StagePlanner.schedule(s, 100) { 10 }
        assertEquals(StagePlanner.Dates(90, 95), d[1]); assertEquals("half of ten days left", StagePlanner.Dates(96, 104), d[2]); assertEquals(StagePlanner.Dates(105, 114), d[3]); assertEquals("a skipped stage takes no time", StagePlanner.Dates(115, 124), d[5]); assertEquals(100L, d.getValue(6).start)
        assertEquals(listOf(2L), StagePlanner.waitingFor(s, s[2]).map { it.id }); assertTrue(StagePlanner.waitingFor(s, s[1]).isEmpty()); assertEquals("waits for nothing: skipped", emptyList<StageInput>(), StagePlanner.waitingFor(s, s[4]))
        assertEquals(5, StagePlanner.lateDays(st(1, ps = 95), 100).toInt()); assertEquals(0, StagePlanner.lateDays(st(1, ps = 105), 100).toInt()); assertEquals(3, StagePlanner.lateDays(st(1, 100, pe = 90, done = 93), 100).toInt())
    }
    @Test fun progress_isWeightedByBudget_onlyWhenAllHaveOne() {
        assertEquals(50, StagePlanner.overall(listOf(st(1, 100), st(2, 0)))); assertEquals(90, StagePlanner.overall(listOf(st(1, 100, budget = 900), st(2, 0, budget = 100)))); assertEquals(100, StagePlanner.overall(listOf(st(1, 100), st(2, skipped = true)))); assertEquals(0, StagePlanner.overall(emptyList()))
    }
    @Test fun forecast_partsAlwaysAddUp_andNothingCountsTwice() {
        // Sharma: 2,81,835 recorded. Foundation done under budget, plaster running over, tiles not begun.
        val p = BudgetPlan(rs(450_000), 500, listOf(StageCost(st(1, 100, budget = 50_000), rs(42_000), rs(42_000)), StageCost(st(2, 60, budget = 200_000), rs(212_585), rs(200_000)), StageCost(st(3, budget = 90_000), Money.ZERO, Money.ZERO)), rs(281_835), rs(263_800))
        assertEquals(rs(27_250), p.unassigned); assertEquals(p.recorded, p.assigned + p.unassigned); assertEquals(rs(22_500), p.contingency); assertEquals(rs(110_000), p.notDivided)
        assertEquals("27,250 + 42,000 + 2,12,585 + 90,000", rs(371_835), p.forecast); assertEquals(Money.ZERO, p.overBudget)
        assertEquals(listOf("S1" to AlertLevel.NEAR, "S2" to AlertLevel.OVER, "Tiles" to AlertLevel.OVER), p.alerts(listOf(Triple("Tiles", rs(11), rs(10)), Triple("None", rs(5), Money.ZERO))).map { it.label to it.level }); assertEquals(rs(12_585), p.alerts().first { it.label == "S2" }.over)
        assertEquals(rs(21_835), p.copy(overall = rs(350_000)).overBudget); assertEquals(rs(4_335), p.copy(overall = rs(350_000)).overLimit)
    }

    @Test fun emi_matchesKnownFigures() {
        // Published examples: ₹10,00,000 at 9 % for 20 years; ₹25,00,000 at 8.5 % for 15 years.
        assertEquals(rs(8_998), Emi.instalment(rs(1_000_000), 900, 240)); assertEquals(rs(24_619), Emi.instalment(rs(2_500_000), 850, 180)); assertEquals(rs(1_000), Emi.instalment(rs(12_000), 0, 12))
        assertEquals(rs(7_500), Emi.monthlyInterest(rs(1_000_000), 900))
    }
    @Test fun schedule_endsAtExactlyZero_whateverTheFigures() = repeat(300) { seed ->
        val r = Random(seed); val p = Money(r.nextLong(1_000_00, 1_00_00_000_00)); val rate = r.nextInt(0, 2_400); val n = r.nextInt(1, 361); val emi = Emi.instalment(p, rate, n); val s = Emi.schedule(p, rate, emi, LocalDate.of(2026, 1, 31))
        assertTrue("$seed: ${s.size} of $n", s.size <= n); assertEquals(Money.ZERO, s.last().balance); assertEquals(p, s.fold(Money.ZERO) { a, x -> a + x.principal }); s.forEach { assertEquals(it.amount, it.interest + it.principal); assertTrue(it.principal.isPositive) }
        assertEquals("end of month stays valid", LocalDate.of(2026, 1, 31), LocalDate.ofEpochDay(s.first().day))
    }
    @Test fun aLoanThatIsNeverPaidBack_isRefused() { assertThrows(IllegalArgumentException::class.java) { Emi.schedule(rs(100_000), 1200, rs(1_000), LocalDate.of(2026, 1, 1)) } }

    @Test fun loanAccount_followsWhatReallyHappened() {
        var a = LoanAccount(rs(1_000_000), 900, 240, LocalDate.of(2026, 1, 5), Money.ZERO, rs(1_000_000), emptyList()); assertEquals(rs(8_998), a.emi)
        val (i, p) = a.split(a.emi, LoanPaymentKind.EMI); assertEquals(rs(7_500), i); assertEquals(rs(1_498), p); a = a.copy(payments = listOf(LoanPayment(1, LoanPaymentKind.EMI, a.emi, i, p)))
        assertEquals(rs(998_502), a.owed); assertEquals(LocalDate.of(2026, 2, 5).toEpochDay(), a.remaining()!!.first().day); assertEquals(2, a.remaining()!!.first().number); val before = a.remaining()!!.size
        val pre = a.split(rs(200_000), LoanPaymentKind.PREPAYMENT); a = a.copy(payments = a.payments + LoanPayment(2, LoanPaymentKind.PREPAYMENT, rs(200_000), pre.first, pre.second) + LoanPayment(3, LoanPaymentKind.CHARGE, rs(500), Money.ZERO, Money.ZERO))
        assertEquals(rs(798_502), a.owed); assertTrue("a prepayment shortens the loan", a.remaining()!!.size < before - 60); assertEquals(rs(500), a.charges); assertEquals("a charge pays nothing back", rs(201_498), a.principalPaid)
        assertEquals(rs(400_000), a.copy(received = rs(600_000)).notDrawn); assertNull(a.copy(agreedEmi = rs(100)).remaining()); assertEquals(emptyList<Emi.Row>(), a.copy(received = Money.ZERO, payments = emptyList()).remaining())
    }
    @Test fun cashFlow_putsOverdueIntoThisMonth_andRunsOutWhereItDoes() {
        val t = LocalDate.of(2026, 12, 25);
        fun d(y: Int, m: Int) = LocalDate.of(y, m, 10).toEpochDay()
        fun e(day: Long?, n: Long) = CashFlow.Expected(day, rs(n))
        val m = CashFlow.plan(t, rs(100), listOf(e(d(2027, 2), 50)), listOf(e(d(2026, 11), 30), e(null, 10), e(d(2027, 1), 80)), listOf(e(d(2027, 1), 5), e(d(2027, 2), 5)))
        assertEquals(listOf(YearMonth.of(2026, 12), YearMonth.of(2027, 1), YearMonth.of(2027, 2)), m.map { it.month }); assertEquals(listOf(60L, -25L, 20L).map(::rs), m.map { it.after }); assertEquals(rs(40), m[0].building); assertEquals(1, CashFlow.plan(t, rs(1), emptyList(), emptyList(), emptyList()).size)
    }
}

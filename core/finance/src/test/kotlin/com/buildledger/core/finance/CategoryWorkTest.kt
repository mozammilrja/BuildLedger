package com.buildledger.core.finance

import com.buildledger.core.model.Money
import com.buildledger.core.model.PaymentType
import com.buildledger.core.model.PricingMethod
import com.buildledger.core.model.WageBasis
import com.buildledger.core.model.WorkerRole
import com.buildledger.core.model.sumOfMoney
import org.junit.Assert.assertEquals
import org.junit.Test
import java.math.BigDecimal
import kotlin.random.Random

/** Tiles from buying to the final cost: labour, mistri, material, other costs, how far it is and what is still to come. */
class CategoryWorkTest {
    private fun r(v: Long) = Money.rupees(v)
    private fun day(role: WorkerRole, rate: Long, fraction: String = "1") = AttendanceLine(1, role, BigDecimal(fraction), WageBasis.DAILY, BigDecimal.ZERO, BigDecimal.ZERO, r(rate), Money.ZERO, Money.ZERO, false)
    private fun share(i: AccountInputs, percent: Int = 0, finished: Boolean = false, expected: String? = null, materials: Long = 0, expenses: Long = 0) = CategoryMath.work(i, FinancialEngine.summarize(i), percent, finished, expected?.let(::BigDecimal), r(materials), r(expenses))

    private val tiles = AccountInputs(1, "Tiles", PricingMethod.DAILY_WAGE, attendance = listOf(day(WorkerRole.LABOUR, 500), day(WorkerRole.HELPER, 400, "0.5"), day(WorkerRole.TILER, 900), day(WorkerRole.MISTRI, 800)), extras = listOf(ExtraLine("Skirting", r(1_000), true)),
        payments = listOf(PaymentLine(1, PaymentType.PAYMENT, r(1_500), 100)))

    @Test fun tilesByTheDay_everythingToTheFinalCost() {
        val s = share(tiles, percent = 40, materials = 9_000, expenses = 600)
        assertEquals("labourers and helpers", Crew(BigDecimal("1.5"), BigDecimal.ZERO, r(700)), s.labour); assertEquals("mistri and tile mistri", r(1_700), s.mistri.wages); assertEquals(r(1_000), s.changes); assertEquals(Money.ZERO, s.agreed)
        assertEquals(r(3_400), s.account); assertEquals("with material and other costs", r(13_000), s.total); assertEquals(r(1_500) to r(1_900), s.paid to s.due)
        // 40 % done: for the other 60 % one and a half times the labour. Material, other costs and extra work don't grow by themselves.
        assertEquals(StillToCome(r(1_050), r(2_550)), s.toCome); assertEquals(r(3_600), s.toCome.total)
        assertEquals("finished: the total is the final cost", StillToCome(), share(tiles, percent = 100, materials = 9_000).toCome); assertEquals("marked as completed", 100, share(tiles, percent = 70, finished = true).percent)
    }

    @Test fun hardlyBegun_isNotEstimated() {
        val s = share(tiles, percent = 9, materials = 9_000); assertEquals(StillToCome(), s.toCome); assertEquals(1, s.tooEarly); assertEquals(0, share(tiles, percent = 10).tooEarly); assertEquals(1, share(AccountInputs(2, "New", PricingMethod.DAILY_WAGE)).tooEarly)
    }

    @Test fun agreedWork_daysAreForReference() {
        val area = AccountInputs(2, "Floor", PricingMethod.AREA, unitRate = r(65), measuredQuantity = BigDecimal(100), attendance = tiles.attendance); val s = share(area, percent = 50, expected = "160", materials = 1_000)
        assertEquals(r(6_500), s.agreed); assertEquals(Money.ZERO, s.labour.wages + s.mistri.wages); assertEquals(BigDecimal("2"), s.mistri.days); assertEquals("60 sq ft are still to be measured", StillToCome(agreed = r(3_900)), s.toCome)
        assertEquals("more measured than planned", Money.ZERO, share(area, percent = 50, expected = "90").toCome.agreed); assertEquals("nothing planned", Money.ZERO, share(area, percent = 50).toCome.agreed)
        val fixed = share(AccountInputs(3, "Contract", PricingMethod.FIXED, contractAmount = r(50_000)), percent = 20); assertEquals("the contract counts in full from the start", r(50_000), fixed.total); assertEquals(Money.ZERO, fixed.toCome.total)
    }

    @Test fun aCategory_isTheSumOfItsWorks() {
        val a = share(tiles, percent = 100, materials = 9_000); val b = share(AccountInputs(2, "Kitchen", PricingMethod.DAILY_WAGE, attendance = listOf(day(WorkerRole.TILER, 900))), percent = 99, materials = 500); val old = share(tiles, percent = 0)
        val all = CategoryMath.together(listOf(a, b, old), listOf(a, b)); assertEquals(a.total + b.total + old.total, all.total); assertEquals("100 only when every one is finished", 99, all.percent); assertEquals("archived works are over", b.toCome, all.toCome); assertEquals(0, all.tooEarly)
        assertEquals(WorkShare(), CategoryMath.together(emptyList())); assertEquals("only archived ones: they count", 0, CategoryMath.together(listOf(old), emptyList()).percent)
    }

    /** The parts are the engine's own cost, for any work, and what is overpaid on one never lowers what is due on another. */
    @Test fun thePartsAreAlwaysTheLedgersCost() = repeat(400) { seed ->
        val x = Random(seed); val works = List(x.nextInt(1, 5)) { n -> val p = PricingMethod.entries.random(x)
            AccountInputs(n + 1L, "W$n", p, unitRate = r(x.nextLong(1, 90)), measuredQuantity = BigDecimal(x.nextInt(0, 500)), contractAmount = r(x.nextLong(0, 90_000)), attendance = List(x.nextInt(0, 9)) { day(WorkerRole.entries.random(x), x.nextLong(300, 1_200), listOf("0", "0.5", "1").random(x)) },
                extras = List(x.nextInt(0, 3)) { ExtraLine("E$it", r(x.nextLong(1, 5_000)), x.nextBoolean()) }, payments = List(x.nextInt(0, 4)) { PaymentLine(n * 10L + it, listOf(PaymentType.PAYMENT, PaymentType.ADVANCE, PaymentType.REFUND).random(x), r(x.nextLong(1, 40_000)), 100) }) }
        val shares = works.map { share(it, x.nextInt(0, 101), materials = x.nextLong(0, 9_000), expenses = x.nextLong(0, 900)) }; val engine = works.map(FinancialEngine::summarize); val all = CategoryMath.together(shares)
        shares.zip(engine).forEach { (s, e) -> assertEquals("ledger $seed", e.totalCost, s.account); assertEquals(e.outstanding, s.due); assertEquals(e.overpayment, s.overpaid) }
        assertEquals(engine.sumOfMoney { it.totalCost } + shares.sumOfMoney { it.materials + it.expenses }, all.total); assertEquals(engine.sumOfMoney { it.outstanding }, all.due); assertEquals(engine.sumOfMoney { it.overpayment }, all.overpaid)
    }
}

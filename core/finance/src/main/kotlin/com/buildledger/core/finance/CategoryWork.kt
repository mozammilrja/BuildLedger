package com.buildledger.core.finance

import com.buildledger.core.model.Money
import com.buildledger.core.model.PricingMethod
import com.buildledger.core.model.sumOfMoney
import java.math.BigDecimal
import java.math.RoundingMode

/** Days and wages of the labourers, or of the mistris. [wages] only where they are paid by the day or hour; on agreed work their days are for reference and cost nothing extra. */
data class Crew(val days: BigDecimal = BigDecimal.ZERO, val hours: BigDecimal = BigDecimal.ZERO, val wages: Money = Money.ZERO) {
    operator fun plus(o: Crew) = Crew(days + o.days, hours + o.hours, wages + o.wages)
    val isEmpty: Boolean get() = days.signum() == 0 && hours.signum() == 0 && wages.isZero
}

/**
 * What will probably still be needed until the work is finished. An estimate, never part of a total. Labour goes on as before; material doesn't: most of it is bought at the
 * beginning. [materials] is therefore only what is known to be missing, such as the tiles for rooms that are still planned.
 */
data class StillToCome(val labour: Money = Money.ZERO, val mistri: Money = Money.ZERO, val agreed: Money = Money.ZERO, val materials: Money = Money.ZERO) {
    val total: Money get() = labour + mistri + agreed + materials
    operator fun plus(o: StillToCome) = StillToCome(labour + o.labour, mistri + o.mistri, agreed + o.agreed, materials + o.materials)
}

/** What went into one work, or into all works of a category (tiles, plaster, electrical), and how far it is. */
data class WorkShare(
    val labour: Crew = Crew(),
    /** Mistris and every other trade: tile mistri, carpenter, electrician. */
    val mistri: Crew = Crew(),
    /** Contract, milestones, or the measured quantity at its rate. */
    val agreed: Money = Money.ZERO,
    /** Approved extra work and bonuses, less deductions. */
    val changes: Money = Money.ZERO,
    /** Material used here, at the average price paid for it. */
    val materials: Money = Money.ZERO,
    val expenses: Money = Money.ZERO,
    val paid: Money = Money.ZERO,
    val due: Money = Money.ZERO,
    /** Kept apart, never taken off [due]. */
    val overpaid: Money = Money.ZERO,
    val percent: Int = 0,
    val toCome: StillToCome = StillToCome(),
    /** Works that have hardly begun: nothing can be concluded from a few days, so they aren't in [toCome]. */
    val tooEarly: Int = 0,
) {
    /** The cost of the work accounts themselves, as in the ledger. */
    val account: Money get() = labour.wages + mistri.wages + agreed + changes
    val total: Money get() = account + materials + expenses
}

/**
 * Adds up a work and a category from what the engine already knows; it calculates no cost of its own. Material counts here when it is used, in the project's totals when it is
 * bought, so the shares of all categories don't add up to the project's cost.
 */
object CategoryMath {
    /** Below this nothing is estimated. */
    const val ENOUGH = 10

    /** [expected]: the quantity planned for work that is paid by measure. [finished]: marked as completed, whatever the percentage says. */
    fun work(input: AccountInputs, s: AccountSummary, percent: Int, finished: Boolean, expected: BigDecimal?, materials: Money, expenses: Money): WorkShare {
        val byDay = input.pricing == PricingMethod.DAILY_WAGE || input.pricing == PricingMethod.HOURLY; val done = if (finished) 100 else percent.coerceIn(0, 100)
        fun crew(general: Boolean): Crew { val l = input.attendance.filter { WorkforceMath.isGeneral(it.role) == general }
            return Crew(l.fold(BigDecimal.ZERO) { a, x -> a + x.fraction }, l.fold(BigDecimal.ZERO) { a, x -> a + x.hours }, if (byDay) s.wages?.byRole.orEmpty().filterKeys { WorkforceMath.isGeneral(it) == general }.values.sumOfMoney { it.amount } else Money.ZERO) }
        val labour = crew(true); val mistri = crew(false); val known = done >= ENOUGH
        fun rest(m: Money) = if (!known || done >= 100 || !m.isPositive) Money.ZERO else Money.ofRupees(m.toRupees().multiply(BigDecimal(100 - done)).divide(BigDecimal(done), 0, RoundingMode.HALF_UP))
        // Agreed work: a contract counts in full from the start; measured work still lacks what was planned and isn't measured yet.
        val measure = if (byDay || done >= 100 || input.pricing == PricingMethod.FIXED || input.pricing == PricingMethod.MILESTONE) null else expected?.subtract(input.measuredQuantity)?.takeIf { it.signum() > 0 }
        return WorkShare(labour, mistri, if (byDay) Money.ZERO else s.baseCost, s.extras + s.bonuses - s.deductions, materials, expenses, s.totalPaid, s.outstanding, s.overpayment, done,
            StillToCome(rest(labour.wages), rest(mistri.wages), measure?.let { input.unitRate.times(it) } ?: Money.ZERO), if (known) 0 else 1)
    }

    /** All works of a category. How far it is, is the average of [current], the works that aren't archived; 100 only when every one of them is finished. */
    fun together(all: List<WorkShare>, current: List<WorkShare> = all): WorkShare {
        val open = current.ifEmpty { all }
        return WorkShare(all.fold(Crew()) { a, w -> a + w.labour }, all.fold(Crew()) { a, w -> a + w.mistri }, all.sumOfMoney { it.agreed }, all.sumOfMoney { it.changes }, all.sumOfMoney { it.materials }, all.sumOfMoney { it.expenses },
            all.sumOfMoney { it.paid }, all.sumOfMoney { it.due }, all.sumOfMoney { it.overpaid }, if (open.isEmpty()) 0 else open.sumOf { it.percent } / open.size, open.fold(StillToCome()) { a, w -> a + w.toCome }, open.sumOf { it.tooEarly })
    }
}

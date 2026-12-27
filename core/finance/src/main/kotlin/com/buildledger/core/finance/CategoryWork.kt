package com.buildledger.core.finance

import com.buildledger.core.model.Money
import com.buildledger.core.model.PricingMethod
import com.buildledger.core.model.WageBasis
import com.buildledger.core.model.WorkerKind
import com.buildledger.core.model.sumOfMoney
import java.math.BigDecimal
import java.math.RoundingMode

/** Days and wages of the labourers, or of the mistris. [wages] only where they are paid by the day or hour; on agreed work their days are for reference and cost nothing extra. */
data class Crew(val days: BigDecimal = BigDecimal.ZERO, val hours: BigDecimal = BigDecimal.ZERO, val wages: Money = Money.ZERO, /** What each of them got for a day, when it was the same for all. */ val rate: Money? = null) {
    operator fun plus(o: Crew) = Crew(days + o.days, hours + o.hours, wages + o.wages, if (isEmpty) o.rate else if (o.isEmpty) rate else rate.takeIf { it == o.rate })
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
    /** Each kind of worker who was there, with days and wages: labour, tile mistri, "Putty mistri". Everybody is in exactly one of them. */
    val crews: Map<WorkerKind, Crew> = emptyMap(),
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
    /** Labourers, helpers, and whoever the user counts as labour. */
    val labour: Crew = together(true)
    /** Mistris and every other trade: tile mistri, carpenter, electrician. */
    val mistri: Crew = together(false)
    private fun together(labour: Boolean) = kinds(labour).fold(Crew()) { a, k -> a + k.second }
    /** The kinds that make up [labour], or [mistri], in their usual order. */
    fun kinds(labour: Boolean): List<Pair<WorkerKind, Crew>> = crews.entries.filter { WorkforceMath.isGeneral(it.key.role) == labour }.sortedWith(compareBy(WorkerKind.ORDER) { it.key }).map { it.key to it.value }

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
        val wages = if (byDay) s.wages?.byKind.orEmpty() else emptyMap()
        val crews = input.attendance.groupBy { it.kind }.mapValues { (kind, l) -> Crew(l.fold(BigDecimal.ZERO) { a, x -> a + x.fraction }, l.fold(BigDecimal.ZERO) { a, x -> a + x.hours }, wages[kind]?.amount ?: Money.ZERO, l.filter { it.basis == WageBasis.DAILY && it.fraction.signum() > 0 }.map { it.dailyRate }.distinct().singleOrNull()?.takeIf { byDay && l.none { x -> x.basis == WageBasis.HOURLY } }) }
        val known = done >= ENOUGH
        fun rest(m: Money) = if (!known || done >= 100 || !m.isPositive) Money.ZERO else Money.ofRupees(m.toRupees().multiply(BigDecimal(100 - done)).divide(BigDecimal(done), 0, RoundingMode.HALF_UP))
        // Agreed work: a contract counts in full from the start; measured work still lacks what was planned and isn't measured yet.
        val measure = if (byDay || done >= 100 || input.pricing == PricingMethod.FIXED || input.pricing == PricingMethod.MILESTONE) null else expected?.subtract(input.measuredQuantity)?.takeIf { it.signum() > 0 }
        val share = WorkShare(crews, if (byDay) Money.ZERO else s.baseCost, s.extras + s.bonuses - s.deductions, materials, expenses, s.totalPaid, s.outstanding, s.overpayment, done, tooEarly = if (known) 0 else 1)
        return share.copy(toCome = StillToCome(rest(share.labour.wages), rest(share.mistri.wages), measure?.let { input.unitRate.times(it) } ?: Money.ZERO))
    }

    /** All works of a category. How far it is, is the average of [current], the works that aren't archived; 100 only when every one of them is finished. */
    fun together(all: List<WorkShare>, current: List<WorkShare> = all): WorkShare {
        val open = current.ifEmpty { all }
        return WorkShare(all.flatMap { it.crews.entries }.groupBy({ it.key }, { it.value }).mapValues { (_, l) -> l.reduce(Crew::plus) }, all.sumOfMoney { it.agreed }, all.sumOfMoney { it.changes }, all.sumOfMoney { it.materials }, all.sumOfMoney { it.expenses },
            all.sumOfMoney { it.paid }, all.sumOfMoney { it.due }, all.sumOfMoney { it.overpaid }, if (open.isEmpty()) 0 else open.sumOf { it.percent } / open.size, open.fold(StillToCome()) { a, w -> a + w.toCome }, open.sumOf { it.tooEarly })
    }
}

package com.buildledger.core.finance.plan

import com.buildledger.core.model.Money

/** The usual course of a house, from the first idea to moving in. Only a starting point: every stage can be renamed, moved, skipped or removed. */
data class StageTemplate(val name: String, val days: Int, val after: List<String> = emptyList())

val HOUSE_STAGES: List<StageTemplate> = listOf(
    StageTemplate("Planning and design", 30), StageTemplate("Approvals and permits", 30, listOf("Planning and design")), StageTemplate("Site preparation", 7, listOf("Approvals and permits")),
    StageTemplate("Excavation", 7, listOf("Site preparation")), StageTemplate("Foundation", 21, listOf("Excavation")), StageTemplate("Plinth", 10, listOf("Foundation")),
    StageTemplate("Columns", 14, listOf("Plinth")), StageTemplate("Ground floor walls", 14, listOf("Columns")), StageTemplate("First slab", 21, listOf("Ground floor walls")), StageTemplate("First floor walls", 14, listOf("First slab")),
    StageTemplate("Roof slab", 21, listOf("First floor walls")), StageTemplate("Staircase", 10, listOf("First slab")), StageTemplate("Electrical conduits", 14, listOf("Roof slab")), StageTemplate("Plumbing lines", 14, listOf("Roof slab")),
    StageTemplate("Internal plaster", 21, listOf("Electrical conduits", "Plumbing lines")), StageTemplate("External plaster", 14, listOf("Roof slab")), StageTemplate("Waterproofing", 7, listOf("Plumbing lines")),
    StageTemplate("Flooring and tiles", 21, listOf("Internal plaster", "Waterproofing")), StageTemplate("Doors and windows", 14, listOf("Internal plaster")), StageTemplate("Painting", 21, listOf("Doors and windows", "Flooring and tiles")),
    StageTemplate("Electrical fittings", 7, listOf("Painting")), StageTemplate("Bathroom and kitchen fittings", 10, listOf("Flooring and tiles")), StageTemplate("External works", 14, listOf("External plaster")),
    StageTemplate("Final inspection", 5, listOf("Electrical fittings", "Bathroom and kitchen fittings", "External works")), StageTemplate("Handover", 2, listOf("Final inspection")),
)

enum class StageState { PLANNED, RUNNING, DONE, SKIPPED }

/** One stage with what is needed for dates and money. Days are epoch days. */
data class StageInput(
    val id: Long, val name: String, val percent: Int, val skipped: Boolean = false, val plannedStart: Long? = null, val plannedEnd: Long? = null, val started: Long? = null, val completed: Long? = null,
    val budget: Money = Money.ZERO, val dependsOn: Set<Long> = emptySet(),
) {
    val state get() = when { skipped -> StageState.SKIPPED; percent >= 100 -> StageState.DONE; percent > 0 || started != null -> StageState.RUNNING; else -> StageState.PLANNED }
    /** A skipped stage holds nobody up. */
    val closed get() = state == StageState.DONE || state == StageState.SKIPPED
}

object StagePlanner {
    /** Would [stage] end up waiting for itself if it also waited for [on]? */
    fun makesCircle(stages: List<StageInput>, stage: Long, on: Long): Boolean {
        if (stage == on) return true
        val by = stages.associate { it.id to it.dependsOn }; val seen = HashSet<Long>(); val todo = ArrayDeque(listOf(on))
        while (todo.isNotEmpty()) { val s = todo.removeFirst(); if (s == stage) return true; if (seen.add(s)) todo += by[s].orEmpty() }
        return false
    }

    /** What still has to be finished before [stage] can begin. */
    fun waitingFor(stages: List<StageInput>, stage: StageInput): List<StageInput> = stages.filter { it.id in stage.dependsOn && !it.closed }

    data class Dates(val start: Long, val end: Long)

    /**
     * Dates for every open stage: each begins when the ones it waits for are finished, never before [today] unless it has begun, and lasts [days]. What is
     * done or under way keeps its real dates. Stages without a dependency begin at [today]. Assumes there is no circle (see [makesCircle]).
     */
    fun schedule(stages: List<StageInput>, today: Long, days: (StageInput) -> Int): Map<Long, Dates> {
        val by = stages.associateBy { it.id }; val out = HashMap<Long, Dates>(); val busy = HashSet<Long>()
        fun of(id: Long): Dates? {
            out[id]?.let { return it }; val s = by[id] ?: return null
            if (!busy.add(id)) return null
            val length = days(s).coerceAtLeast(1)
            val before = s.dependsOn.mapNotNull(::of).maxOfOrNull { it.end }
            val d = when (s.state) {
                StageState.DONE -> (s.completed ?: s.plannedEnd ?: today).let { end -> Dates(minOf(s.started ?: s.plannedStart ?: end, end), end) }
                StageState.SKIPPED -> (before ?: (today - 1)).let { Dates(it, it) } // takes no time
                StageState.RUNNING -> { val start = s.started ?: s.plannedStart?.coerceAtMost(today) ?: today; val left = (length * (100 - s.percent) + 99) / 100; Dates(start, maxOf(today + left.coerceAtLeast(1) - 1, before ?: Long.MIN_VALUE)) }
                StageState.PLANNED -> { val start = maxOf(today, (before ?: (today - 1)) + 1); Dates(start, start + length - 1) }
            }
            busy -= id; out[id] = d; return d
        }
        stages.forEach { of(it.id) }
        return out
    }

    /** Behind its plan: should have begun or ended by [today]. */
    fun lateDays(s: StageInput, today: Long): Long = when (s.state) {
        StageState.PLANNED -> s.plannedStart?.let { today - it }; StageState.RUNNING -> s.plannedEnd?.let { today - it }; StageState.DONE -> s.plannedEnd?.let { e -> s.completed?.minus(e) }; StageState.SKIPPED -> null
    }?.coerceAtLeast(0) ?: 0

    /** Progress of the whole house. Weighted by budget once every open stage has one, else every stage counts the same. */
    fun overall(stages: List<StageInput>): Int {
        val s = stages.filter { it.state != StageState.SKIPPED }; if (s.isEmpty()) return 0
        val weighted = s.all { it.budget.isPositive }
        return if (weighted) (s.sumOf { it.budget.paise.toBigInteger() * it.percent.toBigInteger() } / s.sumOf { it.budget.paise.toBigInteger() }).toInt() else s.sumOf { it.percent } / s.size
    }
}

/** Recorded money of one stage: what its work accounts, purchases and expenses cost and what of that is paid. */
data class StageCost(val stage: StageInput, val cost: Money, val paid: Money) {
    /** Finished: what it cost. Else at least its budget, because the rest is still to come. */
    val forecast: Money get() = if (stage.closed) cost else maxOf(cost, stage.budget)
    val usedPercent: Int get() = percent(cost, stage.budget)
}

private fun maxOf(a: Money, b: Money) = if (a >= b) a else b
internal fun percent(part: Money, whole: Money): Int = if (!whole.isPositive) 0 else (part.paise.toBigInteger() * 100.toBigInteger() / whole.paise.toBigInteger()).toInt()

enum class AlertLevel { NEAR, OVER }
data class BudgetAlert(val label: String, val level: AlertLevel, val usedPercent: Int, val over: Money)

/**
 * The money side of the plan. [recorded] is the project's total cost from the finance engine, the one figure every screen shows; stages only divide it up.
 * What belongs to no stage is kept as [unassigned], so the parts always add up to the total.
 */
data class BudgetPlan(val overall: Money, val contingencyBasisPoints: Int, val stages: List<StageCost>, val recorded: Money, val paid: Money) {
    val assigned: Money get() = stages.fold(Money.ZERO) { a, s -> a + s.cost }
    val unassigned: Money get() = recorded - assigned
    val stageBudgets: Money get() = stages.filter { it.stage.state != StageState.SKIPPED }.fold(Money.ZERO) { a, s -> a + s.stage.budget }
    val contingency: Money get() = Money((overall.paise.toBigInteger() * contingencyBasisPoints.toBigInteger() / 10_000.toBigInteger()).toLong())
    val limit: Money get() = overall + contingency
    /** Budget not yet given to a stage; negative when the stages together got more than there is. */
    val notDivided: Money get() = overall - stageBudgets
    val forecast: Money get() = stages.fold(unassigned) { a, s -> a + s.forecast }
    val overBudget: Money get() = (forecast - overall).coerceAtLeastZero()
    val overLimit: Money get() = (forecast - limit).coerceAtLeastZero()

    fun alerts(categories: List<Triple<String, Money, Money>> = emptyList()): List<BudgetAlert> = buildList {
        fun check(label: String, used: Money, budget: Money) { if (!budget.isPositive) return; val p = percent(used, budget); if (used > budget) add(BudgetAlert(label, AlertLevel.OVER, p, used - budget)) else if (p >= NEAR_PERCENT) add(BudgetAlert(label, AlertLevel.NEAR, p, Money.ZERO)) }
        check("", recorded, overall); stages.forEach { check(it.stage.name, it.cost, it.stage.budget) }; categories.forEach { (l, used, b) -> check(l, used, b) }
    }
    companion object { const val NEAR_PERCENT = 80 }
}

package com.buildledger.core.reporting

import com.buildledger.core.common.TimeSource
import com.buildledger.core.data.repo.HouseRepository
import com.buildledger.core.data.repo.HouseSnapshot
import com.buildledger.core.data.repo.PlanRepository
import com.buildledger.core.data.repo.PlanSnapshot
import com.buildledger.core.finance.plan.LoanPaymentKind
import com.buildledger.core.finance.plan.StagePlanner
import com.buildledger.core.finance.plan.StageState
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.InspectionResult
import com.buildledger.core.model.IssueStatus
import com.buildledger.core.model.Money
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/** Reports about the plan and everything after building. They show the same figures as the screens, from the same calculations. */
@Singleton
class PlanReports @Inject constructor(private val plan: PlanRepository, private val house: HouseRepository, private val time: TimeSource) {
    private fun Money.f() = IndianFormat.rupees(this)
    private fun day(d: Long?) = d?.let(IndianFormat::date).orEmpty()
    private fun table(h: String, columns: List<String>, rows: List<List<String>>, numeric: Set<Int> = emptySet(), totals: List<String>? = null): ReportSection =
        if (rows.isEmpty()) ReportSection.Paragraph(h, "Nothing recorded.") else ReportSection.Table(h, columns, rows, numeric, totals)

    suspend fun sections(kind: ReportKind, projectId: Long): List<ReportSection> = when (kind) {
        ReportKind.STAGES -> stages(plan.observe(projectId).first())
        ReportKind.BUDGET_FORECAST -> budget(plan.observe(projectId).first())
        ReportKind.FUNDING_LOANS -> funding(plan.observe(projectId).first())
        ReportKind.QUOTATIONS -> quotations(house.observe(projectId).first())
        ReportKind.ESTIMATE -> estimate(house.observe(projectId).first())
        ReportKind.ROOMS -> rooms(house.observe(projectId).first())
        ReportKind.QUALITY -> quality(house.observe(projectId).first())
        ReportKind.WARRANTY -> warranty(house.observe(projectId).first())
        ReportKind.COMPLETION -> completion(plan.observe(projectId).first(), house.observe(projectId).first())
        else -> error("$kind is not a plan report")
    }

    private fun label(s: StageState) = when (s) { StageState.PLANNED -> "Planned"; StageState.RUNNING -> "Under way"; StageState.DONE -> "Done"; StageState.SKIPPED -> "Skipped" }

    private fun stages(p: PlanSnapshot): List<ReportSection> {
        val today = time.today().toEpochDay()
        return listOf(
            ReportSection.KeyValues("Progress", listOf("Whole house" to "${StagePlanner.overall(p.stages)} %", "Stages done" to "${p.stages.count { it.state == StageState.DONE }} of ${p.stages.count { it.state != StageState.SKIPPED }}")),
            table("Stages", listOf("Stage", "State", "%", "Begin", "End", "Late (days)", "Cost", "Budget"), p.budget.stages.map { (s, cost, _) ->
                val real = s.state == StageState.DONE; listOf(s.name, label(s.state), "${s.percent}", day(if (real) s.started else s.started ?: s.plannedStart), day(if (real) s.completed else s.plannedEnd), StagePlanner.lateDays(s, today).let { if (it > 0) "$it" else "" }, cost.f(), if (s.budget.isPositive) s.budget.f() else "") },
                setOf(2, 5, 6, 7), listOf("Without a stage", "", "", "", "", "", p.budget.unassigned.f(), "")),
            table("Milestones", listOf("Milestone", "Stage", "Due", "Done"), p.milestones.map { listOf(it.title, p.row(it.stageId)?.stage.orEmpty(), day(it.dueEpochDay), day(it.doneEpochDay)) }),
            table("Material needed", listOf("Material", "Stage", "Quantity", "Unit", "By"), p.materials.map { listOf(it.name, p.row(it.stageId)?.stage.orEmpty(), IndianFormat.quantity(it.quantity), it.unit, day(it.neededByEpochDay)) }, setOf(2)),
        )
    }

    private fun budget(p: PlanSnapshot): List<ReportSection> { val b = p.budget; return listOf(
        ReportSection.KeyValues("Budget", buildList { add("Budget" to b.overall.f()); add("With reserve" to b.limit.f()); add("Recorded cost" to b.recorded.f()); if (b.stageBudgets.isPositive) { add("Expected in the end" to b.forecast.f()); add("Over the budget" to b.overBudget.f()) } else add("Expected in the end" to "Not known: the stages have no budgets") }),
        table("By stage", listOf("Stage", "Budget", "Recorded", "Expected", "Used %"), b.stages.filter { it.stage.budget.isPositive || it.cost.isPositive }.map { listOf(it.stage.name, it.stage.budget.f(), it.cost.f(), it.forecast.f(), if (it.stage.budget.isPositive) "${it.usedPercent}" else "") }, setOf(1, 2, 3, 4), listOf("Without a stage", "", b.unassigned.f(), b.unassigned.f(), "")),
        table("By kind of work", listOf("Kind", "Budget", "Recorded", "Difference"), p.categoryUse.map { (n, used, planned) -> listOf(n, if (planned.isPositive) planned.f() else "", used.f(), if (planned.isPositive) (planned - used).f() else "") }, setOf(1, 2, 3)),
    ) }

    private fun funding(p: PlanSnapshot): List<ReportSection> = listOf(
        ReportSection.KeyValues("Money for the house", listOf("Received" to p.received.f(), "Paid for the building" to p.finance.summary.totalPaid.f(), "Paid to banks" to p.paidToBank.f(), "Left" to p.available.f())),
        table("Sources", listOf("Source", "Kind", "Planned", "Received"), p.funding.map { listOf(it.source.name, it.source.kind.label, Money(it.source.plannedPaise).f(), it.received.f()) }, setOf(2, 3)),
        table("Money received", listOf("Date", "Source", "Amount", "Note"), p.funding.flatMap { f -> f.receipts.map { it to f.source.name } }.sortedBy { it.first.epochDay }.map { (r, n) -> listOf(day(r.epochDay), n, Money(r.amountPaise).f(), r.note) }, setOf(2)),
    ) + p.funding.mapNotNull { f -> f.account?.let { a -> f to a } }.flatMap { (f, a) -> val rest = a.remaining(); listOf(
        ReportSection.KeyValues("Loan: ${f.source.name}", buildList { add("Agreed" to a.sanctioned.f()); add("Received" to a.received.f()); add("Still owed" to a.owed.f()); add("Instalment" to a.emi.f()); add("Interest paid" to a.interestPaid.f()); add("Charges paid" to a.charges.f()); if (!rest.isNullOrEmpty()) { add("Interest still to come" to rest.fold(Money.ZERO) { x, y -> x + y.interest }.f()); add("Paid off" to day(rest.last().day)) } }),
        table("Payments: ${f.source.name}", listOf("Date", "Kind", "Amount", "Interest", "Paid back"), f.payments.map { x -> listOf(day(x.epochDay), when (x.kind) { LoanPaymentKind.EMI.name -> "Instalment"; LoanPaymentKind.PREPAYMENT.name -> "Extra payment"; else -> "Charge" }, Money(x.amountPaise).f(), Money(x.interestPaise).f(), Money(x.principalPaise).f()) }, setOf(2, 3, 4)),
        table("Repayment plan: ${f.source.name}", listOf("No.", "Date", "Amount", "Interest", "Paid back", "Then owed"), rest.orEmpty().map { listOf("${it.number}", day(it.day), it.amount.f(), it.interest.f(), it.principal.f(), it.balance.f()) }, setOf(0, 2, 3, 4, 5)),
    ) } + ReportSection.Paragraph("Note", "Loan payments and interest are not part of the building's cost.")

    private fun quotations(h: HouseSnapshot): List<ReportSection> = if (h.quotations.isEmpty()) listOf(ReportSection.Paragraph("Quotations", "Nothing recorded.")) else h.quotations.groupBy { it.q.subject.lowercase() }.values.flatMap { l ->
        val x = h.comparison(l.first().q.subject); listOf(
            table(l.first().q.subject, listOf("Offered by", "Date", "Items", "Tax", "Total", "State", "Missing"), l.map { d -> val q = d.quote; listOf(d.q.partyName, day(d.q.epochDay), q.items.f(), q.tax.f(), q.total.f(), d.q.status.label, x.missing(q).let { if (it > 0) "$it" else "" }) }, setOf(2, 3, 4, 6)),
            table("${l.first().q.subject}: rates", listOf("Item", "Unit") + x.quotes.map { it.party }, x.rows.map { r -> listOf(r.description, r.unit) + x.quotes.map { q -> r.rates[q.id]?.rate?.f() ?: "—" } }, (2 until 2 + x.quotes.size).toSet())) }

    private fun estimate(h: HouseSnapshot): List<ReportSection> = listOf(table("Estimate", listOf("Item", "Kind", "Room", "Quantity", "Unit", "Rate", "Amount", "Really used", "%"), h.estimate.map { d -> val i = d.item
        listOf(i.description, i.kind.label, h.rooms.firstOrNull { it.room.id == i.roomId }?.room?.name.orEmpty(), IndianFormat.quantity(i.quantity), i.unit, if (i.ratePaise > 0) Money(i.ratePaise).f() else "", if (i.ratePaise > 0) d.amount.f() else "", d.check.actual?.let(IndianFormat::quantity).orEmpty(), d.check.percent?.toString().orEmpty()) }, setOf(3, 5, 6, 7, 8), listOf("Total", "", "", "", "", "", h.estimated.f(), "", "")),
        ReportSection.Paragraph("Note", "An estimate is a plan and changes no cost. Items without a rate are not in the total."))

    private fun rooms(h: HouseSnapshot): List<ReportSection> = listOf(table("Rooms", listOf("Room", "Floor", "Floor area (sq ft)", "Walls (sq ft)", "Planned"), h.rooms.map { r -> listOf(r.room.name, "${r.place.buildingName}, ${r.place.floorName}", r.shape?.floor?.let(IndianFormat::quantity).orEmpty(), r.shape?.walls?.let(IndianFormat::quantity).orEmpty(), r.planned.f()) }, setOf(2, 3, 4), listOf("Total", "", "", "", h.rooms.fold(Money.ZERO) { a, r -> a + r.planned }.f()))) +
        h.rooms.filter { it.items.isNotEmpty() }.map { r -> table(r.room.name, listOf("What", "Kind", "Where", "Number", "Expected cost", "Done"), r.items.map { listOf(it.name, it.kind.label, it.place, "${it.count}", Money(it.estimatePaise).f(), if (it.isDone) "Yes" else "") }, setOf(3, 4)) }

    private fun quality(h: HouseSnapshot): List<ReportSection> = listOf(
        table("Inspections", listOf("Date", "Inspection", "Checked by", "Result", "Approved by", "Not good"), h.inspections.map { d -> listOf(day(d.inspection.epochDay), d.inspection.title, d.inspection.inspector, d.inspection.result.label, d.inspection.approvedBy, "${d.failed}") }, setOf(5)),
        table("Snags", listOf("Snag", "Reported", "State", "What was done", "Checked by"), h.issues.map { listOf(it.title, day(it.reportedEpochDay), it.status.label, it.correctiveAction, it.checkedBy) }), table("Incidents", listOf("Date", "What happened", "Somebody hurt", "What was done"), h.incidents.map { listOf(day(it.epochDay), it.title, if (it.injured) "Yes" else "No", it.actionTaken) })) +
        h.inspections.map { d -> table("${d.inspection.title}, ${day(d.inspection.epochDay)}", listOf("Point", "Result", "Remark"), d.points.map { listOf(it.text, it.result.label, it.remark) }) }

    private fun warranty(h: HouseSnapshot): List<ReportSection> { val today = time.today().toEpochDay(); return listOf(
        table("Warranties", listOf("Item", "Given by", "Phone", "Number", "From", "Until", "State"), h.warranties.map { listOf(it.item, it.provider, it.phone, it.serialNumber, day(it.startEpochDay), day(it.endEpochDay), if (it.endEpochDay < today) "Ended" else "Valid") }),
        table("Maintenance", listOf("Work", "Every (months)", "Next", "Last done"), h.tasks.map { t -> listOf(t.title, if (t.everyMonths > 0) "${t.everyMonths}" else "once", day(t.nextEpochDay), day(h.log.firstOrNull { it.taskId == t.id }?.epochDay)) }, setOf(1))) }

    /** Everything about the finished house in one document: figures, works, quality, papers. */
    private fun completion(p: PlanSnapshot, h: HouseSnapshot): List<ReportSection> { val s = h.finance.summary; val project = h.finance.ledger.project; return listOf(
        ReportSection.KeyValues("House", listOf("Name" to project?.name.orEmpty(), "Place" to project?.location.orEmpty(), "Begun" to day(project?.startEpochDay), "Built-up area" to (project?.builtUpAreaSqFt?.let { IndianFormat.quantity(it) + " sq ft" }).orEmpty(), "Progress" to "${StagePlanner.overall(p.stages)} %")),
        ReportSection.KeyValues("Money", listOf("Total cost" to s.totalCost.f(), "Paid" to s.totalPaid.f(), "Still to pay" to s.grossDues.f(), "Paid too much, to be checked" to s.unverifiedOverpayment.f(), "Difference" to s.netDifference.f())),
        table("Works", listOf("Work", "Cost", "Paid", "Still to pay", "Paid too much", "Handed over", "Open snags"), h.handovers.map { x -> val a = h.finance.account(x.account.id)!!; listOf("${x.account.code} · ${x.account.name}", a.totalCost.f(), a.totalPaid.f(), x.due.f(), x.overpaid.f(), day(x.handover?.epochDay), "${x.openIssues}") }, setOf(1, 2, 3, 4, 6)),
        ReportSection.KeyValues("Quality", listOf("Inspections passed" to "${h.inspections.count { it.inspection.result == InspectionResult.PASSED }} of ${h.inspections.size}", "Snags put right" to "${h.issues.count { it.status == IssueStatus.RESOLVED }} of ${h.issues.size}")),
    ) + stages(p).drop(1).take(1) + warranty(h) }
}

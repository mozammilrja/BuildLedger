package com.buildledger.core.data.repo

import androidx.room.withTransaction
import com.buildledger.core.common.Outcome
import com.buildledger.core.common.TimeSource
import com.buildledger.core.data.sync.once
import com.buildledger.core.database.BuildLedgerDatabase
import com.buildledger.core.database.dao.PlanDao
import com.buildledger.core.database.entity.FundingReceiptEntity
import com.buildledger.core.database.entity.FundingSourceEntity
import com.buildledger.core.database.entity.LoanEntity
import com.buildledger.core.database.entity.LoanPaymentEntity
import com.buildledger.core.database.entity.SiteLogEntity
import com.buildledger.core.database.entity.StageDependencyEntity
import com.buildledger.core.database.entity.StageLinkEntity
import com.buildledger.core.database.entity.StageMaterialEntity
import com.buildledger.core.database.entity.StageMilestoneEntity
import com.buildledger.core.database.entity.WorkProgressEntity
import com.buildledger.core.finance.plan.BudgetPlan
import com.buildledger.core.finance.plan.CashFlow
import com.buildledger.core.finance.plan.CashMonth
import com.buildledger.core.finance.plan.HOUSE_STAGES
import com.buildledger.core.finance.plan.LoanAccount
import com.buildledger.core.finance.plan.LoanPayment
import com.buildledger.core.finance.plan.LoanPaymentKind
import com.buildledger.core.finance.plan.StageCost
import com.buildledger.core.finance.plan.StageInput
import com.buildledger.core.finance.plan.StagePlanner
import com.buildledger.core.finance.plan.StageState
import com.buildledger.core.model.AuditAction
import com.buildledger.core.model.FundingKind
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import com.buildledger.core.model.OwnerType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

/** Something with a cost that can belong to a stage. */
data class CostItem(val type: OwnerType, val id: Long, val name: String, val cost: Money, val day: Long?)

/** One source of money and, for a loan, its account. */
data class Funding(val source: FundingSourceEntity, val receipts: List<FundingReceiptEntity>, val loan: LoanEntity?, val payments: List<LoanPaymentEntity>) {
    val received: Money get() = receipts.fold(Money.ZERO) { a, r -> a + Money(r.amountPaise) }
    val expected: Money get() = (Money(source.plannedPaise) - received).coerceAtLeastZero()
    val account: LoanAccount? get() = loan?.let { l -> LoanAccount(Money(l.sanctionedPaise), l.annualRateBp, l.months, LocalDate.ofEpochDay(l.firstEmiEpochDay), Money(l.emiPaise), received,
        payments.map { p -> LoanPayment(p.epochDay, runCatching { LoanPaymentKind.valueOf(p.kind) }.getOrDefault(LoanPaymentKind.CHARGE), Money(p.amountPaise), Money(p.interestPaise), Money(p.principalPaise)) }) }
}

data class PlanSnapshot(
    val finance: ProjectFinance, val rows: List<WorkProgressEntity>, val stages: List<StageInput>, val budget: BudgetPlan,
    /** What can be put into a stage, and where it is now. An expense of a work account follows the account unless it was placed itself. */
    val items: List<CostItem>, val stageOf: Map<Pair<OwnerType, Long>, Long>,
    val milestones: List<StageMilestoneEntity>, val materials: List<StageMaterialEntity>, val diary: List<SiteLogEntity>, val funding: List<Funding>,
    /** Kind of work, its recorded cost and its budget; only kinds that have one of them. */
    val categoryUse: List<Triple<String, Money, Money>> = emptyList(),
) {
    val projectId get() = finance.ledger.project?.id ?: 0
    fun row(id: Long) = rows.firstOrNull { it.id == id }
    fun stage(id: Long) = stages.firstOrNull { it.id == id }
    fun itemsOf(stage: Long?) = items.filter { stageOf[it.type to it.id] == stage }

    val received: Money get() = funding.fold(Money.ZERO) { a, f -> a + f.received }
    val paidToBank: Money get() = funding.flatMap { it.payments }.fold(Money.ZERO) { a, p -> a + Money(p.amountPaise) }
    /** Left of the money received: building payments and what went to the bank are taken off. */
    val available: Money get() = received - finance.summary.totalPaid - paidToBank

    fun cashFlow(today: LocalDate): List<CashMonth> = CashFlow.plan(today, available,
        moneyIn = funding.map { CashFlow.Expected(it.source.expectedEpochDay, it.expected) },
        // Recorded and not paid: due now. Not recorded yet: what the budget still foresees for each open stage, when it is planned to end.
        building = listOf(CashFlow.Expected(null, finance.summary.grossDues)) + budget.stages.map { CashFlow.Expected(it.stage.plannedEnd, it.forecast - it.cost) },
        loans = funding.mapNotNull { it.account }.flatMap { a -> a.remaining().orEmpty().map { CashFlow.Expected(it.day, it.amount) } })
}

/** Stages, budget, funding and loans. Costs always come from [FinanceRepository]; nothing here changes a cost or a payment. */
@Singleton
class PlanRepository @Inject constructor(private val db: BuildLedgerDatabase, private val dao: PlanDao, private val projects: com.buildledger.core.database.dao.ProjectDao, private val finance: FinanceRepository, private val site: SiteRepository, private val rec: Recorder, private val time: TimeSource) {

    private val today get() = time.today().toEpochDay()

    fun observe(projectId: Long): Flow<PlanSnapshot> {
        val stagePart = combine(site.observeProgress(projectId), dao.observeDependencies(projectId), dao.observeLinks(projectId), dao.observeMilestones(projectId), dao.observeMaterials(projectId)) { a, b, c, d, e -> StagePart(a, b, c, d, e) }
        val moneyPart = combine(dao.observeSources(projectId), dao.observeReceipts(projectId), dao.observeLoans(projectId), dao.observeLoanPayments(projectId)) { s, r, l, p ->
            s.map { x -> val loan = l.firstOrNull { it.sourceId == x.id }; Funding(x, r.filter { it.sourceId == x.id }, loan, p.filter { it.loanId == loan?.id }) } }
        val categories = combine(projects.observeCategories(), projects.observeBudgets(projectId)) { c, b -> c to b.associate { it.categoryId to it.amountPaise } }
        return combine(finance.observeFinance(projectId), stagePart, moneyPart, site.observeLogs(projectId), categories) { f, s, m, d, (c, b) ->
            val used = f.workAccounts.groupBy { it.first.categoryId }.mapValues { (_, v) -> v.fold(Money.ZERO) { a, x -> a + x.second.totalCost } }
            snapshot(f, s, m, d).copy(categoryUse = c.map { Triple(it.name, used[it.id] ?: Money.ZERO, Money(b[it.id] ?: 0)) }.filter { it.second.isPositive || it.third.isPositive })
        }
    }

    private class StagePart(val rows: List<WorkProgressEntity>, val waits: List<StageDependencyEntity>, val links: List<StageLinkEntity>, val milestones: List<StageMilestoneEntity>, val materials: List<StageMaterialEntity>)

    private fun snapshot(f: ProjectFinance, s: StagePart, funding: List<Funding>, diary: List<SiteLogEntity>): PlanSnapshot {
        val stages = s.rows.map { r -> StageInput(r.id, r.stage, r.percent, r.skipped, r.plannedStartEpochDay, r.plannedEndEpochDay, r.startedEpochDay, r.completedEpochDay, Money(r.budgetPaise), s.waits.filter { it.stageId == r.id }.mapTo(HashSet()) { it.dependsOnId }) }
        val l = f.ledger
        // Exactly what the project total is made of, item by item.
        val items = f.workAccounts.map { (a, sum) -> CostItem(OwnerType.WORK_ACCOUNT, a.id, "${a.code} · ${a.name}", sum.totalCost, a.startEpochDay) } +
            l.purchases.filter { it.supplierId != null && FinanceRepository.countsAsCost(it) }.map { p -> CostItem(OwnerType.PURCHASE, p.id, listOfNotNull(l.suppliers.firstOrNull { it.id == p.supplierId }?.name, p.billNumber?.ifBlank { null }).joinToString(" · "), FinanceRepository.purchaseTotal(p, l.purchaseItems), p.epochDay) } +
            l.expenses.filter { it.linkedPurchaseId == null }.map { e -> CostItem(OwnerType.EXPENSE, e.id, e.title, Money(e.amountPaise), e.epochDay) }
        val direct = s.links.associate { (it.targetType to it.targetId) to it.stageId }; val account = l.expenses.associate { it.id to it.workAccountId }
        val stageOf = items.mapNotNull { i -> val key = i.type to i.id; (direct[key] ?: if (i.type == OwnerType.EXPENSE) account[i.id]?.let { direct[OwnerType.WORK_ACCOUNT to it] } else null)?.let { key to it } }.toMap()
        val cost = items.groupBy { stageOf[it.type to it.id] }.mapValues { (_, v) -> v.fold(Money.ZERO) { a, i -> a + i.cost } }
        val p = l.project
        val budget = BudgetPlan(Money(p?.budgetPaise ?: 0), p?.contingencyBp ?: 0, stages.map { StageCost(it, cost[it.id] ?: Money.ZERO, Money.ZERO) }, f.summary.totalCost, f.summary.totalPaid)
        return PlanSnapshot(f, s.rows, stages, budget, items, stageOf, s.milestones, s.materials, diary, funding)
    }

    // ---- Stages

    private suspend fun stageAudit(s: WorkProgressEntity, text: String, action: AuditAction = AuditAction.UPDATE) = rec.audit(s.projectId, "progress", s.id, action, text)

    /** Adds the stages of a complete house that aren't there yet, with their usual order and length. Existing stages keep everything. */
    suspend fun addHouseStages(projectId: Long): Int = db.withTransaction {
        val have = dao.stages(projectId); val byName = have.associateBy { it.stage.lowercase() }; val ids = HashMap<String, Long>(); var added = 0
        HOUSE_STAGES.forEachIndexed { i, t ->
            val old = byName[t.name.lowercase()]
            if (old != null) { ids[t.name] = old.id; dao.updateStage(old.copy(sortOrder = i, days = if (old.days == 0) t.days else old.days, updatedAt = time.nowMillis())) }
            else { ids[t.name] = dao.insertStage(WorkProgressEntity(projectId = projectId, stage = t.name, percent = 0, sortOrder = i, days = t.days, updatedAt = time.nowMillis())); added++ }
        }
        have.filter { it.id !in ids.values }.forEachIndexed { i, s -> dao.updateStage(s.copy(sortOrder = HOUSE_STAGES.size + i)) }
        val waits = dao.observeDependencies(projectId).first().mapTo(HashSet()) { it.stageId to it.dependsOnId }
        HOUSE_STAGES.forEach { t -> t.after.forEach { a -> val d = ids.getValue(t.name) to ids.getValue(a); if (d !in waits && !circle(projectId, d.first, d.second)) dao.insertDependency(StageDependencyEntity(stageId = d.first, dependsOnId = d.second)) } }
        rec.audit(projectId, Recorder.PROJECT, projectId, AuditAction.UPDATE, "$added construction stages added"); added
    }

    private suspend fun circle(projectId: Long, stage: Long, on: Long): Boolean {
        val waits = dao.observeDependencies(projectId).first(); val s = dao.stages(projectId).map { r -> StageInput(r.id, r.stage, r.percent, dependsOn = waits.filter { it.stageId == r.id }.mapTo(HashSet()) { it.dependsOnId }) }
        return StagePlanner.makesCircle(s, stage, on)
    }

    suspend fun addStage(projectId: Long, name: String): Outcome<Long> {
        val n = name.trim(); val all = dao.stages(projectId)
        if (n.isEmpty()) return Outcome.Invalid("name", "Enter a stage name"); if (all.any { it.stage.equals(n, true) }) return Outcome.Invalid("name", "This stage already exists")
        return Outcome.Success(db.withTransaction { val s = WorkProgressEntity(projectId = projectId, stage = n, percent = 0, sortOrder = (all.maxOfOrNull { it.sortOrder } ?: -1) + 1, updatedAt = time.nowMillis()); val id = dao.insertStage(s); stageAudit(s.copy(id = id), "Stage $n added", AuditAction.CREATE); id })
    }

    /** Saves name, progress, dates, budget and notes together. The diary follows a new name. */
    suspend fun saveStage(new: WorkProgressEntity): Outcome<Unit> {
        val old = dao.stage(new.id) ?: return Outcome.Failure("The stage is gone"); val name = new.stage.trim()
        val errors = buildMap {
            if (name.isEmpty()) put("name", "Enter a stage name") else if (dao.stages(old.projectId).any { it.id != old.id && it.stage.equals(name, true) }) put("name", "This stage already exists")
            if (new.percent !in 0..100) put("percent", "Progress must be 0 to 100 %"); if (new.budgetPaise < 0) put("budget", "The budget can't be negative"); if (new.days !in 0..3_650) put("days", "Enter the days it usually takes")
            val s = new.plannedStartEpochDay; val e = new.plannedEndEpochDay; if (s != null && e != null && e < s) put("plannedEnd", "The end is before the start")
            if ((new.startedEpochDay ?: 0) > today) put("started", "The start can't be in the future"); if ((new.completedEpochDay ?: 0) > today) put("completed", "The end can't be in the future")
            if (new.completedEpochDay != null && new.startedEpochDay != null && new.completedEpochDay!! < new.startedEpochDay!!) put("completed", "The end is before the start")
        }
        if (errors.isNotEmpty()) return Outcome.Invalid(errors)
        val done = if (new.percent == 100) new.completedEpochDay ?: today else null
        val started = new.startedEpochDay ?: if (new.percent > 0 && old.percent == 0) minOf(today, done ?: today) else null
        db.withTransaction {
            dao.updateStage(new.copy(stage = name, completedEpochDay = done, startedEpochDay = started, updatedAt = time.nowMillis()))
            if (name != old.stage) dao.renameInDiary(old.projectId, old.stage, name)
            val what = buildList { if (name != old.stage) add("renamed from ${old.stage}"); if (new.percent != old.percent) add("progress ${old.percent}% to ${new.percent}%"); if (new.budgetPaise != old.budgetPaise) add("budget ${Money(old.budgetPaise)} to ${Money(new.budgetPaise)}"); if (new.skipped != old.skipped) add(if (new.skipped) "skipped" else "no longer skipped"); if (new.plannedStartEpochDay != old.plannedStartEpochDay || new.plannedEndEpochDay != old.plannedEndEpochDay) add("planned dates changed") }
            stageAudit(old, "Stage $name" + if (what.isEmpty()) " changed" else ": ${what.joinToString(", ")}")
        }
        return Outcome.Success(Unit)
    }

    /** Removes the stage only: its work accounts, purchases and expenses stay and belong to no stage. */
    suspend fun deleteStage(id: Long) = db.withTransaction { dao.stage(id)?.let { dao.deleteStage(it); stageAudit(it, "Stage ${it.stage} removed", AuditAction.DELETE) } }

    suspend fun move(projectId: Long, id: Long, up: Boolean) = db.withTransaction {
        val all = dao.stages(projectId).toMutableList(); val i = all.indexOfFirst { it.id == id }; val j = if (up) i - 1 else i + 1
        if (i >= 0 && j in all.indices) { all[i] = all[j].also { all[j] = all[i] }; all.forEachIndexed { n, s -> if (s.sortOrder != n) dao.updateStage(s.copy(sortOrder = n)) } }
    }

    suspend fun setWaits(projectId: Long, stage: Long, on: Long, waits: Boolean): Outcome<Unit> = db.withTransaction {
        if (!waits) dao.deleteDependency(stage, on)
        else { if (circle(projectId, stage, on)) return@withTransaction Outcome.Invalid("waits", "These two would wait for each other"); if (dao.observeDependencies(projectId).first().none { it.stageId == stage && it.dependsOnId == on }) dao.insertDependency(StageDependencyEntity(stageId = stage, dependsOnId = on)) }
        Outcome.Success(Unit)
    }

    /** Plans dates for every open stage from today on, following what waits for what. What is done or under way keeps its real start. */
    suspend fun planDates(projectId: Long): Int = db.withTransaction {
        val waits = dao.observeDependencies(projectId).first(); val rows = dao.stages(projectId)
        val stages = rows.map { r -> StageInput(r.id, r.stage, r.percent, r.skipped, r.plannedStartEpochDay, r.plannedEndEpochDay, r.startedEpochDay, r.completedEpochDay, Money.ZERO, waits.filter { it.stageId == r.id }.mapTo(HashSet()) { it.dependsOnId }) }
        val length = rows.associate { it.id to if (it.days > 0) it.days else DEFAULT_DAYS }; val dates = StagePlanner.schedule(stages, today) { length.getValue(it.id) }; var n = 0
        rows.forEach { r -> val s = stages.first { it.id == r.id }; val d = dates.getValue(r.id); if (!s.closed) { dao.updateStage(r.copy(plannedStartEpochDay = if (s.state == StageState.RUNNING) r.plannedStartEpochDay ?: d.start else d.start, plannedEndEpochDay = d.end, updatedAt = time.nowMillis())); n++ } }
        rec.audit(projectId, Recorder.PROJECT, projectId, AuditAction.UPDATE, "Dates planned for $n stages"); n
    }

    /** [stage] null = belongs to no stage. */
    suspend fun assign(projectId: Long, item: CostItem, stage: Long?) = db.withTransaction { dao.unlink(projectId, item.type.name, item.id); if (stage != null) dao.insertLink(StageLinkEntity(projectId = projectId, stageId = stage, targetType = item.type, targetId = item.id, createdAt = time.nowMillis())); Unit }

    suspend fun saveMilestone(m: StageMilestoneEntity): Outcome<Unit> { if (m.title.isBlank()) return Outcome.Invalid("title", "Name the milestone"); if (m.id == 0L) dao.insertMilestone(m.copy(title = m.title.trim(), createdAt = time.nowMillis())) else dao.updateMilestone(m); return Outcome.Success(Unit) }
    suspend fun deleteMilestone(m: StageMilestoneEntity) = dao.deleteMilestone(m)
    suspend fun saveMaterial(m: StageMaterialEntity): Outcome<Unit> {
        val e = buildMap { if (m.name.isBlank()) put("name", "Name the material"); if (m.quantity.signum() <= 0) put("quantity", "Enter how much is needed"); if (m.unit.isBlank()) put("unit", "Enter the unit") }
        if (e.isNotEmpty()) return Outcome.Invalid(e); if (m.id == 0L) dao.insertMaterial(m.copy(name = m.name.trim(), unit = m.unit.trim(), createdAt = time.nowMillis())) else dao.updateMaterial(m); return Outcome.Success(Unit)
    }
    suspend fun deleteMaterial(m: StageMaterialEntity) = dao.deleteMaterial(m)

    // ---- Budget and funding

    suspend fun setBudget(projectId: Long, budget: Money, contingencyBp: Int): Outcome<Unit> {
        if (budget.isNegative) return Outcome.Invalid("budget", "The budget can't be negative"); if (contingencyBp !in 0..10_000) return Outcome.Invalid("contingency", "The reserve must be 0 to 100 %")
        db.withTransaction { dao.setBudget(projectId, budget.paise, contingencyBp, time.nowMillis()); rec.audit(projectId, Recorder.PROJECT, projectId, AuditAction.UPDATE, "Budget set to $budget, reserve ${contingencyBp / 100.0} %") }; return Outcome.Success(Unit)
    }

    /** With [loan] for a bank loan; its terms are checked together with the source, so there is never one without the other. */
    suspend fun saveSource(s: FundingSourceEntity, loan: LoanEntity?): Outcome<Long> {
        val e = buildMap {
            if (s.name.isBlank()) put("name", "Give it a name"); if (s.plannedPaise < 0) put("planned", "The amount can't be negative")
            if (s.kind == FundingKind.LOAN) {
                if (loan == null || loan.sanctionedPaise <= 0) put("planned", "Enter the loan amount")
                if (loan != null) { if (loan.annualRateBp !in 0..10_000) put("rate", "Enter the yearly interest in percent"); if (loan.months !in 1..600) put("months", "Enter 1 to 600 months")
                    if (loan.emiPaise > 0 && loan.sanctionedPaise > 0 && com.buildledger.core.finance.plan.Emi.monthlyInterest(Money(loan.sanctionedPaise), loan.annualRateBp) >= Money(loan.emiPaise)) put("emi", "This instalment doesn't even cover the interest") }
            }
        }
        if (e.isNotEmpty()) return Outcome.Invalid(e); val now = time.nowMillis()
        return Outcome.Success(db.withTransaction {
            val id = if (s.id == 0L) dao.insertSource(s.copy(name = s.name.trim(), createdAt = now, updatedAt = now)) else { dao.updateSource(s.copy(name = s.name.trim(), updatedAt = now)); s.id }
            if (s.kind == FundingKind.LOAN && loan != null) { if (loan.id == 0L) dao.insertLoan(loan.copy(sourceId = id, createdAt = now, updatedAt = now)) else dao.updateLoan(loan.copy(updatedAt = now)) }
            rec.audit(s.projectId, Recorder.PROJECT, s.projectId, if (s.id == 0L) AuditAction.CREATE else AuditAction.UPDATE, "Source of money ${s.name.trim()}: ${Money(s.plannedPaise)}"); id
        })
    }
    suspend fun deleteSource(id: Long) = db.withTransaction { dao.source(id)?.let { dao.deleteSource(it); rec.audit(it.projectId, Recorder.PROJECT, it.projectId, AuditAction.DELETE, "Source of money ${it.name} deleted with its receipts") } }

    suspend fun similarReceipt(r: FundingReceiptEntity) = dao.similarReceipts(r.sourceId, r.amountPaise, r.epochDay) > 0
    suspend fun addReceipt(r: FundingReceiptEntity, operationId: String): Outcome<Long> = db.once(operationId, "funding-receipt", time) {
        val s = dao.source(r.sourceId); when { s == null -> Outcome.Failure("The source is gone"); r.amountPaise <= 0 -> Outcome.Invalid("amount", "Enter an amount greater than ₹0"); r.epochDay > today -> Outcome.Invalid("date", "The day can't be in the future")
            else -> { val id = dao.insertReceipt(r.copy(createdAt = time.nowMillis())); rec.audit(s.projectId, Recorder.PROJECT, s.projectId, AuditAction.CREATE, "Received ${Money(r.amountPaise)} from ${s.name} on ${IndianFormat.date(r.epochDay)}"); Outcome.Success(id) } }
    }
    suspend fun deleteReceipt(r: FundingReceiptEntity) = db.withTransaction { dao.deleteReceipt(r); dao.source(r.sourceId)?.let { s -> rec.audit(s.projectId, Recorder.PROJECT, s.projectId, AuditAction.DELETE, "Receipt of ${Money(r.amountPaise)} from ${s.name} deleted") } }

    suspend fun similarLoanPayment(p: LoanPaymentEntity) = dao.similarLoanPayments(p.loanId, p.kind, p.amountPaise, p.epochDay) > 0
    suspend fun addLoanPayment(p: LoanPaymentEntity, owed: Money, operationId: String): Outcome<Long> = db.once(operationId, "loan-payment", time) {
        val s = dao.loan(p.loanId)?.let { dao.source(it.sourceId) }
        val e = buildMap {
            if (p.amountPaise <= 0) put("amount", "Enter an amount greater than ₹0"); if (p.epochDay > today) put("date", "The day can't be in the future")
            if (p.interestPaise < 0 || p.principalPaise < 0) put("interest", "Interest can't be more than the amount"); if (p.kind != LoanPaymentKind.CHARGE.name && p.interestPaise + p.principalPaise != p.amountPaise) put("interest", "Interest and principal must add up to the amount")
            if (p.principalPaise > owed.paise) put("amount", "More than is still owed (${owed.coerceAtLeastZero()})")
        }
        when { s == null -> Outcome.Failure("The loan is gone"); e.isNotEmpty() -> Outcome.Invalid(e)
            else -> { val id = dao.insertLoanPayment(p.copy(createdAt = time.nowMillis())); rec.audit(s.projectId, Recorder.PROJECT, s.projectId, AuditAction.CREATE, "Paid ${Money(p.amountPaise)} to ${s.name} on ${IndianFormat.date(p.epochDay)}"); Outcome.Success(id) } }
    }
    suspend fun deleteLoanPayment(p: LoanPaymentEntity) = db.withTransaction { dao.deleteLoanPayment(p); dao.loan(p.loanId)?.let { dao.source(it.sourceId) }?.let { s -> rec.audit(s.projectId, Recorder.PROJECT, s.projectId, AuditAction.DELETE, "Loan payment of ${Money(p.amountPaise)} to ${s.name} deleted") } }

    companion object { const val DEFAULT_DAYS = 14 }
}

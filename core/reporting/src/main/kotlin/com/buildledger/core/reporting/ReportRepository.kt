package com.buildledger.core.reporting

import com.buildledger.core.common.TimeSource
import com.buildledger.core.data.repo.Bought
import com.buildledger.core.data.repo.FinanceRepository
import com.buildledger.core.data.repo.MaterialRepository
import com.buildledger.core.data.repo.ProjectFinance
import com.buildledger.core.data.repo.ProjectRepository
import com.buildledger.core.data.repo.WorkforceRepository
import com.buildledger.core.database.entity.kind
import com.buildledger.core.finance.BudgetLine
import com.buildledger.core.finance.FinancialEngine
import com.buildledger.core.finance.WorkforceMath
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.AdjustmentKind
import com.buildledger.core.model.Money
import com.buildledger.core.model.sumOfMoney
import com.buildledger.core.model.PaymentType
import com.buildledger.core.model.PricingMethod
import com.buildledger.core.model.ReconciliationStatus
import com.buildledger.core.model.WorkerKind
import kotlinx.coroutines.flow.first
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

/** Report catalogue (screens 231–245). Keys are stable: they are stored in navigation routes. */
enum class ReportKind(val key: String, val title: String, val icon: String, val description: String) {
    PROJECT_SUMMARY("project_summary", "Project financial summary", "summarize", "Cost, paid, dues and overpayments for every account"),
    COST_BY_CATEGORY("cost_by_category", "Cost breakdown by category", "pie_chart", "Recorded cost per work category"),
    MONTHLY_SPEND("monthly_spend", "Monthly spend trend", "bar_chart", "Payments and expenses month by month"),
    BUDGET_VS_ACTUAL("budget_vs_actual", "Budget vs actual", "trending_up", "Category budgets against recorded cost"),
    ACCOUNT_STATEMENT("account_statement", "Account-wise statement", "receipt_long", "Every cost and payment line per account"),
    ATTENDANCE_PAYROLL("attendance_payroll", "Attendance & payroll", "how_to_reg", "Days, wages and payments per worker"),
    MATERIAL_CONSUMPTION("material_consumption", "Material consumption", "inventory_2", "Received, used, damaged and in stock"),
    OVERPAYMENT_AUDIT("overpayment_audit", "Overpayment & discrepancy audit", "warning", "Open and resolved reconciliation issues"),
    COST_PER_SQFT("cost_per_sqft", "Cost per sq ft", "square_foot", "Recorded cost against built-up area"),
    CONTRACTOR_SETTLEMENT("contractor_settlement", "Contractor settlement", "handshake", "Contract value, extras, paid and balance"),
    OUTSTANDING("outstanding", "Outstanding balances", "account_balance_wallet", "Dues per account, oldest first"),
    WAGES("wages", "Wages and payments", "payments", "For every worker: days, each payment with its date, and what remains"),
    STAGES("stages", "Construction stages", "timeline", "Progress, dates, costs, milestones and material of every stage"),
    BUDGET_FORECAST("budget_forecast", "Budget and forecast", "pie_chart", "Budget, reserve and what the house will cost in the end"),
    FUNDING_LOANS("funding_loans", "Money and loans", "account_balance", "Sources, money received, loan payments and repayment plan"),
    QUOTATIONS("quotations", "Quotations", "description", "All offers, compared item by item"),
    ESTIMATE("estimate", "Estimate (BOQ)", "calculate", "Planned quantities and rates against what was really used"),
    ROOMS("rooms", "Rooms", "meeting_room", "Areas, points, fittings and planned cost of each room"),
    QUALITY("quality", "Quality and safety", "fact_check", "Inspections, snags and what was done, incidents"),
    WARRANTY("warranty", "Warranty and maintenance", "shield", "Who gives which warranty until when, and what comes back"),
    COMPLETION("completion", "Completion report", "handshake", "The finished house in one document, for handover");

    /** Made by [PlanReports]. */
    val isPlan get() = ordinal >= STAGES.ordinal

    companion object { fun of(key: String) = entries.firstOrNull { it.key == key } ?: PROJECT_SUMMARY }
}

data class DateRange(val from: LocalDate?, val to: LocalDate?) {
    fun contains(epochDay: Long) = (from == null || epochDay >= from.toEpochDay()) && (to == null || epochDay <= to.toEpochDay())
    val label: String get() = when {
        from == null && to == null -> "All dates"
        else -> "${from?.let(IndianFormat::date) ?: "Start"} – ${to?.let(IndianFormat::date) ?: "Today"}"
    }
    companion object { val ALL = DateRange(null, null) }
}

/** One row of an account statement; null cost/paid means the line is listed but not counted. */
private data class StatementLine(val day: Long?, val entry: String, val cost: Money?, val paid: Money?)

@Singleton
class ReportRepository @Inject constructor(
    private val projects: ProjectRepository,
    private val finance: FinanceRepository,
    private val workforce: WorkforceRepository,
    private val materials: MaterialRepository,
    private val vault: com.buildledger.core.data.repo.VaultRepository,
    private val time: TimeSource,
    private val plans: PlanReports,
) {
    private fun Money.f() = IndianFormat.rupees(this)
    private fun Long.f() = IndianFormat.rupees(Money(this))

    suspend fun build(kind: ReportKind, projectId: Long, range: DateRange = DateRange.ALL, accountId: Long = 0): Report {
        val pf = finance.observeFinance(projectId).first()
        val project = pf.ledger.project
        val subtitle = "${project?.name ?: "No project"} · ${range.label}"
        val sections = when (kind) {
            ReportKind.PROJECT_SUMMARY -> summary(pf)
            ReportKind.COST_BY_CATEGORY -> byCategory(pf)
            ReportKind.MONTHLY_SPEND -> monthly(pf, range)
            ReportKind.BUDGET_VS_ACTUAL -> budget(pf, projectId)
            ReportKind.ACCOUNT_STATEMENT -> statement(pf, range, accountId)
            ReportKind.ATTENDANCE_PAYROLL -> payroll(pf, range)
            ReportKind.MATERIAL_CONSUMPTION -> materialsReport(projectId, pf)
            ReportKind.OVERPAYMENT_AUDIT -> audit(pf)
            ReportKind.COST_PER_SQFT -> perSqft(pf)
            ReportKind.CONTRACTOR_SETTLEMENT -> settlement(pf)
            ReportKind.OUTSTANDING -> outstanding(pf)
            ReportKind.WAGES -> wageReport(pf, range).ofAll(false)
            else -> plans.sections(kind, projectId)
        }
        return Report(kind.title, subtitle, IndianFormat.dateTime(time.nowMillis()), sections)
    }

    private suspend fun wageReport(pf: ProjectFinance, range: DateRange, kind: WorkerKind? = null, only: Set<Long>? = null): WageReport { val on = (range.to ?: time.today()).toEpochDay()
        return WageReport(pf, finance.attendanceFacts(pf), workforce.observeWorkers().first().filter { kind == null || it.kind == kind }, range, workforce.observeAllRates().first().filter { it.effectiveFromEpochDay <= on }.groupBy { it.workerId }.mapValues { (_, l) -> l.maxBy { it.effectiveFromEpochDay } }, only) }

    /** Wages and payments of one worker, or of everybody (0), as on pages 293 and 295 (screen 300); of one [kind] of worker; for one category of work or all (0). [everyDay]: with the attendance of each of them. */
    suspend fun wages(projectId: Long, workerId: Long, range: DateRange, everyDay: Boolean, kind: WorkerKind? = null, categoryId: Long = 0): Report {
        val pf = finance.observeFinance(projectId).first(); val w = if (workerId > 0) workforce.worker(workerId) else null; val category = if (categoryId > 0) projects.category(categoryId) else null
        val r = wageReport(pf, range, kind.takeIf { w == null }, category?.let { c -> pf.ledger.accounts.filter { it.categoryId == c.id }.map { it.id }.toSet() })
        return Report(if (w == null) ReportKind.WAGES.title else "${w.name}: wages and payments", listOfNotNull(pf.ledger.project?.name ?: "No project", if (w != null) w.kind.label else kind?.label ?: "All workers", category?.name, range.label).joinToString(" · "), IndianFormat.dateTime(time.nowMillis()), (if (w == null) r.ofAll(everyDay) else r.ofOne(w)) + listOfNotNull(category?.let { ReportSection.Paragraph("Only ${it.name}", "This is for ${it.name} only. What was earned, paid and is still to be paid for other work isn't in it.") }))
    }

    /** Several reports combined (custom report builder, screen 241). */
    /**
     * 241: several report kinds in one document, optionally followed by up to [photos] site photos (newest first, within
     * [range]; 0 = none, Int.MAX_VALUE = all) with their captions and dates.
     */
    suspend fun custom(kinds: List<ReportKind>, projectId: Long, range: DateRange, photos: Int = 0): Report {
        val parts = kinds.map { build(it, projectId, range) }
        val name = finance.observeFinance(projectId).first().ledger.project?.name ?: ""
        val photoSection = if (photos <= 0) null else {
            val zone = java.time.ZoneId.systemDefault()
            val items = vault.observeKind(projectId, com.buildledger.core.model.AttachmentKind.PHOTO).first()
                .map { it to java.time.Instant.ofEpochMilli(it.takenAt ?: it.createdAt).atZone(zone).toLocalDate() }
                .filter { (_, d) -> range.contains(d.toEpochDay()) }
                .sortedByDescending { (a, _) -> a.takenAt ?: a.createdAt }.take(photos)
                .map { (a, d) -> Photo(vault.file(a).name, listOf(a.caption, a.tags.replace(",", ", ")).filter { it.isNotBlank() }.joinToString(" — "), IndianFormat.date(d)) { vault.open(a) } }
            ReportSection.Photos("Site photos (${items.size})", items)
        }
        return Report("Custom report", "$name · ${range.label}", IndianFormat.dateTime(time.nowMillis()),
            parts.flatMap { p -> p.sections.map { s -> relabel(s, "${p.title}: ${s.heading}") } } + listOfNotNull(photoSection))
    }

    private fun relabel(s: ReportSection, h: String) = when (s) {
        is ReportSection.KeyValues -> s.copy(heading = h); is ReportSection.Table -> s.copy(heading = h); is ReportSection.Paragraph -> s.copy(heading = h)
        is ReportSection.Photos -> s.copy(heading = h)
    }

    fun summary(pf: ProjectFinance): List<ReportSection> {
        val s = pf.summary
        return listOf(
            ReportSection.KeyValues("Project totals", listOf(
                "Total recorded cost" to s.totalCost.f(), "Total recorded payments" to s.totalPaid.f(),
                "Gross outstanding dues" to s.grossDues.f(), "Unverified overpayment (kept separate)" to s.unverifiedOverpayment.f(),
                "Verified credit" to s.verifiedCredit.f(), "Net difference (cost − paid)" to s.netDifference.f(),
                "Budget" to s.budget.f(), "Budget used" to "${s.budgetUsedPercent}%",
            ), highlight = setOf(0, 2, 3)),
            accountTable("Accounts", pf),
            ReportSection.Paragraph("Note", "Overpayments are never offset against another account's dues. Net difference is shown for information only."),
        )
    }

    private fun accountTable(heading: String, pf: ProjectFinance): ReportSection.Table {
        val rows = pf.workAccounts.map { (a, s) -> listOf("${a.code} — ${a.name}", s.totalCost.f(), s.totalPaid.f(), s.outstanding.f(), s.overpayment.f(), s.status.label) } +
            pf.supplierAccounts.map { (sup, s) -> listOf("Supplier — ${sup.name}", s.totalCost.f(), s.totalPaid.f(), s.outstanding.f(), s.overpayment.f(), s.status.label) } +
            listOfNotNull(pf.expenseAccount?.let { s -> listOf("Site expenses", s.totalCost.f(), s.totalPaid.f(), s.outstanding.f(), s.overpayment.f(), s.status.label) })
        val all = pf.summary
        return ReportSection.Table(heading, listOf("Account", "Cost", "Paid", "Due", "Overpaid", "Status"), rows, numeric = setOf(1, 2, 3, 4),
            totals = listOf("Total", all.totalCost.f(), all.totalPaid.f(), all.grossDues.f(), (all.unverifiedOverpayment + all.verifiedCredit).f(), ""))
    }

    suspend fun categoryTotals(pf: ProjectFinance): List<Pair<String, Money>> {
        val cats = projects.observeCategories().first().associateBy { it.id }
        val byCat = pf.workAccounts.groupBy { cats[it.first.categoryId]?.name ?: "Other" }
            .mapValues { (_, l) -> l.fold(Money.ZERO) { a, p -> a + p.second.totalCost } }.toMutableMap()
        pf.supplierAccounts.forEach { byCat["Materials (suppliers)"] = (byCat["Materials (suppliers)"] ?: Money.ZERO) + it.second.totalCost }
        pf.expenseAccount?.let { byCat["Site expenses"] = (byCat["Site expenses"] ?: Money.ZERO) + it.totalCost }
        return byCat.entries.sortedByDescending { it.value }.map { it.key to it.value }
    }

    private suspend fun byCategory(pf: ProjectFinance): List<ReportSection> {
        val rows = categoryTotals(pf); val total = rows.fold(Money.ZERO) { a, r -> a + r.second }
        return listOf(ReportSection.Table("Cost by category", listOf("Category", "Cost", "Share"),
            rows.map { (k, v) -> listOf(k, v.f(), if (total.isPositive) "${BigDecimal(v.paise).multiply(BigDecimal(100)).divide(BigDecimal(total.paise), 1, RoundingMode.HALF_UP).toPlainString()}%" else "0%") }, numeric = setOf(1, 2),
            totals = listOf("Total", total.f(), "100%")))
    }

    /** Payments (net of refunds/reversals) and expenses per calendar month. */
    fun monthlyTotals(pf: ProjectFinance, range: DateRange): List<Pair<LocalDate, Money>> {
        val map = sortedMapOf<LocalDate, Money>()
        FinancialEngine.effectivePayments(pf.ledger.payments.map(FinanceRepository::line)).filter { range.contains(it.epochDay) }.forEach { p ->
            val m = LocalDate.ofEpochDay(p.epochDay).withDayOfMonth(1)
            val signed = if (p.type == PaymentType.REFUND) -p.amount else p.amount
            map[m] = (map[m] ?: Money.ZERO) + signed
        }
        pf.ledger.expenses.filter { it.linkedPurchaseId == null && range.contains(it.epochDay) }.forEach { e ->
            val m = LocalDate.ofEpochDay(e.epochDay).withDayOfMonth(1); map[m] = (map[m] ?: Money.ZERO) + Money(e.paidPaise)
        }
        return map.entries.map { it.key to it.value }
    }

    private fun monthly(pf: ProjectFinance, range: DateRange): List<ReportSection> {
        val rows = monthlyTotals(pf, range)
        return listOf(ReportSection.Table("Money spent per month", listOf("Month", "Paid out"), rows.map { listOf(IndianFormat.monthYear(it.first), it.second.f()) },
            numeric = setOf(1), totals = listOf("Total", rows.fold(Money.ZERO) { a, r -> a + r.second }.f())))
    }

    suspend fun budgetLines(pf: ProjectFinance, projectId: Long): List<BudgetLine> {
        val cats = projects.observeCategories().first().associateBy { it.id }
        val budgets = projects.observeBudgets(projectId).first()
        val actual = pf.workAccounts.groupBy { it.first.categoryId }.mapValues { (_, l) -> l.fold(Money.ZERO) { a, p -> a + p.second.totalCost } }
        val ids = (budgets.map { it.categoryId } + actual.keys).distinct()
        return ids.map { id -> BudgetLine(cats[id]?.name ?: "Other", Money(budgets.firstOrNull { it.categoryId == id }?.amountPaise ?: 0), actual[id] ?: Money.ZERO, id) }
    }

    private suspend fun budget(pf: ProjectFinance, projectId: Long): List<ReportSection> {
        val lines = budgetLines(pf, projectId)
        return listOf(
            ReportSection.KeyValues("Overall", listOf("Project budget" to pf.summary.budget.f(), "Recorded cost" to pf.summary.totalCost.f(),
                "Remaining" to pf.summary.budgetRemaining.f(), "Used" to "${pf.summary.budgetUsedPercent}%")),
            ReportSection.Table("By category", listOf("Category", "Budget", "Actual", "Variance", "Used"),
                lines.map { listOf(it.label, it.budget.f(), it.actual.f(), it.variance.f(), if (it.budget.isPositive) "${it.usedPercent}%" else "—") }, numeric = setOf(1, 2, 3, 4)),
        )
    }

    /**
     * Account statement. Every line follows the financial engine, so over all dates the line totals equal the account's
     * total cost and total paid: wages come from the engine's attendance facts (contract-covered days and non-wage accounts
     * add nothing; hourly shifts use their hours), only approved extras count, deductions reduce cost, refunds are negative
     * payments, and reversed or deleted payments are listed but not counted.
     */
    private fun statement(pf: ProjectFinance, range: DateRange, accountId: Long): List<ReportSection> {
        val facts = finance.attendanceFacts(pf)
        return pf.workAccounts.filter { accountId == 0L || it.first.id == accountId }.flatMap { (a, s) ->
            val lines = mutableListOf<StatementLine>()
            val wageBased = a.pricing == PricingMethod.DAILY_WAGE || a.pricing == PricingMethod.HOURLY
            if (!wageBased && range == DateRange.ALL) lines += StatementLine(null, "Base cost (${a.pricing.label})", s.baseCost, null)
            facts.filter { it.accountId == a.id && range.contains(it.epochDay) }.groupBy { it.epochDay }.forEach { (d, l) ->
                val label = "Attendance (${l.size} worker${if (l.size > 1) "s" else ""})"
                when {
                    !wageBased -> lines += StatementLine(d, "$label (no wage: ${a.pricing.label.lowercase()} pricing)", null, null)
                    l.all { it.line.includedInContract } -> lines += StatementLine(d, "$label (in contract)", null, null)
                    else -> lines += StatementLine(d, label, l.fold(Money.ZERO) { acc, x -> acc + x.wage }, null)
                }
            }
            pf.ledger.extras.filter { it.workAccountId == a.id && range.contains(it.epochDay) }.forEach {
                lines += if (it.approved) StatementLine(it.epochDay, "Extra: ${it.title}", Money(it.amountPaise), null)
                else StatementLine(it.epochDay, "Extra: ${it.title} (not approved, not counted)", null, null)
            }
            pf.ledger.adjustments.filter { it.workAccountId == a.id && it.kind != AdjustmentKind.RETENTION && range.contains(it.epochDay) }.forEach { adj ->
                val amount = Money(adj.amountPaise)
                lines += StatementLine(adj.epochDay, "${adj.kind.label}${if (adj.reason.isNotBlank()) ": ${adj.reason}" else ""}", if (adj.kind.reducesCost) -amount else amount, null)
            }
            val payments = pf.ledger.payments.filter { it.workAccountId == a.id }
            val counted = FinancialEngine.effectivePayments(payments.map(FinanceRepository::line)).map { it.id }.toSet()
            payments.filter { range.contains(it.epochDay) }.forEach { p ->
                val base = "${p.type.label} · ${p.mode.label}" + (if (p.verification.name == "UNVERIFIED") " (unverified)" else "")
                val amount = Money(p.amountPaise)
                lines += when {
                    p.deletedAt != null -> StatementLine(p.epochDay, "$base (deleted, not counted)", null, null)
                    p.type == PaymentType.REVERSAL -> StatementLine(p.epochDay, "$base (cancels an earlier payment, not counted)", null, null)
                    p.id !in counted -> StatementLine(p.epochDay, "$base (reversed, not counted)", null, null)
                    p.type == PaymentType.REFUND -> StatementLine(p.epochDay, base, null, -amount)
                    else -> StatementLine(p.epochDay, base, null, amount)
                }
            }
            val sorted = lines.sortedWith(compareBy(nullsFirst(naturalOrder<Long>())) { it.day })
            val costTotal = sorted.fold(Money.ZERO) { acc, l -> acc + (l.cost ?: Money.ZERO) }
            val paidTotal = sorted.fold(Money.ZERO) { acc, l -> acc + (l.paid ?: Money.ZERO) }
            listOf(
                ReportSection.KeyValues("${a.code} — ${a.name}", listOf("Pricing" to a.pricing.label, "Base cost" to s.baseCost.f(), "Extras" to s.extras.f(),
                    "Deductions" to s.deductions.f(), "Total cost" to s.totalCost.f(), "Total paid" to s.totalPaid.f(),
                    (if (s.overpayment.isPositive) "Possible overpayment" else "Outstanding") to (if (s.overpayment.isPositive) s.overpayment else s.outstanding).f(),
                    "Status" to s.status.label), highlight = setOf(4, 6)),
                ReportSection.Table("${a.code} — ledger lines", listOf("Date", "Entry", "Cost", "Paid"),
                    sorted.map { l -> listOf(l.day?.let(IndianFormat::date) ?: "—", l.entry, l.cost?.f() ?: "", l.paid?.f() ?: "") },
                    numeric = setOf(2, 3), totals = listOf(if (range == DateRange.ALL) "Total" else "Total (period)", "", costTotal.f(), paidTotal.f())),
            )
        }
    }

    /**
     * Attendance & payroll (also the muster roll exported from screen 070). Wages come from the engine's attendance lines,
     * so contract-covered days add no wage; payments follow the engine's rules (reversed, deleted and refunded amounts excluded).
     */
    private suspend fun payroll(pf: ProjectFinance, range: DateRange): List<ReportSection> {
        val workers = workforce.observeWorkers().first().associateBy { it.id }
        val accounts = pf.ledger.accounts.associateBy { it.id }
        val facts = finance.attendanceFacts(pf).filter { range.contains(it.epochDay) }
        val payments = FinanceRepository.workerPayments(pf).filter { range.contains(it.line.epochDay) }
        val ids = (facts.map { it.workerId } + payments.map { it.workerId }).distinct().sortedBy { workers[it]?.name ?: "" }
        val rows = ids.map { wid ->
            val f = facts.filter { it.workerId == wid }
            val w = workers[wid]
            listOf(w?.name ?: "Worker $wid", w?.kind?.label ?: "", IndianFormat.quantity(WorkforceMath.loggedDays(f)),
                IndianFormat.quantity(f.fold(BigDecimal.ZERO) { a, x -> a + x.line.overtimeHours }), WorkforceMath.wages(f).f(),
                WorkforceMath.paid(payments.filter { it.workerId == wid }.map { it.line }).f())
        }
        fun shift(x: com.buildledger.core.finance.AttendanceFact): String = when {
            !x.present -> "Absent"
            x.line.hours.signum() > 0 -> "${IndianFormat.quantity(x.line.hours)} h"
            else -> "${IndianFormat.quantity(x.fraction)} d"
        }
        val shifts = facts.sortedWith(compareBy({ it.epochDay }, { workers[it.workerId]?.name ?: "" })).map { x ->
            listOf(IndianFormat.date(x.epochDay), workers[x.workerId]?.name ?: "Worker ${x.workerId}", accounts[x.accountId]?.code ?: "",
                shift(x), if (x.line.overtimeHours.signum() > 0) IndianFormat.quantity(x.line.overtimeHours) else "",
                if (x.line.includedInContract) "In contract" else x.wage.f())
        }
        return listOf(
            ReportSection.KeyValues("Summary", listOf(
                "Workers" to ids.size.toString(),
                "Man-days logged" to IndianFormat.quantity(WorkforceMath.loggedDays(facts)),
                "Wages from attendance" to WorkforceMath.wages(facts).f(),
                "Paid to workers directly" to WorkforceMath.paid(payments.map { it.line }).f(),
            ), highlight = setOf(2)),
            ReportSection.Table("Workers", listOf("Worker", "Role", "Days", "OT hrs", "Wages", "Paid direct"), rows, numeric = setOf(2, 3, 4, 5)),
            ReportSection.Table("Daily shifts", listOf("Date", "Worker", "Account", "Shift", "OT hrs", "Wage"), shifts, numeric = setOf(4, 5)),
            ReportSection.Paragraph("Note", "Wages use the rate captured on each attendance day. Days covered by a contract, and attendance on fixed or " +
                "area-based accounts, are shown but add no wage. Account balances in the project summary are authoritative; " +
                "\"Paid direct\" only counts payments recorded against the worker."),
        )
    }

    private suspend fun materialsReport(projectId: Long, pf: ProjectFinance): List<ReportSection> {
        val stock = materials.observeStock(projectId).first(); val bought = Bought.of(materials.observeMaterials(projectId).first(), pf.ledger.purchaseItems, pf.ledger.purchases, materials.observeProjectMovements(projectId).first())
        val billed = pf.supplierAccounts.sumOfMoney { it.second.totalCost }; val transport = billed - bought.sumOfMoney { it.amount }; val works = pf.ledger.accounts.associate { it.id to it.name }
        return listOf(ReportSection.KeyValues("Summary", listOfNotNull("Material cost" to billed.f(), if (transport.isPositive) "Of it transport and tax" to transport.f() else null, "Paid to suppliers" to pf.supplierAccounts.sumOfMoney { it.second.totalPaid }.f(), "Still to pay" to pf.supplierAccounts.sumOfMoney { it.second.outstanding }.f()), highlight = setOf(0)),
            ReportSection.Table("What was bought", listOf("Material", "For", "Quantity", "Rate", "Amount"), bought.map { b -> listOf(b.material.name, b.works.mapNotNull(works::get).joinToString().ifEmpty { "Store" }, "${IndianFormat.quantity(b.quantity)} ${b.material.unit}", b.rate.f(), b.amount.f()) }, numeric = setOf(2, 3, 4)),
            ReportSection.Table("Stock", listOf("Material", "Received", "Used", "Damaged", "In stock", "Wastage"),
            stock.map { s -> listOf("${s.material.name} (${s.material.unit})", IndianFormat.quantity(s.received), IndianFormat.quantity(s.consumed),
                IndianFormat.quantity(s.damaged), IndianFormat.quantity(s.stock) + if (s.isLow) " (low)" else "", "${s.wastagePercent.toPlainString()}%") },
            numeric = setOf(1, 2, 3, 4, 5)))
    }

    private fun audit(pf: ProjectFinance): List<ReportSection> {
        val accounts = pf.ledger.accounts.associateBy { it.id }
        val issues = pf.ledger.issues
        return listOf(
            ReportSection.KeyValues("Summary", listOf("Unverified overpayment" to pf.summary.unverifiedOverpayment.f(),
                "Open issues" to issues.count { it.status == ReconciliationStatus.OPEN }.toString(),
                "Resolved / verified" to issues.count { it.status != ReconciliationStatus.OPEN }.toString())),
            ReportSection.Table("Issues", listOf("Account", "Type", "Amount", "Status", "Note"),
                issues.map { i -> listOf(accounts[i.workAccountId]?.let { "${it.code} — ${it.name}" } ?: "—", i.type.label, i.amountPaise.f(), i.status.label, i.resolutionNote.ifBlank { i.description }) },
                numeric = setOf(2)),
        )
    }

    private fun perSqft(pf: ProjectFinance): List<ReportSection> {
        val area = pf.ledger.project?.builtUpAreaSqFt
        val rows = mutableListOf("Total recorded cost" to pf.summary.totalCost.f(), "Built-up area" to (area?.let { IndianFormat.quantity(it) + " sq ft" } ?: "Not set"))
        if (area != null && area.signum() > 0) {
            rows += "Cost per sq ft" to Money.ofRupees(pf.summary.totalCost.toRupees().divide(area, 2, java.math.RoundingMode.HALF_UP)).f()
            if (pf.summary.budget.isPositive) rows += "Budget per sq ft" to Money.ofRupees(pf.summary.budget.toRupees().divide(area, 2, java.math.RoundingMode.HALF_UP)).f()
        }
        return listOf(ReportSection.KeyValues("Cost per square foot", rows, highlight = setOf(2)))
    }

    private fun settlement(pf: ProjectFinance): List<ReportSection> {
        val contracts = pf.ledger.contracts
        return listOf(ReportSection.Table("Contracts", listOf("Contract", "Value", "Extras", "Paid", "Balance", "Status"),
            contracts.map { c ->
                val s = c.workAccountId?.let(pf::account)
                listOf(c.title, c.amountPaise.f(), (s?.extras ?: Money.ZERO).f(), (s?.totalPaid ?: Money.ZERO).f(), (s?.balance ?: Money(c.amountPaise)).f(), c.status.label)
            }, numeric = setOf(1, 2, 3, 4)))
    }

    private fun outstanding(pf: ProjectFinance): List<ReportSection> = listOf(
        ReportSection.Table("Accounts with dues", listOf("Account", "Cost", "Paid", "Due"),
            (pf.workAccounts.map { "${it.first.code} — ${it.first.name}" to it.second } + pf.supplierAccounts.map { "Supplier — ${it.first.name}" to it.second })
                .filter { it.second.outstanding.isPositive }.sortedByDescending { it.second.outstanding }
                .map { (n, s) -> listOf(n, s.totalCost.f(), s.totalPaid.f(), s.outstanding.f()) },
            numeric = setOf(1, 2, 3), totals = listOf("Gross dues", "", "", pf.summary.grossDues.f())),
    )
}

package com.buildledger.core.data.repo

import com.buildledger.core.common.DefaultDispatcher
import com.buildledger.core.database.dao.LedgerDao
import com.buildledger.core.database.dao.MaterialDao
import com.buildledger.core.database.dao.ProjectDao
import com.buildledger.core.database.dao.SiteDao
import com.buildledger.core.database.dao.WorkforceDao
import com.buildledger.core.database.entity.AdditionalWorkEntity
import com.buildledger.core.database.entity.AdjustmentEntity
import com.buildledger.core.database.entity.AttendanceEntity
import com.buildledger.core.database.entity.ContractEntity
import com.buildledger.core.database.entity.ContractMilestoneEntity
import com.buildledger.core.database.entity.ExpenseEntity
import com.buildledger.core.database.entity.MeasurementEntity
import com.buildledger.core.database.entity.MeasurementSectionEntity
import com.buildledger.core.database.entity.PaymentEntity
import com.buildledger.core.database.entity.ProjectEntity
import com.buildledger.core.database.entity.PurchaseEntity
import com.buildledger.core.database.entity.PurchaseItemEntity
import com.buildledger.core.database.entity.ReconciliationIssueEntity
import com.buildledger.core.database.entity.SupplierEntity
import com.buildledger.core.database.entity.WorkAccountEntity
import com.buildledger.core.database.entity.kind
import com.buildledger.core.finance.AccountInputs
import com.buildledger.core.finance.AccountSummary
import com.buildledger.core.finance.AdjustmentLine
import com.buildledger.core.finance.AllocationMath
import com.buildledger.core.finance.AttendanceFact
import com.buildledger.core.finance.AttendanceLine
import com.buildledger.core.finance.ExtraLine
import com.buildledger.core.finance.FinancialEngine
import com.buildledger.core.finance.MeasurementMath
import com.buildledger.core.finance.MilestoneLine
import com.buildledger.core.finance.PaymentLine
import com.buildledger.core.finance.ProjectSummary
import com.buildledger.core.finance.Recipient
import com.buildledger.core.finance.SupplierAccounts
import com.buildledger.core.finance.WorkerPayment
import com.buildledger.core.finance.WorkforceMath
import com.buildledger.core.model.ContractStatus
import com.buildledger.core.model.ContractType
import com.buildledger.core.model.Money
import com.buildledger.core.model.PricingMethod
import com.buildledger.core.model.PurchaseStatus
import com.buildledger.core.model.ReconciliationStatus
import com.buildledger.core.model.ReconciliationType
import com.buildledger.core.model.WorkerKind
import com.buildledger.core.model.WorkerRole
import com.buildledger.core.model.sumOfMoney
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import java.math.BigDecimal
import javax.inject.Inject
import javax.inject.Singleton

/** Raw records for one project, loaded reactively. */
data class ProjectLedger(
    val project: ProjectEntity?,
    val accounts: List<WorkAccountEntity>,
    val attendance: List<AttendanceEntity>,
    val payments: List<PaymentEntity>,
    val extras: List<AdditionalWorkEntity>,
    val adjustments: List<AdjustmentEntity>,
    val measurements: List<MeasurementEntity>,
    val sections: List<MeasurementSectionEntity>,
    val contracts: List<ContractEntity>,
    val milestones: List<ContractMilestoneEntity>,
    val issues: List<ReconciliationIssueEntity>,
    val expenses: List<ExpenseEntity>,
    val purchases: List<PurchaseEntity>,
    val purchaseItems: List<PurchaseItemEntity>,
    val suppliers: List<SupplierEntity>,
    /** What each worker does, the names the user typed included. */
    val kinds: Map<Long, WorkerKind>,
    val retentionReleases: List<com.buildledger.core.database.entity.RetentionReleaseEntity> = emptyList(),
    /** v5 append-only recipient allocations of this project's payments. */
    val allocations: List<com.buildledger.core.database.entity.PaymentRecipientAllocationEntity> = emptyList(),
) {
    val allocationEntries: List<com.buildledger.core.finance.AllocationEntry> by lazy { allocations.map(AllocationRepository::entry) }
    /** Who has how much of each payment now; payments nobody got anything of aren't in it. */
    val received: Map<Long, Map<Recipient, Money>> by lazy { allocationEntries.groupBy { it.paymentId }.mapValues { (id, l) -> AllocationMath.current(l, id) }.filterValues { it.isNotEmpty() } }
}

/** Financial view of a project: per-account summaries (work, supplier, expenses) and the project totals. */
data class ProjectFinance(
    val ledger: ProjectLedger,
    val workAccounts: List<Pair<WorkAccountEntity, AccountSummary>>,
    val supplierAccounts: List<Pair<SupplierEntity, AccountSummary>>,
    val expenseAccount: AccountSummary?,
    val summary: ProjectSummary,
) {
    fun account(id: Long): AccountSummary? = workAccounts.firstOrNull { it.first.id == id }?.second
    /** Accounts not archived — for operational lists (dashboard, work list). Totals always use [workAccounts]. */
    val activeWorkAccounts: List<Pair<WorkAccountEntity, AccountSummary>> get() = workAccounts.filter { it.first.archivedAt == null }
    val archivedWorkAccounts: List<Pair<WorkAccountEntity, AccountSummary>> get() = workAccounts.filter { it.first.archivedAt != null }
    fun supplier(id: Long): AccountSummary? = supplierAccounts.firstOrNull { it.first.id == id }?.second
}

/**
 * Builds [AccountInputs] from database records and runs the [FinancialEngine]. Every total shown in the UI
 * comes from here; nothing is stored as an editable total.
 */
@Singleton
class FinanceRepository @Inject constructor(
    private val projects: ProjectDao,
    private val workforce: WorkforceDao,
    private val ledger: LedgerDao,
    private val materials: MaterialDao,
    private val site: SiteDao,
    private val retention: com.buildledger.core.database.dao.RetentionDao,
    private val allocation: com.buildledger.core.database.dao.AllocationDao,
    @DefaultDispatcher private val compute: CoroutineDispatcher,
) {
    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeLedger(projectId: Long): Flow<ProjectLedger> {
        val flows: List<Flow<Any?>> = listOf(
            projects.observe(projectId),
            // Archived accounts stay in the ledger: archiving hides an account from day-to-day lists only.
            projects.observeAllProjectAccounts(projectId),
            workforce.observeProject(projectId),
            ledger.observeProjectPayments(projectId),
            ledger.observeProjectExtras(projectId),
            ledger.observeProjectAdjustments(projectId),
            site.observeMeasurements(projectId),
            site.observeProjectSections(projectId),
            ledger.observeContracts(projectId),
            ledger.observeProjectMilestones(projectId),
            ledger.observeIssues(projectId),
            ledger.observeExpenses(projectId),
            materials.observePurchases(projectId),
            materials.observeProjectItems(projectId),
            materials.observeSuppliers(),
            workforce.observeWorkers(),
            retention.observeProjectReleases(projectId),
            allocation.observeProject(projectId),
        )
        @Suppress("UNCHECKED_CAST")
        return combine(flows) { a ->
            ProjectLedger(
                project = a[0] as ProjectEntity?,
                accounts = a[1] as List<WorkAccountEntity>,
                attendance = a[2] as List<AttendanceEntity>,
                payments = a[3] as List<PaymentEntity>,
                extras = a[4] as List<AdditionalWorkEntity>,
                adjustments = a[5] as List<AdjustmentEntity>,
                measurements = a[6] as List<MeasurementEntity>,
                sections = a[7] as List<MeasurementSectionEntity>,
                contracts = a[8] as List<ContractEntity>,
                milestones = a[9] as List<ContractMilestoneEntity>,
                issues = a[10] as List<ReconciliationIssueEntity>,
                expenses = a[11] as List<ExpenseEntity>,
                purchases = a[12] as List<PurchaseEntity>,
                purchaseItems = a[13] as List<PurchaseItemEntity>,
                suppliers = a[14] as List<SupplierEntity>,
                kinds = (a[15] as List<com.buildledger.core.database.entity.WorkerEntity>).associate { it.id to it.kind },
                retentionReleases = a[16] as List<com.buildledger.core.database.entity.RetentionReleaseEntity>,
                allocations = a[17] as List<com.buildledger.core.database.entity.PaymentRecipientAllocationEntity>,
            )
        }
    }

    fun observeFinance(projectId: Long): Flow<ProjectFinance> =
        if (projectId <= 0) flowOf(empty())
        else observeLedger(projectId).map(::compute).distinctUntilChanged().flowOn(compute)

    fun observeAccount(projectId: Long, accountId: Long): Flow<AccountSummary?> =
        observeFinance(projectId).map { it.account(accountId) }.distinctUntilChanged()

    fun compute(l: ProjectLedger): ProjectFinance {
        val work = l.accounts.map { it to FinancialEngine.summarize(inputsFor(it, l)) }
        val suppliers = l.suppliers.mapNotNull { s ->
            val purchases = l.purchases.filter { it.supplierId == s.id }
            val pays = l.payments.filter { it.supplierId == s.id }
            if (purchases.isEmpty() && pays.isEmpty()) null
            else s to FinancialEngine.summarize(SupplierAccounts.inputs(s.id, s.name, purchases.filter(::countsAsCost).map { purchaseTotal(it, l.purchaseItems) }, pays.map(::line)))
        }
        // Expenses linked to a purchase are informational only (the purchase already counts as cost).
        val standalone = l.expenses.filter { it.linkedPurchaseId == null }
        val expenseAccount = if (standalone.isEmpty()) null else {
            val cost = standalone.fold(Money.ZERO) { a, e -> a + Money(e.amountPaise) }
            val paid = standalone.fold(Money.ZERO) { a, e -> a + Money(e.paidPaise) }
            FinancialEngine.summarize(AccountInputs(-1, "Site expenses", PricingMethod.FIXED, contractAmount = cost,
                payments = listOf(PaymentLine(-1, com.buildledger.core.model.PaymentType.PAYMENT, paid, 0))))
        }
        val all = work.map { it.second } + suppliers.map { it.second } + listOfNotNull(expenseAccount)
        return ProjectFinance(l, work, suppliers, expenseAccount, FinancialEngine.summarizeProject(all, Money(l.project?.budgetPaise ?: 0)))
    }

    fun inputsFor(a: WorkAccountEntity, l: ProjectLedger): AccountInputs {
        val contract = l.contracts.firstOrNull { it.workAccountId == a.id && it.status != ContractStatus.DRAFT }
        val coveredByContract = contract != null && contract.coversLabourAttendance &&
            (a.pricing == PricingMethod.FIXED || a.pricing == PricingMethod.MILESTONE)
        val measured = l.measurements.filter { it.workAccountId == a.id && it.verified }.fold(BigDecimal.ZERO) { acc, m ->
            acc + MeasurementMath.total(l.sections.filter { it.measurementId == m.id }.map(::section))
        }
        // What a person decided. A finding that went away by itself is no decision.
        val decided = l.issues.filter { it.workAccountId == a.id && it.type == ReconciliationType.OVERPAYMENT && it.status != ReconciliationStatus.OPEN && !it.wentByItself }.maxByOrNull { it.amountPaise }
        return AccountInputs(
            accountId = a.id,
            name = a.name,
            pricing = a.pricing,
            unitRate = Money(a.unitRatePaise),
            measuredQuantity = measured,
            contractAmount = contract?.takeIf { it.type != ContractType.MILESTONE }?.let { Money(it.amountPaise) } ?: Money(a.contractAmountPaise),
            milestones = contract?.takeIf { it.type == ContractType.MILESTONE }?.let { c ->
                l.milestones.filter { it.contractId == c.id }.map { MilestoneLine(it.id, it.title, Money(it.amountPaise), it.completedEpochDay != null) }
            } ?: emptyList(),
            attendance = l.attendance.filter { it.workAccountId == a.id }.map { att ->
                val kind = l.kinds[att.workerId]
                AttendanceLine(
                    workerId = att.workerId, role = kind?.role ?: WorkerRole.LABOUR, trade = kind?.own.orEmpty(), fraction = att.fraction,
                    basis = att.wageBasis, hours = att.hours, overtimeHours = att.overtimeHours,
                    dailyRate = Money(att.dailyRatePaise), hourlyRate = Money(att.hourlyRatePaise),
                    overtimeRatePerHour = Money(att.overtimeRatePerHourPaise),
                    includedInContract = att.includedInContract || coveredByContract,
                )
            },
            extras = l.extras.filter { it.workAccountId == a.id }.map { ExtraLine(it.title, Money(it.amountPaise), it.approved) },
            adjustments = l.adjustments.filter { it.workAccountId == a.id && it.kind != com.buildledger.core.model.AdjustmentKind.RETENTION }.map { AdjustmentLine(it.kind, Money(it.amountPaise)) },
            holdbacks = l.adjustments.filter { it.workAccountId == a.id && it.kind == com.buildledger.core.model.AdjustmentKind.RETENTION }
                .map { com.buildledger.core.finance.Holdback(it.id, Money(it.amountPaise), it.contractId, it.milestoneId) },
            releases = l.retentionReleases.filter { it.workAccountId == a.id }.map(RetentionRepository::line),
            payments = l.payments.filter { it.workAccountId == a.id }.map { line(it).copy(person = person(it, l.received[it.id])) },
            overpaymentReview = decided?.status ?: ReconciliationStatus.OPEN,
            overpaymentDecided = decided?.let { Money(it.amountPaise) },
        )
    }

    /**
     * Every attendance record of the project paired with the engine's line for it (same contract coverage and rates the
     * account totals use). Workforce screens (041–070) derive worker figures from these.
     */
    fun attendanceFacts(pf: ProjectFinance): List<AttendanceFact> = pf.ledger.accounts.flatMap { facts(it, pf.ledger, inputsFor(it, pf.ledger)) }

    /** The same for one work whose [input] is known already. */
    fun facts(a: WorkAccountEntity, l: ProjectLedger, input: AccountInputs): List<AttendanceFact> =
        l.attendance.filter { it.workAccountId == a.id }.zip(input.attendance) { e, line -> AttendanceFact(e.id, a.id, e.epochDay, line) }

    companion object {
        /**
         * Worker-level payments, from explicit allocations only (v5): one line per (payment, worker) with the allocated
         * amount. Account-level payments are never spread across workers. Lines of deleted / reversed payments are
         * marked deleted so [WorkforceMath.paid] ignores them.
         */
        fun workerPayments(pf: ProjectFinance): List<WorkerPayment> =
            com.buildledger.core.finance.AllocationMath.workerPayments(pf.ledger.payments.map { line(it) to it.workAccountId }, pf.ledger.allocationEntries)

        /** Payment lines allocated to one recipient (worker or contractor), same rules as [workerPayments]. */
        fun recipientLines(pf: ProjectFinance, r: com.buildledger.core.finance.Recipient, accountId: Long? = null, onlyUnlinked: Boolean = false): List<PaymentLine> {
            val pays = pf.ledger.payments.filter { (accountId == null || it.workAccountId == accountId) && (!onlyUnlinked || it.workAccountId == null) }
            val ids = pays.map { it.id }.toSet()
            // Reversal rows must stay in the input so the payments they cancel are recognised as no longer counting.
            val lines = pf.ledger.payments.filter { it.id in ids || it.reversesPaymentId in ids }.map(::line)
            return com.buildledger.core.finance.AllocationMath.recipientLines(r, lines, pf.ledger.allocationEntries.filter { it.paymentId in ids })
        }

        /** Payments with the amount allocated to [r] (history screens), newest first. */
        fun recipientPayments(pf: ProjectFinance, r: com.buildledger.core.finance.Recipient): List<Pair<PaymentEntity, Money>> {
            val amounts = pf.ledger.allocationEntries.filter { it.recipient == r }.groupBy { it.paymentId }.mapValues { (_, l) -> l.fold(Money.ZERO) { a, e -> a + e.delta } }
            return pf.ledger.payments.mapNotNull { p -> amounts[p.id]?.takeIf { !it.isZero }?.let { p to it } }
                .sortedWith(compareByDescending<Pair<PaymentEntity, Money>> { it.first.epochDay }.thenByDescending { it.first.id })
        }

        /** Allocated vs unallocated payments of one work account (allocated + unallocated == the account's net paid). */
        fun allocationBalance(pf: ProjectFinance, accountId: Long): com.buildledger.core.finance.AllocationBalance {
            val ids = pf.ledger.payments.filter { it.workAccountId == accountId }.map { it.id }.toSet()
            return com.buildledger.core.finance.AllocationMath.balance(pf.ledger.payments.filter { it.id in ids }.map(::line), pf.ledger.allocationEntries.filter { it.paymentId in ids })
        }

        fun line(p: PaymentEntity) = PaymentLine(p.id, p.type, Money(p.amountPaise), p.epochDay, p.verification, p.reversesPaymentId, p.deletedAt != null, person(p))
        /** The one person who got a payment: all of it was given to them, or nothing was said and the payment names them. Null when it is shared or nobody is known. */
        fun person(p: PaymentEntity, received: Map<Recipient, Money>? = null): String? = (if (received.isNullOrEmpty()) AllocationRepository.direct(p) else AllocationMath.wholeTo(Money(p.amountPaise), received))?.key

        /**
         * Payments for these [accounts] that don't say, or not completely, which worker or contractor got them, with what is open of each. Newest first. Payments and
         * advances less returned money are the unallocated amount of [allocationBalance]. Below zero: two phones said it apart, and more is counted than was paid.
         */
        fun openPayments(pf: ProjectFinance, accounts: Set<Long>): List<Pair<PaymentEntity, Money>> {
            val mine = pf.ledger.payments.filter { it.workAccountId in accounts }
            val counted = FinancialEngine.effectivePayments(mine.map(::line)).filter { AllocationMath.allocatable(it.type) }.map { it.id }.toSet()
            return mine.filter { it.id in counted }.map { p -> p to Money(p.amountPaise) - pf.ledger.received[p.id].orEmpty().values.sumOfMoney { it } }.filter { !it.second.isZero }
                .sortedWith(compareByDescending<Pair<PaymentEntity, Money>> { it.first.epochDay }.thenByDescending { it.first.id })
        }
        fun section(s: MeasurementSectionEntity) = MeasurementMath.Section(s.length, s.breadth, s.height, s.count, s.isDeduction)
        fun countsAsCost(p: PurchaseEntity) = !p.isPurchaseOrder && p.status != PurchaseStatus.CANCELLED && p.status != PurchaseStatus.ORDERED
        fun purchaseTotal(p: PurchaseEntity, items: List<PurchaseItemEntity>): Money =
            items.filter { it.purchaseId == p.id }.fold(Money(p.transportPaise)) { acc, i -> acc + Money(i.ratePaise).times(i.quantity) }

        fun empty() = ProjectFinance(
            ProjectLedger(null, emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(),
                emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyMap()),
            emptyList(), emptyList(), null, FinancialEngine.summarizeProject(emptyList()),
        )
    }
}

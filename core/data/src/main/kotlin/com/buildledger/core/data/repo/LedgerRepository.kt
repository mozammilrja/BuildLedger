package com.buildledger.core.data.repo

import androidx.room.withTransaction
import com.buildledger.core.common.Outcome
import com.buildledger.core.common.TimeSource
import com.buildledger.core.data.sync.once
import com.buildledger.core.database.BuildLedgerDatabase
import com.buildledger.core.database.dao.LedgerDao
import com.buildledger.core.database.entity.AdditionalWorkEntity
import com.buildledger.core.database.entity.AdjustmentEntity
import com.buildledger.core.database.entity.AdvanceRecoveryEntity
import com.buildledger.core.database.entity.ChargeEntity
import com.buildledger.core.database.entity.ContractEntity
import com.buildledger.core.database.entity.ContractMilestoneEntity
import com.buildledger.core.database.entity.ExpenseEntity
import com.buildledger.core.database.entity.PaymentAllocationEntity
import com.buildledger.core.database.entity.PaymentEntity
import com.buildledger.core.database.entity.ReconciliationIssueEntity
import com.buildledger.core.finance.AllocationMath
import com.buildledger.core.finance.FinancialEngine
import com.buildledger.core.finance.Finding
import com.buildledger.core.finance.ReconciliationDetector
import com.buildledger.core.model.AuditAction
import com.buildledger.core.model.ContractStatus
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import com.buildledger.core.model.PaymentType
import com.buildledger.core.model.ReconciliationStatus
import com.buildledger.core.model.ReconciliationType
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

private const val NOT_THERE_ANY_MORE = "No longer detected after ledger changes"
private const val SAID_WHILE_SAVING = "You were asked while saving and chose to record both"

/** Closed because the ledger changed and there was nothing left to ask, not because somebody decided it. */
val ReconciliationIssueEntity.wentByItself: Boolean get() = status == ReconciliationStatus.RESOLVED && resolutionNote == NOT_THERE_ANY_MORE

@Singleton
class LedgerRepository @Inject constructor(
    private val db: BuildLedgerDatabase,
    private val dao: LedgerDao,
    private val finance: FinanceRepository,
    private val rec: Recorder,
    private val time: TimeSource,
) {
    fun observeProjectPayments(projectId: Long) = dao.observeProjectPayments(projectId)
    fun observeAllPayments() = dao.observeAllPayments()
    fun observeAccountPayments(accountId: Long) = dao.observeAccountPayments(accountId)
    fun observeSupplierPayments(supplierId: Long) = dao.observeSupplierPayments(supplierId)
    fun observeWorkerPayments(workerId: Long) = dao.observeWorkerPayments(workerId)
    fun observeContractorPayments(contractorId: Long) = dao.observeContractorPayments(contractorId)
    fun observePayment(id: Long) = dao.observePayment(id)
    suspend fun payment(id: Long) = dao.payment(id)
    fun observeRecoveries(paymentId: Long) = dao.observeRecoveries(paymentId)
    fun observeAllRecoveries() = dao.observeAllRecoveries()

    fun validatePayment(p: PaymentEntity, today: Long): Map<String, String> = buildMap {
        if (p.amountPaise <= 0) put("amount", "Enter an amount greater than ₹0")
        if (p.amountPaise > 10_000_000_000L) put("amount", "Amount is too large")
        if (p.workAccountId == null && p.supplierId == null) put("account", "Choose the account this payment belongs to")
        if (p.workAccountId != null && p.supplierId != null) put("account", "A payment can belong to only one account")
        if (p.epochDay > today) put("date", "Payment date can't be in the future")
        if (p.type == PaymentType.REVERSAL && p.reversesPaymentId == null) put("reverses", "Choose the payment to reverse")
    }

    /** Payments with the same amount on the same account within 7 days — shown as a warning before saving. */
    suspend fun similarPayments(p: PaymentEntity): List<PaymentEntity> { val b = personOf(p)
        return dao.similarPayments(p.workAccountId, p.supplierId, p.amountPaise, p.epochDay, ReconciliationDetector.DUPLICATE_WINDOW_DAYS, p.id)
            // The same wage for two workers isn't a payment entered twice.
            .filter { val a = personOf(it); a == null || b == null || a == b } }

    /** The one person who got [p], also when that was said later; null when it is shared or nobody is known. */
    suspend fun personOf(p: PaymentEntity): String? = FinanceRepository.person(p, AllocationMath.current(db.allocationDao().forPayment(p.id).map(AllocationRepository::entry), p.id))

    /** What the operation with this number recorded, if it was carried out. */
    suspend fun recorded(operationId: String): Long? = db.syncDao().operation(operationId)?.resultId

    /**
     * Records or edits a payment. Never changes any account's cost; re-runs discrepancy detection for the account.
     *
     * Allocations (v5): the worker or contractor chosen on the form is an explicit allocation of the full amount. On an
     * edit, if the payment still carries only that direct allocation it follows the edit (appended as a correction);
     * manual allocations are never changed silently — reducing the amount below them, or moving the payment to another
     * account, is refused until they are corrected.
     *
     * [asked]: the person saw that an equal payment is there already and recorded this one all the same. That is the decision the audit (079) would ask for, so it is kept there as one.
     */
    suspend fun savePayment(p: PaymentEntity, allocations: List<PaymentAllocationEntity> = emptyList(), detect: Boolean = true, operationId: String? = null, asked: Boolean = false): Outcome<Long> =
        db.once(operationId.takeIf { p.id == 0L }, "payment", time) { recordPayment(p, allocations, detect).also { r -> if (asked && detect && r is Outcome.Success) bothAreRight(p.workAccountId, r.value) } }

    private suspend fun bothAreRight(accountId: Long?, paymentId: Long) {
        val found = dao.accountIssues(accountId ?: return).filter { it.type == ReconciliationType.DUPLICATE_PAYMENT }
        found.filter { it.status == ReconciliationStatus.OPEN }.forEach { i ->
            val others = i.fingerprint.split(',').mapNotNull(String::toLongOrNull).let { if (paymentId in it) it - paymentId else return@forEach }
            // The question was about this payment. Two older ones that are equal too are a question of their own, unless that was answered.
            if (others.size == 1 || found.any { it.fingerprint == others.sorted().joinToString(",") && it.status != ReconciliationStatus.OPEN && !it.wentByItself }) resolveIssue(i.id, ReconciliationStatus.VERIFIED, SAID_WHILE_SAVING)
        }
    }

    private suspend fun recordPayment(p: PaymentEntity, allocations: List<PaymentAllocationEntity>, detect: Boolean): Outcome<Long> {
        val errors = validatePayment(p, time.today().toEpochDay())
        if (errors.isNotEmpty()) return Outcome.Invalid(errors)
        if (allocations.sumOf { it.amountPaise } > p.amountPaise) return Outcome.Invalid("allocation", "Allocations exceed the payment amount")
        val now = time.nowMillis()
        val result: Outcome<Long> = db.withTransaction {
            val adao = db.allocationDao()
            val old = if (p.id == 0L) null else dao.payment(p.id)
            val current = if (old == null) emptyMap() else AllocationMath.current(adao.forPayment(old.id).map(AllocationRepository::entry), old.id)
            val oldDirect = old?.let(AllocationRepository::direct)
            // The direct allocation follows the form for new payments, while it is still the only allocation, or when the
            // form names a different person on a payment whose allocations were all removed. Otherwise history stays as is.
            val followsForm = old == null || (oldDirect != null && current == mapOf(oldDirect to Money(old.amountPaise))) ||
                (current.isEmpty() && AllocationRepository.direct(p) != oldDirect)
            if (!followsForm && current.isNotEmpty()) {
                val allocated = current.values.fold(Money.ZERO) { a, m -> a + m }
                if (allocated > Money(p.amountPaise)) return@withTransaction Outcome.Invalid("amount",
                    "${IndianFormat.rupees(allocated)} of this payment is allocated to people. Correct the allocations before reducing the amount.")
                if (old!!.workAccountId != p.workAccountId) return@withTransaction Outcome.Invalid("account", "This payment has allocations. Correct them before moving it to another account.")
                if (!AllocationMath.allocatable(p.type)) return@withTransaction Outcome.Invalid("type", "This payment has allocations. Remove them before changing its type.")
            }
            val id = if (old == null) dao.insertPayment(p.copy(createdAt = now, updatedAt = now))
            else { dao.updatePayment(p.copy(updatedAt = now)); p.id }
            if (followsForm) {
                val saved = p.copy(id = id)
                val want = AllocationRepository.direct(saved)?.takeIf { AllocationMath.allocatable(p.type) }?.let { mapOf(it to Money(p.amountPaise)) } ?: emptyMap()
                val changes = (current.keys + want.keys).mapNotNull { r ->
                    val cur = current[r] ?: Money.ZERO; val t = want[r] ?: Money.ZERO
                    if (cur == t) null else Triple(r, t - cur, t)
                }
                if (changes.isNotEmpty()) adao.insert(changes.map { (r, d, t) ->
                    AllocationRepository.row(saved, r, d, t, if (old == null) "payment-$id" else "edit-$id-$now", if (old == null) "" else "Payment edited", now)
                })
            }
            dao.clearAllocations(id)
            if (allocations.isNotEmpty()) dao.insertAllocations(allocations.map { it.copy(id = 0, paymentId = id) })
            rec.audit(p.projectId, Recorder.PAYMENT, id, if (p.id == 0L) AuditAction.CREATE else AuditAction.UPDATE,
                "${p.type.label} ${IndianFormat.rupees(Money(p.amountPaise))} ${if (p.id == 0L) "recorded" else "edited"}",
                "${p.mode.label} · ${IndianFormat.date(p.epochDay)} · ${p.reference}")
            rec.index(Recorder.PAYMENT, id, p.projectId, "${p.type.label} ${IndianFormat.rupees(Money(p.amountPaise))}", p.payeeName, "${p.reference} ${p.notes}")
            Outcome.Success(id)
        }
        if (result is Outcome.Success && detect) p.workAccountId?.let { detectDiscrepancies(p.projectId, it) }
        return result
    }

    private class Rollback(val outcome: Outcome<Long>) : RuntimeException()

    /**
     * Records [payment] and [advance] atomically (089 "record excess as advance"): both are saved or neither is.
     * Returns the payment's id. Discrepancy detection runs once, after the transaction.
     */
    suspend fun savePaymentWithAdvance(payment: PaymentEntity, advance: PaymentEntity, operationId: String? = null): Outcome<Long> =
        db.once(operationId.takeIf { payment.id == 0L }, "payment-with-advance", time) { recordPaymentWithAdvance(payment, advance) }

    private suspend fun recordPaymentWithAdvance(payment: PaymentEntity, advance: PaymentEntity): Outcome<Long> {
        val r = try {
            db.withTransaction {
                val a = savePayment(payment, detect = false); if (a !is Outcome.Success) throw Rollback(a)
                val b = savePayment(advance.copy(id = 0), detect = false); if (b !is Outcome.Success) throw Rollback(b)
                a
            }
        } catch (e: Rollback) { e.outcome }
        if (r is Outcome.Success) payment.workAccountId?.let { detectDiscrepancies(payment.projectId, it) }
        return r
    }

    /** Soft-deletes a payment: kept on record (and in history) but no longer counted. */
    suspend fun deletePayment(id: Long, reason: String) {
        val p = dao.payment(id) ?: return
        db.withTransaction {
            dao.updatePayment(p.copy(deletedAt = time.nowMillis(), deleteReason = reason, updatedAt = time.nowMillis()))
            rec.audit(p.projectId, Recorder.PAYMENT, id, AuditAction.DELETE, "Payment ${IndianFormat.rupees(Money(p.amountPaise))} deleted", reason)
        }
        p.workAccountId?.let { detectDiscrepancies(p.projectId, it) }
    }

    /** Cancels a payment with a linked reversal entry (bounced cheque, wrong account), preserving the original. */
    suspend fun reversePayment(id: Long, reason: String): Outcome<Long> {
        val p = dao.payment(id) ?: return Outcome.Failure("Payment not found")
        if (p.type == PaymentType.REVERSAL) return Outcome.Invalid("type", "A reversal can't be reversed")
        return savePayment(p.copy(id = 0, type = PaymentType.REVERSAL, reversesPaymentId = p.id, epochDay = time.today().toEpochDay(),
            notes = reason, reference = "Reversal of #${p.id}", verification = com.buildledger.core.model.VerificationStatus.VERIFIED,
            createdAt = 0, updatedAt = 0, deletedAt = null))
    }

    suspend fun setVerification(id: Long, status: com.buildledger.core.model.VerificationStatus) {
        val p = dao.payment(id) ?: return
        db.withTransaction {
            dao.updatePayment(p.copy(verification = status, updatedAt = time.nowMillis()))
            rec.audit(p.projectId, Recorder.PAYMENT, id, AuditAction.VERIFY, "Payment marked ${status.label.lowercase()}")
        }
    }

    suspend fun recordRecovery(advanceId: Long, amountPaise: Long, epochDay: Long, note: String): Outcome<Long> {
        val adv = dao.payment(advanceId) ?: return Outcome.Failure("Advance not found")
        if (amountPaise <= 0) return Outcome.Invalid("amount", "Enter an amount greater than ₹0")
        val recovered = dao.observeRecoveries(advanceId).first().sumOf { it.amountPaise }
        if (recovered + amountPaise > adv.amountPaise) return Outcome.Invalid("amount", "Recovery exceeds the open advance of ${IndianFormat.rupees(Money(adv.amountPaise - recovered))}")
        return Outcome.Success(dao.insertRecovery(AdvanceRecoveryEntity(advancePaymentId = advanceId, amountPaise = amountPaise, epochDay = epochDay, note = note, createdAt = time.nowMillis())))
    }

    // Reconciliation
    fun observeIssues(projectId: Long) = dao.observeIssues(projectId)
    fun observeAccountIssues(accountId: Long) = dao.observeAccountIssues(accountId)

    /** Runs the detector for one account and records new findings. Existing findings keep their status and history. */
    suspend fun detectDiscrepancies(projectId: Long, accountId: Long) {
        val f = finance.observeLedger(projectId).first()
        val account = f.accounts.firstOrNull { it.id == accountId } ?: return
        val findings = ReconciliationDetector.detect(finance.inputsFor(account, f))
        val now = time.nowMillis()
        db.withTransaction {
            val existing = dao.accountIssues(accountId)
            fun mark(f: Finding) = if (f.type == com.buildledger.core.model.ReconciliationType.OVERPAYMENT) "overpayment" else f.paymentIds.sorted().joinToString(",")
            findings.forEach { finding ->
                val fingerprint = mark(finding)
                val current = existing.firstOrNull { it.type == finding.type && it.fingerprint == fingerprint }
                if (current == null) {
                    dao.insertIssue(ReconciliationIssueEntity(projectId = projectId, workAccountId = accountId, type = finding.type, amountPaise = finding.amount.paise,
                        description = finding.description, fingerprint = fingerprint, relatedPaymentIds = finding.paymentIds.joinToString(","), detectedAt = now))
                } else {
                    val seen = current.copy(amountPaise = finding.amount.paise, description = finding.description, relatedPaymentIds = finding.paymentIds.joinToString(","))
                    if (current.status == ReconciliationStatus.OPEN) { if (current.amountPaise != finding.amount.paise) dao.updateIssue(seen) }
                    // Resolved by itself before, and there again; or more is overpaid now than the owner has decided about. What a person decided stays decided otherwise, and is in the history in any case.
                    else if (current.wentByItself || finding.type == com.buildledger.core.model.ReconciliationType.OVERPAYMENT && finding.amount.paise > current.amountPaise)
                        dao.updateIssue(seen.copy(status = ReconciliationStatus.OPEN, detectedAt = now, resolvedAt = null, resolutionNote = ""))
                    // Part of it has gone since the decision: what comes back later is a new question.
                    else if (finding.type == com.buildledger.core.model.ReconciliationType.OVERPAYMENT && finding.amount.paise < current.amountPaise) dao.updateIssue(seen)
                }
            }
            // A finding that is no longer there is resolved automatically, with a note saying why: nothing is overpaid any more, or two equal payments turned out to be for two people.
            // The same for an overpayment that was decided about: the decision ends with it, and is kept in the history.
            existing.filter { (it.status == ReconciliationStatus.OPEN || it.type == com.buildledger.core.model.ReconciliationType.OVERPAYMENT && !it.wentByItself) && findings.none { f2 -> f2.type == it.type && mark(f2) == it.fingerprint } }.forEach {
                dao.updateIssue(it.copy(status = ReconciliationStatus.RESOLVED, resolvedAt = now, resolutionNote = NOT_THERE_ANY_MORE))
            }
        }
    }

    suspend fun resolveIssue(id: Long, status: ReconciliationStatus, note: String): Outcome<Unit> {
        val i = dao.issue(id) ?: return Outcome.Failure("Issue not found")
        if (note.isBlank() && status != ReconciliationStatus.OPEN) return Outcome.Invalid("note", "Add a note explaining the decision")
        // Decided is what is overpaid at this moment, not what it was when the finding was made: a day corrected in between changes it.
        val amount = i.workAccountId?.takeIf { i.type == com.buildledger.core.model.ReconciliationType.OVERPAYMENT }?.let { a -> finance.observeFinance(i.projectId).first().account(a)?.overpayment?.takeIf { it.isPositive } }?.paise ?: i.amountPaise
        db.withTransaction {
            dao.updateIssue(i.copy(status = status, amountPaise = amount, resolutionNote = note, resolvedAt = if (status == ReconciliationStatus.OPEN) null else time.nowMillis()))
            rec.audit(i.projectId, Recorder.RECONCILIATION, id, AuditAction.VERIFY, "${i.type.label}: ${status.label}", note)
        }
        return Outcome.Success(Unit)
    }

    // Extras, charges, adjustments
    fun observeExtras(accountId: Long) = dao.observeExtras(accountId)
    fun observeProjectExtras(projectId: Long) = dao.observeProjectExtras(projectId)
    fun observeCharges(accountId: Long) = dao.observeCharges(accountId)
    fun observeAdjustments(accountId: Long) = dao.observeAdjustments(accountId)

    suspend fun saveExtra(e: AdditionalWorkEntity, projectId: Long): Outcome<Long> {
        if (e.title.isBlank()) return Outcome.Invalid("title", "Describe the extra work")
        if (e.amountPaise <= 0) return Outcome.Invalid("amount", "Enter an amount greater than ₹0")
        return Outcome.Success(db.withTransaction {
            val id = if (e.id == 0L) dao.insertExtra(e.copy(createdAt = time.nowMillis())) else { dao.updateExtra(e); e.id }
            rec.audit(projectId, Recorder.ACCOUNT, e.workAccountId, AuditAction.UPDATE, "Extra work: ${e.title} ${IndianFormat.rupees(Money(e.amountPaise))}")
            id
        }).also { detectDiscrepancies(projectId, e.workAccountId) }
    }

    suspend fun deleteExtra(e: AdditionalWorkEntity, projectId: Long) {
        db.withTransaction {
            dao.deleteExtra(e)
            rec.audit(projectId, Recorder.ACCOUNT, e.workAccountId, AuditAction.DELETE, "Extra work deleted: ${e.title} ${IndianFormat.rupees(Money(e.amountPaise))}")
        }
        detectDiscrepancies(projectId, e.workAccountId)
    }

    suspend fun addCharge(c: ChargeEntity, projectId: Long): Outcome<Long> {
        if (c.amountPaise <= 0) return Outcome.Invalid("amount", "Enter an amount greater than ₹0")
        return Outcome.Success(dao.insertCharge(c.copy(createdAt = time.nowMillis()))).also { detectDiscrepancies(projectId, c.workAccountId) }
    }

    suspend fun saveAdjustment(a: AdjustmentEntity, projectId: Long): Outcome<Long> {
        if (a.amountPaise <= 0) return Outcome.Invalid("amount", "Enter an amount greater than ₹0")
        if (a.reason.isBlank()) return Outcome.Invalid("reason", "Add a reason")
        val summary = finance.observeAccount(projectId, a.workAccountId).first()
        if (a.kind.reducesCost && a.id == 0L && summary != null && Money(a.amountPaise) > summary.totalCost)
            return Outcome.Invalid("amount", "Deduction is more than the account's total cost")
        return Outcome.Success(db.withTransaction {
            val id = if (a.id == 0L) dao.insertAdjustment(a.copy(createdAt = time.nowMillis())) else { dao.updateAdjustment(a); a.id }
            rec.audit(projectId, Recorder.ACCOUNT, a.workAccountId, AuditAction.UPDATE, "${a.kind.label} ${IndianFormat.rupees(Money(a.amountPaise))}", a.reason)
            id
        }).also { detectDiscrepancies(projectId, a.workAccountId) }
    }

    // Contracts
    fun observeContracts(projectId: Long) = dao.observeContracts(projectId)
    fun observeContract(id: Long) = dao.observeContract(id)
    fun observeAccountContracts(accountId: Long) = dao.observeAccountContracts(accountId)
    fun observeContractorContracts(contractorId: Long) = dao.observeContractorContracts(contractorId)
    fun observeMilestones(contractId: Long) = dao.observeMilestones(contractId)
    fun observeProjectMilestones(projectId: Long) = dao.observeProjectMilestones(projectId)
    fun observeContractAllocations(contractId: Long) = dao.observeContractAllocations(contractId)

    suspend fun saveContract(c: ContractEntity, milestones: List<ContractMilestoneEntity>? = null): Outcome<Long> {
        val e = buildMap {
            if (c.title.isBlank()) put("title", "Enter a contract title")
            if (c.amountPaise <= 0) put("amount", "Enter the contract value")
            if (c.retentionPercentBp !in 0..2000) put("retention", "Retention must be between 0% and 20%")
            val start = c.startEpochDay; val end = c.endEpochDay
            if (start != null && end != null && end < start) put("end", "End date must be after start")
            if (milestones != null && milestones.isNotEmpty() && milestones.sumOf { it.amountPaise } != c.amountPaise)
                put("milestones", "Milestones add up to ${IndianFormat.rupees(Money(milestones.sumOf { it.amountPaise }))}, not the contract value")
        }
        if (e.isNotEmpty()) return Outcome.Invalid(e)
        val now = time.nowMillis()
        return Outcome.Success(db.withTransaction {
            val id = if (c.id == 0L) dao.insertContract(c.copy(createdAt = now, updatedAt = now)) else { dao.updateContract(c.copy(updatedAt = now)); c.id }
            milestones?.forEachIndexed { i, m -> if (m.id == 0L) dao.insertMilestone(m.copy(contractId = id, sortOrder = i)) else dao.updateMilestone(m.copy(sortOrder = i)) }
            rec.audit(c.projectId, Recorder.CONTRACT, id, if (c.id == 0L) AuditAction.CREATE else AuditAction.UPDATE, "Contract ${c.title} ${IndianFormat.rupees(Money(c.amountPaise))}")
            rec.index(Recorder.CONTRACT, id, c.projectId, c.title, c.type.label, c.scope)
            id
        }).also { c.workAccountId?.let { detectDiscrepancies(c.projectId, it) } }
    }

    suspend fun setMilestoneComplete(m: ContractMilestoneEntity, completedOn: Long?) = dao.updateMilestone(m.copy(completedEpochDay = completedOn))
    suspend fun deleteMilestone(m: ContractMilestoneEntity) = dao.deleteMilestone(m)
    suspend fun addMilestone(m: ContractMilestoneEntity): Outcome<Long> {
        if (m.title.isBlank()) return Outcome.Invalid("title", "Enter a milestone name")
        if (m.amountPaise <= 0) return Outcome.Invalid("amount", "Enter an amount greater than ₹0")
        return Outcome.Success(dao.insertMilestone(m))
    }

    suspend fun terminateContract(id: Long, reason: String): Outcome<Unit> {
        val c = dao.contract(id) ?: return Outcome.Failure("Contract not found")
        if (reason.isBlank()) return Outcome.Invalid("reason", "Give a reason for termination")
        db.withTransaction {
            dao.updateContract(c.copy(status = ContractStatus.TERMINATED, terminationReason = reason, updatedAt = time.nowMillis()))
            rec.audit(c.projectId, Recorder.CONTRACT, id, AuditAction.UPDATE, "Contract ${c.title} terminated", reason)
        }
        return Outcome.Success(Unit)
    }

    // Expenses
    fun observeExpenses(projectId: Long) = dao.observeExpenses(projectId)
    fun observeAccountExpenses(accountId: Long) = dao.observeAccountExpenses(accountId)
    fun observeExpense(id: Long) = dao.observeExpense(id)

    suspend fun isDuplicateExpense(e: ExpenseEntity) = dao.countSimilarExpenses(e.projectId, e.amountPaise, e.epochDay, e.title.trim(), e.id) > 0

    suspend fun saveExpense(e: ExpenseEntity, operationId: String? = null): Outcome<Long> = db.once(operationId.takeIf { e.id == 0L }, "expense", time) { recordExpense(e) }

    private suspend fun recordExpense(e: ExpenseEntity): Outcome<Long> {
        val errors = buildMap {
            if (e.title.isBlank()) put("title", "Describe the expense")
            if (e.amountPaise <= 0) put("amount", "Enter an amount greater than ₹0")
            if (e.paidPaise < 0 || e.paidPaise > e.amountPaise) put("paid", "Paid amount must be between ₹0 and the expense amount")
            if (e.epochDay > time.today().toEpochDay()) put("date", "Expense date can't be in the future")
        }
        if (errors.isNotEmpty()) return Outcome.Invalid(errors)
        val now = time.nowMillis()
        return Outcome.Success(db.withTransaction {
            val id = if (e.id == 0L) dao.insertExpense(e.copy(title = e.title.trim(), createdAt = now, updatedAt = now)) else { dao.updateExpense(e.copy(updatedAt = now)); e.id }
            rec.audit(e.projectId, Recorder.EXPENSE, id, if (e.id == 0L) AuditAction.CREATE else AuditAction.UPDATE, "Expense ${e.title} ${IndianFormat.rupees(Money(e.amountPaise))}")
            rec.index(Recorder.EXPENSE, id, e.projectId, e.title, e.category.label, "${e.vendor} ${e.notes}")
            id
        })
    }

    suspend fun deleteExpense(e: ExpenseEntity) = db.withTransaction {
        dao.deleteExpense(e)
        rec.unindex(Recorder.EXPENSE, e.id)
        rec.audit(e.projectId, Recorder.EXPENSE, e.id, AuditAction.DELETE, "Expense ${e.title} deleted")
    }

    /** Account balance from the engine, used for validation hints like "you are about to overpay". */
    suspend fun accountBalance(projectId: Long, accountId: Long): Money? = finance.observeAccount(projectId, accountId).first()?.balance
    fun effective(p: List<PaymentEntity>) = FinancialEngine.effectivePayments(p.map(FinanceRepository::line))
}

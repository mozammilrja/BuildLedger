package com.buildledger.core.database.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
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
import kotlinx.coroutines.flow.Flow

@Dao
interface LedgerDao {
    @Query("SELECT projectId FROM work_accounts WHERE id = :id") suspend fun projectOfAccount(id: Long): Long?
    // Payments (including soft-deleted ones, which the engine ignores but history shows)
    @Query("SELECT * FROM payments WHERE projectId = :projectId ORDER BY epochDay DESC, id DESC")
    fun observeProjectPayments(projectId: Long): Flow<List<PaymentEntity>>
    @Query("SELECT * FROM payments ORDER BY epochDay DESC, id DESC") fun observeAllPayments(): Flow<List<PaymentEntity>>
    @Query("SELECT * FROM payments WHERE workAccountId = :accountId ORDER BY epochDay DESC, id DESC")
    fun observeAccountPayments(accountId: Long): Flow<List<PaymentEntity>>
    @Query("SELECT * FROM payments WHERE workAccountId = :accountId") suspend fun accountPayments(accountId: Long): List<PaymentEntity>
    @Query("SELECT * FROM payments WHERE supplierId = :supplierId ORDER BY epochDay DESC, id DESC")
    fun observeSupplierPayments(supplierId: Long): Flow<List<PaymentEntity>>
    @Query("SELECT * FROM payments WHERE workerId = :workerId ORDER BY epochDay DESC, id DESC")
    fun observeWorkerPayments(workerId: Long): Flow<List<PaymentEntity>>
    @Query("SELECT * FROM payments WHERE contractorId = :contractorId OR workAccountId IN (SELECT id FROM work_accounts WHERE contractorId = :contractorId) ORDER BY epochDay DESC")
    fun observeContractorPayments(contractorId: Long): Flow<List<PaymentEntity>>
    @Query("SELECT * FROM payments WHERE id = :id") fun observePayment(id: Long): Flow<PaymentEntity?>
    @Query("SELECT * FROM payments WHERE id = :id") suspend fun payment(id: Long): PaymentEntity?
    @Query("""SELECT * FROM payments WHERE deletedAt IS NULL AND amountPaise = :amountPaise
        AND ((:accountId IS NOT NULL AND workAccountId = :accountId) OR (:supplierId IS NOT NULL AND supplierId = :supplierId))
        AND ABS(epochDay - :epochDay) <= :windowDays AND id != :excludeId""")
    suspend fun similarPayments(accountId: Long?, supplierId: Long?, amountPaise: Long, epochDay: Long, windowDays: Long, excludeId: Long = 0): List<PaymentEntity>
    @Insert suspend fun insertPayment(p: PaymentEntity): Long
    @Insert suspend fun insertPayments(p: List<PaymentEntity>)
    @Update suspend fun updatePayment(p: PaymentEntity)

    @Query("SELECT * FROM payment_allocations WHERE paymentId = :paymentId") suspend fun allocations(paymentId: Long): List<PaymentAllocationEntity>
    @Query("SELECT * FROM payment_allocations WHERE milestoneId IN (SELECT id FROM contract_milestones WHERE contractId = :contractId)")
    fun observeContractAllocations(contractId: Long): Flow<List<PaymentAllocationEntity>>
    @Insert suspend fun insertAllocations(a: List<PaymentAllocationEntity>)
    @Query("DELETE FROM payment_allocations WHERE paymentId = :paymentId") suspend fun clearAllocations(paymentId: Long)

    @Query("SELECT * FROM advance_recoveries WHERE advancePaymentId = :paymentId ORDER BY epochDay")
    fun observeRecoveries(paymentId: Long): Flow<List<AdvanceRecoveryEntity>>
    @Query("SELECT * FROM advance_recoveries") fun observeAllRecoveries(): Flow<List<AdvanceRecoveryEntity>>
    @Insert suspend fun insertRecovery(r: AdvanceRecoveryEntity): Long

    // Account cost sources
    @Query("SELECT * FROM additional_work WHERE workAccountId = :accountId ORDER BY epochDay DESC")
    fun observeExtras(accountId: Long): Flow<List<AdditionalWorkEntity>>
    @Query("SELECT a.* FROM additional_work a JOIN work_accounts w ON a.workAccountId = w.id WHERE w.projectId = :projectId ORDER BY a.epochDay DESC")
    fun observeProjectExtras(projectId: Long): Flow<List<AdditionalWorkEntity>>
    @Insert suspend fun insertExtra(e: AdditionalWorkEntity): Long
    @Update suspend fun updateExtra(e: AdditionalWorkEntity)
    @Delete suspend fun deleteExtra(e: AdditionalWorkEntity)

    @Query("SELECT * FROM charges WHERE workAccountId = :accountId ORDER BY epochDay DESC") fun observeCharges(accountId: Long): Flow<List<ChargeEntity>>
    @Insert suspend fun insertCharge(c: ChargeEntity): Long

    @Query("SELECT * FROM adjustments WHERE workAccountId = :accountId ORDER BY epochDay DESC")
    fun observeAdjustments(accountId: Long): Flow<List<AdjustmentEntity>>
    @Query("SELECT a.* FROM adjustments a JOIN work_accounts w ON a.workAccountId = w.id WHERE w.projectId = :projectId")
    fun observeProjectAdjustments(projectId: Long): Flow<List<AdjustmentEntity>>
    @Insert suspend fun insertAdjustment(a: AdjustmentEntity): Long
    @Update suspend fun updateAdjustment(a: AdjustmentEntity)

    // Contracts
    @Query("SELECT * FROM contracts WHERE projectId = :projectId ORDER BY status, id DESC") fun observeContracts(projectId: Long): Flow<List<ContractEntity>>
    @Query("SELECT * FROM contracts WHERE id = :id") fun observeContract(id: Long): Flow<ContractEntity?>
    @Query("SELECT * FROM contracts WHERE id = :id") suspend fun contract(id: Long): ContractEntity?
    @Query("SELECT * FROM contracts WHERE workAccountId = :accountId") fun observeAccountContracts(accountId: Long): Flow<List<ContractEntity>>
    @Query("SELECT * FROM contracts WHERE contractorId = :contractorId") fun observeContractorContracts(contractorId: Long): Flow<List<ContractEntity>>
    @Insert suspend fun insertContract(c: ContractEntity): Long
    @Update suspend fun updateContract(c: ContractEntity)

    @Query("SELECT * FROM contract_milestones WHERE contractId = :contractId ORDER BY sortOrder, id")
    fun observeMilestones(contractId: Long): Flow<List<ContractMilestoneEntity>>
    @Query("SELECT m.* FROM contract_milestones m JOIN contracts c ON m.contractId = c.id WHERE c.projectId = :projectId ORDER BY m.dueEpochDay")
    fun observeProjectMilestones(projectId: Long): Flow<List<ContractMilestoneEntity>>
    @Query("SELECT * FROM contract_milestones WHERE id = :id") suspend fun milestone(id: Long): ContractMilestoneEntity?
    @Insert suspend fun insertMilestone(m: ContractMilestoneEntity): Long
    @Update suspend fun updateMilestone(m: ContractMilestoneEntity)
    @Delete suspend fun deleteMilestone(m: ContractMilestoneEntity)

    // Expenses
    @Query("SELECT * FROM expenses WHERE projectId = :projectId ORDER BY epochDay DESC, id DESC") fun observeExpenses(projectId: Long): Flow<List<ExpenseEntity>>
    @Query("SELECT * FROM expenses WHERE workAccountId = :accountId ORDER BY epochDay DESC") fun observeAccountExpenses(accountId: Long): Flow<List<ExpenseEntity>>
    @Query("SELECT * FROM expenses WHERE id = :id") fun observeExpense(id: Long): Flow<ExpenseEntity?>
    @Query("SELECT * FROM expenses WHERE id = :id") suspend fun expense(id: Long): ExpenseEntity?
    @Query("SELECT COUNT(*) FROM expenses WHERE projectId = :projectId AND amountPaise = :amount AND epochDay = :epochDay AND lower(title) = lower(:title) AND id != :excludeId")
    suspend fun countSimilarExpenses(projectId: Long, amount: Long, epochDay: Long, title: String, excludeId: Long = 0): Int
    @Insert suspend fun insertExpense(e: ExpenseEntity): Long
    @Update suspend fun updateExpense(e: ExpenseEntity)
    @Delete suspend fun deleteExpense(e: ExpenseEntity)

    // Reconciliation
    @Query("SELECT * FROM reconciliation_issues WHERE projectId = :projectId ORDER BY status, detectedAt DESC")
    fun observeIssues(projectId: Long): Flow<List<ReconciliationIssueEntity>>
    @Query("SELECT * FROM reconciliation_issues WHERE workAccountId = :accountId") suspend fun accountIssues(accountId: Long): List<ReconciliationIssueEntity>
    @Query("SELECT * FROM reconciliation_issues WHERE workAccountId = :accountId") fun observeAccountIssues(accountId: Long): Flow<List<ReconciliationIssueEntity>>
    @Query("SELECT * FROM reconciliation_issues WHERE id = :id") suspend fun issue(id: Long): ReconciliationIssueEntity?
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertIssue(i: ReconciliationIssueEntity): Long
    @Update suspend fun updateIssue(i: ReconciliationIssueEntity)
}

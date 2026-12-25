package com.buildledger.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.buildledger.core.database.entity.PaymentRecipientAllocationEntity
import kotlinx.coroutines.flow.Flow

/** Payment recipient allocations (schema v5). Append-only: no update or delete methods by design. */
@Dao
interface AllocationDao {
    @Query("SELECT * FROM payment_recipient_allocations WHERE paymentId = :paymentId ORDER BY id") suspend fun forPayment(paymentId: Long): List<PaymentRecipientAllocationEntity>
    @Query("SELECT * FROM payment_recipient_allocations WHERE operationId = :operationId ORDER BY id") suspend fun byOperation(operationId: String): List<PaymentRecipientAllocationEntity>
    @Query("SELECT * FROM payment_recipient_allocations WHERE paymentId = :paymentId ORDER BY id") fun observePayment(paymentId: Long): Flow<List<PaymentRecipientAllocationEntity>>
    @Query("SELECT a.* FROM payment_recipient_allocations a JOIN payments p ON a.paymentId = p.id WHERE p.projectId = :projectId ORDER BY a.id")
    fun observeProject(projectId: Long): Flow<List<PaymentRecipientAllocationEntity>>
    @Query("SELECT a.* FROM payment_recipient_allocations a JOIN payments p ON a.paymentId = p.id WHERE p.projectId = :projectId ORDER BY a.id")
    suspend fun project(projectId: Long): List<PaymentRecipientAllocationEntity>

    /** Workers linked to a work account: attendance, assignment, or belonging to (a group of) the account's contractor. */
    @Query("""
        SELECT workerId FROM attendance WHERE workAccountId = :accountId
        UNION SELECT workerId FROM worker_assignments WHERE workAccountId = :accountId
        UNION SELECT w.id FROM workers w JOIN work_accounts a ON a.id = :accountId WHERE a.contractorId IS NOT NULL AND w.contractorId = a.contractorId
        UNION SELECT w.id FROM workers w JOIN contracts c ON c.workAccountId = :accountId WHERE c.contractorId IS NOT NULL AND w.contractorId = c.contractorId
        UNION SELECT w.id FROM workers w JOIN worker_groups g ON w.groupId = g.id JOIN work_accounts a ON a.id = :accountId WHERE g.contractorId IS NOT NULL AND g.contractorId = a.contractorId
    """)
    suspend fun accountWorkers(accountId: Long): List<Long>

    /** Contractors linked to a work account: the account's contractor or a contract's contractor. */
    @Query("""
        SELECT contractorId FROM work_accounts WHERE id = :accountId AND contractorId IS NOT NULL
        UNION SELECT contractorId FROM contracts WHERE workAccountId = :accountId AND contractorId IS NOT NULL
    """)
    suspend fun accountContractors(accountId: Long): List<Long>

    /** Live reversal entries cancelling [paymentId] (the engine's rule: a non-deleted REVERSAL row). */
    @Query("SELECT COUNT(*) FROM payments WHERE reversesPaymentId = :paymentId AND type = 'REVERSAL' AND deletedAt IS NULL")
    suspend fun liveReversals(paymentId: Long): Int

    /** ABORT on a duplicate (operationId, recipientKey): the repository checks the operation first, in the same transaction. */
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insert(rows: List<PaymentRecipientAllocationEntity>): List<Long>
}

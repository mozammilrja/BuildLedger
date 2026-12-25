package com.buildledger.core.database.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import com.buildledger.core.database.entity.FundingReceiptEntity
import com.buildledger.core.database.entity.FundingSourceEntity
import com.buildledger.core.database.entity.LoanEntity
import com.buildledger.core.database.entity.LoanPaymentEntity
import com.buildledger.core.database.entity.StageDependencyEntity
import com.buildledger.core.database.entity.StageLinkEntity
import com.buildledger.core.database.entity.StageMaterialEntity
import com.buildledger.core.database.entity.StageMilestoneEntity
import com.buildledger.core.database.entity.WorkProgressEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface PlanDao {
    @Query("SELECT * FROM work_progress WHERE projectId = :projectId ORDER BY sortOrder, id") suspend fun stages(projectId: Long): List<WorkProgressEntity>
    @Query("SELECT * FROM work_progress WHERE id = :id") suspend fun stage(id: Long): WorkProgressEntity?
    @Insert suspend fun insertStage(s: WorkProgressEntity): Long
    @Update suspend fun updateStage(s: WorkProgressEntity)
    @Delete suspend fun deleteStage(s: WorkProgressEntity)
    /** The diary keeps the name of its stage. */
    @Query("UPDATE site_logs SET stage = :new WHERE projectId = :projectId AND stage = :old") suspend fun renameInDiary(projectId: Long, old: String, new: String)

    @Query("SELECT * FROM stage_links WHERE projectId = :projectId") fun observeLinks(projectId: Long): Flow<List<StageLinkEntity>>
    @Query("DELETE FROM stage_links WHERE projectId = :projectId AND targetType = :type AND targetId = :target") suspend fun unlink(projectId: Long, type: String, target: Long)
    @Insert suspend fun insertLink(l: StageLinkEntity): Long
    @Query("SELECT d.* FROM stage_dependencies d JOIN work_progress s ON s.id = d.stageId WHERE s.projectId = :projectId") fun observeDependencies(projectId: Long): Flow<List<StageDependencyEntity>>
    @Insert suspend fun insertDependency(d: StageDependencyEntity): Long
    @Query("DELETE FROM stage_dependencies WHERE stageId = :stage AND dependsOnId = :on") suspend fun deleteDependency(stage: Long, on: Long)
    @Query("SELECT m.* FROM stage_milestones m JOIN work_progress s ON s.id = m.stageId WHERE s.projectId = :projectId ORDER BY m.dueEpochDay IS NULL, m.dueEpochDay, m.id") fun observeMilestones(projectId: Long): Flow<List<StageMilestoneEntity>>
    @Insert suspend fun insertMilestone(m: StageMilestoneEntity): Long
    @Update suspend fun updateMilestone(m: StageMilestoneEntity)
    @Delete suspend fun deleteMilestone(m: StageMilestoneEntity)
    @Query("SELECT m.* FROM stage_materials m JOIN work_progress s ON s.id = m.stageId WHERE s.projectId = :projectId ORDER BY m.id") fun observeMaterials(projectId: Long): Flow<List<StageMaterialEntity>>
    @Insert suspend fun insertMaterial(m: StageMaterialEntity): Long
    @Update suspend fun updateMaterial(m: StageMaterialEntity)
    @Delete suspend fun deleteMaterial(m: StageMaterialEntity)

    @Query("UPDATE projects SET budgetPaise = :budget, contingencyBp = :contingency, updatedAt = :at WHERE id = :projectId") suspend fun setBudget(projectId: Long, budget: Long, contingency: Int, at: Long)
    @Query("SELECT * FROM funding_sources WHERE projectId = :projectId ORDER BY id") fun observeSources(projectId: Long): Flow<List<FundingSourceEntity>>
    @Query("SELECT * FROM funding_sources WHERE id = :id") suspend fun source(id: Long): FundingSourceEntity?
    @Insert suspend fun insertSource(s: FundingSourceEntity): Long
    @Update suspend fun updateSource(s: FundingSourceEntity)
    @Delete suspend fun deleteSource(s: FundingSourceEntity)
    @Query("SELECT r.* FROM funding_receipts r JOIN funding_sources s ON s.id = r.sourceId WHERE s.projectId = :projectId ORDER BY r.epochDay, r.id") fun observeReceipts(projectId: Long): Flow<List<FundingReceiptEntity>>
    @Insert suspend fun insertReceipt(r: FundingReceiptEntity): Long
    @Delete suspend fun deleteReceipt(r: FundingReceiptEntity)
    @Query("SELECT COUNT(*) FROM funding_receipts WHERE sourceId = :source AND amountPaise = :amount AND ABS(epochDay - :day) <= 3") suspend fun similarReceipts(source: Long, amount: Long, day: Long): Int
    @Query("SELECT l.* FROM loans l JOIN funding_sources s ON s.id = l.sourceId WHERE s.projectId = :projectId ORDER BY l.id") fun observeLoans(projectId: Long): Flow<List<LoanEntity>>
    @Query("SELECT * FROM loans WHERE id = :id") suspend fun loan(id: Long): LoanEntity?
    @Insert suspend fun insertLoan(l: LoanEntity): Long
    @Update suspend fun updateLoan(l: LoanEntity)
    @Query("SELECT p.* FROM loan_payments p JOIN loans l ON l.id = p.loanId JOIN funding_sources s ON s.id = l.sourceId WHERE s.projectId = :projectId ORDER BY p.epochDay, p.id") fun observeLoanPayments(projectId: Long): Flow<List<LoanPaymentEntity>>
    @Insert suspend fun insertLoanPayment(p: LoanPaymentEntity): Long
    @Delete suspend fun deleteLoanPayment(p: LoanPaymentEntity)
    @Query("SELECT COUNT(*) FROM loan_payments WHERE loanId = :loan AND kind = :kind AND amountPaise = :amount AND ABS(epochDay - :day) <= 20") suspend fun similarLoanPayments(loan: Long, kind: String, amount: Long, day: Long): Int
}

package com.buildledger.core.database.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import com.buildledger.core.database.entity.AttendanceEntity
import com.buildledger.core.database.entity.ContractorEntity
import com.buildledger.core.database.entity.RateHistoryEntity
import com.buildledger.core.database.entity.WorkerAssignmentEntity
import com.buildledger.core.database.entity.WorkerEntity
import com.buildledger.core.database.entity.WorkerGroupEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface WorkforceDao {
    @Query("SELECT * FROM workers ORDER BY isActive DESC, name")
    fun observeWorkers(): Flow<List<WorkerEntity>>
    @Query("SELECT * FROM workers WHERE isActive = 1 ORDER BY name")
    fun observeActiveWorkers(): Flow<List<WorkerEntity>>
    @Query("SELECT * FROM workers WHERE id = :id") fun observeWorker(id: Long): Flow<WorkerEntity?>
    @Query("SELECT * FROM workers WHERE id = :id") suspend fun worker(id: Long): WorkerEntity?
    @Query("SELECT * FROM workers") suspend fun allWorkers(): List<WorkerEntity>
    @Query("SELECT * FROM workers WHERE contractorId = :contractorId ORDER BY name")
    fun observeContractorWorkers(contractorId: Long): Flow<List<WorkerEntity>>
    @Query("SELECT COUNT(*) FROM workers WHERE lower(name) = lower(:name) AND phone = :phone AND id != :excludeId")
    suspend fun countDuplicates(name: String, phone: String, excludeId: Long = 0): Int
    @Insert suspend fun insertWorker(w: WorkerEntity): Long
    @Update suspend fun updateWorker(w: WorkerEntity)

    @Query("SELECT * FROM contractors ORDER BY isActive DESC, name") fun observeContractors(): Flow<List<ContractorEntity>>
    @Query("SELECT * FROM contractors WHERE id = :id") fun observeContractor(id: Long): Flow<ContractorEntity?>
    @Query("SELECT * FROM contractors WHERE id = :id") suspend fun contractor(id: Long): ContractorEntity?
    @Query("SELECT * FROM contractors") suspend fun allContractors(): List<ContractorEntity>
    @Insert suspend fun insertContractor(c: ContractorEntity): Long
    @Update suspend fun updateContractor(c: ContractorEntity)

    @Query("SELECT * FROM worker_groups ORDER BY name") fun observeGroups(): Flow<List<WorkerGroupEntity>>
    @Insert suspend fun insertGroup(g: WorkerGroupEntity): Long

    // Rates: newest effective rate on or before a date.
    @Query("SELECT * FROM rate_history WHERE workerId = :workerId ORDER BY effectiveFromEpochDay DESC")
    fun observeRates(workerId: Long): Flow<List<RateHistoryEntity>>
    @Query("SELECT * FROM rate_history WHERE workerId = :workerId AND effectiveFromEpochDay <= :epochDay ORDER BY effectiveFromEpochDay DESC LIMIT 1")
    suspend fun rateOn(workerId: Long, epochDay: Long): RateHistoryEntity?
    @Query("SELECT * FROM rate_history WHERE workerId IN (SELECT id FROM workers) ORDER BY workerId, effectiveFromEpochDay DESC")
    fun observeAllRates(): Flow<List<RateHistoryEntity>>
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insertRate(r: RateHistoryEntity): Long
    @Query("DELETE FROM rate_history WHERE workerId = :workerId AND effectiveFromEpochDay = :epochDay") suspend fun deleteRateOn(workerId: Long, epochDay: Long)

    @Query("SELECT * FROM worker_assignments WHERE workAccountId = :accountId AND toEpochDay IS NULL")
    fun observeAssignments(accountId: Long): Flow<List<WorkerAssignmentEntity>>
    @Query("SELECT * FROM worker_assignments WHERE workerId = :workerId ORDER BY fromEpochDay DESC")
    fun observeWorkerAssignments(workerId: Long): Flow<List<WorkerAssignmentEntity>>
    @Query("SELECT * FROM worker_assignments") fun observeAllAssignments(): Flow<List<WorkerAssignmentEntity>>
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertAssignment(a: WorkerAssignmentEntity): Long
    @Update suspend fun updateAssignment(a: WorkerAssignmentEntity)
    /** Ends a worker's open assignments to other accounts the day before [from]; same-day ones are removed. */
    @Query("DELETE FROM worker_assignments WHERE workerId = :workerId AND toEpochDay IS NULL AND workAccountId != :keepAccountId AND fromEpochDay >= :from")
    suspend fun deleteOpenAssignmentsFrom(workerId: Long, keepAccountId: Long, from: Long)
    @Query("UPDATE worker_assignments SET toEpochDay = :from - 1 WHERE workerId = :workerId AND toEpochDay IS NULL AND workAccountId != :keepAccountId")
    suspend fun closeOpenAssignments(workerId: Long, keepAccountId: Long, from: Long)
    @Query("SELECT COUNT(*) FROM worker_assignments WHERE workerId = :workerId AND workAccountId = :accountId AND toEpochDay IS NULL")
    suspend fun openAssignmentCount(workerId: Long, accountId: Long): Int

    // Attendance
    @Query("SELECT * FROM attendance WHERE projectId = :projectId AND epochDay = :epochDay")
    fun observeDay(projectId: Long, epochDay: Long): Flow<List<AttendanceEntity>>
    @Query("SELECT * FROM attendance WHERE projectId = :projectId AND epochDay BETWEEN :from AND :to ORDER BY epochDay")
    fun observeRange(projectId: Long, from: Long, to: Long): Flow<List<AttendanceEntity>>
    @Query("SELECT * FROM attendance WHERE projectId = :projectId ORDER BY epochDay DESC")
    fun observeProject(projectId: Long): Flow<List<AttendanceEntity>>
    @Query("SELECT * FROM attendance WHERE workAccountId = :accountId ORDER BY epochDay DESC")
    fun observeAccount(accountId: Long): Flow<List<AttendanceEntity>>
    @Query("SELECT * FROM attendance WHERE workAccountId = :accountId") suspend fun forAccount(accountId: Long): List<AttendanceEntity>
    @Query("SELECT * FROM attendance WHERE workerId = :workerId ORDER BY epochDay DESC")
    fun observeWorkerAttendance(workerId: Long): Flow<List<AttendanceEntity>>
    @Query("SELECT * FROM attendance WHERE id = :id") suspend fun attendance(id: Long): AttendanceEntity?
    @Query("SELECT * FROM attendance WHERE workerId = :workerId AND workAccountId = :accountId AND epochDay = :epochDay")
    suspend fun find(workerId: Long, accountId: Long, epochDay: Long): AttendanceEntity?
    @Query("SELECT COUNT(*) FROM attendance WHERE workerId = :workerId") suspend fun attendanceCount(workerId: Long): Int
    @Upsert suspend fun upsertAttendance(a: AttendanceEntity): Long
    @Insert suspend fun insertAttendance(list: List<AttendanceEntity>)
    @Update suspend fun updateAttendance(a: AttendanceEntity)
    @Delete suspend fun deleteAttendance(a: AttendanceEntity)
}

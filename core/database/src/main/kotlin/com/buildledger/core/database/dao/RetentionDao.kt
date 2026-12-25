package com.buildledger.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.buildledger.core.database.entity.AdjustmentEntity
import com.buildledger.core.database.entity.RetentionReleaseEntity
import kotlinx.coroutines.flow.Flow

/** Retention holdbacks (adjustments of kind RETENTION) and their append-only releases. No update or delete methods by design. */
@Dao
interface RetentionDao {
    @Query("SELECT * FROM adjustments WHERE id = :id AND kind = 'RETENTION'") suspend fun holdback(id: Long): AdjustmentEntity?
    @Query("SELECT * FROM adjustments WHERE workAccountId = :accountId AND kind = 'RETENTION' ORDER BY epochDay, id")
    fun observeHoldbacks(accountId: Long): Flow<List<AdjustmentEntity>>
    @Query("SELECT a.* FROM adjustments a JOIN work_accounts w ON a.workAccountId = w.id WHERE w.projectId = :projectId AND a.kind = 'RETENTION' ORDER BY a.epochDay, a.id")
    fun observeProjectHoldbacks(projectId: Long): Flow<List<AdjustmentEntity>>

    @Query("SELECT * FROM retention_releases WHERE holdbackId = :holdbackId ORDER BY epochDay, id") suspend fun releasesFor(holdbackId: Long): List<RetentionReleaseEntity>
    @Query("SELECT * FROM retention_releases WHERE operationId = :operationId") suspend fun byOperation(operationId: String): RetentionReleaseEntity?
    @Query("SELECT * FROM retention_releases WHERE workAccountId = :accountId ORDER BY epochDay DESC, id DESC")
    fun observeAccountReleases(accountId: Long): Flow<List<RetentionReleaseEntity>>
    @Query("SELECT r.* FROM retention_releases r JOIN work_accounts w ON r.workAccountId = w.id WHERE w.projectId = :projectId ORDER BY r.epochDay DESC, r.id DESC")
    fun observeProjectReleases(projectId: Long): Flow<List<RetentionReleaseEntity>>

    /** ABORT on a duplicate operationId: the repository checks for an existing operation first, inside the same transaction. */
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insertRelease(r: RetentionReleaseEntity): Long
}

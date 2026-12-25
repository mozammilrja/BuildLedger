package com.buildledger.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.buildledger.core.database.entity.BackupHistoryEntity
import com.buildledger.core.database.entity.OperationEntity
import com.buildledger.core.database.entity.SyncConflictEntity
import com.buildledger.core.database.entity.SyncRecordEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SyncDao {
    @Query("SELECT * FROM sync_records WHERE tableName = :table AND rowId = :rowId") suspend fun record(table: String, rowId: Long): SyncRecordEntity?
    @Query("SELECT * FROM sync_records WHERE uuid = :uuid") suspend fun byUuid(uuid: String): SyncRecordEntity?
    @Query("SELECT COUNT(*) FROM sync_changes") fun observePendingCount(): Flow<Int>
    @Query("SELECT * FROM sync_conflicts WHERE resolvedAt IS NULL AND kind <> 'WAITING' ORDER BY detectedAt, id") fun observeConflicts(): Flow<List<SyncConflictEntity>>

    @Query("SELECT * FROM operations WHERE operationId = :id") suspend fun operation(id: String): OperationEntity?
    @Insert suspend fun insertOperation(o: OperationEntity)

    /** Grows with every change ever made, also when the change log is emptied. */
    @androidx.room.SkipQueryVerification @Query("SELECT COALESCE((SELECT seq FROM sqlite_sequence WHERE name = 'sync_changes'), 0)") suspend fun changePosition(): Long
    @Insert suspend fun insertBackup(b: BackupHistoryEntity): Long
    @Query("SELECT * FROM backup_history WHERE uri NOT LIKE 'cloud:%' ORDER BY startedAt DESC, id DESC LIMIT 200") fun observeBackups(): Flow<List<BackupHistoryEntity>>
    @Query("SELECT * FROM backup_history WHERE uri LIKE 'cloud:%' ORDER BY startedAt DESC, id DESC LIMIT 30") fun observeCloudBackups(): Flow<List<BackupHistoryEntity>>
    /** Good automatic backups still on disk, newest first: what retention counts. */
    @Query("SELECT * FROM backup_history WHERE automatic = 1 AND error = '' AND verified = 1 AND removedAt IS NULL AND uri NOT LIKE 'cloud:%' ORDER BY startedAt DESC, id DESC") suspend fun keptAutomatic(): List<BackupHistoryEntity>
    @Query("UPDATE backup_history SET removedAt = :at WHERE id = :id") suspend fun markBackupRemoved(id: Long, at: Long)
}

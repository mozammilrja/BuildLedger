package com.buildledger.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * The permanent identity of one row of any synced table (schema v8). Local ids stay what they are; [uuid] is the same on every phone and never
 * changes. Written only by the triggers in [com.buildledger.core.database.SyncSchema], in the same transaction as the row itself.
 * [deletedAt] set = tombstone: the row is gone, its identity is kept so a deletion can be passed on.
 */
@Entity(tableName = "sync_records", primaryKeys = ["tableName", "rowId"], indices = [Index("uuid", unique = true)])
data class SyncRecordEntity(
    val tableName: String,
    val rowId: Long,
    val uuid: String,
    /** Counts every change of the row, on whichever phone. */
    val revision: Long,
    /** The phone that made [revision]. */
    val deviceId: String,
    val updatedAt: Long,
    val deletedAt: Long? = null,
    /** The version last exchanged with other phones; null = never. [revision] beyond it means there are local changes. */
    val syncedRevision: Long? = null,
    val syncedDeviceId: String? = null,
)

/** Rows changed since they were last sent, one line per row, in order of their latest change. */
@Entity(tableName = "sync_changes", indices = [Index("tableName", "rowId", unique = true)])
data class SyncChangeEntity(@PrimaryKey(autoGenerate = true) val seq: Long = 0, val tableName: String, val rowId: Long)

/** Small facts for the triggers: `device` (this phone's id) and `applying` ("1" while another phone's changes are written). */
@Entity(tableName = "sync_state")
data class SyncStateEntity(@PrimaryKey @ColumnInfo(name = "key") val key: String, val value: String)

/** The same row changed apart on two phones: both versions are kept until the owner decides. Nothing is overwritten meanwhile. */
@Entity(tableName = "sync_conflicts", indices = [Index("uuid"), Index("resolvedAt")])
data class SyncConflictEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val tableName: String, val uuid: String, val localJson: String, val remoteJson: String,
    val remoteDeviceId: String, val remoteRevision: Long, val detectedAt: Long, val resolvedAt: Long? = null, val resolution: String = "",
    /** EDIT, DELETED_THERE, DELETED_HERE, PARENT_DELETED, DUPLICATE; WAITING = belongs to the one in [parentUuid] and is decided with it. */
    @ColumnInfo(defaultValue = "EDIT") val kind: String = "EDIT",
    @ColumnInfo(defaultValue = "") val parentUuid: String = "",
    @ColumnInfo(defaultValue = "") val remoteVector: String = "",
    /** The other phone's search entry of the row, so it can be found once accepted. */
    @ColumnInfo(defaultValue = "") val searchJson: String = "",
)

/**
 * What is known to be shared of one row (schema v9). [vector] counts each phone's changes ("phone:3,other:1"): from two of them one can tell whether one
 * version contains the other or both were changed apart. [base] is the row as last exchanged; for a deleted row, as it was before.
 */
@Entity(tableName = "sync_versions")
data class SyncVersionEntity(@PrimaryKey val uuid: String, val vector: String, val base: String? = null)

/** How far each phone's batches have been taken in; for this phone: the last one it made. */
@Entity(tableName = "sync_peers")
data class SyncPeerEntity(@PrimaryKey val deviceId: String, val lastNumber: Long, val lastHash: String)

/** Batches made but not yet stored in the cloud, in parts small enough to read. Written together with the versions they announce, so a repeat is identical. */
@Entity(tableName = "sync_outbox", primaryKeys = ["deviceId", "number", "part"])
class SyncOutboxEntity(val deviceId: String, val number: Long, val part: Int, val body: ByteArray)

/** Two phones created the same thing apart (the same day's attendance, the same room): [uuid] now means [canonical]. */
@Entity(tableName = "sync_aliases")
data class SyncAliasEntity(
    @PrimaryKey val uuid: String, val canonical: String,
    /** Told to the other phones, or heard from one (schema v12). */
    @ColumnInfo(defaultValue = "0") val told: Boolean = false,
)

/** A money operation already carried out: repeating it (double tap, retry after a crash, a batch received twice) returns [resultId]. */
@Entity(tableName = "operations")
data class OperationEntity(@PrimaryKey val operationId: String, val kind: String, val resultId: Long, val createdAt: Long)

/** Backups made or attempted on this phone. */
@Entity(tableName = "backup_history", indices = [Index("startedAt")])
data class BackupHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val startedAt: Long, val automatic: Boolean, val fileName: String, val uri: String, val sizeBytes: Long = 0,
    val projectCount: Int = 0, val fileCount: Int = 0,
    /** Read back completely after writing, and every checksum matched. */
    val verified: Boolean = false,
    /** Empty = succeeded. */
    val error: String = "",
    val removedAt: Long? = null,
)

/** A reference received before its target (which may still wait for a decision, or have been deleted elsewhere). Filled in when the target arrives. */
@Entity(tableName = "sync_loose", primaryKeys = ["tableName", "rowId", "columnName"], indices = [Index("uuid")])
data class SyncLooseEntity(val tableName: String, val rowId: Long, val columnName: String, val uuid: String)

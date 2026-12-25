package com.buildledger.core.data.sync

import com.buildledger.core.database.BuildLedgerDatabase
import java.security.MessageDigest

/**
 * Permanent ids that two phones work out for themselves. What follows from one and the same decision (accepting a quotation) gets the same id on every
 * phone, so if both decide before they have synced, the two results meet as one record instead of two. Call inside the transaction that made the row.
 */
internal object Identity {
    /** Made of [parts] alone; looks like any other id. */
    fun derived(vararg parts: String): String = MessageDigest.getInstance("SHA-256").digest(parts.joinToString("|").toByteArray()).take(16).joinToString("") { "%02x".format(it) }

    fun of(db: BuildLedgerDatabase, table: String, row: Long): String = db.openHelper.writableDatabase.query("SELECT uuid FROM sync_records WHERE tableName = ? AND rowId = ?", arrayOf<Any>(table, row)).use { check(it.moveToFirst()) { "$table $row has no identity" }; it.getString(0) }

    /** The living row with this id, or null. */
    fun find(db: BuildLedgerDatabase, table: String, uuid: String): Long? = db.openHelper.writableDatabase.query("SELECT rowId FROM sync_records WHERE tableName = ? AND uuid = ? AND deletedAt IS NULL", arrayOf<Any>(table, uuid)).use { if (it.moveToFirst()) it.getLong(0) else null }

    /** Only for a row that was just made and never sent. A leftover deletion with this id gives way. */
    fun give(db: BuildLedgerDatabase, table: String, row: Long, uuid: String) = db.openHelper.writableDatabase.run {
        execSQL("DELETE FROM sync_records WHERE uuid = ? AND deletedAt IS NOT NULL", arrayOf<Any>(uuid)); execSQL("UPDATE sync_records SET uuid = ? WHERE tableName = ? AND rowId = ?", arrayOf<Any>(uuid, table, row)) }
}

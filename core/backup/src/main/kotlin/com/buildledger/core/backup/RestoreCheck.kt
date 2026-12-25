package com.buildledger.core.backup

import android.content.Context
import android.database.Cursor
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/** How many records one table has, and the sum of each of its amounts in paise. */
@Serializable
data class TableCount(val rows: Long, val paise: Map<String, Long> = emptyMap())

/**
 * What was in a backup and what is in the app after restoring it (screen 292), counted from the two databases themselves:
 * [before] from the verified backup before anything was replaced, [after] from the app's database once it was swapped in and brought to this version.
 */
@Serializable
data class RestoreCheck(
    val backupAt: Long, val appVersion: String, val filesBefore: Int, val before: Map<String, TableCount>,
    val restoredAt: Long = 0, val filesAfter: Int = 0, val after: Map<String, TableCount> = emptyMap(), val seen: Boolean = false,
) {
    /** Tables whose count or any sum isn't the same. A table or amount that only newer versions have is no difference. */
    val different: List<String> get() = before.filter { (t, b) -> val a = after[t]; a == null || a.rows != b.rows || b.paise.any { (c, v) -> a.paise[c] != v } }.keys.sorted()
    val same: Boolean get() = different.isEmpty() && filesBefore == filesAfter
    val records: Long get() = before.values.sumOf { it.rows }

    companion object {
        /** Not the owner's records: search, this phone's own notes about syncing and backups, and what Android and Room keep. */
        private fun own(table: String) = listOf("sync_", "search_index", "room_", "sqlite_", "android_").none(table::startsWith) && table != "backup_history" && table != "operations"

        fun count(query: (String) -> Cursor): Map<String, TableCount> {
            fun names(sql: String, column: Int) = query(sql).use { c -> buildList { while (c.moveToNext()) add(c.getString(column)) } }
            return names("SELECT name FROM sqlite_master WHERE type = 'table' ORDER BY name", 0).filter(::own).associateWith { t ->
                val money = names("PRAGMA table_info(`$t`)", 1).filter { it.endsWith("Paise") }
                query("SELECT COUNT(*)" + money.joinToString("") { ", COALESCE(SUM(`$it`), 0)" } + " FROM `$t`").use { c -> c.moveToFirst(); TableCount(c.getLong(0), money.withIndex().associate { (i, m) -> m to c.getLong(i + 1) }) }
            }
        }

        private val json = Json { ignoreUnknownKeys = true }
        private fun file(context: Context) = File(context.noBackupFilesDir, "restore-check.json")
        internal fun save(context: Context, check: RestoreCheck) { val part = File(context.noBackupFilesDir, "restore-check.part"); part.writeText(json.encodeToString(check)); part.renameTo(file(context)) }
        internal fun load(context: Context): RestoreCheck? = runCatching { file(context).takeIf(File::exists)?.let { json.decodeFromString<RestoreCheck>(it.readText()) } }.getOrNull()
    }
}

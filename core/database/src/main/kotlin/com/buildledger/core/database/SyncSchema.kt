package com.buildledger.core.database

import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Identity, revisions, tombstones and the change log for every synced table, kept by SQLite triggers. A row can't be written without them, by any
 * code path, and an aborted transaction takes them back too. Cascading deletes are covered: SQLite fires the triggers for those as well.
 */
object SyncSchema {
    /** Parents before children: the order in which another phone's rows can be written. */
    val TABLES = listOf(
        "projects", "work_categories", "contractors", "worker_groups", "workers", "rate_history", "suppliers", "tile_catalog",
        "buildings", "floors", "rooms", "work_accounts", "budgets", "worker_assignments", "attendance",
        "contracts", "contract_milestones", "additional_work", "charges", "adjustments", "retention_releases",
        "materials", "purchases", "purchase_items", "stock_movements", "tile_batches", "tile_room_entries",
        "payments", "payment_allocations", "payment_recipient_allocations", "advance_recoveries", "expenses", "reconciliation_issues",
        "measurements", "measurement_sections", "saved_calculations", "work_progress", "site_logs", "site_issues", "checklist_items", "curing_schedules",
        "stage_dependencies", "stage_milestones", "stage_materials", "stage_links", "funding_sources", "funding_receipts", "loans", "loan_payments",
        "quotations", "quotation_items", "estimate_items", "room_openings", "room_items", "inspections", "inspection_points", "incidents", "warranties", "maintenance_tasks", "maintenance_log", "handovers", "formulas",
        "attachments", "documents", "reminders", "audit_log",
    )
    /** Added in schema v10; migration tests that stop earlier leave them out. */
    val SINCE_V10 = setOf("stage_dependencies", "stage_milestones", "stage_materials", "stage_links", "funding_sources", "funding_receipts", "loans", "loan_payments")
    /** Added in schema v11. */
    val SINCE_V11 = setOf("quotations", "quotation_items", "estimate_items", "room_openings", "room_items", "inspections", "inspection_points", "incidents", "warranties", "maintenance_tasks", "maintenance_log", "handovers", "formulas")
    /** Not synced: the search index and import list are derived or local, the rest is this layer itself. */
    val LOCAL_ONLY = listOf("search_index", "import_history", "sync_records", "sync_changes", "sync_state", "sync_conflicts", "sync_versions", "sync_peers", "sync_outbox", "sync_aliases", "sync_loose", "operations", "backup_history")

    private const val NOW = "CAST(strftime('%s','now') AS INTEGER) * 1000"
    private const val DEVICE = "COALESCE((SELECT `value` FROM `sync_state` WHERE `key` = 'device'), '')"
    private const val NOT_APPLYING = "COALESCE((SELECT `value` FROM `sync_state` WHERE `key` = 'applying'), '0') <> '1'"

    /** The built-in categories are the same thing on every phone, so they get the same identity everywhere. */
    private fun uuid(table: String, row: String) =
        if (table == "work_categories") "CASE WHEN $row.`isCustom` = 0 AND NOT EXISTS (SELECT 1 FROM `sync_records` b WHERE b.`uuid` = 'builtin-category-' || lower($row.`name`) AND b.`deletedAt` IS NULL) " +
            "AND NOT EXISTS (SELECT 1 FROM `work_categories` c WHERE c.`isCustom` = 0 AND lower(c.`name`) = lower($row.`name`) AND c.`id` < $row.`id`) " +
            "THEN 'builtin-category-' || lower($row.`name`) ELSE lower(hex(randomblob(16))) END" else "lower(hex(randomblob(16)))"

    /** Creates missing triggers. Run at every open: a restored or repaired database can't be without them. */
    fun createTriggers(db: SupportSQLiteDatabase, tables: List<String> = TABLES) = tables.forEach { t ->
        // Never "OR REPLACE" in here: the conflict rule of the statement that fires a trigger (Room writes INSERT / UPDATE OR ABORT) overrides the one
        // inside it, and the second change of a row would then fail. Delete first, then insert.
        fun log(id: String) = "DELETE FROM `sync_changes` WHERE `tableName` = '$t' AND `rowId` = $id; INSERT INTO `sync_changes` (`tableName`, `rowId`) VALUES ('$t', $id);"
        val builtIn = if (t == "work_categories") "DELETE FROM `sync_records` WHERE NEW.`isCustom` = 0 AND `uuid` = 'builtin-category-' || lower(NEW.`name`) AND `deletedAt` IS NOT NULL; " else ""
        db.execSQL("CREATE TRIGGER IF NOT EXISTS `sync_${t}_insert` AFTER INSERT ON `$t` WHEN $NOT_APPLYING BEGIN " +
            "DELETE FROM `sync_records` WHERE `tableName` = '$t' AND `rowId` = NEW.`id`; $builtIn" +
            "INSERT INTO `sync_records` (`tableName`, `rowId`, `uuid`, `revision`, `deviceId`, `updatedAt`) VALUES ('$t', NEW.`id`, ${uuid(t, "NEW")}, 1, $DEVICE, $NOW); ${log("NEW.`id`")} END")
        db.execSQL("CREATE TRIGGER IF NOT EXISTS `sync_${t}_update` AFTER UPDATE ON `$t` WHEN $NOT_APPLYING BEGIN " +
            "UPDATE `sync_records` SET `revision` = `revision` + 1, `deviceId` = $DEVICE, `updatedAt` = $NOW WHERE `tableName` = '$t' AND `rowId` = NEW.`id`; ${log("NEW.`id`")} END")
        db.execSQL("CREATE TRIGGER IF NOT EXISTS `sync_${t}_delete` AFTER DELETE ON `$t` WHEN $NOT_APPLYING BEGIN " +
            "UPDATE `sync_records` SET `revision` = `revision` + 1, `deviceId` = $DEVICE, `updatedAt` = $NOW, `deletedAt` = $NOW WHERE `tableName` = '$t' AND `rowId` = OLD.`id`; ${log("OLD.`id`")} END")
    }

    /** Gives an identity to every row that has none. Used once by the v8 migration; running it again changes nothing. */
    fun identifyExisting(db: SupportSQLiteDatabase, tables: List<String> = TABLES) = tables.forEach { t ->
        db.execSQL("INSERT INTO `sync_records` (`tableName`, `rowId`, `uuid`, `revision`, `deviceId`, `updatedAt`) SELECT '$t', r.`id`, ${uuid(t, "r")}, 1, $DEVICE, $NOW FROM `$t` r " +
            "WHERE NOT EXISTS (SELECT 1 FROM `sync_records` s WHERE s.`tableName` = '$t' AND s.`rowId` = r.`id`)")
        db.execSQL("INSERT OR IGNORE INTO `sync_changes` (`tableName`, `rowId`) SELECT '$t', r.`id` FROM `$t` r JOIN `sync_records` s ON s.`tableName` = '$t' AND s.`rowId` = r.`id` WHERE s.`syncedRevision` IS NULL")
    }

    /** Raise when a trigger's text changes: existing ones are then replaced. */
    private const val TRIGGER_VERSION = "1"

    /** At every open: this phone's id, the triggers, and an interrupted "applying" flag cleared. One read when nothing is to do, so it doesn't slow the start. */
    fun onOpen(db: SupportSQLiteDatabase, deviceId: String, tables: List<String> = TABLES) {
        val state = db.query("SELECT `key`, `value` FROM `sync_state`").use { c -> buildMap { while (c.moveToNext()) put(c.getString(0), c.getString(1)) } }
        val triggers = db.query("SELECT COUNT(*) FROM sqlite_master WHERE type = 'trigger' AND name LIKE 'sync\\_%' ESCAPE '\\'").use { it.moveToFirst(); it.getInt(0) }
        if (state["device"] == deviceId && "applying" !in state && "identified" in state && state["triggers"] == TRIGGER_VERSION && triggers == 3 * tables.size) return
        db.execSQL("INSERT OR REPLACE INTO `sync_state` (`key`, `value`) VALUES ('device', ?)", arrayOf<Any>(deviceId))
        db.execSQL("DELETE FROM `sync_state` WHERE `key` = 'applying'")
        if (state["triggers"] != TRIGGER_VERSION) tables.forEach { t -> listOf("insert", "update", "delete").forEach { db.execSQL("DROP TRIGGER IF EXISTS `sync_${t}_$it`") } }
        createTriggers(db, tables)
        db.execSQL("INSERT OR REPLACE INTO `sync_state` (`key`, `value`) VALUES ('triggers', '$TRIGGER_VERSION')")
        // Once per database; from then on the triggers do it.
        val done = db.query("SELECT 1 FROM `sync_state` WHERE `key` = 'identified'").use { it.moveToFirst() }
        if (!done) {
            db.beginTransaction()
            try { identifyExisting(db, tables); db.execSQL("INSERT INTO `sync_state` (`key`, `value`) VALUES ('identified', '1')"); db.setTransactionSuccessful() } finally { db.endTransaction() }
        }
    }

    /** After "Reset local data": an emptied phone starts over. It must not carry tombstones that would delete the owner's data elsewhere. */
    fun forgetEverything(db: SupportSQLiteDatabase) = listOf("sync_records", "sync_changes", "sync_conflicts", "sync_versions", "sync_peers", "sync_outbox", "sync_aliases", "sync_loose", "operations", "backup_history").forEach { db.execSQL("DELETE FROM `$it`") }
}

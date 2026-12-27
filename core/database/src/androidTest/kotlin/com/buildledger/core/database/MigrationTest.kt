package com.buildledger.core.database

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Runs every explicit migration from v1 to the current version on a real SQLite file, with data in place, and checks that
 * Room accepts the resulting schema (identity hash) and the data survives. No destructive fallback exists.
 */
@RunWith(AndroidJUnit4::class)
class MigrationTest {
    private val name = "migration-test.db"

    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), BuildLedgerDatabase::class.java)

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    /** Each run starts from a fresh file; the test database never survives between runs. */
    @org.junit.Before fun clean() { context.deleteDatabase(name) }
    @org.junit.After fun cleanUp() { context.deleteDatabase(name) }

    @Test
    fun migrateAll_keepsData() {
        helper.createDatabase(name, 1).apply {
            execSQL("INSERT INTO projects (id, name, location, clientName, projectType, startEpochDay, budgetPaise, floorsPlanned, status, notes, createdAt, updatedAt) " +
                "VALUES (1, 'Sharma Residence', 'Gurugram', '', 'New house', 20000, 45000000, 2, 'IN_PROGRESS', '', 0, 0)")
            execSQL("INSERT INTO buildings (id, projectId, name, buildingType, floorsPlanned, notes, sortOrder, createdAt) VALUES (1, 1, 'Main house', 'Main house', 2, '', 0, 0)")
            execSQL("INSERT INTO work_categories (id, name, icon, defaultPricing, defaultUnit, isCustom, sortOrder) VALUES (1, 'Plastering', 'format_paint', 'AREA', 'sq ft', 0, 4)")
            execSQL("INSERT INTO contractors (id, name, firmName, phone, trade, address, gstin, isActive, notes, createdAt, updatedAt) " +
                "VALUES (1, 'Mohan Civil Contractors', '', '9811022334', 'Plastering & Civil', '', '', 1, '', 0, 0)")
            close()
        }
        helper.runMigrationsAndValidate(name, BuildLedgerDatabase.VERSION, true, *BuildLedgerDatabase.MIGRATIONS)
        val db = Room.databaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext, BuildLedgerDatabase::class.java, name)
            .addMigrations(*BuildLedgerDatabase.MIGRATIONS).build()
        db.openHelper.writableDatabase.query("SELECT name, budgetPaise FROM projects").use { c ->
            c.moveToFirst(); assertEquals("Sharma Residence", c.getString(0)); assertEquals(45_000_000L, c.getLong(1))
        }
        db.openHelper.writableDatabase.query("SELECT COUNT(*) FROM buildings").use { c -> c.moveToFirst(); assertEquals(1, c.getInt(0)) }
        // v2: built-in categories get their group; new building footprint columns exist and start empty.
        db.openHelper.writableDatabase.query("SELECT groupName FROM work_categories WHERE name = 'Plastering'").use { c ->
            c.moveToFirst(); assertEquals(BuildLedgerDatabase.DEFAULT_CATEGORY_GROUPS.getValue("Plastering"), c.getString(0))
        }
        db.openHelper.writableDatabase.query("SELECT widthFt, lengthFt FROM buildings WHERE id = 1").use { c ->
            c.moveToFirst(); assertEquals(true, c.isNull(0)); assertEquals(true, c.isNull(1))
        }
        // v3: existing contractors keep their data; contact person starts empty and default pricing unset.
        db.openHelper.writableDatabase.query("SELECT name, contactPerson, defaultPricing FROM contractors WHERE id = 1").use { c ->
            c.moveToFirst(); assertEquals("Mohan Civil Contractors", c.getString(0)); assertEquals("", c.getString(1)); assertEquals(true, c.isNull(2))
        }
        db.close()
    }

    /** v3 → v4: holdbacks keep their ids and data; a pre-v4 full release becomes exactly one legacy release row. */
    @Test
    fun migrate3to4_convertsLegacyReleasesOnce() {
        helper.createDatabase(name, 3).apply {
            execSQL("INSERT INTO projects (id, name, location, clientName, projectType, startEpochDay, budgetPaise, floorsPlanned, status, notes, createdAt, updatedAt) " +
                "VALUES (1, 'P', '', '', 'New house', 20000, 0, 1, 'IN_PROGRESS', '', 0, 0)")
            execSQL("INSERT INTO work_categories (id, name, icon, defaultPricing, defaultUnit, isCustom, sortOrder, groupName) VALUES (1, 'Plumbing', 'plumbing', 'FIXED', '', 0, 1, 'Other work')")
            execSQL("INSERT INTO work_accounts (id, projectId, categoryId, code, name, pricing, unitRatePaise, unit, contractAmountPaise, scopeLabel, status, progressPercent, notes, createdAt, updatedAt) " +
                "VALUES (1, 1, 1, 'C', 'Plumbing', 'FIXED', 0, '', 5000000, '', 'ACTIVE', 0, '', 0, 0)")
            execSQL("INSERT INTO adjustments (id, workAccountId, kind, amountPaise, reason, epochDay, releasedEpochDay, createdAt) VALUES (10, 1, 'RETENTION', 1000000, 'Held', 20010, 20100, 5)")
            execSQL("INSERT INTO adjustments (id, workAccountId, kind, amountPaise, reason, epochDay, releasedEpochDay, createdAt) VALUES (11, 1, 'RETENTION', 250000, 'Still held', 20020, NULL, 6)")
            execSQL("INSERT INTO adjustments (id, workAccountId, kind, amountPaise, reason, epochDay, releasedEpochDay, createdAt) VALUES (12, 1, 'DISCOUNT', 100000, 'Disc', 20030, NULL, 7)")
            close()
        }
        val db = helper.runMigrationsAndValidate(name, 4, true, *BuildLedgerDatabase.MIGRATIONS)
        db.query("SELECT id, amountPaise, releasedEpochDay, contractId FROM adjustments ORDER BY id").use { c ->
            assertEquals(3, c.count)
            c.moveToFirst(); assertEquals(10L, c.getLong(0)); assertEquals(1_000_000L, c.getLong(1)); assertEquals(20100L, c.getLong(2)); assertEquals(true, c.isNull(3))
        }
        db.query("SELECT holdbackId, workAccountId, amountPaise, epochDay, operationId FROM retention_releases").use { c ->
            assertEquals(1, c.count) // only the released holdback; nothing for the held one or the discount
            c.moveToFirst()
            assertEquals(10L, c.getLong(0)); assertEquals(1L, c.getLong(1)); assertEquals(1_000_000L, c.getLong(2)); assertEquals(20100L, c.getLong(3)); assertEquals("legacy-10", c.getString(4))
        }
        db.close()
    }

    @Test
    fun migrate4to5_allocatesDirectPaymentsExactlyOnce() {
        helper.createDatabase(name, 4).apply {
            execSQL("INSERT INTO projects (id, name, location, clientName, projectType, startEpochDay, budgetPaise, floorsPlanned, status, notes, createdAt, updatedAt) " +
                "VALUES (1, 'P', '', '', 'New house', 20000, 0, 1, 'IN_PROGRESS', '', 0, 0)")
            execSQL("INSERT INTO work_categories (id, name, icon, defaultPricing, defaultUnit, isCustom, sortOrder, groupName) VALUES (1, 'Labour & Mistri', 'engineering', 'DAILY_WAGE', '', 0, 1, 'Other work')")
            execSQL("INSERT INTO work_accounts (id, projectId, categoryId, code, name, pricing, unitRatePaise, unit, contractAmountPaise, scopeLabel, status, progressPercent, notes, createdAt, updatedAt) " +
                "VALUES (1, 1, 1, 'A', 'Labour', 'DAILY_WAGE', 0, '', 0, '', 'ACTIVE', 0, '', 0, 0)")
            execSQL("INSERT INTO contractors (id, name, firmName, phone, trade, address, gstin, isActive, notes, createdAt, updatedAt, contactPerson) VALUES (7, 'Gupta', '', '', '', '', '', 1, '', 0, 0, '')")
            execSQL("INSERT INTO workers (id, name, phone, role, wageBasis, isActive, deactivatedReason, notes, createdAt, updatedAt) VALUES (3, 'Ramesh', '', 'MISTRI', 'DAILY', 1, '', '', 0, 0)")
            fun pay(id: Long, worker: String, contractor: String, type: String, amount: Long, reverses: String = "NULL", deleted: String = "NULL") =
                execSQL("INSERT INTO payments (id, projectId, workAccountId, workerId, contractorId, type, amountPaise, epochDay, mode, reference, payeeName, verification, reversesPaymentId, notes, createdAt, updatedAt, deletedAt, deleteReason) " +
                    "VALUES ($id, 1, 1, $worker, $contractor, '$type', $amount, 20010, 'CASH', '', '', 'VERIFIED', $reverses, '', $id, $id, $deleted, '')")
            pay(1, "3", "NULL", "PAYMENT", 800_000)            // direct worker payment
            pay(2, "NULL", "7", "ADVANCE", 500_000)            // contractor advance
            pay(3, "NULL", "NULL", "PAYMENT", 1_200_000)       // account-level: stays unallocated
            pay(4, "3", "NULL", "PAYMENT", 300_000)            // reversed below
            pay(5, "3", "NULL", "REVERSAL", 300_000, reverses = "4") // reversal: no allocation of its own
            pay(6, "3", "7", "PAYMENT", 100_000, deleted = "99") // deleted, names both: worker wins; kept for history
            close()
        }
        val db = helper.runMigrationsAndValidate(name, 5, true, *BuildLedgerDatabase.MIGRATIONS)
        fun rows() = db.query("SELECT paymentId, recipientKey, deltaPaise, targetPaise, operationId, workAccountId FROM payment_recipient_allocations ORDER BY paymentId").use { c ->
            buildList { while (c.moveToNext()) add(listOf(c.getLong(0), c.getString(1), c.getLong(2), c.getLong(3), c.getString(4), c.getLong(5))) }
        }
        val expected = listOf(
            listOf(1L, "W:3", 800_000L, 800_000L, "migrated-1", 1L),
            listOf(2L, "C:7", 500_000L, 500_000L, "migrated-2", 1L),
            listOf(4L, "W:3", 300_000L, 300_000L, "migrated-4", 1L),
            listOf(6L, "W:3", 100_000L, 100_000L, "migrated-6", 1L),
        )
        assertEquals(expected, rows())
        // Running the data step again (e.g. an interrupted upgrade retried) changes nothing.
        BuildLedgerDatabase.migrateDirectPayments(db)
        assertEquals(expected, rows())
        // Payments themselves are untouched.
        db.query("SELECT COUNT(*), SUM(amountPaise) FROM payments").use { c -> c.moveToFirst(); assertEquals(6, c.getInt(0)); assertEquals(3_200_000L, c.getLong(1)) }
        db.close()
    }

    @Test
    fun migrate5to6_materialsStayActive() {
        helper.createDatabase(name, 5).apply {
            execSQL("INSERT INTO projects (id, name, location, clientName, projectType, startEpochDay, budgetPaise, floorsPlanned, status, notes, createdAt, updatedAt) " +
                "VALUES (1, 'P', '', '', 'New house', 20000, 0, 1, 'IN_PROGRESS', '', 0, 0)")
            execSQL("INSERT INTO materials (id, projectId, name, category, unit, minimumStock, defaultRatePaise, wastageAllowancePercent, notes, createdAt, updatedAt) " +
                "VALUES (1, 1, 'Cement', 'Cement', 'bag', '10', 39000, '0', '', 0, 0)")
            close()
        }
        val db = helper.runMigrationsAndValidate(name, 6, true, *BuildLedgerDatabase.MIGRATIONS)
        db.query("SELECT name, defaultRatePaise, archivedAt FROM materials").use { c ->
            c.moveToFirst(); assertEquals("Cement", c.getString(0)); assertEquals(39_000L, c.getLong(1)); assertEquals(true, c.isNull(2))
        }
        db.close()
    }

    @Test
    fun migrate6to7_diaryEntriesKeepTheirText() {
        helper.createDatabase(name, 6).apply {
            execSQL("INSERT INTO projects (id, name, location, clientName, projectType, startEpochDay, budgetPaise, floorsPlanned, status, notes, createdAt, updatedAt) " +
                "VALUES (1, 'P', '', '', 'New house', 20000, 0, 1, 'IN_PROGRESS', '', 0, 0)")
            execSQL("INSERT INTO site_logs (id, projectId, epochDay, weather, headcount, workDone, materialsReceived, visitors, issues, createdAt, updatedAt) " +
                "VALUES (1, 1, 20100, 'Clear', 4, 'Plastered north wall', '', '', '', 0, 0)")
            close()
        }
        val db = helper.runMigrationsAndValidate(name, 7, true, *BuildLedgerDatabase.MIGRATIONS)
        db.query("SELECT workDone, headcount, stage FROM site_logs").use { c ->
            c.moveToFirst(); assertEquals("Plastered north wall", c.getString(0)); assertEquals(4, c.getInt(1)); assertEquals("", c.getString(2))
        }
        db.close()
    }

    /** v7 to v8: every row keeps its values and gets one permanent identity; opening again changes nothing. */
    @Test
    fun migrate7to8_everyRowGetsAPermanentIdentity() {
        val old = SyncSchema.TABLES - SyncSchema.SINCE_V10 - SyncSchema.SINCE_V11
        helper.createDatabase(name, 7).apply {
            execSQL("INSERT INTO projects (id, name, location, clientName, projectType, startEpochDay, budgetPaise, floorsPlanned, status, notes, createdAt, updatedAt) VALUES (5, 'P', '', '', 'New house', 20000, 45000000, 1, 'IN_PROGRESS', '', 0, 0)")
            listOf(1 to "Plastering", 2 to "plastering").forEach { (id, n) -> execSQL("INSERT INTO work_categories (id, name, icon, defaultPricing, defaultUnit, isCustom, sortOrder, groupName) VALUES ($id, '$n', 'x', 'AREA', '', 0, 0, '')") }
            execSQL("INSERT INTO work_categories (id, name, icon, defaultPricing, defaultUnit, isCustom, sortOrder, groupName) VALUES (3, 'Solar', 'x', 'AREA', '', 1, 0, '')")
            execSQL("INSERT INTO workers (id, name, phone, role, wageBasis, isActive, deactivatedReason, notes, createdAt, updatedAt) VALUES (9, 'Ramesh', '', 'MISTRI', 'DAILY', 1, '', '', 0, 0)")
            close()
        }
        val db = helper.runMigrationsAndValidate(name, 8, true, *BuildLedgerDatabase.MIGRATIONS)
        SyncSchema.onOpen(db, "phone-a", old)
        fun ids() = db.query("SELECT tableName, rowId, uuid, revision, deviceId FROM sync_records ORDER BY tableName, rowId").use { c -> buildList { while (c.moveToNext()) add(listOf(c.getString(0), c.getLong(1), c.getString(2), c.getLong(3), c.getString(4))) } }
        val first = ids()
        assertEquals(listOf("projects" to 5L, "work_categories" to 1L, "work_categories" to 2L, "work_categories" to 3L, "workers" to 9L), first.map { it[0] to it[1] })
        assertEquals(5, first.map { it[2] }.toSet().size); assertEquals("builtin-category-plastering", first[1][2]) // same on every phone; a duplicate gets its own
        SyncSchema.onOpen(db, "phone-a", old); assertEquals(first, ids())
        // A lost trigger is put back; a second open costs next to nothing.
        db.execSQL("DROP TRIGGER sync_payments_update"); SyncSchema.onOpen(db, "phone-a", old)
        db.query("SELECT COUNT(*) FROM sqlite_master WHERE name = 'sync_payments_update'").use { c -> c.moveToFirst(); assertEquals(1, c.getInt(0)) }
        val t = System.nanoTime(); repeat(20) { SyncSchema.onOpen(db, "phone-a", old) }; val each = (System.nanoTime() - t) / 20_000_000.0
        android.util.Log.i("BLPerf", "SyncSchema.onOpen, nothing to do: %.2f ms".format(each)); assertEquals("fast: $each ms", true, each < 20)
        db.query("SELECT name, budgetPaise FROM projects").use { c -> c.moveToFirst(); assertEquals("P", c.getString(0)); assertEquals(45_000_000L, c.getLong(1)) }
        db.close()
    }

    @Test
    fun triggers_countRevisions_keepTombstones_andFollowTransactions() {
        val db = helper.createDatabase(name, 12); db.execSQL("PRAGMA foreign_keys = ON"); SyncSchema.onOpen(db, "phone-a")
        fun project(id: Int) = db.execSQL("INSERT INTO projects (id, name, location, clientName, projectType, startEpochDay, budgetPaise, floorsPlanned, status, notes, createdAt, updatedAt) VALUES ($id, 'P$id', '', '', 'New house', 20000, 0, 1, 'IN_PROGRESS', '', 0, 0)")
        fun rec(t: String, id: Int) = db.query("SELECT revision, deletedAt IS NOT NULL, deviceId, uuid FROM sync_records WHERE tableName='$t' AND rowId=$id").use { c -> if (c.moveToFirst()) listOf(c.getLong(0), c.getInt(1), c.getString(2), c.getString(3)) else null }
        project(1); db.execSQL("INSERT INTO buildings (id, projectId, name, buildingType, floorsPlanned, notes, sortOrder, createdAt) VALUES (1, 1, 'B', '', 1, '', 0, 0)")
        val uuid = rec("projects", 1)!![3]; assertEquals(32, (uuid as String).length)
        db.execSQL("UPDATE projects SET name = 'Q' WHERE id = 1"); assertEquals(listOf(2L, 0, "phone-a", uuid), rec("projects", 1))
        // Rolled back: no trace.
        db.beginTransaction(); project(2); db.endTransaction(); assertEquals(null, rec("projects", 2))
        // Another phone's changes are written without being logged as ours.
        db.execSQL("INSERT INTO sync_state (`key`, `value`) VALUES ('applying', '1')"); project(3); assertEquals(null, rec("projects", 3)); db.execSQL("DELETE FROM sync_state WHERE `key` = 'applying'")
        // Deleting the project also leaves a tombstone for the building that went with it.
        db.execSQL("DELETE FROM projects WHERE id = 1"); assertEquals(listOf(3L, 1, "phone-a", uuid), rec("projects", 1)); assertEquals(1, rec("buildings", 1)!![1])
        db.query("SELECT COUNT(*) FROM sync_changes").use { c -> c.moveToFirst(); assertEquals("one line per changed row", 2, c.getInt(0)) }
        db.close()
    }

    /** Room writes "INSERT OR ABORT" and "UPDATE OR ABORT", and that rule reaches into triggers. Every kind of row must survive being changed again and again. */
    @Test
    fun everyTable_canBeChangedRepeatedly_withRoomsConflictRules() {
        val db = helper.createDatabase(name, 12); db.execSQL("PRAGMA foreign_keys = OFF"); SyncSchema.onOpen(db, "phone-a")
        SyncSchema.TABLES.forEach { t ->
            // A row with a harmless value in every required column.
            val cols = db.query("PRAGMA table_info(`$t`)").use { c -> buildList { while (c.moveToNext()) add(Triple(c.getString(1), c.getString(2), c.getInt(3) == 1)) } }.filter { it.first != "id" && it.third }
            val values = cols.joinToString { (_, type, _) -> if (type == "TEXT") "'1'" else "1" }
            db.execSQL("INSERT OR ABORT INTO `$t` (id, ${cols.joinToString { "`${it.first}`" }}) VALUES (77, $values)")
            repeat(3) { db.execSQL("UPDATE OR ABORT `$t` SET `${cols.first().first}` = `${cols.first().first}` WHERE id = 77") }
            db.query("SELECT revision FROM sync_records WHERE tableName = '$t' AND rowId = 77").use { c -> c.moveToFirst(); assertEquals(t, 4L, c.getLong(0)) }
            db.execSQL("DELETE FROM `$t` WHERE id = 77")
        }
        db.query("SELECT COUNT(*) FROM sync_changes").use { c -> c.moveToFirst(); assertEquals(SyncSchema.TABLES.size, c.getInt(0)) }
        // A built-in category removed and added again gets its shared identity back.
        db.execSQL("INSERT OR ABORT INTO work_categories (id, name, icon, defaultPricing, defaultUnit, isCustom, sortOrder, groupName) VALUES (1, 'Paint', 'x', 'AREA', '', 0, 0, '')"); db.execSQL("DELETE FROM work_categories")
        db.execSQL("INSERT OR ABORT INTO work_categories (id, name, icon, defaultPricing, defaultUnit, isCustom, sortOrder, groupName) VALUES (2, 'Paint', 'x', 'AREA', '', 0, 0, '')")
        db.query("SELECT rowId FROM sync_records WHERE uuid = 'builtin-category-paint'").use { c -> c.moveToFirst(); assertEquals(2, c.getInt(0)) }
        db.close()
    }

    @Test
    fun everyTableIsEitherSyncedOrDeliberatelyLocal() {
        val db = helper.createDatabase(name, BuildLedgerDatabase.VERSION)
        val tables = db.query("SELECT name FROM sqlite_master WHERE type = 'table'").use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
            .filter { it != "android_metadata" && it != "room_master_table" && !it.startsWith("sqlite_") && !it.startsWith("search_index_") }.toSet()
        assertEquals(tables, (SyncSchema.TABLES + SyncSchema.LOCAL_ONLY).toSet()); assertEquals(SyncSchema.TABLES.size, SyncSchema.TABLES.toSet().size)
        db.close()
    }

    /** v8 to v9: identities, revisions and open conflicts stay as they are. */
    @Test
    fun migrate8to9_keepsIdentities() {
        val old = SyncSchema.TABLES - SyncSchema.SINCE_V10 - SyncSchema.SINCE_V11
        helper.createDatabase(name, 8).apply {
            SyncSchema.onOpen(this, "phone-a", old)
            execSQL("INSERT INTO projects (id, name, location, clientName, projectType, startEpochDay, budgetPaise, floorsPlanned, status, notes, createdAt, updatedAt) VALUES (5, 'P', '', '', 'New house', 20000, 45000000, 1, 'IN_PROGRESS', '', 0, 0)")
            execSQL("INSERT INTO sync_conflicts (tableName, uuid, localJson, remoteJson, remoteDeviceId, remoteRevision, detectedAt, resolution) VALUES ('projects', 'u', '{}', '{}', 'b', 2, 1, '')")
            close()
        }
        val db = helper.runMigrationsAndValidate(name, 9, true, *BuildLedgerDatabase.MIGRATIONS)
        db.query("SELECT p.name, p.budgetPaise, s.revision, length(s.uuid), (SELECT kind FROM sync_conflicts) FROM projects p JOIN sync_records s ON s.tableName = 'projects' AND s.rowId = p.id").use { c ->
            c.moveToFirst(); assertEquals(listOf("P", "45000000", "1", "32", "EDIT"), (0..4).map(c::getString)) }
        db.close()
    }

    /** v9 to v10: stages keep their name, percent and dates; the new columns start empty. */
    @Test
    fun migrate9to10_keepsStagesAndBudget() {
        helper.createDatabase(name, 9).apply {
            execSQL("INSERT INTO projects (id, name, location, clientName, projectType, startEpochDay, budgetPaise, floorsPlanned, status, notes, createdAt, updatedAt) VALUES (5, 'P', '', '', 'New house', 20000, 45000000, 1, 'IN_PROGRESS', '', 0, 0)")
            execSQL("INSERT INTO work_progress (id, projectId, stage, percent, plannedStartEpochDay, sortOrder, notes, updatedAt) VALUES (3, 5, 'Foundation', 70, 20001, 1, 'n', 0)"); close()
        }
        val db = helper.runMigrationsAndValidate(name, 10, true, *BuildLedgerDatabase.MIGRATIONS); SyncSchema.onOpen(db, "phone-a", SyncSchema.TABLES - SyncSchema.SINCE_V11)
        db.query("SELECT p.budgetPaise, p.contingencyBp, w.stage, w.percent, w.plannedStartEpochDay, w.skipped, w.startedEpochDay, w.budgetPaise, w.days FROM work_progress w JOIN projects p ON p.id = w.projectId").use { c -> c.moveToFirst(); assertEquals(listOf("45000000", "0", "Foundation", "70", "20001", "0", null, "0", "0"), (0..8).map(c::getString)) }
        db.close()
    }

    /** v10 to v11: snags keep everything; and the whole way from version 1 ends in the schema of a new installation. */
    @Test
    fun migrate10to11_keepsSnags_andTheLongWayWorks() {
        helper.createDatabase(name, 10).apply {
            execSQL("INSERT INTO projects (id, name, location, clientName, projectType, startEpochDay, budgetPaise, floorsPlanned, status, notes, createdAt, updatedAt) VALUES (5, 'P', '', '', 'New house', 20000, 1, 1, 'IN_PROGRESS', '', 0, 0)")
            execSQL("INSERT INTO site_issues (id, projectId, title, description, location, severity, status, assignee, reportedEpochDay, createdAt, updatedAt) VALUES (4, 5, 'Crack', 'd', 'Hall', 'HIGH', 'OPEN', 'Ravi', 20001, 0, 0)"); close()
        }
        val db = helper.runMigrationsAndValidate(name, 11, true, *BuildLedgerDatabase.MIGRATIONS); SyncSchema.onOpen(db, "phone-a")
        db.query("SELECT title, severity, assignee, correctiveAction, checkedBy FROM site_issues").use { c -> c.moveToFirst(); assertEquals(listOf("Crack", "HIGH", "Ravi", "", ""), (0..4).map(c::getString)) }; db.close()
        helper.createDatabase("$name-1", 1).close(); helper.runMigrationsAndValidate("$name-1", 12, true, *BuildLedgerDatabase.MIGRATIONS).close()
    }

    /** v11 to v12: the 2.0.0 candidate's database is taken over with its ids. */
    @Test
    fun migrate11to12_keepsIds() {
        helper.createDatabase(name, 11).apply { execSQL("INSERT INTO sync_aliases (uuid, canonical) VALUES ('b', 'a')"); execSQL("INSERT INTO sync_versions (uuid, vector) VALUES ('a', 'x:3')"); close() }
        val db = helper.runMigrationsAndValidate(name, 12, true, *BuildLedgerDatabase.MIGRATIONS)
        db.query("SELECT a.canonical, a.told, v.vector, (SELECT COUNT(*) FROM sync_loose) FROM sync_aliases a JOIN sync_versions v ON v.uuid = a.canonical").use { c -> c.moveToFirst(); assertEquals(listOf("a", "0", "x:3", "0"), (0..3).map(c::getString)) }; db.close()
    }

    /** v12 to v13, as in 2.0.0 to 2.1.0: every worker keeps role, wage and days; nobody has a name of their own yet. Writing one is a change that other phones get. */
    @Test
    fun migrate12to13_keepsWorkers() {
        helper.createDatabase(name, 12).apply { SyncSchema.onOpen(this, "phone-a")
            execSQL("INSERT INTO workers (id, name, phone, role, wageBasis, isActive, deactivatedReason, joinedEpochDay, notes, createdAt, updatedAt) VALUES (4, 'Ramesh', '98', 'MISTRI', 'DAILY', 1, '', 20000, 'n', 1, 2), (5, 'Ravi', '', 'OTHER', 'HOURLY', 0, 'left', NULL, '', 1, 2)")
            execSQL("INSERT INTO rate_history (id, workerId, dailyRatePaise, hourlyRatePaise, overtimeRatePerHourPaise, effectiveFromEpochDay, reason, createdAt) VALUES (7, 4, 80000, 0, 10000, 20000, 'Joining rate', 1)"); close() }
        val db = helper.runMigrationsAndValidate(name, 13, true, *BuildLedgerDatabase.MIGRATIONS); SyncSchema.onOpen(db, "phone-a")
        fun rows(sql: String) = db.query(sql).use { c -> buildList { while (c.moveToNext()) add((0 until c.columnCount).map { c.getString(it) }) } }
        assertEquals(listOf(listOf("4", "Ramesh", "98", "MISTRI", "DAILY", "1", "", "20000", "n", ""), listOf("5", "Ravi", "", "OTHER", "HOURLY", "0", "left", null, "", "")), rows("SELECT id, name, phone, role, wageBasis, isActive, deactivatedReason, joinedEpochDay, notes, trade FROM workers ORDER BY id"))
        assertEquals(listOf(listOf("4", "80000", "10000")), rows("SELECT workerId, dailyRatePaise, overtimeRatePerHourPaise FROM rate_history"))
        val before = rows("SELECT rowId, uuid, revision FROM sync_records WHERE tableName = 'workers' ORDER BY rowId"); assertEquals(listOf("1", "1"), before.map { it[2] })
        db.execSQL("UPDATE workers SET trade = 'Putty mistri' WHERE id = 5"); assertEquals(listOf(before[0], before[1].dropLast(1) + "2"), rows("SELECT rowId, uuid, revision FROM sync_records WHERE tableName = 'workers' ORDER BY rowId")); db.close()
    }
}

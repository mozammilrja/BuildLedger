package com.buildledger.app

import android.content.Context
import android.content.ContextWrapper
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.buildledger.core.backup.AutoBackup
import com.buildledger.core.backup.BackupManager
import com.buildledger.core.common.Outcome
import com.buildledger.core.common.SystemTimeSource
import com.buildledger.core.data.di.DatabaseFactory
import com.buildledger.core.data.files.FileStore
import com.buildledger.core.data.prefs.PreferencesFile
import com.buildledger.core.data.prefs.UserPreferencesRepository
import com.buildledger.core.data.reminders.ReminderScheduler
import com.buildledger.core.data.repo.FinanceRepository
import com.buildledger.core.data.repo.LedgerRepository
import com.buildledger.core.data.repo.ProjectRepository
import com.buildledger.core.data.repo.Recorder
import com.buildledger.core.data.repo.ReminderRepository
import com.buildledger.core.data.repo.VaultRepository
import com.buildledger.core.database.BuildLedgerDatabase
import com.buildledger.core.database.entity.ProjectEntity
import com.buildledger.core.security.DatabaseKeyProvider
import com.buildledger.core.security.RecoveryVault
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import java.io.File
import java.time.LocalDate

/** A simulated phone: its own folders, keys, database and settings. Nothing is shared with another one. */
class TestPhone(base: Context, private val root: File, val name: String, private val stayOpen: Boolean = false) {
    val ctx = object : ContextWrapper(base) {
        private fun dir(n: String) = File(root, "$name/$n").apply { mkdirs() }
        override fun getApplicationContext(): Context = this
        override fun getFilesDir() = dir("files"); override fun getNoBackupFilesDir() = dir("no_backup"); override fun getCacheDir() = dir("cache")
        override fun getDatabasePath(n: String): File = if (n.startsWith("/")) File(n) else File(dir("databases"), n)
    }
    val vault = RecoveryVault.get(ctx)
    private var open: Running? = null
    /** Runs the app. With [stayOpen] it goes on running until [stop]; opening the encrypted database takes a while. */
    fun <T> on(block: suspend Running.() -> T): T { val r = open ?: Running(ctx).also { if (stayOpen) open = it }; return try { runBlocking { r.block() } } finally { if (!stayOpen) r.close() } }
    companion object { /** Moves the clock of all simulated phones. */ @Volatile var laterMs = 0L }
    fun stop() { open?.close(); open = null }
}
/** The app running on a [TestPhone]. */
class Running(val ctx: Context) {
    private val job = Job(); private val time: com.buildledger.core.common.TimeSource = object : com.buildledger.core.common.TimeSource by SystemTimeSource() { override fun nowMillis() = System.currentTimeMillis() + TestPhone.laterMs }
    val prefs = UserPreferencesRepository(PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) { PreferencesFile.of(ctx) })
    private val keys = DatabaseKeyProvider(ctx)
    val db: BuildLedgerDatabase = DatabaseFactory.open(ctx, keys.passphrase())
    private val rec = Recorder(db.siteDao(), time); val files = FileStore(ctx, Dispatchers.IO)
    val projects = ProjectRepository(db, db.projectDao(), prefs, rec, time)
    val finance = FinanceRepository(db.projectDao(), db.workforceDao(), db.ledgerDao(), db.materialDao(), db.siteDao(), db.retentionDao(), db.allocationDao(), Dispatchers.Default)
    val ledger = LedgerRepository(db, db.ledgerDao(), finance, rec, time); val vault = VaultRepository(db, db.siteDao(), files, rec, time)
    val payees = com.buildledger.core.data.repo.AllocationRepository(db, db.allocationDao(), db.ledgerDao(), rec, time)
    private val reminders = ReminderRepository(db.siteDao(), ReminderScheduler(ctx), rec, time, prefs)
    val manager = BackupManager(ctx, db, keys, files, prefs, reminders, time, Dispatchers.IO)
    val engine = com.buildledger.core.data.sync.SyncEngine(ctx, db, time)
    val sync = com.buildledger.core.backup.CloudSync(ctx, engine, files, prefs, ledger, db.ledgerDao(), reminders, time)
    val auto = AutoBackup(ctx, manager, prefs, db.syncDao(), time)
    val cloud = com.buildledger.core.backup.CloudBackup(ctx, manager, files, prefs, db.syncDao(), time, engine)
    suspend fun project(n: String) = (projects.saveProject(ProjectEntity(name = n, startEpochDay = LocalDate.now().toEpochDay(), createdAt = 0, updatedAt = 0)) as Outcome.Success).value
    val site = com.buildledger.core.data.repo.SiteRepository(db, db.siteDao(), ledger, rec, time)
    val plan = com.buildledger.core.data.repo.PlanRepository(db, db.planDao(), db.projectDao(), finance, site, rec, time)
    val materials = com.buildledger.core.data.repo.MaterialRepository(db, db.materialDao(), rec, time)
    val house = com.buildledger.core.data.repo.HouseRepository(db, db.quoteDao(), finance, projects, materials, site, rec, time)
    val reports = com.buildledger.core.reporting.ReportRepository(projects, finance, com.buildledger.core.data.repo.WorkforceRepository(db, db.workforceDao(), rec, time), materials, vault, time, com.buildledger.core.reporting.PlanReports(plan, house, time))
    val seeder = com.buildledger.core.data.repo.DemoDataSeeder(projects, db.projectDao(), com.buildledger.core.data.repo.WorkforceRepository(db, db.workforceDao(), rec, time), ledger, site, time)
    /** Adds a row with harmless values in the required columns not given. */
    fun add(table: String, vararg given: Pair<String, Any?>): Long {
        val sql = db.openHelper.writableDatabase; val g = given.toMap()
        val need = sql.query("PRAGMA table_info(`$table`)").use { c -> buildMap<String, Any> { while (c.moveToNext()) if (c.getInt(3) == 1 && c.getString(1) != "id") put(c.getString(1), if (c.getString(2) == "TEXT") "" else 0L) } }
        val all = need + g
        return sql.compileStatement("INSERT INTO `$table` (${all.keys.joinToString { "`$it`" }}) VALUES (${all.keys.joinToString { "?" }})").use { s ->
            all.values.forEachIndexed { i, v -> when (v) { null -> s.bindNull(i + 1); is Long -> s.bindLong(i + 1, v); else -> s.bindString(i + 1, "$v") } }; s.executeInsert() }
    }
    fun one(sql: String) = query(sql).single()
    fun exec(sql: String) = db.openHelper.writableDatabase.execSQL(sql)
    fun query(sql: String): List<String> = db.openHelper.readableDatabase.query(sql).use { c -> buildList { while (c.moveToNext()) add((0 until c.columnCount).joinToString("|") { c.getString(it) ?: "-" }) } }
    fun close() = runBlocking { db.close(); job.cancelAndJoin() }
}

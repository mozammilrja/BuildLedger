package com.buildledger.app

import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.buildledger.core.backup.BackupManager
import com.buildledger.core.backup.RestoreJournal
import com.buildledger.core.backup.RestoreResult
import com.buildledger.core.common.Outcome
import com.buildledger.core.common.SystemTimeSource
import com.buildledger.core.data.di.DatabaseFactory
import com.buildledger.core.data.files.FileStore
import com.buildledger.core.data.prefs.PreferencesFile
import com.buildledger.core.data.prefs.UserPreferencesRepository
import com.buildledger.core.data.reminders.ReminderScheduler
import com.buildledger.core.data.repo.ProjectRepository
import com.buildledger.core.data.repo.Recorder
import com.buildledger.core.data.repo.ReminderRepository
import com.buildledger.core.data.repo.VaultRepository
import com.buildledger.core.database.BuildLedgerDatabase
import com.buildledger.core.database.entity.ProjectEntity
import com.buildledger.core.model.AttachmentKind
import com.buildledger.core.model.ThemePreference
import com.buildledger.core.security.DatabaseKeyProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate

/** Encrypted backup and restore with SQLCipher, the Keystore and DataStore, in folders of its own (not the app's data). */
@RunWith(AndroidJUnit4::class)
class BackupRestoreTest {
    private val base = InstrumentationRegistry.getInstrumentation().targetContext
    private val root = File(base.cacheDir, "restore-test")
    private val ctx = object : ContextWrapper(base) {
        private fun dir(n: String) = File(root, n).apply { mkdirs() }
        override fun getApplicationContext(): Context = this
        override fun getFilesDir() = dir("files")
        override fun getNoBackupFilesDir() = dir("no_backup")
        override fun getCacheDir() = dir("cache")
        override fun getDatabasePath(name: String): File = if (name.startsWith("/")) File(name) else File(dir("databases"), name)
    }
    private val backup = File(root, "test.blbak")
    private val password get() = "correct horse".toCharArray()

    /** One "app start" on the isolated folders. */
    private inner class Session {
        private val job = Job()
        val prefs = UserPreferencesRepository(PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) { PreferencesFile.of(ctx) })
        private val keys = DatabaseKeyProvider(ctx)
        val db: BuildLedgerDatabase = DatabaseFactory.open(ctx, keys.passphrase())
        private val time = SystemTimeSource()
        private val rec = Recorder(db.siteDao(), time)
        private val files = FileStore(ctx, Dispatchers.IO)
        val projects = ProjectRepository(db, db.projectDao(), prefs, rec, time)
        val vault = VaultRepository(db, db.siteDao(), files, rec, time)
        val manager = BackupManager(ctx, db, keys, files, prefs, ReminderRepository(db.siteDao(), ReminderScheduler(ctx), rec, time, prefs), time, Dispatchers.IO)
        suspend fun addProject(name: String) = (projects.saveProject(ProjectEntity(name = name, startEpochDay = LocalDate.now().toEpochDay(), createdAt = 0, updatedAt = 0)) as Outcome.Success).value
        suspend fun addFile(project: Long, name: String, text: String) {
            val f = File(ctx.cacheDir, name).apply { writeText(text) }
            assertTrue(vault.importFile(f, name, "application/pdf", project, AttachmentKind.BILL, name) is Outcome.Success)
        }
        suspend fun projectNames(): List<String> = db.openHelper.readableDatabase.query("SELECT name FROM projects ORDER BY name").use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
        fun attachments(): Map<String, String> = db.openHelper.readableDatabase.query("SELECT originalName, relativePath FROM attachments").use { c ->
            buildMap { while (c.moveToNext()) put(c.getString(0), files.open(files.resolve(c.getString(1))).bufferedReader().use { it.readText() }) } }
        fun close() = runBlocking { db.close(); job.cancelAndJoin() }
    }
    private fun <T> session(block: suspend Session.() -> T): T { val s = Session(); return try { runBlocking { s.block() } } finally { s.close() } }

    @Before fun setUp() { root.deleteRecursively(); root.mkdirs() }
    @After fun tearDown() { root.deleteRecursively() }

    /** "Backed up" project, one file and a dark theme are saved; then everything changes. */
    private fun backUpThenChange() = session {
        val p = addProject("Backed up"); addFile(p, "bill.pdf", "bill-1"); prefs.setTheme(ThemePreference.DARK); prefs.setAppLock(true, "device-hash")
        manager.createBackup(Uri.fromFile(backup), password, "test").getOrThrow()
        val q = addProject("Later work"); addFile(q, "later.pdf", "later-1"); prefs.setTheme(ThemePreference.LIGHT)
    }
    private fun assertChangedDataIntact() = session {
        assertEquals(listOf("Backed up", "Later work"), projectNames()); assertEquals(mapOf("bill.pdf" to "bill-1", "later.pdf" to "later-1"), attachments())
        assertEquals(ThemePreference.LIGHT, prefs.current().theme)
    }

    @Test fun roundTrip_restoresRecordsFilesAndSettingsTogether() {
        backUpThenChange()
        session { val r = manager.restore(Uri.fromFile(backup), password); assertTrue("$r", r is RestoreResult.Success) }
        assertChangedDataIntact() // staged only
        RestoreJournal.recover(ctx); assertFalse(RestoreJournal.blocked); assertTrue(RestoreJournal.isPending(ctx))
        session {
            manager.confirmPendingRestore(); assertFalse(RestoreJournal.isPending(ctx))
            assertEquals(listOf("Backed up"), projectNames()); assertEquals(mapOf("bill.pdf" to "bill-1"), attachments())
            assertTrue("restored files are encrypted again", File(ctx.filesDir, "attachments").listFiles()!!.all { com.buildledger.core.security.SecureFiles.get(ctx).isEncrypted(it) })
            val p = prefs.current(); assertEquals(ThemePreference.DARK, p.theme); assertTrue(p.appLockEnabled); assertEquals("device-hash", p.pinHash)
        }
        assertFalse(File(ctx.noBackupFilesDir, "restore/previous").exists())
    }

    @Test fun restoredDatabaseThatWontOpen_putsRecordsFilesAndSettingsBack() {
        backUpThenChange()
        session { val r = manager.restore(Uri.fromFile(backup), password); assertTrue("$r", r is RestoreResult.Success) }
        RestoreJournal.recover(ctx)
        ctx.getDatabasePath(BuildLedgerDatabase.NAME).writeText("not a database")
        val s = Session(); runBlocking { s.manager.confirmPendingRestore() }; runCatching { s.close() }
        RestoreJournal.recover(ctx)
        assertFalse(RestoreJournal.isPending(ctx)); assertNotNull(RestoreJournal.lastFailure(ctx)); assertChangedDataIntact()
    }

    @Test fun wrongPasswordDamagedAndTruncatedFiles_changeNothing() {
        backUpThenChange()
        val good = backup.readBytes()
        fun attempt(pw: CharArray) { session { assertTrue(manager.restore(Uri.fromFile(backup), pw) is RestoreResult.Error) }; RestoreJournal.recover(ctx); assertChangedDataIntact() }
        attempt("wrong password".toCharArray())
        backup.writeBytes(good.copyOf().also { it[it.size / 2] = (it[it.size / 2] + 1).toByte() }); attempt(password)
        backup.writeBytes(good.copyOf(good.size / 2)); attempt(password)
        backup.writeText("something else"); attempt(password)
        assertFalse(File(ctx.noBackupFilesDir, "backup-staging").exists())
    }
}

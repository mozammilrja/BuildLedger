package com.buildledger.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.buildledger.core.backup.CloudBackupResult
import com.buildledger.core.backup.RestoreJournal
import com.buildledger.core.backup.RestoreResult
import com.buildledger.core.cloud.CloudProblem
import com.buildledger.core.database.entity.ExpenseEntity
import com.buildledger.core.model.AttachmentKind
import com.buildledger.core.model.ExpenseCategory
import com.buildledger.core.testing.FolderCloud
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Cloud backups between simulated phones that share nothing but the storage account. */
@RunWith(AndroidJUnit4::class)
class CloudBackupTest {
    private val base = InstrumentationRegistry.getInstrumentation().targetContext
    private val root = File(base.cacheDir, "cloud-backup-test")
    private val cloud by lazy { FolderCloud(File(root, "account")) }
    private val pw get() = "correct horse".toCharArray()
    @Before fun setUp() { root.deleteRecursively(); root.mkdirs() }
    @After fun tearDown() { root.deleteRecursively() }
    private fun phone(n: String) = TestPhone(base, root, n)

    private suspend fun Running.photo(project: Long, text: String) { val f = File(root, "p.txt").apply { writeText(text) }; vault.importFile(f, "$text.pdf", "application/pdf", project, AttachmentKind.BILL, text); f.delete() }
    private suspend fun Running.expense(project: Long, title: String, paise: Long) = ledger.saveExpense(ExpenseEntity(projectId = project, category = ExpenseCategory.entries.first(), title = title, amountPaise = paise, paidPaise = paise, epochDay = 20_000, createdAt = 0, updatedAt = 0))
    private fun snaps() = cloud.all().filter { "/snap/" in it.name }; private fun photos() = cloud.all().filter { "/file/" in it.name }

    @Test fun lostPhone_isReplacedFromTheCloud_withTheRecoveryKey() {
        val old = phone("old"); val key = old.vault.create(pw)
        old.on {
            val p = project("Secret Residence"); photo(p, "bill one"); photo(p, "bill two"); expense(p, "Sand", 1_200_00)
            val r = cloud.run(this@CloudBackupTest.cloud, old.vault); assertEquals("$r", 2, (r as CloudBackupResult.Done).uploadedFiles)
            // Unchanged: nothing is sent. One more photo: only that one.
            assertEquals(CloudBackupResult.NothingNew, cloud.run(this@CloudBackupTest.cloud, old.vault)); photo(p, "bill three")
            assertEquals(1, (cloud.run(this@CloudBackupTest.cloud, old.vault) as CloudBackupResult.Done).uploadedFiles)
            assertEquals("folder backups don't mistake cloud backups for their own", "0", query("SELECT COUNT(*) FROM backup_history WHERE automatic = 1 AND uri NOT LIKE 'cloud:%'").single())
        }
        assertEquals(3, photos().size); assertEquals(2, snaps().size)
        // The storage service sees neither contents nor names.
        cloud.all().forEach { f -> val raw = cloud.raw(f).readBytes().toString(Charsets.ISO_8859_1); listOf("Secret Residence", "Sand", "bill one", "SQLite format").forEach { assertFalse("$it readable in ${f.name}", it in raw || it in f.name) } }
        File(root, "old").deleteRecursively()

        val new = phone("new")
        new.on {
            val all = cloud.snapshots(this@CloudBackupTest.cloud); assertEquals(2, all.size); assertFalse(all.any { it.thisPhone })
            assertTrue(cloud.restore(this@CloudBackupTest.cloud, all.first(), "not the password".toCharArray()) is RestoreResult.Error)
            val r = cloud.restore(this@CloudBackupTest.cloud, all.first(), key.toCharArray()); assertTrue("$r", r is RestoreResult.Success)
        }
        RestoreJournal.recover(new.ctx)
        new.on {
            manager.confirmPendingRestore()
            assertEquals(listOf("Secret Residence"), query("SELECT name FROM projects")); assertEquals(listOf("Sand|120000"), query("SELECT title, amountPaise FROM expenses"))
            assertEquals(setOf("bill one", "bill two", "bill three"), query("SELECT relativePath FROM attachments").map { files.open(files.resolve(it)).bufferedReader().use { r -> r.readText() } }.toSet())
            // It goes on in the same vault: what is already there isn't sent again.
            project("Second"); val r = cloud.run(this@CloudBackupTest.cloud, new.vault); assertEquals("$r", 0, (r as CloudBackupResult.Done).uploadedFiles)
        }
        assertEquals(3, photos().size); assertEquals(3, snaps().size)
    }

    @Test fun interruptedBackup_showsNothing_andTheNextOneContinues() {
        val p = phone("p"); p.vault.create(pw)
        p.on {
            val h = project("House"); repeat(4) { photo(h, "photo $it") }; val c = this@CloudBackupTest.cloud
            c.uploadsLeft = 2; val r = cloud.run(c, p.vault) as CloudBackupResult.Failed; assertTrue(r.temporary)
            assertEquals("half a backup is never offered", 0, cloud.snapshots(c).size); assertEquals(2, photos().size); assertEquals(-1L, prefs.current().cloudSeq)
            c.uploadsLeft = -1; assertEquals("only the missing ones", 2, (cloud.run(c, p.vault) as CloudBackupResult.Done).uploadedFiles); assertEquals(4, photos().size)
            // Space and permission problems are kept in the history; a missing connection isn't a failure to report.
            project("x"); c.problem = CloudProblem.STORAGE_FULL; assertFalse((cloud.run(c, p.vault) as CloudBackupResult.Failed).temporary); c.problem = CloudProblem.OFFLINE; assertTrue((cloud.run(c, p.vault) as CloudBackupResult.Failed).temporary)
            assertEquals("1", query("SELECT COUNT(*) FROM backup_history WHERE error <> ''").single()); assertEquals(1, snaps().size)
            assertTrue("nothing half stays on the phone", File(ctx.cacheDir, "cloud").listFiles().orEmpty().isEmpty())
        }
    }

    @Test fun damagedOrMissingFiles_changeNothing() {
        val a = phone("a"); a.vault.create(pw); a.on { val h = project("House"); photo(h, "one"); photo(h, "two"); assertTrue(cloud.run(this@CloudBackupTest.cloud, a.vault) is CloudBackupResult.Done) }
        val b = phone("b"); val c = cloud
        fun attempt(what: String) = b.on { val r = cloud.restore(c, cloud.snapshots(c).first(), pw); assertTrue("$what: $r", r is RestoreResult.Error) }.also { RestoreJournal.recover(b.ctx); b.on { assertEquals("Mine", query("SELECT name FROM projects").single()) } }
        b.on { project("Mine") }
        val (x, y) = photos().map(c::raw); val was = x.readBytes()
        x.writeBytes(was.copyOf().also { it[it.size - 3] = (it[it.size - 3] + 1).toByte() }); attempt("changed photo")
        x.writeBytes(y.readBytes()); attempt("two photos swapped"); x.delete(); attempt("photo missing"); x.writeBytes(was)
        val s = c.raw(snaps().single()); val sb = s.readBytes(); s.writeBytes(sb.copyOf(sb.size / 2)); attempt("snapshot cut off"); s.writeBytes(sb)
        b.on { assertTrue(cloud.restore(c, cloud.snapshots(c).first(), pw) is RestoreResult.Success) }
    }

    @Test fun oldSnapshots_areRemoved_butOnlyThisPhones_andAnotherAccountStartsOver() {
        val a = phone("a"); a.vault.create(pw); val other = phone("other"); other.vault.create(pw); val c = cloud
        other.on { project("Theirs"); assertTrue(cloud.run(c, other.vault) is CloudBackupResult.Done) }
        a.on {
            prefs.setCloudAccount("one@example.com")
            repeat(9) { i -> project("P$i"); assertTrue(cloud.run(c, a.vault) is CloudBackupResult.Done) }
            val all = cloud.snapshots(c); assertEquals(7, all.count { it.thisPhone }); assertEquals(1, all.count { !it.thisPhone })
            assertEquals(CloudBackupResult.NothingNew, cloud.run(c, a.vault)); prefs.setCloudAccount("two@example.com")
            val second = FolderCloud(File(root, "account2")); assertTrue(cloud.run(second, a.vault) is CloudBackupResult.Done); assertEquals(1, second.all().size)
            prefs.setCloudAccount(""); assertFalse(prefs.current().cloudBackup); assertEquals("9", query("SELECT COUNT(*) FROM projects").single())
        }
    }
}

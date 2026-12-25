package com.buildledger.app

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.buildledger.core.backup.AutoBackupResult
import com.buildledger.core.backup.BackupPlace
import com.buildledger.core.backup.RestoreJournal
import com.buildledger.core.backup.RestoreResult
import com.buildledger.core.common.Outcome
import com.buildledger.core.database.entity.ExpenseEntity
import com.buildledger.core.database.entity.PaymentEntity
import com.buildledger.core.database.entity.WorkAccountEntity
import com.buildledger.core.model.AttachmentKind
import com.buildledger.core.model.ExpenseCategory
import com.buildledger.core.model.PaymentMode
import com.buildledger.core.model.PaymentType
import com.buildledger.core.model.PricingMethod
import com.buildledger.core.security.SecureFiles
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Two "phones" in folders of their own: nothing is shared between them but the backup file. */
@RunWith(AndroidJUnit4::class)
class LostPhoneTest {
    private val base = InstrumentationRegistry.getInstrumentation().targetContext
    private val root = File(base.cacheDir, "lost-phone-test")
    private val sd = File(root, "sdcard")
    @Before fun setUp() { root.deleteRecursively(); sd.mkdirs() }
    @After fun tearDown() { root.deleteRecursively() }

    private fun Phone(name: String) = TestPhone(base, root, name)
    private inner class SdCard(var broken: Boolean = false) : BackupPlace {
        override fun create(name: String): Uri { check(!broken) { "The backup folder can't be used any more. Choose it again." }; return Uri.fromFile(File(sd, name).apply { createNewFile() }) }
        override fun size(file: Uri) = File(file.path!!).length(); override fun delete(file: Uri) = File(file.path!!).delete()
    }
    private fun blbaks() = sd.listFiles()!!.filter { it.name.endsWith(".blbak") }

    @Test fun lostPhone_recoversEverythingWithTheRecoveryKeyAlone() {
        val old = Phone("old"); val key = old.vault.create("correct horse".toCharArray()); val ids: List<String>
        old.on {
            val p = project("My house"); val bill = File(sd, "b.txt").apply { writeText("bill 22400") }
            vault.importFile(bill, "bill.pdf", "application/pdf", p, AttachmentKind.BILL, "Cement"); bill.delete()
            ledger.saveExpense(ExpenseEntity(projectId = p, category = ExpenseCategory.entries.first(), title = "Sand", amountPaise = 1_200_00, paidPaise = 1_200_00, epochDay = 20_000, createdAt = 0, updatedAt = 0))
            assertTrue(auto.run(SdCard()) is AutoBackupResult.Done)
        }.also { ids = old.on { query("SELECT tableName, uuid, revision FROM sync_records ORDER BY tableName, uuid") } }
        assertTrue(ids.size > 3)
        // The old phone is gone: its keys, database and photos with it.
        File(root, "old").deleteRecursively()

        val new = Phone("new"); val file = Uri.fromFile(blbaks().single())
        new.on { assertTrue(manager.restore(file, "not the password".toCharArray()) is RestoreResult.Error) }
        new.on { val r = manager.restore(file, key.lowercase().toCharArray()); assertTrue("$r", r is RestoreResult.Success) }
        RestoreJournal.recover(new.ctx)
        new.on {
            manager.confirmPendingRestore()
            assertEquals(listOf("My house"), query("SELECT name FROM projects")); assertEquals(listOf("Sand|120000"), query("SELECT title, amountPaise FROM expenses"))
            val path = query("SELECT relativePath FROM attachments").single(); val f = files.resolve(path)
            assertEquals("bill 22400", files.open(f).bufferedReader().use { it.readText() }); assertTrue(SecureFiles.get(new.ctx).isEncrypted(f))
            assertEquals("every record keeps its identity", ids, query("SELECT tableName, uuid, revision FROM sync_records ORDER BY tableName, uuid"))
            val device = query("SELECT value FROM sync_state WHERE `key` = 'device'").single()
            assertFalse("the new phone has its own id", query("SELECT DISTINCT deviceId FROM sync_records").contains(device))
            // The next backup works at once and still opens with the same secrets.
            project("After the move"); assertTrue(auto.run(SdCard()) is AutoBackupResult.Done)
        }
        assertTrue(new.vault.verify("correct horse".toCharArray())); assertTrue(new.vault.verify(key.toCharArray()))
        new.on { val latest = blbaks().maxBy { it.name }; assertEquals(2, manager.inspect(Uri.fromFile(latest), "correct horse".toCharArray()).getOrThrow().manifest.projectCount) }
    }

    /** Making a backup must not disturb the open app: screens go on updating, and screens opened afterwards work. */
    @Test fun afterABackup_theAppGoesOnAsBefore() {
        val p = Phone("p"); p.vault.create("correct horse".toCharArray())
        p.on {
            project("First"); val seen = java.util.concurrent.ConcurrentLinkedQueue<Int>(); val failed = java.util.concurrent.ConcurrentLinkedQueue<Throwable>()
            val scope = CoroutineScope(Dispatchers.IO + Job() + kotlinx.coroutines.CoroutineExceptionHandler { _, e -> failed += e })
            suspend fun until(what: String, ok: () -> Boolean) { repeat(100) { if (ok()) return; kotlinx.coroutines.delay(50) }; throw AssertionError("$what: seen $seen, failed $failed") }
            scope.async { projects.observeProjects().collect { seen += it.size } }; until("first list") { seen.lastOrNull() == 1 }
            assertTrue(auto.run(SdCard()) is AutoBackupResult.Done); assertTrue(manager.createBackup(Uri.fromFile(File(sd, "x.blbak")), "correct horse".toCharArray(), "t").isSuccess)
            project("Second"); until("an open screen updates") { seen.lastOrNull() == 2 }
            var expenses = -1; scope.async { db.ledgerDao().observeExpenses(1).collect { expenses = it.size } }.invokeOnCompletion { it?.let(failed::add) }; until("a screen opened later works") { expenses == 0 && failed.isEmpty() }
            scope.coroutineContext[Job]!!.cancelAndJoin()
        }
    }

    @Test fun automaticBackup_keepsTheNewest_skipsWhenNothingChanged_andReportsFailures() {
        val p = Phone("p"); val card = SdCard()
        p.on { assertTrue((auto.run(card) as AutoBackupResult.Failed).message.contains("Recovery isn't set up")) }
        p.vault.create("correct horse".toCharArray()); val mine = File(sd, "by hand.blbak").apply { writeText("the owner's own file") }
        p.on {
            prefs.setAutoBackup(keep = 2)
            repeat(4) { i -> project("P$i"); assertTrue(auto.run(card) is AutoBackupResult.Done); Thread.sleep(1_100) }
            assertEquals(AutoBackupResult.NothingNew, auto.run(card)); assertTrue(auto.run(card, onlyIfChanged = false) is AutoBackupResult.Done)
        }
        assertEquals("two kept, the owner's file untouched", 3, blbaks().size); assertEquals("the owner's own file", mine.readText())
        p.on {
            assertEquals("5|2", query("SELECT COUNT(*), SUM(removedAt IS NULL) FROM backup_history WHERE error = ''").single())
            card.broken = true; project("Later"); val r = auto.run(card) as AutoBackupResult.Failed; assertTrue(r.message.contains("Choose it again"))
            assertEquals("nothing is removed when a new backup fails", 3, blbaks().size); card.broken = false; assertTrue(auto.run(card) is AutoBackupResult.Done)
        }
    }

    @Test fun oneOperation_recordsMoneyOnce() {
        Phone("p").on {
            val p = project("House"); projects.ensureDefaultCategories(); val category = query("SELECT MIN(id) FROM work_categories").single().toLong()
            val account = (projects.saveAccount(WorkAccountEntity(projectId = p, categoryId = category, code = "A", name = "Work", pricing = PricingMethod.FIXED, contractAmountPaise = 100_000, createdAt = 0, updatedAt = 0)) as Outcome.Success).value
            fun pay() = PaymentEntity(projectId = p, workAccountId = account, type = PaymentType.PAYMENT, amountPaise = 500_00, epochDay = 20_000, mode = PaymentMode.CASH, payeeName = "X", createdAt = 0, updatedAt = 0)
            val e = ExpenseEntity(projectId = p, category = ExpenseCategory.entries.first(), title = "Tea", amountPaise = 100, paidPaise = 100, epochDay = 20_000, createdAt = 0, updatedAt = 0)
            val same = (1..8).map { CoroutineScope(Dispatchers.IO).async { ledger.saveExpense(e, "tap-1") } }.awaitAll().map { (it as Outcome.Success).value }
            assertEquals(1, same.toSet().size); assertEquals("1", query("SELECT COUNT(*) FROM expenses").single())
            ledger.saveExpense(e, "tap-2"); ledger.saveExpense(e); assertEquals("a new form records again", "3", query("SELECT COUNT(*) FROM expenses").single())
            // A refused entry doesn't use up the id: correcting it works.
            assertTrue(ledger.saveExpense(e.copy(title = ""), "tap-3") is Outcome.Invalid); assertTrue(ledger.saveExpense(e, "tap-3") is Outcome.Success)
            val r = ledger.savePayment(pay(), operationId = "pay-1"); assertTrue("$r", r is Outcome.Success); assertEquals(r, ledger.savePayment(pay(), operationId = "pay-1"))
            assertNotEquals("${ledger.savePayment(pay(), operationId = "pay-2")}", "$r")
        }
    }
}

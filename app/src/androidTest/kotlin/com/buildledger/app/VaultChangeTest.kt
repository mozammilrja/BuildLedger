package com.buildledger.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.buildledger.core.backup.CloudBackupResult
import com.buildledger.core.backup.RestoreJournal
import com.buildledger.core.backup.RestoreResult
import com.buildledger.core.backup.SyncResult
import com.buildledger.core.cloud.CloudProblem
import com.buildledger.core.data.sync.Decision
import com.buildledger.core.model.AttachmentKind
import com.buildledger.core.security.BackupCrypto
import com.buildledger.core.security.CloudKeys
import com.buildledger.core.security.RecoveryVault
import com.buildledger.core.security.VaultLocks
import com.buildledger.core.testing.FolderCloud
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File

/** Changing the recovery password while backups and other phones exist, and tidying up the cloud. */
@RunWith(AndroidJUnit4::class)
class VaultChangeTest {
    private val base = InstrumentationRegistry.getInstrumentation().targetContext
    private val root = File(base.cacheDir, "vault-change-test")
    private val cloudStore by lazy { FolderCloud(File(root, "account")) }
    private val phones = ArrayList<TestPhone>()
    @Before fun setUp() { root.deleteRecursively(); root.mkdirs(); TestPhone.laterMs = 0 }
    @After fun tearDown() { phones.forEach { it.stop() }; phones.clear(); TestPhone.laterMs = 0; root.deleteRecursively() }
    private fun phone(n: String, join: Boolean = true) = TestPhone(base, root, n, stayOpen = true).also { phones += it; if (join) it.vault.join(VAULT) }

    private fun TestPhone.trySync(): SyncResult = vault.let { v -> on { sync.run(cloudStore, v) } }
    private fun TestPhone.sync() = trySync().also { assertTrue("$name: $it", it is SyncResult.Done) }
    private fun TestPhone.backUp() = vault.let { v -> on { cloud.run(cloudStore, v, onlyIfChanged = false) } }
    private fun TestPhone.join(secret: String) = vault.let { v -> on { sync.join(cloudStore, secret.toCharArray(), v) } }
    private fun TestPhone.apply() = vault.let { v -> on { sync.applyRecoveryChange(cloudStore, v) } }
    private fun Running.photo(project: Long, text: String) = kotlinx.coroutines.runBlocking { val f = File(root, "p").apply { writeText(text) }; vault.importFile(f, "$text.pdf", "application/pdf", project, AttachmentKind.BILL, text); f.delete() }
    private fun Running.spend(title: String, paise: Long) = add("expenses", "projectId" to one("SELECT MIN(id) FROM projects"), "title" to title, "category" to "MISCELLANEOUS", "amountPaise" to paise, "paidPaise" to paise, "mode" to "CASH", "epochDay" to 20_001L)
    private fun Running.sum() = one("SELECT COALESCE(SUM(amountPaise), 0) FROM expenses").toLong()
    private fun Running.photos() = query("SELECT relativePath FROM attachments").map { files.resolve(it) }.filter { it.exists() }.map { f -> files.open(f).bufferedReader().use { it.readText() } }.toSet()
    private fun same(vararg p: TestPhone) { val c = p.map { it.on { engine.contents().toSortedMap() } }; c.drop(1).forEach { assertEquals(c[0], it) } }
    private fun files() = cloudStore.all().filter { "/file/" in it.name }

    /** Can somebody with this master key read anything that is in the account now? */
    private fun readable(v: RecoveryVault.Open): List<String> {
        val k = CloudKeys(v.master)
        fun opens(f: () -> Unit) = runCatching(f).isSuccess
        return cloudStore.all().filter { f ->
            val b = cloudStore.raw(f).readBytes(); val n = f.name.split('/').drop(2)
            when (n.first()) {
                "file" -> opens { k.decrypt("file/${n[1]}", b.inputStream(), ByteArrayOutputStream()) }
                "sync" -> opens { k.decrypt("sync/${n[1]}/${n[2].toLong()}", b.inputStream(), ByteArrayOutputStream()) }
                "snap" -> opens { BackupCrypto.decrypt(v, b.inputStream()) { it.readBytes() } }
                "locks" -> VaultLocks.parse(b).open("correct horse".toCharArray()) != null
                else -> false
            }
        }.map { it.name }
    }
    private fun oldNames(v: RecoveryVault.Open) = cloudStore.all().filter { it.name.startsWith("v1/${CloudKeys(v.master).vaultId}/") }.map { it.name.split('/')[2] }.toSet()

    @Test fun afterTheChange_theOldPasswordOpensNothingInTheCloud_andEverythingIsStillThere() {
        val a = phone("a"); val b = phone("b"); a.on { project("House"); photo(1, "one"); photo(1, "two"); spend("Sand", 100) }; a.sync(); b.sync(); assertTrue(a.backUp() is CloudBackupResult.Done)
        assertTrue("the check itself can find something", readable(VAULT).size >= 5)
        b.on { spend("not sent yet", 7); photo(1, "three") }
        val key = a.vault.beginChange("battery staple".toCharArray()); assertNull(a.apply())
        assertEquals("nothing", emptyList<String>(), readable(VAULT)); assertEquals("only the notice stays", setOf("moved"), oldNames(VAULT)); assertNotNull(phone("x", join = false).join("correct horse"))
        // The other phone is told, keeps its unsent change and goes on after entering the new password.
        assertEquals(CloudProblem.RECOVERY_CHANGED, (b.trySync() as SyncResult.Failed).problem); assertEquals(CloudProblem.RECOVERY_CHANGED, (b.backUp() as CloudBackupResult.Failed).problem)
        assertNotNull(b.join("correct horse")); assertNull(b.join("battery staple")); b.sync(); a.sync(); b.sync(); same(a, b); a.on { assertEquals(107L, sum()); assertEquals(setOf("one", "two", "three"), photos()) }
        assertEquals(emptyList<String>(), readable(VAULT))
        // A new phone gets everything with the new recovery key: by restoring the moved backup, and by reading all changes.
        val c = phone("c", join = false); c.on { val s = cloud.snapshots(cloudStore); assertEquals(1, s.size); assertTrue(cloud.restore(cloudStore, s.first(), "correct horse".toCharArray()) is RestoreResult.Error); val r = cloud.restore(cloudStore, s.first(), key.toCharArray()); assertTrue("$r", r is RestoreResult.Success) }
        c.stop(); RestoreJournal.recover(c.ctx); c.on { manager.confirmPendingRestore(); assertEquals(setOf("one", "two"), photos()); assertEquals(100L, sum()) }
        c.sync(); a.sync(); same(a, c); val d = phone("d", join = false); assertNull(d.join(key)); d.sync(); same(a, d); d.on { assertEquals(setOf("one", "two", "three"), photos()) }
    }

    /** The connection dies after every possible number of writes. The change always ends well and nothing is missing or doubled. */
    @Test fun aChangeInterruptedAnywhere_isFinishedNextTime() {
        val a = phone("a"); a.on { project("House"); photo(1, "one"); photo(1, "two"); spend("Sand", 100) }; a.sync(); assertTrue(a.backUp() is CloudBackupResult.Done)
        a.vault.beginChange("battery staple".toCharArray()); var cuts = 0
        while (true) {
            cloudStore.writesLeft = 1; val r = a.apply(); cloudStore.writesLeft = -1
            // At every moment one of the two vaults holds a complete backup.
            assertTrue("after $cuts writes", listOfNotNull(VAULT, a.vault.pending(), a.vault.load()).any { v -> val k = CloudKeys(v.master); val names = cloudStore.all().map { it.name }.toSet(); val s = cloudStore.all().filter { it.name.startsWith("v1/${k.vaultId}/snap/") }
                s.isNotEmpty() && listOf("one", "two").all { t -> "v1/${k.vaultId}/file/${k.fileId(sha(t))}" in names } })
            if (r == null) break; assertTrue("comes to an end", ++cuts < 60)
        }
        assertTrue("really interrupted: $cuts", cuts > 8); assertEquals(setOf("moved"), oldNames(VAULT)); assertEquals(emptyList<String>(), readable(VAULT)); assertEquals("nothing twice", cloudStore.all().size, cloudStore.all().map { it.name }.toSet().size)
        a.on { spend("later", 5) }; a.sync(); val b = phone("b", join = false); assertNull(b.join("battery staple")); b.sync(); same(a, b); b.on { assertEquals(105L, sum()); assertEquals(setOf("one", "two"), photos()) }
    }
    private fun sha(t: String) = java.security.MessageDigest.getInstance("SHA-256").digest(t.toByteArray()).joinToString("") { "%02x".format(it) }

    @Test fun bothPhonesChangeThePasswordAtOnce_theySettleOnOne() {
        val a = phone("a"); val b = phone("b"); a.on { project("House"); spend("Sand", 1) }; a.sync(); b.sync(); a.on { spend("a", 10) }; b.on { spend("b", 100) }
        a.vault.beginChange("password of a".toCharArray()); b.vault.beginChange("password of b".toCharArray())
        // Second one second: it notices and keeps nothing half done.
        assertNull(a.apply()); assertNotNull(b.apply()); assertNull(b.vault.pending()); assertNull(b.join("password of a")); b.sync(); a.sync(); b.sync(); same(a, b); a.on { assertEquals(111L, sum()) }
        // Truly at the same moment: both notices are written before either phone looks.
        val before = a.vault.load()!!; a.vault.beginChange("next of a".toCharArray()); b.vault.beginChange("next of b".toCharArray()); val old = "v1/${CloudKeys(before.master).vaultId}/moved"
        val ia = CloudKeys(a.vault.pending()!!.master).vaultId; val ib = CloudKeys(b.vault.pending()!!.master).vaultId; val hidden = File(root, "hidden")
        assertNull(a.apply()); val notice = cloudStore.all().first { it.name == "$old/$ia" }; cloudStore.raw(notice).renameTo(hidden); assertNull(b.apply()); hidden.renameTo(cloudStore.raw(notice))
        val (winner, loser, pw) = if (ia < ib) Triple(a, b, "next of a") else Triple(b, a, "next of b")
        winner.on { spend("w", 1_000) }; loser.on { spend("l", 10_000) }; winner.trySync(); assertEquals(CloudProblem.RECOVERY_CHANGED, (loser.trySync() as SyncResult.Failed).problem); assertNull(loser.join(pw))
        loser.sync(); winner.sync(); loser.sync(); same(a, b); a.on { assertEquals(11_111L, sum()) }
    }

    @Test fun changedWhileDisconnected_theCloudFollowsLater() {
        val a = phone("a"); a.on { project("House"); photo(1, "one") }; a.sync(); a.vault.beginChange("battery staple".toCharArray()); a.vault.finishChange()
        a.on { spend("x", 3) }; a.sync(); assertEquals(emptyList<String>(), readable(VAULT)); val b = phone("b", join = false); assertNull(b.join("battery staple")); b.sync(); same(a, b); b.on { assertEquals(setOf("one"), photos()) }
    }

    private fun days(n: Int) { TestPhone.laterMs += n * 86_400_000L }

    @Test fun filesNobodyNeeds_goAfterAWhile_neededOnesStay() {
        val a = phone("a"); val b = phone("b"); a.on { project("House"); photo(1, "kept"); photo(1, "deleted"); photo(1, "in a backup") }; a.sync(); b.sync(); assertTrue(a.backUp() is CloudBackupResult.Done); assertEquals(3, files().size)
        a.on { query("SELECT relativePath FROM attachments WHERE caption <> 'kept'").forEach { files.delete(it, null) }; exec("DELETE FROM attachments WHERE caption <> 'kept'") }; a.sync(); b.sync()
        // The backup lists all three: nothing goes, however long it takes.
        days(60); repeat(3) { a.sync(); days(10) }; assertEquals(3, files().size)
        // Backups without them replace it, one after the other.
        repeat(6) { a.backUp(); days(1) }; days(20); repeat(3) { a.sync(); days(10) }; assertEquals("the oldest backup still needs them", 3, files().size)
        a.backUp(); days(1); a.sync(); assertEquals("marked first", 3, files().size); assertEquals(2, cloudStore.all().count { "/gone/" in it.name }); days(8); b.sync(); assertEquals("removed, by any phone", 1, files().size); assertEquals(0, cloudStore.all().count { "/gone/" in it.name })
        val c = phone("c"); c.sync(); same(a, b, c); c.on { assertEquals(setOf("kept"), photos()) }
    }

    @Test fun aPhoneLongOffline_andAnUndoneDeletion_loseNoPhoto() {
        val a = phone("a"); val b = phone("b"); a.on { project("House"); photo(1, "one"); photo(1, "two") }; a.sync(); b.sync()
        // b is offline, adds a new record with the very photo that a deletes meanwhile.
        a.on { exec("DELETE FROM attachments WHERE caption = 'one'") }; a.sync(); days(35); a.sync(); assertEquals(1, cloudStore.all().count { "/gone/" in it.name })
        b.on { exec("UPDATE attachments SET tags = 'roof' WHERE caption = 'one'") }; days(8)
        // b comes back first with its change: the mark is taken away and the photo is there.
        b.sync(); b.on { assertEquals("asked", "1", one("SELECT COUNT(*) FROM sync_conflicts WHERE resolvedAt IS NULL")) }; days(8); a.sync(); days(8); a.sync(); b.on { assertNull(sync.resolve(one("SELECT id FROM sync_conflicts WHERE resolvedAt IS NULL").toLong(), Decision.THIS_PHONE)) }
        b.sync(); a.sync(); if (a.on { engine.undecided() }) { a.on { assertNull(sync.resolve(one("SELECT id FROM sync_conflicts WHERE resolvedAt IS NULL").toLong(), Decision.OTHER_PHONE)) }; a.sync() }; b.sync(); a.sync(); same(a, b); a.on { assertEquals(setOf("one", "two"), photos()) }
        // A phone that doesn't know the latest changes never tidies up.
        val c = phone("c"); a.on { photo(1, "three") }; a.sync(); days(50); c.on { project("Own") }; val n = files().size; c.backUp(); days(8); c.backUp(); assertEquals(n, files().size); assertEquals(0, cloudStore.all().count { "/gone/" in it.name })
    }

    private companion object {
        val VAULT by lazy { val d = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "vault-change-vault"); d.deleteRecursively(); RecoveryVault(d, { it }, { it }).run { create("correct horse".toCharArray()); load()!! }.also { d.deleteRecursively() } }
    }
}

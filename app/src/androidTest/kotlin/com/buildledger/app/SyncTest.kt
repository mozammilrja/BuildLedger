package com.buildledger.app

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.buildledger.core.backup.RestoreJournal
import com.buildledger.core.backup.RestoreResult
import com.buildledger.core.backup.SyncResult
import com.buildledger.core.cloud.CloudProblem
import com.buildledger.core.data.sync.Decision
import com.buildledger.core.data.sync.DeviceId
import com.buildledger.core.model.AttachmentKind
import com.buildledger.core.model.Money
import com.buildledger.core.testing.FolderCloud
import kotlinx.coroutines.flow.first
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.random.Random

/** Sync between simulated phones that share nothing but the storage account. */
@RunWith(AndroidJUnit4::class)
class SyncTest {
    private val base = InstrumentationRegistry.getInstrumentation().targetContext
    private val root = File(base.cacheDir, "sync-test")
    private val cloud by lazy { FolderCloud(File(root, "account")) }
    private val phones = LinkedHashMap<String, TestPhone>()
    @Before fun setUp() { root.deleteRecursively(); root.mkdirs() }
    @After fun tearDown() { phones.values.forEach { it.stop() }; phones.clear(); root.deleteRecursively() }

    private fun phone(n: String): TestPhone = phones.getOrPut(n) { TestPhone(base, root, n, stayOpen = true).also { it.vault.join(VAULT) } }
    private fun TestPhone.sync(): SyncResult.Done = on { sync.run(cloudStore, vaultOf).let { assertTrue("$name: $it", it is SyncResult.Done); it as SyncResult.Done } }
    private val cloudStore get() = cloud
    private val TestPhone.vaultOf get() = vault
    private fun TestPhone.contents() = on { engine.contents().toSortedMap() }
    private fun settle(vararg p: TestPhone) { repeat(3) { p.forEach { it.sync() } } }
    /** All that every phone knows about a record: for finding out where histories parted. */
    private fun trace(uuid: String, vararg p: TestPhone) = p.joinToString("\n") { q -> q.on { "${q.name} (${DeviceId.get(ctx).take(6)}): record ${query("SELECT rowId, revision, deletedAt IS NOT NULL, substr(deviceId, 1, 6) FROM sync_records WHERE uuid = '$uuid'")} version ${query("SELECT vector, base IS NOT NULL FROM sync_versions WHERE uuid = '$uuid'")} aliases ${query("SELECT uuid, canonical FROM sync_aliases WHERE uuid = '$uuid' OR canonical = '$uuid'")} questions ${query("SELECT id, kind, uuid, substr(parentUuid, 1, 6), remoteVector, resolvedAt IS NOT NULL, resolution, length(remoteJson) FROM sync_conflicts WHERE uuid IN (SELECT '$uuid' UNION SELECT uuid FROM sync_aliases WHERE canonical = '$uuid')")}" } }
    private fun assertSame(vararg p: TestPhone) {
        val first = p[0].contents(); p.drop(1).forEach { q -> val c = q.contents(); val odd = (first.keys - c.keys) + (c.keys - first.keys); assertTrue("records only on one phone: $odd\n${odd.take(2).joinToString("\n") { trace(it.substringAfter(' '), *p) }}", odd.isEmpty()); first.forEach { (k, v) -> if (v != c[k]) throw AssertionError("$k differs\n${p[0].name}: $v\n${q.name}: ${c[k]}\n${trace(k.substringAfter(' '), *p)}") } }
        p.forEach { q -> q.on { assertEquals("${q.name}: broken links", emptyList<String>(), query("PRAGMA foreign_key_check")); assertEquals("${q.name}: open questions", "0", one("SELECT COUNT(*) FROM sync_conflicts WHERE resolvedAt IS NULL")); assertEquals("0", one("SELECT COUNT(*) FROM sync_changes")) } }
    }
    private fun Running.conflicts() = query("SELECT id, tableName, kind FROM sync_conflicts WHERE resolvedAt IS NULL AND kind <> 'WAITING' ORDER BY id")
    private fun TestPhone.decide(d: Decision) = on { val c = conflicts(); assertTrue("something to decide", c.isNotEmpty()); assertNull(sync.resolve(c.first().substringBefore('|').toLong(), d)) }

    private fun Running.house(name: String = "House") = add("projects", "name" to name, "startEpochDay" to 20_000L, "status" to "IN_PROGRESS")
    private fun Running.expense(p: Long, title: String, paise: Long, purchase: Long? = null) = add("expenses", "projectId" to p, "title" to title, "category" to "MISCELLANEOUS", "amountPaise" to paise, "paidPaise" to paise, "mode" to "CASH", "epochDay" to 20_001L, "linkedPurchaseId" to purchase)
    private fun Running.account(p: Long, code: String): Long { val c = query("SELECT id FROM work_categories WHERE name = 'Plastering'").firstOrNull()?.toLong() ?: add("work_categories", "name" to "Plastering", "defaultPricing" to "AREA")
        return add("work_accounts", "projectId" to p, "categoryId" to c, "code" to code, "name" to "Work $code", "pricing" to "FIXED", "contractAmountPaise" to 100_000L, "status" to "ACTIVE") }
    private fun Running.pay(p: Long, a: Long?, paise: Long) = add("payments", "projectId" to p, "workAccountId" to a, "type" to "PAYMENT", "amountPaise" to paise, "epochDay" to 20_002L, "mode" to "CASH", "payeeName" to "Ramesh", "verification" to "UNVERIFIED")
    private fun Running.sum(t: String = "expenses") = one("SELECT COALESCE(SUM(amountPaise), 0) FROM $t").toLong()

    @Test fun theDemoProject_hasTheSameTotalsOnBothPhones() {
        val a = phone("a"); val b = phone("b"); a.on { seeder.seed(); val f = File(root, "bill").apply { writeText("a bill") }; vault.importFile(f, "bill.pdf", "application/pdf", one("SELECT MIN(id) FROM projects").toLong(), AttachmentKind.BILL, "Cement bill") }
        // Local numbers differ on purpose: references must not depend on them.
        b.on { repeat(7) { exec("DELETE FROM projects WHERE id = ${house("x$it")}") } }
        settle(a, b); assertSame(a, b)
        b.on {
            val p = one("SELECT id FROM projects").toLong(); assertEquals(8L, p); val f = finance.observeFinance(p).first().summary
            assertEquals(listOf(281_835, 263_800, 25_085, 7_050, 18_035).map { Money.rupees(it.toLong()) }, listOf(f.totalCost, f.totalPaid, f.grossDues, f.unverifiedOverpayment, f.netDifference))
            assertEquals("a bill", files.open(files.resolve(one("SELECT relativePath FROM attachments"))).bufferedReader().use { it.readText() })
            val payments = query("SELECT id FROM payments").toSet(); query("SELECT relatedPaymentIds FROM reconciliation_issues").flatMap { it.split(',') }.filter { it.isNotEmpty() }.forEach { assertTrue("payment $it exists here", it in payments) }
            query("SELECT recipientKey, workerId, contractorId FROM payment_recipient_allocations").forEach { val (k, w, c) = it.split('|'); assertEquals(if (w != "-") "W:$w" else "C:$c", k) }
            assertTrue("found by the search", query("SELECT entityId FROM search_index WHERE entityType = 'project'").contains("$p"))
        }
        // Nothing left to say, however often it runs.
        val n = cloud.uploads.get(); settle(a, b); assertEquals(n, cloud.uploads.get())
        cloud.all().forEach { f -> val raw = cloud.raw(f).readBytes().toString(Charsets.ISO_8859_1); assertFalse("Sharma" in raw || "a bill" in raw) }
        b.on { exec("UPDATE projects SET location = 'Sector 15'") }; settle(b, a); a.on { assertEquals("Sector 15", one("SELECT location FROM projects")) }; assertSame(a, b)
    }

    @Test fun oneAmountChangedOnBothPhones_isTheOwnersDecision() {
        val a = phone("a"); val b = phone("b"); a.on { expense(house(), "Sand", 100_00) }; settle(a, b)
        fun apart(x: Long, y: Long) { a.on { exec("UPDATE expenses SET amountPaise = $x") }; b.on { exec("UPDATE expenses SET amountPaise = $y") }; a.sync(); assertEquals(1, b.sync().conflicts); b.on { assertEquals("nothing overwritten", y, sum()) } }
        apart(150_00, 170_00); b.sync(); b.on { assertEquals("asked once, however often it syncs", 1, conflicts().size) }
        b.decide(Decision.THIS_PHONE); settle(b, a); a.on { assertEquals(170_00L, sum()) }; assertSame(a, b)
        apart(200_00, 210_00); b.decide(Decision.OTHER_PHONE); settle(b, a); b.on { assertEquals(200_00L, sum()) }; assertSame(a, b)
        // Both phones sent before seeing the other: both ask, one answer is enough.
        a.on { exec("UPDATE expenses SET amountPaise = 1"); engine.collect() }; b.on { exec("UPDATE expenses SET amountPaise = 2"); engine.collect() }
        a.sync(); b.sync(); a.sync(); a.on { assertEquals(1, conflicts().size); assertEquals(1L, sum()) }; b.on { assertEquals(1, conflicts().size) }
        a.decide(Decision.OTHER_PHONE); settle(a, b); b.on { assertEquals(2L, sum()) }; assertSame(a, b)
        // The same change made twice isn't a conflict.
        a.on { exec("UPDATE expenses SET amountPaise = 5") }; b.on { exec("UPDATE expenses SET amountPaise = 5") }; a.sync(); assertEquals(0, b.sync().conflicts); settle(a, b); assertSame(a, b)
    }

    @Test fun differentFieldsOfARoom_areMerged_theSameFieldAsks() {
        val a = phone("a"); val b = phone("b"); a.on { val f = add("floors", "buildingId" to add("buildings", "projectId" to house(), "name" to "Main"), "name" to "Ground"); add("rooms", "floorId" to f, "name" to "Kitchen", "roomType" to "KITCHEN") }; settle(a, b)
        a.on { exec("UPDATE rooms SET notes = 'tiles'") }; b.on { exec("UPDATE rooms SET name = 'Big kitchen'") }; settle(a, b); assertSame(a, b); a.on { assertEquals("Big kitchen|tiles", one("SELECT name, notes FROM rooms")) }
        a.on { exec("UPDATE rooms SET notes = 'A'") }; b.on { exec("UPDATE rooms SET notes = 'B'") }; a.sync(); assertEquals(1, b.sync().conflicts); b.decide(Decision.OTHER_PHONE); settle(b, a); assertSame(a, b)
    }

    @Test fun aHouseDeletedOnOnePhone_neverTakesUnseenPaymentsWithIt() {
        for (keep in listOf(true, false)) for (decider in listOf("there", "here")) {
            tearDown(); setUp(); val c = "keep=$keep, decided $decider"
            val a = phone("a$keep$decider"); val b = phone("b$keep$decider"); a.on { val h = house(); val w = account(h, "A"); pay(h, w, 10_00); expense(h, "Sand", 7) }; settle(a, b)
            a.on { exec("DELETE FROM projects") }; b.on { pay(one("SELECT id FROM projects").toLong(), one("SELECT id FROM work_accounts").toLong(), 99_00) }
            a.sync(); assertEquals(c, 1, b.sync().conflicts); b.on { assertEquals(c, listOf("projects|DELETED_THERE"), conflicts().map { it.substringAfter('|') }); assertEquals(c, 109_00L, sum("payments")); assertEquals("not half deleted", 7L, sum()) }
            a.sync(); a.on { assertEquals(c, listOf("payments|PARENT_DELETED"), conflicts().map { it.substringAfter('|') }); assertEquals(c, "0", one("SELECT COUNT(*) FROM projects")) }
            if (decider == "here") b.decide(if (keep) Decision.THIS_PHONE else Decision.OTHER_PHONE) else a.decide(if (keep) Decision.OTHER_PHONE else Decision.THIS_PHONE)
            settle(a, b)
            // The other phone may still have its own side of the question open when the owner answered "delete" here; a payment nobody deleted yet then stays asked about.
            listOf(a, b).forEach { p -> if (p.on { conflicts().isNotEmpty() }) p.decide(if (keep == (p === b)) Decision.THIS_PHONE else Decision.OTHER_PHONE) }; settle(a, b)
            assertSame(a, b); a.on { assertEquals(c, if (keep) "2" else "0", one("SELECT COUNT(*) FROM payments")); assertEquals(c, if (keep) 7L else 0L, sum()) }
        }
    }

    @Test fun editedHereDeletedThere_isAsked_andCanComeBack() {
        val a = phone("a"); val b = phone("b"); a.on { val h = house(); expense(h, "Sand", 100); expense(h, "Tea", 5) }; settle(a, b)
        a.on { exec("UPDATE expenses SET amountPaise = 120 WHERE title = 'Sand'") }; b.on { exec("DELETE FROM expenses WHERE title = 'Sand'") }; a.sync(); assertEquals(1, b.sync().conflicts)
        b.on { assertEquals(listOf("expenses|DELETED_HERE"), conflicts().map { it.substringAfter('|') }); assertEquals(5L, sum()) }; b.decide(Decision.OTHER_PHONE); settle(b, a); b.on { assertEquals(125L, sum()) }; assertSame(a, b)
    }

    @Test fun attendanceMarkedOnBothPhones_countsOnce() {
        val a = phone("a"); val b = phone("b"); a.on { val h = house(); account(h, "A"); add("workers", "name" to "Ramesh", "role" to "MISTRI", "wageBasis" to "DAILY", "isActive" to 1L) }; settle(a, b)
        fun Running.mark(day: Long, status: String, rate: Long) = add("attendance", "projectId" to one("SELECT id FROM projects"), "workerId" to one("SELECT id FROM workers"), "workAccountId" to one("SELECT id FROM work_accounts"), "epochDay" to day, "status" to status, "fraction" to "1", "wageBasis" to "DAILY", "hours" to "0", "overtimeHours" to "0", "dailyRatePaise" to rate)
        a.on { mark(1, "PRESENT", 700_00) }; b.on { mark(1, "PRESENT", 700_00) }; settle(a, b); assertSame(a, b); a.on { assertEquals("1", one("SELECT COUNT(*) FROM attendance")) }
        a.on { mark(2, "PRESENT", 700_00) }; b.on { mark(2, "HALF_DAY", 700_00) }; a.sync(); assertEquals(1, b.sync().conflicts); b.on { assertEquals("HALF_DAY", one("SELECT status FROM attendance WHERE epochDay = 2")) }
        b.decide(Decision.OTHER_PHONE); settle(b, a); assertSame(a, b); b.on { assertEquals("PRESENT", one("SELECT status FROM attendance WHERE epochDay = 2")); assertEquals("2", one("SELECT COUNT(*) FROM attendance")) }
    }

    @Test fun oneBillEnteredOnBothPhones_waitsInsteadOfCountingTwice() {
        for (d in Decision.entries) {
            tearDown(); setUp(); val a = phone("a$d"); val b = phone("b$d")
            a.on { val h = house(); add("suppliers", "name" to "Gupta"); add("materials", "projectId" to h, "name" to "Cement", "category" to "CEMENT", "unit" to "bag") }; settle(a, b)
            fun Running.bill(rate: Long) { val p = add("purchases", "projectId" to one("SELECT id FROM projects"), "supplierId" to one("SELECT id FROM suppliers"), "billNumber" to "77", "status" to "DELIVERED"); add("purchase_items", "purchaseId" to p, "materialId" to one("SELECT id FROM materials"), "quantity" to "10", "ratePaise" to rate) }
            a.on { bill(400) }; b.on { bill(410) }; a.sync(); assertEquals(1, b.sync().conflicts); b.on { assertEquals("counted once", "1|410", one("SELECT COUNT(*), SUM(ratePaise) FROM purchase_items")) }
            b.decide(d); settle(b, a)
            if (a.on { conflicts().isNotEmpty() }) a.decide(when (d) { Decision.THIS_PHONE -> Decision.OTHER_PHONE; Decision.OTHER_PHONE -> Decision.THIS_PHONE; else -> Decision.BOTH }); settle(a, b)
            assertSame(a, b); val want = when (d) { Decision.THIS_PHONE -> "1|410"; Decision.OTHER_PHONE -> "1|400"; Decision.BOTH -> "2|810" }
            listOf(a, b).forEach { p -> p.on { assertEquals("$d on ${p.name}", want, one("SELECT COUNT(*), SUM(ratePaise) FROM purchase_items")) } }
        }
    }

    @Test fun sameNames_staySeparateForHouses_andBecomeOneForSuppliers() {
        val a = phone("a"); val b = phone("b")
        listOf(a, b).forEach { p -> p.on { val h = house(); expense(h, "from ${p.name}", 100); account(h, "A"); add("suppliers", "name" to "Gupta") } }; settle(a, b); assertSame(a, b)
        a.on { assertEquals(2, query("SELECT DISTINCT name FROM projects").size); assertEquals("1", one("SELECT COUNT(*) FROM suppliers")); assertEquals("money stays with its own house", 2, query("SELECT projectId FROM expenses").toSet().size); assertEquals("1", one("SELECT COUNT(*) FROM work_categories")) }
        // In one house, two phones add account "E" for different works.
        a.on { account(one("SELECT MIN(id) FROM projects").toLong(), "E") }; val u = a.on { one("SELECT uuid FROM sync_records WHERE tableName = 'projects' AND rowId = (SELECT MIN(id) FROM projects)") }; b.on { account(one("SELECT rowId FROM sync_records WHERE uuid = '$u'").toLong(), "E") }
        settle(a, b); assertSame(a, b); b.on { assertEquals(2, query("SELECT code FROM work_accounts WHERE code LIKE 'E%'").toSet().size) }
    }

    @Test fun interruptions_loseNothing_andRepeatNothing() {
        val a = phone("a"); val b = phone("b"); a.on { val h = house(); repeat(3) { i -> val f = File(root, "f").apply { writeText("photo $i") }; vault.importFile(f, "p$i.pdf", "application/pdf", h, AttachmentKind.BILL, "$i") } }
        for (left in 0..4) { cloud.uploadsLeft = left; val r = a.on { sync.run(cloudStore, a.vaultOf) }; if (r is SyncResult.Failed) assertTrue("$left: $r", r.temporary) else assertTrue("$left: $r", left >= 3); a.on { expense(one("SELECT id FROM projects").toLong(), "e$left", 1) }; cloud.uploadsLeft = -1; assertEquals("b gets whole batches or nothing", 0, b.sync().conflicts) }
        settle(a, b); assertSame(a, b); b.on { assertEquals(5L, sum()); assertEquals("5", one("SELECT COUNT(*) FROM expenses")); assertEquals(3, query("SELECT relativePath FROM attachments").count { files.resolve(it).exists() }) }
        // The upload arrived but its confirmation didn't: the same batch is stored twice.
        a.on { expense(1, "twice", 10); engine.collect(); val o = engine.outbox().single(); val k = com.buildledger.core.security.CloudKeys(a.vault.load()!!.master); val f = File(root, "o"); f.outputStream().use { k.encrypt("sync/${o.device}/${o.number}", o.body.inputStream(), it) }
            cloudStore.upload("v1/${k.vaultId}/sync/${o.device}/${o.number.toString().padStart(8, '0')}", f) }
        settle(a, b); b.on { assertEquals(15L, sum()) }; assertSame(a, b)
        cloud.problem = CloudProblem.OFFLINE; assertEquals(CloudProblem.OFFLINE, (a.on { sync.run(cloudStore, a.vaultOf) } as SyncResult.Failed).problem); cloud.problem = null
        // A changed batch is refused as a whole.
        a.on { expense(1, "bad", 100) }; a.sync(); val last = cloud.raw(cloud.all().last { "/sync/" in it.name }); val was = last.readBytes(); last.writeBytes(was.copyOf().also { it[it.size - 9] = (it[it.size - 9] + 1).toByte() })
        assertTrue(b.on { sync.run(cloudStore, b.vaultOf) } is SyncResult.Failed); b.on { assertEquals(15L, sum()) }; last.writeBytes(was); settle(a, b); assertSame(a, b)
    }

    @Test fun threePhones_waitForWhatTheyNeed() {
        val a = phone("a"); val b = phone("b"); val c = phone("c"); a.on { house() }; a.sync(); b.sync(); b.on { expense(one("SELECT id FROM projects").toLong(), "Sand", 5) }; b.sync()
        // c sees b's batch before a's.
        val early = cloud.all().first { "/sync/${DeviceId.get(a.ctx)}/" in it.name }; val hidden = File(root, "hidden"); cloud.raw(early).renameTo(hidden)
        c.on { val r = sync.run(cloudStore, c.vaultOf) as SyncResult.Done; assertEquals(0, r.received); assertEquals(1, r.waiting); assertEquals("0", one("SELECT COUNT(*) FROM expenses")) }
        hidden.renameTo(cloud.raw(early)); settle(c, a, b); assertSame(a, b, c); c.on { assertEquals(5L, sum()) }
    }

    @Test fun aPhoneWithItsOwnRecords_joins_andBothKeepEverything() {
        val a = phone("a"); a.on { expense(house("Mine"), "a", 1) }; a.sync()
        val b = TestPhone(base, root, "own"); b.vault.create("another pass".toCharArray())
        b.on {
            expense(house("Theirs"), "b", 2); assertTrue(sync.canJoin(cloudStore, b.vaultOf)); assertNotEquals(null, sync.join(cloudStore, "wrong password".toCharArray(), b.vaultOf)); assertTrue(b.vault.verify("another pass".toCharArray()))
            assertNull(sync.join(cloudStore, "correct horse".toCharArray(), b.vaultOf)); assertFalse(sync.canJoin(cloudStore, b.vaultOf))
        }
        settle(b, a); assertSame(a, b); a.on { assertEquals(3L, sum()) }
    }

    @Test fun afterRestoringAnOldBackup_newChangesAreStillPassedOn() {
        val a = phone("a"); val b = phone("b"); a.on { expense(house(), "first", 1) }; settle(a, b); val file = File(root, "old.blbak"); val id = DeviceId.get(a.ctx)
        a.on { prefs.setSync(enabled = true); assertTrue(manager.createBackup(Uri.fromFile(file), a.vaultOf.load()!!, "t").isSuccess); expense(1, "second", 10) }; settle(a, b)
        a.on { assertTrue(manager.restore(Uri.fromFile(file), "correct horse".toCharArray()) is RestoreResult.Success) }; a.stop(); RestoreJournal.recover(a.ctx)
        a.on { manager.confirmPendingRestore(); assertEquals(1L, sum()); assertFalse("sync is off after going back", prefs.current().cloudSync); expense(1, "third", 100) }
        assertNotEquals("counts as a new phone", id, DeviceId.get(a.ctx)); settle(a, b); assertSame(a, b); b.on { assertEquals(111L, sum()) }
        // The same phone copied whole, id included: noticed, and none of its changes get lost.
        a.stop(); val copy = File(root, "a").let { File(root, "copy").apply { it.copyRecursively(this, true) } }; assertTrue(copy.exists()); a.on { expense(1, "from a", 1_000) }; a.sync()
        val cid = DeviceId.get(a.ctx); val mineBefore = a.on { engine.positions()[cid] }
        a.stop(); File(root, "a").renameTo(File(root, "a-real")); File(root, "copy").renameTo(File(root, "a")); a.on { assertTrue(engine.positions()[cid]!! < mineBefore!!); expense(1, "from the copy", 10_000) }; a.sync(); assertNotEquals(cid, DeviceId.get(a.ctx))
        settle(a, b); assertSame(a, b); b.on { assertEquals(11_111L, sum()) }
    }

    /** Three phones enter the same thing before any has synced; two find out first, the third goes on using what it knows. */
    @Test fun oneThingEnteredOnThreePhones_isOneEverywhere_withEverythingInIt() {
        repeat(6) { round ->
            tearDown(); setUp(); val p = listOf("a", "b", "c").map { phone("$it$round") }; p[0].on { house() }; p.forEach { it.sync() }
            p.forEachIndexed { n, x -> x.on { val h = one("SELECT id FROM projects").toLong(); add("site_logs", "projectId" to h, "epochDay" to 5L, "workDone" to "Slab"); val s = add("suppliers", "name" to "Gupta"); add("purchases", "projectId" to h, "supplierId" to s, "billNumber" to "N$n", "status" to "DELIVERED") } }
            val order = p.shuffled(Random(round)); order[0].sync(); order[1].sync(); order[0].sync(); order[1].sync(); order[2].on { exec("UPDATE site_logs SET visitors = 'Engineer'"); exec("UPDATE suppliers SET phone = '99'") }
            repeat(4) { p.forEach { it.sync(); it.on { conflicts() }.firstOrNull()?.let { c -> it.on { assertNull(sync.resolve(c.substringBefore('|').toLong(), Decision.THIS_PHONE)) } } } }; settle(*p.toTypedArray()); assertSame(*p.toTypedArray())
            p.forEach { x -> x.on { assertEquals("1|1|3", one("SELECT (SELECT COUNT(*) FROM site_logs), (SELECT COUNT(*) FROM suppliers), (SELECT COUNT(*) FROM purchases)")) } }
        }
    }

    /** A change from the other phone uses a name that means something else here: it is asked about and can't get lost. */
    @Test fun aChangeThatClashesWithAnotherRecord_staysAQuestion() {
        val a = phone("a"); val b = phone("b"); a.on { add("suppliers", "name" to "Gupta"); add("suppliers", "name" to "Verma") }; settle(a, b)
        a.on { exec("UPDATE suppliers SET name = 'Anand', phone = '77' WHERE name = 'Gupta'") }; a.sync(); b.on { exec("UPDATE suppliers SET name = 'Anand' WHERE name = 'Verma'") }; assertEquals(1, b.sync().conflicts); b.sync(); b.on { assertEquals("still open after another sync", 1, conflicts().size) }
        b.on { assertTrue(sync.resolve(conflicts().first().substringBefore('|').toLong(), Decision.OTHER_PHONE)!!.contains("Rename it first")); exec("UPDATE suppliers SET name = 'Verma 2' WHERE name = 'Anand'") }; b.decide(Decision.OTHER_PHONE); settle(b, a); assertSame(a, b); a.on { assertEquals(listOf("Anand|77", "Verma 2|"), query("SELECT name, phone FROM suppliers ORDER BY name")) }
    }

    @Test fun yearsOfRecords_areExchangedInOneGo() {
        val a = phone("a"); val b = phone("b"); val n = 20_000
        a.on { val h = house(); val w = account(h, "A"); db.openHelper.writableDatabase.run { beginTransaction(); repeat(n) { exec("INSERT INTO payments (projectId, workAccountId, type, amountPaise, epochDay, mode, reference, payeeName, verification, notes, createdAt, updatedAt, deleteReason) VALUES ($h, $w, 'PAYMENT', ${it + 1}, 20000, 'CASH', '', 'Ramesh $it', 'VERIFIED', '', 0, 0, '')") }; setTransactionSuccessful(); endTransaction() } }
        // The limits are there to notice when the time grows faster than the number of records. On the emulator, Android 10 needs half as long again as Android 16 for the same (128 s instead of 86 s).
        val slow = if (android.os.Build.VERSION.SDK_INT < 31) 2 else 1
        fun time(what: String, limit: Long, block: () -> Unit) { val t = System.nanoTime(); block(); val ms = (System.nanoTime() - t) / 1_000_000; android.util.Log.i("BLPerf", "sync of $n payments, $what: $ms ms"); assertTrue("$what took $ms ms", ms < limit * slow) }
        time("sending", 60_000) { a.sync() }; time("receiving", 90_000) { b.sync() }; b.on { assertEquals("$n|${n.toLong() * (n + 1) / 2}", one("SELECT COUNT(*), SUM(amountPaise) FROM payments")) }
        a.on { exec("UPDATE payments SET notes = 'x' WHERE id = 7") }; time("one more change, both phones", 15_000) { a.sync(); b.sync() }
    }

    /** Hundreds of random changes, deletions, partial syncs and decisions on three phones. Whatever happens, they end up the same with sound links. */
    @Test fun randomChanges_alwaysEndTheSameEverywhere() {
        for (seed in SEEDS) for (again in 1..REPEAT) {
            tearDown(); setUp(); val r = Random(seed); val all = listOf("x", "y", "z").map { phone("$it$seed") }; val log = ArrayList<String>()
            try {
                all[0].on { val h = house(); account(h, "A"); expense(h, "s", 1) }; settle(*all.toTypedArray())
                repeat(45) { step ->
                    val p = all[r.nextInt(3)]
                    p.on {
                        repeat(r.nextInt(1, 5)) {
                            fun any(t: String) = query("SELECT id FROM $t ORDER BY id").randomOrNull(r)?.toLong()
                            val h = any("projects") ?: house("H$step"); val w = query("SELECT id FROM work_accounts WHERE projectId = $h").randomOrNull(r)?.toLong()
                            val op = r.nextInt(18); log += "$step ${p.name} op$op"
                            runCatching { when (op) {
                                0 -> house("N${r.nextInt(3)}"); 1 -> account(h, "C${r.nextInt(3)}"); 2, 3 -> expense(h, "e$step", r.nextLong(1, 99)); 4, 5 -> pay(h, w, r.nextLong(1, 99)).let { id -> if (r.nextBoolean()) any("payments")?.let { o -> exec("UPDATE payments SET reversesPaymentId = $o WHERE id = $id AND $id <> $o") } }
                                6, 7 -> any("expenses")?.let { exec("UPDATE expenses SET amountPaise = ${r.nextInt(99)} WHERE id = $it") }; 8 -> any("payments")?.let { exec("UPDATE payments SET notes = 'n${r.nextInt(3)}' WHERE id = $it") }
                                9 -> any("expenses")?.let { exec("DELETE FROM expenses WHERE id = $it") }; 10 -> any("payments")?.let { exec("DELETE FROM payments WHERE id = $it") }; 11 -> any("work_accounts")?.let { exec("DELETE FROM work_accounts WHERE id = $it") }
                                12 -> if (r.nextInt(4) == 0) exec("DELETE FROM projects WHERE id = $h"); 13 -> add("site_logs", "projectId" to h, "epochDay" to r.nextLong(1, 3), "weather" to "w${r.nextInt(2)}")
                                14 -> add("suppliers", "name" to "S${r.nextInt(3)}", "phone" to "${r.nextInt(2)}"); 15 -> query("SELECT id FROM quotations WHERE status = 'OPEN' ORDER BY id").randomOrNull(r)?.let { q -> kotlinx.coroutines.runBlocking { house.acceptAsWork(q.toLong(), one("SELECT MIN(id) FROM work_categories").toLong()) } }; 16 -> add("quotation_items", "quotationId" to add("quotations", "projectId" to h, "subject" to "Q$step-${r.nextInt(1_000_000)}", "partyName" to "P", "status" to "OPEN", "epochDay" to 1L), "description" to "x", "quantity" to "2", "unit" to "u", "ratePaise" to 500L); else -> exec("UPDATE projects SET notes = '${r.nextInt(9)}' WHERE id = $h")
                            } }
                        }
                    }
                    if (r.nextInt(3) > 0) all[r.nextInt(3)].sync()
                    if (r.nextInt(4) == 0) all[r.nextInt(3)].on { conflicts().randomOrNull(r)?.let { val d = Decision.entries[r.nextInt(2)]; log += "decide $it $d: ${sync.resolve(it.substringBefore('|').toLong(), d)}" } }
                }
                var rounds = 0
                while (true) {
                    all.forEach { it.sync() }; val p = all.firstOrNull { it.on { conflicts().isNotEmpty() } } ?: if (all.all { it.on { query("SELECT 1 FROM sync_changes LIMIT 1").isEmpty() } }) break else continue
                    p.on { conflicts().forEach { c -> val id = c.substringBefore('|').toLong(); val d = Decision.entries[r.nextInt(2)]; val e = sync.resolve(id, d); if (e != null) { log += "$c $d: $e"; sync.resolve(id, if (d == Decision.THIS_PHONE) Decision.OTHER_PHONE else Decision.THIS_PHONE) } } }
                    assertTrue("doesn't come to rest: ${all.map { it.on { conflicts() } }}", ++rounds < 40)
                }
                settle(*all.toTypedArray()); assertSame(*all.toTypedArray())
                all.forEach { p -> p.on { assertEquals("an accepted offer never makes two accounts", "0", one("SELECT COUNT(*) FROM (SELECT name, projectId FROM work_accounts WHERE name LIKE 'Q%' GROUP BY name, projectId HAVING COUNT(*) > 1)")) } }
            } catch (e: Throwable) { throw AssertionError("seed $seed after ${log.size} steps, last: ${log.takeLast(12)}: ${e.message}", e) }
        }
    }

    private companion object {
        /** Making one takes seconds on purpose (password hashing), so all phones of all tests here share it. */
        val VAULT by lazy { val d = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "sync-test-vault"); d.deleteRecursively(); com.buildledger.core.security.RecoveryVault(d, { it }, { it }).run { create("correct horse".toCharArray()); load()!! }.also { d.deleteRecursively() } }
        /** `-e seeds 7-30` runs other ones. */
        /** Permanent ids are random, so the same seed can take different turns. */
        val REPEAT = InstrumentationRegistry.getArguments().getString("repeat")?.toInt() ?: 1
        val SEEDS = (InstrumentationRegistry.getArguments().getString("seeds") ?: "1-3").split('-').let { it[0].toInt()..it[1].toInt() }
    }
}

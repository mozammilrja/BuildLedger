package com.buildledger.core.backup

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files

/**
 * The restore must be all or nothing for the database, its WAL, attachments and settings together. Every disk step of the
 * swap, the confirmation and the rollback is failed or "killed" in turn on a real file system.
 */
class RestoreSwapTest {
    private class Killed : IOException("process killed")

    /**
     * Counts disk steps. KILL: the process dies in step [at] (writes and copies are left half done) and nothing after it
     * has any effect. FAIL: only step [at] fails. FULL: from step [at] on, nothing can be written (renames and deletes work).
     */
    private enum class Mode { NONE, KILL, FAIL, FULL }
    private class TestFs(val mode: Mode = Mode.NONE, val at: Int = -1, val crossDevice: Boolean = false) : RestoreFs() {
        var steps = 0; var dead = false
        private fun step(writes: Boolean = false, partial: () -> Unit = {}): Boolean {
            if (dead) throw Killed()
            val i = steps++
            return when (mode) {
                Mode.NONE -> true
                Mode.KILL -> if (i == at) { dead = true; partial(); throw Killed() } else true
                Mode.FAIL -> i != at
                Mode.FULL -> !(writes && i >= at)
            }
        }
        override fun rename(from: File, to: File) = step() && !(crossDevice && from.parentFile != to.parentFile) && super.rename(from, to)
        override fun delete(file: File) = step() && super.delete(file)
        override fun mkdirs(dir: File) { if (!step()) throw IOException("mkdirs failed"); super.mkdirs(dir) }
        override fun sync(file: File) { if (!step()) throw IOException("sync failed"); super.sync(file) }
        override fun write(file: File, bytes: ByteArray) {
            val half = { file.writeBytes(bytes.copyOf(bytes.size / 2)) }
            if (!step(writes = true, partial = half)) { half(); throw IOException("No space left on device") }
            super.write(file, bytes)
        }
        override fun copyTree(from: File, to: File) {
            val half = { if (from.isDirectory) { to.mkdirs(); from.listFiles()!!.first().copyTo(File(to, from.listFiles()!!.first().name)) } else to.writeText("ha") ; Unit }
            if (!step(writes = true, partial = half)) { half(); throw IOException("No space left on device") }
            super.copyTree(from, to)
        }
    }

    private val roots = mutableListOf<File>()
    @After fun clean() { roots.forEach { it.deleteRecursively() } }

    /** One phone: original data with a live WAL, and a staged backup. */
    private inner class Phone {
        val root: File = Files.createTempDirectory("restore").toFile().also { roots += it }
        val paths = RestorePaths(File(root, "no_backup"), File(root, "databases/ledger.db"), File(root, "files/attachments"), File(root, "files/datastore/settings.pb"))
        fun swap(fs: RestoreFs = RestoreFs()) = RestoreSwap(paths, fs) { live, backup, dest ->
            dest.writeText("lock=" + live.readText().substringAfter("lock=") + ";" + backup["theme"])
        }
        init {
            put(paths.database, "old-db"); put(File(paths.database.path + "-wal"), "old-wal")
            put(File(paths.attachments, "a.jpg"), "old-a"); put(File(paths.attachments, "sub/b.pdf"), "old-b"); put(paths.preferences, "theme=old;lock=pin1")
        }
        fun stage(fs: RestoreFs = RestoreFs()) = swap(fs).run {
            prepareStaging(); put(stagedDatabase, "new-db"); put(File(stagedAttachments, "c.jpg"), "new-c"); put(File(stagedAttachments, "sub/d.pdf"), "new-d")
            markStaged(mapOf("theme" to "new"))
        }
        /** Everything live, incl. any stray file next to it. */
        fun live() = listOf("databases", "files").flatMap { d -> File(root, d).walkTopDown().filter { it.isFile } }.associate { it.relativeTo(root).path to it.readText() }
        fun workFiles() = File(root, "no_backup/restore").walkTopDown().filter { it.isFile }.toList()
    }
    private fun put(f: File, s: String) { f.parentFile!!.mkdirs(); f.writeText(s) }

    private val old = mapOf("databases/ledger.db" to "old-db", "databases/ledger.db-wal" to "old-wal", "files/attachments/a.jpg" to "old-a",
        "files/attachments/sub/b.pdf" to "old-b", "files/datastore/settings.pb" to "theme=old;lock=pin1")
    private val new = mapOf("databases/ledger.db" to "new-db", "files/attachments/c.jpg" to "new-c", "files/attachments/sub/d.pdf" to "new-d",
        "files/datastore/settings.pb" to "lock=pin1;new")

    @Test fun success_replacesEverythingAndKeepsThisDevicesLock() {
        val p = Phone(); p.stage(); assertEquals(old, p.live())
        assertTrue(p.swap().recover()); assertTrue(p.swap().isSwapped()); assertEquals(new, p.live())
        p.swap().markDone()
        assertFalse(p.swap().isSwapped()); assertEquals(emptyList<File>(), p.workFiles()); assertTrue(p.swap().thumbnailsPending()); assertNull(p.swap().lastFailure())
        assertTrue(p.swap().recover()); assertEquals(new, p.live())
    }

    @Test fun databaseThatWontOpen_putsRecordsAndSettingsBack() {
        val p = Phone(); p.stage(); p.swap().recover()
        put(File(p.paths.database.path + "-wal"), "new-wal"); put(File(p.paths.database.path + "-shm"), "new-shm")
        p.swap().markRevert()
        assertTrue(p.swap().recover()); assertEquals(old, p.live()); assertEquals(emptyList<File>(), p.workFiles()); assertNotNull(p.swap().lastFailure())
    }

    @Test fun unconfirmedRestore_isRolledBackAfterTwoStarts() {
        val p = Phone(); p.stage()
        repeat(2) { assertTrue(p.swap().recover()); assertEquals(new, p.live()) }
        assertTrue(p.swap().recover()); assertEquals(old, p.live())
    }

    /** Runs [act] with a fault at every step until a run has no fault left; [check] sees the phone after healthy starts. */
    private fun everyStep(mode: Mode, crossDevice: Boolean, prepare: (Phone) -> Unit, act: (Phone, RestoreFs) -> Unit, check: (Phone, Int) -> Unit): Int {
        var i = 0
        while (true) {
            val p = Phone(); prepare(p)
            val fs = TestFs(mode, i, crossDevice)
            runCatching { act(p, fs) }
            check(p, i)
            if (fs.steps <= i) return i
            i++
        }
    }
    private fun assertWhole(p: Phone, step: Int, allowed: List<Map<String, String>> = listOf(old, new)) {
        assertTrue("step $step: recovery finishes", p.swap().recover())
        val live = p.live()
        assertTrue("step $step: mixed data $live", live in allowed)
        if (p.swap().isSwapped()) { assertEquals(new, live); p.swap().markDone() }
        assertEquals("step $step: work files left", emptyList<File>(), p.workFiles())
        assertTrue(p.swap().recover()); assertEquals("step $step: stable", live, p.live())
    }

    @Test fun faultAtEveryStepOfTheSwap_isAllOrNothing() {
        for (mode in listOf(Mode.KILL, Mode.FAIL, Mode.FULL)) for (cross in listOf(false, true)) {
            val steps = everyStep(mode, cross, { it.stage() }, { p, fs -> p.swap(fs).recover() }, { p, i -> assertWhole(p, i) })
            assertTrue("$mode covered $steps steps", steps > 15)
        }
    }

    @Test fun killedDuringTheRollbackToo_stillPutsEverythingBack() {
        for (cross in listOf(false, true)) {
            val swapSteps = TestFs(crossDevice = cross).also { fs -> Phone().run { stage(); swap(fs).recover() } }.steps
            for (first in 0 until swapSteps) everyStep(Mode.KILL, cross,
                { p -> p.stage(); p.swap(TestFs(Mode.KILL, first, cross)).recover() }, { p, fs -> p.swap(fs).recover() }, { p, i -> assertWhole(p, i) })
        }
    }

    @Test fun faultAtEveryStepOfReverting_putsRecordsAndSettingsBack() {
        for (mode in listOf(Mode.KILL, Mode.FAIL, Mode.FULL)) for (cross in listOf(false, true)) everyStep(mode, cross,
            { p -> p.stage(); p.swap().recover(); put(File(p.paths.database.path + "-wal"), "new-wal"); p.swap().markRevert() },
            { p, fs -> p.swap(fs).recover() }, { p, i -> assertWhole(p, i, listOf(old)) })
    }

    @Test fun faultAtEveryStepOfConfirming_keepsTheRestoredData() {
        for (mode in listOf(Mode.KILL, Mode.FAIL, Mode.FULL)) everyStep(mode, false,
            { p -> p.stage(); p.swap().recover() }, { p, fs -> p.swap(fs).markDone() }, { p, i -> assertWhole(p, i, listOf(new)) })
    }

    /** A restore that failed to be staged must never be applied by a later start. */
    @Test fun faultAtEveryStepOfStaging_leavesTheDataAlone() {
        for (mode in listOf(Mode.KILL, Mode.FAIL, Mode.FULL)) {
            var completed = false
            everyStep(mode, false, {}, { p, fs -> completed = false
                try { p.stage(fs); completed = true } catch (e: IOException) { p.swap(fs).discardStaging(); throw e } },
                { p, i -> assertWhole(p, i, if (completed) listOf(new) else listOf(old)) })
        }
    }

    @Test fun failedSwap_isDroppedNotRetriedLater() {
        val p = Phone(); p.stage()
        p.swap(TestFs(Mode.FULL, 0)).recover()
        assertEquals(old, p.live()); assertNotNull(p.swap().lastFailure())
        put(p.paths.database, "newer work"); assertTrue(p.swap().recover()); assertEquals("newer work", p.paths.database.readText())
    }

    @Test fun unreadableJournal_atEveryKillPoint_isAllOrNothing() {
        everyStep(Mode.KILL, false, { it.stage() }, { p, fs -> p.swap(fs).recover() }) { p, i ->
            val journal = File(p.root, "no_backup/restore/journal.json")
            if (journal.exists()) journal.writeText("{damaged")
            assertWhole(p, i)
        }
    }

    @Test fun leftoverPlaintextIsRemovedAtEveryStart() {
        val p = Phone(); put(File(p.swap().plaintext, "extracted/database.sqlite"), "secret")
        p.swap().recover(); assertFalse(p.swap().plaintext.exists()); assertEquals(old, p.live())
    }
}

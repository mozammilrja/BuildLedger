package com.buildledger.core.backup

import com.buildledger.core.data.files.FileStore
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile

/** Every disk change of a restore goes through here, so tests can fail or "kill" the process at each single step. */
internal open class RestoreFs {
    open fun rename(from: File, to: File): Boolean = from.renameTo(to)
    open fun copyTree(from: File, to: File) { if (!from.copyRecursively(to, overwrite = true)) throw IOException("Could not copy ${from.name}") }
    open fun delete(file: File): Boolean = file.delete()
    open fun mkdirs(dir: File) { if (!dir.mkdirs() && !dir.isDirectory) throw IOException("Could not create ${dir.name}") }
    /** Durable: the bytes are on disk when this returns. */
    open fun write(file: File, bytes: ByteArray) { FileOutputStream(file).use { it.write(bytes); it.fd.sync() } }
    open fun sync(file: File) { RandomAccessFile(file, "rw").use { it.fd.sync() } }

    fun deleteTree(file: File) {
        if (!file.exists()) return
        file.walkBottomUp().forEach { if (!delete(it) && it.exists()) throw IOException("Could not delete ${it.name}") }
    }
}

/** The live locations a restore replaces, and the no-backup folder that holds its work files. */
internal class RestorePaths(val noBackup: File, val database: File, val attachments: File, val preferences: File)

/**
 * The crash-safe swap behind [RestoreJournal]. Plain `java.io`; see there for the life cycle.
 *
 * One restore replaces the database (with its -wal/-shm/-journal), the attachments **and the settings file** as a unit:
 * after any failure or process death at any step, the next [recover] leaves either everything original or everything
 * restored, never a mix. This rests on one ordering rule: `previous/<database>` is created first and put back last, so it
 * exists exactly while there is something to roll back.
 */
internal class RestoreSwap(
    private val paths: RestorePaths,
    private val fs: RestoreFs = RestoreFs(),
    /** Writes the settings file to swap in: the backup's settings plus this device's own app-lock state. */
    private val mergePreferences: (live: File, backup: Map<String, String>, dest: File) -> Unit,
) {
    enum class State { STAGED, SWAPPING, SWAPPED, REVERT }

    @Serializable
    data class Journal(
        val state: State,
        val prefs: Map<String, String> = emptyMap(),
        /** Slots that held data before the swap (only those are put back on a rollback). */
        val originals: List<String> = emptyList(),
        /** App starts seen while SWAPPED without the restored database answering a query. */
        val openAttempts: Int = 0,
    )

    private class Slot(val key: String, val live: File, val staged: File?, val previous: File)

    val dir = File(paths.noBackup, "restore")
    val stagedDir = File(dir, "staged")
    val previousDir = File(dir, "previous")
    val stagedDatabase = File(stagedDir, paths.database.name)
    val stagedAttachments = File(stagedDir, FileStore.ROOT)
    val stagedPreferences = File(stagedDir, paths.preferences.name)
    val plaintext = File(paths.noBackup, "backup-staging")
    private val journalFile = File(dir, "journal.json")
    private val journalTemp = File(dir, "journal.tmp")
    /** The journal is renamed to this once a restore is final: a rename needs no free space, unlike a write. */
    private val doneFile = File(dir, "journal.done")
    private val failureFile = File(paths.noBackup, "restore-failure.txt")
    private val thumbnailsMarker = File(paths.noBackup, "rebuild-thumbnails")

    /** The database is first: moved aside first and swapped in first; [putBack] handles it last. */
    private val slots: List<Slot> = listOf("", "-wal", "-shm", "-journal").map { s ->
        Slot("db$s", File(paths.database.path + s), stagedDatabase.takeIf { s.isEmpty() }, File(previousDir, paths.database.name + s))
    } + Slot("attachments", paths.attachments, stagedAttachments, File(previousDir, FileStore.ROOT)) +
        Slot("preferences", paths.preferences, stagedPreferences, File(previousDir, paths.preferences.name))

    // ------------------------------------------------------------------------------------------------------ startup

    /**
     * Finishes, applies or rolls back a pending restore. Never throws. Returns false only when the original data could not
     * be put back yet (repeated I/O errors): it is still complete in `previous/`, the next call tries again, and the app
     * must not let the user work on what is in place meanwhile.
     */
    fun recover(): Boolean {
        runCatching { fs.deleteTree(plaintext) }
        if (doneFile.exists()) { runCatching { finishDone() }; return true }
        val journal = try { read() } catch (e: Exception) { return recoverWithoutJournal() }
        if (journal == null) { runCatching { fs.deleteTree(stagedDir); clearLeftovers() }; return true }
        return when (journal.state) {
            State.STAGED -> swap(journal)
            State.SWAPPING -> rollBack(journal, "The restore was interrupted before it finished.")
            State.REVERT -> rollBack(journal, "The restored data couldn't be opened.")
            // A rollback needs no free space, so it is also the way out when the attempt can't be counted.
            State.SWAPPED ->
                if (journal.openAttempts < MAX_OPEN_ATTEMPTS && runCatching { write(journal.copy(openAttempts = journal.openAttempts + 1)) }.isSuccess) { runCatching { clearLeftovers() }; true }
                else rollBack(journal, "The restored data couldn't be opened.")
        }
    }

    /** An unreadable journal (damaged storage). The files themselves still tell what has to be put back. */
    private fun recoverWithoutJournal(): Boolean {
        if (!File(previousDir, paths.database.name).exists()) return discard("A restore couldn't be completed. Your data was not changed.")
        // Staged files go in only after every original was moved aside, the database first: while it is still staged, all live files are originals.
        val nothingSwappedIn = stagedDatabase.exists()
        val originals = slots.filter { it.previous.exists() || (nothingSwappedIn && it.live.exists()) }.map { it.key }
        return rollBack(Journal(State.SWAPPING, originals = originals), "The restore was interrupted before it finished.")
    }

    private fun swap(journal: Journal): Boolean {
        val swapping: Journal
        try {
            if (!stagedDatabase.isFile) throw IOException("the prepared data was missing")
            if (previousDir.list()?.isNotEmpty() == true) throw IOException("an earlier copy of your data is still kept")
            fs.deleteTree(stagedPreferences)
            mergePreferences(paths.preferences, journal.prefs, stagedPreferences)
            if (!stagedPreferences.isFile) throw IOException("the settings couldn't be prepared")
            fs.mkdirs(stagedAttachments)
            fs.mkdirs(previousDir)
            swapping = journal.copy(state = State.SWAPPING, originals = slots.filter { it.live.exists() }.map { it.key })
            write(swapping)
        } catch (e: Exception) {
            // Nothing has moved. The staged restore is dropped: retrying it on a later start could overwrite newer work.
            return discard("Restore failed: ${reason(e)}. Your existing data was not changed.")
        }
        try {
            slots.filter { it.key in swapping.originals }.forEach { move(it.live, it.previous) }
            slots.forEach { s -> s.staged?.let { move(it, s.live) } }
            write(swapping.copy(state = State.SWAPPED, openAttempts = 1))
        } catch (e: Exception) {
            return rollBack(swapping, "Restore failed: ${reason(e)}.")
        }
        runCatching { fs.deleteTree(stagedDir); clearLeftovers() }
        runCatching { fs.deleteTree(failureFile) }
        return true
    }

    private fun rollBack(journal: Journal, why: String): Boolean {
        repeat(ROLLBACK_TRIES) {
            try {
                putBack(journal.originals)
                // Recorded before the journal goes, so the notice can't be lost to a crash in between.
                recordFailure("$why Your previous data and settings were put back.")
                clearWorkFiles()
                return true
            } catch (_: Exception) { }
        }
        recordFailure("$why Your previous data is safe but couldn't be put back yet. BuildLedger tries again each time it starts. Free some storage; don't clear app data.")
        return false
    }

    /** Repeatable: may run again after dying at any step. */
    private fun putBack(originals: List<String>) {
        val db = slots.first()
        // The database is put back last. If its copy is gone, everything is already back (or nothing had moved).
        if (db.key in originals && !db.previous.exists()) return
        (slots.drop(1) + db).forEach { s ->
            if (s.key !in originals) fs.deleteTree(s.live)
            else if (s.previous.exists()) move(s.previous, s.live)
        }
    }

    /** Drops a restore that hasn't moved anything. False if even that fails: it would otherwise run on a later start. */
    private fun discard(message: String): Boolean {
        recordFailure(message)
        repeat(ROLLBACK_TRIES) { try { clearWorkFiles(); return true } catch (_: Exception) { } }
        return false
    }

    /** The journal goes last: dying before that just repeats the step. */
    private fun clearWorkFiles() {
        clearLeftovers()
        fs.deleteTree(stagedDir)
        fs.deleteTree(previousDir)
        fs.deleteTree(journalFile)
    }

    // --------------------------------------------------------------------------------------------- confirm or revert

    fun isSwapped(): Boolean = !doneFile.exists() && runCatching { read() }.getOrNull()?.state == State.SWAPPED

    /** The restored database answered a query: final. Everything after the rename is only cleaning up. */
    fun markDone() {
        if (!isSwapped()) return
        runCatching { fs.write(thumbnailsMarker, ByteArray(0)) }
        if (!fs.rename(journalFile, doneFile)) throw IOException("Could not finish the restore")
        runCatching { finishDone() }
    }

    private fun finishDone() {
        clearLeftovers()
        fs.deleteTree(File(previousDir, paths.database.name))
        fs.deleteTree(previousDir)
        fs.deleteTree(stagedDir)
        fs.deleteTree(journalFile)
        fs.deleteTree(doneFile)
    }

    /** The restored database couldn't be opened: the next start rolls back. */
    fun markRevert() { read()?.takeIf { it.state == State.SWAPPED }?.let { write(it.copy(state = State.REVERT)) } }

    fun thumbnailsPending(): Boolean = thumbnailsMarker.exists()
    fun thumbnailsRebuilt() { runCatching { fs.deleteTree(thumbnailsMarker) } }

    // ------------------------------------------------------------------------------------------------------- staging

    fun prepareStaging() {
        if (doneFile.exists()) finishDone()
        val j = read()
        check(j == null || j.state == State.STAGED) { "A previous restore is still being completed. Restart BuildLedger and try again." }
        clearWorkFiles()
        fs.mkdirs(stagedDir)
    }

    /** From here the next start swaps the staged data in. All of it is on disk (synced) before the journal says so. */
    fun markStaged(prefs: Map<String, String>) {
        fs.mkdirs(stagedAttachments)
        stagedDir.walkTopDown().filter { it.isFile }.forEach { fs.sync(it) }
        write(Journal(State.STAGED, prefs = prefs))
    }

    /** Drops partly staged data; the live data was never touched. The journal goes first so nothing incomplete can be applied. */
    fun discardStaging() {
        fs.deleteTree(journalFile)
        fs.deleteTree(stagedDir)
    }

    // -------------------------------------------------------------------------------------------------------- notice

    fun lastFailure(): String? = runCatching { failureFile.takeIf(File::exists)?.readText() }.getOrNull()?.ifBlank { null }
    fun clearFailure() { runCatching { fs.deleteTree(failureFile) } }
    private fun recordFailure(message: String) { runCatching { fs.write(failureFile, message.toByteArray()) } }

    // --------------------------------------------------------------------------------------------------------- files

    private fun read(): Journal? = if (journalFile.exists()) JSON.decodeFromString(Journal.serializer(), journalFile.readText()) else null

    /** Atomic: synced temp file, then renamed over the journal. */
    private fun write(journal: Journal) {
        fs.mkdirs(dir)
        fs.write(journalTemp, JSON.encodeToString(Journal.serializer(), journal).toByteArray())
        if (!fs.rename(journalTemp, journalFile)) throw IOException("Could not write the restore journal")
    }

    /**
     * Moves [from] to [to], replacing it. A rename where possible; otherwise a copy to `<to>.partial` that is renamed once
     * complete, so a file at its final name is always whole.
     */
    fun move(from: File, to: File) {
        fs.deleteTree(to)
        to.parentFile?.let(fs::mkdirs)
        if (fs.rename(from, to)) return
        val partial = File(to.path + ".partial")
        try {
            fs.deleteTree(partial)
            fs.copyTree(from, partial)
            if (!fs.rename(partial, to)) throw IOException("Could not move ${from.name}")
        } catch (e: Exception) {
            runCatching { fs.deleteTree(partial) }
            throw e
        }
        // Retired by one rename, so a half-deleted source can never be mistaken for the complete one after a crash.
        val trash = File(from.path + ".trash")
        fs.deleteTree(trash)
        if (!fs.rename(from, trash)) throw IOException("Could not remove ${from.name}")
        runCatching { fs.deleteTree(trash) }
    }

    /** Leftovers of an interrupted copy next to the live files, or of an interrupted journal write. */
    private fun clearLeftovers() {
        slots.forEach { s -> listOf(".partial", ".trash").forEach { fs.deleteTree(File(s.live.path + it)) } }
        fs.deleteTree(journalTemp)
    }

    private fun reason(e: Exception) = (e.message ?: e.javaClass.simpleName).trimEnd('.')

    private companion object {
        const val MAX_OPEN_ATTEMPTS = 2
        const val ROLLBACK_TRIES = 3
        val JSON = Json { ignoreUnknownKeys = true }
    }
}

package com.buildledger.core.backup

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.sqlite.db.SimpleSQLiteQuery
import com.buildledger.core.common.IoDispatcher
import com.buildledger.core.common.TimeSource
import com.buildledger.core.data.files.FileStore
import com.buildledger.core.data.prefs.UserPreferencesRepository
import com.buildledger.core.data.repo.ReminderRepository
import com.buildledger.core.database.BuildLedgerDatabase
import com.buildledger.core.security.BackupCrypto
import com.buildledger.core.security.DatabaseKeyProvider
import com.buildledger.core.security.RecoveryVault
import com.buildledger.core.security.SecureFiles
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import net.zetetic.database.sqlcipher.SQLiteDatabase
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class BackupManifest(
    val format: String = "buildledger-backup",
    val formatVersion: Int = 1,
    val schemaVersion: Int,
    val appVersion: String,
    val createdAt: Long,
    val projectCount: Int,
    val attachmentCount: Int,
    /** Entry name → SHA-256 of its bytes, checked before anything is restored. */
    val checksums: Map<String, String>,
    /** Cloud snapshots only: attachments stored as files of their own (entry name → SHA-256 of the content). */
    val external: Map<String, String> = emptyMap(),
)

/** Supplies attachments that aren't inside a snapshot. */
fun interface ExternalFiles {
    /** Writes the content to [target] and returns true (it is then checked), or returns false when it only confirmed that the file is there. */
    suspend fun fetch(name: String, sha256: String, target: File): Boolean
}

data class BackupInfo(val manifest: BackupManifest, val sizeBytes: Long)

sealed interface RestoreResult {
    /** The backup is verified and staged: restart the app process so [RestoreJournal.recover] swaps it in. */
    data class Success(val manifest: BackupManifest) : RestoreResult
    /** Nothing was changed. [restartRequired] is kept for callers; staging never touches the live database, so it is false. */
    data class Error(val message: String, val restartRequired: Boolean = false) : RestoreResult
}

/**
 * Portable encrypted backups (`.blbak`, screen 254).
 *
 * Export: the SQLCipher database is exported to a plaintext SQLite copy (sqlcipher_export) inside app cache, zipped
 * with attachments and preferences plus a manifest of checksums, and the whole zip is encrypted with a key derived
 * from the user's recovery password (see BackupCrypto). The device Keystore is not involved,
 * so the file restores on any Android device with the password or the recovery key.
 *
 * Restore: decrypt to a staging folder (GCM authenticates every byte), verify the manifest checksums, schema version,
 * `PRAGMA integrity_check` and `foreign_key_check`, re-encrypt the database with this device's key and stage it with the
 * attachments and settings. The files are swapped at the next app start, before Room opens, by [RestoreJournal] (crash-safe,
 * journaled; the previous data is kept until the restored database has opened and is put back if any step fails).
 */
@Singleton
class BackupManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: BuildLedgerDatabase,
    private val keys: DatabaseKeyProvider,
    private val files: FileStore,
    private val prefs: UserPreferencesRepository,
    private val reminders: ReminderRepository,
    private val time: TimeSource,
    @IoDispatcher private val io: CoroutineDispatcher,
) {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = false }
    private val swap by lazy { RestoreJournal.swap(context) }
    private val staging get() = swap.plaintext

    /** One backup, restore or check at a time: they share the staging folder. */
    private val mutex = Mutex()

    /** A backup outside the vault, opened only by [password]. */
    suspend fun createBackup(target: Uri, password: CharArray, appVersion: String): Result<BackupManifest> =
        write(UriTarget(target), appVersion) { out, body -> BackupCrypto.encrypt(password, out, body) }

    /** A backup of the recovery vault: opened by the recovery password or the recovery key. */
    suspend fun createBackup(target: Uri, vault: RecoveryVault.Open, appVersion: String): Result<BackupManifest> =
        write(UriTarget(target), appVersion) { out, body -> BackupCrypto.encrypt(vault, out, body) }

    /** For the cloud: everything except the attachments' content, which [BackupManifest.external] lists. Photos then needn't be sent every time. */
    suspend fun createSnapshot(target: File, vault: RecoveryVault.Open, appVersion: String): Result<BackupManifest> =
        write(object : Target { override fun open() = target.outputStream(); override fun discard() { target.delete() } }, appVersion, external = true) { out, body -> BackupCrypto.encrypt(vault, out, body) }

    private interface Target { fun open(): OutputStream; fun discard() }
    private inner class UriTarget(val uri: Uri) : Target {
        override fun open() = context.contentResolver.openOutputStream(uri, "wt")!!
        override fun discard() { DocumentsContract.deleteDocument(context.contentResolver, uri) }
    }

    private suspend fun write(target: Target, appVersion: String, external: Boolean = false, encrypt: (OutputStream, (OutputStream) -> Unit) -> Unit): Result<BackupManifest> = mutex.withLock { withContext(io) {
        var opened = false
        runCatching {
            staging.deleteRecursively(); staging.mkdirs()
            val plain = File(staging, "data.db")
            exportPlainDatabase(plain)
            // The key of the stored files never leaves this phone, so the backup carries their content, under its own password encryption.
            val attachments = files.root.listFiles().orEmpty().filter { it.isFile && !it.name.endsWith(SecureFiles.PARTIAL) }
            val prefsJson = json.encodeToString(prefs.exportAll())
            val checksums = linkedMapOf<String, String>()
            checksums[DB_ENTRY] = sha256(plain)
            checksums[PREFS_ENTRY] = sha256(prefsJson.toByteArray())
            val sums = attachments.associate { "$FILES_PREFIX${it.relativeTo(files.root).path}" to files.open(it).use(::sha256) }
            if (!external) checksums += sums
            val (projects, attachmentRows) = countRows(plain)
            val manifest = BackupManifest(formatVersion = if (external) 2 else 1, schemaVersion = BuildLedgerDatabase.VERSION, appVersion = appVersion, createdAt = time.nowMillis(),
                projectCount = projects, attachmentCount = attachmentRows, checksums = checksums, external = if (external) sums else emptyMap())
            target.open().use { out ->
                opened = true
                encrypt(out) { enc ->
                    ZipOutputStream(enc).use { zip ->
                        zip.putNextEntry(ZipEntry(MANIFEST_ENTRY)); zip.write(json.encodeToString(manifest).toByteArray()); zip.closeEntry()
                        zip.putNextEntry(ZipEntry(DB_ENTRY)); plain.inputStream().use { it.copyTo(zip) }; zip.closeEntry()
                        zip.putNextEntry(ZipEntry(PREFS_ENTRY)); zip.write(prefsJson.toByteArray()); zip.closeEntry()
                        if (!external) attachments.forEach { f ->
                            zip.putNextEntry(ZipEntry("$FILES_PREFIX${f.relativeTo(files.root).path}")); files.open(f).use { it.copyTo(zip) }; zip.closeEntry()
                        }
                    }
                }
            }
            if (!external) prefs.setLastBackup(time.nowMillis())
            manifest
        }.onFailure {
            // Don't leave a truncated .blbak behind that looks like a valid backup. Only a file this call started writing is
            // removed: a failure before that (export, checksums) leaves the user's chosen target as it was.
            if (opened) runCatching { target.discard() }
        }.also { staging.deleteRecursively() }
    } }

    /** Reads a backup made on this phone back completely: encryption, every checksum, the database's structure and links. Changes nothing. */
    suspend fun verify(source: Uri, vault: RecoveryVault.Open): Result<BackupInfo> = check(source) { input, body -> BackupCrypto.decrypt(vault, input, body) }

    /** The same with the password or recovery key. */
    suspend fun inspect(source: Uri, secret: CharArray): Result<BackupInfo> = check(source) { input, body -> BackupCrypto.decrypt(secret, input, body) }

    /** Reads a downloaded snapshot back. [external] confirms that each attachment is stored. */
    suspend fun verifySnapshot(source: File, vault: RecoveryVault.Open, external: ExternalFiles): Result<BackupInfo> = check(Uri.fromFile(source), external) { input, body -> BackupCrypto.decrypt(vault, input, body) }

    private suspend fun check(source: Uri, external: ExternalFiles? = null, decrypt: (InputStream, (InputStream) -> Unit) -> Unit): Result<BackupInfo> = mutex.withLock { withContext(io) {
        runCatching {
            staging.deleteRecursively(); staging.mkdirs()
            val manifest = decryptAndVerify(source, external, decrypt)
            BackupInfo(manifest, File(staging, "extracted").walkTopDown().filter { it.isFile }.sumOf { it.length() })
        }.also { staging.deleteRecursively() }
    } }

    /**
     * Stages the backup to replace all local data on the next start (phase 1 of [RestoreJournal]). The backup is decrypted,
     * fully verified (checksums, schema version, `integrity_check`, `foreign_key_check`), the database re-encrypted with this
     * device's key and checked to open with it, the attachments and parsed settings put in the staging folder, and only then
     * the journal is marked STAGED. The live database and files are not touched, so a failure here changes nothing.
     *
     * On [RestoreResult.Success] the caller must restart the app process: the swap happens at the next start, before the
     * database is opened ([RestoreJournal.recover]).
     */
    suspend fun restore(source: Uri, secret: CharArray): RestoreResult = restore(source, secret, null)

    /** [external] gets the vault the secret opened, and with it the attachments of a cloud snapshot. */
    suspend fun restore(source: Uri, secret: CharArray, external: ((RecoveryVault.Open) -> ExternalFiles)?): RestoreResult = mutex.withLock { withContext(io) {
        var vault: RecoveryVault.Open? = null
        staging.deleteRecursively(); staging.mkdirs()
        var stagingStarted = false
        try {
            requireSpace(source)
            val manifest = decryptAndVerify(source, external?.let { e -> ExternalFiles { n, s, t -> e(vault!!).fetch(n, s, t).also { check(it) { "A photo or document is missing" } } } }) { input, body -> BackupCrypto.decrypt(secret, input, { vault = it }, body) }
            val extracted = File(staging, "extracted")
            // Counted now, from the backup itself, to be compared with the app's database after the swap and its migrations.
            val counted = SQLiteDatabase.openDatabase(File(extracted, DB_ENTRY).path, "", null, SQLiteDatabase.OPEN_READONLY, null).use { d -> RestoreCheck.count { d.rawQuery(it, null) } }
            RestoreCheck.save(context, RestoreCheck(manifest.createdAt, manifest.appVersion, (manifest.checksums.keys + manifest.external.keys).count { it.startsWith(FILES_PREFIX) }, counted))
            swap.prepareStaging(); stagingStarted = true
            val newEncrypted = swap.stagedDatabase
            reencrypt(File(extracted, DB_ENTRY), newEncrypted, manifest.schemaVersion)
            // The plaintext copy isn't needed any more: don't keep it on disk while the rest is prepared.
            File(extracted, DB_ENTRY).delete()
            val stagedFiles = swap.stagedAttachments
            val extractedFiles = File(extracted, FILES_PREFIX.trimEnd('/'))
            // Encrypted with this phone's own file key as they are staged; each decrypted copy is deleted at once.
            val secure = SecureFiles.get(context)
            extractedFiles.walkTopDown().filter { it.isFile }.toList().forEach { f ->
                f.inputStream().use { secure.write(it, File(stagedFiles, f.relativeTo(extractedFiles).path)) }; f.delete()
            }
            check(stagedFiles.mkdirs() || stagedFiles.isDirectory) { "Could not prepare the attachments folder" }
            // Swapped in with the database as one unit (this device's app lock is kept), together with onboarding = done.
            val restoredPrefs = File(extracted, PREFS_ENTRY).takeIf(File::exists)?.let { json.decodeFromString<Map<String, String>>(it.readText()) }.orEmpty() +
                ("onboarding_complete" to "b:true")
            swap.markStaged(restoredPrefs)
            // The restored records are older than what this phone may have sent already: it goes on as a new phone.
            com.buildledger.core.data.sync.DeviceId.renew(context)
            // Pending alarms point at reminder ids of the current data; they are rescheduled from the restored data on restart
            // (or from the current data again if the swap is rolled back).
            runCatching { reminders.cancelAll() }
            // A new phone carries on with the vault its records came from, so the same password and recovery key open its next backups.
            vault?.let { runCatching { RecoveryVault.get(context).adopt(it) } }
            RestoreResult.Success(manifest)
        } catch (e: BackupCrypto.WrongPasswordException) {
            if (stagingStarted) runCatching { swap.discardStaging() }
            RestoreResult.Error("Wrong recovery password or key, or the backup file is damaged.")
        } catch (e: BackupCrypto.NotABackupException) {
            if (stagingStarted) runCatching { swap.discardStaging() }
            RestoreResult.Error("This file is not a BuildLedger backup.")
        } catch (e: kotlinx.coroutines.CancellationException) {
            if (stagingStarted) runCatching { swap.discardStaging() }
            throw e
        } catch (e: Exception) {
            if (stagingStarted) runCatching { swap.discardStaging() }
            RestoreResult.Error("Restore failed: ${e.message ?: e.javaClass.simpleName}. Your existing data was not changed.")
        } finally {
            // Plaintext (decrypted zip, extracted database) never outlives the call; RestoreJournal.recover also removes it at startup.
            staging.deleteRecursively()
        }
    } }

    /**
     * Phase 3 of a restore, right after injection and before any screen opens: once the restored database answers a query
     * (which also runs its migrations) the restore is final and the previous data is deleted. If it can't be opened, the next
     * start puts the previous data and settings back. No-op when no restore is pending.
     */
    suspend fun confirmPendingRestore(): Unit = withContext(io) {
        if (!swap.isSwapped()) return@withContext
        val opened = runCatching {
            db.openHelper.readableDatabase.query(SimpleSQLiteQuery("SELECT COUNT(*) FROM projects")).use { check(it.moveToFirst()) }
        }
        if (opened.isSuccess) swap.markDone() else swap.markRevert()
        if (opened.isSuccess) runCatching {
            RestoreCheck.load(context)?.let { c -> RestoreCheck.save(context, c.copy(restoredAt = time.nowMillis(), filesAfter = files.root.listFiles().orEmpty().count { it.isFile && !it.name.endsWith(SecureFiles.PARTIAL) },
                after = RestoreCheck.count { db.openHelper.readableDatabase.query(SimpleSQLiteQuery(it)) })) }
        }
    }

    /** The comparison of the last finished restore, or null. */
    fun restoreCheck(): RestoreCheck? = RestoreCheck.load(context)?.takeIf { it.restoredAt > 0 }
    fun restoreCheckSeen() { restoreCheck()?.takeIf { !it.seen }?.let { RestoreCheck.save(context, it.copy(seen = true)) } }

    /** Reads every photo and document back and compares it with the fingerprint in its record. Returns the names of those that are missing or changed. */
    suspend fun checkFiles(): List<String> = withContext(io) {
        db.openHelper.readableDatabase.query(SimpleSQLiteQuery("SELECT originalName, relativePath, sha256 FROM attachments")).use { c -> buildList { while (c.moveToNext()) add(Triple(c.getString(0), c.getString(1), c.getString(2))) } }
            .filter { (_, path, sum) -> runCatching { files.open(files.resolve(path)).use(::sha256) }.getOrNull() != sum }.map { it.first }
    }

    /** Thumbnails are derived data: rebuilt after a restore, also if that was interrupted earlier. */
    suspend fun rebuildThumbnailsIfNeeded(): Unit = withContext(io) {
        if (!swap.thumbnailsPending()) return@withContext
        files.clearThumbnails()
        files.root.walkTopDown().filter { it.isFile && it.extension.lowercase() in setOf("jpg", "jpeg", "png", "webp", "heic") }
            .forEach { runCatching { files.makeThumbnail(it) } }
        swap.thumbnailsRebuilt()
    }

    /** Stops early when the phone clearly can't hold the decrypted copy; running out later also changes nothing. */
    private fun requireSpace(source: Uri) {
        val size = runCatching { context.contentResolver.openAssetFileDescriptor(source, "r")?.use { it.length } }.getOrNull() ?: return
        require(size <= 0 || staging.usableSpace > size * 2 + SPACE_MARGIN) { "There isn't enough free storage to restore this backup" }
    }

    /** Why the last restore was rolled back (shown once on the backup screen), or null. */
    fun lastRestoreFailure(): String? = RestoreJournal.lastFailure(context)
    fun clearRestoreFailure() = RestoreJournal.clearFailure(context)

    private suspend fun decryptAndVerify(source: Uri, external: ExternalFiles?, decrypt: (InputStream, (InputStream) -> Unit) -> Unit): BackupManifest {
        val zipFile = File(staging, "payload.zip")
        context.contentResolver.openInputStream(source)!!.use { input ->
            decrypt(input) { body -> zipFile.outputStream().use { body.copyTo(it) } }
        }
        val extracted = File(staging, "extracted").apply { mkdirs() }
        var manifest: BackupManifest? = null
        val base = extracted.canonicalPath + File.separator
        var entries = 0
        var total = 0L
        ZipInputStream(zipFile.inputStream()).use { zip ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val e = zip.nextEntry ?: break
                require(++entries <= MAX_ENTRIES) { "Backup has too many files" }
                val out = File(extracted, e.name).canonicalFile
                require(out.path.startsWith(base)) { "Invalid entry in backup" }
                if (e.isDirectory) { out.mkdirs(); continue }
                out.parentFile?.mkdirs()
                var size = 0L
                out.outputStream().use { o ->
                    while (true) {
                        val n = zip.read(buf); if (n < 0) break
                        size += n; total += n
                        require(size <= MAX_ENTRY_BYTES) { "Backup contains a file that is too large" }
                        require(total <= MAX_TOTAL_BYTES) { "Backup is too large to restore" }
                        o.write(buf, 0, n)
                    }
                }
                if (e.name == MANIFEST_ENTRY) {
                    require(size <= MAX_MANIFEST_BYTES) { "Backup manifest is invalid" }
                    manifest = json.decodeFromString<BackupManifest>(out.readText())
                }
            }
        }
        zipFile.delete() // Extracted: the decrypted zip isn't needed any more.
        val m = manifest ?: throw IllegalStateException("Backup has no manifest")
        require(m.format == "buildledger-backup") { "Not a BuildLedger backup" }
        require(m.schemaVersion <= BuildLedgerDatabase.VERSION) { "This backup was made by a newer version of BuildLedger. Update the app first." }
        require(DB_ENTRY in m.checksums) { "Backup is incomplete ($DB_ENTRY)" }
        if (m.external.isNotEmpty()) requireNotNull(external) { "This file is one part of a cloud backup. Restore it from the cloud." }
        m.external.forEach { (name, sum) ->
            val out = File(extracted, name).canonicalFile
            require(name.startsWith(FILES_PREFIX) && out.path.startsWith(base)) { "Invalid entry in backup" }
            out.parentFile?.mkdirs()
            if (external!!.fetch(name, sum, out)) require(sha256(out) == sum) { "Backup is incomplete or damaged ($name)" }
        }
        val listed = m.checksums.keys + m.external.keys + MANIFEST_ENTRY
        extracted.walkTopDown().filter { it.isFile }.forEach { require(it.relativeTo(extracted).path in listed) { "Backup contains an unlisted file" } }
        m.checksums.forEach { (name, sum) ->
            val f = File(extracted, name)
            require(f.exists() && sha256(f) == sum) { "Backup is incomplete or damaged ($name)" }
        }
        // Validate the database itself before it can replace anything.
        SQLiteDatabase.openDatabase(File(extracted, DB_ENTRY).path, "", null, SQLiteDatabase.OPEN_READONLY, null).use { plain ->
            plain.rawQuery("PRAGMA integrity_check", null).use { c -> c.moveToFirst(); require(c.getString(0) == "ok") { "Backup database failed its integrity check" } }
            plain.rawQuery("PRAGMA foreign_key_check", null).use { c -> require(!c.moveToFirst()) { "Backup database has broken references" } }
            plain.rawQuery("SELECT COUNT(*) FROM room_master_table", null).use { c -> require(c.moveToFirst()) }
        }
        return m
    }

    /**
     * Plaintext copy of the live encrypted database (inside app-private staging, deleted afterwards), as of one moment.
     *
     * Made through a connection of its own. ATTACH on the app's connection makes Android reopen it, and with it Room loses its change tracking:
     * open screens stop updating and new ones can crash until the app is restarted (1.0.0 and 1.1.0 did that).
     */
    private fun exportPlainDatabase(dest: File) {
        dest.delete()
        val live = context.getDatabasePath(BuildLedgerDatabase.NAME).path.replace("'", "''")
        db.openHelper.writableDatabase // open, so the file exists and is migrated
        SQLiteDatabase.openDatabase(dest.path, "", null, SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.CREATE_IF_NECESSARY, null).use { p ->
            p.execSQL("ATTACH DATABASE '$live' AS live KEY '${String(keys.passphrase(), Charsets.US_ASCII)}'")
            p.beginTransaction()
            try { p.rawQuery("SELECT sqlcipher_export('main', 'live')", null).use { it.moveToFirst() }; p.setTransactionSuccessful() } finally { p.endTransaction() }
            p.execSQL("PRAGMA main.user_version = ${BuildLedgerDatabase.VERSION}")
            p.execSQL("DETACH DATABASE live")
        }
    }

    /** Re-encrypts a verified plaintext backup database with this device's key. */
    private fun reencrypt(plain: File, dest: File, schemaVersion: Int) {
        dest.delete()
        val key = String(keys.passphrase(), Charsets.US_ASCII)
        // An attached database inherits these flags: without CREATE_IF_NECESSARY, SQLite can't create [dest] (error 14).
        SQLiteDatabase.openDatabase(plain.path, "", null, SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.CREATE_IF_NECESSARY, null).use { p ->
            p.execSQL("ATTACH DATABASE '${dest.path.replace("'", "''")}' AS enc KEY '$key'")
            p.rawQuery("SELECT sqlcipher_export('enc')", null).use { it.moveToFirst() }
            p.execSQL("PRAGMA enc.user_version = $schemaVersion")
            p.execSQL("DETACH DATABASE enc")
        }
        // The staged copy must open with this device's key before it can be swapped in.
        SQLiteDatabase.openDatabase(dest.path, key, null, SQLiteDatabase.OPEN_READONLY, null).use { e ->
            e.rawQuery("PRAGMA quick_check", null).use { c -> c.moveToFirst(); require(c.getString(0) == "ok") { "The restored database failed its check" } }
            e.rawQuery("PRAGMA user_version", null).use { c -> c.moveToFirst(); require(c.getInt(0) == schemaVersion) { "The restored database has the wrong version" } }
        }
    }

    private fun countRows(plain: File): Pair<Int, Int> =
        SQLiteDatabase.openDatabase(plain.path, "", null, SQLiteDatabase.OPEN_READONLY, null).use { p ->
            val projects = p.rawQuery("SELECT COUNT(*) FROM projects", null).use { it.moveToFirst(); it.getInt(0) }
            val atts = p.rawQuery("SELECT COUNT(*) FROM attachments", null).use { it.moveToFirst(); it.getInt(0) }
            projects to atts
        }

    companion object {
        const val MANIFEST_ENTRY = "manifest.json"
        const val DB_ENTRY = "database.sqlite"
        const val PREFS_ENTRY = "preferences.json"
        const val FILES_PREFIX = "attachments/"
        const val MIME = "application/octet-stream"
        private const val SPACE_MARGIN = 64L * 1024 * 1024
        private const val MAX_ENTRIES = 100_000
        private const val MAX_ENTRY_BYTES = 2L * 1024 * 1024 * 1024
        private const val MAX_TOTAL_BYTES = 16L * 1024 * 1024 * 1024
        private const val MAX_MANIFEST_BYTES = 32L * 1024 * 1024
        /** The first entry of a decrypted backup. */
        fun readManifest(input: InputStream): BackupManifest { val zip = ZipInputStream(input); check(zip.nextEntry?.name == MANIFEST_ENTRY) { "Backup has no manifest" }; return Json { ignoreUnknownKeys = true }.decodeFromString(zip.readBytes().decodeToString()) }
        fun sha256(f: File): String = f.inputStream().use { sha256(it) }
        fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        fun sha256(input: InputStream): String {
            val md = MessageDigest.getInstance("SHA-256"); val buf = ByteArray(64 * 1024)
            while (true) { val n = input.read(buf); if (n < 0) break; md.update(buf, 0, n) }
            return md.digest().joinToString("") { "%02x".format(it) }
        }
    }
}

package com.buildledger.app

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.buildledger.core.data.di.DatabaseFactory
import com.buildledger.core.database.BuildLedgerDatabase
import com.buildledger.core.security.DatabaseKeyProvider
import com.buildledger.core.security.KeystoreCipher
import net.zetetic.database.sqlcipher.SQLiteDatabase
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.system.measureTimeMillis

/**
 * The key that opens the database at once is worked out from the passphrase and kept (docs/SECURITY.md). Whatever happens to it, the records open: by the passphrase
 * alone, as in every earlier version. And a file that can't be read stays where it is.
 */
@RunWith(AndroidJUnit4::class)
class DatabaseKeyTest {
    private val inst = InstrumentationRegistry.getInstrumentation(); private val root = File(inst.targetContext.cacheDir, "db-key")
    @Before fun setUp() { root.deleteRecursively(); root.mkdirs() }
    @After fun tearDown() { root.deleteRecursively() }

    private val ctx by lazy { TestPhone(inst.targetContext, root, "a").ctx }
    private val file get() = ctx.getDatabasePath(BuildLedgerDatabase.NAME); private val kept get() = File(ctx.noBackupFilesDir, "db.derived.enc"); private val keys get() = DatabaseKeyProvider(ctx)
    private fun salt() = file.inputStream().use { i -> ByteArray(16).also { i.read(it) } }.toList()
    /** Opens the app's database the app's way. */
    private fun <T> app(use: (BuildLedgerDatabase) -> T): T { val db = DatabaseFactory.open(ctx, keys); return try { use(db) } finally { db.close() } }
    private fun name(db: BuildLedgerDatabase) = db.openHelper.readableDatabase.query("SELECT name FROM suppliers").use { if (it.moveToFirst()) it.getString(0) else null }
    private fun write(db: BuildLedgerDatabase, name: String) = db.openHelper.writableDatabase.run { execSQL("DELETE FROM suppliers"); execSQL("INSERT INTO suppliers (name, phone, contactPerson, materials, address, gstin, creditDays, isActive, notes, createdAt, updatedAt) VALUES ('$name','','','','','',0,1,'',0,0)") }
    /** The way of every version before 2.1.1, and of backup and restore: the passphrase alone. */
    private fun byPassphrase(passphrase: ByteArray = keys.passphrase(), f: File = file): String = SQLiteDatabase.openDatabase(f.path, passphrase, null, SQLiteDatabase.OPEN_READWRITE, { _, _ -> }, null).use { d -> d.rawQuery("SELECT name FROM suppliers", null).use { it.moveToFirst(); it.getString(0) } }
    /** Rewrites the file as earlier versions made it: with the passphrase, and a salt of its own. */
    private fun asBefore() { val old = File(file.path + ".old"); SQLiteDatabase.openDatabase(file.path, keys.passphrase(), null, SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.CREATE_IF_NECESSARY, { _, _ -> }, null).use { d ->
        d.execSQL("ATTACH DATABASE '${old.path}' AS old KEY '${String(keys.passphrase())}'"); d.rawQuery("SELECT sqlcipher_export('old')", null).use { it.moveToFirst() }; d.execSQL("PRAGMA old.user_version = ${BuildLedgerDatabase.VERSION}"); d.execSQL("DETACH DATABASE old") }
        File(file.path + "-wal").delete(); File(file.path + "-shm").delete(); assertTrue(old.renameTo(file)) }

    @Test fun aFileOfAnEarlierVersion_opens_andAtOnceFromTheSecondTimeOn() {
        app { write(it, "Gupta") }; asBefore(); kept.delete(); val was = salt()
        val before = measureTimeMillis { byPassphrase() }; val first = measureTimeMillis { assertEquals("Gupta", app(::name)) }; assertTrue(kept.exists()); val note = kept.readBytes()
        val then = List(3) { measureTimeMillis { assertEquals("Gupta", app(::name)) } }; Log.i("BLPerf", "database: one connection by passphrase $before ms; first start $first ms; then $then ms")
        assertArrayEquals("worked out once", note, kept.readBytes()); assertEquals("the file keeps its salt", was, salt()); assertEquals("and the passphrase still opens it", "Gupta", byPassphrase())
        app { write(it, "Sharma") }; assertEquals("Sharma", byPassphrase()); assertTrue("faster than one connection before: $then ms, $before ms", then.min() < before)
    }

    @Test fun aNewDatabase_alsoOpensByThePassphrase() { app { write(it, "Gupta") }; assertTrue(kept.exists()); assertEquals("Gupta", byPassphrase()); assertEquals("Gupta", app(::name)) }

    @Test fun theKeptKey_goneDamagedOrOfAnotherFile_doesNoHarm() {
        app { write(it, "Gupta") }; val note = kept.readBytes(); assertTrue(kept.delete()); assertEquals("Gupta", app(::name)); assertTrue(kept.exists())
        kept.writeBytes(note.copyOf(20)); assertEquals("cut off", "Gupta", app(::name)); kept.writeBytes(ByteArray(note.size) { 7 }); assertEquals("damaged", "Gupta", app(::name)); kept.writeBytes(ByteArray(0)); assertEquals("empty", "Gupta", app(::name))
        val of = salt(); asBefore(); assertNotEquals("as after a restore", of, salt()); kept.writeBytes(note); assertEquals("of the database before", "Gupta", app(::name)); assertNotEquals(note.toList(), kept.readBytes().toList())
    }

    /** If SQLCipher ever made its keys in another way, the key worked out here wouldn't fit. Then everything goes on as before 2.1.1. */
    @Test fun aKeyThatDoesNotFit_isNeverKept() {
        app { write(it, "Gupta") }; kept.delete(); var asked = 0; assertArrayEquals(keys.passphrase(), keys.opener(file) { asked++; false }); assertEquals(1, asked); assertFalse(kept.exists()); assertEquals("Gupta", app(::name))
    }

    /** Neither a damaged file nor a wrong key makes the app delete the records. Room and SQLite would, if they were left to themselves. */
    @Test fun aFileThatCannotBeRead_staysAsItIs() {
        app { write(it, "Gupta") }; val good = file.readBytes(); val bad = good.copyOf().also { b -> for (i in 200 until b.size step 97) b[i] = (b[i] + 1).toByte() }
        for ((what, content) in listOf("damaged inside" to bad, "not a database" to ByteArray(9_000) { 5 }, "too short" to good.copyOf(700))) {
            file.writeBytes(content); assertTrue(what, runCatching { app(::name) }.isFailure); assertTrue("$what: the file is still there", file.exists()); assertArrayEquals(what, content, file.readBytes()) }
        file.writeBytes(good); assertEquals("put right again", "Gupta", app(::name))
        // Another phone's key, or the Keystore has lost its own: nothing opens, and nothing is changed.
        val secret = File(ctx.noBackupFilesDir, "db.key.enc"); val mine = secret.readBytes(); secret.writeBytes(KeystoreCipher().encrypt(ByteArray(64) { 'a'.code.toByte() })); kept.delete(); assertTrue(runCatching { app(::name) }.isFailure); assertArrayEquals(good, file.readBytes())
        secret.writeBytes(ByteArray(80) { 3 }); assertTrue(runCatching { app(::name) }.isFailure); assertArrayEquals(good, file.readBytes()); secret.writeBytes(mine); assertEquals("Gupta", app(::name))
    }
}

package com.buildledger.core.data.di

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import com.buildledger.core.common.ApplicationScope
import com.buildledger.core.common.DefaultDispatcher
import com.buildledger.core.common.IoDispatcher
import com.buildledger.core.common.SystemTimeSource
import com.buildledger.core.common.TimeSource
import com.buildledger.core.database.BuildLedgerDatabase
import com.buildledger.core.security.DatabaseKeyProvider
import com.buildledger.core.security.KeystoreCipher
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import net.zetetic.database.sqlcipher.SQLiteDatabase
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import java.io.File
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DataModule {
    @Provides @IoDispatcher fun io(): CoroutineDispatcher = Dispatchers.IO
    @Provides @DefaultDispatcher fun defaultDispatcher(): CoroutineDispatcher = Dispatchers.Default
    @Provides @Singleton @ApplicationScope fun appScope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @Provides @Singleton fun time(): TimeSource = SystemTimeSource()
    @Provides @Singleton fun keystore(): KeystoreCipher = KeystoreCipher()
    @Provides @Singleton fun dbKey(@ApplicationContext c: Context, k: KeystoreCipher) = DatabaseKeyProvider(c, k)

    @Provides @Singleton
    fun database(@ApplicationContext context: Context, keys: DatabaseKeyProvider): BuildLedgerDatabase =
        DatabaseFactory.open(context, keys)

    @Provides fun projectDao(db: BuildLedgerDatabase) = db.projectDao()
    @Provides fun workforceDao(db: BuildLedgerDatabase) = db.workforceDao()
    @Provides fun ledgerDao(db: BuildLedgerDatabase) = db.ledgerDao()
    @Provides fun materialDao(db: BuildLedgerDatabase) = db.materialDao()
    @Provides fun siteDao(db: BuildLedgerDatabase) = db.siteDao()
    @Provides fun retentionDao(db: BuildLedgerDatabase) = db.retentionDao()
    @Provides fun allocationDao(db: BuildLedgerDatabase) = db.allocationDao()
    @Provides fun quoteDao(db: BuildLedgerDatabase) = db.quoteDao()
    @Provides fun planDao(db: BuildLedgerDatabase) = db.planDao()
    @Provides fun syncDao(db: BuildLedgerDatabase) = db.syncDao()
}

/** Opens the SQLCipher-encrypted database. Also used by backup restore to open a staged copy. */
object DatabaseFactory {
    init { System.loadLibrary("sqlcipher") }

    fun open(context: Context, keys: DatabaseKeyProvider, name: String = BuildLedgerDatabase.NAME): BuildLedgerDatabase =
        Room.databaseBuilder(context, BuildLedgerDatabase::class.java, name)
            .openHelperFactory { KeyedOnFirstUse(it) { val file = context.getDatabasePath(name); keys.opener(file) { key -> opens(file, key) } } }
            .addMigrations(*BuildLedgerDatabase.MIGRATIONS)
            .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
            .addCallback(object : RoomDatabase.Callback() {
                override fun onOpen(db: SupportSQLiteDatabase) {
                    db.execSQL("PRAGMA foreign_keys = ON")
                    com.buildledger.core.database.SyncSchema.onOpen(db, com.buildledger.core.data.sync.DeviceId.get(context))
                }
            })
            .build()

    /** Whether [key] fits. Reads one line and changes nothing; the library's own way of dealing with an unreadable file, which may be to delete it, is switched off. */
    private fun opens(file: File, key: ByteArray): Boolean = runCatching {
        SQLiteDatabase.openDatabase(file.path, key, null, SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.ENABLE_WRITE_AHEAD_LOGGING, { _, _ -> }, null).use { it.rawQuery("SELECT COUNT(*) FROM sqlite_master", null).use { c -> c.moveToFirst() } }
    }.getOrDefault(false)
}

/** Asks for the key when the database is first used, on that background thread, and not while the app is being drawn for the first time. */
private class KeyedOnFirstUse(private val config: SupportSQLiteOpenHelper.Configuration, private val key: () -> ByteArray) : SupportSQLiteOpenHelper {
    private var writeAhead: Boolean? = null; private var opened: SupportSQLiteOpenHelper? = null
    @Synchronized private fun helper() = opened ?: SupportOpenHelperFactory(key()).create(config).also { h -> writeAhead?.let(h::setWriteAheadLoggingEnabled); opened = h }
    override val databaseName: String? get() = config.name
    @Synchronized override fun setWriteAheadLoggingEnabled(enabled: Boolean) { writeAhead = enabled; opened?.setWriteAheadLoggingEnabled(enabled) }
    override val writableDatabase: SupportSQLiteDatabase get() = helper().writableDatabase
    override val readableDatabase: SupportSQLiteDatabase get() = helper().readableDatabase
    @Synchronized override fun close() { opened?.close() }
}

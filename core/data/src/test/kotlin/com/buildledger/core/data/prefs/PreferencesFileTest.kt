package com.buildledger.core.data.prefs

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.buildledger.core.model.ThemePreference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Settings files written by a restore, with the real DataStore. */
class PreferencesFileTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun <T> prefs(f: File, block: suspend (UserPreferencesRepository) -> T): T = runBlocking {
        val job = Job()
        try { block(UserPreferencesRepository(PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) { f })) } finally { job.cancelAndJoin() }
    }

    @Test fun merge_takesBackupSettings_keepsThisDevicesLock_andDoesNotTouchTheLiveFile() {
        val live = tmp.newFolder("live").resolve("p.preferences_pb"); val other = tmp.newFolder("other").resolve("p.preferences_pb")
        prefs(live) { it.setTheme(ThemePreference.LIGHT); it.setBulkUnit("cum"); it.setAppLock(true, "this-hash", 4); it.recordPinFailure(3, 0) }
        val backup = prefs(other) { it.setTheme(ThemePreference.DARK); it.setActiveProject(7); it.setAppLock(true, "other-hash", 8); it.exportAll() }
        assertTrue(backup.keys.none { it in PreferencesFile.SECURITY_KEYS })
        val before = live.readBytes()
        val dest = tmp.newFolder("staged").resolve("p.preferences_pb")
        PreferencesFile.merge(live, backup + ("pin_hash" to "s:injected") + ("pin_length" to "i:8") + ("app_lock" to "b:false"), dest)
        assertArrayEquals(before, live.readBytes())
        val r = prefs(dest) { it.current() }
        assertEquals(ThemePreference.DARK, r.theme); assertEquals(7L, r.activeProjectId); assertEquals("cft", r.bulkUnit)
        assertTrue(r.appLockEnabled); assertEquals("this-hash", r.pinHash); assertEquals(4, r.pinLength); assertEquals(3, r.failedPinAttempts)
        assertEquals(listOf(dest.name), dest.parentFile!!.list()!!.toList())
    }

    @Test fun merge_withoutExistingSettings() {
        val dest = tmp.newFolder("staged").resolve("p.preferences_pb")
        PreferencesFile.merge(File(tmp.root, "none/p.preferences_pb"), mapOf("theme" to "s:DARK"), dest)
        assertEquals(ThemePreference.DARK, prefs(dest) { it.current() }.theme)
    }
}

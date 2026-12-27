package com.buildledger.app

import android.view.View
import android.view.WindowManager
import android.view.inspector.WindowInspector
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.buildledger.core.data.prefs.AppPreferences
import com.buildledger.core.data.prefs.UserPreferencesRepository
import com.buildledger.app.lock.unlockWith
import com.buildledger.core.security.PinHasher
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import javax.inject.Inject

/** App lock on the real activity: cold start and returning from the background never show content. Settings are put back. */
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
class AppLockTest {
    @get:Rule val hilt = HiltAndroidRule(this)
    @Inject lateinit var prefs: UserPreferencesRepository
    private lateinit var before: AppPreferences
    @Before fun setUp() { hilt.inject(); before = runBlocking { prefs.current() } }
    @After fun restore() = runBlocking { prefs.setAppLock(before.appLockEnabled, before.pinHash, before.pinLength); prefs.setBiometric(before.biometricEnabled); prefs.setLockAfter(before.lockAfterSeconds) }

    private fun MainActivity.content() = findViewById<View>(android.R.id.content)
    private fun MainActivity.secure() = window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0
    private fun MainActivity.otherVisible() = WindowInspector.getGlobalWindowViews().count { it !== window.decorView && it.visibility == View.VISIBLE }
    private fun ActivityScenario<MainActivity>.eventually(what: String, check: (MainActivity) -> Boolean) {
        var ok = false; val end = System.currentTimeMillis() + 10_000
        while (!ok && System.currentTimeMillis() < end) { onActivity { ok = check(it) }; if (!ok) Thread.sleep(50) }
        assertTrue(what, ok)
    }

    @Test fun coldStart_showsOnlyTheLock_andIsSecure() {
        runBlocking { prefs.setAppLock(true, PinHasher.hash("4826")); prefs.setBiometric(false); prefs.setLockAfter(0) }
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            s.onActivity { assertEquals("hidden from the first frame", View.INVISIBLE, it.content().visibility); assertTrue(it.secure()) }
            s.eventually("lock window shown") { it.otherVisible() == 1 }
            s.onActivity { assertEquals(View.INVISIBLE, it.content().visibility) }
            s.recreate()
            s.onActivity { assertEquals(View.INVISIBLE, it.content().visibility); assertTrue(it.secure()) }
        }
    }

    /** The window that asks for the finger or the phone's own lock. Android 10 closes an app that asks for a combination it doesn't know. */
    @Test fun askingForTheFinger_worksOnThisAndroid_andTheLockStays() {
        assertEquals(BIOMETRIC_STRONG or DEVICE_CREDENTIAL, unlockWith(30)); assertEquals(BIOMETRIC_WEAK or DEVICE_CREDENTIAL, unlockWith(29)); BiometricPrompt.PromptInfo.Builder().setTitle("Unlock").setAllowedAuthenticators(unlockWith()).build()
        runBlocking { prefs.setAppLock(true, PinHasher.hash("4826")); prefs.setBiometric(true); prefs.setLockAfter(0) }
        ActivityScenario.launch(MainActivity::class.java).use { s -> s.eventually("lock window shown") { it.otherVisible() >= 1 }; Thread.sleep(1_000); s.onActivity { assertEquals("nothing opens by itself", View.INVISIBLE, it.content().visibility) } }
    }

    @Test fun background_hidesContentBeforeTheAppLeaves() {
        runBlocking { prefs.setAppLock(false, "") }
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            s.eventually("open without a lock") { it.content().visibility == View.VISIBLE && !it.secure() }
            runBlocking { prefs.setAppLock(true, PinHasher.hash("4826")); prefs.setBiometric(false); prefs.setLockAfter(0) }
            s.eventually("secure once the lock is on") { it.secure() }
            s.moveToState(Lifecycle.State.CREATED)
            s.onActivity { assertEquals(View.INVISIBLE, it.content().visibility) }
            Thread.sleep(1_500) // the process counts as in the background after 700 ms
            s.moveToState(Lifecycle.State.RESUMED)
            s.onActivity { assertEquals("still hidden on return", View.INVISIBLE, it.content().visibility) }
            s.eventually("lock window shown") { it.otherVisible() == 1 }
        }
    }
}

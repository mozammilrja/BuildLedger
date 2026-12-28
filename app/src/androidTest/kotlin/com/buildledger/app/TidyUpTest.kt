package com.buildledger.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.buildledger.core.data.prefs.AppPreferences
import com.buildledger.core.data.prefs.UserPreferencesRepository
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import javax.inject.Inject

/**
 * Switches off what a test left on in the test app when it was cut off, because the phone was needed. Above all the lock: behind it every later test sees nothing (27/12/2026).
 * scripts/device_session.sh runs it before the parts and after each interruption. Without "-e tidy yes" it is skipped.
 */
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
class TidyUpTest {
    @get:Rule val hilt = HiltAndroidRule(this)
    @Inject lateinit var prefs: UserPreferencesRepository

    @Test fun nothingIsLeftSwitchedOn(): Unit = runBlocking {
        assumeTrue("only when asked for", InstrumentationRegistry.getArguments().getString("tidy") == "yes")
        hilt.inject(); val usual = AppPreferences()
        prefs.setAppLock(false, ""); prefs.setBiometric(usual.biometricEnabled); prefs.setLockAfter(usual.lockAfterSeconds)
        prefs.setOnboardingComplete(); prefs.setTheme(usual.theme); prefs.setVoiceEntry(false); prefs.setNotifyPrivately(false)
        prefs.setEase(simple = false, textScale = 100, highContrast = false, reduceMotion = false)
        assertFalse(prefs.current().appLockEnabled)
    }
}

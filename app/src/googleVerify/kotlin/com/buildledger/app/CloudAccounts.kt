package com.buildledger.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import com.buildledger.core.backup.CloudAccount
import com.buildledger.core.cloud.AccessTokens
import com.buildledger.core.cloud.DriveStore
import com.buildledger.core.data.prefs.UserPreferencesRepository
import com.buildledger.core.google.GoogleDriveAccount

/**
 * Verify build only. `adb shell setprop debug.bl.cloud http://127.0.0.1:8787` replaces Google by scripts/fake_drive.py on the computer, so the real upload
 * and download code runs between emulators without any account. Without the property it is the same as in the other builds.
 */
object CloudAccounts {
    fun create(context: Context, prefs: UserPreferencesRepository): CloudAccount {
        val url = runCatching { Runtime.getRuntime().exec(arrayOf("getprop", "debug.bl.cloud")).inputStream.bufferedReader().readText().trim() }.getOrDefault("")
        return if (url.startsWith("http://127.0.0.1:")) TestAccount(prefs, url) else GoogleDriveAccount(context, prefs, BuildConfig.GOOGLE_CLIENT_ID)
    }

    private class TestAccount(private val prefs: UserPreferencesRepository, private val url: String) : CloudAccount {
        override val service = "Test storage"
        override val unavailable: String? = null
        override suspend fun connect(activity: Activity, ask: suspend (IntentSender) -> Intent?): Result<String> { prefs.setCloudAccount(NAME); return Result.success(NAME) }
        override suspend fun disconnect() = prefs.setCloudAccount("").let { }
        override fun store() = DriveStore(object : AccessTokens { override suspend fun token() = "test"; override suspend fun rejected(token: String) = Unit }, url)
        private companion object { const val NAME = "Test storage (not Google)" }
    }
}

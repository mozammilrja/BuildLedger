package com.buildledger.app

import android.content.Context
import com.buildledger.core.backup.CloudAccount
import com.buildledger.core.data.prefs.UserPreferencesRepository
import com.buildledger.core.google.GoogleDriveAccount

object CloudAccounts {
    fun create(context: Context, prefs: UserPreferencesRepository): CloudAccount = GoogleDriveAccount(context, prefs, BuildConfig.GOOGLE_CLIENT_ID)
}

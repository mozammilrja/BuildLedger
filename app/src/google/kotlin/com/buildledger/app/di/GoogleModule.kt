package com.buildledger.app.di

import android.content.Context
import com.buildledger.app.CloudAccounts
import com.buildledger.core.backup.CloudAccount
import com.buildledger.core.data.prefs.UserPreferencesRepository
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object GoogleModule {
    @Provides @Singleton fun account(@ApplicationContext context: Context, prefs: UserPreferencesRepository): CloudAccount = CloudAccounts.create(context, prefs)
}

package com.buildledger.app.di

import com.buildledger.core.data.repo.DemoDataSeeder
import com.buildledger.core.data.repo.DemoProjectLoader
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** verify build only: binds the Sharma Residence demo loader. Release builds have no binding, so the seeder isn't packaged. */
@Module
@InstallIn(SingletonComponent::class)
abstract class DemoModule {
    @Binds abstract fun demoLoader(impl: DemoDataSeeder): DemoProjectLoader
}

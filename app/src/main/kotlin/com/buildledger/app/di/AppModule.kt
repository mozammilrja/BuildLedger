package com.buildledger.app.di

import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** The demo loader is optional: only debug/verify source sets bind it (see DemoModule there). */
@Module
@InstallIn(SingletonComponent::class)
abstract class OptionalBindingsModule {
    @dagger.BindsOptionalOf abstract fun demoLoader(): com.buildledger.core.data.repo.DemoProjectLoader
}

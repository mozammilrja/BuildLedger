package com.buildledger.core.common

import javax.inject.Qualifier

/** Injection qualifiers for coroutine dispatchers, so tests can substitute a test dispatcher. */
@Qualifier @Retention(AnnotationRetention.BINARY) annotation class IoDispatcher
@Qualifier @Retention(AnnotationRetention.BINARY) annotation class DefaultDispatcher
@Qualifier @Retention(AnnotationRetention.BINARY) annotation class ApplicationScope


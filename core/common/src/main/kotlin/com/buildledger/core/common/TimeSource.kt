package com.buildledger.core.common

import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId

/** Wall-clock access behind an interface so date-dependent logic is testable. */
interface TimeSource {
    fun nowMillis(): Long
    fun today(): LocalDate
    fun zone(): ZoneId
}

class SystemTimeSource(private val clock: Clock = Clock.systemDefaultZone()) : TimeSource {
    override fun nowMillis(): Long = clock.millis()
    override fun today(): LocalDate = LocalDate.now(clock)
    override fun zone(): ZoneId = clock.zone
}

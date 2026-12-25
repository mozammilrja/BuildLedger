package com.buildledger.core.testing

import com.buildledger.core.common.TimeSource
import java.time.LocalDate
import java.time.ZoneId

/** Deterministic clock for tests. */
class FixedTime(var today: LocalDate = LocalDate.of(2026, 12, 23), private val zone: ZoneId = ZoneId.of("Asia/Kolkata")) : TimeSource {
    override fun nowMillis(): Long = today.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
    override fun today(): LocalDate = today
    override fun zone(): ZoneId = zone
}

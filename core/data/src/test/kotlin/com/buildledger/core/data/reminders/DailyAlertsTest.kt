package com.buildledger.core.data.reminders

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Duration
import java.time.LocalDateTime

class DailyAlertsTest {
    @Test fun nextRunIsTodayIfAhead_elseTomorrow() {
        assertEquals(Duration.ofHours(2), DailyAlerts.delayUntil(19, LocalDateTime.of(2026, 12, 24, 17, 0)))
        assertEquals(Duration.ofHours(23), DailyAlerts.delayUntil(19, LocalDateTime.of(2026, 12, 24, 20, 0)))
        assertEquals(Duration.ofDays(1), DailyAlerts.delayUntil(7, LocalDateTime.of(2026, 12, 24, 7, 0)))
    }
}

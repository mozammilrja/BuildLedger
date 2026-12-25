package com.buildledger.core.data.reminders

import com.buildledger.core.database.entity.ReminderEntity
import com.buildledger.core.model.ReminderRepeat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class ReminderTriggerTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private fun at(d: Int, h: Int) = ZonedDateTime.of(2026, 12, d, h, 0, 0, 0, zone).toInstant().toEpochMilli()
    private fun r(due: Long, repeat: ReminderRepeat) = ReminderEntity(title = "t", dueAt = due, repeat = repeat, createdAt = 0)

    @Test fun oneOffInThePastNeverFires() = assertNull(ReminderScheduler.nextTrigger(r(at(20, 9), ReminderRepeat.NONE), at(24, 9), zone))
    @Test fun futureFiresAtItsTime() = assertEquals(at(26, 9), ReminderScheduler.nextTrigger(r(at(26, 9), ReminderRepeat.NONE), at(24, 9), zone))
    @Test fun dailyMovesToTheNextOccurrence() = assertEquals(at(25, 9), ReminderScheduler.nextTrigger(r(at(20, 9), ReminderRepeat.DAILY), at(24, 9) + 1000, zone))
    @Test fun weeklyKeepsTheWeekday() = assertEquals(at(27, 9), ReminderScheduler.nextTrigger(r(at(20, 9), ReminderRepeat.WEEKLY), at(24, 9), zone))

    private fun on(y: Int, m: Int, d: Int) = ZonedDateTime.of(y, m, d, 9, 0, 0, 0, zone).toInstant().toEpochMilli()

    @Test fun monthlyOnThe31stUsesTheMonthEndThenReturnsToThe31st() {
        val jan31 = r(on(2027, 1, 31), ReminderRepeat.MONTHLY)
        // After the January occurrence: the last day of February.
        val feb = ReminderScheduler.nextTrigger(jan31, on(2027, 1, 31) + 1000, zone)
        assertEquals(on(2027, 2, 28), feb)
        // The clamped date isn't persisted, so the anchor stays on the 31st ...
        assertEquals(jan31.dueAt, ReminderScheduler.persistedDueAt(jan31, feb!!, zone))
        // ... and after February the next occurrence is 31/03, not 28/03.
        assertEquals(on(2027, 3, 31), ReminderScheduler.nextTrigger(jan31, on(2027, 2, 28) + 1000, zone))
        assertEquals(on(2027, 4, 30), ReminderScheduler.nextTrigger(jan31, on(2027, 3, 31) + 1000, zone))
        // A date that keeps the anchor's day is persisted as the new due time.
        assertEquals(on(2027, 3, 31), ReminderScheduler.persistedDueAt(jan31, on(2027, 3, 31), zone))
    }

    @Test fun dailyAndWeeklyPersistTheNextOccurrence() {
        val daily = r(at(20, 9), ReminderRepeat.DAILY)
        assertEquals(at(25, 9), ReminderScheduler.persistedDueAt(daily, at(25, 9), zone))
    }
}

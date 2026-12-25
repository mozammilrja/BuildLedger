package com.buildledger.app.reminders

import android.app.AlarmManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.buildledger.core.data.reminders.ReminderScheduler
import com.buildledger.core.database.entity.ReminderEntity
import com.buildledger.core.model.ReminderRepeat
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Opening the app after a reminder is due, but before Android delivered its inexact alarm, must not lose the alert. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class ReminderWindowTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val scheduler = ReminderScheduler(context)
    private val due = System.currentTimeMillis() + 3_600_000
    private fun alarms() = shadowOf(context.getSystemService(AlarmManager::class.java)).scheduledAlarms.map { it.triggerAtMs }
    private fun reminder(repeat: ReminderRepeat = ReminderRepeat.NONE) = ReminderEntity(id = 7, title = "Cure slab", dueAt = due, repeat = repeat, createdAt = 0)

    @Test fun oneOff_stillOnItsWay_isKept() { scheduler.scheduleFrom(reminder(), due - 1); scheduler.refresh(reminder(), due + 5 * 60_000); assertEquals(listOf(due), alarms()) }
    @Test fun daily_stillOnItsWay_isNotSkippedToTomorrow() {
        val r = reminder(ReminderRepeat.DAILY); scheduler.scheduleFrom(r, due - 1); scheduler.refresh(r, due + 5 * 60_000); assertEquals(listOf(due), alarms())
    }
    @Test fun afterReboot_dailyMovesOn_oneOffInThePastDoesNot() {
        val now = due + 5 * 60_000
        scheduler.refresh(reminder(), now); assertEquals(emptyList<Long>(), alarms())
        scheduler.refresh(reminder(ReminderRepeat.DAILY), now); assertEquals(1, alarms().size); assertEquals(true, alarms().single() > now)
    }
    @Test fun done_orLongPast_isCancelled() {
        scheduler.scheduleFrom(reminder(), due - 1); scheduler.refresh(reminder().copy(isDone = true), due + 1); assertEquals(emptyList<Long>(), alarms())
        scheduler.scheduleFrom(reminder(), due - 1); scheduler.refresh(reminder(), due + 2 * 3_600_000); assertEquals(emptyList<Long>(), alarms())
    }
}

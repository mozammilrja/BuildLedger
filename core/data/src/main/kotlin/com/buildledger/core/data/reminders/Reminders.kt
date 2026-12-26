package com.buildledger.core.data.reminders

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.buildledger.core.common.ApplicationScope
import com.buildledger.core.data.prefs.UserPreferencesRepository
import com.buildledger.core.database.dao.SiteDao
import com.buildledger.core.database.entity.ReminderEntity
import com.buildledger.core.model.ReminderRepeat
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Local reminders with AlarmManager (inexact `setAndAllowWhileIdle`: no exact-alarm permission needed, still fires in Doze).
 * Nothing leaves the device; repeats are rescheduled when they fire and after reboot. The "Reminder alarms" switch
 * (screen 251, [com.buildledger.core.data.prefs.AppPreferences.notifyReminders]) is enforced by the callers
 * ([com.buildledger.core.data.repo.ReminderRepository], [ReminderReceiver], [BootReceiver]).
 */
@Singleton
class ReminderScheduler @Inject constructor(@ApplicationContext private val context: Context) {
    private val alarms = context.getSystemService(AlarmManager::class.java)

    fun ensureChannel() {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Site reminders", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "Local reminders you set for payments, curing and deliveries"
        })
    }

    fun schedule(r: ReminderEntity) = scheduleFrom(r, System.currentTimeMillis())

    /** Schedules the first occurrence of [r] at or after [now]. */
    fun scheduleFrom(r: ReminderEntity, now: Long) {
        cancel(r.id)
        if (r.isDone || !r.notify) return
        val at = nextTrigger(r, now) ?: return
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending(r.id))
    }

    /**
     * Like [scheduleFrom], for app starts. Android may deliver an inexact alarm minutes after it is due; scheduling again in that
     * window would cancel an alert that is still on its way (and drop it, or skip to the next repeat), so it is left alone.
     */
    fun refresh(r: ReminderEntity, now: Long = System.currentTimeMillis()) {
        val onItsWay = !r.isDone && r.notify && now - r.dueAt in 1..DELIVERY_WINDOW_MS && existing(r.id) != null
        if (!onItsWay) scheduleFrom(r, now)
    }

    fun cancel(id: Long) { pending(id).let { alarms.cancel(it); it.cancel() } }

    /** Cancels the alarms of [reminders] (used when the switch is turned off and before a restore swaps the database). */
    fun cancelAll(reminders: List<ReminderEntity>) = reminders.forEach { cancel(it.id) }

    private fun intent(id: Long) = Intent(context, ReminderReceiver::class.java).putExtra(EXTRA_ID, id)
    private fun pending(id: Long): PendingIntent = PendingIntent.getBroadcast(context, id.toInt(), intent(id), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    /** Null once cancelled, after a reboot and after a force stop: then there is no alarm to wait for. */
    private fun existing(id: Long): PendingIntent? = PendingIntent.getBroadcast(context, id.toInt(), intent(id), PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)

    companion object {
        const val CHANNEL = "site_reminders"
        const val EXTRA_ID = "reminder_id"
        /** Longest delay expected for an inexact alarm. */
        const val DELIVERY_WINDOW_MS = 60 * 60_000L

        /** Notifications need the runtime permission only from Android 13 (API 33). */
        fun canPost(context: Context) = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

        /**
         * Next time the reminder should fire at or after [now]; null when a one-off reminder is in the past.
         * Occurrences are counted from the anchor ([ReminderEntity.dueAt]) as anchor + n periods, so a monthly reminder on
         * the 31st fires on the last day of shorter months and returns to the 31st afterwards (no drift).
         */
        fun nextTrigger(r: ReminderEntity, now: Long, zone: ZoneId = ZoneId.systemDefault()): Long? {
            if (r.dueAt >= now) return r.dueAt
            if (r.repeat == ReminderRepeat.NONE) return null
            val anchor = Instant.ofEpochMilli(r.dueAt).atZone(zone)
            var n = 1L
            while (true) {
                val t = when (r.repeat) {
                    ReminderRepeat.DAILY -> anchor.plusDays(n); ReminderRepeat.WEEKLY -> anchor.plusWeeks(n)
                    ReminderRepeat.MONTHLY -> anchor.plusMonths(n); ReminderRepeat.NONE -> return null
                }.toInstant().toEpochMilli()
                if (t >= now) return t
                n++
            }
        }

        /**
         * The due time to persist after an occurrence fired with [next] as the following one. A monthly reminder keeps its
         * anchor while [next] falls on a shortened month end (e.g. 31st → 28/02), so the original day of month isn't lost.
         */
        fun persistedDueAt(r: ReminderEntity, next: Long, zone: ZoneId = ZoneId.systemDefault()): Long {
            if (r.repeat != ReminderRepeat.MONTHLY) return next
            val anchorDay = Instant.ofEpochMilli(r.dueAt).atZone(zone).dayOfMonth
            return if (Instant.ofEpochMilli(next).atZone(zone).dayOfMonth == anchorDay) next else r.dueAt
        }
    }
}

@AndroidEntryPoint
class ReminderReceiver : BroadcastReceiver() {
    @Inject lateinit var dao: SiteDao
    @Inject lateinit var scheduler: ReminderScheduler
    @Inject lateinit var prefs: UserPreferencesRepository
    @Inject @ApplicationScope lateinit var scope: CoroutineScope

    @android.annotation.SuppressLint("MissingPermission") // canPost has asked
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra(ReminderScheduler.EXTRA_ID, 0)
        val pending = goAsync()
        scope.launch {
            try {
                val r = dao.reminder(id) ?: return@launch
                if (r.isDone || !r.notify) return@launch
                val p = prefs.current(); if (!p.notifyReminders) return@launch
                if (ReminderScheduler.canPost(context)) {
                    scheduler.ensureChannel()
                    val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
                    val n = NotificationCompat.Builder(context, ReminderScheduler.CHANNEL)
                        .setSmallIcon(android.R.drawable.ic_popup_reminder)
                        .setContentTitle(if (p.notifyPrivately) "BuildLedger reminder" else r.title)
                        .setContentText(if (p.notifyPrivately) "Open the app to see it." else r.notes.ifBlank { r.category })
                        .setAutoCancel(true)
                        .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                        .setPublicVersion(publicNotification(context, ReminderScheduler.CHANNEL))
                        .setContentIntent(PendingIntent.getActivity(context, 0, launch, PendingIntent.FLAG_IMMUTABLE))
                        .build()
                    NotificationManagerCompat.from(context).notify(r.id.toInt(), n)
                }
                if (r.repeat != ReminderRepeat.NONE) {
                    // Persist the next occurrence so the list shows it and a reboot reschedules from there.
                    val after = System.currentTimeMillis() + 1_000
                    val next = ReminderScheduler.nextTrigger(r, after) ?: return@launch
                    val updated = r.copy(dueAt = ReminderScheduler.persistedDueAt(r, next))
                    if (updated.dueAt != r.dueAt) dao.updateReminder(updated)
                    scheduler.scheduleFrom(updated, after)
                }
            } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; android.util.Log.e("BuildLedger", "The reminders couldn't be read", e) // the app says so when it is opened
            } finally { pending.finish() }
        }
    }
}

@AndroidEntryPoint
class BootReceiver : BroadcastReceiver() {
    @Inject lateinit var dao: SiteDao
    @Inject lateinit var scheduler: ReminderScheduler
    @Inject lateinit var prefs: UserPreferencesRepository
    @Inject @ApplicationScope lateinit var scope: CoroutineScope

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val pending = goAsync()
        scope.launch {
            try {
                val reminders = dao.pendingReminders()
                if (prefs.current().notifyReminders) reminders.forEach(scheduler::schedule) else scheduler.cancelAll(reminders)
            } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; android.util.Log.e("BuildLedger", "The reminders couldn't be read", e) // the app says so when it is opened
            } finally { pending.finish() }
        }
    }
}

/** What the phone's lock screen shows instead of names and notes when it is set to hide sensitive content. */
fun publicNotification(context: Context, channel: String): android.app.Notification =
    NotificationCompat.Builder(context, channel).setSmallIcon(android.R.drawable.ic_popup_reminder).setContentTitle("BuildLedger reminder").build()

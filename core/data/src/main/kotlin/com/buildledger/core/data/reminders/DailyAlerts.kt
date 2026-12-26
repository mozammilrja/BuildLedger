package com.buildledger.core.data.reminders

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.buildledger.core.data.prefs.UserPreferencesRepository
import com.buildledger.core.data.repo.MaterialRepository
import com.buildledger.core.database.dao.SiteDao
import com.buildledger.core.database.dao.WorkforceDao
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.first
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit

/**
 * Daily on-device alerts (screen 251): the attendance reminder at the chosen hour, and a morning site check (low stock and
 * curing due today). WorkManager runs them offline; each notification is posted only when there is something to act on.
 */
object DailyAlerts {
    const val CHANNEL = "daily_alerts"
    private const val ATTENDANCE = "daily_attendance_alert"
    private const val SITE_CHECK = "daily_site_check"
    const val KIND = "kind"

    /** Delay from [now] to the next [hour]:00 (today if still ahead, else tomorrow). */
    fun delayUntil(hour: Int, now: LocalDateTime): Duration {
        var next = now.toLocalDate().atTime(hour, 0)
        if (!next.isAfter(now)) next = next.plusDays(1)
        return Duration.between(now, next)
    }

    fun update(context: Context, attendance: Boolean, attendanceHour: Int, siteCheck: Boolean) {
        val wm = WorkManager.getInstance(context)
        fun enqueue(name: String, hour: Int) = wm.enqueueUniquePeriodicWork(name, ExistingPeriodicWorkPolicy.UPDATE,
            PeriodicWorkRequestBuilder<DailyAlertWorker>(1, TimeUnit.DAYS).setInitialDelay(delayUntil(hour, LocalDateTime.now()))
                .setInputData(workDataOf(KIND to name)).build())
        if (attendance) enqueue(ATTENDANCE, attendanceHour) else wm.cancelUniqueWork(ATTENDANCE)
        if (siteCheck) enqueue(SITE_CHECK, 7) else wm.cancelUniqueWork(SITE_CHECK)
    }

    internal fun isAttendance(kind: String?) = kind == ATTENDANCE
}

@HiltWorker
class DailyAlertWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val prefs: UserPreferencesRepository,
    private val workforce: WorkforceDao,
    private val site: SiteDao,
    private val materials: MaterialRepository,
    private val house: com.buildledger.core.database.dao.QuoteDao,
    private val plan: com.buildledger.core.data.repo.PlanRepository,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val p = prefs.current()
        val project = p.activeProjectId.takeIf { it > 0 } ?: return Result.success()
        val today = LocalDate.now().toEpochDay()
        val text = if (DailyAlerts.isAttendance(inputData.getString(DailyAlerts.KIND))) {
            if (!p.notifyDailyAttendance) return Result.success()
            val marked = workforce.observeProject(project).first().any { it.epochDay == today }
            if (marked) return Result.success()
            "Today's attendance isn't marked yet" to "Mark who was on site so wages stay accurate."
        } else {
            if (!p.notifyLowStock) return Result.success()
            val low = materials.observeStock(project).first().filter { it.isLow && it.material.archivedAt == null }
            val curing = site.observeCuring(project).first().filter { c ->
                today - c.castEpochDay + 1 <= c.requiredDays && today.toString() !in c.curedDays.split(',').map { it.trim() }
            }
            // Also the plan: maintenance due, warranties about to end, milestones that are due and budgets nearly or fully used.
            val due = house.maintenanceDue(today); val ending = house.warrantiesEnding(today, today + 30)
            val snapshot = plan.observe(project).first(); val milestones = snapshot.milestones.filter { it.doneEpochDay == null && (it.dueEpochDay ?: Long.MAX_VALUE) <= today + 1 }
            val budget = snapshot.budget.alerts(snapshot.categoryUse).size
            val planned = listOfNotNull(due.takeIf { it > 0 }?.let { "$it maintenance due" }, ending.takeIf { it > 0 }?.let { "$it warranty ending" }, milestones.size.takeIf { it > 0 }?.let { "$it milestone due" }, budget.takeIf { it > 0 }?.let { "$it budget warning" })
            if (low.isEmpty() && curing.isEmpty() && planned.isEmpty()) return Result.success()
            "Site check: ${listOfNotNull(curing.size.takeIf { it > 0 }?.let { "$it curing due" }, low.size.takeIf { it > 0 }?.let { "$it low stock" }).plus(planned).joinToString(", ")}" to
                (curing.map { it.element } + low.map { it.material.name } + milestones.map { it.title }).take(4).joinToString(", ")
        }
        if (p.notifyPrivately) notify("BuildLedger", "Something needs your attention. Open the app to see it.") else notify(text.first, text.second)
        return Result.success()
    }

    @android.annotation.SuppressLint("MissingPermission") // canPost has asked
    private fun notify(title: String, body: String) {
        val ctx = applicationContext
        if (!ReminderScheduler.canPost(ctx)) return
        ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(DailyAlerts.CHANNEL, "Daily site alerts", NotificationManager.IMPORTANCE_DEFAULT).apply { description = "Attendance, curing and low-stock checks" })
        val launch = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)
        NotificationManagerCompat.from(ctx).notify(title.hashCode(), NotificationCompat.Builder(ctx, DailyAlerts.CHANNEL)
            .setSmallIcon(android.R.drawable.ic_popup_reminder).setContentTitle(title).setContentText(body).setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(publicNotification(ctx, DailyAlerts.CHANNEL))
            .setContentIntent(PendingIntent.getActivity(ctx, 1, launch, PendingIntent.FLAG_IMMUTABLE)).build())
    }
}

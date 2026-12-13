package com.sebastian.grabadora.reminders

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import android.provider.CalendarContract
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.sebastian.grabadora.App
import com.sebastian.grabadora.schedule.ClassSlot
import com.sebastian.grabadora.schedule.Schedule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * Keeps exactly one alarm set: the reminder for the next class. When it rings,
 * [ReminderReceiver] shows the notification and calls [reschedule] for the following class.
 */
object ReminderScheduler {
    data class Next(val slot: ClassSlot, val remindAtMillis: Long)

    private val _next = MutableStateFlow<Next?>(null)
    val next: StateFlow<Next?> = _next

    /** Finds the next class and sets the alarm for it (or removes the alarm if there is none). */
    suspend fun reschedule(context: Context) = withContext(Dispatchers.IO) {
        val app = context.applicationContext as App
        val settings = app.settings
        val alarm = app.getSystemService(AlarmManager::class.java)
        val pending = alarmIntent(app)

        if (!settings.remindersEnabled.value) {
            alarm.cancel(pending); _next.value = null; return@withContext
        }

        val now = System.currentTimeMillis()
        val leadMillis = settings.reminderMinutes.value * 60_000L
        val manual = app.db.classDao().getAll()
        val slot = Schedule.allSlots(app, manual, settings.calendarIds.value)
            .filter { it.start.toInstant().toEpochMilli() - leadMillis > now }
            .filter { it.start.toInstant().toEpochMilli() != settings.lastRemindedStart }
            .minByOrNull { it.start }

        if (slot == null) {
            alarm.cancel(pending); _next.value = null; return@withContext
        }
        val startMillis = slot.start.toInstant().toEpochMilli()
        val at = startMillis - leadMillis
        val intent = alarmIntent(app, slot.name, startMillis)

        // Exact alarm that also rings in battery-saving "Doze" mode.
        if (exactAlarmsAllowed(app)) {
            alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent)
        } else {
            Log.w("Reminders", "Exact alarms not allowed; using an inexact one")
            alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent)
        }
        _next.value = Next(slot, at)
    }

    /**
     * Calendar events can change at any time, so check again every hour
     * (the alarm itself is exact; this only keeps it up to date).
     */
    fun startPeriodicRefresh(context: Context) {
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            "reminder-refresh",
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<ReminderRefreshWorker>(1, TimeUnit.HOURS).build(),
        )
        watchCalendar(context)
    }

    /**
     * Runs [ReminderCalendarWatcher] as soon as anything changes in the phone's calendar
     * (e.g. a new event synced from Google Calendar), even if the app is closed.
     */
    fun watchCalendar(context: Context, replace: Boolean = false) {
        val request = OneTimeWorkRequestBuilder<ReminderCalendarWatcher>()
            .setConstraints(
                Constraints.Builder()
                    .addContentUriTrigger(CalendarContract.CONTENT_URI, true)
                    .setTriggerContentUpdateDelay(10, TimeUnit.SECONDS)
                    .build()
            )
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            "reminder-calendar-watch",
            if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
            request,
        )
    }

    /** True if Android lets the app ring at the exact minute. */
    fun exactAlarmsAllowed(context: Context): Boolean =
        Build.VERSION.SDK_INT < 31 || context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    /** Test: shows a reminder in [seconds] seconds, using the same alarm path as a real class. */
    fun scheduleTest(context: Context, seconds: Int = 60) {
        val alarm = context.getSystemService(AlarmManager::class.java)
        val at = System.currentTimeMillis() + seconds * 1000L
        val intent = PendingIntent.getBroadcast(
            context, 1,
            Intent(context, ReminderReceiver::class.java)
                .setAction(ReminderReceiver.ACTION_REMIND)
                .putExtra(ReminderReceiver.EXTRA_CLASS_NAME, "Prueba")
                .putExtra(ReminderReceiver.EXTRA_START, at + 5 * 60_000L)
                .putExtra(ReminderReceiver.EXTRA_TEST, true),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        if (exactAlarmsAllowed(context)) alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent)
        else alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent)
    }

    private fun alarmIntent(context: Context, name: String? = null, startMillis: Long = 0): PendingIntent =
        PendingIntent.getBroadcast(
            context, 0,
            Intent(context, ReminderReceiver::class.java)
                .setAction(ReminderReceiver.ACTION_REMIND)
                .putExtra(ReminderReceiver.EXTRA_CLASS_NAME, name)
                .putExtra(ReminderReceiver.EXTRA_START, startMillis),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
}

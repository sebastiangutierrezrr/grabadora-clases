package com.sebastian.grabadora.reminders

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.sebastian.grabadora.App
import com.sebastian.grabadora.R
import com.sebastian.grabadora.schedule.Schedule
import com.sebastian.grabadora.ui.MainActivity
import kotlinx.coroutines.launch
import java.time.Instant

/**
 * Receives the reminder alarm (shows "[Clase] empieza pronto — ¿Grabar?") and
 * phone restarts / app updates / clock changes (sets the alarm again).
 */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as App
        val pending = goAsync()
        app.appScope.launch {
            try {
                if (intent.action == ACTION_REMIND && intent.getBooleanExtra(EXTRA_TEST, false)) {
                    showNotification(context, intent.getStringExtra(EXTRA_CLASS_NAME) ?: "Prueba",
                        intent.getLongExtra(EXTRA_START, 0))
                    return@launch // a test does not touch the real schedule
                } else if (intent.action == ACTION_REMIND) {
                    val name = intent.getStringExtra(EXTRA_CLASS_NAME)
                    val start = intent.getLongExtra(EXTRA_START, 0)
                    if (name != null && start != app.settings.lastRemindedStart &&
                        start > System.currentTimeMillis() - 30 * 60_000L // ignore very late alarms
                    ) {
                        app.settings.lastRemindedStart = start
                        showNotification(context, name, start)
                    }
                }
                ReminderScheduler.reschedule(context)
            } finally {
                pending.finish()
            }
        }
    }

    private fun showNotification(context: Context, className: String, startMillis: Long) {
        val start = Instant.ofEpochMilli(startMillis).atZone(Schedule.ZONE)
        // Tapping the notification (or "Grabar") opens the app and starts recording right away.
        val record = PendingIntent.getActivity(
            context, 10,
            Intent(context, MainActivity::class.java)
                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra(MainActivity.EXTRA_RECORD_CLASS, className),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(context, App.CHANNEL_REMINDERS)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle("$className empieza pronto — ¿Grabar?")
            .setContentText("A las ${Schedule.timeText(start)}. Toca para empezar a grabar.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(record)
            .addAction(0, "Grabar", record)
            .setAutoCancel(true)
            .setTimeoutAfter(2 * 60 * 60 * 1000L) // disappears after 2 hours
            .build()
        runCatching { context.getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, n) }
    }

    companion object {
        const val ACTION_REMIND = "com.sebastian.grabadora.REMIND"
        const val EXTRA_CLASS_NAME = "className"
        const val EXTRA_START = "start"
        const val EXTRA_TEST = "test"
        const val NOTIFICATION_ID = 4
    }
}

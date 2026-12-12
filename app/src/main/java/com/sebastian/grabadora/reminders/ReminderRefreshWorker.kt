package com.sebastian.grabadora.reminders

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

/** Re-reads the timetable/calendar and updates the next reminder. */
class ReminderRefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        ReminderScheduler.reschedule(applicationContext)
        return Result.success()
    }
}

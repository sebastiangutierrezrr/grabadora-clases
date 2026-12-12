package com.sebastian.grabadora.calendar

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import com.sebastian.grabadora.schedule.ClassSlot
import com.sebastian.grabadora.schedule.Schedule
import java.time.Instant

/**
 * Reads classes from the calendars synced on the phone (Google Calendar included).
 * No Google sign-in is needed: Android already keeps a synced copy.
 */
object CalendarSource {
    data class CalendarInfo(val id: Long, val name: String, val account: String)

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) ==
            PackageManager.PERMISSION_GRANTED

    fun listCalendars(context: Context): List<CalendarInfo> {
        if (!hasPermission(context)) return emptyList()
        val result = mutableListOf<CalendarInfo>()
        context.contentResolver.query(
            CalendarContract.Calendars.CONTENT_URI,
            arrayOf(
                CalendarContract.Calendars._ID,
                CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
                CalendarContract.Calendars.ACCOUNT_NAME,
            ),
            null, null, CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
        )?.use { c ->
            while (c.moveToNext()) {
                result += CalendarInfo(c.getLong(0), c.getString(1) ?: "(sin nombre)", c.getString(2) ?: "")
            }
        }
        return result
    }

    /** Timed (not all-day) events of the chosen calendars between two instants. */
    fun events(context: Context, calendarIds: Set<Long>, from: Instant, to: Instant): List<ClassSlot> {
        if (calendarIds.isEmpty() || !hasPermission(context)) return emptyList()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, from.toEpochMilli())
            ContentUris.appendId(it, to.toEpochMilli())
        }.build()
        val result = mutableListOf<ClassSlot>()
        context.contentResolver.query(
            uri,
            arrayOf(
                CalendarContract.Instances.TITLE,
                CalendarContract.Instances.BEGIN,
                CalendarContract.Instances.END,
                CalendarContract.Instances.CALENDAR_ID,
                CalendarContract.Instances.ALL_DAY,
            ),
            null, null, CalendarContract.Instances.BEGIN,
        )?.use { c ->
            while (c.moveToNext()) {
                if (c.getLong(3) !in calendarIds || c.getInt(4) == 1) continue
                val title = c.getString(0)?.trim().orEmpty()
                if (title.isEmpty()) continue
                result += ClassSlot(
                    name = title,
                    start = Instant.ofEpochMilli(c.getLong(1)).atZone(Schedule.ZONE),
                    end = Instant.ofEpochMilli(c.getLong(2)).atZone(Schedule.ZONE),
                )
            }
        }
        return result
    }
}

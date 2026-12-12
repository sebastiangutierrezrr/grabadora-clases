package com.sebastian.grabadora.settings

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Small user settings saved on the phone. */
class AppSettings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private val _calendarIds = MutableStateFlow(
        prefs.getStringSet(KEY_CALENDARS, emptySet())!!.mapNotNull { it.toLongOrNull() }.toSet()
    )
    /** Google Calendar calendars whose events count as classes. */
    val calendarIds: StateFlow<Set<Long>> = _calendarIds

    fun setCalendarIds(ids: Set<Long>) {
        prefs.edit().putStringSet(KEY_CALENDARS, ids.map { it.toString() }.toSet()).apply()
        _calendarIds.value = ids
    }

    private val _driveConnected = MutableStateFlow(prefs.getBoolean(KEY_DRIVE, false))
    /** True once the user has given the app permission to use Google Drive. */
    val driveConnected: StateFlow<Boolean> = _driveConnected

    private val _driveEmail = MutableStateFlow(prefs.getString(KEY_DRIVE_EMAIL, null))
    val driveEmail: StateFlow<String?> = _driveEmail

    fun setDrive(connected: Boolean, email: String?) {
        prefs.edit().putBoolean(KEY_DRIVE, connected).putString(KEY_DRIVE_EMAIL, email).apply()
        _driveConnected.value = connected
        _driveEmail.value = email
    }

    private val _wifiOnly = MutableStateFlow(prefs.getBoolean(KEY_WIFI_ONLY, true))
    /** Upload only on Wi-Fi (on by default). */
    val wifiOnly: StateFlow<Boolean> = _wifiOnly

    fun setWifiOnly(value: Boolean) {
        prefs.edit().putBoolean(KEY_WIFI_ONLY, value).apply()
        _wifiOnly.value = value
    }

    private val _remindersEnabled = MutableStateFlow(prefs.getBoolean(KEY_REMINDERS, true))
    /** Notify a few minutes before each class (on by default). */
    val remindersEnabled: StateFlow<Boolean> = _remindersEnabled

    private val _reminderMinutes = MutableStateFlow(prefs.getInt(KEY_REMINDER_MINUTES, 5))
    /** How many minutes before the class the reminder appears. */
    val reminderMinutes: StateFlow<Int> = _reminderMinutes

    fun setReminders(enabled: Boolean, minutes: Int) {
        prefs.edit().putBoolean(KEY_REMINDERS, enabled).putInt(KEY_REMINDER_MINUTES, minutes).apply()
        _remindersEnabled.value = enabled
        _reminderMinutes.value = minutes
    }

    /** Start time (millis) of the last class we already reminded about, to never remind twice. */
    var lastRemindedStart: Long
        get() = prefs.getLong(KEY_LAST_REMINDED, 0)
        set(value) = prefs.edit().putLong(KEY_LAST_REMINDED, value).apply()

    private companion object {
        const val KEY_REMINDERS = "reminders_enabled"
        const val KEY_REMINDER_MINUTES = "reminder_minutes"
        const val KEY_LAST_REMINDED = "last_reminded_start"
        const val KEY_CALENDARS = "calendar_ids"
        const val KEY_DRIVE = "drive_connected"
        const val KEY_DRIVE_EMAIL = "drive_email"
        const val KEY_WIFI_ONLY = "wifi_only"
    }
}

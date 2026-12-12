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

    private companion object {
        const val KEY_CALENDARS = "calendar_ids"
    }
}

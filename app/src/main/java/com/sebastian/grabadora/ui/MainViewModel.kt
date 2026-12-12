package com.sebastian.grabadora.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.sebastian.grabadora.App
import com.sebastian.grabadora.calendar.CalendarSource
import com.sebastian.grabadora.data.Recording
import com.sebastian.grabadora.data.SchoolClass
import com.sebastian.grabadora.drive.DriveClient
import com.sebastian.grabadora.pipeline.Pipeline
import com.sebastian.grabadora.schedule.ClassSlot
import com.sebastian.grabadora.schedule.Schedule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File

/** Gives the screens the timetable, the calendar classes and the recordings. */
class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as App
    private val db = app.db
    val settings = app.settings

    val classes: StateFlow<List<SchoolClass>> = db.classDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val recordings: StateFlow<List<Recording>> = db.recordingDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val ticker = flow { while (true) { emit(Unit); delay(30_000) } }
    private val refresh = MutableStateFlow(0)

    /** Concrete class sessions from 7 days ago to 8 days ahead: manual timetable + Google Calendar. */
    val slots: StateFlow<List<ClassSlot>> =
        combine(classes, settings.calendarIds, ticker, refresh) { manual, calendarIds, _, _ ->
            val now = Schedule.now()
            val from = now.minusDays(7)
            val to = now.plusDays(8)
            Schedule.manualSlots(manual, from, 15) +
                CalendarSource.events(app, calendarIds, from.toInstant(), to.toInstant())
        }
            .flowOn(Dispatchers.IO)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Re-read the calendar (e.g. right after the calendar permission is granted). */
    fun refreshCalendar() { refresh.value++ }

    fun setCalendars(ids: Set<Long>) { settings.setCalendarIds(ids); refreshCalendar() }

    fun saveClass(c: SchoolClass) = viewModelScope.launch { db.classDao().upsert(c) }

    fun deleteClass(c: SchoolClass) = viewModelScope.launch { db.classDao().delete(c) }

    /** Deletes the recording from the list and its file from the phone (not from Drive). */
    fun deleteRecording(r: Recording) = viewModelScope.launch(Dispatchers.IO) {
        r.filePath?.let { File(it).delete() }
        db.recordingDao().delete(r)
    }

    /** Called after Google gave permission: remember it and upload everything pending. */
    fun onDriveAuthorized(token: String?) = viewModelScope.launch(Dispatchers.IO) {
        val email = token?.let { DriveClient.userEmail(it) }
        settings.setDrive(true, email)
        Pipeline.enqueueAllPending(app, replace = true)
    }

    fun disconnectDrive() = settings.setDrive(false, null)

    fun setWifiOnly(value: Boolean) = viewModelScope.launch {
        settings.setWifiOnly(value)
        Pipeline.enqueueAllPending(app, replace = true) // apply the new network rule
    }

    fun retryUpload(r: Recording) = Pipeline.enqueue(app, r.id, replace = true)
}

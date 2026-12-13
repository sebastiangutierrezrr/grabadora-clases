package com.sebastian.grabadora.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.sebastian.grabadora.App
import com.sebastian.grabadora.data.Bookmark
import com.sebastian.grabadora.data.BookmarkCount
import com.sebastian.grabadora.data.ChunkProgress
import com.sebastian.grabadora.data.ClassSettings
import com.sebastian.grabadora.data.Recording
import com.sebastian.grabadora.data.TranscriptSegment
import com.sebastian.grabadora.settings.TranscriptionConfig
import com.sebastian.grabadora.transcription.TranscriptionClient
import com.sebastian.grabadora.data.SchoolClass
import com.sebastian.grabadora.drive.DriveClient
import com.sebastian.grabadora.pipeline.Pipeline
import com.sebastian.grabadora.reminders.ReminderScheduler
import com.sebastian.grabadora.schedule.ClassSlot
import com.sebastian.grabadora.schedule.Schedule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Gives the screens the timetable, the calendar classes and the recordings. */
class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as App
    private val db = app.db
    val settings = app.settings

    val classes: StateFlow<List<SchoolClass>> = db.classDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** ⭐/📝 counts per recording id. */
    val bookmarkCounts: StateFlow<Map<Long, BookmarkCount>> = db.bookmarkDao().observeCounts()
        .map { list -> list.associateBy { it.recordingId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    fun bookmarksFor(recordingId: Long): Flow<List<Bookmark>> = db.bookmarkDao().observeFor(recordingId)

    fun deleteBookmark(b: Bookmark) = viewModelScope.launch { db.bookmarkDao().delete(b) }

    val recordings: StateFlow<List<Recording>> = db.recordingDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val ticker = flow { while (true) { emit(Unit); delay(30_000) } }
    private val refresh = MutableStateFlow(0)

    /** Concrete class sessions from 7 days ago to 8 days ahead: manual timetable + Google Calendar. */
    val slots: StateFlow<List<ClassSlot>> =
        combine(classes, settings.calendarIds, ticker, refresh) { manual, calendarIds, _, _ ->
            Schedule.allSlots(app, manual, calendarIds)
        }
            .flowOn(Dispatchers.IO)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Re-read the calendar (e.g. right after the calendar permission is granted). */
    fun refreshCalendar() { refresh.value++ }

    fun setCalendars(ids: Set<Long>) {
        settings.setCalendarIds(ids); refreshCalendar(); rescheduleReminders()
    }

    fun saveClass(c: SchoolClass) = viewModelScope.launch {
        db.classDao().upsert(c); ReminderScheduler.reschedule(app)
    }

    fun deleteClass(c: SchoolClass) = viewModelScope.launch {
        db.classDao().delete(c); ReminderScheduler.reschedule(app)
    }

    fun setReminders(enabled: Boolean, minutes: Int) {
        settings.setReminders(enabled, minutes); rescheduleReminders()
    }

    /** Next reminder that is scheduled (shown in the Horario tab). */
    val nextReminder = ReminderScheduler.next

    fun rescheduleReminders() = viewModelScope.launch { ReminderScheduler.reschedule(app) }

    /** Deletes the recording from the list and its file from the phone (not from Drive). */
    fun deleteRecording(r: Recording) = viewModelScope.launch(Dispatchers.IO) {
        r.filePath?.let { File(it).delete() }
        db.bookmarkDao().deleteFor(r.id)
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

    // ---- v2: transcription ----

    val classSettings: StateFlow<Map<String, ClassSettings>> = db.classSettingsDao().observeAll()
        .map { list -> list.associateBy { it.className } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    fun saveClassSettings(cs: ClassSettings) = viewModelScope.launch { db.classSettingsDao().upsert(cs) }

    /** Every class name the app knows: timetable, calendar and past recordings. */
    val knownClassNames: StateFlow<List<String>> =
        combine(classes, slots, recordings) { manual, calendar, recs ->
            (manual.map { it.name } + calendar.map { it.name } + recs.map { it.className })
                .distinct().sortedBy { it.lowercase() }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun segmentsFor(recordingId: Long): Flow<List<TranscriptSegment>> = db.transcriptDao().observeSegments(recordingId)

    /** done/total transcription parts per recording id. */
    val chunkProgress: StateFlow<Map<Long, ChunkProgress>> = db.transcriptDao().observeProgress()
        .map { list -> list.associateBy { it.recordingId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    fun transcribeNow(r: Recording) = viewModelScope.launch {
        Pipeline.enqueueTranscription(app, r.id, replace = true)
    }

    fun setTranscriptionConfig(config: TranscriptionConfig) = settings.setTranscription(config)

    fun setApiKey(key: String?) = settings.setApiKey(key)

    /** Tries the URL + key; returns a message for the screen. */
    suspend fun testTranscriptionConnection(): String = withContext(Dispatchers.IO) {
        val key = settings.apiKey() ?: return@withContext "Primero guarda la API key."
        val c = settings.transcription.value
        try {
            TranscriptionClient(c.baseUrl, key, c.model, c.language).testConnection()
        } catch (e: Exception) {
            "No funcionó: ${e.message}"
        }
    }
}

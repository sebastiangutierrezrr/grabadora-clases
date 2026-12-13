package com.sebastian.grabadora.recording

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Live state of the recorder, shared between [RecordingService] and the screens. */
object RecorderState {
    data class Active(
        val recordingId: Long,
        val className: String,
        val startedAt: Long,
        val stars: Int = 0,
        val notes: Int = 0,
    )

    private val _active = MutableStateFlow<Active?>(null)
    val active: StateFlow<Active?> = _active

    /** File name of the last recording that was saved (shown on the home screen). */
    private val _lastSaved = MutableStateFlow<String?>(null)
    val lastSaved: StateFlow<String?> = _lastSaved

    internal fun setActive(value: Active?) { _active.value = value }
    internal fun setLastSaved(name: String?) { _lastSaved.value = name }
}

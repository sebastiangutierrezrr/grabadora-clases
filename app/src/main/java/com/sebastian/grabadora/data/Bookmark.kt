package com.sebastian.grabadora.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * A moment marked during a recording: a ⭐ "Importante" (note = null) or a 📝 note with text.
 * @param offsetMs milliseconds since the recording started.
 */
@Entity(tableName = "bookmarks", indices = [Index("recordingId")])
data class Bookmark(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val recordingId: Long,
    val offsetMs: Long,
    val note: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
) {
    val isNote: Boolean get() = !note.isNullOrBlank()
}

/** How many ⭐ and 📝 a recording has (for the recordings list). */
data class BookmarkCount(val recordingId: Long, val stars: Int, val notes: Int)

package com.sebastian.grabadora.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One piece of a recording that is sent to the transcription service on its own
 * (long classes are split into ~20-minute parts). [done] is saved per part, so
 * finished parts are never transcribed twice.
 */
@Entity(tableName = "transcript_chunks", indices = [Index("recordingId")])
data class TranscriptChunk(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val recordingId: Long,
    val idx: Int,
    val startMs: Long,
    val endMs: Long,
    val done: Boolean = false,
)

/** One transcribed sentence/segment. Times are from the start of the FULL recording. */
@Entity(tableName = "transcript_segments", indices = [Index("recordingId")])
data class TranscriptSegment(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val recordingId: Long,
    val chunkIdx: Int,
    val startMs: Long,
    val endMs: Long,
    val text: String,
)

/** Settings per class name (the name of the calendar event / manual class). */
@Entity(tableName = "class_settings")
data class ClassSettings(
    @PrimaryKey val className: String,
    /** Authors and concepts, separated by commas, to help the transcription spell them. */
    @ColumnInfo(defaultValue = "") val keyTerms: String = "",
    @ColumnInfo(defaultValue = "1") val autoTranscribe: Boolean = true,
)

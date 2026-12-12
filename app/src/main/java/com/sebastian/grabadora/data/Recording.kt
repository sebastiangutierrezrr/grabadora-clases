package com.sebastian.grabadora.data

import androidx.room.Entity
import androidx.room.PrimaryKey

enum class RecordingStatus {
    RECORDING,   // being recorded right now
    SAVED,       // saved on the phone, not uploaded yet
    UPLOADING,
    UPLOADED,
    FAILED,      // upload failed
    INTERRUPTED, // the app was killed while recording; the file may be unusable
}

/** One audio file recorded by the app. */
@Entity(tableName = "recordings")
data class Recording(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val className: String,
    val fileName: String,
    /** Absolute path of the local file (null once it has been deleted after upload). */
    val filePath: String?,
    val startedAt: Long,
    val durationMs: Long = 0,
    val status: RecordingStatus,
    val driveFileId: String? = null,
    val errorMessage: String? = null,
    /** Google Drive resumable-upload session, so an interrupted upload continues where it stopped. */
    val uploadSessionUrl: String? = null,
)

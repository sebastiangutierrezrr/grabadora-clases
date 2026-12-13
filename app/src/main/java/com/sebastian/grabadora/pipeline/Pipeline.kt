package com.sebastian.grabadora.pipeline

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.sebastian.grabadora.App
import com.sebastian.grabadora.data.RecordingStatus
import com.sebastian.grabadora.data.TranscriptStatus
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * What happens to a recording after it is saved. Today: upload to Drive.
 * To add a step later (e.g. transcription in v2), add `.then(nextStepRequest)` in [enqueue].
 */
object Pipeline {
    const val KEY_RECORDING_ID = "recordingId"

    private fun workName(recordingId: Long) = "process-$recordingId"

    /** Queues the processing of one recording. [replace] restarts it (e.g. the Retry button). */
    fun enqueue(context: Context, recordingId: Long, replace: Boolean = false) {
        val app = context.applicationContext as App
        if (!app.settings.driveConnected.value) return // nothing to do until Drive is connected

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (app.settings.wifiOnly.value) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .build()
        val upload = OneTimeWorkRequestBuilder<UploadWorker>()
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
            .setInputData(workDataOf(KEY_RECORDING_ID to recordingId))
            .addTag(TAG)
            .build()

        WorkManager.getInstance(context)
            .beginUniqueWork(
                workName(recordingId),
                if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
                upload,
            )
            // v2: .then(OneTimeWorkRequestBuilder<TranscribeWorker>()...build())
            .enqueue()
    }

    // ---- Transcription ----

    private fun transcribeName(recordingId: Long) = "transcribe-$recordingId"

    /**
     * Queues the transcription of one recording.
     * [replace]: restart now (Retry / "Transcribir ahora"). [delayMs]: continue later
     * (after a rate limit); it is appended after the current run so it never cancels it.
     */
    suspend fun enqueueTranscription(context: Context, recordingId: Long, replace: Boolean = false, delayMs: Long = 0) {
        val app = context.applicationContext as App
        val dao = app.db.recordingDao()
        if (delayMs == 0L) {
            dao.get(recordingId)?.let {
                if (it.transcriptStatus != TranscriptStatus.DONE) {
                    dao.update(it.copy(transcriptStatus = TranscriptStatus.QUEUED, transcriptError = null, transcriptWaitUntil = null))
                }
            }
        }
        val request = OneTimeWorkRequestBuilder<TranscribeWorker>()
            .setConstraints(networkConstraints(app))
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .setInputData(workDataOf(KEY_RECORDING_ID to recordingId))
            .addTag(TAG)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            transcribeName(recordingId),
            when {
                delayMs > 0 -> ExistingWorkPolicy.APPEND_OR_REPLACE
                replace -> ExistingWorkPolicy.REPLACE
                else -> ExistingWorkPolicy.KEEP
            },
            request,
        )
    }

    /** After the app restarts: make sure unfinished transcriptions are queued again. */
    suspend fun resumeTranscriptions(context: Context) {
        val app = context.applicationContext as App
        app.db.recordingDao().all()
            .filter { it.transcriptStatus in listOf(TranscriptStatus.QUEUED, TranscriptStatus.TRANSCRIBING, TranscriptStatus.WAITING) }
            .forEach { rec ->
                val delay = ((rec.transcriptWaitUntil ?: 0) - System.currentTimeMillis()).coerceAtLeast(0)
                if (delay > 0) enqueueTranscription(context, rec.id, delayMs = delay)
                else enqueueTranscription(context, rec.id)
            }
    }

    /**
     * Deletes the audio from the phone only when Drive has it AND it is transcribed.
     * Until then the local file is the safe copy and the source for transcription.
     */
    suspend fun deleteLocalIfFinished(context: Context, recordingId: Long) {
        val dao = (context.applicationContext as App).db.recordingDao()
        val rec = dao.get(recordingId) ?: return
        if (rec.status == RecordingStatus.UPLOADED && rec.transcriptStatus == TranscriptStatus.DONE && rec.filePath != null) {
            File(rec.filePath).delete()
            dao.update(rec.copy(filePath = null))
        }
    }

    private fun networkConstraints(app: App) = Constraints.Builder()
        .setRequiredNetworkType(if (app.settings.wifiOnly.value) NetworkType.UNMETERED else NetworkType.CONNECTED)
        .build()

    /** Queues every recording that still has to be uploaded. */
    suspend fun enqueueAllPending(context: Context, replace: Boolean = false) {
        val app = context.applicationContext as App
        app.db.recordingDao()
            .withStatus(RecordingStatus.SAVED, RecordingStatus.FAILED)
            .forEach { enqueue(context, it.id, replace) }
    }

    private const val TAG = "pipeline"
}

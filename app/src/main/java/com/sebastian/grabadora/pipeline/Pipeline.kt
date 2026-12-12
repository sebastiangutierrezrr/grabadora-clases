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

    /** Queues every recording that still has to be uploaded. */
    suspend fun enqueueAllPending(context: Context, replace: Boolean = false) {
        val app = context.applicationContext as App
        app.db.recordingDao()
            .withStatus(RecordingStatus.SAVED, RecordingStatus.FAILED)
            .forEach { enqueue(context, it.id, replace) }
    }

    private const val TAG = "pipeline"
}

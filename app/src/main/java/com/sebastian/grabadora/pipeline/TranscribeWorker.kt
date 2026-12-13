package com.sebastian.grabadora.pipeline

import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.sebastian.grabadora.App
import com.sebastian.grabadora.R
import com.sebastian.grabadora.data.Recording
import com.sebastian.grabadora.data.TranscriptChunk
import com.sebastian.grabadora.data.TranscriptSegment
import com.sebastian.grabadora.data.TranscriptStatus
import com.sebastian.grabadora.transcription.AudioChunker
import com.sebastian.grabadora.transcription.InvalidApiKeyException
import com.sebastian.grabadora.transcription.PermanentTranscriptionException
import com.sebastian.grabadora.transcription.RateLimitedException
import com.sebastian.grabadora.transcription.TranscriptionClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Transcribes one recording part by part. Each finished part is saved immediately, so a
 * restart, a network drop or a rate limit never makes it transcribe a part twice.
 */
class TranscribeWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private val app = context.applicationContext as App
    private val recordings = app.db.recordingDao()
    private val transcripts = app.db.transcriptDao()
    private val recordingId = inputData.getLong(Pipeline.KEY_RECORDING_ID, -1)

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val rec = recordings.get(recordingId) ?: return@withContext Result.success()
        if (rec.transcriptStatus == TranscriptStatus.DONE) return@withContext Result.success()

        val apiKey = app.settings.apiKey()
            ?: return@withContext fail("Falta la API key de transcripción (pestaña Ajustes).")
        val file = rec.filePath?.let { File(it) }?.takeIf { it.exists() && it.length() > 0 }
            ?: return@withContext fail("El audio ya no está en el teléfono.")

        runCatching { setForeground(foregroundInfo(rec, 0, 0)) }
            .onFailure { Log.w(TAG, "Could not run in foreground", it) }
        update { it.copy(transcriptStatus = TranscriptStatus.TRANSCRIBING, transcriptError = null, transcriptWaitUntil = null) }

        val config = app.settings.transcription.value
        val client = TranscriptionClient(config.baseUrl, apiKey, config.model, config.language)
        val keyTerms = app.db.classSettingsDao().get(rec.className)?.keyTerms.orEmpty()

        try {
            val chunks = planChunks(rec, file)
            for (chunk in chunks.filter { !it.done }) {
                val previous = transcripts.segments(recordingId)
                    .filter { it.chunkIdx == chunk.idx - 1 }.joinToString(" ") { it.text }
                val prompt = TranscriptionClient.buildPrompt(rec.className, keyTerms, previous)
                val audio = AudioChunker.extract(file, chunk, chunks.size, applicationContext.cacheDir)
                try {
                    val segments = client.transcribe(audio.file, prompt)
                        .map { s ->
                            TranscriptSegment(
                                recordingId = recordingId,
                                chunkIdx = chunk.idx,
                                // Times inside the part + where the part starts = time in the full recording.
                                startMs = audio.offsetMs + (s.start * 1000).toLong(),
                                endMs = audio.offsetMs + (s.end * 1000).toLong(),
                                text = s.text,
                            )
                        }
                        // Drop the overlap that the neighbouring part already covers.
                        .filter { AudioChunker.keep(it.startMs, chunk, chunks.size) }
                    transcripts.saveChunkResult(chunk, segments)
                } finally {
                    if (audio.file != file) audio.file.delete()
                }
                val done = transcripts.chunks(recordingId).count { it.done }
                notifyProgress(rec, done, chunks.size)
            }
            update { it.copy(transcriptStatus = TranscriptStatus.DONE, transcriptError = null, transcriptWaitUntil = null) }
            Pipeline.deleteLocalIfFinished(app, recordingId)
            Result.success()
        } catch (e: RateLimitedException) {
            // The service says "wait": remember until when, and continue later by itself.
            val waitMs = e.retryAfterSeconds * 1000 + 2_000
            update {
                it.copy(
                    transcriptStatus = TranscriptStatus.WAITING,
                    transcriptWaitUntil = System.currentTimeMillis() + waitMs,
                    transcriptError = null,
                )
            }
            Pipeline.enqueueTranscription(app, recordingId, delayMs = waitMs)
            Result.success()
        } catch (e: InvalidApiKeyException) {
            fail(e.message ?: "API key no válida")
        } catch (e: PermanentTranscriptionException) {
            fail(e.message ?: "Error de transcripción")
        } catch (e: Exception) {
            Log.w(TAG, "Transcription failed", e)
            if (runAttemptCount < MAX_ATTEMPTS) {
                update {
                    it.copy(
                        transcriptStatus = TranscriptStatus.QUEUED,
                        transcriptError = "Error temporal; se reintentará solo. (${e.message})",
                    )
                }
                Result.retry()
            } else {
                fail("No se pudo transcribir: ${e.message}")
            }
        }
    }

    /** Creates the list of parts the first time (saved, so it never changes afterwards). */
    private suspend fun planChunks(rec: Recording, file: File): List<TranscriptChunk> {
        transcripts.chunks(recordingId).takeIf { it.isNotEmpty() }?.let { return it }
        val durationMs = AudioChunker.durationMs(file).takeIf { it > 0 } ?: rec.durationMs
        transcripts.insertChunks(AudioChunker.plan(recordingId, durationMs, file.length()))
        return transcripts.chunks(recordingId)
    }

    private suspend fun fail(message: String): Result {
        update { it.copy(transcriptStatus = TranscriptStatus.FAILED, transcriptError = message, transcriptWaitUntil = null) }
        return Result.failure()
    }

    private suspend fun update(change: (Recording) -> Recording) {
        recordings.get(recordingId)?.let { recordings.update(change(it)) }
    }

    private fun foregroundInfo(rec: Recording, done: Int, total: Int): ForegroundInfo =
        if (Build.VERSION.SDK_INT >= 29) {
            ForegroundInfo(NOTIFICATION_ID, notification(rec, done, total), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification(rec, done, total))
        }

    private fun notification(rec: Recording, done: Int, total: Int) =
        NotificationCompat.Builder(applicationContext, App.CHANNEL_UPLOAD)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle("Transcribiendo: ${rec.className}")
            .setContentText(if (total > 0) "Parte $done de $total" else "Preparando…")
            .setProgress(total.coerceAtLeast(1), done, total == 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()

    private fun notifyProgress(rec: Recording, done: Int, total: Int) {
        runCatching {
            app.getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(rec, done, total))
        }
    }

    companion object {
        private const val TAG = "TranscribeWorker"
        private const val NOTIFICATION_ID = 5
        private const val MAX_ATTEMPTS = 15
    }
}

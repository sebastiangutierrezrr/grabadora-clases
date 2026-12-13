package com.sebastian.grabadora.transcription

import android.media.MediaMetadataRetriever
import com.sebastian.grabadora.data.TranscriptChunk
import java.io.File

/**
 * Decides how a recording is split for transcription and produces each part's audio file.
 * Phase 2: one part only (short recordings). Long recordings are split in Phase 3.
 */
object AudioChunker {
    /** Groq's free tier accepts files up to 25 MB; stay safely below. */
    const val MAX_BYTES = 24L * 1024 * 1024

    fun durationMs(file: File): Long {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(file.absolutePath)
            r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong() ?: 0
        } catch (e: Exception) {
            0
        } finally {
            r.release()
        }
    }

    fun plan(recordingId: Long, durationMs: Long, sizeBytes: Long): List<TranscriptChunk> {
        if (sizeBytes > MAX_BYTES) {
            throw com.sebastian.grabadora.transcription.PermanentTranscriptionException(
                "Esta grabación es demasiado larga para esta versión (llega en la Fase 3)."
            )
        }
        return listOf(TranscriptChunk(recordingId = recordingId, idx = 0, startMs = 0, endMs = durationMs))
    }

    /** The audio file for [chunk]. With a single part, it is the original file. */
    fun extract(source: File, chunk: TranscriptChunk, totalChunks: Int, tempDir: File): File {
        if (totalChunks == 1) return source
        throw UnsupportedOperationException("Partes múltiples: Fase 3")
    }
}

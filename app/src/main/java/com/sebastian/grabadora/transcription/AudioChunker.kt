package com.sebastian.grabadora.transcription

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import com.sebastian.grabadora.data.TranscriptChunk
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.ceil
import kotlin.math.min

/**
 * Splits a long recording into ~20-minute parts for transcription (the service accepts
 * at most 25 MB per file), and decides which transcribed segments of each part to keep
 * so the merged text has no repeats and no gaps.
 *
 * Each part's audio starts [OVERLAP_MS] before its nominal start, so no word is cut at a
 * boundary. Segments are then kept only if they START inside the part's "keep window":
 * [nominal start − overlap/2, nominal end − overlap/2). Neighbouring windows touch exactly.
 */
object AudioChunker {
    /** Groq's free tier accepts files up to 25 MB; stay safely below. */
    const val MAX_BYTES = 24L * 1024 * 1024
    const val TARGET_MS = 20 * 60_000L
    const val OVERLAP_MS = 10_000L
    /** Up to this length, a recording is sent whole (one part, no cutting). */
    private const val SINGLE_MAX_MS = 30 * 60_000L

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

    /** The parts of a recording (nominal ranges, without the overlap). */
    fun plan(recordingId: Long, durationMs: Long, sizeBytes: Long): List<TranscriptChunk> {
        if (sizeBytes <= MAX_BYTES && durationMs <= SINGLE_MAX_MS) {
            return listOf(TranscriptChunk(recordingId = recordingId, idx = 0, startMs = 0, endMs = durationMs))
        }
        // Part length: 20 minutes, or shorter if the audio is bigger than expected per minute.
        val bytesPerMs = sizeBytes.toDouble() / durationMs.coerceAtLeast(1)
        val maxBySize = (MAX_BYTES * 0.8 / bytesPerMs).toLong() - OVERLAP_MS
        val length = min(TARGET_MS, maxBySize).coerceAtLeast(60_000L)
        val count = ceil(durationMs.toDouble() / length).toInt().coerceAtLeast(1)
        return (0 until count).map { k ->
            TranscriptChunk(
                recordingId = recordingId,
                idx = k,
                startMs = k * length,
                endMs = if (k == count - 1) durationMs else (k + 1) * length,
            )
        }
    }

    /** Should a segment that starts at [absStartMs] (full-recording time) be kept from [chunk]? */
    fun keep(absStartMs: Long, chunk: TranscriptChunk, totalChunks: Int): Boolean {
        val from = if (chunk.idx == 0) Long.MIN_VALUE else chunk.startMs - OVERLAP_MS / 2
        val until = if (chunk.idx == totalChunks - 1) Long.MAX_VALUE else chunk.endMs - OVERLAP_MS / 2
        return absStartMs in from until until
    }

    /** Audio of one part, and where it really starts in the full recording. */
    data class ChunkAudio(val file: File, val offsetMs: Long)

    /**
     * Writes the audio of [chunk] (plus the overlap before it) to a new .m4a in [tempDir],
     * copying the AAC frames as they are (fast, no quality loss).
     */
    fun extract(source: File, chunk: TranscriptChunk, totalChunks: Int, tempDir: File): ChunkAudio {
        if (totalChunks == 1) return ChunkAudio(source, 0)
        val fromUs = (chunk.startMs - OVERLAP_MS).coerceAtLeast(0) * 1000
        val untilUs = chunk.endMs * 1000
        val out = File(tempDir, "part_${chunk.recordingId}_${chunk.idx}.m4a")
        out.delete()

        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        try {
            extractor.setDataSource(source.absolutePath)
            val track = (0 until extractor.trackCount).first {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            }
            val format = extractor.getTrackFormat(track)
            extractor.selectTrack(track)
            extractor.seekTo(fromUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            val m = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = m
            val outTrack = m.addTrack(format)
            m.start()

            val bufferSize = if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE))
                format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE).coerceAtLeast(64 * 1024) else 256 * 1024
            val buffer = ByteBuffer.allocate(bufferSize)
            val info = MediaCodec.BufferInfo()
            var firstUs = -1L
            while (true) {
                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) break
                val timeUs = extractor.sampleTime
                if (timeUs >= untilUs) break
                if (timeUs >= fromUs || firstUs >= 0) {
                    if (firstUs < 0) firstUs = timeUs
                    info.set(0, size, timeUs - firstUs,
                        if (extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                    m.writeSampleData(outTrack, buffer, info)
                }
                extractor.advance()
            }
            m.stop()
            if (firstUs < 0) throw PermanentTranscriptionException("La parte ${chunk.idx + 1} no tiene audio.")
            if (out.length() > MAX_BYTES) throw PermanentTranscriptionException("La parte ${chunk.idx + 1} pesa más de 24 MB.")
            return ChunkAudio(out, firstUs / 1000)
        } catch (e: Exception) {
            out.delete()
            throw e
        } finally {
            runCatching { muxer?.release() }
            extractor.release()
        }
    }
}

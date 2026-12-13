package com.sebastian.grabadora

import com.sebastian.grabadora.transcription.AudioChunker
import com.sebastian.grabadora.transcription.AudioChunker.OVERLAP_MS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChunkingTest {
    private val min = 60_000L
    private fun sizeFor(ms: Long) = ms / 1000 * 8_000 // 64 kbps ≈ 8 KB per second

    @Test fun shortRecordingIsOnePart() {
        val p = AudioChunker.plan(1, 25 * min, sizeFor(25 * min))
        assertEquals(1, p.size)
    }

    @Test fun threeHourClassIsTenParts() {
        val d = 180 * min + 17_000
        val p = AudioChunker.plan(1, d, sizeFor(d))
        assertEquals(10, p.size) // 9 full parts of 20 min + 17 s left over
        assertEquals(0, p.first().startMs)
        assertEquals(d, p.last().endMs)
        p.zipWithNext().forEach { (a, b) -> assertEquals(a.endMs, b.startMs) } // contiguous
        assertTrue(p.dropLast(1).all { it.endMs - it.startMs == 20 * min })
    }

    @Test fun biggerFilesGetShorterParts() {
        val d = 120 * min
        val p = AudioChunker.plan(1, d, d / 1000 * 32_000) // 256 kbps: 4x bigger
        val partBytes = (p[0].endMs - p[0].startMs + OVERLAP_MS) / 1000 * 32_000
        assertTrue("part of $partBytes bytes", partBytes <= AudioChunker.MAX_BYTES)
    }

    /**
     * Simulates transcribing every part with Whisper-like segments (every 7 s across the part's
     * audio, including the overlap) and checks the merged result has each moment exactly once.
     */
    @Test fun mergeHasNoDuplicatesAndNoGaps() {
        val d = 65 * min
        val parts = AudioChunker.plan(1, d, AudioChunker.MAX_BYTES + 1) // force splitting
        val kept = mutableListOf<Long>()
        for (part in parts) {
            val audioStart = (part.startMs - OVERLAP_MS).coerceAtLeast(0)
            // segments start at every multiple of 7 s that falls in this part's audio
            var t = ((audioStart + 6_999) / 7_000) * 7_000
            while (t < part.endMs) {
                if (AudioChunker.keep(t, part, parts.size)) kept += t
                t += 7_000
            }
        }
        val expected = (0 until d step 7_000).toList()
        assertEquals(expected, kept)
    }
}

package com.sebastian.grabadora

import com.sebastian.grabadora.transcription.InvalidApiKeyException
import com.sebastian.grabadora.transcription.RateLimitedException
import com.sebastian.grabadora.transcription.TranscriptionClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

class TranscriptionClientTest {
    private val server = MockWebServer().apply { start() }
    @After fun stop() = server.shutdown()

    private fun client() = TranscriptionClient(server.url("/openai/v1/").toString(), "KEY", "whisper-large-v3", "es")
    private fun audio() = File.createTempFile("audio", ".m4a").apply { writeBytes(ByteArray(2048) { it.toByte() }); deleteOnExit() }

    @Test fun sendsMultipartAndParsesSegments() {
        server.enqueue(MockResponse().setBody(
            """{"text":"hola","segments":[{"start":0.0,"end":4.5,"text":" Hola, hoy vemos a Vygotsky."},
               {"start":4.5,"end":9.0,"text":" "}, {"start":9.0,"end":12.25,"text":" Y luego Luria."}]}"""
        ))
        val segs = client().transcribe(audio(), "Clase: Desarrollo. Términos: Vygotsky.")
        assertEquals(2, segs.size) // the empty one is dropped
        assertEquals(9.0, segs[1].start, 0.001)
        assertEquals("Y luego Luria.", segs[1].text)

        val req = server.takeRequest()
        assertEquals("/openai/v1/audio/transcriptions", req.path)
        assertEquals("Bearer KEY", req.getHeader("Authorization"))
        val body = req.body.readUtf8()
        for (field in listOf("model", "response_format", "language", "prompt", "temperature")) {
            assertTrue("missing $field", body.contains("name=\"$field\""))
        }
        assertTrue(body.contains("verbose_json"))
        assertTrue(body.contains("whisper-large-v3"))
        assertTrue(body.contains("filename=\"audio.m4a\""))
        assertEquals(req.bodySize, req.getHeader("Content-Length")!!.toLong())
    }

    @Test fun rateLimitReadsRetryAfter() {
        server.enqueue(MockResponse().setResponseCode(429).addHeader("retry-after", "125")
            .setBody("""{"error":{"message":"Rate limit reached for model whisper-large-v3"}}"""))
        try { client().transcribe(audio(), null); fail() } catch (e: RateLimitedException) {
            assertEquals(125, e.retryAfterSeconds)
        }
    }

    @Test fun rateLimitWithoutHeaderUsesMessage() {
        assertEquals(12 * 60 + 31, TranscriptionClient.retryAfterSeconds(null, "Please try again in 12m30.5s. Visit ..."))
        assertEquals(3600 + 120, TranscriptionClient.retryAfterSeconds(null, "try again in 1h2m0s"))
        assertEquals(60, TranscriptionClient.retryAfterSeconds(null, "nothing useful"))
        assertEquals(3, TranscriptionClient.retryAfterSeconds("2.1", ""))
    }

    @Test fun badKey() {
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":{"message":"Invalid API Key"}}"""))
        try { client().transcribe(audio(), null); fail() } catch (e: InvalidApiKeyException) {
            assertTrue(e.message!!.contains("401"))
        }
    }

    @Test fun promptIsShortAndHasTerms() {
        val p = TranscriptionClient.buildPrompt("Desarrollo", "Vygotsky, Luria;Bronfenbrenner", "x".repeat(1000) + " fin de la parte anterior")
        assertTrue(p.startsWith("Clase universitaria de psicología: Desarrollo. Términos: Vygotsky, Luria, Bronfenbrenner."))
        assertTrue(p.endsWith("fin de la parte anterior"))
        assertTrue(p.length <= TranscriptionClient.MAX_INTRO_CHARS + 151)
    }
}

package com.sebastian.grabadora.transcription

import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/** The service asked us to wait (HTTP 429). */
class RateLimitedException(val retryAfterSeconds: Long, message: String) : IOException(message)

/** The API key was rejected (HTTP 401/403). Retrying will not help until the key is fixed. */
class InvalidApiKeyException(message: String) : IOException(message)

/** A request that will fail again if repeated as is (e.g. file too large, bad model name). */
class PermanentTranscriptionException(message: String) : IOException(message)

/**
 * Speech-to-text with any OpenAI-compatible API (Groq by default):
 * POST {baseUrl}/audio/transcriptions with response_format=verbose_json.
 */
class TranscriptionClient(
    baseUrl: String,
    private val apiKey: String,
    private val model: String,
    private val language: String,
) {
    private val baseUrl = baseUrl.trimEnd('/')

    /** One timed piece of text; seconds from the start of the file that was sent. */
    data class Segment(val start: Double, val end: Double, val text: String)

    fun transcribe(file: File, prompt: String?): List<Segment> {
        val boundary = "----grabadora" + UUID.randomUUID().toString().replace("-", "")
        val fields = buildList {
            add("model" to model)
            add("response_format" to "verbose_json")
            add("temperature" to "0")
            if (language.isNotBlank()) add("language" to language)
            if (!prompt.isNullOrBlank()) add("prompt" to prompt)
        }
        val head = buildString {
            for ((name, value) in fields) {
                append("--$boundary\r\n")
                append("Content-Disposition: form-data; name=\"$name\"\r\n\r\n")
                append(value).append("\r\n")
            }
            append("--$boundary\r\n")
            append("Content-Disposition: form-data; name=\"file\"; filename=\"audio.m4a\"\r\n")
            append("Content-Type: audio/mp4\r\n\r\n")
        }.toByteArray(Charsets.UTF_8)
        val tail = "\r\n--$boundary--\r\n".toByteArray(Charsets.UTF_8)

        val conn = open("POST", "$baseUrl/audio/transcriptions")
        conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
        conn.doOutput = true
        conn.setFixedLengthStreamingMode(head.size + file.length() + tail.size)
        conn.outputStream.use { out ->
            out.write(head)
            file.inputStream().use { it.copyTo(out) }
            out.write(tail)
        }
        val body = readOrThrow(conn)
        return parseSegments(body)
    }

    /** Checks that the URL and key work (GET {baseUrl}/models). Returns a short message. */
    fun testConnection(): String {
        val body = readOrThrow(open("GET", "$baseUrl/models"))
        val ids = runCatching {
            val data = JSONObject(body).getJSONArray("data")
            (0 until data.length()).map { data.getJSONObject(it).getString("id") }
        }.getOrDefault(emptyList())
        return if (ids.isEmpty() || model in ids) "Conexión correcta ✓ (modelo \"$model\" disponible)"
        else "La clave funciona, pero el servicio no tiene el modelo \"$model\"."
    }

    private fun open(method: String, url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 30_000
            readTimeout = 5 * 60_000 // a 20-minute part can take a while to process
            instanceFollowRedirects = false
            setRequestProperty("Authorization", "Bearer $apiKey")
            setRequestProperty("Accept", "application/json")
        }

    private fun readOrThrow(conn: HttpURLConnection): String {
        val code = try {
            conn.responseCode
        } catch (e: java.net.HttpRetryException) {
            e.responseCode() // some Java versions throw this for 401 while uploading
        }
        if (code in 200..299) return conn.inputStream.bufferedReader().readText()
        val error = runCatching { conn.errorStream?.bufferedReader()?.readText() }.getOrNull().orEmpty()
        val message = runCatching { JSONObject(error).getJSONObject("error").getString("message") }
            .getOrDefault(error.take(300))
        throw when (code) {
            429 -> RateLimitedException(retryAfterSeconds(conn.getHeaderField("retry-after"), message), message)
            401, 403 -> InvalidApiKeyException("La API key no es válida ($code): $message")
            400, 404, 413, 415, 422 -> PermanentTranscriptionException("Error $code: $message")
            else -> IOException("Error $code: $message")
        }
    }

    companion object {
        /** Seconds to wait: from the retry-after header, or from "try again in 12m30.5s" in the message. */
        fun retryAfterSeconds(header: String?, message: String): Long {
            header?.trim()?.toDoubleOrNull()?.let { return kotlin.math.ceil(it).toLong().coerceAtLeast(1) }
            Regex("""try again in\s+(?:(\d+)h)?(?:(\d+)m)?(?:([\d.]+)s)?""").find(message)?.let { m ->
                val (h, min, sec) = m.destructured
                val total = (h.toLongOrNull() ?: 0) * 3600 + (min.toLongOrNull() ?: 0) * 60 +
                    kotlin.math.ceil(sec.toDoubleOrNull() ?: 0.0).toLong()
                if (total > 0) return total
            }
            return 60
        }

        fun parseSegments(body: String): List<Segment> {
            val json = JSONObject(body)
            val segments = json.optJSONArray("segments")
            if (segments == null || segments.length() == 0) {
                val text = json.optString("text").trim()
                return if (text.isEmpty()) emptyList()
                else listOf(Segment(0.0, json.optDouble("duration", 0.0).takeIf { !it.isNaN() } ?: 0.0, text))
            }
            return (0 until segments.length()).map { i ->
                val s = segments.getJSONObject(i)
                Segment(s.optDouble("start", 0.0), s.optDouble("end", 0.0), s.optString("text").trim())
            }.filter { it.text.isNotEmpty() }
        }

        /**
         * Text for the API's `prompt`: class name + key terms + the end of the previous part
         * (helps continuity). The API reads at most 224 tokens, so this stays short.
         */
        fun buildPrompt(className: String, keyTerms: String, previousText: String?): String {
            val terms = keyTerms.split(',', ';', '\n').map { it.trim() }.filter { it.isNotEmpty() }
            val intro = buildString {
                append("Clase universitaria de psicología: $className.")
                if (terms.isNotEmpty()) append(" Términos: ").append(terms.joinToString(", ")).append(".")
            }.take(MAX_INTRO_CHARS)
            val tail = previousText?.trim()?.takeLast(MAX_TAIL_CHARS)?.substringAfter(' ')
            return if (tail.isNullOrBlank()) intro else "$intro $tail"
        }

        const val MAX_INTRO_CHARS = 350
        private const val MAX_TAIL_CHARS = 150
    }
}

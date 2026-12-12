package com.sebastian.grabadora

import com.sebastian.grabadora.drive.DriveClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.random.Random

/** Checks the resumable upload against a tiny fake of Drive's upload endpoint. */
class DriveUploadTest {
    private val server = MockWebServer()
    private val received = ByteArrayOutputStream()
    private var failOnceAt = -1L   // simulate a failed chunk at this offset
    private var sessionGone = false

    @Before fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (sessionGone) return MockResponse().setResponseCode(404)
                val range = request.getHeader("Content-Range")!! // "bytes a-b/total" or "bytes */total"
                val total = range.substringAfter("/").toLong()
                val body = request.body.readByteArray()
                if (!range.startsWith("bytes */")) {
                    val start = range.removePrefix("bytes ").substringBefore("-").toLong()
                    if (start == failOnceAt) { failOnceAt = -1; return MockResponse().setResponseCode(503) }
                    assertEquals(received.size().toLong(), start)
                    received.write(body)
                }
                return if (received.size().toLong() == total) {
                    MockResponse().setResponseCode(200).setBody("""{"id":"abc","size":"$total"}""")
                } else {
                    MockResponse().setResponseCode(308).apply {
                        if (received.size() > 0) addHeader("Range", "bytes=0-${received.size() - 1}")
                    }
                }
            }
        }
        server.start()
    }

    @After fun stop() = server.shutdown()

    private fun url() = server.url("/session").toString()

    private fun tempFile(size: Int): File = File.createTempFile("rec", ".m4a").apply {
        writeBytes(Random(1).nextBytes(size)); deleteOnExit()
    }

    @Test fun uploadsInChunksAndConfirmsSize() {
        val f = tempFile(12 * 1024 * 1024 + 123) // 3 chunks
        val result = DriveClient("t").upload(url(), f) {}
        assertEquals("abc", result!!.id)
        assertEquals(f.length(), result.size)
        assertArrayEquals(f.readBytes(), received.toByteArray())
    }

    @Test fun resumesAfterAnInterruption() {
        val f = tempFile(11 * 1024 * 1024)
        failOnceAt = 5L * 1024 * 1024
        runCatching { DriveClient("t").upload(url(), f) {} } // first attempt fails at chunk 2
        assertEquals(5L * 1024 * 1024, received.size().toLong())
        val result = DriveClient("t").upload(url(), f) {} // retry continues from 5 MB
        assertEquals(f.length(), result!!.size)
        assertArrayEquals(f.readBytes(), received.toByteArray())
    }

    @Test fun expiredSessionReturnsNull() {
        sessionGone = true
        assertNull(DriveClient("t").upload(url(), tempFile(1000)) {})
    }
}

package com.sebastian.grabadora.drive

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Thrown when Google rejects the access token (HTTP 401). */
class DriveAuthException(message: String) : IOException(message)

/** Minimal Google Drive REST v3 client: folders + resumable upload. */
class DriveClient(private val token: String) {

    data class UploadedFile(val id: String, val size: Long)

    /** Finds a folder created by this app, or creates it. [parentId] "root" = My Drive. */
    fun findOrCreateFolder(name: String, parentId: String): String {
        val q = "name = '${escape(name)}' and mimeType = '$FOLDER_MIME' and '$parentId' in parents and trashed = false"
        val found = JSONObject(request("GET", "$API/files?fields=files(id)&spaces=drive&orderBy=createdTime&q=${enc(q)}"))
            .getJSONArray("files")
        if (found.length() > 0) return found.getJSONObject(0).getString("id")

        val body = JSONObject()
            .put("name", name)
            .put("mimeType", FOLDER_MIME)
            .put("parents", JSONArray().put(parentId))
        return JSONObject(request("POST", "$API/files?fields=id", body.toString())).getString("id")
    }

    /** A file with this name already uploaded by the app to [folderId], if any. */
    fun findFile(name: String, folderId: String): UploadedFile? {
        val q = "name = '${escape(name)}' and '$folderId' in parents and trashed = false"
        val files = JSONObject(request("GET", "$API/files?fields=files(id,size)&spaces=drive&q=${enc(q)}"))
            .getJSONArray("files")
        if (files.length() == 0) return null
        val f = files.getJSONObject(0)
        return UploadedFile(f.getString("id"), f.optString("size", "0").toLong())
    }

    /** Starts a resumable upload and returns its session URL. */
    fun startUpload(file: File, folderId: String, mimeType: String): String {
        val conn = open("POST", "$UPLOAD_API/files?uploadType=resumable&fields=id,size")
        conn.setRequestProperty("X-Upload-Content-Type", mimeType)
        conn.setRequestProperty("X-Upload-Content-Length", file.length().toString())
        val body = JSONObject().put("name", file.name).put("parents", JSONArray().put(folderId)).toString()
        send(conn, body.toByteArray())
        check(conn)
        return conn.getHeaderField("Location") ?: throw IOException("Drive no devolvió la URL de subida")
    }

    /**
     * Uploads [file] to the resumable session [sessionUrl], continuing from wherever
     * Drive says it stopped. Returns null if the session expired (start a new one).
     */
    fun upload(sessionUrl: String, file: File, onProgress: (Int) -> Unit): UploadedFile? {
        val total = file.length()
        var offset = queryOffset(sessionUrl, total) ?: return null
        if (offset < 0) return lastResult // already complete
        RandomAccessFile(file, "r").use { raf ->
            val buffer = ByteArray(CHUNK)
            while (true) {
                val len = minOf(CHUNK.toLong(), total - offset).toInt()
                raf.seek(offset)
                raf.readFully(buffer, 0, len)
                val conn = open("PUT", sessionUrl, json = false)
                conn.setRequestProperty("Content-Range", "bytes $offset-${offset + len - 1}/$total")
                conn.setFixedLengthStreamingMode(len)
                conn.doOutput = true
                conn.outputStream.use { it.write(buffer, 0, len) }
                when (val code = conn.responseCode) {
                    200, 201 -> return parseFile(conn.inputStream.bufferedReader().readText())
                    308 -> offset = rangeEnd(conn) + 1
                    404, 410 -> return null
                    401 -> throw DriveAuthException("Token rechazado")
                    else -> throw IOException("Drive respondió $code: ${errorText(conn)}")
                }
                onProgress((offset * 100 / total).toInt())
            }
        }
    }

    private var lastResult: UploadedFile? = null

    /** Asks Drive how much of the file it already has. -1 = finished, null = session gone. */
    private fun queryOffset(sessionUrl: String, total: Long): Long? {
        val conn = open("PUT", sessionUrl, json = false)
        conn.setRequestProperty("Content-Range", "bytes */$total")
        conn.setFixedLengthStreamingMode(0)
        conn.doOutput = true
        conn.outputStream.close()
        return when (val code = conn.responseCode) {
            200, 201 -> { lastResult = parseFile(conn.inputStream.bufferedReader().readText()); -1 }
            308 -> rangeEnd(conn) + 1
            404, 410 -> null
            401 -> throw DriveAuthException("Token rechazado")
            else -> throw IOException("Drive respondió $code: ${errorText(conn)}")
        }
    }

    /** Last byte Drive has received ("Range: bytes=0-1234"), or -1 if nothing yet. */
    private fun rangeEnd(conn: HttpURLConnection): Long =
        conn.getHeaderField("Range")?.substringAfter("-")?.toLongOrNull() ?: -1

    private fun parseFile(json: String): UploadedFile {
        val o = JSONObject(json)
        return UploadedFile(o.getString("id"), o.optString("size", "0").toLong())
    }

    private fun request(method: String, url: String, body: String? = null): String {
        val conn = open(method, url)
        if (body != null) send(conn, body.toByteArray())
        check(conn)
        return conn.inputStream.bufferedReader().readText()
    }

    private fun open(method: String, url: String, json: Boolean = true): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 30_000
            readTimeout = 120_000
            setRequestProperty("Authorization", "Bearer $token")
            instanceFollowRedirects = false
            if (json) setRequestProperty("Content-Type", "application/json; charset=UTF-8")
        }

    private fun send(conn: HttpURLConnection, bytes: ByteArray) {
        conn.doOutput = true
        conn.setFixedLengthStreamingMode(bytes.size)
        conn.outputStream.use { it.write(bytes) }
    }

    private fun check(conn: HttpURLConnection) {
        val code = conn.responseCode
        if (code == 401) throw DriveAuthException("Token rechazado")
        if (code !in 200..299) throw IOException("Drive respondió $code: ${errorText(conn)}")
    }

    private fun errorText(conn: HttpURLConnection): String =
        runCatching { conn.errorStream?.bufferedReader()?.readText()?.take(300) }.getOrNull() ?: ""

    private fun escape(s: String) = s.replace("\\", "\\\\").replace("'", "\\'")
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    companion object {
        private const val API = "https://www.googleapis.com/drive/v3"
        private const val UPLOAD_API = "https://www.googleapis.com/upload/drive/v3"
        private const val FOLDER_MIME = "application/vnd.google-apps.folder"
        private const val CHUNK = 5 * 1024 * 1024 // must be a multiple of 256 KB

        /** Email of the connected account (works with the drive.file scope). */
        fun userEmail(token: String): String? = runCatching {
            JSONObject(DriveClient(token).request("GET", "$API/about?fields=user(emailAddress)"))
                .getJSONObject("user").getString("emailAddress")
        }.getOrNull()
    }
}

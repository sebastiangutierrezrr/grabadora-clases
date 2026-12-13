package com.sebastian.grabadora.pipeline

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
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
import com.sebastian.grabadora.data.RecordingStatus
import com.sebastian.grabadora.drive.DriveAuth
import com.sebastian.grabadora.drive.DriveAuthException
import com.sebastian.grabadora.drive.DriveClient
import com.sebastian.grabadora.recording.FileNaming
import com.sebastian.grabadora.ui.MainActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Uploads one recording to My Drive/Clases/[class name]/ and deletes the local file
 * only after Drive confirms it has the whole file.
 */
class UploadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private val app = context.applicationContext as App
    private val dao = app.db.recordingDao()
    private val recordingId = inputData.getLong(Pipeline.KEY_RECORDING_ID, -1)

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val rec = dao.get(recordingId) ?: return@withContext Result.success()
        if (rec.status == RecordingStatus.UPLOADED) return@withContext Result.success()

        val file = rec.filePath?.let { File(it) }
        if (file == null || !file.exists() || file.length() == 0L) {
            dao.update(rec.copy(status = RecordingStatus.FAILED, errorMessage = "El archivo no existe en el teléfono"))
            return@withContext Result.failure()
        }

        // Show a notification and keep running even if the upload takes long.
        runCatching { setForeground(foregroundInfo(rec, 0)) }
            .onFailure { Log.w(TAG, "Could not run in foreground", it) }
        dao.update(rec.copy(status = RecordingStatus.UPLOADING, errorMessage = null))

        try {
            val uploaded = uploadWithFreshToken(rec, file)
            if (uploaded.size != file.length()) {
                throw java.io.IOException("El tamaño en Drive no coincide (${uploaded.size} de ${file.length()} bytes)")
            }
            // Drive confirmed the full file. The local copy stays until it is also
            // transcribed (v2 rule); Pipeline decides when it can be deleted.
            dao.get(recordingId)?.let {
                dao.update(
                    it.copy(
                        status = RecordingStatus.UPLOADED, driveFileId = uploaded.id,
                        uploadSessionUrl = null, errorMessage = null,
                    )
                )
            }
            Pipeline.deleteLocalIfFinished(app, recordingId)
            Result.success()
        } catch (e: NeedsSignInException) {
            markFailed("Vuelve a conectar Google Drive (pestaña Grabaciones)")
            notifyReconnect()
            Result.failure()
        } catch (e: Exception) {
            Log.w(TAG, "Upload failed", e)
            if (runAttemptCount < MAX_ATTEMPTS) {
                markFailed("Error al subir; se reintentará automáticamente. (${e.message})")
                Result.retry()
            } else {
                markFailed("No se pudo subir: ${e.message}")
                Result.failure()
            }
        }
    }

    private class NeedsSignInException : Exception()

    /** Gets a token; if Drive rejects it (expired), gets a new one and tries once more. */
    private suspend fun uploadWithFreshToken(rec: Recording, file: File): DriveClient.UploadedFile {
        repeat(2) { attempt ->
            val token = DriveAuth.tokenSilently(applicationContext) ?: throw NeedsSignInException()
            try {
                return upload(DriveClient(token), rec, file)
            } catch (e: DriveAuthException) {
                DriveAuth.clearToken(applicationContext, token)
                if (attempt == 1) throw NeedsSignInException()
            }
        }
        throw NeedsSignInException()
    }

    private suspend fun upload(drive: DriveClient, rec: Recording, file: File): DriveClient.UploadedFile {
        // Only one upload at a time may look for / create folders, so two uploads
        // never create two "Clases" folders at the same moment.
        val folder = folderLock.withLock {
            val root = drive.findOrCreateFolder(ROOT_FOLDER, "root")
            drive.findOrCreateFolder(FileNaming.safeName(rec.className), root)
        }

        // A previous attempt may have finished on Drive without us hearing back.
        drive.findFile(file.name, folder)?.let { if (it.size == file.length()) return it }

        var session = dao.get(recordingId)?.uploadSessionUrl
        repeat(2) {
            if (session == null) {
                session = drive.startUpload(file, folder, "audio/mp4")
                dao.get(recordingId)?.let { dao.update(it.copy(uploadSessionUrl = session)) }
            }
            val result = drive.upload(session!!, file) { percent ->
                runCatching { app.getSystemService(NotificationManager::class.java)
                    .notify(NOTIFICATION_ID, buildNotification(rec, percent)) }
            }
            if (result != null) return result
            session = null // the session expired: start a new one
        }
        throw java.io.IOException("No se pudo iniciar la subida")
    }

    private suspend fun markFailed(message: String) {
        dao.get(recordingId)?.let { dao.update(it.copy(status = RecordingStatus.FAILED, errorMessage = message)) }
    }

    private fun foregroundInfo(rec: Recording, percent: Int): ForegroundInfo =
        if (Build.VERSION.SDK_INT >= 29) {
            ForegroundInfo(NOTIFICATION_ID, buildNotification(rec, percent), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID, buildNotification(rec, percent))
        }

    private fun buildNotification(rec: Recording, percent: Int) =
        NotificationCompat.Builder(applicationContext, App.CHANNEL_UPLOAD)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle("Subiendo a Drive: ${rec.className}")
            .setContentText("$percent %")
            .setProgress(100, percent, false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()

    private fun notifyReconnect() {
        val open = PendingIntent.getActivity(
            applicationContext, 2, Intent(applicationContext, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(applicationContext, App.CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle("No se pudo subir a Google Drive")
            .setContentText("Abre la app y vuelve a conectar Google Drive.")
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { app.getSystemService(NotificationManager::class.java).notify(RECONNECT_NOTIFICATION_ID, n) }
    }

    companion object {
        private const val TAG = "UploadWorker"
        const val ROOT_FOLDER = "Clases"
        private const val NOTIFICATION_ID = 2
        private const val RECONNECT_NOTIFICATION_ID = 3
        private const val MAX_ATTEMPTS = 20
        private val folderLock = Mutex()
    }
}

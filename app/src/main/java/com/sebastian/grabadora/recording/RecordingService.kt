package com.sebastian.grabadora.recording

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.sebastian.grabadora.App
import com.sebastian.grabadora.R
import com.sebastian.grabadora.data.Bookmark
import com.sebastian.grabadora.data.Recording
import com.sebastian.grabadora.data.RecordingStatus
import com.sebastian.grabadora.pipeline.Pipeline
import com.sebastian.grabadora.schedule.Schedule
import com.sebastian.grabadora.ui.MainActivity
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.File

/**
 * Foreground service that records audio. It keeps running with the screen off and
 * the app in the background, and shows a notification with the elapsed time and a Stop button.
 */
class RecordingService : Service() {

    private var recorder: MediaRecorder? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var file: File? = null
    private var recordingId: Long = 0
    private var startedAt: Long = 0
    private var className: String = ""

    private val app get() = application as App

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                if (recorder == null) {
                    start(intent.getStringExtra(EXTRA_CLASS_NAME) ?: "Otra")
                }
            }
            ACTION_STOP -> stopAndSave()
            ACTION_BOOKMARK -> addBookmark(
                offsetMs = intent.getLongExtra(EXTRA_OFFSET_MS, -1).takeIf { it >= 0 },
                note = intent.getStringExtra(EXTRA_NOTE)?.trim()?.takeIf { it.isNotEmpty() },
            )
        }
        return START_NOT_STICKY
    }

    private fun start(className: String) {
        this.className = className
        startedAt = System.currentTimeMillis()

        // 1. Become a foreground service right away (Android requires this within a few seconds).
        ServiceCompat.startForeground(
            this, NOTIFICATION_ID, buildNotification(),
            if (Build.VERSION.SDK_INT >= 30) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
        )

        // 2. Create the file in the app's own folder (no storage permission needed).
        val dir = File(getExternalFilesDir(null) ?: filesDir, "Grabaciones").apply { mkdirs() }
        val f = FileNaming.newFile(dir, className, Schedule.now())
        file = f

        // 3. Configure the recorder: AAC in .m4a, mono, 64 kbps.
        try {
            val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(this) else @Suppress("DEPRECATION") MediaRecorder()
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioChannels(1)
            r.setAudioSamplingRate(44_100)
            r.setAudioEncodingBitRate(64_000)
            r.setOutputFile(f.absolutePath)
            r.setOnErrorListener { _, what, extra ->
                Log.e(TAG, "MediaRecorder error $what/$extra")
                stopAndSave()
            }
            r.prepare()
            r.start()
            recorder = r
        } catch (e: Exception) {
            Log.e(TAG, "Could not start recording", e)
            f.delete()
            stopSelfCompletely()
            return
        }

        // 4. Keep the CPU awake while recording (screen can be off).
        wakeLock = (getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Grabadora::Recording")
            .apply { acquire(6 * 60 * 60 * 1000L) } // safety limit: 6 hours

        // 5. Save the recording in the database (status RECORDING until stopped).
        recordingId = runBlocking {
            app.db.recordingDao().insert(
                Recording(
                    className = className,
                    fileName = f.name,
                    filePath = f.absolutePath,
                    startedAt = startedAt,
                    status = RecordingStatus.RECORDING,
                )
            )
        }
        RecorderState.setActive(RecorderState.Active(recordingId, className, startedAt))
    }

    /**
     * Saves a ⭐ (note = null) or a 📝 note at [offsetMs] (default: right now),
     * vibrates and updates the counter in the app and in the notification.
     */
    private fun addBookmark(offsetMs: Long?, note: String?) {
        if (recorder == null) return
        val id = recordingId
        val offset = offsetMs ?: (System.currentTimeMillis() - startedAt)
        app.appScope.launch {
            app.db.bookmarkDao().insert(Bookmark(recordingId = id, offsetMs = offset, note = note))
        }
        RecorderState.active.value?.let {
            RecorderState.setActive(if (note == null) it.copy(stars = it.stars + 1) else it.copy(notes = it.notes + 1))
        }
        vibrate()
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification())
    }

    private fun vibrate() {
        val vibrator = if (Build.VERSION.SDK_INT >= 31) {
            getSystemService(VibratorManager::class.java).defaultVibrator
        } else {
            @Suppress("DEPRECATION") getSystemService(Vibrator::class.java)
        }
        vibrator?.vibrate(VibrationEffect.createOneShot(120, VibrationEffect.DEFAULT_AMPLITUDE))
    }

    private fun stopAndSave() {
        val r = recorder ?: run { stopSelfCompletely(); return }
        recorder = null
        val duration = System.currentTimeMillis() - startedAt
        val ok = try {
            r.stop(); true
        } catch (e: Exception) {
            Log.e(TAG, "Error stopping recorder", e); false
        } finally {
            r.release()
        }

        val id = recordingId
        val f = file
        app.appScope.launch {
            val dao = app.db.recordingDao()
            val rec = dao.get(id) ?: return@launch
            dao.update(
                rec.copy(
                    durationMs = duration,
                    status = if (ok) RecordingStatus.SAVED else RecordingStatus.INTERRUPTED,
                )
            )
            // Next step: upload to Drive (and later steps, see Pipeline).
            if (ok) Pipeline.enqueue(this@RecordingService, id)
        }
        RecorderState.setLastSaved(f?.name)
        stopSelfCompletely()
    }

    private fun stopSelfCompletely() {
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        RecorderState.setActive(null)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        // If the system stops the service, still try to close the file properly.
        if (recorder != null) stopAndSave()
        super.onDestroy()
    }

    private fun buildNotification(): Notification {
        val openApp = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, RecordingService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val star = PendingIntent.getService(
            this, 2, Intent(this, RecordingService::class.java).setAction(ACTION_BOOKMARK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val counts = RecorderState.active.value
        val text = if (counts == null || counts.stars + counts.notes == 0) "Toca ⭐ para marcar un momento importante"
        else buildString {
            append("⭐ ${counts.stars}")
            if (counts.notes > 0) append("  ·  📝 ${counts.notes}")
        }
        return NotificationCompat.Builder(this, App.CHANNEL_RECORDING)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle("Grabando: $className")
            .setContentText(text)
            // Show the buttons on the lock screen too, so ⭐ works without unlocking.
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .addAction(0, "⭐ Importante", star)
            .setWhen(startedAt)
            .setUsesChronometer(true)
            .setShowWhen(true)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openApp)
            .addAction(0, "Detener", stop)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    companion object {
        private const val TAG = "RecordingService"
        private const val NOTIFICATION_ID = 1
        const val ACTION_START = "start"
        const val ACTION_STOP = "stop"
        const val ACTION_BOOKMARK = "bookmark"
        const val EXTRA_CLASS_NAME = "className"
        const val EXTRA_OFFSET_MS = "offsetMs"
        const val EXTRA_NOTE = "note"

        fun start(context: Context, className: String) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, RecordingService::class.java)
                    .setAction(ACTION_START)
                    .putExtra(EXTRA_CLASS_NAME, className)
            )
        }

        /** ⭐ now (note = null), or a 📝 note at the moment [offsetMs] when the user started writing it. */
        fun bookmark(context: Context, note: String? = null, offsetMs: Long? = null) {
            context.startService(
                Intent(context, RecordingService::class.java)
                    .setAction(ACTION_BOOKMARK)
                    .putExtra(EXTRA_NOTE, note)
                    .putExtra(EXTRA_OFFSET_MS, offsetMs ?: -1L)
            )
        }

        fun stop(context: Context) {
            context.startService(Intent(context, RecordingService::class.java).setAction(ACTION_STOP))
        }
    }
}

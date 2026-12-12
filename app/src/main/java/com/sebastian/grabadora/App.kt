package com.sebastian.grabadora

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import com.sebastian.grabadora.data.AppDatabase
import com.sebastian.grabadora.data.RecordingStatus
import com.sebastian.grabadora.settings.AppSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Application entry point: holds the database and creates notification channels. */
class App : Application() {

    /** Scope for work that must finish even if a screen or the service goes away. */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val db: AppDatabase by lazy { AppDatabase.create(this) }

    val settings: AppSettings by lazy { AppSettings(this) }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()

        // If the app process starts and a recording is still marked "recording",
        // the previous process was killed mid-recording. Mark it as interrupted.
        appScope.launch {
            db.recordingDao().markStatus(from = RecordingStatus.RECORDING, to = RecordingStatus.INTERRUPTED)
        }
    }

    private fun createNotificationChannels() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_RECORDING, "Grabación en curso", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Se muestra mientras se graba una clase"
                setShowBadge(false)
            }
        )
    }

    companion object {
        const val CHANNEL_RECORDING = "recording"
    }
}

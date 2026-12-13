package com.sebastian.grabadora.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sebastian.grabadora.recording.RecorderState
import com.sebastian.grabadora.recording.RecordingService
import com.sebastian.grabadora.reminders.ReminderReceiver

class MainActivity : ComponentActivity() {
    /** Increased to jump to the "Grabar" tab (e.g. when opened from a class reminder). */
    private val goHome = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) handleReminderIntent(intent)
        enableEdgeToEdge()
        setContent {
            GrabadoraTheme {
                val vm: MainViewModel = viewModel()
                var tab by rememberSaveable { mutableStateOf(Tab.HOME) }
                LaunchedEffect(goHome.intValue) { if (goHome.intValue > 0) tab = Tab.HOME }
                Scaffold(
                    bottomBar = {
                        NavigationBar {
                            Tab.entries.forEach { t ->
                                NavigationBarItem(
                                    selected = tab == t,
                                    onClick = { tab = t },
                                    icon = { Icon(t.icon, contentDescription = null) },
                                    label = { Text(t.label) },
                                )
                            }
                        }
                    }
                ) { padding ->
                    val modifier = Modifier.padding(padding)
                    when (tab) {
                        Tab.HOME -> HomeScreen(vm, modifier)
                        Tab.TIMETABLE -> TimetableScreen(vm, modifier)
                        Tab.RECORDINGS -> RecordingsScreen(vm, modifier)
                        Tab.SETTINGS -> SettingsScreen(vm, modifier)
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleReminderIntent(intent)
    }

    /** Opened from "[Clase] empieza pronto — ¿Grabar?": start recording that class right away. */
    private fun handleReminderIntent(intent: Intent?) {
        val className = intent?.getStringExtra(EXTRA_RECORD_CLASS) ?: return
        intent.removeExtra(EXTRA_RECORD_CLASS)
        NotificationManagerCompat.from(this).cancel(ReminderReceiver.NOTIFICATION_ID)
        goHome.intValue++
        if (RecorderState.active.value != null) return // already recording
        val micAllowed = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        // Without the microphone permission the user taps GRABAR, which asks for it.
        if (micAllowed) pendingRecordClass = className
    }

    /** Class to start recording once the screen is visible (Android requires it for the microphone). */
    private var pendingRecordClass: String? = null

    override fun onResume() {
        super.onResume()
        pendingRecordClass?.let {
            pendingRecordClass = null
            if (RecorderState.active.value == null) RecordingService.start(this, it)
        }
    }

    companion object {
        const val EXTRA_RECORD_CLASS = "recordClass"
    }

    private enum class Tab(val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector) {
        HOME("Grabar", Icons.Filled.Home),
        TIMETABLE("Horario", Icons.Filled.DateRange),
        @Suppress("DEPRECATION") RECORDINGS("Grabaciones", Icons.Filled.List),
        SETTINGS("Ajustes", Icons.Filled.Settings),
    }
}

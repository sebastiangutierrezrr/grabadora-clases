package com.sebastian.grabadora.ui

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sebastian.grabadora.reminders.ReminderScheduler
import com.sebastian.grabadora.schedule.Schedule
import java.time.Instant

/** Turn class reminders on/off, choose how many minutes before, and see the next one. */
@Composable
fun RemindersCard(vm: MainViewModel) {
    val context = LocalContext.current
    val enabled by vm.settings.remindersEnabled.collectAsStateWithLifecycle()
    val minutes by vm.settings.reminderMinutes.collectAsStateWithLifecycle()
    val next by vm.nextReminder.collectAsStateWithLifecycle()

    var testScheduled by remember { mutableStateOf(false) }
    var notificationsOn by remember { mutableStateOf(NotificationManagerCompat.from(context).areNotificationsEnabled()) }
    LifecycleResumeEffect(Unit) {
        notificationsOn = NotificationManagerCompat.from(context).areNotificationsEnabled()
        vm.rescheduleReminders()
        onPauseOrDispose { }
    }
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        notificationsOn = ok
        if (!ok) {
            context.startActivity(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            )
        }
    }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Recordatorios de clase", fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Switch(checked = enabled, onCheckedChange = { vm.setReminders(it, minutes) })
            }
            if (enabled) {
                Text("Avisarme antes de cada clase:")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(5, 10, 15).forEach { m ->
                        FilterChip(selected = minutes == m, onClick = { vm.setReminders(true, m) }, label = { Text("$m min") })
                    }
                }
                next?.let { n ->
                    val at = Instant.ofEpochMilli(n.remindAtMillis).atZone(Schedule.ZONE)
                    Text("Próximo aviso: ${Schedule.dateTimeText(at)} · ${n.slot.name}",
                        style = MaterialTheme.typography.bodySmall)
                } ?: Text("No hay clases próximas para avisar.", style = MaterialTheme.typography.bodySmall)
                if (!ReminderScheduler.exactAlarmsAllowed(context)) {
                    Text("Android no permite alarmas exactas: el aviso puede llegar unos minutos tarde.",
                        color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                TextButton(onClick = {
                    ReminderScheduler.scheduleTest(context, 60)
                    testScheduled = true
                }) { Text("Probar aviso (en 1 minuto)") }
                if (testScheduled) {
                    Text("Listo. Bloquea el teléfono: en 1 minuto debería llegar \"Prueba empieza pronto — ¿Grabar?\".",
                        style = MaterialTheme.typography.bodySmall)
                }
                if (!notificationsOn) {
                    Text("Las notificaciones están desactivadas: no verás los avisos.",
                        color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = {
                        if (Build.VERSION.SDK_INT >= 33) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                        else context.startActivity(
                            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                        )
                    }) { Text("Activar notificaciones") }
                }
            }
        }
    }
}

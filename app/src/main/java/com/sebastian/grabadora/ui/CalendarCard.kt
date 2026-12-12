package com.sebastian.grabadora.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sebastian.grabadora.calendar.CalendarSource

/** Lets the user choose which Google Calendar calendars contain their classes. */
@Composable
fun CalendarCard(vm: MainViewModel) {
    val context = LocalContext.current
    val selectedIds by vm.settings.calendarIds.collectAsStateWithLifecycle()
    var showPicker by remember { mutableStateOf(false) }
    var calendars by remember { mutableStateOf(CalendarSource.listCalendars(context)) }
    var denied by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        denied = !ok
        if (ok) {
            calendars = CalendarSource.listCalendars(context)
            vm.refreshCalendar()
            showPicker = true
        }
    }

    val chosenNames = calendars.filter { it.id in selectedIds }.joinToString(", ") { it.name }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text("Google Calendar", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
            if (selectedIds.isEmpty() || !CalendarSource.hasPermission(context)) {
                Text("Usa los eventos de tu calendario como clases: el nombre del evento será el nombre de la clase.")
            } else {
                Text("Clases desde: $chosenNames")
            }
            if (denied) {
                Text("Sin permiso para leer el calendario.", color = MaterialTheme.colorScheme.error)
            }
            TextButton(onClick = {
                if (CalendarSource.hasPermission(context)) {
                    calendars = CalendarSource.listCalendars(context)
                    showPicker = true
                } else {
                    permissionLauncher.launch(Manifest.permission.READ_CALENDAR)
                }
            }) { Text(if (selectedIds.isEmpty()) "Conectar calendario" else "Cambiar calendarios") }
        }
    }

    if (showPicker) {
        var picked by remember { mutableStateOf(selectedIds) }
        AlertDialog(
            onDismissRequest = { showPicker = false },
            title = { Text("¿En qué calendario están tus clases?") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (calendars.isEmpty()) {
                        Text("No se encontraron calendarios. Revisa que tu cuenta de Google esté sincronizando el calendario en el teléfono.")
                    }
                    calendars.forEach { cal ->
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                picked = if (cal.id in picked) picked - cal.id else picked + cal.id
                            },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = cal.id in picked, onCheckedChange = null)
                            Column(Modifier.padding(start = 8.dp, top = 6.dp, bottom = 6.dp)) {
                                Text(cal.name)
                                Text(cal.account, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { vm.setCalendars(picked); showPicker = false }) { Text("Guardar") }
            },
            dismissButton = { TextButton(onClick = { showPicker = false }) { Text("Cancelar") } },
        )
    }
}

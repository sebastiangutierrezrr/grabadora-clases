package com.sebastian.grabadora.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sebastian.grabadora.recording.RecorderState
import com.sebastian.grabadora.recording.RecordingService
import com.sebastian.grabadora.schedule.Schedule
import kotlinx.coroutines.delay

const val OTHER = "Otra"

@Composable
fun HomeScreen(vm: MainViewModel, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val classes by vm.classes.collectAsStateWithLifecycle()
    val slots by vm.slots.collectAsStateWithLifecycle()
    val active by RecorderState.active.collectAsStateWithLifecycle()
    val lastSaved by RecorderState.lastSaved.collectAsStateWithLifecycle()

    // Refresh "now" every few seconds so the current class and the timer stay up to date.
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) { nowMillis = System.currentTimeMillis(); delay(1_000) }
    }
    val now = remember(nowMillis / 30_000) { Schedule.now() }
    val current = Schedule.currentSlot(slots, now)
    val next = if (current == null) Schedule.nextSlot(slots, now) else null

    // The class chosen for the next recording. Defaults to the current class,
    // or to the next one if it starts within 15 minutes.
    var chosen by remember { mutableStateOf<String?>(null) }
    val soon = next?.takeIf { it.start.isBefore(now.plusMinutes(15)) }
    val selected = chosen ?: current?.name ?: soon?.name ?: OTHER
    val options = (classes.map { it.name } + slots.map { it.name })
        .distinct().sortedBy { it.lowercase() }.filter { it != OTHER } + OTHER

    var permissionMessage by remember { mutableStateOf<String?>(null) }
    // When not null, the note dialog is open; the note is saved at this moment of the recording.
    var noteOffsetMs by remember { mutableStateOf<Long?>(null) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        if (result[Manifest.permission.RECORD_AUDIO] == true) {
            permissionMessage = null
            RecordingService.start(context, selected)
        } else {
            permissionMessage = "La app necesita permiso para usar el micrófono."
        }
    }

    fun onRecordClick() {
        val needed = buildList {
            add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }
        val missing = needed.filter {
            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) RecordingService.start(context, selected)
        else permissionLauncher.launch(missing.toTypedArray())
    }

    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            "${Schedule.DAY_LONG[Schedule.dayIndex(now.dayOfWeek)].replaceFirstChar { it.uppercase() }} " +
                Schedule.timeText(now.hour * 60 + now.minute),
            style = MaterialTheme.typography.titleMedium,
        )

        // Current / next class
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                if (current != null) {
                    Text("Clase en este momento", style = MaterialTheme.typography.labelLarge)
                    Text(current.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text(Schedule.rangeText(current))
                } else {
                    Text("No hay clase en este momento", style = MaterialTheme.typography.titleMedium)
                    if (next != null) {
                        val dayText = when (next.start.toLocalDate()) {
                            now.toLocalDate() -> "hoy"
                            now.toLocalDate().plusDays(1) -> "mañana"
                            else -> "el " + Schedule.DAY_LONG[Schedule.dayIndex(next.start.dayOfWeek)]
                        }
                        Text("Próxima: ${next.name}, $dayText a las ${Schedule.timeText(next.start)}")
                    } else if (slots.isEmpty()) {
                        Text("Conecta tu Google Calendar o agrega clases en la pestaña \"Horario\".")
                    }
                }
            }
        }

        val rec = active
        if (rec == null) {
            ClassPicker(selected, options) { chosen = it }
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = ::onRecordClick,
                shape = CircleShape,
                modifier = Modifier.size(200.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFC62828), contentColor = Color.White),
            ) {
                Text("GRABAR", fontSize = 28.sp, fontWeight = FontWeight.Bold)
            }
            permissionMessage?.let {
                Text(it, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
                TextButton(onClick = { openAppSettings(context) }) { Text("Abrir ajustes de la app") }
            }
            lastSaved?.let { Text("Guardado en el teléfono:\n$it", textAlign = TextAlign.Center) }
        } else {
            Text("Grabando: ${rec.className}", style = MaterialTheme.typography.titleLarge)
            Text(formatElapsed(nowMillis - rec.startedAt), fontSize = 48.sp, fontWeight = FontWeight.Light)

            // ⭐ Big button: marks this moment as important.
            Button(
                onClick = { RecordingService.bookmark(context) },
                modifier = Modifier.fillMaxWidth().height(110.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFFB300), contentColor = Color.Black),
            ) {
                Text("⭐ Importante", fontSize = 30.sp, fontWeight = FontWeight.Bold)
            }
            Text(
                buildString {
                    append("⭐ ${rec.stars}")
                    if (rec.notes > 0) append("   ·   📝 ${rec.notes}")
                },
                fontSize = 22.sp,
            )
            OutlinedButton(
                onClick = { noteOffsetMs = System.currentTimeMillis() - rec.startedAt },
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) { Text("📝 Nota", fontSize = 20.sp) }

            Spacer(Modifier.height(8.dp))
            Button(
                onClick = { RecordingService.stop(context) },
                shape = CircleShape,
                modifier = Modifier.size(140.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF424242), contentColor = Color.White),
            ) {
                Text("DETENER", fontSize = 22.sp, fontWeight = FontWeight.Bold)
            }
            Text(
                "Puedes apagar la pantalla o salir de la app: la grabación sigue. " +
                    "El botón ⭐ también está en la notificación, incluso con el teléfono bloqueado.",
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodySmall,
            )
        }

        noteOffsetMs?.let { offset ->
            NoteDialog(
                offsetMs = offset,
                onDismiss = { noteOffsetMs = null },
                onSave = { text -> RecordingService.bookmark(context, note = text, offsetMs = offset); noteOffsetMs = null },
            )
        }

        BatteryCard()
    }
}

/** Short text note, saved at the moment the 📝 button was tapped (not when it is saved). */
@Composable
private fun NoteDialog(offsetMs: Long, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("📝 Nota en ${formatElapsed(offsetMs)}") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text("Ej.: no entendí esto, pregunta para el parcial…") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 2,
            )
        },
        confirmButton = { TextButton(enabled = text.isNotBlank(), onClick = { onSave(text) }) { Text("Guardar") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ClassPicker(selected: String, options: List<String>, onSelect: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            value = selected,
            onValueChange = {},
            readOnly = true,
            label = { Text("Clase para esta grabación") },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
            modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { name ->
                DropdownMenuItem(text = { Text(name) }, onClick = { onSelect(name); expanded = false })
            }
        }
    }
}

/** Asks Android not to put the app to sleep, so long recordings are not cut. */
@Composable
private fun BatteryCard() {
    val context = LocalContext.current
    var ignoring by remember { mutableStateOf(isIgnoringBatteryOptimizations(context)) }
    LifecycleResumeEffect(Unit) {
        ignoring = isIgnoringBatteryOptimizations(context)
        onPauseOrDispose { }
    }
    if (ignoring) return
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text("Ahorro de batería activo", fontWeight = FontWeight.Bold)
            Text("Para que el teléfono no corte grabaciones largas, permite que la app funcione sin restricciones de batería.")
            TextButton(onClick = { requestIgnoreBatteryOptimizations(context) }) { Text("Permitir") }
        }
    }
}

private fun isIgnoringBatteryOptimizations(context: Context): Boolean =
    context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)

@SuppressLint("BatteryLife") // Fine for a personal app that is not on the Play Store.
private fun requestIgnoreBatteryOptimizations(context: Context) {
    context.startActivity(
        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))
    )
}

private fun openAppSettings(context: Context) {
    context.startActivity(
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
    )
}

fun formatElapsed(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d:%02d".format(s / 3600, (s / 60) % 60, s % 60)
}

package com.sebastian.grabadora.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sebastian.grabadora.data.SchoolClass
import com.sebastian.grabadora.schedule.Schedule

@Composable
fun TimetableScreen(vm: MainViewModel, modifier: Modifier = Modifier) {
    val classes by vm.classes.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<SchoolClass?>(null) }
    var showEditor by remember { mutableStateOf(false) }
    var toDelete by remember { mutableStateOf<SchoolClass?>(null) }

    // Sort by first day of the week, then by start time.
    val sorted = classes.sortedWith(
        compareBy({ c -> (0..6).firstOrNull { Schedule.hasDay(c.daysMask, it) } ?: 7 }, { it.startMinute })
    )

    Box(modifier.fillMaxSize()) {
        LazyColumn(
            contentPadding = PaddingValues(16.dp, 16.dp, 16.dp, 96.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item { Text("Mi horario", style = MaterialTheme.typography.headlineSmall) }
            item { CalendarCard(vm) }
            item { UpcomingClasses(vm) }
            item { RemindersCard(vm) }
            item {
                Text(
                    "Clases manuales (opcional, para clases que no están en el calendario)",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            items(sorted, key = { it.id }) { c ->
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(c.name, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                            Text(Schedule.daysText(c.daysMask))
                            Text(Schedule.rangeText(c))
                        }
                        IconButton(onClick = { editing = c; showEditor = true }) {
                            Icon(Icons.Filled.Edit, contentDescription = "Editar")
                        }
                        IconButton(onClick = { toDelete = c }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Eliminar")
                        }
                    }
                }
            }
        }
        ExtendedFloatingActionButton(
            onClick = { editing = null; showEditor = true },
            icon = { Icon(Icons.Filled.Add, contentDescription = null) },
            text = { Text("Agregar clase") },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
        )
    }

    if (showEditor) {
        ClassEditorDialog(
            initial = editing,
            onDismiss = { showEditor = false },
            onSave = { vm.saveClass(it); showEditor = false },
        )
    }

    toDelete?.let { c ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text("¿Eliminar clase?") },
            text = { Text("Se eliminará \"${c.name}\" del horario. Las grabaciones no se borran.") },
            confirmButton = { TextButton(onClick = { vm.deleteClass(c); toDelete = null }) { Text("Eliminar") } },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text("Cancelar") } },
        )
    }
}

/** The next classes (calendar + manual) so the user can check what the app sees. */
@Composable
private fun UpcomingClasses(vm: MainViewModel) {
    val slots by vm.slots.collectAsStateWithLifecycle()
    val now = Schedule.now()
    val upcoming = slots.filter { it.end.isAfter(now) }.sortedBy { it.start }.take(5)
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text("Próximas clases", fontWeight = FontWeight.Bold)
            if (upcoming.isEmpty()) Text("No hay clases en los próximos días.")
            upcoming.forEach { s ->
                Text("${Schedule.dateTimeText(s.start)} – ${Schedule.timeText(s.end)}  ·  ${s.name}")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ClassEditorDialog(initial: SchoolClass?, onDismiss: () -> Unit, onSave: (SchoolClass) -> Unit) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var days by remember { mutableIntStateOf(initial?.daysMask ?: 0) }
    var start by remember { mutableIntStateOf(initial?.startMinute ?: (8 * 60)) }
    var end by remember { mutableIntStateOf(initial?.endMinute ?: (10 * 60)) }
    var pickingStart by remember { mutableStateOf(false) }
    var pickingEnd by remember { mutableStateOf(false) }

    val error = when {
        name.isBlank() -> "Escribe el nombre de la clase"
        days == 0 -> "Elige al menos un día"
        end <= start -> "La hora de fin debe ser después de la de inicio"
        else -> null
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Nueva clase" else "Editar clase") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name, onValueChange = { name = it },
                    label = { Text("Nombre") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                Text("Días")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Schedule.DAY_SHORT.forEachIndexed { i, label ->
                        FilterChip(
                            selected = Schedule.hasDay(days, i),
                            onClick = { days = days xor (1 shl i) },
                            label = { Text(label) },
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { pickingStart = true }, modifier = Modifier.weight(1f)) {
                        Text("Inicio: ${Schedule.timeText(start)}")
                    }
                    OutlinedButton(onClick = { pickingEnd = true }, modifier = Modifier.weight(1f)) {
                        Text("Fin: ${Schedule.timeText(end)}")
                    }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = error == null,
                onClick = {
                    onSave(
                        SchoolClass(
                            id = initial?.id ?: 0, name = name.trim(),
                            daysMask = days, startMinute = start, endMinute = end,
                        )
                    )
                },
            ) { Text("Guardar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )

    if (pickingStart) TimePickerDialog(start, { start = it; pickingStart = false }) { pickingStart = false }
    if (pickingEnd) TimePickerDialog(end, { end = it; pickingEnd = false }) { pickingEnd = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimePickerDialog(initialMinute: Int, onConfirm: (Int) -> Unit, onDismiss: () -> Unit) {
    val state = rememberTimePickerState(initialMinute / 60, initialMinute % 60, is24Hour = false)
    AlertDialog(
        onDismissRequest = onDismiss,
        text = { TimePicker(state) },
        confirmButton = { TextButton(onClick = { onConfirm(state.hour * 60 + state.minute) }) { Text("Aceptar") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

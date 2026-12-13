package com.sebastian.grabadora.ui

import android.media.MediaPlayer
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sebastian.grabadora.data.Recording
import com.sebastian.grabadora.data.ChunkProgress
import com.sebastian.grabadora.data.RecordingStatus
import com.sebastian.grabadora.data.TranscriptStatus
import com.sebastian.grabadora.schedule.Schedule
import java.io.File
import java.time.Instant

@Composable
fun RecordingsScreen(vm: MainViewModel, modifier: Modifier = Modifier) {
    val recordings by vm.recordings.collectAsStateWithLifecycle()
    val driveConnected by vm.settings.driveConnected.collectAsStateWithLifecycle()
    val wifiOnly by vm.settings.wifiOnly.collectAsStateWithLifecycle()
    val counts by vm.bookmarkCounts.collectAsStateWithLifecycle()
    val progress by vm.chunkProgress.collectAsStateWithLifecycle()
    var toDelete by remember { mutableStateOf<Recording?>(null) }

    // Detail screen of one recording (tap a card to open it).
    var openId by rememberSaveable { mutableStateOf<Long?>(null) }
    recordings.firstOrNull { it.id == openId }?.let { rec ->
        RecordingDetailScreen(vm, rec, onBack = { openId = null }, modifier = modifier)
        return
    }

    // A single simple player for listening to recordings inside the app.
    var playingId by remember { mutableStateOf<Long?>(null) }
    var playError by remember { mutableStateOf<String?>(null) }
    val player = remember { mutableStateOf<MediaPlayer?>(null) }
    fun stopPlayer() {
        player.value?.release(); player.value = null; playingId = null
    }
    DisposableEffect(Unit) { onDispose { stopPlayer() } }

    fun togglePlay(r: Recording) {
        if (playingId == r.id) { stopPlayer(); return }
        stopPlayer()
        val path = r.filePath ?: return
        try {
            player.value = MediaPlayer().apply {
                setDataSource(path)
                setOnCompletionListener { stopPlayer() }
                prepare()
                start()
            }
            playingId = r.id
            playError = null
        } catch (e: Exception) {
            stopPlayer()
            playError = "No se pudo reproducir \"${r.fileName}\". El archivo puede estar dañado."
        }
    }

    Box(modifier.fillMaxSize()) {
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item { Text("Grabaciones", style = MaterialTheme.typography.headlineSmall) }
            if (!driveConnected) {
                item { Text("Google Drive no está conectado: conéctalo en la pestaña Ajustes.", color = MaterialTheme.colorScheme.error) }
            }
            playError?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
            if (recordings.isEmpty()) {
                item { Text("Todavía no hay grabaciones.") }
            }
            items(recordings, key = { it.id }) { r ->
                RecordingCard(
                    r,
                    isPlaying = playingId == r.id,
                    onPlay = { togglePlay(r) },
                    onDelete = { toDelete = r },
                    onRetry = { vm.retryUpload(r) },
                    onOpen = { stopPlayer(); openId = r.id },
                    stars = counts[r.id]?.stars ?: 0,
                    transcript = transcriptLabel(r, progress[r.id]),
                    notes = counts[r.id]?.notes ?: 0,
                    hint = when {
                        r.status != RecordingStatus.SAVED -> null
                        !driveConnected -> "Conecta Google Drive para subirla."
                        wifiOnly -> "Se subirá cuando haya Wi-Fi."
                        else -> "En cola para subir."
                    },
                )
            }
        }
    }

    toDelete?.let { r ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text("¿Eliminar grabación?") },
            text = {
                Text(
                    if (r.status == RecordingStatus.UPLOADED) "Se quitará de la lista. La copia en Google Drive no se borra."
                    else "Se borrará el archivo del teléfono. Todavía no está en Google Drive, así que se perderá."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (playingId == r.id) stopPlayer()
                    vm.deleteRecording(r); toDelete = null
                }) { Text("Eliminar") }
            },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text("Cancelar") } },
        )
    }
}

@Composable
private fun RecordingCard(
    r: Recording,
    isPlaying: Boolean,
    onPlay: () -> Unit,
    onDelete: () -> Unit,
    onRetry: () -> Unit,
    onOpen: () -> Unit,
    stars: Int,
    notes: Int,
    transcript: String?,
    hint: String?,
) {
    val start = Instant.ofEpochMilli(r.startedAt).atZone(Schedule.ZONE)
    val fileExists = r.filePath?.let { File(it).exists() } == true
    val sizeMb = r.filePath?.let { File(it).length() / 1_048_576.0 } ?: 0.0
    Card(Modifier.fillMaxWidth().clickable(onClick = onOpen)) {
        Row(Modifier.padding(start = 16.dp, top = 10.dp, bottom = 10.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(r.className, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                Text(Schedule.dateTimeText(start))
                Text(
                    buildString {
                        append("Duración: ")
                        append(if (r.status == RecordingStatus.RECORDING) "en curso" else formatElapsed(r.durationMs))
                        if (fileExists) append("  ·  %.1f MB".format(sizeMb))
                        if (stars > 0) append("  ·  ⭐ $stars")
                        if (notes > 0) append("  ·  📝 $notes")
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
                StatusChip(r.status)
                transcript?.let { Text(it, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold) }
                hint?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                if (r.status == RecordingStatus.FAILED) {
                    r.errorMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                    TextButton(onClick = onRetry) { Text("Reintentar") }
                }
            }
            if (fileExists && r.status != RecordingStatus.RECORDING) {
                IconButton(onClick = onPlay) {
                    if (isPlaying) Text("■", style = MaterialTheme.typography.titleLarge)
                    else Icon(Icons.Filled.PlayArrow, contentDescription = "Escuchar")
                }
            }
            if (r.status != RecordingStatus.RECORDING && r.status != RecordingStatus.UPLOADING) {
                IconButton(onClick = onDelete) { Icon(Icons.Filled.Delete, contentDescription = "Eliminar") }
            }
        }
    }
}

/** One line about the transcription, e.g. "📝 Transcribiendo (3/9 partes)". */
fun transcriptLabel(r: Recording, progress: ChunkProgress?): String? {
    val parts = progress?.takeIf { it.total > 1 }?.let { " (${it.done}/${it.total} partes)" }.orEmpty()
    return when (r.transcriptStatus) {
        TranscriptStatus.NONE -> null
        TranscriptStatus.QUEUED -> "📝 Transcripción en cola$parts"
        TranscriptStatus.TRANSCRIBING -> "📝 Transcribiendo…$parts"
        TranscriptStatus.WAITING -> {
            val until = r.transcriptWaitUntil?.let { Schedule.timeText(Instant.ofEpochMilli(it).atZone(Schedule.ZONE)) }
            "⏳ Esperando el límite del servicio${until?.let { " (sigue a las $it)" }.orEmpty()}$parts"
        }
        TranscriptStatus.DONE -> "📝 Transcrita ✓"
        TranscriptStatus.FAILED -> "📝 Falló la transcripción"
    }
}

@Composable
fun StatusChip(status: RecordingStatus) {
    val (label, color) = when (status) {
        RecordingStatus.RECORDING -> "Grabando…" to Color(0xFFC62828)
        RecordingStatus.SAVED -> "Guardada en el teléfono" to Color(0xFF616161)
        RecordingStatus.UPLOADING -> "Subiendo…" to Color(0xFF1565C0)
        RecordingStatus.UPLOADED -> "Subida a Drive" to Color(0xFF2E7D32)
        RecordingStatus.FAILED -> "Falló la subida" to Color(0xFFC62828)
        RecordingStatus.INTERRUPTED -> "Interrumpida" to Color(0xFFEF6C00)
    }
    AssistChip(
        onClick = {},
        label = { Text(label) },
        colors = AssistChipDefaults.assistChipColors(labelColor = color),
    )
}

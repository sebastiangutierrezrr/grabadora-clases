package com.sebastian.grabadora.ui

import android.media.MediaPlayer
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import com.sebastian.grabadora.data.Bookmark
import com.sebastian.grabadora.data.Recording
import com.sebastian.grabadora.data.TranscriptStatus
import com.sebastian.grabadora.schedule.Schedule
import kotlinx.coroutines.delay
import java.io.File
import java.time.Instant

/** One recording: its info, a player, and its ⭐ moments and 📝 notes. */
@Composable
fun RecordingDetailScreen(vm: MainViewModel, rec: Recording, onBack: () -> Unit, modifier: Modifier = Modifier) {
    BackHandler(onBack = onBack)
    val bookmarks by remember(rec.id) { vm.bookmarksFor(rec.id) }.collectAsStateWithLifecycle(emptyList())
    val segments by remember(rec.id) { vm.segmentsFor(rec.id) }.collectAsStateWithLifecycle(emptyList())
    val progress by vm.chunkProgress.collectAsStateWithLifecycle()
    val hasKey by vm.settings.hasApiKey.collectAsStateWithLifecycle()
    val start = Instant.ofEpochMilli(rec.startedAt).atZone(Schedule.ZONE)
    val file = rec.filePath?.let { File(it) }?.takeIf { it.exists() }

    // Simple player: play/pause, and jump to a bookmark (10 s before it, to hear the context).
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    var playing by remember { mutableStateOf(false) }
    var positionMs by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    DisposableEffect(rec.id) { onDispose { player?.release(); player = null } }
    LaunchedEffect(playing) {
        while (playing) { positionMs = player?.currentPosition ?: 0; delay(500) }
    }
    fun ensurePlayer(): MediaPlayer? {
        player?.let { return it }
        if (file == null) return null
        return try {
            MediaPlayer().apply {
                setDataSource(file.absolutePath)
                setOnCompletionListener { playing = false }
                prepare()
            }.also { player = it }
        } catch (e: Exception) {
            error = "No se pudo reproducir el archivo."; null
        }
    }
    fun playFrom(ms: Long?) {
        val p = ensurePlayer() ?: return
        if (ms != null) p.seekTo((ms - 10_000).coerceAtLeast(0).toInt())
        p.start(); playing = true
    }

    LazyColumn(
        modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Volver") }
                Text(rec.className, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            }
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(Schedule.dateTimeText(start))
                    Text("Duración: ${formatElapsed(rec.durationMs)}")
                    StatusChip(rec.status)
                    if (file != null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Button(onClick = {
                                if (playing) { player?.pause(); playing = false } else playFrom(null)
                            }) { Text(if (playing) "⏸ Pausa" else "▶ Escuchar") }
                            Text("  ${formatElapsed(positionMs.toLong())}")
                        }
                    } else {
                        Text("El audio ya no está en el teléfono (está en Google Drive).",
                            style = MaterialTheme.typography.bodySmall)
                    }
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            }
        }
        item {
            Text(
                "⭐ Momentos importantes y 📝 notas (${bookmarks.size})",
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
            )
            if (bookmarks.isEmpty()) Text("No marcaste momentos en esta grabación.")
            else if (file != null) Text("Toca uno para escucharlo (empieza 10 s antes).", style = MaterialTheme.typography.bodySmall)
        }
        items(bookmarks, key = { it.id }) { b ->
            BookmarkRow(b, onClick = { playFrom(b.offsetMs) }, onDelete = { vm.deleteBookmark(b) })
        }

        // ---- Transcription ----
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("📝 Transcripción", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    transcriptLabel(rec, progress[rec.id])?.let { Text(it) }
                    if (rec.transcriptStatus == TranscriptStatus.FAILED || rec.transcriptStatus == TranscriptStatus.QUEUED) {
                        rec.transcriptError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                    }
                    val canStart = rec.transcriptStatus == TranscriptStatus.NONE || rec.transcriptStatus == TranscriptStatus.FAILED
                    if (canStart) {
                        when {
                            file == null -> Text("Para transcribir hace falta el audio en el teléfono.", style = MaterialTheme.typography.bodySmall)
                            !hasKey -> Text("Agrega tu API key en la pestaña Ajustes para transcribir.", style = MaterialTheme.typography.bodySmall)
                            else -> Button(onClick = { vm.transcribeNow(rec) }) {
                                Text(if (rec.transcriptStatus == TranscriptStatus.FAILED) "Reintentar transcripción" else "Transcribir ahora")
                            }
                        }
                    }
                    if (rec.transcriptStatus == TranscriptStatus.DONE && segments.isEmpty()) {
                        Text("La transcripción no encontró voz en esta grabación.")
                    }
                }
            }
        }
        if (segments.isNotEmpty()) {
            item { Text("Toca un párrafo para escucharlo.", style = MaterialTheme.typography.bodySmall) }
        }
        items(segments, key = { "s" + it.id }) { seg ->
            Text(
                "[${formatElapsed(seg.startMs)}]  ${seg.text}",
                modifier = Modifier.fillMaxWidth().clickable(enabled = file != null) { playFrom(seg.startMs + 10_000) },
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun BookmarkRow(b: Bookmark, onClick: () -> Unit, onDelete: () -> Unit) {
    Card(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    (if (b.isNote) "📝 " else "⭐ ") + formatElapsed(b.offsetMs),
                    fontWeight = FontWeight.Bold,
                )
                if (b.isNote) Text(b.note!!)
            }
            IconButton(onClick = onDelete) { Icon(Icons.Filled.Delete, contentDescription = "Borrar") }
        }
    }
}

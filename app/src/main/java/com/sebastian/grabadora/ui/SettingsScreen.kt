package com.sebastian.grabadora.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sebastian.grabadora.data.ClassSettings
import com.sebastian.grabadora.settings.TranscriptionConfig
import com.sebastian.grabadora.transcription.TranscriptionClient
import kotlinx.coroutines.launch

/** Ajustes: Google Drive, transcription provider + API key, and per-class key terms. */
@Composable
fun SettingsScreen(vm: MainViewModel, modifier: Modifier = Modifier) {
    LazyColumn(
        modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { Text("Ajustes", style = MaterialTheme.typography.headlineSmall) }
        item { DriveCard(vm) }
        item { TranscriptionCard(vm) }
        item { ClassTermsCard(vm) }
    }
}

@Composable
private fun TranscriptionCard(vm: MainViewModel) {
    val scope = rememberCoroutineScope()
    val config by vm.settings.transcription.collectAsStateWithLifecycle()
    val hasKey by vm.settings.hasApiKey.collectAsStateWithLifecycle()
    var newKey by remember { mutableStateOf("") }
    var editingKey by remember { mutableStateOf(false) }
    var baseUrl by remember(config) { mutableStateOf(config.baseUrl) }
    var model by remember(config) { mutableStateOf(config.model) }
    var language by remember(config) { mutableStateOf(config.language) }
    var testResult by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }
    val changed = baseUrl != config.baseUrl || model != config.model || language != config.language

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Transcripción", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)

            // API key: stored encrypted on the phone, never shown again in full.
            Text("API key", fontWeight = FontWeight.Bold)
            if (hasKey && !editingKey) {
                Text("Guardada de forma segura ✓ (termina en …${vm.settings.apiKeyHint().orEmpty()})")
                Row {
                    TextButton(onClick = { editingKey = true; newKey = "" }) { Text("Cambiar") }
                    TextButton(onClick = { vm.setApiKey(null); testResult = null }) { Text("Borrar") }
                }
            } else {
                OutlinedTextField(
                    value = newKey,
                    onValueChange = { newKey = it.trim() },
                    label = { Text("Pega aquí tu API key") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row {
                    TextButton(enabled = newKey.isNotBlank(), onClick = {
                        vm.setApiKey(newKey); newKey = ""; editingKey = false; testResult = null
                    }) { Text("Guardar clave") }
                    if (hasKey) TextButton(onClick = { editingKey = false; newKey = "" }) { Text("Cancelar") }
                }
            }

            HorizontalDivider()
            Text("Servicio (cualquiera compatible con OpenAI)", fontWeight = FontWeight.Bold)
            OutlinedTextField(baseUrl, { baseUrl = it }, label = { Text("URL base") }, singleLine = true,
                modifier = Modifier.fillMaxWidth())
            OutlinedTextField(model, { model = it }, label = { Text("Modelo") }, singleLine = true,
                modifier = Modifier.fillMaxWidth())
            OutlinedTextField(language, { language = it }, label = { Text("Idioma (código, ej. es)") }, singleLine = true,
                modifier = Modifier.fillMaxWidth())
            Row {
                TextButton(enabled = changed, onClick = {
                    vm.setTranscriptionConfig(TranscriptionConfig(baseUrl, model, language)); testResult = null
                }) { Text("Guardar servicio") }
                TextButton(onClick = {
                    vm.setTranscriptionConfig(TranscriptionConfig.GROQ); testResult = null
                }) { Text("Usar Groq (por defecto)") }
            }
            OutlinedButton(enabled = hasKey && !testing && !changed, onClick = {
                testing = true; testResult = null
                scope.launch { testResult = vm.testTranscriptionConnection(); testing = false }
            }) { Text(if (testing) "Probando…" else "Probar conexión") }
            testResult?.let { Text(it) }
        }
    }
}

/** Per-class list of authors/concepts that helps the transcription spell them right. */
@Composable
private fun ClassTermsCard(vm: MainViewModel) {
    val names by vm.knownClassNames.collectAsStateWithLifecycle()
    val settings by vm.classSettings.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<String?>(null) }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Términos clave por clase", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
            Text(
                "Autores y conceptos de cada clase (ej.: Vygotsky, Luria, Bronfenbrenner). " +
                    "Ayudan a que la transcripción los escriba bien. Toca una clase para editar.",
                style = MaterialTheme.typography.bodySmall,
            )
            if (names.isEmpty()) Text("Todavía no hay clases.")
            names.forEach { name ->
                val terms = settings[name]?.keyTerms.orEmpty()
                Column(Modifier.fillMaxWidth().clickable { editing = name }.padding(vertical = 6.dp)) {
                    Text(name, fontWeight = FontWeight.Bold)
                    Text(terms.ifBlank { "Sin términos (toca para agregar)" }, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }

    editing?.let { name ->
        val current = settings[name] ?: ClassSettings(name)
        var terms by remember(name) { mutableStateOf(current.keyTerms) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(name) },
            text = {
                Column {
                    OutlinedTextField(
                        value = terms,
                        onValueChange = { terms = it },
                        label = { Text("Términos separados por comas") },
                        placeholder = { Text("Vygotsky, Luria, zona de desarrollo próximo") },
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    val budget = TranscriptionClient.MAX_INTRO_CHARS - "Clase universitaria de psicología: $name. Términos: .".length
                    Text(
                        "${terms.length} / $budget caracteres (el servicio solo lee un texto corto).",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (terms.length > budget) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { vm.saveClassSettings(current.copy(keyTerms = terms.trim())); editing = null }) { Text("Guardar") }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Cancelar") } },
        )
    }
}

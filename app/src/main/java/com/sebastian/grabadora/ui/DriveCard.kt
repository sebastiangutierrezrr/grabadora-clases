package com.sebastian.grabadora.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.android.gms.auth.api.identity.Identity
import com.sebastian.grabadora.drive.DriveAuth
import kotlinx.coroutines.launch

/** Connect Google Drive + "upload only on Wi-Fi" switch. */
@Composable
fun DriveCard(vm: MainViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val connected by vm.settings.driveConnected.collectAsStateWithLifecycle()
    val email by vm.settings.driveEmail.collectAsStateWithLifecycle()
    val wifiOnly by vm.settings.wifiOnly.collectAsStateWithLifecycle()
    var error by remember { mutableStateOf<String?>(null) }

    // Google's consent screen comes back here.
    val consentLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        try {
            val result = Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(res.data)
            error = null
            vm.onDriveAuthorized(result.accessToken)
        } catch (e: Exception) {
            error = "No se dio permiso a Google Drive. (${e.message})"
        }
    }

    fun connect() {
        scope.launch {
            try {
                val result = DriveAuth.authorize(context)
                val pending = result.pendingIntent
                if (result.hasResolution() && pending != null) {
                    consentLauncher.launch(IntentSenderRequest.Builder(pending.intentSender).build())
                } else {
                    error = null
                    vm.onDriveAuthorized(result.accessToken)
                }
            } catch (e: Exception) {
                error = "No se pudo conectar: ${e.message}"
            }
        }
    }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text("Google Drive", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
            if (connected) {
                Text("Conectado${email?.let { ": $it" } ?: ""}")
                Text("Las grabaciones se suben a Mi unidad › Clases › [clase].", style = MaterialTheme.typography.bodySmall)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Subir solo con Wi-Fi", Modifier.weight(1f))
                    Switch(checked = wifiOnly, onCheckedChange = { vm.setWifiOnly(it) })
                }
                Row {
                    TextButton(onClick = ::connect) { Text("Volver a conectar") }
                    TextButton(onClick = { vm.disconnectDrive() }) { Text("Desconectar") }
                }
            } else {
                Text("Conecta tu cuenta de Google para subir las grabaciones automáticamente.")
                TextButton(onClick = ::connect) { Text("Conectar Google Drive") }
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

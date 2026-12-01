package de.olidoh.pictresor.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.olidoh.pictresor.sync.SyncKind
import de.olidoh.pictresor.sync.WebDavConfig

/** Ist ein Sync-Ziel verbunden (bei OneDrive: und die Anmeldung noch gültig)? */
@Composable
fun AppViewModel.syncConnected(): Boolean {
    val oneDriveSignedIn by signedIn.collectAsStateWithLifecycle()
    val kind = syncKind
    return kind != null && (kind != SyncKind.ONEDRIVE || oneDriveSignedIn)
}

/** Auswahl des Sync-Ziels: OneDrive, Google Drive, Nextcloud oder Synology NAS. */
@Composable
fun SyncTargetButtons(vm: AppViewModel, onSignIn: () -> Unit, onGoogle: () -> Unit, prefix: String) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        OutlinedButton(onClick = onSignIn, enabled = !vm.busy && vm.hasClientId(), modifier = Modifier.fillMaxWidth()) {
            Text("$prefix OneDrive")
        }
        OutlinedButton(onClick = onGoogle, enabled = !vm.busy, modifier = Modifier.fillMaxWidth()) {
            Text("$prefix Google Drive")
        }
        OutlinedButton(onClick = { vm.webDavForm = SyncKind.NEXTCLOUD }, enabled = !vm.busy, modifier = Modifier.fillMaxWidth()) {
            Text("$prefix Nextcloud")
        }
        OutlinedButton(onClick = { vm.webDavForm = SyncKind.SYNOLOGY }, enabled = !vm.busy, modifier = Modifier.fillMaxWidth()) {
            Text("$prefix Synology NAS")
        }
    }
    WebDavDialog(vm)
}

/** Formular für Nextcloud bzw. Synology NAS (WebDAV). */
@Composable
private fun WebDavDialog(vm: AppViewModel) {
    val kind = vm.webDavForm ?: return
    val saved = remember(kind) { vm.savedWebDavConfig(kind) }
    var server by remember(kind) { mutableStateOf(saved.server) }
    var user by remember(kind) { mutableStateOf(saved.user) }
    var password by remember(kind) { mutableStateOf("") }
    var folder by remember(kind) { mutableStateOf(saved.folder) }
    val connect = { vm.connectWebDav(WebDavConfig(kind, server, user, folder), password) }

    AlertDialog(
        onDismissRequest = { if (!vm.busy) vm.webDavForm = null },
        title = { Text("Mit ${kind.label} verbinden") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    when (kind) {
                        SyncKind.NEXTCLOUD ->
                            "Adresse deiner Nextcloud, z. B. https://cloud.example.de. Am besten ein eigenes App-Passwort " +
                                "anlegen (Nextcloud › Einstellungen › Sicherheit › Neues App-Passwort)."
                        else ->
                            "Auf der NAS das Paket „WebDAV Server“ installieren und HTTPS einschalten (Port 5006). " +
                                "Adresse z. B. https://nas.example.de:5006. Von unterwegs muss die NAS über diese Adresse " +
                                "erreichbar sein (DDNS mit Portfreigabe oder VPN); QuickConnect reicht dafür nicht."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    server, { server = it }, label = { Text("Server-Adresse") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    user, { user = it }, label = { Text("Benutzername") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth(),
                )
                PasswordField(password, { password = it }, if (kind == SyncKind.NEXTCLOUD) "App-Passwort" else "Passwort")
                OutlinedTextField(
                    folder, { folder = it }, label = { Text("Ordner") }, singleLine = true,
                    supportingText = {
                        Text(
                            if (kind == SyncKind.SYNOLOGY) "Gemeinsamer Ordner und Unterordner, z. B. home/PicTresor"
                            else "Wird angelegt, falls er fehlt",
                        )
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "Gespeichert werden nur verschlüsselte Dateien. Das Passwort für den Server bleibt verschlüsselt auf diesem Gerät.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (vm.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        confirmButton = { TextButton(onClick = connect, enabled = !vm.busy) { Text("Verbinden") } },
        dismissButton = { TextButton(onClick = { vm.webDavForm = null }, enabled = !vm.busy) { Text("Abbrechen") } },
    )
}

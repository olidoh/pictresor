package de.olidoh.pictresor.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.olidoh.pictresor.BuildConfig
import de.olidoh.pictresor.diag.Diag
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.platform.LocalContext

@Composable
fun SettingsScreen(vm: AppViewModel, activity: FragmentActivity, onSignIn: () -> Unit) {
    BackHandler { vm.screen = Screen.Home }
    val signedIn by vm.signedIn.collectAsStateWithLifecycle()
    var bioOn by remember { mutableStateOf(vm.bioEnabled()) }
    // Nach dem Fingerabdruck-Dialog den tatsächlichen Stand übernehmen
    LaunchedEffect(vm.message) { bioOn = vm.bioEnabled() }

    Scaffold(
        topBar = {
            TresorTopBar(
                title = { Text("Einstellungen") },
                navigationIcon = {
                    IconButton(onClick = { vm.screen = Screen.Home }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Zurück")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Section("OneDrive") {
                when {
                    !vm.hasClientId() -> Text(
                        "In dieser Version ist keine Microsoft-Client-ID hinterlegt. " +
                            "Sie wird beim Bauen über die GitHub-Variable MS_CLIENT_ID gesetzt.",
                    )
                    signedIn -> {
                        Text("Verbunden" + (vm.accountName?.let { " als $it" } ?: ""))
                        Text(
                            "Letzte Synchronisierung: ${vm.lastSyncText()}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Button(onClick = { vm.requestSync(manual = true) }, enabled = !vm.syncing) { Text("Jetzt synchronisieren") }
                            OutlinedButton(onClick = { vm.signOut() }) { Text("Abmelden") }
                        }
                        if (vm.syncing) LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    else -> {
                        Text("Nicht verbunden. Die Bilder liegen nur auf diesem Gerät.")
                        Button(onClick = onSignIn, enabled = !vm.busy) { Text("Mit OneDrive verbinden") }
                    }
                }
                Text(
                    "Gespeichert wird im Ordner OneDrive › Apps › pictresor – nur verschlüsselt. " +
                        "Microsoft und andere Personen mit Zugriff auf dein OneDrive sehen keine Bilder.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Section("Entsperren") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Mit Fingerabdruck oder Gesicht")
                        if (!vm.bioAvailable()) {
                            Text(
                                "Auf diesem Gerät ist keine sichere Biometrie eingerichtet.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Switch(
                        checked = bioOn,
                        enabled = vm.bioAvailable(),
                        onCheckedChange = { on -> bioOn = on; vm.setBio(activity, on) },
                    )
                }
                Text(
                    "Die App sperrt sich automatisch, wenn sie länger als 30 Sekunden im Hintergrund ist.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Section("Passwort ändern") { ChangePassword(vm) }

            Section("Diagnose") { DiagnoseSection() }

            Text(
                "PicTresor ${BuildConfig.VERSION_NAME}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ChangePassword(vm: AppViewModel) {
    var old by remember { mutableStateOf("") }
    var new by remember { mutableStateOf("") }
    var new2 by remember { mutableStateOf("") }
    PasswordField(old, { old = it }, "Bisheriges Passwort")
    PasswordField(new, { new = it }, "Neues Passwort (mind. 8 Zeichen)")
    PasswordField(new2, { new2 = it }, "Neues Passwort wiederholen", imeAction = ImeAction.Done)
    Text(
        "Das neue Passwort gilt nach der nächsten Synchronisierung auch auf deinen anderen Geräten.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Button(
        onClick = { vm.changePassword(old, new, new2) { old = ""; new = ""; new2 = "" } },
        enabled = !vm.busy && old.isNotEmpty() && new.isNotEmpty(),
    ) { Text("Passwort ändern") }
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            content()
        }
    }
}

@Composable
private fun DiagnoseSection() {
    val context = LocalContext.current
    var text by remember { mutableStateOf(Diag.read().takeLast(6000)) }
    Text(
        "Protokoll der letzten Ereignisse (ohne Bilder und Passwörter) – hilft bei der Fehlersuche.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedButton(onClick = {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("PicTresor Diagnose", Diag.read()))
        }) { Text("Kopieren") }
        OutlinedButton(onClick = { text = Diag.read().takeLast(6000) }) { Text("Aktualisieren") }
        OutlinedButton(onClick = { Diag.clear(); text = "" }) { Text("Leeren") }
    }
    SelectionContainer {
        Text(text.ifBlank { "(leer)" }, style = MaterialTheme.typography.bodySmall)
    }
}

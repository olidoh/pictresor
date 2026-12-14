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
import de.olidoh.pictresor.BuildConfig
import de.olidoh.pictresor.sync.SyncKind

@Composable
fun SettingsScreen(vm: AppViewModel, activity: FragmentActivity, onSignIn: () -> Unit) {
    BackHandler { vm.screen = Screen.Home }
    val connected = vm.syncConnected()
    var bioOn by remember { mutableStateOf(vm.bioEnabled()) }
    // Nach dem Fingerabdruck-Dialog den tatsächlichen Stand übernehmen
    var weakAllowed by remember { mutableStateOf(vm.bioWeakAllowed()) }
    var confirmWeak by remember { mutableStateOf(false) }
    LaunchedEffect(vm.message) { bioOn = vm.bioEnabled(); weakAllowed = vm.bioWeakAllowed() }

    if (confirmWeak) {
        AlertDialog(
            onDismissRequest = { confirmWeak = false },
            title = { Text("Gesichtserkennung erlauben?") },
            text = {
                Text(
                    "Die Gesichtserkennung dieses Geräts gilt bei Android als weniger sicher. " +
                        "Sie kann unter Umständen mit einem Foto oder einer ähnlich aussehenden Person überlistet werden.\n\n" +
                        "Außerdem ist der Tresorschlüssel dann nicht mehr fest an die Biometrie gebunden: " +
                        "Wer Vollzugriff auf das entsperrte Gerät hat (z. B. per Root), könnte den Tresor ohne Passwort öffnen.\n\n" +
                        "Nur einschalten, wenn dir der Komfort wichtiger ist als dieser Schutz."
                )
            },
            confirmButton = {
                TextButton(onClick = { confirmWeak = false; vm.setBioWeakAllowed(true) }) { Text("Trotzdem erlauben") }
            },
            dismissButton = { TextButton(onClick = { confirmWeak = false }) { Text("Abbrechen") } },
        )
    }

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
            Section("Synchronisierung") {
                val kind = vm.syncKind
                when {
                    connected && kind != null -> {
                        Text("Verbunden mit ${kind.label}" + (vm.accountName?.let { " ($it)" } ?: ""))
                        Text(
                            "Letzte Synchronisierung: ${vm.lastSyncText()}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Button(onClick = { vm.requestSync(manual = true) }, enabled = !vm.syncing) { Text("Jetzt synchronisieren") }
                            OutlinedButton(onClick = { vm.disconnect() }) { Text("Trennen") }
                        }
                        if (vm.syncing) LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text(
                            when (kind) {
                                SyncKind.ONEDRIVE -> "Gespeichert wird im Ordner OneDrive › Apps › pictresor"
                                else -> "Gespeichert wird im Ordner „${vm.savedWebDavConfig(kind).folder}“"
                            } + " – nur verschlüsselt. Ohne dein App-Passwort sieht dort niemand die Bilder. " +
                                "Ohne Internet funktioniert die App ganz normal; abgeglichen wird, sobald wieder Netz da ist.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    kind == SyncKind.ONEDRIVE -> {
                        Text("Die OneDrive-Anmeldung ist abgelaufen.")
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Button(onClick = onSignIn, enabled = !vm.busy && vm.hasClientId()) { Text("Neu anmelden") }
                            OutlinedButton(onClick = { vm.disconnect() }) { Text("Trennen") }
                        }
                    }
                    else -> {
                        Text("Nicht verbunden. Die Bilder liegen nur auf diesem Gerät.")
                        Text(
                            "Wähle, wo der Tresor verschlüsselt gespiegelt werden soll. Beim ersten Abgleich wird er " +
                                "vollständig dorthin hochgeladen; zum Umziehen einfach trennen und ein anderes Ziel verbinden.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        SyncTargetButtons(vm, onSignIn, "Verbinden mit")
                    }
                }
            }

            Section("Entsperren") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(if (weakAllowed && vm.bioWeakOnly()) "Mit Gesicht" else "Mit Fingerabdruck")
                        val bioReason = vm.bioUnavailableReason()
                        if (bioReason != null) {
                            Text(
                                bioReason,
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
                if (vm.bioWeakOnly() || weakAllowed) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Gesichtserkennung erlauben")
                            Text(
                                "Weniger sicher als ein Fingerabdruck. Nur für Geräte ohne Fingerabdrucksensor gedacht.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        Switch(
                            checked = weakAllowed,
                            onCheckedChange = { on ->
                                if (on) confirmWeak = true
                                else { weakAllowed = false; vm.setBioWeakAllowed(false) }
                            },
                        )
                    }
                }
                Text(
                    "Die App sperrt sich automatisch, wenn sie länger als 30 Sekunden im Hintergrund ist.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Section("Rubriken") {
                Text("Rubriken anlegen, umbenennen, löschen und sortieren.")
                OutlinedButton(onClick = { vm.screen = Screen.Categories }) { Text("Rubriken verwalten") }
            }
            Section("Passwort ändern") { ChangePassword(vm) }

            Section("Über PicTresor") {
                Text(
                    "Version ${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})" +
                        if (BuildConfig.DEBUG) " – Testversion" else "",
                )
                Text(
                    "Verschlüsselter Tresor für Fotos persönlicher Dokumente. Quelloffen (Apache 2.0): " +
                        "github.com/olidoh/pictresor\nPaket: ${BuildConfig.APPLICATION_ID}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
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

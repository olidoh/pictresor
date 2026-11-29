package de.olidoh.pictresor.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.flow.first
import de.olidoh.pictresor.R

@Composable
fun PasswordField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    imeAction: ImeAction = ImeAction.Next,
    onDone: () -> Unit = {},
) {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = imeAction),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        trailingIcon = {
            IconButton(onClick = { visible = !visible }) {
                Icon(
                    if (visible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                    contentDescription = if (visible) "Passwort verbergen" else "Passwort anzeigen",
                )
            }
        },
        modifier = modifier.fillMaxWidth(),
    )
}

@Composable
private fun AppLogo() {
    Image(
        painter = painterResource(R.drawable.ic_logo),
        contentDescription = null,
        modifier = Modifier.size(112.dp),
    )
}

@Composable
fun SetupScreen(vm: AppViewModel, onSignIn: () -> Unit) {
    var pw by rememberSaveable { mutableStateOf("") }
    var pw2 by rememberSaveable { mutableStateOf("") }
    Scaffold(topBar = { TresorTopBar(title = { Text("PicTresor einrichten") }) }) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AppLogo()
            Text(
                "Deine Bilder (z. B. Kreditkarte, Ausweis, Versichertenkarte) werden verschlüsselt auf dem Gerät " +
                    "und in deinem OneDrive gespeichert. Ohne Passwort kann sie niemand ansehen.",
                textAlign = TextAlign.Center,
            )
            PasswordField(pw, { pw = it }, "App-Passwort (mind. 8 Zeichen)")
            PasswordField(pw2, { pw2 = it }, "Passwort wiederholen", imeAction = ImeAction.Done, onDone = { vm.createVault(pw, pw2) })
            Text(
                "Wichtig: Das Passwort kann nicht zurückgesetzt werden. Wer es vergisst, verliert den Zugriff auf alle Bilder.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center,
            )
            Button(onClick = { vm.createVault(pw, pw2) }, enabled = !vm.busy, modifier = Modifier.fillMaxWidth()) {
                Text("Neuen Tresor anlegen")
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Text("Schon auf einem anderen Gerät eingerichtet?", style = MaterialTheme.typography.titleSmall)
            OutlinedButton(
                onClick = onSignIn,
                enabled = !vm.busy && vm.hasClientId(),
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Aus OneDrive wiederherstellen") }
            if (!vm.hasClientId()) {
                Text(
                    "OneDrive ist in dieser Version nicht eingerichtet (Client-ID fehlt).",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (vm.busy) CircularProgressIndicator()
        }
    }
}

@Composable
fun LockScreen(vm: AppViewModel, activity: FragmentActivity) {
    var pw by remember { mutableStateOf("") }
    val bio = vm.bioEnabled()
    val lifecycleOwner = LocalLifecycleOwner.current
    // Fingerabdruck erst anbieten, wenn die App wirklich im Vordergrund ist (nicht während der Microsoft-Anmeldung)
    LaunchedEffect(bio) {
        if (!bio) return@LaunchedEffect
        lifecycleOwner.lifecycle.currentStateFlow.first { it.isAtLeast(Lifecycle.State.RESUMED) }
        if (!vm.signInPending) vm.unlockWithBio(activity)
    }
    Scaffold(topBar = { TresorTopBar(title = { Text("PicTresor") }) }) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Spacer(Modifier.height(24.dp))
            AppLogo()
            Text("Tresor gesperrt", style = MaterialTheme.typography.headlineSmall)
            PasswordField(pw, { pw = it }, "Passwort", imeAction = ImeAction.Done, onDone = { vm.unlockWithPassword(pw) })
            Button(onClick = { vm.unlockWithPassword(pw) }, enabled = !vm.busy, modifier = Modifier.fillMaxWidth()) {
                Text("Entsperren")
            }
            if (bio) {
                FilledTonalButton(onClick = { vm.unlockWithBio(activity) }, enabled = !vm.busy, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.Fingerprint, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Mit Fingerabdruck entsperren")
                }
            }
            if (vm.busy) CircularProgressIndicator()
        }
    }
}

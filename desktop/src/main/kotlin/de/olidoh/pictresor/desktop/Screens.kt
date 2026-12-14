package de.olidoh.pictresor.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.focusable
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.olidoh.pictresor.data.Categories
import de.olidoh.pictresor.data.Doc
import de.olidoh.pictresor.sync.SyncKind
import de.olidoh.pictresor.sync.WebDavConfig
import java.awt.FileDialog
import java.awt.Frame
import java.io.File

// ---------------- Bausteine ----------------

@Composable
fun PasswordField(value: String, onValueChange: (String) -> Unit, label: String, onDone: (() -> Unit)? = null) {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(imeAction = if (onDone != null) ImeAction.Done else ImeAction.Next),
        keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
        trailingIcon = {
            IconButton(onClick = { visible = !visible }) {
                Icon(if (visible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility, contentDescription = "Passwort anzeigen")
            }
        },
        modifier = Modifier.fillMaxWidth().onEnter(onDone),
    )
}

/** Enter in einem Feld löst [action] aus (auf dem Desktop gibt es keine Bildschirmtastatur-Aktion). */
private fun Modifier.onEnter(action: (() -> Unit)?): Modifier =
    if (action == null) this else onKeyEvent {
        if (it.type == KeyEventType.KeyUp && (it.key == Key.Enter || it.key == Key.NumPadEnter)) { action(); true } else false
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Bar(title: String, onBack: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {}) {
    TopAppBar(
        title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        navigationIcon = {
            if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Zurück") }
        },
        actions = actions,
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.primary,
            titleContentColor = MaterialTheme.colorScheme.onPrimary,
            navigationIconContentColor = MaterialTheme.colorScheme.onPrimary,
            actionIconContentColor = MaterialTheme.colorScheme.onPrimary,
        ),
    )
}

@Composable
private fun Centered(content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 440.dp).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

@Composable
private fun Logo() = Image(painterResource("icon.png"), contentDescription = null, modifier = Modifier.size(112.dp))

@Composable
private fun Hint(text: String) = Text(
    text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
)

@Composable
private fun PageImage(state: AppState, pageId: String, modifier: Modifier, crop: Boolean) {
    val bmp by produceState<ImageBitmap?>(null, pageId) { value = state.page(pageId) }
    Box(modifier, contentAlignment = Alignment.Center) {
        val b = bmp
        if (b != null) Image(b, contentDescription = null, contentScale = if (crop) ContentScale.Crop else ContentScale.Fit, modifier = Modifier.fillMaxSize())
        else Icon(Icons.Filled.CloudDownload, contentDescription = "Noch nicht geladen", tint = MaterialTheme.colorScheme.outline)
    }
}

// ---------------- Einrichten / Entsperren ----------------

@Composable
fun SetupScreen(state: AppState) {
    var pw by remember { mutableStateOf("") }
    var pw2 by remember { mutableStateOf("") }
    Scaffold(topBar = { Bar("PicTresor einrichten") }) { padding ->
        Box(Modifier.padding(padding)) {
            Centered {
                Logo()
                Text(
                    "Deine Bilder (z. B. Kreditkarte, Ausweis, Versichertenkarte) werden verschlüsselt auf diesem PC und auf Wunsch " +
                        "in OneDrive, Nextcloud oder auf deiner Synology NAS gespeichert.",
                    textAlign = TextAlign.Center,
                )
                Text("Schon auf dem Handy eingerichtet?", style = MaterialTheme.typography.titleSmall)
                Hint("Dann dasselbe Sync-Ziel wählen und danach mit dem bisherigen App-Passwort entsperren.")
                SyncTargetButtons(state, "Wiederherstellen aus")
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                Text("Oder neu anfangen", style = MaterialTheme.typography.titleSmall)
                PasswordField(pw, { pw = it }, "App-Passwort (mind. 8 Zeichen)")
                PasswordField(pw2, { pw2 = it }, "Passwort wiederholen") { state.createVault(pw, pw2) }
                Text(
                    "Wichtig: Das Passwort kann nicht zurückgesetzt werden.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
                )
                Button(onClick = { state.createVault(pw, pw2) }, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) {
                    Text("Neuen Tresor anlegen")
                }
                if (state.busy) CircularProgressIndicator()
            }
        }
    }
}

@Composable
fun LockScreen(state: AppState) {
    var pw by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Scaffold(topBar = { Bar("PicTresor") }) { padding ->
        Box(Modifier.padding(padding)) {
            Centered {
                Spacer(Modifier.height(24.dp))
                Logo()
                Text("Tresor gesperrt", style = MaterialTheme.typography.headlineSmall)
                Box(Modifier.focusRequester(focus)) {
                    PasswordField(pw, { pw = it }, "Passwort") { state.unlock(pw) }
                }
                Button(onClick = { state.unlock(pw) }, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) { Text("Entsperren") }
                if (state.busy) CircularProgressIndicator()
            }
        }
    }
}

// ---------------- Startseite ----------------

@Composable
fun HomeScreen(state: AppState) {
    val connected = state.syncConnected()
    Scaffold(
        topBar = {
            Bar("PicTresor") {
                if (connected) {
                    IconButton(onClick = { state.requestSync(manual = true) }, enabled = !state.syncing) {
                        Icon(Icons.Filled.Sync, contentDescription = "Synchronisieren")
                    }
                }
                IconButton(onClick = { state.lock() }) { Icon(Icons.Filled.Lock, contentDescription = "Sperren") }
                IconButton(onClick = { state.screen = Screen.Settings }) { Icon(Icons.Filled.Settings, contentDescription = "Einstellungen") }
            }
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { state.screen = Screen.Edit(null) },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("Neues Dokument") },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (state.syncing) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (!connected) {
                Card(
                    Modifier.fillMaxWidth().padding(12.dp).clickable { state.screen = Screen.Settings },
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                ) {
                    Text(
                        "Noch nicht synchronisiert – die Bilder liegen nur auf diesem PC. Klicken, um ein Sync-Ziel zu verbinden.",
                        Modifier.padding(12.dp),
                    )
                }
            }
            OutlinedTextField(
                state.searchQuery, { state.searchQuery = it },
                placeholder = { Text("Suchen nach Titel oder Rubrik") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (state.searchQuery.isNotEmpty()) IconButton(onClick = { state.searchQuery = "" }) {
                        Icon(Icons.Filled.Close, contentDescription = "Suche löschen")
                    }
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            )
            val used = state.docs.flatMap { Categories.of(it) }.toSet()
            val chips = state.categories.filter { it in used } + (if ("" in used) listOf("") else emptyList())
            LazyRow(
                contentPadding = PaddingValues(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item { FilterChip(state.categoryFilter == null, { state.categoryFilter = null }, label = { Text("Alle") }) }
                items(chips) { c ->
                    FilterChip(state.categoryFilter == c, { state.categoryFilter = c }, label = { Text(Categories.label(c)) })
                }
            }
            val visible = state.visibleDocs()
            if (state.docs.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                    Text("Noch keine Dokumente.\nKlicke auf „Neues Dokument“ und wähle Bilder oder eine PDF aus.", textAlign = TextAlign.Center)
                }
            } else {
                LazyVerticalGrid(
                    GridCells.Adaptive(220.dp),
                    contentPadding = PaddingValues(12.dp, 12.dp, 12.dp, 96.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(visible, key = { it.id }) { DocCard(state, it) }
                }
            }
        }
    }
}

@Composable
private fun DocCard(state: AppState, doc: Doc) {
    Card(Modifier.fillMaxWidth().clickable { state.screen = Screen.View(doc.id) }) {
        val first = doc.pages.firstOrNull()
        if (first != null) {
            PageImage(state, first, Modifier.fillMaxWidth().aspectRatio(1.586f).clip(MaterialTheme.shapes.medium), crop = true)
        } else {
            Box(Modifier.fillMaxWidth().aspectRatio(1.586f).background(MaterialTheme.colorScheme.surfaceVariant))
        }
        Column(Modifier.padding(10.dp)) {
            Text(doc.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                (if (doc.categories.isEmpty()) Categories.NONE_LABEL else doc.categories.joinToString(", ")) +
                    " · ${doc.pages.size} " + if (doc.pages.size == 1) "Seite" else "Seiten",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

// ---------------- Anzeige ----------------

@Composable
fun ViewScreen(state: AppState, docId: String, startPage: Int) {
    val doc = state.doc(docId) ?: run { state.screen = Screen.Home; return }
    var page by remember(docId) { mutableStateOf(startPage.coerceIn(0, (doc.pages.size - 1).coerceAtLeast(0))) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Scaffold(
        topBar = {
            Bar(doc.title, onBack = { state.screen = Screen.Home }) {
                IconButton(onClick = { state.screen = Screen.Edit(docId) }) { Icon(Icons.Filled.Edit, contentDescription = "Bearbeiten") }
            }
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().focusRequester(focus).focusable().onKeyEvent {
                if (it.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (it.key) {
                    Key.DirectionRight, Key.PageDown -> { if (page < doc.pages.size - 1) page++; true }
                    Key.DirectionLeft, Key.PageUp -> { if (page > 0) page--; true }
                    Key.Escape -> { state.screen = Screen.Home; true }
                    else -> false
                }
            },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (doc.pages.isEmpty()) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { Text("Dieses Dokument hat keine Seiten.") }
            } else {
                Row(Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { page-- }, enabled = page > 0) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Vorherige Seite")
                    }
                    PageImage(state, doc.pages[page], Modifier.weight(1f).fillMaxHeight().padding(12.dp), crop = false)
                    IconButton(onClick = { page++ }, enabled = page < doc.pages.size - 1) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Nächste Seite")
                    }
                }
                Text(pageLabel(doc, page), Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

private fun pageLabel(doc: Doc, i: Int): String = when {
    doc.pages.size == 2 -> if (i == 0) "Vorderseite" else "Rückseite"
    else -> "Seite ${i + 1} von ${doc.pages.size}"
}

// ---------------- Bearbeiten ----------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditScreen(state: AppState, docId: String?) {
    val original = docId?.let { state.doc(it) }
    var title by remember(docId) { mutableStateOf(original?.title.orEmpty()) }
    var cats by remember(docId) { mutableStateOf(original?.categories.orEmpty()) }
    var pages by remember(docId) { mutableStateOf(original?.pages.orEmpty()) }
    val added = remember(docId) { mutableStateListOf<String>() }
    var newCat by remember { mutableStateOf("") }
    var confirmDelete by remember { mutableStateOf(false) }

    val cancel = {
        state.discardPages(added)
        state.screen = if (docId != null) Screen.View(docId) else Screen.Home
    }
    val save = { state.saveDoc(docId, title, cats, pages, added) }

    Scaffold(
        topBar = {
            Bar(if (docId == null) "Neues Dokument" else "Bearbeiten", onBack = cancel) {
                if (docId != null) IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Filled.Delete, contentDescription = "Löschen") }
                IconButton(onClick = save, enabled = !state.busy) { Icon(Icons.Filled.Check, contentDescription = "Speichern") }
            }
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(title, { title = it }, label = { Text("Titel") }, singleLine = true, modifier = Modifier.widthIn(max = 600.dp).fillMaxWidth())
            Text("Rubriken", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                (state.categories + cats).distinct().forEach { c ->
                    FilterChip(c in cats, { cats = if (c in cats) cats - c else cats + c }, label = { Text(c) })
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(newCat, { newCat = it.take(Categories.MAX_LENGTH) }, label = { Text("Neue Rubrik") }, singleLine = true)
                OutlinedButton(onClick = {
                    val n = newCat.trim()
                    if (n.isNotEmpty() && !n.equals(Categories.NONE_LABEL, true) && n !in cats) cats = cats + n
                    newCat = ""
                }) { Text("Hinzufügen") }
            }
            HorizontalDivider()
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Seiten", style = MaterialTheme.typography.titleSmall)
                Button(onClick = {
                    val files = chooseFiles()
                    if (files.isNotEmpty()) state.importFiles(files) { ids -> added += ids; pages = pages + ids }
                }, enabled = !state.busy) {
                    Icon(Icons.Filled.AddPhotoAlternate, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Bilder oder PDF hinzufügen")
                }
                if (state.busy) CircularProgressIndicator(Modifier.size(24.dp))
            }
            Hint("Die Bilder werden verkleinert, ohne Metadaten neu gespeichert und verschlüsselt. Die Originaldateien bleiben unverändert.")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                pages.forEachIndexed { i, id ->
                    Card(Modifier.width(220.dp)) {
                        PageImage(state, id, Modifier.fillMaxWidth().aspectRatio(1.586f), crop = false)
                        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("${i + 1}", Modifier.padding(start = 8.dp).weight(1f))
                            IconButton(onClick = {
                                state.rotatePage(id) { newId ->
                                    pages = pages.map { if (it == id) newId else it }
                                    if (added.remove(id)) state.discardPages(listOf(id))
                                    added += newId
                                }
                            }, enabled = !state.busy) {
                                Icon(Icons.Filled.RotateRight, contentDescription = "Drehen")
                            }
                            IconButton(onClick = { pages = pages.toMutableList().apply { add(i - 1, removeAt(i)) } }, enabled = i > 0) {
                                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Nach vorne")
                            }
                            IconButton(onClick = { pages = pages.toMutableList().apply { add(i + 1, removeAt(i)) } }, enabled = i < pages.size - 1) {
                                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Nach hinten")
                            }
                            IconButton(onClick = { pages = pages - id }) { Icon(Icons.Filled.Delete, contentDescription = "Seite entfernen") }
                        }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = save, enabled = !state.busy) { Text("Speichern") }
                OutlinedButton(onClick = cancel) { Text("Abbrechen") }
            }
        }
    }
    if (confirmDelete && docId != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Dokument löschen?") },
            text = { Text("„${original?.title.orEmpty()}“ wird auf diesem PC, im Sync-Ziel und auf deinen anderen Geräten gelöscht.") },
            confirmButton = { TextButton(onClick = { confirmDelete = false; state.discardPages(added); state.deleteDoc(docId) }) { Text("Löschen") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Abbrechen") } },
        )
    }
}

private fun chooseFiles(): List<File> {
    val dialog = FileDialog(null as Frame?, "Bilder oder PDF auswählen", FileDialog.LOAD).apply {
        isMultipleMode = true
        setFilenameFilter { _, name -> name.substringAfterLast('.').lowercase() in setOf("jpg", "jpeg", "png", "bmp", "gif", "pdf") }
        file = "*.jpg;*.jpeg;*.png;*.bmp;*.gif;*.pdf"
        isVisible = true
    }
    return dialog.files.orEmpty().toList()
}

// ---------------- Einstellungen ----------------

@Composable
fun SettingsScreen(state: AppState) {
    Scaffold(topBar = { Bar("Einstellungen", onBack = { state.screen = Screen.Home }) }) { padding ->
        Box(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 640.dp).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Section("Synchronisierung") {
                    val kind = state.syncKind
                    if (kind != null && state.syncConnected()) {
                        Text("Verbunden mit ${kind.label}" + (state.accountName?.let { " ($it)" } ?: ""))
                        Hint("Letzte Synchronisierung: ${state.lastSyncText()}")
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Button(onClick = { state.requestSync(manual = true) }, enabled = !state.syncing) { Text("Jetzt synchronisieren") }
                            OutlinedButton(onClick = { state.disconnect() }) { Text("Trennen") }
                        }
                        if (state.syncing) LinearProgressIndicator(Modifier.fillMaxWidth())
                        Hint(
                            "Gespeichert werden nur verschlüsselte Dateien. Ohne Internet funktioniert die App ganz normal; " +
                                "abgeglichen wird beim nächsten Mal mit Netz (spätestens alle 5 Minuten).",
                        )
                    } else {
                        if (kind != null) {
                            Text("Die Anmeldung bei ${kind.label} ist abgelaufen.")
                            OutlinedButton(onClick = { state.disconnect() }) { Text("Trennen") }
                        } else {
                            Text("Nicht verbunden. Die Bilder liegen nur auf diesem PC.")
                        }
                        Hint("Wähle dasselbe Ziel wie auf dem Handy, dann erscheinen hier dieselben Dokumente.")
                        SyncTargetButtons(state, "Verbinden mit")
                    }
                }
                Section("Passwort ändern") { ChangePassword(state) }
                Section("Sicherheit") {
                    Hint(
                        "PicTresor sperrt sich nach 5 Minuten ohne Eingabe. Das Fenster ist von Bildschirmfotos und " +
                            "Bildschirmfreigaben ausgeschlossen. Daten liegen verschlüsselt unter ${Config.appDir}.",
                    )
                }
                Section("Über PicTresor") {
                    Text("PicTresor für Windows, Version ${Config.version} (Build ${Config.build})")
                    Hint("Verschlüsselter Tresor für Fotos persönlicher Dokumente. Quelloffen (Apache 2.0): github.com/olidoh/pictresor")
                }
            }
        }
    }
}

@Composable
private fun ChangePassword(state: AppState) {
    var old by remember { mutableStateOf("") }
    var new by remember { mutableStateOf("") }
    var new2 by remember { mutableStateOf("") }
    PasswordField(old, { old = it }, "Bisheriges Passwort")
    PasswordField(new, { new = it }, "Neues Passwort (mind. 8 Zeichen)")
    PasswordField(new2, { new2 = it }, "Neues Passwort wiederholen")
    Hint("Das neue Passwort gilt nach der nächsten Synchronisierung auch auf deinen anderen Geräten.")
    Button(
        onClick = { state.changePassword(old, new, new2) { old = ""; new = ""; new2 = "" } },
        enabled = !state.busy && old.isNotEmpty() && new.isNotEmpty(),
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

// ---------------- Sync-Ziel wählen ----------------

@Composable
fun SyncTargetButtons(state: AppState, prefix: String) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        OutlinedButton(onClick = { state.connectOneDrive() }, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) {
            Text("$prefix OneDrive")
        }
        OutlinedButton(onClick = { state.webDavForm = SyncKind.NEXTCLOUD }, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) {
            Text("$prefix Nextcloud")
        }
        OutlinedButton(onClick = { state.webDavForm = SyncKind.SYNOLOGY }, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) {
            Text("$prefix Synology NAS")
        }
        if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    }
    WebDavDialog(state)
}

@Composable
private fun WebDavDialog(state: AppState) {
    val kind = state.webDavForm ?: return
    val saved = remember(kind) { state.savedWebDavConfig(kind) }
    var server by remember(kind) { mutableStateOf(saved.server) }
    var user by remember(kind) { mutableStateOf(saved.user) }
    var password by remember(kind) { mutableStateOf("") }
    var folder by remember(kind) { mutableStateOf(saved.folder) }
    val connect = { state.connectWebDav(WebDavConfig(kind, server, user, folder), password) }
    AlertDialog(
        onDismissRequest = { if (!state.busy) state.webDavForm = null },
        title = { Text("Mit ${kind.label} verbinden") },
        text = {
            Column(Modifier.width(460.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Hint(
                    if (kind == SyncKind.NEXTCLOUD) "Adresse deiner Nextcloud, z. B. https://cloud.example.de. Am besten ein eigenes App-Passwort anlegen."
                    else "Paket „WebDAV Server“ mit HTTPS (Port 5006), Adresse z. B. https://nas.example.de:5006.",
                )
                OutlinedTextField(server, { server = it }, label = { Text("Server-Adresse") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(user, { user = it }, label = { Text("Benutzername") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                PasswordField(password, { password = it }, if (kind == SyncKind.NEXTCLOUD) "App-Passwort" else "Passwort")
                OutlinedTextField(
                    folder, { folder = it }, label = { Text("Ordner") }, singleLine = true, modifier = Modifier.fillMaxWidth().onEnter(connect),
                    supportingText = { Text(if (kind == SyncKind.SYNOLOGY) "Gemeinsamer Ordner und Unterordner, z. B. home/PicTresor" else "Derselbe Ordner wie auf dem Handy") },
                )
                if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        confirmButton = { TextButton(onClick = connect, enabled = !state.busy) { Text("Verbinden") } },
        dismissButton = { TextButton(onClick = { state.webDavForm = null }, enabled = !state.busy) { Text("Abbrechen") } },
    )
}

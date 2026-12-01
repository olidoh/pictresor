package de.olidoh.pictresor.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import de.olidoh.pictresor.data.Categories
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import android.view.OrientationEventListener
import de.olidoh.pictresor.data.ImageUtil
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp

fun pageLabel(index: Int, count: Int): String = when {
    count == 2 && index == 0 -> "Vorderseite"
    count == 2 && index == 1 -> "Rückseite"
    else -> "Bild ${index + 1}"
}

/** Titelvorschläge mit passender Rubrik. */
private val titleSuggestions = listOf(
    "Kreditkarte" to "Kreditkarten",
    "Personalausweis" to "Persönliche Dokumente",
    "Führerschein" to "Persönliche Dokumente",
    "Krankenkassenkarte" to "Versicherung & Gesundheit",
    "EC-Karte" to "Kreditkarten",
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditScreen(vm: AppViewModel, docId: String?) {
    val original = remember(docId) { docId?.let { vm.doc(it) } }
    var title by rememberSaveable(docId) { mutableStateOf(original?.title ?: "") }
    // Mehrere Rubriken möglich: das Dokument erscheint dann in jeder davon (verknüpft, keine Kopie)
    var selected by rememberSaveable(docId) {
        mutableStateOf(original?.categories ?: listOfNotNull(vm.categoryFilter?.takeIf { it.isNotBlank() }))
    }
    var newCategoryDialog by remember { mutableStateOf(false) }
    val categories = (vm.categories + selected).filter { it.isNotBlank() }.distinct()
    fun toggle(c: String) {
        selected = if (c in selected) selected - c else selected + c
    }
    val pages = remember(docId) { mutableStateListOf<String>().apply { addAll(original?.pages.orEmpty()) } }
    val added = remember(docId) { mutableStateListOf<String>() }
    var confirmDelete by remember { mutableStateOf(false) }

    fun cancel() {
        vm.discardPages(added.toList())
        vm.screen = if (docId != null) Screen.View(docId) else Screen.Home
    }
    BackHandler { cancel() }

    val captureUri = remember { vm.newCaptureUri() }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        if (ok) vm.importFile(captureUri, vm.captureOrientation) { ids -> pages += ids; added += ids }
    }
    // Merkt sich, wie das Handy gehalten wird, damit Fotos ohne EXIF-Ausrichtung richtig gedreht werden.
    val context = LocalContext.current
    var deviceOrientation by remember { mutableStateOf<Int?>(null) }
    DisposableEffect(context) {
        val listener = object : OrientationEventListener(context) {
            override fun onOrientationChanged(degrees: Int) {
                ImageUtil.snapOrientation(degrees)?.let { deviceOrientation = it }
            }
        }
        if (listener.canDetectOrientation()) listener.enable()
        onDispose { listener.disable() }
    }
    fun rotate(index: Int, id: String) {
        vm.rotatePage(id) { newId ->
            val i = pages.indexOf(id)
            if (i >= 0) pages[i] = newId else pages.add(index.coerceAtMost(pages.size), newId)
            if (added.remove(id)) vm.discardPages(listOf(id))
            added += newId
        }
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) vm.importFile(uri) { ids -> pages += ids; added += ids }
    }
    // Dateiauswahl für PDF und Bilder (auch aus OneDrive, Downloads usw.)
    val document = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importFile(uri) { ids -> pages += ids; added += ids }
    }

    Scaffold(
        topBar = {
            TresorTopBar(
                title = { Text(if (docId == null) "Neues Dokument" else "Bearbeiten") },
                navigationIcon = {
                    IconButton(onClick = { cancel() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Abbrechen")
                    }
                },
                actions = {
                    if (docId != null) {
                        IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Filled.Delete, contentDescription = "Dokument löschen") }
                    }
                    IconButton(onClick = { vm.saveDoc(docId, title, categories.filter { it in selected }, pages.toList(), added.toList()) }, enabled = !vm.busy) {
                        Icon(Icons.Filled.Check, contentDescription = "Speichern")
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Bezeichnung") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (title.isBlank()) {
                item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        titleSuggestions.take(3).forEach { (s, cat) ->
                            SuggestionChip(
                                onClick = { title = s; if (selected.isEmpty() && cat in vm.categories) selected = listOf(cat) },
                                label = { Text(s) },
                            )
                        }
                    }
                }
            }
            item {
                Column {
                Text("Rubriken", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Mehrere wählbar – das Dokument erscheint dann in jeder dieser Rubriken.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(4.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    categories.forEach { c ->
                        FilterChip(
                            selected = c in selected,
                            onClick = { toggle(c) },
                            label = { Text(c) },
                        )
                    }
                    AssistChip(
                        onClick = { newCategoryDialog = true },
                        label = { Text("Neue Rubrik") },
                        leadingIcon = { Icon(Icons.Filled.Add, contentDescription = null, Modifier.size(18.dp)) },
                    )
                }
                }
            }
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            vm.externalActivity = true
                            vm.captureOrientation = deviceOrientation
                            camera.launch(captureUri)
                        },
                        enabled = !vm.busy,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Filled.PhotoCamera, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Foto")
                    }
                    OutlinedButton(
                        onClick = {
                            vm.externalActivity = true
                            gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                        enabled = !vm.busy,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Filled.PhotoLibrary, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Galerie")
                    }
                    OutlinedButton(
                        onClick = {
                            vm.externalActivity = true
                            document.launch(arrayOf("application/pdf", "image/*"))
                        },
                        enabled = !vm.busy,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Filled.AttachFile, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("PDF")
                    }
                }
            }
            if (vm.busy) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            if (pages.isEmpty()) {
                item {
                    Text(
                        "Füge ein oder mehrere Bilder hinzu, z. B. zuerst die Vorderseite, dann die Rückseite. " +
                            "Bei einer PDF wird jede Seite als eigenes Bild übernommen.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            itemsIndexed(pages, key = { _, id -> id }) { index, id ->
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        PageImage(
                            vm, id, maxPx = 320, contentScale = ContentScale.Crop,
                            modifier = Modifier.size(width = 120.dp, height = 76.dp).clip(MaterialTheme.shapes.small),
                        )
                        Text(pageLabel(index, pages.size), Modifier.weight(1f).padding(horizontal = 12.dp))
                        IconButton(onClick = { rotate(index, id) }, enabled = !vm.busy) {
                            Icon(Icons.Filled.RotateRight, contentDescription = "Drehen")
                        }
                        if (index > 0) {
                            IconButton(onClick = { pages.add(index - 1, pages.removeAt(index)) }) {
                                Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "Nach oben")
                            }
                        }
                        IconButton(onClick = { pages.removeAt(index) }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Bild entfernen")
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(8.dp)) }
            item {
                Text(
                    "Die Bilder werden sofort verschlüsselt. Fotos der Kamera werden nicht in der Galerie gespeichert.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    if (newCategoryDialog) {
        NameDialog(title = "Neue Rubrik", initial = "", confirm = "Übernehmen", onDismiss = { newCategoryDialog = false }) { n ->
            if (n.isNotBlank() && !n.equals(Categories.NONE_LABEL, ignoreCase = true) && n !in selected) selected = selected + n
            newCategoryDialog = false
        }
    }

    if (confirmDelete && docId != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Dokument löschen?") },
            text = { Text("„${original?.title ?: ""}“ wird auf diesem Gerät und im Sync-Ziel gelöscht.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    vm.discardPages(added.toList())
                    vm.deleteDoc(docId)
                }) { Text("Löschen") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Abbrechen") } },
        )
    }
}

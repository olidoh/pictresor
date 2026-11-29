package de.olidoh.pictresor.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp

fun pageLabel(index: Int, count: Int): String = when {
    count == 2 && index == 0 -> "Vorderseite"
    count == 2 && index == 1 -> "Rückseite"
    else -> "Bild ${index + 1}"
}

private val titleSuggestions = listOf("Kreditkarte", "Personalausweis", "Führerschein", "Krankenkassenkarte", "EC-Karte")

@Composable
fun EditScreen(vm: AppViewModel, docId: String?) {
    val original = remember(docId) { docId?.let { vm.doc(it) } }
    var title by rememberSaveable(docId) { mutableStateOf(original?.title ?: "") }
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
        if (ok) vm.importImage(captureUri) { id -> pages += id; added += id }
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) vm.importImage(uri) { id -> pages += id; added += id }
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
                    IconButton(onClick = { vm.saveDoc(docId, title, pages.toList(), added.toList()) }, enabled = !vm.busy) {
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
                        titleSuggestions.take(3).forEach { s ->
                            SuggestionChip(onClick = { title = s }, label = { Text(s) })
                        }
                    }
                }
            }
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(
                        onClick = { vm.externalActivity = true; camera.launch(captureUri) },
                        enabled = !vm.busy,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Filled.PhotoCamera, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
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
                        Spacer(Modifier.width(8.dp))
                        Text("Galerie")
                    }
                }
            }
            if (vm.busy) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            if (pages.isEmpty()) {
                item {
                    Text(
                        "Füge ein oder mehrere Bilder hinzu, z. B. zuerst die Vorderseite, dann die Rückseite.",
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

    if (confirmDelete && docId != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Dokument löschen?") },
            text = { Text("„${original?.title ?: ""}“ wird auf diesem Gerät und in OneDrive gelöscht.") },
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

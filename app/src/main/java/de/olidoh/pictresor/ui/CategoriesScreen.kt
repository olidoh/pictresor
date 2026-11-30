package de.olidoh.pictresor.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import de.olidoh.pictresor.data.Categories
import de.olidoh.pictresor.data.Doc

/** Rubriken verwalten: anlegen, umbenennen, löschen, Reihenfolge ändern. */
@Composable
fun CategoriesScreen(vm: AppViewModel) {
    BackHandler { vm.screen = Screen.Home }
    var renaming by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<String?>(null) }
    var adding by remember { mutableStateOf(false) }
    val names = vm.categories

    Scaffold(
        topBar = {
            TresorTopBar(
                title = { Text("Rubriken") },
                navigationIcon = {
                    IconButton(onClick = { vm.screen = Screen.Home }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Zurück")
                    }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { adding = true },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("Neue Rubrik") },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
            item {
                Text(
                    "Antippen zum Umbenennen. Die Dokumente wandern mit. Ein Dokument kann in mehreren Rubriken " +
                        "stehen: lange auf das Dokument drücken oder beim Bearbeiten mehrere Rubriken wählen.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
            if (vm.busy) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            itemsIndexed(names, key = { _, n -> n }) { index, name ->
                val n = vm.docCount(name)
                ListItem(
                    modifier = Modifier.clickable { renaming = name },
                    headlineContent = { Text(name) },
                    supportingContent = { Text(if (n == 1) "1 Dokument" else "$n Dokumente") },
                    trailingContent = {
                        Row {
                            IconButton(onClick = { vm.moveCategory(name, up = true) }, enabled = index > 0 && !vm.busy) {
                                Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "Nach oben")
                            }
                            IconButton(onClick = { vm.moveCategory(name, up = false) }, enabled = index < names.lastIndex && !vm.busy) {
                                Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Nach unten")
                            }
                            IconButton(onClick = { renaming = name }) {
                                Icon(Icons.Filled.Edit, contentDescription = "Umbenennen")
                            }
                            IconButton(onClick = { deleting = name }) {
                                Icon(Icons.Filled.Delete, contentDescription = "Löschen")
                            }
                        }
                    },
                )
                HorizontalDivider()
            }
        }
    }

    renaming?.let { old ->
        NameDialog(
            title = "Rubrik umbenennen",
            initial = old,
            confirm = "Umbenennen",
            onDismiss = { renaming = null },
        ) { vm.renameCategory(old, it); renaming = null }
    }
    if (adding) {
        NameDialog(title = "Neue Rubrik", initial = "", confirm = "Anlegen", onDismiss = { adding = false }) {
            vm.addCategory(it); adding = false
        }
    }
    deleting?.let { name ->
        val n = vm.docCount(name)
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Rubrik „$name“ löschen?") },
            text = {
                Text(
                    if (n == 0) "Die Rubrik ist leer."
                    else "Die ${if (n == 1) "1 Dokument bleibt" else "$n Dokumente bleiben"} erhalten und " +
                        "verlieren nur diese Zuordnung. Ohne weitere Rubrik stehen sie unter „${Categories.NONE_LABEL}“.",
                )
            },
            confirmButton = { TextButton(onClick = { vm.deleteCategory(name); deleting = null }) { Text("Löschen") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Abbrechen") } },
        )
    }
}

@Composable
fun NameDialog(title: String, initial: String, confirm: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.take(Categories.MAX_LENGTH) },
                label = { Text("Name, z. B. Reisen") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            )
        },
        confirmButton = { TextButton(onClick = { onConfirm(text.trim()) }, enabled = text.isNotBlank()) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
    )
}

/**
 * Dokument verschieben oder zusätzlich verknüpfen: Haken setzen = Dokument erscheint (auch) in dieser Rubrik,
 * Haken entfernen = aus dieser Rubrik herausnehmen. Das Dokument selbst gibt es nur einmal.
 */
@Composable
fun CategoryAssignDialog(vm: AppViewModel, doc: Doc, onDismiss: () -> Unit) {
    val selected = remember(doc.id) { mutableStateListOf<String>().apply { addAll(doc.categories) } }
    var adding by remember { mutableStateOf(false) }
    val names = (vm.categories + selected).distinct()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rubriken für „${doc.title}“") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "Zum Verschieben den alten Haken entfernen und den neuen setzen. Mehrere Haken = das Dokument " +
                        "erscheint in mehreren Rubriken, ohne Kopie.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                names.forEach { name ->
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            if (name in selected) selected.remove(name) else selected.add(name)
                        },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = name in selected, onCheckedChange = null, modifier = Modifier.padding(12.dp))
                        Text(name)
                    }
                }
                TextButton(onClick = { adding = true }) {
                    Icon(Icons.Filled.Add, contentDescription = null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Neue Rubrik")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                // Reihenfolge wie in der Rubrik-Liste
                vm.setDocCategories(doc.id, names.filter { it in selected })
                onDismiss()
            }) { Text("Übernehmen") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
    )
    if (adding) {
        NameDialog(title = "Neue Rubrik", initial = "", confirm = "Übernehmen", onDismiss = { adding = false }) { n ->
            if (n.isNotBlank() && n !in selected && !n.equals(Categories.NONE_LABEL, ignoreCase = true)) selected.add(n.take(Categories.MAX_LENGTH))
            adding = false
        }
    }
}

package de.olidoh.pictresor.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.olidoh.pictresor.data.Categories
import de.olidoh.pictresor.data.Doc
import de.olidoh.pictresor.sync.SyncKind

@Composable
fun HomeScreen(vm: AppViewModel) {
    val connected = vm.syncConnected()
    BackHandler(enabled = vm.searchOpen) { vm.closeSearch() }
    Scaffold(
        topBar = {
            TresorTopBar(
                title = { Text("PicTresor") },
                actions = {
                    IconButton(onClick = { if (vm.searchOpen) vm.closeSearch() else vm.searchOpen = true }) {
                        Icon(Icons.Filled.Search, contentDescription = "Suchen")
                    }
                    IconButton(onClick = { vm.toggleListView() }) {
                        if (vm.listView) Icon(Icons.Filled.GridView, contentDescription = "Kachelansicht")
                        else Icon(Icons.AutoMirrored.Filled.List, contentDescription = "Listenansicht")
                    }
                    if (connected) {
                        IconButton(onClick = { vm.requestSync(manual = true) }, enabled = !vm.syncing) {
                            Icon(Icons.Filled.Sync, contentDescription = "Synchronisieren")
                        }
                    }
                    IconButton(onClick = { vm.lock() }) { Icon(Icons.Filled.Lock, contentDescription = "Sperren") }
                    IconButton(onClick = { vm.screen = Screen.Settings }) {
                        Icon(Icons.Filled.Settings, contentDescription = "Einstellungen")
                    }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { vm.screen = Screen.Edit(null) },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("Neues Dokument") },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (vm.syncing) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (!connected) {
                Card(
                    Modifier.fillMaxWidth().padding(12.dp).clickable { vm.screen = Screen.Settings },
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                ) {
                    Text(
                        if (vm.syncKind == SyncKind.ONEDRIVE) "OneDrive-Anmeldung abgelaufen – tippen zum Neu-Anmelden."
                        else "Noch nicht synchronisiert – die Bilder liegen nur auf diesem Gerät. Tippen, um OneDrive, Google Drive, Nextcloud oder Synology zu verbinden.",
                        Modifier.padding(12.dp),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            if (vm.docs.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                    Text(
                        "Noch keine Dokumente.\nTippe auf „Neues Dokument“ und fotografiere z. B. die Vorder- und Rückseite deiner Kreditkarte.",
                        textAlign = TextAlign.Center,
                    )
                }
            } else {
                DocCollection(vm)
            }
        }
    }
}

/** Rubrik-Filter und Dokumente – als Kacheln oder Liste, bei "Alle" nach Rubriken gruppiert. */
@Composable
private fun DocCollection(vm: AppViewModel) {
    val all = vm.categories
    val used = vm.docs.flatMap { Categories.of(it) }.toSet()
    val chips = all.filter { it in used } + (if ("" in used) listOf("") else emptyList())
    val filter = vm.categoryFilter
    LaunchedEffect(used) { if (filter != null && filter !in used) vm.categoryFilter = null }

    val q = normalize(vm.searchQuery)
    val shown = vm.docs.filter { filter == null || filter in Categories.of(it) }
        .filter { q.isEmpty() || normalize(it.title + " " + it.categories.joinToString(" ")).contains(q) }
    // Ein Dokument in mehreren Rubriken erscheint in jeder dieser Gruppen (verknüpft, nicht kopiert)
    val groups = shown.flatMap { d -> Categories.of(d).map { it to d } }
        .groupBy({ it.first }, { it.second }).toList()
        .sortedBy { (cat, _) -> Categories.order(cat, all) }
    var assignDoc by remember { mutableStateOf<Doc?>(null) }
    // Überschriften nur, wenn es überhaupt Rubriken gibt und nicht gefiltert wird
    val headers = filter == null && used.any { it.isNotEmpty() }

    Column(Modifier.fillMaxSize()) {
        if (vm.searchOpen) SearchField(vm)
        if (chips.size > 1 || used.any { it.isNotEmpty() }) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item {
                    FilterChip(selected = filter == null, onClick = { vm.categoryFilter = null }, label = { Text("Alle (${vm.docs.size})") })
                }
                items(chips) { c ->
                    val n = vm.docs.count { c in Categories.of(it) }
                    FilterChip(
                        selected = filter == c,
                        onClick = { vm.categoryFilter = if (filter == c) null else c },
                        label = { Text("${Categories.label(c)} ($n)") },
                    )
                }
                item {
                    AssistChip(
                        onClick = { vm.screen = Screen.Categories },
                        label = { Text("Rubriken") },
                        leadingIcon = { Icon(Icons.Filled.Edit, contentDescription = null, Modifier.size(18.dp)) },
                    )
                }
            }
        }
        if (shown.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Text("Keine Treffer für „${vm.searchQuery.trim()}“.", textAlign = TextAlign.Center)
            }
        } else if (vm.listView) {
            LazyColumn(
                contentPadding = PaddingValues(bottom = 96.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                groups.forEach { (cat, docs) ->
                    if (headers) item(key = "h_$cat") { GroupHeader(Categories.label(cat), docs.size) }
                    items(docs, key = { "$cat/${it.id}" }) { doc ->
                        DocRow(vm, doc, showCategory = !headers, onLongClick = { assignDoc = doc }) {
                            vm.screen = Screen.View(doc.id)
                        }
                        HorizontalDivider(Modifier.padding(start = 108.dp))
                    }
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(160.dp),
                contentPadding = PaddingValues(12.dp, 4.dp, 12.dp, 96.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                groups.forEach { (cat, docs) ->
                    if (headers) {
                        item(key = "h_$cat", span = { GridItemSpan(maxLineSpan) }) {
                            GroupHeader(Categories.label(cat), docs.size, Modifier.padding(top = 4.dp))
                        }
                    }
                    items(docs, key = { "$cat/${it.id}" }) { doc ->
                        DocTile(vm, doc, onLongClick = { assignDoc = doc }) { vm.screen = Screen.View(doc.id) }
                    }
                }
            }
        }
    }
    assignDoc?.let { d -> CategoryAssignDialog(vm, d, onDismiss = { assignDoc = null }) }
}

/** Groß-/Kleinschreibung, Umlaute und Bindestriche bei der Suche ignorieren ("ec karte" findet "EC-Karte"). */
private fun normalize(text: String): String =
    text.lowercase()
        .replace("ä", "ae").replace("ö", "oe").replace("ü", "ue").replace("ß", "ss")
        .replace(Regex("[^a-z0-9]+"), " ")
        .trim()

@Composable
private fun SearchField(vm: AppViewModel) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    OutlinedTextField(
        value = vm.searchQuery,
        onValueChange = { vm.searchQuery = it },
        placeholder = { Text("Suchen nach Titel oder Rubrik") },
        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
        trailingIcon = {
            IconButton(onClick = { vm.closeSearch() }) { Icon(Icons.Filled.Close, contentDescription = "Suche schließen") }
        },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp).focusRequester(focus),
    )
}

@Composable
private fun GroupHeader(title: String, count: Int, modifier: Modifier = Modifier) {
    Text(
        "$title · $count",
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DocRow(vm: AppViewModel, doc: Doc, showCategory: Boolean, onLongClick: () -> Unit, onClick: () -> Unit) {
    ListItem(
        modifier = Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick),
        leadingContent = {
            Box(
                Modifier.size(width = 76.dp, height = 48.dp).clip(MaterialTheme.shapes.small)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                val first = doc.pages.firstOrNull()
                if (first != null) PageImage(vm, first, maxPx = 240, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                else Icon(Icons.Outlined.Image, contentDescription = null)
            }
        },
        headlineContent = { Text(doc.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            val pages = if (doc.pages.size == 1) "1 Bild" else "${doc.pages.size} Bilder"
            Text(if (showCategory && doc.categories.isNotEmpty()) "${doc.categories.joinToString(", ")} · $pages" else pages)
        },
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DocTile(vm: AppViewModel, doc: Doc, onLongClick: () -> Unit, onClick: () -> Unit) {
    Card(Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLongClick)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(1.586f).clip(MaterialTheme.shapes.medium)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            val first = doc.pages.firstOrNull()
            if (first != null) PageImage(vm, first, maxPx = 480, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else Icon(Icons.Outlined.Image, contentDescription = null)
        }
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text(doc.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                if (doc.pages.size == 1) "1 Bild" else "${doc.pages.size} Bilder",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Entschlüsselt und zeigt eine Seite; zeigt einen Hinweis, wenn sie noch nicht aus dem Sync-Ziel geladen ist. */
@Composable
fun PageImage(
    vm: AppViewModel,
    pageId: String,
    maxPx: Int,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Fit,
) {
    var loaded by remember(pageId) { mutableStateOf(false) }
    val bmp by produceState<android.graphics.Bitmap?>(null, pageId, maxPx, vm.lastSync) {
        value = vm.bitmap(pageId, maxPx)
        loaded = true
    }
    val b = bmp
    when {
        b != null -> Image(b.asImageBitmap(), contentDescription = null, contentScale = contentScale, modifier = modifier)
        !loaded -> Box(modifier, contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(24.dp)) }
        else -> Box(modifier, contentAlignment = Alignment.Center) {
            Text("Noch nicht geladen", style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
        }
    }
}

package de.olidoh.pictresor.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.olidoh.pictresor.data.Categories
import de.olidoh.pictresor.data.Doc

@Composable
fun HomeScreen(vm: AppViewModel) {
    val signedIn by vm.signedIn.collectAsStateWithLifecycle()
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
                    if (signedIn) {
                        IconButton(onClick = { vm.requestSync(manual = true) }, enabled = !vm.syncing) {
                            Icon(Icons.Filled.Sync, contentDescription = "Mit OneDrive synchronisieren")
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
            if (!signedIn && vm.hasClientId()) {
                Card(
                    Modifier.fillMaxWidth().padding(12.dp).clickable { vm.screen = Screen.Settings },
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                ) {
                    Text(
                        "Noch nicht mit OneDrive verbunden – die Bilder liegen nur auf diesem Gerät. Tippen zum Verbinden.",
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
    val all = Categories.all(vm.docs)
    val used = vm.docs.map { it.category.trim() }.toSet()
    val chips = all.filter { it in used } + (if ("" in used) listOf("") else emptyList())
    val filter = vm.categoryFilter
    LaunchedEffect(used) { if (filter != null && filter !in used) vm.categoryFilter = null }

    val q = normalize(vm.searchQuery)
    val shown = vm.docs.filter { filter == null || it.category.trim() == filter }
        .filter { q.isEmpty() || normalize(it.title + " " + it.category).contains(q) }
    val groups = shown.groupBy { it.category.trim() }.toList()
        .sortedBy { (cat, _) -> Categories.order(cat, all) }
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
                    val n = vm.docs.count { it.category.trim() == c }
                    FilterChip(
                        selected = filter == c,
                        onClick = { vm.categoryFilter = if (filter == c) null else c },
                        label = { Text("${Categories.label(c)} ($n)") },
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
                    items(docs, key = { it.id }) { doc ->
                        DocRow(vm, doc, showCategory = !headers) { vm.screen = Screen.View(doc.id) }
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
                    items(docs, key = { it.id }) { doc ->
                        DocTile(vm, doc) { vm.screen = Screen.View(doc.id) }
                    }
                }
            }
        }
    }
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

@Composable
private fun DocRow(vm: AppViewModel, doc: Doc, showCategory: Boolean, onClick: () -> Unit) {
    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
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
            Text(if (showCategory && doc.category.isNotBlank()) "${doc.category} · $pages" else pages)
        },
    )
}

@Composable
private fun DocTile(vm: AppViewModel, doc: Doc, onClick: () -> Unit) {
    Card(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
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

/** Entschlüsselt und zeigt eine Seite; zeigt einen Hinweis, wenn sie noch nicht vom OneDrive geladen ist. */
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

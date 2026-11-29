package de.olidoh.pictresor.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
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
import de.olidoh.pictresor.data.Doc

@Composable
fun HomeScreen(vm: AppViewModel) {
    val signedIn by vm.signedIn.collectAsStateWithLifecycle()
    Scaffold(
        topBar = {
            TresorTopBar(
                title = { Text("PicTresor") },
                actions = {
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
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(160.dp),
                    contentPadding = PaddingValues(12.dp, 12.dp, 12.dp, 96.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(vm.docs, key = { it.id }) { doc ->
                        DocTile(vm, doc) { vm.screen = Screen.View(doc.id) }
                    }
                }
            }
        }
    }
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

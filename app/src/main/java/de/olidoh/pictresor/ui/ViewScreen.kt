package de.olidoh.pictresor.ui

import android.app.Activity
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.filled.AddToHomeScreen
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

@Composable
fun ViewScreen(vm: AppViewModel, docId: String, startPage: Int) {
    val doc = vm.doc(docId)
    BackHandler { vm.screen = Screen.Home }
    if (doc == null) {
        LaunchedEffect(Unit) { vm.screen = Screen.Home }
        return
    }

    // Volle Helligkeit, solange ein Dokument angezeigt wird (z. B. zum Vorzeigen oder Abtippen)
    val activity = LocalContext.current as Activity
    DisposableEffect(Unit) {
        val window = activity.window
        val old = window.attributes.screenBrightness
        window.attributes = window.attributes.apply { screenBrightness = 1f }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            window.attributes = window.attributes.apply { screenBrightness = old }
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    val pagerState = rememberPagerState(initialPage = startPage.coerceIn(0, (doc.pages.size - 1).coerceAtLeast(0))) { doc.pages.size }
    var zoomed by remember { mutableStateOf(false) }
    LaunchedEffect(pagerState.currentPage) { zoomed = false }
    var assign by remember { mutableStateOf(false) }
    if (assign) CategoryAssignDialog(vm, doc, onDismiss = { assign = false })

    Scaffold(
        topBar = {
            TresorTopBar(
                title = { Text(doc.title) },
                navigationIcon = {
                    IconButton(onClick = { vm.screen = Screen.Home }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Zurück")
                    }
                },
                actions = {
                    IconButton(onClick = { assign = true }) {
                        Icon(Icons.AutoMirrored.Filled.DriveFileMove, contentDescription = "Rubriken: verschieben oder verknüpfen")
                    }
                    IconButton(onClick = { vm.pinShortcut(doc) }) {
                        Icon(Icons.Filled.AddToHomeScreen, contentDescription = "Verknüpfung auf dem Startbildschirm")
                    }
                    IconButton(onClick = { vm.screen = Screen.Edit(doc.id) }) {
                        Icon(Icons.Filled.Edit, contentDescription = "Bearbeiten")
                    }
                },
            )
        },
        containerColor = Color.Black,
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize().background(Color.Black)) {
            if (doc.pages.isEmpty()) {
                Text("Keine Bilder", color = Color.White, modifier = Modifier.align(Alignment.Center))
            } else {
                HorizontalPager(
                    state = pagerState,
                    userScrollEnabled = !zoomed,
                    modifier = Modifier.fillMaxSize(),
                ) { index ->
                    ZoomablePage(vm, doc.pages[index], zoomed && pagerState.currentPage == index) { zoomed = it }
                }
                Surface(
                    color = Color.Black.copy(alpha = 0.6f),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp),
                ) {
                    val i = pagerState.currentPage
                    Text(
                        "${pageLabel(i, doc.pages.size)}  ·  ${i + 1} / ${doc.pages.size}",
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
        }
    }
}

/** Doppeltippen vergrößert/verkleinert, im vergrößerten Zustand lässt sich das Bild verschieben. */
@Composable
private fun ZoomablePage(vm: AppViewModel, pageId: String, zoomed: Boolean, onZoom: (Boolean) -> Unit) {
    var offset by remember(pageId) { mutableStateOf(Offset.Zero) }
    LaunchedEffect(zoomed) { if (!zoomed) offset = Offset.Zero }
    val scale = if (zoomed) 2.5f else 1f
    Box(
        Modifier.fillMaxSize()
            .pointerInput(pageId, zoomed) { detectTapGestures(onDoubleTap = { onZoom(!zoomed) }) }
            .then(
                if (zoomed) Modifier.pointerInput("pan$pageId") {
                    detectDragGestures { change, drag -> change.consume(); offset += drag }
                } else Modifier,
            ),
        contentAlignment = Alignment.Center,
    ) {
        PageImage(
            vm, pageId, maxPx = 2400,
            modifier = Modifier.fillMaxSize().graphicsLayer(
                scaleX = scale, scaleY = scale, translationX = offset.x, translationY = offset.y,
            ),
        )
    }
}

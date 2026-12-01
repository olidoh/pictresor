package de.olidoh.pictresor.ui

import android.app.Activity
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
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
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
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

/**
 * Zwei Finger (Pinch) vergrößern und verkleinern, im vergrößerten Zustand lässt sich das Bild
 * mit einem Finger verschieben. Doppeltippen vergrößert an der Tippstelle bzw. setzt zurück.
 * Solange das Bild nicht vergrößert ist, gehen Wischgesten mit einem Finger an den Seiten-Pager.
 */
@Composable
private fun ZoomablePage(vm: AppViewModel, pageId: String, active: Boolean, onZoom: (Boolean) -> Unit) {
    var scale by remember(pageId) { mutableFloatStateOf(1f) }
    var offset by remember(pageId) { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    LaunchedEffect(active) { if (!active) { scale = 1f; offset = Offset.Zero } }

    fun clamp(o: Offset, s: Float): Offset {
        val maxX = (s - 1f) * size.width / 2f
        val maxY = (s - 1f) * size.height / 2f
        return Offset(o.x.coerceIn(-maxX, maxX), o.y.coerceIn(-maxY, maxY))
    }
    fun center() = Offset(size.width / 2f, size.height / 2f)

    Box(
        Modifier.fillMaxSize()
            .onSizeChanged { size = it }
            .pointerInput(pageId) {
                detectTapGestures(onDoubleTap = { pos ->
                    if (scale > 1f) {
                        scale = 1f; offset = Offset.Zero; onZoom(false)
                    } else {
                        val target = 2.5f
                        offset = clamp((pos - center()) * (1f - target), target)
                        scale = target; onZoom(true)
                    }
                })
            }
            .pointerInput(pageId) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val fingers = event.changes.count { it.pressed }
                        if (fingers >= 2 || scale > 1f) {
                            val zoom = event.calculateZoom()
                            val pan = event.calculatePan()
                            val centroid = event.calculateCentroid(useCurrent = true)
                            val newScale = (scale * zoom).coerceIn(1f, 5f)
                            val k = newScale / scale
                            val rel = if (centroid.isSpecified) centroid - center() else Offset.Zero
                            offset = clamp(rel * (1f - k) + offset * k + pan, newScale)
                            scale = newScale
                            if (scale <= 1f) offset = Offset.Zero
                            onZoom(scale > 1f)
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                    if (scale < 1.05f) { scale = 1f; offset = Offset.Zero; onZoom(false) }
                }
            },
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

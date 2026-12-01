package de.olidoh.pictresor.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import kotlinx.coroutines.delay
import java.awt.AWTEvent
import java.awt.Toolkit
import java.util.concurrent.atomic.AtomicLong

private val LightColors = lightColorScheme(
    primary = Color(0xFF960019),
    primaryContainer = Color(0xFFFFDAD7),
    onPrimaryContainer = Color(0xFF410006),
    secondary = Color(0xFF775653),
    secondaryContainer = Color(0xFFFFDAD7),
    onSecondaryContainer = Color(0xFF2C1513),
    background = Color(0xFFFFF8F7),
    surface = Color(0xFFFFF8F7),
    surfaceVariant = Color(0xFFF0DEDC),
    onSurfaceVariant = Color(0xFF534341),
    surfaceContainerLow = Color(0xFFFFF0EE),
    surfaceContainer = Color(0xFFFCEAE8),
    surfaceContainerHigh = Color(0xFFF6E4E2),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFFFB3AD),
    onPrimary = Color(0xFF680010),
    primaryContainer = Color(0xFF5C0010),
    onPrimaryContainer = Color(0xFFFFDAD7),
    secondaryContainer = Color(0xFF5D3F3C),
    onSecondaryContainer = Color(0xFFFFDAD7),
    background = Color(0xFF1A1110),
    surface = Color(0xFF1A1110),
    surfaceVariant = Color(0xFF3D3231),
    onSurfaceVariant = Color(0xFFD8C2BF),
)

/** Sperrt den Tresor nach so langer Zeit ohne Maus- oder Tastatureingabe. */
private const val IDLE_LOCK_MS = 5 * 60_000L

fun main() {
    val lastInput = AtomicLong(System.currentTimeMillis())
    Toolkit.getDefaultToolkit().addAWTEventListener(
        { lastInput.set(System.currentTimeMillis()) },
        AWTEvent.MOUSE_EVENT_MASK or AWTEvent.MOUSE_MOTION_EVENT_MASK or AWTEvent.KEY_EVENT_MASK or AWTEvent.MOUSE_WHEEL_EVENT_MASK,
    )
    val state = AppState()
    application {
        Window(
            onCloseRequest = ::exitApplication,
            title = "PicTresor",
            icon = painterResource("icon.png"),
            state = rememberWindowState(size = DpSize(1100.dp, 780.dp)),
        ) {
            LaunchedEffect(Unit) { ScreenshotGuard.apply(window) }
            LaunchedEffect(Unit) {
                while (true) {
                    delay(15_000)
                    if (state.isUnlocked && System.currentTimeMillis() - lastInput.get() > IDLE_LOCK_MS) state.lock()
                }
            }
            PicTresorTheme { Root(state) }
        }
    }
}

@Composable
fun PicTresorTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors, content = content)
}

@Composable
private fun Root(state: AppState) {
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(state.message) {
        val m = state.message ?: return@LaunchedEffect
        snackbar.showSnackbar(m)
        state.message = null
    }
    Box(Modifier.fillMaxSize()) {
        when (val s = state.screen) {
            Screen.Setup -> SetupScreen(state)
            Screen.Lock -> LockScreen(state)
            Screen.Home -> HomeScreen(state)
            is Screen.Edit -> EditScreen(state, s.docId)
            is Screen.View -> ViewScreen(state, s.docId, s.page)
            Screen.Settings -> SettingsScreen(state)
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp))
    }
}

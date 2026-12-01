package de.olidoh.pictresor.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity

@Composable
fun PicTresorRoot(vm: AppViewModel, activity: FragmentActivity, onSignIn: () -> Unit, onGoogle: () -> Unit) {
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(vm.message) {
        val m = vm.message ?: return@LaunchedEffect
        snackbar.showSnackbar(m)
        vm.message = null
    }
    Box(Modifier.fillMaxSize()) {
        when (val s = vm.screen) {
            Screen.Setup -> SetupScreen(vm, onSignIn, onGoogle)
            Screen.Lock -> LockScreen(vm, activity)
            Screen.Home -> HomeScreen(vm)
            is Screen.Edit -> EditScreen(vm, s.docId)
            is Screen.View -> ViewScreen(vm, s.docId, s.page)
            Screen.Settings -> SettingsScreen(vm, activity, onSignIn, onGoogle)
            Screen.Categories -> CategoriesScreen(vm)
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 80.dp))
    }
}

package de.olidoh.pictresor

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.fragment.app.FragmentActivity
import de.olidoh.pictresor.diag.Diag
import de.olidoh.pictresor.ui.AppViewModel
import de.olidoh.pictresor.ui.PicTresorRoot
import de.olidoh.pictresor.ui.PicTresorTheme

class MainActivity : FragmentActivity() {
    private val vm: AppViewModel by viewModels()
    private var stoppedAt = 0L

    private val signIn = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        Diag.log("Anmeldung: Ergebnis resultCode=${result.resultCode}, Daten=${result.data?.extras?.keySet()?.joinToString()}")
        vm.onSignInResult(result.data)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Diag.log("MainActivity.onCreate (wiederhergestellt=${savedInstanceState != null}, Bildschirm=${vm.screen::class.simpleName})")
        // Keine Screenshots, keine Vorschau in der App-Übersicht
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        enableEdgeToEdge()
        handleIntent(intent)
        setContent {
            PicTresorTheme {
                PicTresorRoot(vm, this) { startSignIn() }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        Diag.log("MainActivity.onNewIntent action=${intent.action} data=${intent.data?.scheme}")
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        intent?.getStringExtra(EXTRA_DOC_ID)?.let { vm.openFromShortcut(it) }
    }

    private fun startSignIn() {
        if (!vm.hasClientId()) {
            vm.message = "OneDrive ist in dieser Version nicht eingerichtet (Client-ID fehlt)."
            return
        }
        Diag.log("Anmeldung: Browser wird geöffnet")
        signIn.launch(vm.signInIntent())
    }

    override fun onStop() {
        super.onStop()
        Diag.log("MainActivity.onStop (Anmeldung läuft=${vm.signInPending})")
        stoppedAt = SystemClock.elapsedRealtime()
    }

    override fun onStart() {
        super.onStart()
        Diag.log("MainActivity.onStart (Anmeldung läuft=${vm.signInPending}, extern=${vm.externalActivity})")
        if (stoppedAt == 0L || vm.signInPending) return
        val away = SystemClock.elapsedRealtime() - stoppedAt
        // Für Kamera, Galerie und Microsoft-Anmeldung mehr Zeit lassen
        val limit = if (vm.externalActivity) EXTERNAL_LIMIT_MS else LOCK_AFTER_MS
        vm.externalActivity = false
        if (away > limit) { Diag.log("Automatisch gesperrt nach ${away / 1000}s"); vm.lock() }
    }

    override fun onDestroy() {
        Diag.log("MainActivity.onDestroy (beendet=$isFinishing, Konfigurationswechsel=$isChangingConfigurations)")
        super.onDestroy()
    }

    companion object {
        const val EXTRA_DOC_ID = "docId"
        private const val LOCK_AFTER_MS = 30_000L
        private const val EXTERNAL_LIMIT_MS = 5 * 60_000L
    }
}

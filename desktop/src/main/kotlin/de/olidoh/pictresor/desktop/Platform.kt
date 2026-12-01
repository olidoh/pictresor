package de.olidoh.pictresor.desktop

import com.sun.jna.Native
import com.sun.jna.platform.win32.Crypt32Util
import com.sun.jna.platform.win32.WinDef
import com.sun.jna.win32.StdCallLibrary
import com.sun.jna.win32.W32APIOptions
import java.awt.Window
import java.io.File
import java.util.Base64
import java.util.Properties

/** Build-Konfiguration (Version, Client-IDs) und Ablageorte. */
object Config {
    private val props = Properties().apply {
        Config::class.java.getResourceAsStream("/pictresor.properties")?.use { load(it) }
    }
    val version: String = props.getProperty("version", "dev")
    val msClientId: String = props.getProperty("msClientId", "")
    val googleClientId: String = props.getProperty("googleClientId", "")
    val googleClientSecret: String = props.getProperty("googleClientSecret", "")

    val isWindows = System.getProperty("os.name").orEmpty().startsWith("Windows")

    /** %APPDATA%\PicTresor (Windows), sonst ~/.pictresor. */
    val appDir: File = (System.getenv("APPDATA")?.takeIf { isWindows }?.let { File(it, "PicTresor") }
        ?: File(System.getProperty("user.home"), ".pictresor")).apply { mkdirs() }
}

/**
 * Schützt kleine Geheimnisse (Server-Passwort, Anmelde-Token) mit der Windows-Datenschutz-API (DPAPI):
 * nur dasselbe Windows-Konto auf diesem Rechner kann sie wieder lesen.
 */
object Protect {
    fun seal(value: String): String {
        val bytes = value.toByteArray()
        return if (Config.isWindows) "dpapi:" + b64(Crypt32Util.cryptProtectData(bytes))
        else "plain:" + b64(bytes) // nur für Entwicklung unter Linux/macOS
    }

    fun open(sealed: String?): String? = runCatching {
        when {
            sealed == null -> null
            sealed.startsWith("dpapi:") -> String(Crypt32Util.cryptUnprotectData(unb64(sealed.removePrefix("dpapi:"))))
            sealed.startsWith("plain:") -> String(unb64(sealed.removePrefix("plain:")))
            else -> null
        }
    }.getOrNull()

    private fun b64(b: ByteArray) = Base64.getEncoder().encodeToString(b)
    private fun unb64(s: String) = Base64.getDecoder().decode(s)
}

/** Schließt das Fenster von Bildschirmfotos und Bildschirmfreigaben aus (Windows 10 2004 und neuer). */
object ScreenshotGuard {
    private interface User32Ext : StdCallLibrary {
        fun SetWindowDisplayAffinity(hWnd: WinDef.HWND, affinity: Int): Boolean
    }

    private const val WDA_EXCLUDEFROMCAPTURE = 0x11

    fun apply(window: Window) {
        if (!Config.isWindows) return
        runCatching {
            val user32 = Native.load("user32", User32Ext::class.java, W32APIOptions.DEFAULT_OPTIONS)
            val hwnd = WinDef.HWND(Native.getWindowPointer(window))
            user32.SetWindowDisplayAffinity(hwnd, WDA_EXCLUDEFROMCAPTURE)
        }
    }
}

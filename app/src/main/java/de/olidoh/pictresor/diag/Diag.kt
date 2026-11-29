package de.olidoh.pictresor.diag

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Kleines Diagnose-Protokoll (nur auf dem Gerät, ohne Bilder oder Passwörter):
 * App-Start, Aktivitäts-Ereignisse, Anmeldeschritte und Abstürze. Anzeige unter Einstellungen › Diagnose.
 */
object Diag {
    private lateinit var file: File
    private val fmt = SimpleDateFormat("dd.MM. HH:mm:ss.SSS", Locale.GERMANY)

    fun init(context: Context) {
        file = File(context.filesDir, "diagnose.log")
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching { log("ABSTURZ in ${t.name}: ${e.stackTraceToString().take(3000)}") }
            previous?.uncaughtException(t, e)
        }
        log("--- App-Prozess gestartet ---")
    }

    @Synchronized
    fun log(line: String) {
        if (!::file.isInitialized) return
        runCatching {
            val lines = (if (file.exists()) file.readLines() else emptyList()).takeLast(150)
            file.writeText((lines + "${fmt.format(Date())}  $line").joinToString("\n") + "\n")
        }
    }

    fun read(): String = if (::file.isInitialized && file.exists()) file.readText() else ""

    fun clear() {
        if (::file.isInitialized) file.delete()
    }
}

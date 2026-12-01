package de.olidoh.pictresor.desktop

import de.olidoh.pictresor.sync.SyncKind
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/** Einstellungen der Windows-App (settings.json); Geheimnisse liegen darin nur mit [Protect] verschlüsselt. */
@Serializable
data class DesktopSettings(
    val kind: SyncKind? = null,
    val account: String? = null,
    val server: String = "",
    val user: String = "",
    val folder: String = "",
    /** WebDAV-Passwort bzw. Refresh-Token von Microsoft/Google, mit [Protect] verschlüsselt. */
    val secret: String? = null,
    val lastSync: Long = 0L,
) {
    companion object {
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = true }
        private val file = File(Config.appDir, "settings.json")

        fun load(): DesktopSettings =
            runCatching { json.decodeFromString<DesktopSettings>(file.readText()) }.getOrDefault(DesktopSettings())

        fun save(s: DesktopSettings) {
            val tmp = File(file.parentFile, "settings.json.tmp")
            tmp.writeText(json.encodeToString(s))
            if (!tmp.renameTo(file)) {
                file.delete()
                tmp.renameTo(file)
            }
        }
    }
}

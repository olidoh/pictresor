package de.olidoh.pictresor.sync

import kotlinx.coroutines.delay
import java.io.IOException

/** Fehler eines Sync-Ziels mit HTTP-Statuscode. */
class RemoteException(val code: Int, message: String) : IOException(message)

data class RemoteFile(val name: String, val modified: Long)

/** Wo der verschlüsselte Tresor gespiegelt wird. */
enum class SyncKind(val label: String) {
    ONEDRIVE("OneDrive"),
    GOOGLE_DRIVE("Google Drive"),
    NEXTCLOUD("Nextcloud"),
    SYNOLOGY("Synology NAS"),
}

/**
 * Ein Sync-Ziel: ein Ordner, in dem nur verschlüsselte Dateien liegen (vault.json, index.enc, img/<id>.enc).
 * Pfade sind relativ zu diesem Ordner.
 */
interface RemoteStore {
    val kind: SyncKind

    /** Inhalt einer Datei oder null, wenn es sie nicht gibt. */
    suspend fun read(path: String): ByteArray?

    suspend fun write(path: String, bytes: ByteArray)

    /** Löscht eine Datei; fehlt sie schon, ist das kein Fehler. */
    suspend fun delete(path: String)

    /** Dateien in einem Unterordner (leer, wenn der Ordner fehlt). */
    suspend fun list(folder: String): List<RemoteFile>
}

/** Wiederholt bei Netzaussetzern, Drosselung und Serverfehlern mit wachsender Wartezeit (1, 2, 4 Sekunden). */
suspend fun <T> retrying(block: suspend () -> T): T {
    var wait = 1000L
    repeat(3) {
        try {
            return block()
        } catch (e: RemoteException) {
            if (e.code != 429 && e.code < 500) throw e
        } catch (e: javax.net.ssl.SSLException) {
            throw e // Zertifikatsfehler werden durch Wiederholen nicht besser
        } catch (e: IOException) {
            // Netzwerkfehler: kurz warten und erneut versuchen
        }
        delay(wait)
        wait *= 2
    }
    return block()
}

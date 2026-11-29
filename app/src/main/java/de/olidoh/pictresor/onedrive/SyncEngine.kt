package de.olidoh.pictresor.onedrive

import de.olidoh.pictresor.data.Doc
import de.olidoh.pictresor.data.Header
import de.olidoh.pictresor.data.Vault
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

class OtherVaultException :
    IOException("In OneDrive liegt bereits ein anderer Tresor. Zum Übernehmen PicTresor neu installieren und beim Einrichten „Aus OneDrive wiederherstellen“ wählen.")

data class SyncResult(val uploaded: Int, val downloaded: Int, val passwordChanged: Boolean)

/**
 * Zwei-Wege-Abgleich zwischen dem lokalen Tresor und OneDrive/Apps/pictresor.
 * In OneDrive liegen nur verschlüsselte Dateien; der Abgleich arbeitet je Dokument
 * nach dem Prinzip "neueste Änderung gewinnt", Löschungen werden als Markierung übertragen.
 */
class SyncEngine(private val vault: Vault, private val graph: GraphClient) {

    suspend fun run(): SyncResult = withContext(Dispatchers.IO) {
        // 1. Kopf (Passwort): neuerer Stand gewinnt
        var passwordChanged = false
        val local = vault.header()
        val remoteHeaderBytes = graph.read(HEADER)
        if (remoteHeaderBytes == null) {
            graph.write(HEADER, local.toBytes())
        } else {
            val remote = Header.parse(remoteHeaderBytes)
            if (remote.vaultId != local.vaultId) throw OtherVaultException()
            if (remote.updatedAt > local.updatedAt) {
                vault.importHeader(remoteHeaderBytes)
                passwordChanged = true
            } else if (remote.updatedAt < local.updatedAt) {
                graph.write(HEADER, local.toBytes())
            }
        }

        // 2. Inhaltsverzeichnis zusammenführen
        val remoteDocs = graph.read(INDEX)?.let { vault.decodeIndex(it) } ?: emptyList()
        val merged = merge(vault.loadIndex(), remoteDocs)
        vault.saveIndex(merged)
        val referenced = merged.filterNot { it.deleted }.flatMap { it.pages }.toSet()

        // 3. Bilder abgleichen (erst Bilder, dann das Verzeichnis hochladen)
        val remoteFiles = graph.list(IMG_DIR)
            .filter { it.name.endsWith(".enc") }
            .associate { it.name.removeSuffix(".enc") to it.modified }
        val localFiles = vault.localPages()
        var up = 0
        var down = 0
        for (id in referenced) {
            if (id in localFiles && id !in remoteFiles) {
                vault.rawPage(id)?.let { graph.write(pagePath(id), it); up++ }
            } else if (id !in localFiles && id in remoteFiles) {
                graph.read(pagePath(id))?.let { vault.putRawPage(id, it); down++ }
            }
        }
        graph.write(INDEX, vault.indexBytes())

        // 4. Aufräumen: nicht mehr verwendete Bilder (mit Sicherheitsabstand, damit nichts
        //    gelöscht wird, was ein anderes Gerät gerade hochlädt)
        val now = System.currentTimeMillis()
        localFiles.forEach { (id, modified) ->
            if (id !in referenced && now - modified > HOUR) vault.deletePage(id)
        }
        remoteFiles.forEach { (id, modified) ->
            if (id !in referenced && Vault.ID_REGEX.matches(id) && now - modified > DAY) graph.delete(pagePath(id))
        }
        SyncResult(up, down, passwordChanged)
    }

    companion object {
        const val HEADER = "vault.json"
        const val INDEX = "index.enc"
        private const val IMG_DIR = "img"
        private const val HOUR = 60 * 60 * 1000L
        private const val DAY = 24 * HOUR
        private fun pagePath(id: String) = "$IMG_DIR/$id.enc"

        fun merge(a: List<Doc>, b: List<Doc>): List<Doc> =
            (a + b).groupBy { it.id }.map { (_, versions) -> versions.maxBy { it.updatedAt } }
    }
}

package de.olidoh.pictresor.sync

import de.olidoh.pictresor.data.Doc
import de.olidoh.pictresor.data.Header
import de.olidoh.pictresor.data.Index
import de.olidoh.pictresor.data.Vault
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

class OtherVaultException(label: String) :
    IOException("In $label liegt bereits ein anderer Tresor. Zum Übernehmen PicTresor neu installieren und beim Einrichten „Aus $label wiederherstellen“ wählen.")

data class SyncResult(val uploaded: Int, val downloaded: Int, val passwordChanged: Boolean)

/**
 * Zwei-Wege-Abgleich zwischen dem lokalen Tresor und einem Sync-Ziel (OneDrive, Nextcloud, Synology NAS).
 * Im Ziel liegen nur verschlüsselte Dateien; der Abgleich arbeitet je Dokument
 * nach dem Prinzip "neueste Änderung gewinnt", Löschungen werden als Markierung übertragen.
 */
class SyncEngine(private val vault: Vault) {

    suspend fun run(store: RemoteStore): SyncResult = withContext(Dispatchers.IO) {
        // 1. Kopf (Passwort): neuerer Stand gewinnt
        var passwordChanged = false
        val local = vault.header()
        val remoteHeaderBytes = store.read(HEADER)
        if (remoteHeaderBytes == null) {
            store.write(HEADER, local.toBytes())
        } else {
            val remote = Header.parse(remoteHeaderBytes)
            if (remote.vaultId != local.vaultId) throw OtherVaultException(store.kind.label)
            if (remote.updatedAt > local.updatedAt) {
                vault.importHeader(remoteHeaderBytes)
                passwordChanged = true
            } else if (remote.updatedAt < local.updatedAt) {
                store.write(HEADER, local.toBytes())
            }
        }

        // 2. Inhaltsverzeichnis zusammenführen
        val remoteIndex = store.read(INDEX)?.let { vault.decode(it) } ?: Index()
        val localIndex = vault.load()
        val mergedIndex = Index(
            docs = merge(localIndex.docs, remoteIndex.docs),
            rubrics = listOfNotNull(localIndex.rubrics, remoteIndex.rubrics).maxByOrNull { it.updatedAt },
        )
        vault.save(mergedIndex)
        val merged = mergedIndex.docs
        val referenced = merged.filterNot { it.deleted }.flatMap { it.pages }.toSet()

        // 3. Bilder abgleichen (erst Bilder, dann das Verzeichnis hochladen)
        val remoteFiles = store.list(IMG_DIR)
            .filter { it.name.endsWith(".enc") }
            .associate { it.name.removeSuffix(".enc") to it.modified }
        val localFiles = vault.localPages()
        var up = 0
        var down = 0
        for (id in referenced) {
            if (id in localFiles && id !in remoteFiles) {
                vault.rawPage(id)?.let { store.write(pagePath(id), it); up++ }
            } else if (id !in localFiles && id in remoteFiles) {
                store.read(pagePath(id))?.let { vault.putRawPage(id, it); down++ }
            }
        }
        store.write(INDEX, vault.indexBytes())

        // 4. Aufräumen: nicht mehr verwendete Bilder (mit Sicherheitsabstand, damit nichts
        //    gelöscht wird, was ein anderes Gerät gerade hochlädt)
        val now = System.currentTimeMillis()
        localFiles.forEach { (id, modified) ->
            if (id !in referenced && now - modified > HOUR) vault.deletePage(id)
        }
        remoteFiles.forEach { (id, modified) ->
            if (id !in referenced && Vault.ID_REGEX.matches(id) && now - modified > DAY) store.delete(pagePath(id))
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

        /**
         * Neueste Änderung je Dokument gewinnt. Bei gleichem Zeitstempel gewinnt die Fassung mit mehr Rubriken,
         * weil ältere App-Versionen beim Weiterreichen die zusätzlichen Rubriken nicht kennen.
         */
        fun merge(a: List<Doc>, b: List<Doc>): List<Doc> =
            (a + b).groupBy { it.id }.map { (_, versions) ->
                versions.maxWith(compareBy<Doc>({ it.updatedAt }, { it.categories.size }))
            }
    }
}

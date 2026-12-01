package de.olidoh.pictresor

import de.olidoh.pictresor.data.Doc
import de.olidoh.pictresor.data.Vault
import de.olidoh.pictresor.sync.RemoteFile
import de.olidoh.pictresor.sync.RemoteStore
import de.olidoh.pictresor.sync.SyncEngine
import de.olidoh.pictresor.sync.SyncKind
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Sync-Ziel im Speicher. */
private class MemoryStore : RemoteStore {
    override val kind = SyncKind.NEXTCLOUD
    val files = mutableMapOf<String, ByteArray>()
    override suspend fun read(path: String) = files[path]
    override suspend fun write(path: String, bytes: ByteArray) { files[path] = bytes }
    override suspend fun delete(path: String) { files.remove(path) }
    override suspend fun list(folder: String) = files.keys.filter { it.startsWith("$folder/") }
        .map { RemoteFile(it.removePrefix("$folder/"), 0L) }
}

class SyncEngineTest {
    private fun tempVault() = Vault(Files.createTempDirectory("vault").toFile())

    @Test
    fun zweiGeraeteGleichenAb() = runBlocking {
        val store = MemoryStore()
        val a = tempVault().apply { create("geheim123".toCharArray()) }
        val page = a.addPage(byteArrayOf(1, 2, 3))
        a.saveIndex(listOf(Doc(id = "d1", title = "Ausweis", pages = listOf(page), updatedAt = 1)))
        SyncEngine(a).run(store)

        // Neues Gerät: Kopf übernehmen, entsperren, abgleichen
        val b = tempVault()
        b.importHeader(store.files.getValue(SyncEngine.HEADER))
        b.unlock("geheim123".toCharArray())
        val result = SyncEngine(b).run(store)
        assertEquals(1, result.downloaded)
        assertEquals("Ausweis", b.loadIndex().single().title)
        assertContentEquals(byteArrayOf(1, 2, 3), b.readPage(page))
    }

    @Test
    fun falschesPasswortWirdAbgelehnt() {
        val v = tempVault().apply { create("geheim123".toCharArray()); lock() }
        assertFailsWith<java.security.GeneralSecurityException> { v.unlock("falsch".toCharArray()) }
    }
}

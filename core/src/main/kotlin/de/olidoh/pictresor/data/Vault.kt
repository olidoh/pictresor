package de.olidoh.pictresor.data

import de.olidoh.pictresor.crypto.Crypto
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.util.Base64
import java.util.UUID
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

/** Ein Dokument, z. B. "Kreditkarte" mit Vorder- und Rückseite. */
@Serializable
data class Doc(
    val id: String,
    val title: String,
    val pages: List<String> = emptyList(),
    /**
     * Erste Rubrik, nur noch für ältere App-Versionen (bis 0.1.x mit nur einer Rubrik je Dokument).
     * Wird beim Speichern automatisch aus [categories] gesetzt.
     */
    val category: String = "",
    /** Rubriken, in denen das Dokument erscheint (verknüpft, kein Duplikat); leer = ohne Rubrik. */
    val categories: List<String> = emptyList(),
    val updatedAt: Long,
    /** Gelöschte Dokumente bleiben als Markierung erhalten, damit die Löschung auf andere Geräte synchronisiert wird. */
    val deleted: Boolean = false,
)

/** Ältere Daten (nur [Doc.category]) auf die Liste [Doc.categories] umstellen und bereinigen. */
fun Doc.normalized(): Doc {
    val cats = (categories.ifEmpty { listOf(category) }).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    return copy(categories = cats, category = cats.firstOrNull().orEmpty())
}

/** Eigene Reihenfolge und Namen der Rubriken; [updatedAt] entscheidet beim Abgleich zwischen Geräten. */
@Serializable
data class Rubrics(val names: List<String>, val updatedAt: Long)

/** Inhaltsverzeichnis: Dokumente und (ab Rubriken-Verwaltung) die gespeicherte Rubrik-Liste. */
@Serializable
data class Index(val docs: List<Doc> = emptyList(), val rubrics: Rubrics? = null)

/** Unverschlüsselter Kopf des Tresors (vault.json): enthält nur den mit dem Passwort verschlüsselten Datenschlüssel. */
@Serializable
data class Header(
    val format: Int = 1,
    val vaultId: String,
    val kdf: String = "PBKDF2WithHmacSHA256",
    val iterations: Int,
    val salt: String,
    val wrappedKey: String,
    val updatedAt: Long,
) {
    fun unwrap(password: CharArray): ByteArray {
        val kek = Crypto.deriveKey(password, b64d(salt), iterations)
        return Crypto.decrypt(kek, b64d(wrappedKey), "dek:$vaultId")
    }

    fun toBytes(): ByteArray = json.encodeToString(this).toByteArray()

    companion object {
        const val ITERATIONS = 310_000

        fun wrap(vaultId: String, dataKey: ByteArray, password: CharArray): Header {
            val salt = Crypto.randomBytes(16)
            val kek = Crypto.deriveKey(password, salt, ITERATIONS)
            return Header(
                vaultId = vaultId,
                iterations = ITERATIONS,
                salt = b64e(salt),
                wrappedKey = b64e(Crypto.encrypt(kek, dataKey, "dek:$vaultId")),
                updatedAt = System.currentTimeMillis(),
            )
        }

        fun parse(bytes: ByteArray): Header = json.decodeFromString(String(bytes))
    }
}

private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
private fun b64e(b: ByteArray) = Base64.getEncoder().encodeToString(b)
private fun b64d(s: String) = Base64.getMimeDecoder().decode(s)

/**
 * Lokaler, verschlüsselter Speicher im privaten App-Verzeichnis [dir] (Android: filesDir/vault, Windows: %APPDATA%\\PicTresor\\vault):
 *   vault/vault.json        Kopf mit verschlüsseltem Datenschlüssel
 *   vault/index.enc         verschlüsseltes Inhaltsverzeichnis (Titel, Seiten)
 *   vault/img/<id>.enc      verschlüsselte Bilder (JPEG)
 * Dieselbe Struktur liegt nach dem Synchronisieren im Sync-Ziel (z. B. OneDrive › Apps › pictresor).
 */
class Vault(private val dir: File) {
    init {
        dir.mkdirs()
    }

    private val imgDir = File(dir, "img").apply { mkdirs() }
    private val headerFile = File(dir, "vault.json")
    private val indexFile = File(dir, "index.enc")

    @Volatile
    private var key: SecretKey? = null

    val isUnlocked: Boolean get() = key != null

    fun exists(): Boolean = headerFile.exists()

    fun header(): Header = Header.parse(headerFile.readBytes())

    private fun requireKey(): SecretKey = key ?: throw IllegalStateException("Tresor ist gesperrt")

    fun create(password: CharArray) {
        val dataKey = Crypto.randomBytes(32)
        writeAtomic(headerFile, Header.wrap(UUID.randomUUID().toString(), dataKey, password).toBytes())
        key = SecretKeySpec(dataKey, "AES")
        dataKey.fill(0)
        save(Index())
    }

    /** Übernimmt einen Tresor-Kopf aus OneDrive (Wiederherstellung auf neuem Gerät oder neues Passwort). */
    fun importHeader(bytes: ByteArray) {
        Header.parse(bytes) // prüft das Format
        writeAtomic(headerFile, bytes)
    }

    /** Wirft GeneralSecurityException bei falschem Passwort. */
    fun unlock(password: CharArray) {
        val dataKey = header().unwrap(password)
        key = SecretKeySpec(dataKey, "AES")
        dataKey.fill(0)
    }

    /** Entsperren mit dem (per Fingerabdruck freigegebenen) Datenschlüssel; prüft ihn am Inhaltsverzeichnis. */
    fun unlockWithKey(dataKey: ByteArray) {
        val k = SecretKeySpec(dataKey, "AES")
        if (indexFile.exists()) Crypto.decrypt(k, indexFile.readBytes(), AAD_INDEX)
        key = k
    }

    fun dataKeyBytes(): ByteArray = requireKey().encoded

    fun lock() {
        key = null
    }

    fun changePassword(old: CharArray, new: CharArray) {
        val h = header()
        val dataKey = h.unwrap(old)
        try {
            writeAtomic(headerFile, Header.wrap(h.vaultId, dataKey, new).toBytes())
        } finally {
            dataKey.fill(0)
        }
    }

    // ---- Inhaltsverzeichnis ----

    fun load(): Index = if (!indexFile.exists()) Index() else decode(indexFile.readBytes())

    fun save(index: Index) = writeAtomic(indexFile, encode(index))

    fun loadIndex(): List<Doc> = load().docs

    /** Speichert die Dokumente und behält die gespeicherte Rubrik-Liste. */
    fun saveIndex(docs: List<Doc>) = save(load().copy(docs = docs))

    fun indexBytes(): ByteArray = indexFile.readBytes()

    fun decode(bytes: ByteArray): Index {
        val index = json.decodeFromString<Index>(String(Crypto.decrypt(requireKey(), bytes, AAD_INDEX)))
        return index.copy(docs = index.docs.map { it.normalized() })
    }

    private fun encode(index: Index): ByteArray {
        val clean = index.copy(docs = index.docs.map { it.normalized() })
        return Crypto.encrypt(requireKey(), json.encodeToString(clean).toByteArray(), AAD_INDEX)
    }

    // ---- Seiten (Bilder) ----

    fun addPage(jpeg: ByteArray): String {
        val id = UUID.randomUUID().toString()
        writeAtomic(pageFile(id), Crypto.encrypt(requireKey(), jpeg, aadPage(id)))
        return id
    }

    /** Entschlüsseltes JPEG oder null, wenn die Seite (noch) nicht auf dem Gerät liegt. */
    fun readPage(id: String): ByteArray? {
        val f = pageFile(id)
        if (!f.exists()) return null
        return Crypto.decrypt(requireKey(), f.readBytes(), aadPage(id))
    }

    fun rawPage(id: String): ByteArray? = pageFile(id).takeIf { it.exists() }?.readBytes()

    /** Speichert eine verschlüsselte Seite aus OneDrive, nachdem geprüft wurde, dass sie zum Tresor passt. */
    fun putRawPage(id: String, bytes: ByteArray) {
        Crypto.decrypt(requireKey(), bytes, aadPage(id))
        writeAtomic(pageFile(id), bytes)
    }

    fun deletePage(id: String) {
        pageFile(id).delete()
    }

    /** Seiten-ID → letzte Änderung (ms). */
    fun localPages(): Map<String, Long> =
        imgDir.listFiles().orEmpty()
            .filter { it.name.endsWith(".enc") }
            .associate { it.name.removeSuffix(".enc") to it.lastModified() }

    private fun pageFile(id: String): File {
        require(ID_REGEX.matches(id)) { "Ungültige Seiten-ID" }
        return File(imgDir, "$id.enc")
    }

    private fun writeAtomic(target: File, bytes: ByteArray) {
        val tmp = File(target.parentFile, target.name + ".tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(target)) {
            target.delete()
            if (!tmp.renameTo(target)) throw IOException("Datei konnte nicht gespeichert werden")
        }
    }

    companion object {
        private const val AAD_INDEX = "index"
        private fun aadPage(id: String) = "img:$id"
        val ID_REGEX = Regex("[0-9a-f-]{36}")
    }
}

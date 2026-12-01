package de.olidoh.pictresor.onedrive

import de.olidoh.pictresor.sync.RemoteException
import de.olidoh.pictresor.sync.RemoteFile
import de.olidoh.pictresor.sync.RemoteStore
import de.olidoh.pictresor.sync.SyncKind
import de.olidoh.pictresor.sync.retrying
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.time.Instant

@Serializable
private data class Item(val name: String, val lastModifiedDateTime: String? = null)

@Serializable
private data class ItemPage(
    val value: List<Item> = emptyList(),
    @SerialName("@odata.nextLink") val nextLink: String? = null,
)

@Serializable
private data class Me(val displayName: String? = null, val userPrincipalName: String? = null, val mail: String? = null)

/** Zugriff auf den eigenen App-Ordner in OneDrive (OneDrive/Apps/pictresor) über Microsoft Graph. */
/**
 * [accessToken] liefert ein gültiges Microsoft-Token (Android: AppAuth, Windows: eigene Anmeldung über den Browser).
 */
class GraphClient(private val http: OkHttpClient, private val accessToken: suspend () -> String) : RemoteStore {
    override val kind = SyncKind.ONEDRIVE
    private val json = Json { ignoreUnknownKeys = true }

    /** Inhalt einer Datei im App-Ordner oder null, wenn es sie nicht gibt. */
    override suspend fun read(path: String): ByteArray? = retrying {
        val token = accessToken()
        withContext(Dispatchers.IO) {
            val req = Request.Builder().url("$APPROOT:/$path:/content").header("Authorization", "Bearer $token").build()
            http.newCall(req).execute().use { resp ->
                when {
                    resp.code == 404 -> null
                    !resp.isSuccessful -> throw RemoteException(resp.code, "OneDrive-Fehler ${resp.code} beim Laden")
                    else -> resp.body?.bytes() ?: throw IOException("Leere Antwort")
                }
            }
        }
    }

    override suspend fun write(path: String, bytes: ByteArray) = retrying {
        val token = accessToken()
        withContext(Dispatchers.IO) {
            val req = Request.Builder()
                .url("$APPROOT:/$path:/content")
                .header("Authorization", "Bearer $token")
                .put(bytes.toRequestBody("application/octet-stream".toMediaType()))
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw RemoteException(resp.code, "OneDrive-Fehler ${resp.code} beim Speichern")
            }
        }
    }

    override suspend fun delete(path: String) = retrying {
        val token = accessToken()
        withContext(Dispatchers.IO) {
            val req = Request.Builder().url("$APPROOT:/$path").header("Authorization", "Bearer $token").delete().build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful && resp.code != 404) throw RemoteException(resp.code, "OneDrive-Fehler ${resp.code} beim Löschen")
            }
        }
    }

    /** Dateien in einem Unterordner des App-Ordners (leer, wenn der Ordner fehlt). */
    override suspend fun list(folder: String): List<RemoteFile> {
        val result = mutableListOf<RemoteFile>()
        var url: String? = "$APPROOT:/$folder:/children?\$select=name,lastModifiedDateTime&\$top=999"
        while (url != null) {
            val body = getOrNull(url) ?: return emptyList()
            val page = json.decodeFromString<ItemPage>(body)
            page.value.forEach { item ->
                val t = item.lastModifiedDateTime?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() } ?: 0L
                result += RemoteFile(item.name, t)
            }
            url = page.nextLink
        }
        return result
    }

    /** Angezeigter Kontoname (E-Mail-Adresse). */
    suspend fun accountName(): String? = runCatching {
        getOrNull("$GRAPH/me?\$select=displayName,userPrincipalName,mail")?.let {
            val me = json.decodeFromString<Me>(it)
            me.mail ?: me.userPrincipalName ?: me.displayName
        }
    }.getOrNull()

    private suspend fun getOrNull(url: String): String? = retrying {
        val token = accessToken()
        withContext(Dispatchers.IO) {
            val req = Request.Builder().url(url).header("Authorization", "Bearer $token").build()
            http.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                when {
                    resp.code == 404 -> null
                    !resp.isSuccessful -> throw RemoteException(resp.code, "OneDrive-Fehler ${resp.code}: ${body.take(200)}")
                    else -> body
                }
            }
        }
    }

    companion object {
        private const val GRAPH = "https://graph.microsoft.com/v1.0"
        private const val APPROOT = "$GRAPH/me/drive/special/approot"
    }
}

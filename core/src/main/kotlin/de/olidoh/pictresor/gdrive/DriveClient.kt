package de.olidoh.pictresor.gdrive

import de.olidoh.pictresor.sync.RemoteException
import de.olidoh.pictresor.sync.RemoteFile
import de.olidoh.pictresor.sync.RemoteStore
import de.olidoh.pictresor.sync.SyncKind
import de.olidoh.pictresor.sync.retrying
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.time.Instant

@Serializable
private data class DriveFile(val id: String, val name: String, val modifiedTime: String? = null)

@Serializable
private data class FileList(val files: List<DriveFile> = emptyList(), val nextPageToken: String? = null)

@Serializable
private data class DriveUser(val emailAddress: String? = null, val displayName: String? = null)

@Serializable
private data class About(val user: DriveUser? = null)

/**
 * Sync-Ziel im versteckten App-Ordner von Google Drive (appDataFolder).
 * Anmeldung: Android über die Google-Play-Dienste, Windows über den Browser.
 * Dort gibt es keine echten Unterordner: Dateien heißen einfach "vault.json", "index.enc" oder "img/<id>.enc".
 */
class DriveClient(
    private val http: OkHttpClient,
    private val accessToken: suspend () -> String,
    /** Verwirft ein abgelaufenes Token, damit [accessToken] ein frisches liefert. */
    private val invalidate: suspend (String) -> Unit,
) : RemoteStore {
    override val kind = SyncKind.GOOGLE_DRIVE
    private val json = Json { ignoreUnknownKeys = true }
    private val octet = "application/octet-stream".toMediaType()

    override suspend fun read(path: String): ByteArray? = retrying {
        val file = find(path) ?: return@retrying null
        authed { token ->
            val req = Request.Builder().url("$FILES/${file.id}?alt=media").bearer(token).build()
            http.newCall(req).execute().use { resp ->
                when {
                    resp.code == 404 -> null
                    !resp.isSuccessful -> throw error(resp, "beim Laden")
                    else -> resp.body?.bytes() ?: throw IOException("Leere Antwort")
                }
            }
        }
    }

    override suspend fun write(path: String, bytes: ByteArray) = retrying {
        val existing = find(path)
        authed { token ->
            val req = if (existing != null) {
                Request.Builder().url("$UPLOAD/${existing.id}?uploadType=media").bearer(token)
                    .patch(bytes.toRequestBody(octet)).build()
            } else {
                val meta = """{"name":${JsonPrimitive(path)},"parents":["appDataFolder"]}"""
                val body = MultipartBody.Builder().setType("multipart/related".toMediaType())
                    .addPart(meta.toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .addPart(bytes.toRequestBody(octet))
                    .build()
                Request.Builder().url("$UPLOAD?uploadType=multipart").bearer(token).post(body).build()
            }
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw error(resp, "beim Speichern")
            }
        }
    }

    override suspend fun delete(path: String) = retrying {
        // Bei doppelt angelegten Dateien (zwei Geräte gleichzeitig) alle entfernen
        for (file in all().filter { it.name == path }) {
            authed { token ->
                val req = Request.Builder().url("$FILES/${file.id}").bearer(token).delete().build()
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful && resp.code != 404) throw error(resp, "beim Löschen")
                }
            }
        }
    }

    override suspend fun list(folder: String): List<RemoteFile> = retrying {
        val prefix = folder.trimEnd('/') + "/"
        all().filter { it.name.startsWith(prefix) }
            .map { RemoteFile(it.name.removePrefix(prefix), it.modifiedTime.toMillis()) }
            .filter { '/' !in it.name }
            .distinctBy { it.name }
    }

    /** Angezeigter Kontoname (E-Mail-Adresse). */
    suspend fun accountName(): String? = runCatching {
        authed { token ->
            val req = Request.Builder().url("$API/about?fields=user(emailAddress,displayName)").bearer(token).build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) null
                else json.decodeFromString<About>(resp.body?.string().orEmpty()).user?.let { it.emailAddress ?: it.displayName }
            }
        }
    }.getOrNull()

    /** Neueste Datei mit diesem Namen oder null. */
    private suspend fun find(path: String): DriveFile? {
        val q = "name = '${path.replace("\\", "\\\\").replace("'", "\\'")}' and trashed = false"
        return query(q).maxByOrNull { it.modifiedTime.toMillis() }
    }

    private suspend fun all(): List<DriveFile> = query("trashed = false")

    private suspend fun query(q: String): List<DriveFile> {
        val result = mutableListOf<DriveFile>()
        var pageToken: String? = null
        do {
            val url = FILES.toHttpUrl().newBuilder()
                .addQueryParameter("spaces", "appDataFolder")
                .addQueryParameter("q", q)
                .addQueryParameter("fields", "nextPageToken,files(id,name,modifiedTime)")
                .addQueryParameter("pageSize", "1000")
                .apply { pageToken?.let { addQueryParameter("pageToken", it) } }
                .build()
            val page = authed { token ->
                http.newCall(Request.Builder().url(url).bearer(token).build()).execute().use { resp ->
                    if (!resp.isSuccessful) throw error(resp, "beim Auflisten")
                    json.decodeFromString<FileList>(resp.body?.string().orEmpty())
                }
            }
            result += page.files
            pageToken = page.nextPageToken
        } while (pageToken != null)
        return result
    }

    /** Führt [block] mit einem Token aus; bei abgelaufenem Token (401) einmal mit frischem Token wiederholen. */
    private suspend fun <T> authed(block: (String) -> T): T {
        val token = accessToken()
        return try {
            withContext(Dispatchers.IO) { block(token) }
        } catch (e: RemoteException) {
            if (e.code != 401) throw e
            invalidate(token)
            val fresh = accessToken()
            withContext(Dispatchers.IO) { block(fresh) }
        }
    }

    private fun Request.Builder.bearer(token: String) = header("Authorization", "Bearer $token")

    private fun String?.toMillis(): Long = this?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() } ?: 0L

    private fun error(resp: Response, action: String): RemoteException {
        val body = runCatching { resp.body?.string().orEmpty().take(200) }.getOrDefault("")
        // 403 wegen Drosselung wie 429 behandeln, damit wiederholt wird
        val code = if (resp.code == 403 && ("rateLimitExceeded" in body || "userRateLimitExceeded" in body)) 429 else resp.code
        return RemoteException(code, "Google-Drive-Fehler ${resp.code} $action")
    }

    companion object {
        private const val API = "https://www.googleapis.com/drive/v3"
        private const val FILES = "$API/files"
        private const val UPLOAD = "https://www.googleapis.com/upload/drive/v3/files"
    }
}

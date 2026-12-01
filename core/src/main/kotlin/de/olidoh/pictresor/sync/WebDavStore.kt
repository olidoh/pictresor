package de.olidoh.pictresor.sync

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.w3c.dom.Element
import java.io.IOException
import java.net.URLDecoder
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import javax.net.ssl.SSLException
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Zugangsdaten für einen WebDAV-Server (ohne Passwort).
 * [folder] ist der Ordner für den Tresor, relativ zur WebDAV-Wurzel des Benutzers.
 */
data class WebDavConfig(val kind: SyncKind, val server: String, val user: String, val folder: String) {

    /** WebDAV-Wurzel des Benutzers (existiert immer); wirft bei ungültiger Adresse eine verständliche Meldung. */
    fun rootUrl(): HttpUrl {
        val raw = server.trim().trimEnd('/').let { if ("://" in it) it else "https://$it" }
        val url = raw.toHttpUrlOrNull() ?: throw IOException("Die Server-Adresse „$server“ ist ungültig.")
        if (!url.isHttps) throw IOException("Bitte eine https://-Adresse verwenden – die Daten gehen sonst unverschlüsselt durchs Netz.")
        if (kind != SyncKind.NEXTCLOUD) return url
        return url.newBuilder().addPathSegments("remote.php/dav/files").addPathSegment(user.trim()).build()
    }

    /** Adresse des Tresor-Ordners. */
    fun baseUrl(): HttpUrl = rootUrl().newBuilder().apply { folderSegments().forEach { addPathSegment(it) } }.build()

    fun folderSegments(): List<String> = folder.split('/').map { it.trim() }.filter { it.isNotEmpty() }

    /** Anzeige, z. B. "oli auf cloud.example.de". */
    fun account(): String = "${user.trim()} auf " + (runCatching { baseUrl().host }.getOrDefault(server))

    companion object {
        fun defaultFolder(kind: SyncKind) = if (kind == SyncKind.SYNOLOGY) "home/PicTresor" else "PicTresor"
    }
}

/**
 * Sync-Ziel über WebDAV, z. B. Nextcloud (remote.php/dav) oder das Paket „WebDAV Server“ einer Synology NAS.
 * Nur HTTPS; angemeldet wird mit Benutzer und (App-)Passwort.
 */
class WebDavStore(
    private val http: OkHttpClient,
    val config: WebDavConfig,
    password: String,
) : RemoteStore {
    override val kind = config.kind
    private val root = config.rootUrl()
    private val base = config.baseUrl()
    private val auth = Credentials.basic(config.user.trim(), password, Charsets.UTF_8)
    private val octet = "application/octet-stream".toMediaType()
    private val xml = "application/xml; charset=utf-8".toMediaType()

    /** Ordner, von denen wir wissen, dass es sie gibt (Pfad ab der WebDAV-Wurzel). */
    private val knownDirs = mutableSetOf<String>()

    /** Prüft die Anmeldung und legt den Tresor-Ordner an, falls er fehlt. */
    suspend fun check() = retrying { withContext(Dispatchers.IO) { ensureDir("") } }

    override suspend fun read(path: String): ByteArray? = retrying {
        withContext(Dispatchers.IO) {
            call(request(path).get()).use { resp ->
                when {
                    resp.code == 404 -> null
                    !resp.isSuccessful -> throw error(resp, "beim Laden")
                    else -> resp.body?.bytes() ?: throw IOException("Leere Antwort")
                }
            }
        }
    }

    override suspend fun write(path: String, bytes: ByteArray) = retrying {
        withContext(Dispatchers.IO) {
            val dir = path.substringBeforeLast('/', "")
            ensureDir(dir)
            var resp = call(request(path).put(bytes.toRequestBody(octet)))
            if (resp.code == 409) {
                // Ordner fehlt doch (z. B. auf dem Server gelöscht): neu anlegen und noch einmal
                resp.close()
                knownDirs.clear()
                ensureDir(dir)
                resp = call(request(path).put(bytes.toRequestBody(octet)))
            }
            resp.use { if (!it.isSuccessful) throw error(it, "beim Speichern") }
        }
    }

    override suspend fun delete(path: String) = retrying {
        withContext(Dispatchers.IO) {
            call(request(path).delete()).use { resp ->
                if (!resp.isSuccessful && resp.code != 404) throw error(resp, "beim Löschen")
            }
        }
    }

    override suspend fun list(folder: String): List<RemoteFile> = retrying {
        withContext(Dispatchers.IO) {
            val req = request("$folder/").method("PROPFIND", PROPFIND_BODY.toRequestBody(xml)).header("Depth", "1")
            call(req).use { resp ->
                when {
                    resp.code == 404 -> emptyList()
                    resp.code != 207 -> throw error(resp, "beim Auflisten")
                    else -> parseListing(resp.body?.bytes() ?: ByteArray(0))
                }
            }
        }
    }

    /** Legt den Ordner [dir] (relativ zum Tresor-Ordner) samt fehlender Elternordner an. */
    private fun ensureDir(dir: String) {
        val segments = config.folderSegments() + dir.split('/').filter { it.isNotEmpty() }
        var url = root
        segments.forEachIndexed { i, segment ->
            url = url.newBuilder().addPathSegment(segment).build()
            val key = segments.take(i + 1).joinToString("/")
            if (key in knownDirs) return@forEachIndexed
            val dirUrl = url.newBuilder().addPathSegment("").build()
            val propfind = Request.Builder().url(dirUrl).method("PROPFIND", PROPFIND_BODY.toRequestBody(xml)).header("Depth", "0")
            val exists = call(propfind).use { resp ->
                when {
                    resp.isSuccessful -> true // 207 Multi-Status
                    resp.code == 404 -> false
                    else -> throw error(resp, "beim Prüfen des Ordners „$segment“")
                }
            }
            if (!exists) {
                call(Request.Builder().url(dirUrl).method("MKCOL", null)).use { resp ->
                    // 405 = gibt es schon (z. B. gerade von einem anderen Gerät angelegt)
                    if (!resp.isSuccessful && resp.code != 405) throw error(resp, "beim Anlegen des Ordners „$segment“")
                }
            }
            knownDirs += key
        }
    }

    private fun request(path: String): Request.Builder {
        val b = base.newBuilder()
        path.split('/').forEach { b.addPathSegment(it) } // ein leeres letztes Segment ergibt den abschließenden "/"
        return Request.Builder().url(b.build())
    }

    private fun call(builder: Request.Builder): Response =
        try {
            http.newCall(builder.header("Authorization", auth).build()).execute()
        } catch (e: SSLException) {
            throw SSLException(
                "Das Zertifikat des Servers wird nicht anerkannt (z. B. selbst signiert). " +
                    "Bitte ein gültiges Zertifikat einrichten, etwa Let's Encrypt. (${e.message})",
                e,
            )
        }

    private fun error(resp: Response, action: String): RemoteException {
        val text = when (resp.code) {
            401 -> "Anmeldung abgelehnt – Benutzername oder Passwort prüfen"
            403 -> "Kein Zugriff auf den Ordner – Freigabe bzw. Rechte prüfen"
            507 -> "Kein Speicherplatz mehr auf dem Server"
            else -> "${kind.label}-Fehler ${resp.code} $action"
        }
        return RemoteException(resp.code, text)
    }

    companion object {
        private val PROPFIND_BODY = """<?xml version="1.0" encoding="utf-8"?>
            |<d:propfind xmlns:d="DAV:"><d:prop><d:resourcetype/><d:getlastmodified/></d:prop></d:propfind>""".trimMargin()

        /** Dateien (keine Ordner) aus einer PROPFIND-Antwort. */
        fun parseListing(body: ByteArray): List<RemoteFile> {
            val factory = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = true
                runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            }
            val doc = factory.newDocumentBuilder().parse(body.inputStream())
            val responses = doc.getElementsByTagNameNS("DAV:", "response")
            val result = mutableListOf<RemoteFile>()
            for (i in 0 until responses.length) {
                val r = responses.item(i) as Element
                val href = r.firstText("href") ?: continue
                val isDir = r.getElementsByTagNameNS("DAV:", "collection").length > 0 || href.endsWith("/")
                if (isDir) continue
                val name = URLDecoder.decode(href.substringAfterLast('/').replace("+", "%2B"), "UTF-8")
                val modified = r.firstText("getlastmodified")
                    ?.let { runCatching { ZonedDateTime.parse(it.trim(), DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() }.getOrNull() }
                    ?: 0L
                result += RemoteFile(name, modified)
            }
            return result
        }

        private fun Element.firstText(local: String): String? =
            getElementsByTagNameNS("DAV:", local).takeIf { it.length > 0 }?.item(0)?.textContent
    }
}

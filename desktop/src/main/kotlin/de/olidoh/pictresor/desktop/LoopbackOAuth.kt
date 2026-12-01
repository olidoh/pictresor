package de.olidoh.pictresor.desktop

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.awt.Desktop
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URI
import java.net.URLDecoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

class SignInRequiredException(label: String) : IOException("$label-Anmeldung abgelaufen. Bitte in den Einstellungen neu verbinden.")

/** Ein OAuth-Anbieter für Desktop-Apps (öffentlicher Client mit PKCE). */
data class OAuthProvider(
    val label: String,
    val authUrl: String,
    val tokenUrl: String,
    val clientId: String,
    val clientSecret: String?,
    val scopes: String,
    /** Microsoft verlangt "localhost", Google "127.0.0.1". */
    val loopbackHost: String,
    val extraAuthParams: Map<String, String> = emptyMap(),
) {
    companion object {
        fun microsoft() = OAuthProvider(
            label = "OneDrive",
            authUrl = "https://login.microsoftonline.com/common/oauth2/v2.0/authorize",
            tokenUrl = "https://login.microsoftonline.com/common/oauth2/v2.0/token",
            clientId = Config.msClientId,
            clientSecret = null,
            scopes = "Files.ReadWrite.AppFolder offline_access User.Read",
            loopbackHost = "localhost",
            extraAuthParams = mapOf("prompt" to "select_account"),
        )

        fun google() = OAuthProvider(
            label = "Google Drive",
            authUrl = "https://accounts.google.com/o/oauth2/v2/auth",
            tokenUrl = "https://oauth2.googleapis.com/token",
            clientId = Config.googleClientId,
            clientSecret = Config.googleClientSecret.ifBlank { null },
            scopes = "https://www.googleapis.com/auth/drive.appdata",
            loopbackHost = "127.0.0.1",
            extraAuthParams = mapOf("access_type" to "offline", "prompt" to "consent"),
        )
    }
}

@Serializable
private data class TokenResponse(
    val access_token: String? = null,
    val refresh_token: String? = null,
    val expires_in: Long = 3600,
    val error: String? = null,
    val error_description: String? = null,
)

/**
 * Anmeldung im Standard-Browser: Die App öffnet die Anmeldeseite und empfängt die Antwort über einen kurzzeitigen
 * Server auf 127.0.0.1 (nur von diesem Rechner erreichbar). Danach wird mit dem Refresh-Token still erneuert.
 */
class LoopbackOAuth(
    private val http: OkHttpClient,
    val provider: OAuthProvider,
    /** Gespeichertes Refresh-Token oder null. */
    refreshToken: String?,
    /** Wird aufgerufen, wenn sich das Refresh-Token ändert (zum Speichern). */
    private val onRefreshToken: (String?) -> Unit,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val random = SecureRandom()

    @Volatile private var refresh: String? = refreshToken
    @Volatile private var access: String? = null
    @Volatile private var expiresAt = 0L

    val signedIn get() = refresh != null
    val refreshToken: String? get() = refresh

    suspend fun signIn() = withContext(Dispatchers.IO) {
        if (provider.clientId.isBlank()) throw IOException("${provider.label} ist in dieser Version nicht eingerichtet (Client-ID fehlt).")
        val verifier = randomString()
        val challenge = b64url(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))
        val state = randomString()
        val result = CompletableDeferred<Map<String, String>>()

        val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        server.createContext("/") { ex ->
            val params = ex.requestURI.rawQuery.orEmpty().split('&').filter { '=' in it }.associate {
                val (k, v) = it.split('=', limit = 2)
                URLDecoder.decode(k, "UTF-8") to URLDecoder.decode(v, "UTF-8")
            }
            val ok = params["code"] != null
            val page = """<!doctype html><meta charset="utf-8"><title>PicTresor</title>
                <body style="font-family:Segoe UI,sans-serif;padding:3em;text-align:center">
                <h2>${if (ok) "Anmeldung abgeschlossen" else "Anmeldung abgebrochen"}</h2>
                <p>Du kannst dieses Fenster schließen und zu PicTresor zurückkehren.</p></body>""".toByteArray()
            ex.responseHeaders.add("Content-Type", "text/html; charset=utf-8")
            ex.sendResponseHeaders(200, page.size.toLong())
            ex.responseBody.use { it.write(page) }
            if (params.containsKey("code") || params.containsKey("error")) result.complete(params)
        }
        server.start()
        try {
            val redirect = "http://${provider.loopbackHost}:${server.address.port}"
            val url = provider.authUrl.toHttpUrl().newBuilder()
                .addQueryParameter("client_id", provider.clientId)
                .addQueryParameter("response_type", "code")
                .addQueryParameter("redirect_uri", redirect)
                .addQueryParameter("scope", provider.scopes)
                .addQueryParameter("code_challenge", challenge)
                .addQueryParameter("code_challenge_method", "S256")
                .addQueryParameter("state", state)
                .apply { provider.extraAuthParams.forEach { (k, v) -> addQueryParameter(k, v) } }
                .build()
            openBrowser(url.toString())
            val params = withTimeout(5 * 60_000L) { result.await() }
            params["error"]?.let { throw IOException(params["error_description"] ?: it) }
            if (params["state"] != state) throw IOException("Ungültige Antwort der Anmeldung")
            val form = FormBody.Builder()
                .add("client_id", provider.clientId)
                .add("grant_type", "authorization_code")
                .add("code", params.getValue("code"))
                .add("redirect_uri", redirect)
                .add("code_verifier", verifier)
                .apply { provider.clientSecret?.let { add("client_secret", it) } }
                .build()
            val token = post(form)
            accept(token)
            if (refresh == null) throw IOException("${provider.label} hat keinen dauerhaften Zugriff erteilt")
        } finally {
            server.stop(0)
        }
    }

    /** Gültiges Access-Token; erneuert es bei Bedarf mit dem Refresh-Token. */
    suspend fun accessToken(): String = withContext(Dispatchers.IO) {
        access?.takeIf { System.currentTimeMillis() < expiresAt - 60_000 }?.let { return@withContext it }
        val rt = refresh ?: throw SignInRequiredException(provider.label)
        val form = FormBody.Builder()
            .add("client_id", provider.clientId)
            .add("grant_type", "refresh_token")
            .add("refresh_token", rt)
            .apply { if (provider.label == "OneDrive") add("scope", provider.scopes) }
            .apply { provider.clientSecret?.let { add("client_secret", it) } }
            .build()
        val token = post(form)
        if (token.error == "invalid_grant") {
            signOut()
            throw SignInRequiredException(provider.label)
        }
        accept(token)
        access ?: throw IOException(token.error_description ?: "Kein Token")
    }

    fun invalidate() {
        access = null
    }

    fun signOut() {
        refresh = null
        access = null
        onRefreshToken(null)
    }

    private fun accept(token: TokenResponse) {
        if (token.access_token == null) {
            if (token.error != null && token.error != "invalid_grant") throw IOException(token.error_description ?: token.error)
            return
        }
        access = token.access_token
        expiresAt = System.currentTimeMillis() + token.expires_in * 1000
        token.refresh_token?.let { if (it != refresh) { refresh = it; onRefreshToken(it) } }
    }

    private fun post(form: FormBody): TokenResponse {
        val req = Request.Builder().url(provider.tokenUrl).post(form).build()
        return http.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            runCatching { json.decodeFromString<TokenResponse>(body) }
                .getOrElse { throw IOException("${provider.label}-Anmeldung: Fehler ${resp.code}") }
        }
    }

    private fun randomString(): String = b64url(ByteArray(32).also { random.nextBytes(it) })
    private fun b64url(b: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(b)

    companion object {
        fun openBrowser(url: String) {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(URI(url))
            } else if (Config.isWindows) {
                ProcessBuilder("rundll32", "url.dll,FileProtocolHandler", url).start()
            } else {
                ProcessBuilder("xdg-open", url).start()
            }
        }
    }
}

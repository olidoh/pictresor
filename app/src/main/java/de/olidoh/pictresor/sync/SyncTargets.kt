package de.olidoh.pictresor.sync

import android.content.Context
import de.olidoh.pictresor.auth.AuthManager
import de.olidoh.pictresor.gdrive.DriveClient
import de.olidoh.pictresor.onedrive.GraphClient
import okhttp3.OkHttpClient

/**
 * Merkt sich, mit welchem Sync-Ziel der Tresor abgeglichen wird (immer nur eines),
 * und liefert dafür den passenden [RemoteStore].
 */
class SyncTargets(
    context: Context,
    private val auth: AuthManager,
    private val graph: GraphClient,
    private val drive: DriveClient,
    private val http: OkHttpClient,
) {
    private val prefs = context.getSharedPreferences("sync", Context.MODE_PRIVATE)
    private val secrets = SecretStore(context)
    private var webDav: WebDavStore? = null

    init {
        // Ältere Versionen kannten nur OneDrive: wer dort angemeldet ist, bleibt bei OneDrive.
        if (!prefs.contains(KEY_KIND) && auth.signedIn.value) prefs.edit().putString(KEY_KIND, SyncKind.ONEDRIVE.name).apply()
    }

    /** Gewähltes Ziel oder null, wenn nur auf dem Gerät gespeichert wird. */
    fun kind(): SyncKind? = prefs.getString(KEY_KIND, null)?.let { runCatching { SyncKind.valueOf(it) }.getOrNull() }

    /** Aktives Ziel oder null (nicht verbunden bzw. OneDrive-Anmeldung abgelaufen). */
    @Synchronized
    fun current(): RemoteStore? = when (kind()) {
        SyncKind.ONEDRIVE -> graph.takeIf { auth.signedIn.value }
        SyncKind.GOOGLE_DRIVE -> drive
        SyncKind.NEXTCLOUD, SyncKind.SYNOLOGY -> webDav ?: loadWebDav()?.also { webDav = it }
        null -> null
    }

    /** Gespeicherte WebDAV-Angaben (zum Vorausfüllen des Formulars). */
    fun webDavConfig(): WebDavConfig? {
        val kind = kind()?.takeIf { it == SyncKind.NEXTCLOUD || it == SyncKind.SYNOLOGY } ?: return null
        val server = prefs.getString(KEY_SERVER, null) ?: return null
        return WebDavConfig(kind, server, prefs.getString(KEY_USER, "").orEmpty(), prefs.getString(KEY_FOLDER, "").orEmpty())
    }

    fun buildWebDav(config: WebDavConfig, password: String) = WebDavStore(http, config, password)

    /** Nach erfolgreicher Prüfung: dieses WebDAV-Ziel verwenden. */
    @Synchronized
    fun useWebDav(store: WebDavStore, password: String) {
        if (kind() == SyncKind.ONEDRIVE) auth.signOut()
        val c = store.config
        secrets.put(KEY_PASSWORD, password)
        prefs.edit()
            .putString(KEY_KIND, c.kind.name)
            .putString(KEY_SERVER, c.server.trim())
            .putString(KEY_USER, c.user.trim())
            .putString(KEY_FOLDER, c.folder.trim())
            .apply()
        webDav = store
    }

    /** Nach erfolgreicher Google-Freigabe: Google Drive verwenden. */
    @Synchronized
    fun useGoogleDrive() {
        if (kind() == SyncKind.ONEDRIVE) auth.signOut()
        clearWebDav()
        prefs.edit().putString(KEY_KIND, SyncKind.GOOGLE_DRIVE.name).apply()
    }

    /** Nach erfolgreicher Microsoft-Anmeldung: OneDrive verwenden. */
    @Synchronized
    fun useOneDrive() {
        clearWebDav()
        prefs.edit().putString(KEY_KIND, SyncKind.ONEDRIVE.name).apply()
    }

    /** Verbindung trennen; die Daten auf dem Gerät bleiben. */
    @Synchronized
    fun disconnect() {
        if (kind() == SyncKind.ONEDRIVE) auth.signOut()
        clearWebDav()
        prefs.edit().remove(KEY_KIND).apply()
    }

    private fun clearWebDav() {
        webDav = null
        secrets.remove(KEY_PASSWORD)
        prefs.edit().remove(KEY_SERVER).remove(KEY_USER).remove(KEY_FOLDER).apply()
    }

    private fun loadWebDav(): WebDavStore? {
        val config = webDavConfig() ?: return null
        val password = secrets.get(KEY_PASSWORD) ?: return null
        return runCatching { buildWebDav(config, password) }.getOrNull()
    }

    companion object {
        private const val KEY_KIND = "kind"
        private const val KEY_SERVER = "server"
        private const val KEY_USER = "user"
        private const val KEY_FOLDER = "folder"
        private const val KEY_PASSWORD = "webdav_password"
    }
}

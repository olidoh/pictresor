package de.olidoh.pictresor.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import de.olidoh.pictresor.data.Categories
import de.olidoh.pictresor.data.Doc
import de.olidoh.pictresor.data.Rubrics
import de.olidoh.pictresor.data.Vault
import de.olidoh.pictresor.gdrive.DriveClient
import de.olidoh.pictresor.onedrive.GraphClient
import de.olidoh.pictresor.sync.OtherVaultException
import de.olidoh.pictresor.sync.RemoteStore
import de.olidoh.pictresor.sync.SyncEngine
import de.olidoh.pictresor.sync.SyncKind
import de.olidoh.pictresor.sync.WebDavConfig
import de.olidoh.pictresor.sync.WebDavStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.GeneralSecurityException
import java.text.DateFormat
import java.util.Date
import java.util.UUID
import java.util.concurrent.TimeUnit

sealed interface Screen {
    data object Setup : Screen
    data object Lock : Screen
    data object Home : Screen
    data class Edit(val docId: String?) : Screen
    data class View(val docId: String, val page: Int = 0) : Screen
    data object Settings : Screen
}

/** Zustand und Abläufe der Windows-App (entspricht dem AppViewModel der Android-App). */
class AppState {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val vault = Vault(File(Config.appDir, "vault"))
    private val sync = SyncEngine(vault)
    private val indexLock = Mutex()
    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    private var settings = DesktopSettings.load()

    var screen by mutableStateOf<Screen>(if (vault.exists()) Screen.Lock else Screen.Setup)
    var docs by mutableStateOf<List<Doc>>(emptyList())
        private set
    var rubrics by mutableStateOf<Rubrics?>(null)
        private set
    val categories: List<String> get() = Categories.all(docs, rubrics)
    var busy by mutableStateOf(false)
        private set
    var syncing by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
    var syncKind by mutableStateOf(settings.kind)
        private set
    var accountName by mutableStateOf(settings.account)
        private set
    var lastSync by mutableStateOf(settings.lastSync)
        private set
    var categoryFilter by mutableStateOf<String?>(null)
    var searchQuery by mutableStateOf("")

    /** Formular für Nextcloud bzw. Synology (null = geschlossen). */
    var webDavForm by mutableStateOf<SyncKind?>(null)

    val isUnlocked get() = vault.isUnlocked

    private val thumbs = object : LinkedHashMap<String, ImageBitmap>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?) = size > 80
    }

    fun lastSyncText(): String =
        if (lastSync == 0L) "noch nie" else DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(lastSync))

    // ---------------- Sync-Ziele ----------------

    private var oauth: LoopbackOAuth? = null
    private var webDav: WebDavStore? = null

    private fun oauthFor(kind: SyncKind): LoopbackOAuth {
        oauth?.takeIf { it.provider.label == kind.label }?.let { return it }
        val provider = if (kind == SyncKind.ONEDRIVE) OAuthProvider.microsoft() else OAuthProvider.google()
        val stored = if (settings.kind == kind) Protect.open(settings.secret) else null
        return LoopbackOAuth(http, provider, stored) { rt ->
            if (settings.kind == kind) updateSettings { it.copy(secret = rt?.let(Protect::seal)) }
        }.also { oauth = it }
    }

    private fun store(): RemoteStore? = when (val kind = settings.kind) {
        SyncKind.ONEDRIVE -> oauthFor(kind).takeIf { it.signedIn }?.let { a -> GraphClient(http) { a.accessToken() } }
        SyncKind.GOOGLE_DRIVE -> oauthFor(kind).takeIf { it.signedIn }
            ?.let { a -> DriveClient(http, { a.accessToken() }, { a.invalidate() }) }
        SyncKind.NEXTCLOUD, SyncKind.SYNOLOGY -> webDav ?: run {
            val pw = Protect.open(settings.secret) ?: return null
            runCatching { WebDavStore(http, WebDavConfig(kind, settings.server, settings.user, settings.folder), pw) }
                .getOrNull()?.also { webDav = it }
        }
        null -> null
    }

    fun syncConnected(): Boolean = syncKind != null && store() != null

    fun hasGoogle() = Config.googleClientId.isNotBlank()

    fun savedWebDavConfig(kind: SyncKind): WebDavConfig =
        if (settings.kind == kind) WebDavConfig(kind, settings.server, settings.user, settings.folder)
        else WebDavConfig(kind, "", "", WebDavConfig.defaultFolder(kind))

    /** OneDrive oder Google Drive: Anmeldung im Browser. */
    fun connectOAuth(kind: SyncKind) {
        runBusy {
            val auth = LoopbackOAuth(http, if (kind == SyncKind.ONEDRIVE) OAuthProvider.microsoft() else OAuthProvider.google(), null) { rt ->
                if (settings.kind == kind) updateSettings { it.copy(secret = rt?.let(Protect::seal)) }
            }
            message = "Anmeldung im Browser geöffnet …"
            try {
                auth.signIn()
            } catch (e: Exception) {
                message = "${kind.label}-Anmeldung fehlgeschlagen: ${e.message}"
                return@runBusy
            }
            webDav = null
            oauth = auth
            val store: RemoteStore = if (kind == SyncKind.ONEDRIVE) GraphClient(http) { auth.accessToken() }
            else DriveClient(http, { auth.accessToken() }, { auth.invalidate() })
            val name = runCatching {
                when (store) {
                    is GraphClient -> store.accountName()
                    is DriveClient -> store.accountName()
                    else -> null
                }
            }.getOrNull()
            settings = settings.copy(kind = kind, account = name, server = "", user = "", folder = "", secret = auth.refreshToken?.let(Protect::seal))
            DesktopSettings.save(settings)
            afterConnect(kind, name, store)
        }
    }

    /** Nextcloud oder Synology NAS (WebDAV). */
    fun connectWebDav(config: WebDavConfig, password: String) {
        when {
            config.server.isBlank() -> { message = "Bitte die Server-Adresse eingeben."; return }
            config.user.isBlank() -> { message = "Bitte den Benutzernamen eingeben."; return }
            password.isEmpty() -> { message = "Bitte das Passwort eingeben."; return }
            config.folderSegments().isEmpty() -> { message = "Bitte einen Ordner angeben."; return }
        }
        runBusy {
            val store = try {
                WebDavStore(http, config, password).also { it.check() }
            } catch (e: Exception) {
                message = "${config.kind.label} nicht erreichbar: ${e.message}"
                return@runBusy
            }
            oauth = null
            webDav = store
            settings = settings.copy(
                kind = config.kind, account = config.account(), server = config.server.trim(), user = config.user.trim(),
                folder = config.folder.trim(), secret = Protect.seal(password),
            )
            DesktopSettings.save(settings)
            webDavForm = null
            afterConnect(config.kind, config.account(), store)
        }
    }

    private suspend fun afterConnect(kind: SyncKind, name: String?, store: RemoteStore) {
        syncKind = kind
        accountName = name
        if (!vault.exists()) restoreHeader(store)
        else {
            message = "Mit ${kind.label} verbunden."
            if (vault.isUnlocked) requestSync()
        }
    }

    private suspend fun restoreHeader(store: RemoteStore) {
        val label = store.kind.label
        val bytes = try {
            store.read(SyncEngine.HEADER)
        } catch (e: Exception) {
            message = "$label nicht erreichbar: ${e.message}"
            return
        }
        if (bytes == null) {
            message = "In $label wurde kein Tresor gefunden. Bitte neuen Tresor anlegen – er wird dann dorthin synchronisiert."
            return
        }
        withContext(Dispatchers.IO) { vault.importHeader(bytes) }
        message = "Tresor gefunden. Jetzt mit deinem bisherigen Passwort entsperren."
        screen = Screen.Lock
    }

    fun disconnect() {
        val label = syncKind?.label ?: return
        oauth = null
        webDav = null
        settings = settings.copy(kind = null, account = null, server = "", user = "", folder = "", secret = null)
        DesktopSettings.save(settings)
        syncKind = null
        accountName = null
        message = "Von $label getrennt. Die Daten auf diesem PC bleiben erhalten."
    }

    private var syncJob: Job? = null
    private var syncAgain = false

    fun requestSync(manual: Boolean = false) {
        if (!vault.isUnlocked) return
        val store = store()
        if (store == null) {
            if (manual) message = "Bitte zuerst in den Einstellungen ein Sync-Ziel verbinden."
            return
        }
        if (syncJob?.isActive == true) {
            syncAgain = true
            return
        }
        syncJob = scope.launch {
            syncing = true
            try {
                do {
                    syncAgain = false
                    val result = indexLock.withLock { sync.run(store) }
                    lastSync = System.currentTimeMillis()
                    updateSettings { it.copy(lastSync = lastSync) }
                    if (vault.isUnlocked) reloadDocs()
                    if (result.passwordChanged) message = "Das Passwort wurde auf einem anderen Gerät geändert und übernommen."
                    else if (manual) message = "Synchronisiert (${result.uploaded} hoch, ${result.downloaded} herunter)."
                } while (syncAgain && vault.isUnlocked)
            } catch (e: IllegalStateException) {
                // Tresor wurde während des Abgleichs gesperrt
            } catch (e: OtherVaultException) {
                message = e.message
            } catch (e: Exception) {
                // Ohne Netz still bleiben: alle Daten liegen auf dem PC, der nächste Abgleich holt es nach
                if (manual || !e.isOffline()) message = "Synchronisierung fehlgeschlagen: ${e.message}"
            } finally {
                syncing = false
            }
        }
    }

    private fun Throwable.isOffline(): Boolean =
        generateSequence(this) { it.cause }.any {
            it is UnknownHostException || it is ConnectException || it is NoRouteToHostException || it is SocketTimeoutException
        }

    init {
        // Regelmäßig abgleichen, solange der Tresor offen ist (die Windows-App bleibt oft lange geöffnet)
        scope.launch {
            while (true) {
                delay(5 * 60_000L)
                if (vault.isUnlocked) requestSync()
            }
        }
    }

    private fun updateSettings(fn: (DesktopSettings) -> DesktopSettings) {
        settings = fn(settings)
        DesktopSettings.save(settings)
    }

    // ---------------- Einrichten / Entsperren ----------------

    fun createVault(pw: String, pw2: String) {
        when {
            pw.length < 8 -> { message = "Das Passwort muss mindestens 8 Zeichen haben."; return }
            pw != pw2 -> { message = "Die Passwörter stimmen nicht überein."; return }
        }
        runBusy {
            withContext(Dispatchers.Default) { vault.create(pw.toCharArray()) }
            afterUnlock()
        }
    }

    fun unlock(pw: String) {
        if (pw.isEmpty()) return
        runBusy {
            try {
                withContext(Dispatchers.Default) { vault.unlock(pw.toCharArray()) }
                afterUnlock()
            } catch (e: GeneralSecurityException) {
                message = "Falsches Passwort."
            }
        }
    }

    private suspend fun afterUnlock() {
        reloadDocs()
        screen = Screen.Home
        requestSync()
    }

    fun lock() {
        if (!vault.isUnlocked) return
        vault.lock()
        synchronized(thumbs) { thumbs.clear() }
        docs = emptyList()
        rubrics = null
        searchQuery = ""
        screen = Screen.Lock
    }

    fun changePassword(old: String, new: String, new2: String, onDone: () -> Unit) {
        when {
            new.length < 8 -> { message = "Das neue Passwort muss mindestens 8 Zeichen haben."; return }
            new != new2 -> { message = "Die neuen Passwörter stimmen nicht überein."; return }
        }
        runBusy {
            try {
                withContext(Dispatchers.Default) { vault.changePassword(old.toCharArray(), new.toCharArray()) }
                message = "Passwort geändert."
                onDone()
                requestSync()
            } catch (e: GeneralSecurityException) {
                message = "Das bisherige Passwort ist falsch."
            }
        }
    }

    // ---------------- Dokumente ----------------

    private suspend fun reloadDocs() {
        val index = withContext(Dispatchers.IO) { vault.load() }
        docs = index.docs.filterNot { it.deleted }.sortedBy { it.title.lowercase() }
        rubrics = index.rubrics
    }

    fun doc(id: String): Doc? = docs.find { it.id == id }

    /** Entschlüsselte Seite als Bild (null = noch nicht auf diesem PC). */
    suspend fun page(id: String): ImageBitmap? {
        synchronized(thumbs) { thumbs[id] }?.let { return it }
        val bmp = withContext(Dispatchers.IO) {
            runCatching { vault.readPage(id)?.let { Images.decode(it) } }.getOrNull()
        } ?: return null
        synchronized(thumbs) { thumbs[id] = bmp }
        return bmp
    }

    fun importFiles(files: List<File>, onAdded: (List<String>) -> Unit) {
        runBusy {
            val ids = withContext(Dispatchers.IO) {
                files.flatMap { f -> Images.importFile(f).map { vault.addPage(it) } }
            }
            if (ids.size > files.size) message = "${ids.size} Seiten übernommen."
            onAdded(ids)
        }
    }

    fun discardPages(ids: Collection<String>) {
        scope.launch(Dispatchers.IO) { ids.forEach { vault.deletePage(it) } }
    }

    fun saveDoc(id: String?, title: String, categories: List<String>, pages: List<String>, addedInSession: Collection<String>) {
        runBusy {
            val docId = id ?: UUID.randomUUID().toString()
            withContext(Dispatchers.IO) {
                indexLock.withLock {
                    val all = vault.loadIndex().toMutableList()
                    val old = all.find { it.id == docId }
                    val removed = (old?.pages.orEmpty() + addedInSession).toSet() - pages.toSet()
                    removed.forEach { vault.deletePage(it) }
                    all.removeAll { it.id == docId }
                    all += Doc(
                        id = docId,
                        title = title.trim().ifBlank { "Ohne Titel" },
                        pages = pages,
                        categories = categories.map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
                        updatedAt = System.currentTimeMillis(),
                    )
                    vault.saveIndex(all)
                }
            }
            reloadDocs()
            screen = Screen.View(docId)
            requestSync()
        }
    }

    fun deleteDoc(id: String) {
        runBusy {
            withContext(Dispatchers.IO) {
                indexLock.withLock {
                    val all = vault.loadIndex().toMutableList()
                    all.find { it.id == id }?.pages?.forEach { vault.deletePage(it) }
                    all.removeAll { it.id == id }
                    all += Doc(id = id, title = "", updatedAt = System.currentTimeMillis(), deleted = true)
                    vault.saveIndex(all)
                }
            }
            reloadDocs()
            screen = Screen.Home
            requestSync()
        }
    }

    /** Für das Formular: Dokumente, die zum Filter und zur Suche passen. */
    fun visibleDocs(): List<Doc> {
        val q = searchQuery.trim().lowercase()
        return docs.filter { d ->
            val cats = Categories.of(d)
            (categoryFilter == null || categoryFilter in cats) &&
                (q.isEmpty() || d.title.lowercase().contains(q) || d.categories.any { it.lowercase().contains(q) })
        }
    }

    private fun runBusy(block: suspend () -> Unit) {
        if (busy) return
        scope.launch {
            busy = true
            try {
                block()
            } catch (e: IOException) {
                message = e.message ?: e.javaClass.simpleName
            } catch (e: Exception) {
                message = e.message ?: e.javaClass.simpleName
            } finally {
                busy = false
            }
        }
    }
}

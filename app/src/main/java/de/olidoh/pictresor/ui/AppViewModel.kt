package de.olidoh.pictresor.ui

import android.app.Application
import android.content.Context
import android.app.PendingIntent
import android.content.Intent
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.util.LruCache
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.olidoh.pictresor.MainActivity
import de.olidoh.pictresor.R
import de.olidoh.pictresor.auth.NotSignedInException
import de.olidoh.pictresor.container
import de.olidoh.pictresor.crypto.BioCancelledException
import de.olidoh.pictresor.data.Categories
import de.olidoh.pictresor.data.Doc
import de.olidoh.pictresor.data.Index
import de.olidoh.pictresor.data.Rubrics
import de.olidoh.pictresor.data.ImageUtil
import de.olidoh.pictresor.data.PdfImport
import de.olidoh.pictresor.gdrive.GoogleAuth
import de.olidoh.pictresor.gdrive.GoogleNotAuthorizedException
import de.olidoh.pictresor.sync.RemoteStore
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import de.olidoh.pictresor.sync.SyncEngine
import de.olidoh.pictresor.sync.SyncKind
import de.olidoh.pictresor.sync.WebDavConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.security.GeneralSecurityException
import java.text.DateFormat
import java.util.Date
import java.util.UUID

sealed interface Screen {
    data object Setup : Screen
    data object Lock : Screen
    data object Home : Screen
    data class Edit(val docId: String?) : Screen
    data class View(val docId: String, val page: Int = 0) : Screen
    data object Settings : Screen
    data object Categories : Screen
}

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val c = app.container
    private val prefs = app.getSharedPreferences("app", Context.MODE_PRIVATE)
    private val connectivity = app.getSystemService(ConnectivityManager::class.java)
    private val indexLock = Mutex()
    private val thumbs = LruCache<String, Bitmap>(48)

    var screen by mutableStateOf<Screen>(if (c.vault.exists()) Screen.Lock else Screen.Setup)
    var docs by mutableStateOf<List<Doc>>(emptyList())
        private set

    /** Gespeicherte Rubrik-Liste; null = noch nie bearbeitet (dann gelten die Vorgaben). */
    var rubrics by mutableStateOf<Rubrics?>(null)
        private set

    /** Alle Rubriken in Anzeige-Reihenfolge. */
    val categories: List<String> get() = Categories.all(docs, rubrics)
    var busy by mutableStateOf(false)
        private set
    var syncing by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
    var accountName by mutableStateOf(prefs.getString("account", null))
        private set

    /** Gewähltes Sync-Ziel (null = nur auf diesem Gerät). */
    var syncKind by mutableStateOf(c.targets.kind())
        private set
    var lastSync by mutableStateOf(prefs.getLong("lastSync", 0L))
        private set

    /** Listenansicht statt Kacheln (bleibt gespeichert). */
    var listView by mutableStateOf(prefs.getBoolean("listView", false))
        private set

    /** Rubrik-Filter auf der Startseite: null = alle, "" = ohne Rubrik. */
    var categoryFilter by mutableStateOf<String?>(null)

    /** Suche auf der Startseite (Titel und Rubrik). */
    var searchOpen by mutableStateOf(false)
    var searchQuery by mutableStateOf("")

    fun closeSearch() {
        searchOpen = false
        searchQuery = ""
    }

    fun toggleListView() {
        listView = !listView
        prefs.edit().putBoolean("listView", listView).apply()
    }

    /** Dokument, das nach dem Entsperren geöffnet werden soll (z. B. aus einer Startbildschirm-Verknüpfung). */
    private var pendingDocId: String? = null

    /** Wird gesetzt, bevor Kamera, Galerie oder Anmeldung geöffnet werden, damit die App dabei nicht sofort sperrt. */
    var externalActivity = false

    /** Microsoft-Anmeldung läuft: solange nicht automatisch sperren und keinen Fingerabdruck-Dialog öffnen. */
    var signInPending = false

    private var syncJob: Job? = null
    private var syncAgain = false

    val signedIn get() = c.auth.signedIn
    fun hasClientId() = c.auth.hasClientId()
    fun bioAvailable() = c.bio.available()
    fun bioEnabled() = c.bio.enabled()
    val isUnlocked get() = c.vault.isUnlocked

    fun lastSyncText(): String =
        if (lastSync == 0L) "noch nie" else DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(lastSync))

    // ---------------- Einrichten / Entsperren ----------------

    fun createVault(pw: String, pw2: String) {
        when {
            pw.length < 8 -> { message = "Das Passwort muss mindestens 8 Zeichen haben."; return }
            pw != pw2 -> { message = "Die Passwörter stimmen nicht überein."; return }
        }
        runBusy {
            withContext(Dispatchers.Default) { c.vault.create(pw.toCharArray()) }
            afterUnlock()
        }
    }

    fun unlockWithPassword(pw: String) {
        if (pw.isEmpty()) return
        runBusy {
            try {
                withContext(Dispatchers.Default) { c.vault.unlock(pw.toCharArray()) }
                afterUnlock()
            } catch (e: GeneralSecurityException) {
                message = "Falsches Passwort."
            }
        }
    }

    fun unlockWithBio(activity: FragmentActivity) {
        if (!c.bio.enabled() || busy) return
        viewModelScope.launch {
            try {
                val key = c.bio.unlock(activity)
                try {
                    withContext(Dispatchers.Default) { c.vault.unlockWithKey(key) }
                } finally {
                    key.fill(0)
                }
                afterUnlock()
            } catch (e: BioCancelledException) {
                // Abgebrochen oder "Passwort verwenden" gewählt
            } catch (e: GeneralSecurityException) {
                c.bio.disable()
                message = "Fingerabdruck-Entsperren passt nicht mehr zum Tresor und wurde ausgeschaltet."
            } catch (e: Exception) {
                message = e.message
            }
        }
    }

    private suspend fun afterUnlock() {
        reloadDocs()
        val target = pendingDocId
        pendingDocId = null
        screen = if (target != null && docs.any { it.id == target }) Screen.View(target) else Screen.Home
        requestSync()
    }

    fun lock() {
        if (!c.vault.isUnlocked) return
        c.vault.lock()
        closeSearch()
        thumbs.evictAll()
        docs = emptyList()
        rubrics = null
        screen = Screen.Lock
    }

    fun openFromShortcut(docId: String) {
        if (c.vault.isUnlocked && docs.any { it.id == docId }) screen = Screen.View(docId)
        else pendingDocId = docId
    }

    // ---------------- Dokumente ----------------

    private suspend fun reloadDocs() {
        val index = withContext(Dispatchers.IO) { c.vault.load() }
        docs = index.docs.filterNot { it.deleted }.sortedBy { it.title.lowercase() }
        rubrics = index.rubrics
    }

    fun doc(id: String): Doc? = docs.find { it.id == id }

    fun newCaptureUri(): Uri {
        val ctx = getApplication<Application>()
        val dir = File(ctx.cacheDir, "capture").apply { mkdirs() }
        val file = File(dir, "aufnahme.jpg")
        return FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", file)
    }

    /**
     * Liest ein Bild oder eine PDF-Datei (Kamera, Galerie oder Dateiauswahl) ein, verschlüsselt jede Seite
     * als Bild und löscht die unverschlüsselte Kamera-Datei.
     */
    fun importFile(uri: Uri, onAdded: (List<String>) -> Unit) {
        runBusy {
            val ctx = getApplication<Application>()
            val ids = withContext(Dispatchers.IO) {
                try {
                    val type = ctx.contentResolver.getType(uri).orEmpty()
                    val isPdf = type == "application/pdf" || uri.toString().lowercase().endsWith(".pdf")
                    if (isPdf) {
                        val pages = PdfImport.render(ctx, uri)
                        pages.map { c.vault.addPage(it) }
                    } else {
                        val raw = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                            ?: throw java.io.IOException("Datei konnte nicht geöffnet werden")
                        listOf(c.vault.addPage(ImageUtil.normalize(raw)))
                    }
                } finally {
                    File(ctx.cacheDir, "capture").listFiles()?.forEach { it.delete() }
                }
            }
            if (ids.size > 1) message = "${ids.size} Seiten aus der PDF übernommen."
            onAdded(ids)
        }
    }

    fun discardPages(ids: Collection<String>) {
        viewModelScope.launch(Dispatchers.IO) { ids.forEach { c.vault.deletePage(it) } }
    }

    fun saveDoc(id: String?, title: String, categories: List<String>, pages: List<String>, addedInSession: Collection<String>) {
        runBusy {
            val docId = id ?: UUID.randomUUID().toString()
            withContext(Dispatchers.IO) {
                indexLock.withLock {
                    val all = c.vault.loadIndex().toMutableList()
                    val old = all.find { it.id == docId }
                    val removed = (old?.pages.orEmpty() + addedInSession).toSet() - pages.toSet()
                    removed.forEach { c.vault.deletePage(it) }
                    val doc = Doc(
                        id = docId,
                        title = title.trim().ifBlank { "Ohne Titel" },
                        pages = pages,
                        categories = categories,
                        updatedAt = System.currentTimeMillis(),
                    )
                    all.removeAll { it.id == docId }
                    all += doc
                    c.vault.saveIndex(all)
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
                    val all = c.vault.loadIndex().toMutableList()
                    all.find { it.id == id }?.pages?.forEach { c.vault.deletePage(it) }
                    all.removeAll { it.id == id }
                    all += Doc(id = id, title = "", updatedAt = System.currentTimeMillis(), deleted = true)
                    c.vault.saveIndex(all)
                }
            }
            runCatching { ShortcutManagerCompat.disableShortcuts(getApplication(), listOf(shortcutId(id)), "Dokument gelöscht") }
            reloadDocs()
            screen = Screen.Home
            requestSync()
        }
    }

    // ---------------- Rubriken ----------------

    /**
     * Ändert das Inhaltsverzeichnis unter Sperre: [docFn] liefert für ein Dokument die neuen Rubriken
     * (oder null = unverändert), [namesFn] die neue Rubrik-Liste (oder null = Liste nicht anfassen).
     */
    private fun editCategories(
        done: String?,
        namesFn: ((List<String>) -> List<String>)?,
        docFn: (Doc) -> List<String>?,
    ) {
        runBusy {
            withContext(Dispatchers.IO) {
                indexLock.withLock {
                    val index = c.vault.load()
                    val now = System.currentTimeMillis()
                    val docs = index.docs.map { d ->
                        if (d.deleted) return@map d
                        val cats = docFn(d)?.map { it.trim() }?.filter { it.isNotEmpty() }?.distinct()
                        if (cats == null || cats == d.categories) d else d.copy(categories = cats, updatedAt = now)
                    }
                    val rubrics = if (namesFn == null) index.rubrics else {
                        val current = Categories.all(index.docs.filterNot { it.deleted }, index.rubrics)
                        Rubrics(namesFn(current).map { it.trim() }.filter { it.isNotEmpty() }.distinct(), now)
                    }
                    c.vault.save(Index(docs, rubrics))
                }
            }
            reloadDocs()
            if (done != null) message = done
            requestSync()
        }
    }

    private fun checkName(name: String, except: String? = null): String? {
        val n = name.trim()
        return when {
            n.isEmpty() -> { message = "Bitte einen Namen eingeben."; null }
            n.equals(Categories.NONE_LABEL, ignoreCase = true) -> { message = "„${Categories.NONE_LABEL}“ ist reserviert."; null }
            n != except && categories.any { it.equals(n, ignoreCase = true) && it != except } -> {
                message = "Die Rubrik „$n“ gibt es schon."; null
            }
            else -> n.take(Categories.MAX_LENGTH)
        }
    }

    fun addCategory(name: String) {
        val n = checkName(name) ?: return
        editCategories("Rubrik „$n“ angelegt.", { it + n }) { null }
    }

    /** Benennt eine Rubrik um; alle Dokumente darin wandern mit. */
    fun renameCategory(old: String, new: String) {
        val n = checkName(new, except = old) ?: return
        if (n == old) return
        if (categoryFilter == old) categoryFilter = n
        editCategories(
            "Rubrik in „$n“ umbenannt.",
            { names -> names.map { if (it == old) n else it } },
        ) { d -> if (old in d.categories) d.categories.map { if (it == old) n else it } else null }
    }

    /** Löscht eine Rubrik; die Dokumente bleiben erhalten und verlieren nur diese Zuordnung. */
    fun deleteCategory(name: String) {
        if (categoryFilter == name) categoryFilter = null
        editCategories("Rubrik „$name“ gelöscht.", { names -> names - name }) { d ->
            if (name in d.categories) d.categories - name else null
        }
    }

    fun moveCategory(name: String, up: Boolean) {
        editCategories(null, { names ->
            val i = names.indexOf(name)
            val j = if (up) i - 1 else i + 1
            if (i < 0 || j !in names.indices) names
            else names.toMutableList().apply { add(j, removeAt(i)) }
        }) { null }
    }

    /** Ordnet ein Dokument einer oder mehreren Rubriken zu (verschieben bzw. zusätzlich verknüpfen). */
    fun setDocCategories(docId: String, categories: List<String>) {
        editCategories("Rubriken geändert.", null) { d -> if (d.id == docId) categories else null }
    }

    fun docCount(category: String): Int = docs.count { category in it.categories }

    /** Entschlüsselt eine Seite und liefert sie als Bild (verkleinert auf ungefähr [maxPx]); null = nicht vorhanden. */
    suspend fun bitmap(pageId: String, maxPx: Int): Bitmap? {
        val key = "$pageId@$maxPx"
        thumbs.get(key)?.let { return it }
        val bmp = withContext(Dispatchers.IO) {
            runCatching { c.vault.readPage(pageId)?.let { ImageUtil.decode(it, maxPx) } }.getOrNull()
        } ?: return null
        if (maxPx <= 600) thumbs.put(key, bmp)
        return bmp
    }

    fun pinShortcut(doc: Doc) {
        val ctx = getApplication<Application>()
        if (!ShortcutManagerCompat.isRequestPinShortcutSupported(ctx)) {
            message = "Der Startbildschirm unterstützt keine Verknüpfungen."
            return
        }
        val intent = Intent(ctx, MainActivity::class.java)
            .setAction(Intent.ACTION_VIEW)
            .putExtra(MainActivity.EXTRA_DOC_ID, doc.id)
        val info = ShortcutInfoCompat.Builder(ctx, shortcutId(doc.id))
            .setShortLabel(doc.title.take(24))
            .setIcon(IconCompat.createWithResource(ctx, R.mipmap.ic_launcher))
            .setIntent(intent)
            .build()
        ShortcutManagerCompat.requestPinShortcut(ctx, info, null)
    }

    private fun shortcutId(docId: String) = "doc_$docId"

    // ---------------- Synchronisierung ----------------

    fun signInIntent(): Intent {
        externalActivity = true
        signInPending = true
        return c.auth.buildSignInIntent()
    }

    fun onSignInResult(data: Intent?) {
        signInPending = false
        // Bewusst ohne runBusy: das Ergebnis darf nie verworfen werden, auch wenn gerade etwas anderes läuft.
        viewModelScope.launch {
            val result = c.auth.handleSignInResult(data)
            result.exceptionOrNull()?.let { message = "Anmeldung fehlgeschlagen: ${it.message}"; return@launch }
            c.targets.useOneDrive()
            syncKind = SyncKind.ONEDRIVE
            val name = c.graph.accountName()
            setAccount(name)
            if (!c.vault.exists()) restoreHeader(c.graph) else if (c.vault.isUnlocked) requestSync()
        }
    }

    /** Google-Drive-Verbindung starten; [showConsent] zeigt bei Bedarf den Google-Dialog. */
    fun connectGoogle(showConsent: (PendingIntent) -> Unit) {
        runBusy {
            val outcome = try {
                c.google.begin()
            } catch (e: ApiException) {
                message = if (e.statusCode == CommonStatusCodes.DEVELOPER_ERROR)
                    "Google Drive ist für diese App noch nicht freigeschaltet (OAuth-Client in der Google Cloud Console fehlt oder SHA-1 passt nicht)."
                else "Google Drive nicht erreichbar: ${e.message}"
                return@runBusy
            } catch (e: Exception) {
                message = "Google Drive nicht erreichbar: ${e.message}"
                return@runBusy
            }
            when (outcome) {
                is GoogleAuth.Outcome.NeedsConsent -> {
                    externalActivity = true
                    signInPending = true
                    showConsent(outcome.intent)
                }
                GoogleAuth.Outcome.Authorized -> onGoogleAuthorized()
            }
        }
    }

    fun onGoogleResult(data: Intent?) {
        signInPending = false
        c.google.finish(data).exceptionOrNull()?.let { message = "Google-Freigabe fehlgeschlagen: ${it.message}"; return }
        viewModelScope.launch { onGoogleAuthorized() }
    }

    private suspend fun onGoogleAuthorized() {
        c.targets.useGoogleDrive()
        syncKind = SyncKind.GOOGLE_DRIVE
        setAccount(c.drive.accountName())
        if (!c.vault.exists()) restoreHeader(c.drive)
        else {
            message = "Mit Google Drive verbunden."
            if (c.vault.isUnlocked) requestSync()
        }
    }

    /** Formular für Nextcloud bzw. Synology NAS öffnen (null = geschlossen). */
    var webDavForm by mutableStateOf<SyncKind?>(null)

    fun savedWebDavConfig(kind: SyncKind): WebDavConfig =
        c.targets.webDavConfig()?.takeIf { it.kind == kind } ?: WebDavConfig(kind, "", "", WebDavConfig.defaultFolder(kind))

    /** Verbindung zu Nextcloud oder Synology prüfen und als Sync-Ziel übernehmen. */
    fun connectWebDav(config: WebDavConfig, password: String) {
        when {
            config.server.isBlank() -> { message = "Bitte die Server-Adresse eingeben."; return }
            config.user.isBlank() -> { message = "Bitte den Benutzernamen eingeben."; return }
            password.isEmpty() -> { message = "Bitte das Passwort eingeben."; return }
            config.folderSegments().isEmpty() -> { message = "Bitte einen Ordner angeben."; return }
        }
        runBusy {
            val store = try {
                withContext(Dispatchers.IO) { c.targets.buildWebDav(config, password).also { it.check() } }
            } catch (e: Exception) {
                message = "${config.kind.label} nicht erreichbar: ${e.message}"
                return@runBusy
            }
            c.targets.useWebDav(store, password)
            syncKind = config.kind
            setAccount(config.account())
            webDavForm = null
            if (!c.vault.exists()) restoreHeader(store)
            else {
                message = "Mit ${config.kind.label} verbunden."
                if (c.vault.isUnlocked) requestSync()
            }
        }
    }

    private fun setAccount(name: String?) {
        accountName = name
        prefs.edit().putString("account", name).apply()
    }

    /** Neues Gerät: Tresor-Kopf aus dem Sync-Ziel laden, danach mit dem bisherigen Passwort entsperren. */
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
        withContext(Dispatchers.IO) { c.vault.importHeader(bytes) }
        message = "Tresor gefunden. Jetzt mit deinem bisherigen Passwort entsperren."
        screen = Screen.Lock
    }

    fun disconnect() {
        val label = syncKind?.label ?: return
        c.targets.disconnect()
        syncKind = null
        setAccount(null)
        message = "Von $label getrennt. Die Daten auf dem Gerät bleiben erhalten."
    }

    /** Wartet ein Abgleich darauf, dass wieder Netz da ist? */
    private var syncWhenOnline = false

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            viewModelScope.launch { if (syncWhenOnline) requestSync() }
        }
    }

    init {
        runCatching { connectivity.registerDefaultNetworkCallback(networkCallback) }
    }

    override fun onCleared() {
        runCatching { connectivity.unregisterNetworkCallback(networkCallback) }
    }

    private fun isOnline(): Boolean {
        val caps = connectivity.getNetworkCapabilities(connectivity.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    fun requestSync(manual: Boolean = false) {
        if (!c.vault.isUnlocked) return
        val store = c.targets.current()
        if (store == null) {
            if (manual) message = when (syncKind) {
                SyncKind.ONEDRIVE -> "OneDrive-Anmeldung abgelaufen. Bitte in den Einstellungen neu verbinden."
                else -> "Bitte zuerst in den Einstellungen ein Sync-Ziel verbinden."
            }
            return
        }
        // Ohne Netz still warten: die Daten liegen vollständig auf dem Gerät, abgeglichen wird, sobald wieder Netz da ist.
        if (!isOnline()) {
            syncWhenOnline = true
            if (manual) message = "Keine Internetverbindung. Abgeglichen wird automatisch, sobald wieder Netz da ist."
            return
        }
        syncWhenOnline = false
        if (syncJob?.isActive == true) {
            syncAgain = true
            return
        }
        syncJob = viewModelScope.launch {
            syncing = true
            try {
                do {
                    syncAgain = false
                    val result = indexLock.withLock { c.sync.run(store) }
                    lastSync = System.currentTimeMillis()
                    prefs.edit().putLong("lastSync", lastSync).apply()
                    if (c.vault.isUnlocked) reloadDocs()
                    if (result.passwordChanged) message = "Das Passwort wurde auf einem anderen Gerät geändert und übernommen."
                    else if (manual) message = "Synchronisiert (${result.uploaded} hoch, ${result.downloaded} herunter)."
                } while (syncAgain && c.vault.isUnlocked)
            } catch (e: NotSignedInException) {
                message = "OneDrive-Anmeldung abgelaufen. Bitte in den Einstellungen neu verbinden."
            } catch (e: GoogleNotAuthorizedException) {
                message = e.message
            } catch (e: IllegalStateException) {
                // Tresor wurde während des Abgleichs gesperrt
            } catch (e: Exception) {
                if (!manual && !isOnline()) syncWhenOnline = true // Netz während des Abgleichs weggefallen
                else message = "Synchronisierung fehlgeschlagen: ${e.message}"
            } finally {
                syncing = false
            }
        }
    }

    // ---------------- Einstellungen ----------------

    fun setBio(activity: FragmentActivity, on: Boolean) {
        if (!on) {
            c.bio.disable()
            message = "Fingerabdruck-Entsperren ausgeschaltet."
            return
        }
        viewModelScope.launch {
            val key = c.vault.dataKeyBytes()
            try {
                c.bio.enable(activity, key)
                message = "Fingerabdruck-Entsperren eingeschaltet."
            } catch (e: BioCancelledException) {
                c.bio.disable()
            } catch (e: Exception) {
                c.bio.disable()
                message = "Fingerabdruck konnte nicht eingerichtet werden: ${e.message}"
            } finally {
                key.fill(0)
            }
        }
    }

    fun changePassword(old: String, new: String, new2: String, onDone: () -> Unit) {
        when {
            new.length < 8 -> { message = "Das neue Passwort muss mindestens 8 Zeichen haben."; return }
            new != new2 -> { message = "Die neuen Passwörter stimmen nicht überein."; return }
        }
        runBusy {
            try {
                withContext(Dispatchers.Default) { c.vault.changePassword(old.toCharArray(), new.toCharArray()) }
                message = "Passwort geändert."
                onDone()
                requestSync()
            } catch (e: GeneralSecurityException) {
                message = "Das bisherige Passwort ist falsch."
            }
        }
    }

    private fun runBusy(block: suspend () -> Unit) {
        if (busy) return
        viewModelScope.launch {
            busy = true
            try {
                block()
            } catch (e: Exception) {
                message = e.message ?: e.javaClass.simpleName
            } finally {
                busy = false
            }
        }
    }
}

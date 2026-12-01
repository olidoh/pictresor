package de.olidoh.pictresor

import android.app.Application
import android.content.Context
import de.olidoh.pictresor.auth.AuthManager
import de.olidoh.pictresor.crypto.BioLock
import de.olidoh.pictresor.data.Vault
import de.olidoh.pictresor.gdrive.DriveClient
import de.olidoh.pictresor.gdrive.GoogleAuth
import de.olidoh.pictresor.onedrive.GraphClient
import de.olidoh.pictresor.sync.SyncEngine
import de.olidoh.pictresor.sync.SyncTargets
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

class PicTresorApp : Application() {
    lateinit var container: Container
        private set

    override fun onCreate() {
        super.onCreate()
        container = Container(this)
    }
}

class Container(context: Context) {
    val vault = Vault(File(context.filesDir, "vault"))
    val bio = BioLock(context)
    val auth = AuthManager(context)
    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()
    val graph = GraphClient(http) { auth.accessToken() }
    val google = GoogleAuth(context)
    val drive = DriveClient(http, { google.accessToken() }, { google.invalidate(it) })
    val targets = SyncTargets(context, auth, graph, drive, http)
    val sync = SyncEngine(vault)
}

val Context.container: Container get() = (applicationContext as PicTresorApp).container

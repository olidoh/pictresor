package de.olidoh.pictresor

import android.app.Application
import android.content.Context
import de.olidoh.pictresor.auth.AuthManager
import de.olidoh.pictresor.crypto.BioLock
import de.olidoh.pictresor.data.Vault
import de.olidoh.pictresor.onedrive.GraphClient
import de.olidoh.pictresor.onedrive.SyncEngine
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class PicTresorApp : Application() {
    lateinit var container: Container
        private set

    override fun onCreate() {
        super.onCreate()
        de.olidoh.pictresor.diag.Diag.init(this)
        container = Container(this)
    }
}

class Container(context: Context) {
    val vault = Vault(context)
    val bio = BioLock(context)
    val auth = AuthManager(context)
    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()
    val graph = GraphClient(http, auth)
    val sync = SyncEngine(vault, graph)
}

val Context.container: Container get() = (applicationContext as PicTresorApp).container

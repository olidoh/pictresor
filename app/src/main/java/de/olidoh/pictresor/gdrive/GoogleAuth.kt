package de.olidoh.pictresor.gdrive

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.GoogleAuthUtil
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

class GoogleNotAuthorizedException :
    Exception("Google-Drive-Zugriff abgelaufen. Bitte in den Einstellungen neu verbinden.")

/**
 * Zugriff auf den versteckten App-Ordner in Google Drive (Scope drive.appdata) über die
 * Google-Play-Dienste. Google erkennt die App an Paketname und Signatur; eine Client-ID ist nicht nötig.
 * Die App sieht nur ihren eigenen Ordner, nicht die übrigen Dateien im Drive.
 */
class GoogleAuth(context: Context) {
    private val appContext = context.applicationContext
    private val client = Identity.getAuthorizationClient(appContext)
    private val request = AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(SCOPE))).build()

    sealed interface Outcome {
        data object Authorized : Outcome
        class NeedsConsent(val intent: PendingIntent) : Outcome
    }

    /** Erster Schritt der Verbindung: entweder schon erlaubt oder es muss ein Google-Dialog gezeigt werden. */
    suspend fun begin(): Outcome {
        val result = client.authorize(request).await()
        val pending = result.pendingIntent
        return if (result.hasResolution() && pending != null) Outcome.NeedsConsent(pending) else Outcome.Authorized
    }

    /** Ergebnis des Google-Dialogs auswerten. */
    fun finish(data: Intent?): Result<Unit> = runCatching {
        val result: AuthorizationResult = client.getAuthorizationResultFromIntent(data)
        if (result.accessToken == null) throw Exception("Google hat keinen Zugriff erteilt")
    }

    /** Gültiges Access-Token ohne Dialog (die Google-Play-Dienste erneuern es selbst). */
    suspend fun accessToken(): String {
        val result = client.authorize(request).await()
        if (result.hasResolution()) throw GoogleNotAuthorizedException()
        return result.accessToken ?: throw GoogleNotAuthorizedException()
    }

    /** Abgelaufenes Token verwerfen, damit beim nächsten Mal ein frisches kommt. */
    suspend fun invalidate(token: String) = withContext(Dispatchers.IO) {
        runCatching { GoogleAuthUtil.clearToken(appContext, token) }
        Unit
    }

    companion object {
        const val SCOPE = "https://www.googleapis.com/auth/drive.appdata"
    }
}

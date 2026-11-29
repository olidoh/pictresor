package de.olidoh.pictresor.auth

import android.content.Context
import android.content.Intent
import android.net.Uri
import de.olidoh.pictresor.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import net.openid.appauth.AuthState
import net.openid.appauth.AuthorizationException
import net.openid.appauth.AuthorizationRequest
import net.openid.appauth.AuthorizationResponse
import net.openid.appauth.AuthorizationService
import net.openid.appauth.AuthorizationServiceConfiguration
import net.openid.appauth.ResponseTypeValues
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class NotSignedInException : Exception("Nicht bei OneDrive angemeldet")

/**
 * Anmeldung beim Microsoft-Konto per OAuth 2.0 (Authorization Code + PKCE) über AppAuth – wie in modplayer.
 * Die Redirect-URI hängt nicht von der Signatur ab. Die App erhält nur Zugriff auf ihren eigenen
 * App-Ordner in OneDrive (Apps/pictresor), nicht auf die übrigen Dateien.
 */
class AuthManager(context: Context) {
    private val prefs = context.getSharedPreferences("auth", Context.MODE_PRIVATE)
    private val service by lazy { AuthorizationService(context.applicationContext) }
    private val lock = Any()

    private var state: AuthState = prefs.getString(KEY_STATE, null)
        ?.let { runCatching { AuthState.jsonDeserialize(it) }.getOrNull() } ?: AuthState()

    private val _signedIn = MutableStateFlow(state.isAuthorized)
    val signedIn: StateFlow<Boolean> = _signedIn

    private val config = AuthorizationServiceConfiguration(
        Uri.parse("https://login.microsoftonline.com/common/oauth2/v2.0/authorize"),
        Uri.parse("https://login.microsoftonline.com/common/oauth2/v2.0/token"),
    )

    fun hasClientId(): Boolean = BuildConfig.MS_CLIENT_ID.isNotBlank()

    fun buildSignInIntent(): Intent {
        val request = AuthorizationRequest.Builder(
            config,
            BuildConfig.MS_CLIENT_ID,
            ResponseTypeValues.CODE,
            Uri.parse(REDIRECT_URI),
        )
            .setScope(SCOPES)
            .setPrompt("select_account")
            .build()
        return service.getAuthorizationRequestIntent(request)
    }

    suspend fun handleSignInResult(data: Intent?): Result<Unit> {
        if (data == null) return Result.failure(Exception("Anmeldung abgebrochen (keine Daten)"))
        val response = AuthorizationResponse.fromIntent(data)
        val error = AuthorizationException.fromIntent(data)
        de.olidoh.pictresor.diag.Diag.log("Anmeldung: Antwort=${response != null}, Fehler=${error?.let { "Typ ${it.type} Code ${it.code} ${it.error} ${it.errorDescription}" }}")
        if (response == null) {
            val text = when {
                error == null -> "Anmeldung abgebrochen"
                error.type == AuthorizationException.TYPE_GENERAL_ERROR && error.code == 1 ->
                    "Die Anmeldeseite wurde ohne Rückmeldung geschlossen (Code 1)"
                else -> listOfNotNull(error.error, error.errorDescription).joinToString(": ")
                    .ifBlank { "Fehler" } + " (Typ ${error.type}, Code ${error.code})"
            }
            return Result.failure(Exception(text))
        }
        val newState = AuthState(response, error)
        return suspendCancellableCoroutine { cont ->
            service.performTokenRequest(response.createTokenExchangeRequest()) { token, ex ->
                newState.update(token, ex)
                if (token != null) {
                    synchronized(lock) { state = newState; save() }
                    cont.resume(Result.success(Unit))
                } else {
                    de.olidoh.pictresor.diag.Diag.log("Anmeldung: Token-Abruf fehlgeschlagen: ${ex?.error} ${ex?.errorDescription}")
                    cont.resume(Result.failure(Exception(ex?.errorDescription ?: "Token konnte nicht abgerufen werden")))
                }
            }
        }
    }

    /** Liefert ein gültiges Access-Token und erneuert es bei Bedarf. */
    suspend fun accessToken(): String {
        val current = synchronized(lock) { state }
        if (!current.isAuthorized) throw NotSignedInException()
        return suspendCancellableCoroutine { cont ->
            current.performActionWithFreshTokens(service) { token, _, ex ->
                synchronized(lock) { save() }
                when {
                    token != null -> cont.resume(token)
                    ex != null && ex.type == AuthorizationException.TYPE_OAUTH_TOKEN_ERROR -> {
                        signOut()
                        cont.resumeWithException(NotSignedInException())
                    }
                    else -> cont.resumeWithException(IOException(ex?.message ?: "Kein Token", ex))
                }
            }
        }
    }

    fun signOut() {
        synchronized(lock) {
            state = AuthState()
            save()
        }
    }

    private fun save() {
        prefs.edit().putString(KEY_STATE, state.jsonSerializeString()).apply()
        _signedIn.value = state.isAuthorized
    }

    companion object {
        const val REDIRECT_URI = "de.olidoh.pictresor://auth"
        const val SCOPES = "Files.ReadWrite.AppFolder offline_access User.Read"
        private const val KEY_STATE = "state"
    }
}

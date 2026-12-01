package de.olidoh.pictresor.crypto

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.suspendCancellableCoroutine
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class BioCancelledException(message: String) : Exception(message)
class BioInvalidatedException :
    Exception("Fingerabdruck-Entsperren wurde zurückgesetzt (neue Fingerabdrücke registriert). Bitte mit Passwort entsperren und neu einschalten.")

/**
 * Entsperren per Fingerabdruck/Gesicht: Der Datenschlüssel des Tresors wird zusätzlich mit einem
 * Schlüssel aus dem Android-Keystore verschlüsselt, der nur nach erfolgreicher biometrischer
 * Prüfung benutzbar ist und bei neu registrierten Fingerabdrücken ungültig wird.
 */
class BioLock(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = context.getSharedPreferences("bio", Context.MODE_PRIVATE)
    private val options = context.getSharedPreferences("bio_options", Context.MODE_PRIVATE)

    private fun strongAvailable(): Boolean =
        BiometricManager.from(appContext).canAuthenticate(BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS

    /** Gerät hat nur "schwache" Biometrie (z. B. Gesichtserkennung beim Samsung Galaxy Tab). */
    fun weakOnly(): Boolean =
        !strongAvailable() &&
            BiometricManager.from(appContext).canAuthenticate(BIOMETRIC_WEAK) == BiometricManager.BIOMETRIC_SUCCESS

    /**
     * Bewusst eingeschaltete, weniger sichere Variante: Gesichtserkennung (Klasse 2) gibt den Tresor frei.
     * Der Keystore-Schlüssel ist dann nicht an die Biometrie gebunden, die Prüfung erfolgt nur durch die App.
     */
    fun weakAllowed(): Boolean = options.getBoolean(KEY_ALLOW_WEAK, false)

    fun setWeakAllowed(allowed: Boolean) {
        options.edit().putBoolean(KEY_ALLOW_WEAK, allowed).apply()
        if (!allowed && prefs.getBoolean(KEY_WEAK, false)) disable()
    }

    private fun weakEnrolled(): Boolean =
        BiometricManager.from(appContext).canAuthenticate(BIOMETRIC_WEAK) == BiometricManager.BIOMETRIC_SUCCESS

    fun available(): Boolean = strongAvailable() || (weakAllowed() && weakOnly())

    /**
     * Erklärt, warum das Entsperren per Biometrie nicht angeboten wird (null = verfügbar).
     * Der Tresorschlüssel ist an einen Keystore-Schlüssel gebunden, den nur "starke" Biometrie
     * (Klasse 3, z. B. Fingerabdruck) freigeben kann. Die Gesichtserkennung vieler Geräte
     * (u. a. Samsung Galaxy Tab) gilt nur als "schwach" und reicht dafür nicht.
     */
    fun unavailableReason(): String? {
        val manager = BiometricManager.from(appContext)
        val strong = manager.canAuthenticate(BIOMETRIC_STRONG)
        if (strong == BiometricManager.BIOMETRIC_SUCCESS) return null
        val weak = manager.canAuthenticate(BIOMETRIC_WEAK)
        return when {
            weak == BiometricManager.BIOMETRIC_SUCCESS && weakAllowed() -> null
            weak == BiometricManager.BIOMETRIC_SUCCESS ->
                "Auf diesem Gerät ist nur eine Gesichtserkennung eingerichtet. Android stuft sie als weniger sicher ein. Du kannst sie unten bewusst erlauben oder einen Fingerabdruck registrieren."
            strong == BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED ->
                "Auf diesem Gerät ist noch kein Fingerabdruck registriert. Bitte in den Android-Einstellungen unter Sicherheit einen Fingerabdruck einrichten."
            strong == BiometricManager.BIOMETRIC_ERROR_SECURITY_UPDATE_REQUIRED ->
                "Für das Entsperren per Fingerabdruck ist ein Android-Sicherheitsupdate nötig."
            strong == BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE ->
                "Der Fingerabdrucksensor ist gerade nicht verfügbar. Bitte später erneut versuchen."
            else ->
                "Dieses Gerät hat keinen sicheren Fingerabdrucksensor (Android-Biometrie Klasse 3)."
        }
    }

    fun enabled(): Boolean {
        if (!prefs.contains(KEY_DATA)) return false
        return if (prefs.getBoolean(KEY_WEAK, false)) weakAllowed() && weakEnrolled() else strongAvailable()
    }

    suspend fun enable(activity: FragmentActivity, dataKey: ByteArray) {
        disable()
        if (!strongAvailable()) {
            if (!(weakAllowed() && weakOnly())) throw IllegalStateException(unavailableReason() ?: "Biometrie nicht verfügbar")
            authenticateWeak(activity, "Gesichtserkennung einrichten")
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, createKey(weak = true))
            val enc = cipher.doFinal(dataKey)
            prefs.edit()
                .putBoolean(KEY_WEAK, true)
                .putString(KEY_IV, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
                .putString(KEY_DATA, Base64.encodeToString(enc, Base64.NO_WRAP))
                .apply()
            return
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, createKey())
        val authed = authenticate(activity, cipher, "Fingerabdruck einrichten")
        val enc = authed.doFinal(dataKey)
        prefs.edit()
            .putString(KEY_IV, Base64.encodeToString(authed.iv, Base64.NO_WRAP))
            .putString(KEY_DATA, Base64.encodeToString(enc, Base64.NO_WRAP))
            .apply()
    }

    /** Liefert den Datenschlüssel nach erfolgreicher biometrischer Prüfung. */
    suspend fun unlock(activity: FragmentActivity): ByteArray {
        val iv = Base64.decode(prefs.getString(KEY_IV, null) ?: throw BioInvalidatedException(), Base64.NO_WRAP)
        val data = Base64.decode(prefs.getString(KEY_DATA, null) ?: throw BioInvalidatedException(), Base64.NO_WRAP)
        val key = existingKey() ?: run { disable(); throw BioInvalidatedException() }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        if (prefs.getBoolean(KEY_WEAK, false)) {
            authenticateWeak(activity, "PicTresor entsperren")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
            return cipher.doFinal(data)
        }
        try {
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        } catch (e: KeyPermanentlyInvalidatedException) {
            disable()
            throw BioInvalidatedException()
        }
        return authenticate(activity, cipher, "PicTresor entsperren").doFinal(data)
    }

    fun disable() {
        prefs.edit().clear().apply()
        deleteKey()
    }

    private suspend fun authenticate(activity: FragmentActivity, cipher: Cipher, title: String): Cipher =
        suspendCancellableCoroutine { cont ->
            val prompt = BiometricPrompt(
                activity,
                ContextCompat.getMainExecutor(activity),
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                        val c = result.cryptoObject?.cipher
                        if (c != null) cont.resume(c)
                        else cont.resumeWithException(BioCancelledException("Keine Schlüsselfreigabe erhalten"))
                    }

                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                        if (cont.isActive) cont.resumeWithException(BioCancelledException(errString.toString()))
                    }
                },
            )
            val info = BiometricPrompt.PromptInfo.Builder()
                .setTitle(title)
                .setNegativeButtonText("Passwort verwenden")
                .setAllowedAuthenticators(BIOMETRIC_STRONG)
                .build()
            prompt.authenticate(info, BiometricPrompt.CryptoObject(cipher))
            cont.invokeOnCancellation { prompt.cancelAuthentication() }
        }

    /** Prüfung per schwacher Biometrie ohne Schlüsselbindung (nur für die bewusst erlaubte Gesichtserkennung). */
    private suspend fun authenticateWeak(activity: FragmentActivity, title: String) =
        suspendCancellableCoroutine<Unit> { cont ->
            val prompt = BiometricPrompt(
                activity,
                ContextCompat.getMainExecutor(activity),
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                        if (cont.isActive) cont.resume(Unit)
                    }

                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                        if (cont.isActive) cont.resumeWithException(BioCancelledException(errString.toString()))
                    }
                },
            )
            val info = BiometricPrompt.PromptInfo.Builder()
                .setTitle(title)
                .setNegativeButtonText("Passwort verwenden")
                .setAllowedAuthenticators(BIOMETRIC_WEAK)
                .build()
            prompt.authenticate(info)
            cont.invokeOnCancellation { prompt.cancelAuthentication() }
        }

    private fun keyStore(): KeyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun existingKey(): SecretKey? = keyStore().getKey(ALIAS, null) as SecretKey?

    private fun deleteKey() {
        runCatching { keyStore().deleteEntry(ALIAS) }
    }

    private fun createKey(weak: Boolean = false): SecretKey {
        val builder = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
        if (weak) {
            // Schwache Biometrie kann Keystore-Schlüssel nicht freigeben: Schlüssel bleibt im Keystore, aber ohne Bindung.
            return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
                .apply { init(builder.build()) }
                .generateKey()
        }
        builder
            .setUserAuthenticationRequired(true)
            .setInvalidatedByBiometricEnrollment(true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
        }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            .apply { init(builder.build()) }
            .generateKey()
    }

    companion object {
        private const val ALIAS = "pictresor_bio"
        private const val KEY_IV = "iv"
        private const val KEY_DATA = "data"
        private const val KEY_WEAK = "weak"
        private const val KEY_ALLOW_WEAK = "allow_weak"
    }
}

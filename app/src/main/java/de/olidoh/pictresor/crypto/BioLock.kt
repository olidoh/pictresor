package de.olidoh.pictresor.crypto

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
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

    fun available(): Boolean =
        BiometricManager.from(appContext).canAuthenticate(BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS

    fun enabled(): Boolean = prefs.contains(KEY_DATA) && available()

    suspend fun enable(activity: FragmentActivity, dataKey: ByteArray) {
        deleteKey()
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

    private fun keyStore(): KeyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun existingKey(): SecretKey? = keyStore().getKey(ALIAS, null) as SecretKey?

    private fun deleteKey() {
        runCatching { keyStore().deleteEntry(ALIAS) }
    }

    private fun createKey(): SecretKey {
        val builder = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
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
    }
}

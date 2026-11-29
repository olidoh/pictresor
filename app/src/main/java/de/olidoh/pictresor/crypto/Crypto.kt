package de.olidoh.pictresor.crypto

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Verschlüsselung des Tresors.
 *
 * - Alle Bilder und das Inhaltsverzeichnis werden mit einem zufälligen 256-Bit-Datenschlüssel
 *   per AES-256-GCM verschlüsselt (Format: 12 Byte IV + Chiffretext + 16 Byte Prüfsumme).
 * - Der Datenschlüssel selbst wird mit einem aus dem App-Passwort abgeleiteten Schlüssel
 *   (PBKDF2-HMAC-SHA256) verschlüsselt und in vault.json abgelegt.
 * - Jede Datei bekommt ihren Namen als "Associated Data" mit, damit verschlüsselte Dateien
 *   nicht unbemerkt vertauscht werden können.
 */
object Crypto {
    private val random = SecureRandom()
    private const val IV_LEN = 12
    private const val TAG_BITS = 128

    fun randomBytes(n: Int): ByteArray = ByteArray(n).also { random.nextBytes(it) }

    fun deriveKey(password: CharArray, salt: ByteArray, iterations: Int): SecretKey {
        val spec = PBEKeySpec(password, salt, iterations, 256)
        try {
            val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            return SecretKeySpec(bytes, "AES")
        } finally {
            spec.clearPassword()
        }
    }

    fun encrypt(key: SecretKey, plain: ByteArray, aad: String): ByteArray {
        val iv = randomBytes(IV_LEN)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
        c.updateAAD(aad.toByteArray())
        return iv + c.doFinal(plain)
    }

    /** Wirft eine GeneralSecurityException (AEADBadTagException), wenn Schlüssel oder Daten nicht passen. */
    fun decrypt(key: SecretKey, data: ByteArray, aad: String): ByteArray {
        require(data.size > IV_LEN) { "Datei beschädigt" }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, data, 0, IV_LEN))
        c.updateAAD(aad.toByteArray())
        return c.doFinal(data, IV_LEN, data.size - IV_LEN)
    }
}

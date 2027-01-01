package com.sunnyssh.app.security

import java.security.MessageDigest
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * AES-256-GCM envelope used by the Android Keystore vault. AAD binds ciphertext
 * to its logical field name. Pure JVM-testable (no Android imports).
 */
object AesGcmBox {
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128

    fun encrypt(key: SecretKey, aad: ByteArray, plaintext: ByteArray): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        cipher.updateAAD(aad)
        val iv = cipher.iv
        require(iv.size == IV_BYTES) { "Unexpected GCM IV length" }
        val ciphertext = cipher.doFinal(plaintext)
        return "v1:" + Base64.getEncoder().encodeToString(iv) + ":" +
            Base64.getEncoder().encodeToString(ciphertext)
    }

    fun decrypt(key: SecretKey, aad: ByteArray, encoded: String): ByteArray? {
        return try {
            val parts = encoded.split(":", limit = 3)
            if (parts.size != 3 || parts[0] != "v1") return null
            val iv = Base64.getDecoder().decode(parts[1])
            val ciphertext = Base64.getDecoder().decode(parts[2])
            if (iv.size != IV_BYTES) return null
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
            cipher.updateAAD(aad)
            cipher.doFinal(ciphertext)
        } catch (_: Exception) {
            null
        }
    }

    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}

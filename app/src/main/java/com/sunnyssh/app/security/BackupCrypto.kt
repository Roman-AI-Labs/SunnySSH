package com.sunnyssh.app.security

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

class BackupException(message: String) : Exception(message)

/**
 * Passphrase-encrypted backup envelope. Uses PBKDF2-HMAC-SHA256 (210k iterations)
 * and AES-256-GCM. The envelope contains no plaintext secrets or metadata.
 */
object BackupCrypto {
    const val FORMAT = "sunnyssh-backup-v1"
    const val KDF = "PBKDF2-HMAC-SHA256"
    const val ITERATIONS = 210_000
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val KEY_BITS = 256
    private const val TAG_BITS = 128
    private val random = SecureRandom()

    fun encrypt(payloadJson: String, passphrase: String): String {
        if (passphrase.length < 8) throw BackupException("Backup passphrase must be at least 8 characters.")
        val salt = ByteArray(SALT_BYTES).also { random.nextBytes(it) }
        val iv = ByteArray(IV_BYTES).also { random.nextBytes(it) }
        val key = deriveKey(passphrase, salt, ITERATIONS)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
        cipher.updateAAD(FORMAT.toByteArray(Charsets.UTF_8))
        val ciphertext = cipher.doFinal(payloadJson.toByteArray(Charsets.UTF_8))
        return buildJsonObject {
            put("format", FORMAT)
            put("kdf", KDF)
            put("iterations", ITERATIONS)
            put("salt", Base64.getEncoder().encodeToString(salt))
            put("iv", Base64.getEncoder().encodeToString(iv))
            put("ciphertext", Base64.getEncoder().encodeToString(ciphertext))
        }.toString()
    }

    fun decrypt(envelopeJson: String, passphrase: String): String {
        val obj = try {
            Json.parseToJsonElement(envelopeJson) as? JsonObject
        } catch (_: Exception) {
            null
        } ?: throw BackupException("Backup file is not valid JSON.")
        if (obj.str("format") != FORMAT || obj.str("kdf") != KDF) {
            throw BackupException("Unsupported backup format.")
        }
        val iterations = obj["iterations"]?.let { (it as? JsonPrimitive)?.content?.toIntOrNull() }
            ?: throw BackupException("Backup is missing KDF parameters.")
        if (iterations !in 100_000..1_000_000) throw BackupException("Backup KDF parameters are out of range.")
        val salt = try {
            Base64.getDecoder().decode(obj.str("salt") ?: "")
        } catch (_: Exception) {
            throw BackupException("Backup salt is corrupted.")
        }
        val iv = try {
            Base64.getDecoder().decode(obj.str("iv") ?: "")
        } catch (_: Exception) {
            throw BackupException("Backup IV is corrupted.")
        }
        val ciphertext = try {
            Base64.getDecoder().decode(obj.str("ciphertext") ?: "")
        } catch (_: Exception) {
            throw BackupException("Backup ciphertext is corrupted.")
        }
        if (salt.size != SALT_BYTES || iv.size != IV_BYTES) throw BackupException("Backup parameters are corrupted.")
        return try {
            val key = deriveKey(passphrase, salt, iterations)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
            cipher.updateAAD(FORMAT.toByteArray(Charsets.UTF_8))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        } catch (_: Exception) {
            throw BackupException("Incorrect passphrase or corrupted backup.")
        }
    }

    private fun deriveKey(passphrase: String, salt: ByteArray, iterations: Int): SecretKeySpec {
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, iterations, KEY_BITS)
        val bytes = factory.generateSecret(spec).encoded
        return SecretKeySpec(bytes, "AES")
    }

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
}

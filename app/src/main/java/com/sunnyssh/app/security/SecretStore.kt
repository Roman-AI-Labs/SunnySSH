package com.sunnyssh.app.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/** Encrypted key-value storage abstraction. Values are secrets and are never logged. */
interface SecretStore {
    fun put(key: String, value: String)
    fun get(key: String): String?
    fun remove(key: String)
    fun contains(key: String): Boolean
}

/**
 * AES-256-GCM encryption with a non-exportable key held in Android Keystore.
 * The field name is bound as AAD so ciphertext cannot be moved between entries.
 * Plaintext values are never written to disk, logged, or returned by any API.
 */
class AndroidKeystoreVault(context: Context) : SecretStore {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @Synchronized
    override fun put(key: String, value: String) {
        if (value.isEmpty()) {
            remove(key)
            return
        }
        val encoded = AesGcmBox.encrypt(
            key = getOrCreateKey(),
            aad = key.toByteArray(Charsets.UTF_8),
            plaintext = value.toByteArray(Charsets.UTF_8)
        )
        prefs.edit().putString(key, encoded).apply()
    }

    @Synchronized
    override fun get(key: String): String? {
        val encoded = prefs.getString(key, null) ?: return null
        val plaintext = AesGcmBox.decrypt(
            key = getOrCreateKey(),
            aad = key.toByteArray(Charsets.UTF_8),
            encoded = encoded
        ) ?: return null
        return String(plaintext, Charsets.UTF_8)
    }

    @Synchronized
    override fun remove(key: String) {
        prefs.edit().remove(key).apply()
    }

    override fun contains(key: String): Boolean = prefs.contains(key) && get(key) != null

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    companion object {
        private const val PREFS_NAME = "sunnyssh_vault_v2"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "sunnyssh_vault_master_key_v2"
    }
}

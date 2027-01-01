package com.sunnyssh.app.security

import android.content.Context
import com.sunnyssh.app.core.TokenAuth
import com.sunnyssh.app.core.TokenInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Non-secret token metadata (prefix, last four characters, creation time). */
interface TokenMetadataStore {
    fun load(): TokenInfo
    fun save(prefix: String, last4: String, createdAtMillis: Long)
    fun clear()
}

class SharedPreferencesTokenMetadataStore(context: Context) : TokenMetadataStore {
    private val prefs = context.applicationContext.getSharedPreferences("sunnyssh_token_meta_v2", Context.MODE_PRIVATE)

    override fun load(): TokenInfo {
        val prefix = prefs.getString("prefix", null) ?: return TokenInfo()
        val last4 = prefs.getString("last4", "") ?: ""
        return TokenInfo(configured = true, prefix = prefix, last4 = last4, createdAtMillis = prefs.getLong("created_at", 0L))
    }

    override fun save(prefix: String, last4: String, createdAtMillis: Long) {
        prefs.edit()
            .putString("prefix", prefix)
            .putString("last4", last4)
            .putLong("created_at", createdAtMillis)
            .apply()
    }

    override fun clear() {
        prefs.edit().clear().apply()
    }
}

/**
 * Manages the single Sunny bearer token. Only its SHA-256 hash is persisted
 * (inside the Keystore-encrypted vault); the plaintext token is returned once
 * from [generate] and never stored or shown again.
 */
class TokenManager(
    private val secrets: SecretStore,
    private val metadata: TokenMetadataStore,
    private val clock: () -> Long = System::currentTimeMillis
) {
    @Volatile
    private var tokenHash: String? = secrets.get(KEY_TOKEN_HASH)?.takeIf { it.length == 64 }

    private val _info = MutableStateFlow(buildInfo())
    val info: StateFlow<TokenInfo> = _info.asStateFlow()

    fun isConfigured(): Boolean = tokenHash != null

    fun verify(authorizationHeader: String?): Boolean = TokenAuth.verifyBearer(authorizationHeader, tokenHash)

    /** Revokes any previous token and returns the new plaintext token exactly once. */
    @Synchronized
    fun generate(): String {
        val token = TokenAuth.generateToken()
        val hash = TokenAuth.hashToken(token)
        secrets.put(KEY_TOKEN_HASH, hash)
        tokenHash = hash
        metadata.save(prefix = token.take(10), last4 = token.takeLast(4), createdAtMillis = clock())
        _info.value = buildInfo()
        return token
    }

    @Synchronized
    fun revoke() {
        secrets.remove(KEY_TOKEN_HASH)
        tokenHash = null
        metadata.clear()
        _info.value = TokenInfo(configured = false)
    }

    private fun buildInfo(): TokenInfo {
        if (tokenHash == null) return TokenInfo(configured = false)
        val meta = metadata.load()
        return if (meta.configured) meta else TokenInfo(configured = true, prefix = "sssh_", last4 = "", createdAtMillis = 0L)
    }

    companion object {
        const val KEY_TOKEN_HASH = "sunny_api_token_hash_v2"
    }
}

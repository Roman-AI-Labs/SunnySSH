package com.sunnyssh.app.core

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/**
 * Bearer-token helpers. Only a SHA-256 hash is persisted (encrypted in the
 * Android Keystore-backed vault). The plaintext token is shown once when
 * generated and can be revoked or regenerated in Settings.
 */
object TokenAuth {
    private const val PREFIX = "Bearer "
    private const val TOKEN_PREFIX = "sssh_"
    private val random = SecureRandom()

    fun generateToken(): String {
        val bytes = ByteArray(32)
        random.nextBytes(bytes)
        return TOKEN_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    fun hashToken(token: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(token.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    /** Verifies "Authorization: Bearer <token>" against the stored hash in constant time. */
    fun verifyBearer(authorizationHeader: String?, tokenHashHex: String?): Boolean {
        val expected = tokenHashHex?.trim().orEmpty()
        if (expected.length != 64) return false
        if (authorizationHeader == null) return false
        if (!authorizationHeader.startsWith(PREFIX, ignoreCase = true)) return false
        val token = authorizationHeader.substring(PREFIX.length).trim()
        if (token.isEmpty() || token.any { it.isWhitespace() }) return false
        val actual = hashToken(token)
        return MessageDigest.isEqual(actual.toByteArray(Charsets.UTF_8), expected.toByteArray(Charsets.UTF_8))
    }
}

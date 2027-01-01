package com.sunnyssh.app

import com.sunnyssh.app.core.TokenAuth
import com.sunnyssh.app.core.TokenInfo
import com.sunnyssh.app.security.SecretStore
import com.sunnyssh.app.security.TokenManager
import com.sunnyssh.app.security.TokenMetadataStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TokenAuthTest {
    @Test
    fun generatedTokensAreLongRandomAndStoredOnlyAsHash() {
        val a = TokenAuth.generateToken()
        val b = TokenAuth.generateToken()
        assertTrue(a.startsWith("sssh_"))
        assertTrue(a.length >= 40)
        assertNotEquals(a, b)
        val hash = TokenAuth.hashToken(a)
        assertEquals(64, hash.length)
        assertTrue(hash.matches(Regex("^[0-9a-f]{64}$")))
        assertNotEquals(a, hash)
        assertFalse(hash.contains(a.removePrefix("sssh_")))
    }

    @Test
    fun bearerVerificationAcceptsOnlyExactValidToken() {
        val token = TokenAuth.generateToken()
        val hash = TokenAuth.hashToken(token)
        assertTrue(TokenAuth.verifyBearer("Bearer $token", hash))
        assertTrue(TokenAuth.verifyBearer("bearer $token", hash))
        assertFalse(TokenAuth.verifyBearer("Bearer wrong-token", hash))
        assertFalse(TokenAuth.verifyBearer("Bearer ", hash))
        assertFalse(TokenAuth.verifyBearer("Bearer $token extra", hash))
        assertFalse(TokenAuth.verifyBearer("Basic $token", hash))
        assertFalse(TokenAuth.verifyBearer(token, hash))
        assertFalse(TokenAuth.verifyBearer(null, hash))
        assertFalse(TokenAuth.verifyBearer("Bearer $token", null))
        assertFalse(TokenAuth.verifyBearer("Bearer $token", ""))
        assertFalse(TokenAuth.verifyBearer("Bearer $token", "short"))
    }

    @Test
    fun tokenManagerStoresHashOnlyAndRevocationInvalidatesOldToken() {
        val secrets = FakeSecretStore()
        val meta = FakeMetaStore()
        var now = 1_800_000_000_000L
        val manager = TokenManager(secrets, meta) { now }

        assertFalse(manager.isConfigured())
        assertFalse(manager.verify("Bearer anything"))

        val first = manager.generate()
        assertTrue(manager.isConfigured())
        assertTrue(manager.verify("Bearer $first"))
        val stored = secrets.get(TokenManager.KEY_TOKEN_HASH)
        assertNotNull(stored)
        assertEquals(TokenAuth.hashToken(first), stored)
        assertFalse(secrets.values.values.any { it.contains(first) })
        assertFalse(manager.info.value.masked.contains(first))
        assertEquals(1_800_000_000_000L, manager.info.value.createdAtMillis)

        val second = manager.generate()
        assertTrue(manager.verify("Bearer $second"))
        assertFalse(manager.verify("Bearer $first"))
        assertNotEquals(first, second)

        manager.revoke()
        assertFalse(manager.isConfigured())
        assertFalse(manager.verify("Bearer $second"))
        assertEquals(TokenInfo(), manager.info.value)
        assertFalse(secrets.contains(TokenManager.KEY_TOKEN_HASH))
    }

    private class FakeSecretStore : SecretStore {
        val values = mutableMapOf<String, String>()
        override fun put(key: String, value: String) { values[key] = value }
        override fun get(key: String): String? = values[key]
        override fun remove(key: String) { values.remove(key) }
        override fun contains(key: String): Boolean = values.containsKey(key)
    }

    private class FakeMetaStore : TokenMetadataStore {
        private var info = TokenInfo()
        override fun load(): TokenInfo = info
        override fun save(prefix: String, last4: String, createdAtMillis: Long) {
            info = TokenInfo(true, prefix, last4, createdAtMillis)
        }
        override fun clear() { info = TokenInfo() }
    }
}

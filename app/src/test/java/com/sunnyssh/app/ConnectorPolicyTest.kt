package com.sunnyssh.app

import com.sunnyssh.app.core.AuthType
import com.sunnyssh.app.core.ConnectorConfig
import com.sunnyssh.app.core.ConnectorHttpMethod
import com.sunnyssh.app.core.ConnectorPolicy
import com.sunnyssh.app.core.ConnectorPolicyException
import com.sunnyssh.app.core.VaultSecret
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.Base64

class ConnectorPolicyTest {
    private fun connector(
        baseUrl: String = "https://api.example.com/v1",
        authType: AuthType = AuthType.BEARER,
        headerName: String = "",
        username: String = "",
        credentialId: String? = "cred-1",
        enabled: Boolean = true,
        readEnabled: Boolean = true,
        writeEnabled: Boolean = false
    ) = ConnectorConfig(
        id = "c1", name = "example", label = "Example", templateId = "generic",
        baseUrl = baseUrl, authType = authType, headerName = headerName, username = username,
        credentialId = credentialId, enabled = enabled, readEnabled = readEnabled, writeEnabled = writeEnabled
    )

    private fun expectFail(block: () -> Unit, contains: String? = null) {
        try {
            block()
            fail("expected ConnectorPolicyException")
        } catch (e: ConnectorPolicyException) {
            assertNotNull(e.message)
            if (contains != null) assertTrue("message '${e.message}' should contain '$contains'", e.message!!.contains(contains))
        }
    }

    @Test
    fun readAndWriteScopesAreEnforcedPerConnector() {
        val readOnly = connector()
        assertNull(ConnectorPolicy.authorize(readOnly, ConnectorHttpMethod.GET))
        assertNull(ConnectorPolicy.authorize(readOnly, ConnectorHttpMethod.HEAD))
        assertNotNull(ConnectorPolicy.authorize(readOnly, ConnectorHttpMethod.POST))
        assertNotNull(ConnectorPolicy.authorize(readOnly, ConnectorHttpMethod.PUT))
        assertNotNull(ConnectorPolicy.authorize(readOnly, ConnectorHttpMethod.PATCH))
        assertNotNull(ConnectorPolicy.authorize(readOnly, ConnectorHttpMethod.DELETE))
        val write = connector(writeEnabled = true)
        assertNull(ConnectorPolicy.authorize(write, ConnectorHttpMethod.POST))
        assertNull(ConnectorPolicy.authorize(write, ConnectorHttpMethod.PATCH))
        assertNull(ConnectorPolicy.authorize(write, ConnectorHttpMethod.DELETE))
        assertNotNull(ConnectorPolicy.authorize(connector(enabled = false, writeEnabled = true), ConnectorHttpMethod.GET))
        expectFail({ ConnectorPolicy.prepare(readOnly, VaultSecret("secret-value"), "POST", "/items", "{}") }, "Write scope")
    }

    @Test
    fun injectsBearerHeaderAndBasicAuthFromVault() {
        val bearer = ConnectorPolicy.prepare(connector(), VaultSecret("sk-secret-123"), "GET", "/states?limit=2", null)
        assertEquals("https://api.example.com/v1/states?limit=2", bearer.url)
        assertEquals("Bearer sk-secret-123", bearer.headers["Authorization"])
        assertEquals("GET", bearer.method.wire)

        val header = ConnectorPolicy.prepare(
            connector(authType = AuthType.HEADER, headerName = "X-Api-Key"),
            VaultSecret("api-key-value"), "GET", "/queue", null
        )
        assertEquals("api-key-value", header.headers["X-Api-Key"])
        assertNull(header.headers["Authorization"])

        val basic = ConnectorPolicy.prepare(
            connector(authType = AuthType.BASIC, username = "daniel"),
            VaultSecret("s3cret"), "GET", "/me", null
        )
        assertEquals("Basic " + Base64.getEncoder().encodeToString("daniel:s3cret".toByteArray()), basic.headers["Authorization"])

        val none = ConnectorPolicy.prepare(connector(authType = AuthType.NONE, credentialId = null), null, "GET", "/public", null)
        assertNull(none.headers["Authorization"])
        assertFalse(none.headers.keys.any { it.equals("X-Api-Key", true) })
    }

    @Test
    fun writeBodyAndContentTypeAreValidated() {
        val write = connector(writeEnabled = true)
        val json = ConnectorPolicy.prepare(write, VaultSecret("secret-value"), "POST", "/items", """{"name":"x"}""")
        assertEquals("application/json", json.contentType)
        assertEquals("application/json", json.headers["Content-Type"])
        assertTrue(String(json.body!!).contains("\"name\":\"x\""))
        val text = ConnectorPolicy.prepare(write, VaultSecret("secret-value"), "PUT", "/note", "hello", "text/plain; charset=utf-8")
        assertEquals("text/plain; charset=utf-8", text.headers["Content-Type"])
        expectFail({ ConnectorPolicy.prepare(write, VaultSecret("secret-value"), "GET", "/items", "body") }, "cannot include a body")
        expectFail({ ConnectorPolicy.prepare(write, VaultSecret("secret-value"), "POST", "/items", "x".repeat(ConnectorPolicy.MAX_BODY_BYTES + 1)) }, "too large")
        expectFail({ ConnectorPolicy.prepare(write, VaultSecret("secret-value"), "POST", "/items", "hello", "bad\r\nheader") }, "content_type")
    }

    @Test
    fun rejectsPathTraversalSchemeOverrideAndHostEscapes() {
        val c = connector(writeEnabled = true)
        val secret = VaultSecret("super-secret-token")
        val badPaths = listOf(
            "", "items", "//evil.example/steal", "http://evil.example/steal", "https://evil.example/steal",
            "/../admin", "/a/../b", "/./x", "/%2e%2e/admin", "/a%2f..%2fb", "/a\\b", "/items#frag",
            "/items with space", "/items\r\nX-Injected: 1", "ftp://api.example.com/x"
        )
        for (path in badPaths) {
            try {
                ConnectorPolicy.prepare(c, secret, "GET", path, null)
                fail("path should be rejected: $path")
            } catch (e: ConnectorPolicyException) {
                assertFalse("error must not leak credential: ${e.message}", e.message!!.contains("super-secret-token"))
            }
        }
        // Path text cannot switch host even when it looks like an authority.
        val evil = connector(baseUrl = "https://api.example.com/v1", writeEnabled = true)
        val atPath = ConnectorPolicy.prepare(evil, secret, "GET", "/@evil.example/x", null)
        assertEquals("api.example.com", java.net.URI(atPath.url).host)
        assertEquals("/v1/@evil.example/x", java.net.URI(atPath.url).path)
    }

    @Test
    fun invalidMethodsContentTypesAndCredentialsFailClosed() {
        val c = connector(writeEnabled = true)
        expectFail({ ConnectorPolicy.prepare(c, VaultSecret("secret-value"), "TRACE", "/x", null) }, "method")
        expectFail({ ConnectorPolicy.prepare(c, VaultSecret("secret-value"), "OPTIONS", "/x", null) }, "method")
        expectFail({ ConnectorPolicy.prepare(c, null, "GET", "/x", null) }, "credential is missing")
        expectFail({ ConnectorPolicy.prepare(c, VaultSecret("secret\r\nX: y"), "GET", "/x", null) }, "invalid characters")
        expectFail({ ConnectorPolicy.prepare(connector(authType = AuthType.HEADER, headerName = "Host"), VaultSecret("v"), "GET", "/x", null) }, "header name")
        // Ensure the secret value never appears in errors.
        try {
            ConnectorPolicy.prepare(connector(), VaultSecret("top-secret-xyz"), "POST", "/x", "{}")
            fail("expected write denial")
        } catch (e: ConnectorPolicyException) {
            assertFalse(e.message!!.contains("top-secret-xyz"))
        }
    }

    @Test
    fun connectorConfigValidation() {
        assertNull(connector().validate())
        assertNotNull(connector(baseUrl = "ftp://example.com").validate())
        assertNotNull(connector(baseUrl = "https://user:pass@example.com").validate())
        assertNotNull(connector(baseUrl = "https://example.com?x=1").validate())
        assertNotNull(connector(credentialId = null).validate())
        assertNull(connector(authType = AuthType.NONE, credentialId = null).validate())
        assertNotNull(connector(authType = AuthType.HEADER, headerName = "").validate())
        assertNotNull(connector(authType = AuthType.HEADER, headerName = "Host").validate())
        assertNotNull(connector(authType = AuthType.BASIC, username = "").validate())
        assertNotNull(connector().copy(name = "Bad Name").validate())
    }
}

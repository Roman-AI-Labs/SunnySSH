package com.sunnyssh.app

import com.sunnyssh.app.core.AuthType
import com.sunnyssh.app.core.ConnectorConfig
import com.sunnyssh.app.core.ConnectorPolicy
import com.sunnyssh.app.core.VaultSecret
import com.sunnyssh.app.integration.OkHttpConnectorExecutor
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

class ConnectorHttpExecutorTest {
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun connector(write: Boolean = false) = ConnectorConfig(
        id = "c1", name = "local", label = "Local", templateId = "generic",
        baseUrl = server.url("/api").toString().trimEnd('/'), authType = AuthType.BEARER,
        credentialId = "cred-1", enabled = true, readEnabled = true, writeEnabled = write
    )

    private val executor = OkHttpConnectorExecutor()

    @Test
    fun injectsCredentialAndReturnsFilteredResponse() {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setHeader("X-Upstream", "test")
                .setHeader("Set-Cookie", "session=should-not-leak")
                .setBody("""{"message":"hello from upstream"}""")
        )
        val prepared = ConnectorPolicy.prepare(connector(), VaultSecret("top-secret-connector-token"), "GET", "/hello?limit=2", null)
        val result = executor.execute(prepared)
        assertEquals(200, result.status)
        assertTrue(result.body.contains("hello from upstream"))
        assertEquals("test", result.headers["X-Upstream"])
        assertEquals("application/json", result.headers["Content-Type"])
        assertFalse(result.headers.keys.any { it.equals("Set-Cookie", ignoreCase = true) })
        assertFalse(result.toString().contains("top-secret-connector-token"))

        val recorded = server.takeRequest(2, TimeUnit.SECONDS)!!
        assertEquals("GET", recorded.method)
        assertEquals("/api/hello?limit=2", recorded.path)
        assertEquals("Bearer top-secret-connector-token", recorded.getHeader("Authorization"))
        assertNull(recorded.body.readUtf8().takeIf { it.isNotEmpty() })
    }

    @Test
    fun sendsWriteBodiesAndDoesNotFollowRedirects() {
        server.enqueue(MockResponse().setResponseCode(201).setHeader("Content-Type", "application/json").setBody("""{"created":true}"""))
        val post = ConnectorPolicy.prepare(connector(write = true), VaultSecret("top-secret-connector-token"), "POST", "/echo", """{"x":1}""")
        val postResult = executor.execute(post)
        assertEquals(201, postResult.status)
        val recordedPost = server.takeRequest(2, TimeUnit.SECONDS)!!
        assertEquals("POST", recordedPost.method)
        assertEquals("/api/echo", recordedPost.path)
        assertEquals("application/json", recordedPost.getHeader("Content-Type"))
        assertEquals("""{"x":1}""", recordedPost.body.readUtf8())
        assertEquals("Bearer top-secret-connector-token", recordedPost.getHeader("Authorization"))

        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "/api/hello"))
        val redirect = ConnectorPolicy.prepare(connector(), VaultSecret("top-secret-connector-token"), "GET", "/redirect", null)
        val redirectResult = executor.execute(redirect)
        assertEquals(302, redirectResult.status)
        val recordedRedirect = server.takeRequest(2, TimeUnit.SECONDS)!!
        assertEquals("/api/redirect", recordedRedirect.path)
        // No second request was made: auth header never forwarded to the redirect target.
        assertNull(server.takeRequest(200, TimeUnit.MILLISECONDS))

        server.enqueue(MockResponse().setResponseCode(500).setBody("upstream exploded"))
        val fail = ConnectorPolicy.prepare(connector(), VaultSecret("top-secret-connector-token"), "GET", "/fail", null)
        val failResult = executor.execute(fail)
        assertEquals(500, failResult.status)
        assertEquals("upstream exploded", failResult.body)
        server.takeRequest(2, TimeUnit.SECONDS)
    }
    @Test
    fun retriesIdempotentRequestWhenConnectionDropsBeforeResponse() {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true}"""))
        val prepared = ConnectorPolicy.prepare(connector(), VaultSecret("top-secret-connector-token"), "GET", "/hello", null)
        val result = executor.execute(prepared)
        assertEquals(200, result.status)
        assertTrue(result.body.contains("ok"))
        assertEquals(2, server.requestCount)
    }

}

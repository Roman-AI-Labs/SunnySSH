package com.sunnyssh.app

import com.sunnyssh.app.api.ApiCallOutcome
import com.sunnyssh.app.api.ApiRequest
import com.sunnyssh.app.api.ApiResponse
import com.sunnyssh.app.api.ApiRouter
import com.sunnyssh.app.api.Gateway
import com.sunnyssh.app.api.SlidingWindowRateLimiter
import com.sunnyssh.app.api.SshOutcome
import com.sunnyssh.app.core.ApiScope
import com.sunnyssh.app.core.AppSettings
import com.sunnyssh.app.core.AuthType
import com.sunnyssh.app.core.ConnectorCallResult
import com.sunnyssh.app.core.ConnectorConfig
import com.sunnyssh.app.core.ConnectorHttpMethod
import com.sunnyssh.app.core.HostConfig
import com.sunnyssh.app.core.ServerInfo
import com.sunnyssh.app.core.SshExecResult
import com.sunnyssh.app.core.TokenAuth
import com.sunnyssh.app.data.AuditLog
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class ApiRouterScopeTest {
    private val now = 1_800_000_000_000L
    private val token = "sssh_router-test-token-1234567890abcdef"
    private val tokenHash = TokenAuth.hashToken(token)

    private class FakeGateway : Gateway {
        var statusCalls = 0
        var connectorsCalls = 0
        var hostsCalls = 0
        var scopesCalls = 0
        val sshCalls = mutableListOf<Pair<String, String>>()
        val apiCalls = mutableListOf<List<String?>>()

        override fun status(serverInfo: ServerInfo): JsonObject = buildJsonObject {
            statusCalls++
            put("ok", true)
            put("tailscale", buildJsonObject { put("ip", "100.64.0.1") })
        }

        override fun connectors(): JsonObject = buildJsonObject {
            connectorsCalls++
            put("ok", true); put("connectors", JsonArray(emptyList()))
        }

        override fun hosts(): JsonObject = buildJsonObject {
            hostsCalls++
            put("ok", true); put("hosts", JsonArray(emptyList()))
        }

        override fun scopes(): JsonObject = buildJsonObject {
            scopesCalls++
            put("ok", true); put("global", buildJsonObject {})
        }

        override fun sshExec(hostName: String, command: String): SshOutcome {
            sshCalls.add(hostName to command)
            val host = HostConfig(
                id = "h1", name = hostName, hostname = "host.local", port = 22, username = "u", keyId = "k",
                pinnedFingerprint = "SHA256:" + "A".repeat(43)
            )
            return SshOutcome(host, "read", SshExecResult("ok\n", "", 0, 5), "host=$hostName mode=read exit=0")
        }

        override fun apiCall(connectorName: String, method: String, path: String, body: String?, contentType: String?): ApiCallOutcome {
            apiCalls.add(listOf(connectorName, method, path, body, contentType))
            val connector = ConnectorConfig(
                id = "c1", name = connectorName, label = "C", templateId = "generic", baseUrl = "https://api.example.com",
                authType = AuthType.BEARER, credentialId = "cred"
            )
            return ApiCallOutcome(connector, ConnectorHttpMethod.fromWire(method)!!, ConnectorCallResult(200, mapOf("Content-Type" to "application/json"), """{"ok":true}""", false, 9), "connector=$connectorName method=$method upstream_status=200")
        }
    }

    private class Harness(
        var settings: AppSettings = AppSettings.default(),
        val audit: AuditLog = AuditLog(File(Files.createTempDirectory("sunnyssh-router2").toFile(), "audit.jsonl")),
        val limiter: SlidingWindowRateLimiter = SlidingWindowRateLimiter { 1_800_000_000_000L }
    ) {
        val gateway = FakeGateway()
        val router = ApiRouter(
            tokenVerifier = { TokenAuth.verifyBearer(it, TokenAuth.hashToken("sssh_router-test-token-1234567890abcdef")) },
            settingsProvider = { settings },
            gateway = gateway,
            auditLog = audit,
            serverInfoProvider = { ServerInfo("100.64.0.1", 8787, true) },
            rateLimiter = limiter,
            clock = { 1_800_000_000_000L }
        )

        fun request(
            method: String,
            path: String,
            body: String = "",
            authorization: String? = "Bearer sssh_router-test-token-1234567890abcdef",
            query: Map<String, String> = emptyMap()
        ): ApiResponse = router.handle(
            ApiRequest(
                method = method, target = path, path = path, query = query,
                headers = if (authorization != null) mapOf("authorization" to authorization) else emptyMap(),
                body = body, remoteIp = "100.64.0.9", receivedAtMillis = 1_800_000_000_000L
            )
        )
    }

    @Test
    fun defaultScopesAreReadOnlyAndActionEndpointsAreBlocked() {
        val h = Harness()
        for (scope in ApiScope.entries) {
            assertEquals(scope.defaultEnabled, h.settings.isScopeEnabled(scope))
        }
        assertTrue(h.settings.isScopeEnabled(ApiScope.STATUS))
        assertTrue(h.settings.isScopeEnabled(ApiScope.CONNECTORS))
        assertTrue(h.settings.isScopeEnabled(ApiScope.HOSTS))
        assertTrue(h.settings.isScopeEnabled(ApiScope.LOGS))
        assertTrue(h.settings.isScopeEnabled(ApiScope.SCOPES))
        assertFalse(h.settings.isScopeEnabled(ApiScope.SSH_EXEC))
        assertFalse(h.settings.isScopeEnabled(ApiScope.API_CALL))

        assertEquals(200, h.request("GET", "/status").status)
        assertEquals(200, h.request("GET", "/connectors").status)
        assertEquals(200, h.request("GET", "/hosts").status)
        assertEquals(200, h.request("GET", "/scopes").status)
        assertEquals(200, h.request("GET", "/logs").status)
        assertEquals(403, h.request("POST", "/ssh/thinkcentre/exec", """{"command":"uptime"}""").status)
        assertEquals(403, h.request("POST", "/api/home/call", """{"method":"GET","path":"/states"}""").status)
        assertTrue(h.gateway.sshCalls.isEmpty())
        assertTrue(h.gateway.apiCalls.isEmpty())
        assertEquals(1, h.gateway.statusCalls)
        assertEquals(1, h.gateway.connectorsCalls)
        assertEquals(1, h.gateway.hostsCalls)
        assertEquals(1, h.gateway.scopesCalls)
    }

    @Test
    fun enablingActionScopesAllowsCallsAndPerEndpointScopesCanBeToggled() {
        val h = Harness(settings = AppSettings.default().copy(scopes = ApiScope.defaults() + (ApiScope.SSH_EXEC to true) + (ApiScope.API_CALL to true)))
        val ssh = h.request("POST", "/ssh/thinkcentre/exec", """{"command":"uptime"}""")
        assertEquals(200, ssh.status)
        val sshBody = Json.parseToJsonElement(ssh.body).jsonObject
        assertEquals("thinkcentre", sshBody["host"]!!.jsonPrimitive.content)
        assertEquals("read", sshBody["mode"]!!.jsonPrimitive.content)
        assertEquals("ok\n", sshBody["stdout"]!!.jsonPrimitive.content)
        assertEquals(listOf("thinkcentre" to "uptime"), h.gateway.sshCalls)

        val api = h.request("POST", "/api/home/call", """{"method":"POST","path":"/services/light/turn_on","body":{"entity_id":"light.kitchen"}}""")
        assertEquals(200, api.status)
        val apiBody = Json.parseToJsonElement(api.body).jsonObject
        assertEquals("home", apiBody["connector"]!!.jsonPrimitive.content)
        assertEquals(200, apiBody["status"]!!.jsonPrimitive.content.toInt())
        assertEquals("""{"entity_id":"light.kitchen"}""", h.gateway.apiCalls[0][3])

        // Toggle read-only scopes off.
        h.settings = h.settings.copy(scopes = h.settings.scopes + (ApiScope.HOSTS to false))
        assertEquals(403, h.request("GET", "/hosts").status)
        h.settings = h.settings.copy(scopes = h.settings.scopes + (ApiScope.STATUS to false))
        assertEquals(403, h.request("GET", "/status").status)
    }

    @Test
    fun authFailuresAreRejectedAndAuditedWithScope() {
        val h = Harness()
        val missing = h.request("GET", "/status", authorization = null)
        assertEquals(401, missing.status)
        assertEquals("Bearer", missing.headers["WWW-Authenticate"])
        assertEquals(401, h.request("GET", "/status", authorization = "Bearer wrong").status)
        assertEquals(401, h.request("POST", "/ssh/thinkcentre/exec", """{"command":"uptime"}""", authorization = "Basic abc").status)
        assertEquals(200, h.request("GET", "/status").status)

        val entries = h.audit.list(10)
        assertEquals(4, entries.size)
        assertEquals("GET /status", entries[0].endpoint)
        assertEquals("status", entries[0].scope)
        assertEquals("sunny@100.64.0.9", entries[0].source)
        assertEquals("200 OK", entries[0].result)
        assertTrue(entries[0].ok)
        assertEquals("anonymous@100.64.0.9", entries[1].source)
        assertEquals("auth", entries[1].scope)
        assertEquals("401 unauthorized", entries[1].result)
        assertFalse(entries[1].detail.contains("wrong"))

        // /logs returns audit entries and does not include itself until after responding.
        val logs = h.request("GET", "/logs", query = mapOf("limit" to "2"))
        assertEquals(200, logs.status)
        val root = Json.parseToJsonElement(logs.body).jsonObject
        assertEquals(2, (root["entries"] as JsonArray).size)
        assertEquals("logs", root["scope"]!!.jsonPrimitive.content)
        assertEquals("logs", h.audit.list(1).first().scope)
    }

    @Test
    fun endpointRateLimitForSshExecReturns429WithRetryAfter() {
        val h = Harness(settings = AppSettings.default().copy(scopes = ApiScope.defaults() + (ApiScope.SSH_EXEC to true)))
        repeat(20) { i ->
            assertEquals("request ${i + 1}", 200, h.request("POST", "/ssh/thinkcentre/exec", """{"command":"uptime"}""").status)
        }
        val limited = h.request("POST", "/ssh/thinkcentre/exec", """{"command":"uptime"}""")
        assertEquals(429, limited.status)
        assertEquals("60", limited.headers["Retry-After"])
        assertTrue(limited.body.contains("rate_limited"))
        assertEquals(20, h.gateway.sshCalls.size)
        assertEquals(21, h.audit.count())
        val last = h.audit.list(1).first()
        assertEquals(429, last.status)
        assertEquals("ssh.exec", last.scope)
    }

    @Test
    fun generalRateLimitReturns429AfterSixtyRequestsPerMinute() {
        val h = Harness()
        repeat(60) { assertEquals(200, h.request("GET", "/status").status) }
        val limited = h.request("GET", "/status")
        assertEquals(429, limited.status)
        assertEquals("60", limited.headers["Retry-After"])
        assertEquals(60, h.gateway.statusCalls)
        assertEquals(61, h.audit.count())
        assertEquals("rate_limit", h.audit.list(1).first().scope)
    }

    @Test
    fun routingAndValidationErrorsNeverCallGateway() {
        val h = Harness(settings = AppSettings.default().copy(scopes = ApiScope.defaults().mapValues { true }))
        assertEquals(404, h.request("GET", "/nope").status)
        assertEquals(404, h.request("POST", "/ssh/Bad_Host/exec", """{"command":"uptime"}""").status)
        val wrong1 = h.request("POST", "/status")
        assertEquals(405, wrong1.status)
        assertEquals("GET", wrong1.headers["Allow"])
        val wrong2 = h.request("GET", "/ssh/thinkcentre/exec")
        assertEquals(405, wrong2.status)
        assertEquals("POST", wrong2.headers["Allow"])

        assertEquals(400, h.request("POST", "/ssh/thinkcentre/exec", "{bad").status)
        assertEquals(400, h.request("POST", "/ssh/thinkcentre/exec", """{"command":""}""").status)
        assertEquals(400, h.request("POST", "/ssh/thinkcentre/exec", """{"command":"uptime","extra":1}""").status)
        assertEquals(400, h.request("POST", "/api/home/call", """{"method":"GET"}""").status)
        assertEquals(400, h.request("POST", "/api/home/call", """{"method":"GET","path":"/x","headers":{}}""").status)
        assertEquals(400, h.request("POST", "/api/home/call", """{"method":"GET","path":"/x","content_type":123}""").status)
        assertEquals(400, h.request("GET", "/logs", query = mapOf("limit" to "abc")).status)

        // Validation failures never reached the gateway.
        assertTrue(h.gateway.sshCalls.isEmpty())
        assertTrue(h.gateway.apiCalls.isEmpty())
    }
}

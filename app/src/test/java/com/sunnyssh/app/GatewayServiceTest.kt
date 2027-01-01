package com.sunnyssh.app

import com.sunnyssh.app.api.GatewayException
import com.sunnyssh.app.core.AppSettings
import com.sunnyssh.app.core.AuthType
import com.sunnyssh.app.core.ConnectorCallResult
import com.sunnyssh.app.core.ConnectorConfig
import com.sunnyssh.app.core.DeviceInfo
import com.sunnyssh.app.core.HostConfig
import com.sunnyssh.app.core.PreparedConnectorRequest
import com.sunnyssh.app.core.ServerInfo
import com.sunnyssh.app.core.SshExecResult
import com.sunnyssh.app.core.VaultKind
import com.sunnyssh.app.core.VaultSecret
import com.sunnyssh.app.data.ConnectorRepository
import com.sunnyssh.app.data.HostRepository
import com.sunnyssh.app.data.VaultRepository
import com.sunnyssh.app.integration.ConnectorCallException
import com.sunnyssh.app.integration.ConnectorHttpExecutor
import com.sunnyssh.app.integration.GatewayService
import com.sunnyssh.app.integration.SshException
import com.sunnyssh.app.integration.SshExecutor
import com.sunnyssh.app.integration.SshKeyGenerator
import com.sunnyssh.app.security.SecretStore
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.nio.file.Files

class GatewayServiceTest {
    private val now = 1_800_000_000_000L
    private val pinned = "SHA256:" + "A".repeat(43)

    private class FakeSecretStore : SecretStore {
        val values = mutableMapOf<String, String>()
        override fun put(key: String, value: String) { values[key] = value }
        override fun get(key: String): String? = values[key]
        override fun remove(key: String) { values.remove(key) }
        override fun contains(key: String): Boolean = values.containsKey(key)
    }

    private class FakeSsh : SshExecutor {
        val calls = mutableListOf<Triple<HostConfig, VaultSecret, String>>()
        var failure: Exception? = null
        override fun exec(host: HostConfig, key: VaultSecret, command: String): SshExecResult {
            calls.add(Triple(host, key, command))
            failure?.let { throw it }
            return SshExecResult("stdout:ok\n", "", 0, 12)
        }
        override fun probeHostKey(hostname: String, port: Int): String = "SHA256:" + "A".repeat(43)
    }

    private class FakeHttp : ConnectorHttpExecutor {
        val calls = mutableListOf<PreparedConnectorRequest>()
        var failure: Exception? = null
        override fun execute(prepared: PreparedConnectorRequest): ConnectorCallResult {
            calls.add(prepared)
            failure?.let { throw it }
            return ConnectorCallResult(200, mapOf("Content-Type" to "application/json"), """{"upstream":"ok"}""", false, 15)
        }
    }

    private class Harness {
        var settings: AppSettings = AppSettings.default()
        private val dir: File = Files.createTempDirectory("sunnyssh-gateway").toFile()
        val store = FakeSecretStore()
        val vault = VaultRepository(store, File(dir, "vault_meta.json")) { 1_800_000_000_000L }
        val hosts = HostRepository(File(dir, "hosts.json")) { 1_800_000_000_000L }
        val connectors = ConnectorRepository(File(dir, "connectors.json")) { 1_800_000_000_000L }
        val ssh = FakeSsh()
        val http = FakeHttp()
        val gateway = GatewayService(
            settingsProvider = { settings },
            vault = vault,
            hosts = hosts,
            connectors = connectors,
            sshExecutor = ssh,
            connectorExecutor = http,
            auditCountProvider = { 7 },
            deviceInfo = { DeviceInfo("Test Phone", "15", 35, "2.0.0-test") },
            clock = { 1_800_000_000_000L }
        )

        fun addHost(
            name: String = "thinkcentre",
            keyId: String,
            enabled: Boolean = true,
            readScope: Boolean = true,
            allowlistEnabled: Boolean = true,
            fullShellScope: Boolean = false
        ): HostConfig = hosts.upsert(
            HostConfig(
                id = "host-$name", name = name, hostname = "thinkcentre.local", port = 22, username = "daniel",
                keyId = keyId, enabled = enabled, readScope = readScope, allowlistEnabled = allowlistEnabled,
                fullShellScope = fullShellScope, pinnedFingerprint = "SHA256:" + "A".repeat(43), createdAtMillis = 1L
            )
        )

        fun addConnector(
            name: String = "home",
            credentialId: String?,
            enabled: Boolean = true,
            readEnabled: Boolean = true,
            writeEnabled: Boolean = false,
            authType: AuthType = AuthType.BEARER
        ): ConnectorConfig = connectors.upsert(
            ConnectorConfig(
                id = "conn-$name", name = name, label = "Home Assistant", templateId = "home_assistant",
                baseUrl = "https://api.example.com/v1", authType = authType, credentialId = credentialId,
                enabled = enabled, readEnabled = readEnabled, writeEnabled = writeEnabled, createdAtMillis = 1L
            )
        )
    }

    private fun expectGatewayError(status: Int, code: String, block: () -> Unit): GatewayException {
        try {
            block()
            fail("expected GatewayException $status $code")
        } catch (e: GatewayException) {
            assertEquals("status", status, e.status)
            assertEquals("code", code, e.code)
            return e
        }
        throw AssertionError("unreachable")
    }

    @Test
    fun metadataEndpointsExposeNoSecretValues() {
        val h = Harness()
        val secretValue = "ghp_super_secret_value_1234567890"
        val cred = h.vault.addApiCredential("GitHub token", VaultKind.TOKEN, secretValue)
        val sshKey = h.vault.addSshKey("thinkcentre-key", THROWAWAY.privateKeyPem)
        h.addHost(keyId = sshKey.id)
        h.addConnector(credentialId = cred.id)

        val status = h.gateway.status(ServerInfo("100.105.8.57", 8787, true))
        assertEquals("2.0.0-test", status["version"]!!.jsonPrimitive.content)
        assertEquals("100.105.8.57", status["tailscale"]!!.jsonObject["ip"]!!.jsonPrimitive.content)
        assertEquals(2, status["vault"]!!.jsonObject["items"]!!.jsonPrimitive.content.toInt())
        assertEquals(1, status["hosts"]!!.jsonObject["count"]!!.jsonPrimitive.content.toInt())
        assertEquals(1, status["connectors"]!!.jsonObject["count"]!!.jsonPrimitive.content.toInt())
        assertEquals(7, status["audit"]!!.jsonObject["entries"]!!.jsonPrimitive.content.toInt())
        assertFalse(status["scopes"]!!.jsonObject["ssh.exec"]!!.jsonPrimitive.content.toBoolean())
        assertFalse(status["scopes"]!!.jsonObject["api.call"]!!.jsonPrimitive.content.toBoolean())

        val connectors = h.gateway.connectors()
        val c0 = connectors["connectors"]!!.jsonArray[0].jsonObject
        assertEquals("home", c0["name"]!!.jsonPrimitive.content)
        assertEquals("GitHub token", c0["credential_name"]!!.jsonPrimitive.content)
        assertEquals("bearer", c0["auth_type"]!!.jsonPrimitive.content)
        assertTrue(c0["scopes"]!!.jsonObject["read"]!!.jsonPrimitive.content.toBoolean())
        assertFalse(c0["scopes"]!!.jsonObject["write"]!!.jsonPrimitive.content.toBoolean())
        assertFalse(c0.containsKey("credential_id"))

        val hosts = h.gateway.hosts()
        val h0 = hosts["hosts"]!!.jsonArray[0].jsonObject
        assertEquals("thinkcentre", h0["name"]!!.jsonPrimitive.content)
        assertEquals("thinkcentre-key", h0["key_name"]!!.jsonPrimitive.content)
        assertEquals(sshKey.fingerprint, h0["key_fingerprint"]!!.jsonPrimitive.content)
        assertEquals(pinned, h0["pinned_fingerprint"]!!.jsonPrimitive.content)
        assertTrue(h0["scopes"]!!.jsonObject["read"]!!.jsonPrimitive.content.toBoolean())
        assertTrue(h0["scopes"]!!.jsonObject["allowlist"]!!.jsonPrimitive.content.toBoolean())
        assertFalse(h0["scopes"]!!.jsonObject["full_shell"]!!.jsonPrimitive.content.toBoolean())

        val scopes = h.gateway.scopes()
        assertTrue(scopes["global"]!!.jsonObject["status"]!!.jsonObject["enabled"]!!.jsonPrimitive.content.toBoolean())
        assertFalse(scopes["global"]!!.jsonObject["ssh.exec"]!!.jsonObject["enabled"]!!.jsonPrimitive.content.toBoolean())
        assertEquals(1, scopes["hosts"]!!.jsonArray.size)
        assertEquals(1, scopes["connectors"]!!.jsonArray.size)

        val everything = listOf(status.toString(), connectors.toString(), hosts.toString(), scopes.toString())
        for (dump in everything) {
            assertFalse(dump.contains(secretValue))
            assertFalse(dump.contains("BEGIN OPENSSH PRIVATE KEY"))
            assertFalse(dump.contains("THROWAWAY"))
        }
    }

    @Test
    fun sshExecEnforcesHostPolicyBeforeUsingVaultKey() {
        val h = Harness()
        val key = h.vault.addSshKey("thinkcentre-key", THROWAWAY.privateKeyPem)
        h.addHost(keyId = key.id)

        val ok = h.gateway.sshExec("thinkcentre", "  uptime ")
        assertEquals("read", ok.mode)
        assertEquals(0, ok.result.exitCode)
        assertEquals(1, h.ssh.calls.size)
        assertEquals("uptime", h.ssh.calls[0].third)
        assertTrue(h.ssh.calls[0].second.value.contains("BEGIN OPENSSH PRIVATE KEY"))
        assertFalse(ok.auditDetail.contains("BEGIN OPENSSH"))
        assertFalse(ok.auditDetail.contains("uptime"))

        // Allowlist denies arbitrary commands before any SSH/key use.
        val denied = expectGatewayError(403, "command_not_allowed") { h.gateway.sshExec("thinkcentre", "cat /etc/shadow") }
        assertTrue(denied.message!!.contains("allowlist"))
        val injected = expectGatewayError(403, "command_not_allowed") { h.gateway.sshExec("thinkcentre", "uptime; rm -rf /") }
        assertNotNull(injected.message)
        assertEquals(1, h.ssh.calls.size)

        // Read scope OFF, allowlist ON, full shell OFF: allowlisted reads denied.
        h.hosts.delete("host-thinkcentre")
        h.addHost(keyId = key.id, readScope = false)
        expectGatewayError(403, "command_not_allowed") { h.gateway.sshExec("thinkcentre", "uptime") }

        // Full shell requires allowlist OFF + fullShellScope ON.
        h.hosts.delete("host-thinkcentre")
        h.addHost(keyId = key.id, allowlistEnabled = true, fullShellScope = true)
        expectGatewayError(403, "command_not_allowed") { h.gateway.sshExec("thinkcentre", "cat /etc/hostname | tr a-z A-Z") }
        assertEquals(1, h.ssh.calls.size)
        h.hosts.delete("host-thinkcentre")
        h.addHost(keyId = key.id, readScope = false, allowlistEnabled = false, fullShellScope = true)
        val full = h.gateway.sshExec("thinkcentre", "cat /etc/hostname | tr a-z A-Z")
        assertEquals("full", full.mode)
        assertEquals(2, h.ssh.calls.size)
        assertTrue(full.auditDetail.contains("mode=full"))

        // Disabled host / unknown host / missing key / host-key mismatch.
        h.hosts.delete("host-thinkcentre")
        h.addHost(keyId = key.id, enabled = false, allowlistEnabled = false, fullShellScope = true)
        expectGatewayError(403, "host_disabled") { h.gateway.sshExec("thinkcentre", "uptime") }
        expectGatewayError(404, "host_not_found") { h.gateway.sshExec("nope", "uptime") }
        h.hosts.delete("host-thinkcentre")
        h.addHost(keyId = "missing-key-id")
        expectGatewayError(409, "ssh_key_missing") { h.gateway.sshExec("thinkcentre", "uptime") }
        h.hosts.delete("host-thinkcentre")
        h.addHost(keyId = key.id)
        h.ssh.failure = SshException("Host key verification failed for 'thinkcentre': pinned X, presented Y. Connection refused.")
        val mismatch = expectGatewayError(502, "host_key_mismatch") { h.gateway.sshExec("thinkcentre", "uptime") }
        assertTrue(mismatch.message!!.contains("Host key verification failed"))
        assertFalse(mismatch.message!!.contains("BEGIN OPENSSH"))
    }

    @Test
    fun apiCallEnforcesScopesAndInjectsVaultCredential() {
        val h = Harness()
        val secretValue = "super-secret-api-token-123"
        val cred = h.vault.addApiCredential("API token", VaultKind.API_KEY, secretValue)
        h.addConnector(name = "home", credentialId = cred.id, readEnabled = true, writeEnabled = false)

        val ok = h.gateway.apiCall("home", "GET", "/states?limit=2", null, null)
        assertEquals(1, h.http.calls.size)
        val prepared = h.http.calls[0]
        assertEquals("GET", prepared.method.wire)
        assertEquals("https://api.example.com/v1/states?limit=2", prepared.url)
        assertEquals("Bearer $secretValue", prepared.headers["Authorization"])
        assertEquals(200, ok.result.status)
        assertEquals("ok", Json.parseToJsonElement(ok.result.body).jsonObject["upstream"]!!.jsonPrimitive.content)
        assertFalse(ok.auditDetail.contains(secretValue))
        assertFalse(ok.auditDetail.contains("/states"))

        // Write is opt-in per connector and denied before any HTTP call.
        val denied = expectGatewayError(403, "connector_scope_disabled") { h.gateway.apiCall("home", "POST", "/services/light/turn_on", """{"entity_id":"light.kitchen"}""") }
        assertTrue(denied.message!!.contains("Write scope"))
        assertEquals(1, h.http.calls.size)

        // Enable write and retry with JSON body.
        h.connectors.upsert(h.connectors.findByName("home")!!.copy(writeEnabled = true))
        val post = h.gateway.apiCall("home", "POST", "/services/light/turn_on", """{"entity_id":"light.kitchen"}""")
        assertEquals(2, h.http.calls.size)
        assertEquals("POST", h.http.calls[1].method.wire)
        assertEquals("application/json", h.http.calls[1].contentType)
        assertEquals("""{"entity_id":"light.kitchen"}""", String(h.http.calls[1].body!!))
        assertEquals("200", post.auditDetail.substringAfter("upstream_status=").substringBefore(" "))

        // Disabled connector, missing credential, path traversal and upstream errors.
        h.connectors.upsert(h.connectors.findByName("home")!!.copy(enabled = false))
        expectGatewayError(403, "connector_disabled") { h.gateway.apiCall("home", "GET", "/states", null) }
        h.connectors.upsert(h.connectors.findByName("home")!!.copy(enabled = true))
        expectGatewayError(404, "connector_not_found") { h.gateway.apiCall("nope", "GET", "/x", null) }
        expectGatewayError(400, "invalid_request") { h.gateway.apiCall("home", "GET", "/../secret", null) }
        expectGatewayError(400, "invalid_request") { h.gateway.apiCall("home", "GET", "https://evil.example/steal", null) }
        expectGatewayError(400, "invalid_method") { h.gateway.apiCall("home", "TRACE", "/x", null) }
        h.vault.delete(cred.id)
        expectGatewayError(409, "connector_credential_missing") { h.gateway.apiCall("home", "GET", "/states", null) }

        val cred2 = h.vault.addApiCredential("API token 2", VaultKind.API_KEY, secretValue)
        h.connectors.upsert(h.connectors.findByName("home")!!.copy(credentialId = cred2.id))
        h.http.failure = ConnectorCallException("Connector request failed: timeout")
        val upstream = expectGatewayError(502, "connector_error") { h.gateway.apiCall("home", "GET", "/states", null) }
        assertFalse(upstream.message!!.contains(secretValue))
    }

    companion object {
        // Throwaway test-only key generated once for gateway tests; never a real user key.
        private val THROWAWAY = SshKeyGenerator.generateRsa("gateway-test-only", bits = 2048)
    }
}

package com.sunnyssh.app.integration

import com.sunnyssh.app.api.ApiCallOutcome
import com.sunnyssh.app.api.Gateway
import com.sunnyssh.app.api.GatewayException
import com.sunnyssh.app.api.SshOutcome
import com.sunnyssh.app.core.ApiScope
import com.sunnyssh.app.core.AppSettings
import com.sunnyssh.app.core.AuthType
import com.sunnyssh.app.core.ConnectorHttpMethod
import com.sunnyssh.app.core.ConnectorPolicy
import com.sunnyssh.app.core.ConnectorPolicyException
import com.sunnyssh.app.core.DeviceInfo
import com.sunnyssh.app.core.DiscoveredHost
import com.sunnyssh.app.core.ServerInfo
import com.sunnyssh.app.core.SshCommandPolicy
import com.sunnyssh.app.core.VaultKind
import com.sunnyssh.app.data.ConnectorRepository
import com.sunnyssh.app.data.HostRepository
import com.sunnyssh.app.data.VaultRepository
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.Locale

/**
 * Universal gateway implementation behind Sunny's scoped API. It resolves
 * vault credentials internally, executes SSH/HTTP operations and returns only
 * results/metadata. Secret values are never serialized into responses.
 */
class GatewayService(
    private val settingsProvider: () -> AppSettings,
    private val vault: VaultRepository,
    private val hosts: HostRepository,
    private val connectors: ConnectorRepository,
    private val sshExecutor: SshExecutor,
    private val connectorExecutor: ConnectorHttpExecutor,
    private val discoveredHostsProvider: () -> List<DiscoveredHost> = { emptyList() },
    private val auditCountProvider: () -> Int = { 0 },
    private val deviceInfo: () -> DeviceInfo,
    private val clock: () -> Long = System::currentTimeMillis
) : Gateway {

    override fun status(serverInfo: ServerInfo): JsonObject {
        val now = clock()
        val cfg = settingsProvider()
        val dev = deviceInfo()
        val vaultSummary = vault.summary()
        val hostList = hosts.list()
        val connectorList = connectors.list()
        val tailscaleIp = serverInfo.tailscaleIp
        return buildJsonObject {
            put("ok", true)
            put("service", "sunnyssh")
            put("product", "SunnySSH")
            put("vendor", "Roman AI Labs")
            put("version", dev.appVersion)
            put("timestamp", now / 1000.0)
            put("time", com.sunnyssh.app.core.isoTime(now))
            put("device", buildJsonObject {
                put("model", dev.model)
                put("android_version", dev.androidVersion)
                put("sdk_int", dev.sdkInt)
                put("app_version", dev.appVersion)
            })
            put("server", buildJsonObject {
                put("listening", serverInfo.listening)
                putOrNull("url", if (serverInfo.listening && tailscaleIp != null) "http://$tailscaleIp:${serverInfo.port}" else null)
                put("port", serverInfo.port)
                put("bind_policy", "Tailscale 100.64.0.0/10 only (never 0.0.0.0, LAN or loopback)")
            })
            put("tailscale", buildJsonObject {
                putOrNull("ip", tailscaleIp)
                put("listening", serverInfo.listening)
            })
            put("vault", buildJsonObject {
                put("items", vaultSummary.total)
                put("ssh_keys", vaultSummary.sshKeys)
                put("api_keys", vaultSummary.apiKeys)
                put("tokens", vaultSummary.tokens)
                put("passwords", vaultSummary.passwords)
            })
            put("hosts", buildJsonObject {
                put("count", hostList.size)
                put("enabled", hostList.count { it.enabled })
                put("full_shell_enabled", hostList.count { it.enabled && it.fullShellScope && !it.allowlistEnabled })
            })
            put("connectors", buildJsonObject {
                put("count", connectorList.size)
                put("enabled", connectorList.count { it.enabled })
                put("write_enabled", connectorList.count { it.enabled && it.writeEnabled })
            })
            put("scopes", buildJsonObject {
                put("global_active", cfg.activeScopeCount)
                put("global_total", ApiScope.entries.size)
                for (scope in ApiScope.entries) put(scope.wire, cfg.isScopeEnabled(scope))
            })
            put("audit", buildJsonObject { put("entries", auditCountProvider()) })
        }
    }

    override fun connectors(): JsonObject {
        val list = connectors.list()
        return buildJsonObject {
            put("ok", true)
            put("count", list.size)
            put("connectors", buildJsonArray {
                for (c in list) add(buildJsonObject {
                    put("name", c.name)
                    put("label", c.label)
                    put("template", c.templateId)
                    put("base_url", c.baseUrl)
                    put("auth_type", c.authType.wire)
                    if (c.authType == AuthType.HEADER) put("header_name", c.headerName)
                    if (c.authType == AuthType.BASIC) put("username", c.username)
                    val credName = c.credentialId?.let { vault.find(it)?.name }
                    putOrNull("credential_name", credName)
                    put("scopes", buildJsonObject {
                        put("enabled", c.enabled)
                        put("read", c.readEnabled)
                        put("write", c.writeEnabled)
                    })
                    put("read_methods", buildJsonArray {
                        ConnectorHttpMethod.entries.filter { it.readOnly }.forEach { add(JsonPrimitive(it.wire)) }
                    })
                    put("write_methods", buildJsonArray {
                        ConnectorHttpMethod.entries.filterNot { it.readOnly }.forEach { add(JsonPrimitive(it.wire)) }
                    })
                    put("call_endpoint", "/api/${c.name}/call")
                })
            })
        }
    }

    override fun hosts(): JsonObject {
        val list = hosts.list()
        val pending = discoveredHostsProvider().filterNot { discovered ->
            list.any { host ->
                host.name.equals(discovered.slug, ignoreCase = true) ||
                    (host.hostname.equals(discovered.hostname, ignoreCase = true) &&
                        host.port == discovered.port &&
                        (discovered.username.isBlank() || host.username.equals(discovered.username, ignoreCase = true)))
            }
        }
        return buildJsonObject {
            put("ok", true)
            put("count", list.size)
            put("hosts", buildJsonArray {
                for (h in list) add(buildJsonObject {
                    put("name", h.name)
                    put("hostname", h.hostname)
                    put("port", h.port)
                    put("username", h.username)
                    val keyItem = vault.find(h.keyId)
                    putOrNull("key_name", keyItem?.name)
                    putOrNull("key_fingerprint", keyItem?.fingerprint)
                    put("enabled", h.enabled)
                    put("scopes", buildJsonObject {
                        put("read", h.readScope)
                        put("allowlist", h.allowlistEnabled)
                        put("full_shell", h.fullShellScope)
                    })
                    put("pinned_fingerprint", h.pinnedFingerprint)
                    put("host_key_pinned", h.isPinned)
                    putOrNull("last_success_at", h.lastSuccessMillis?.let { com.sunnyssh.app.core.isoTime(it) })
                    put("allowlist_commands", buildJsonArray {
                        SshCommandPolicy.allowlistedCommands().forEach { add(JsonPrimitive(it)) }
                    })
                    put("exec_endpoint", "/ssh/${h.name}/exec")
                })
            })
            put("discovered_count", pending.size)
            put("discovered_hosts", buildJsonArray {
                for (d in pending) add(buildJsonObject {
                    put("alias", d.alias)
                    put("hostname", d.hostname)
                    put("port", d.port)
                    put("username", d.username)
                    putOrNull("identity_file", d.identityFile)
                    putOrNull("key_name", d.keyName)
                    putOrNull("key_fingerprint", d.keyFingerprint)
                    put("key_encrypted", d.keyEncrypted)
                    put("source", d.source)
                    put("from_known_hosts", d.fromKnownHosts)
                    putOrNull("note", d.note)
                    put("approved", false)
                })
            })
        }
    }

    override fun scopes(): JsonObject {
        val cfg = settingsProvider()
        return buildJsonObject {
            put("ok", true)
            put("global", buildJsonObject {
                for (scope in ApiScope.entries) put(scope.wire, buildJsonObject {
                    put("enabled", cfg.isScopeEnabled(scope))
                    put("default", scope.defaultEnabled)
                    put("read_only", scope.readOnly)
                    put("endpoint", scope.endpoint)
                    put("description", scope.description)
                })
            })
            put("hosts", buildJsonArray {
                for (h in hosts.list()) add(buildJsonObject {
                    put("name", h.name)
                    put("enabled", h.enabled)
                    put("read", h.readScope)
                    put("allowlist", h.allowlistEnabled)
                    put("full_shell", h.fullShellScope)
                })
            })
            put("connectors", buildJsonArray {
                for (c in connectors.list()) add(buildJsonObject {
                    put("name", c.name)
                    put("enabled", c.enabled)
                    put("read", c.readEnabled)
                    put("write", c.writeEnabled)
                })
            })
        }
    }

    override fun sshExec(hostName: String, command: String): SshOutcome {
        val host = hosts.findByName(hostName)
            ?: throw GatewayException(404, "host_not_found", "No SSH host named '$hostName' is configured.")
        if (!host.enabled) {
            throw GatewayException(403, "host_disabled", "Host '$hostName' is disabled.")
        }
        val decision = SshCommandPolicy.authorize(host, command)
        if (!decision.allowed) {
            throw GatewayException(403, "command_not_allowed", decision.reason ?: "Command denied by host policy.")
        }
        if (!host.isPinned) {
            throw GatewayException(
                409,
                "host_key_unpinned",
                "Host '$hostName' has no pinned host key yet. Open SunnySSH → Scopes → Test to confirm and pin the host key first."
            )
        }
        val keyItem = vault.find(host.keyId)
            ?: throw GatewayException(409, "ssh_key_missing", "The SSH key for host '$hostName' is missing from the vault.")
        if (keyItem.kind != VaultKind.SSH_KEY) {
            throw GatewayException(409, "ssh_key_missing", "The credential configured for host '$hostName' is not an SSH key.")
        }
        val secret = vault.secretFor(host.keyId)
            ?: throw GatewayException(409, "ssh_key_missing", "The SSH key for host '$hostName' could not be decrypted.")
        val result = try {
            sshExecutor.exec(host, secret, command.trim())
        } catch (e: HostKeyMismatchException) {
            throw GatewayException(502, "host_key_mismatch", e.message ?: "Host key verification failed.")
        } catch (e: SshException) {
            val message = e.message ?: "SSH execution failed."
            val code = if (message.contains("Host key verification failed", ignoreCase = true)) "host_key_mismatch" else "ssh_error"
            throw GatewayException(502, code, message)
        }
        val updated = hosts.recordSuccess(host.id, clock()) ?: host
        val detail = "host=${host.name} mode=${decision.mode} exit=${result.exitCode} duration_ms=${result.durationMs}"
        return SshOutcome(updated, decision.mode ?: "read", result, detail)
    }

    override fun apiCall(
        connectorName: String,
        method: String,
        path: String,
        body: String?,
        contentType: String?
    ): ApiCallOutcome {
        val connector = connectors.findByName(connectorName)
            ?: throw GatewayException(404, "connector_not_found", "No connector named '$connectorName' is configured.")
        if (!connector.enabled) {
            throw GatewayException(403, "connector_disabled", "Connector '$connectorName' is disabled.")
        }
        val httpMethod = ConnectorHttpMethod.fromWire(method)
            ?: throw GatewayException(400, "invalid_method", "method must be one of GET, HEAD, POST, PUT, PATCH, DELETE.")
        ConnectorPolicy.authorize(connector, httpMethod)?.let { reason ->
            throw GatewayException(403, "connector_scope_disabled", reason)
        }
        val credential = if (connector.authType == AuthType.NONE) {
            null
        } else {
            val credentialId = connector.credentialId
                ?: throw GatewayException(409, "connector_credential_missing", "Connector '$connectorName' has no credential configured.")
            vault.secretFor(credentialId)
                ?: throw GatewayException(409, "connector_credential_missing", "The credential for connector '$connectorName' is missing or could not be decrypted.")
        }
        val prepared = try {
            ConnectorPolicy.prepare(connector, credential, httpMethod.wire, path, body, contentType)
        } catch (e: ConnectorPolicyException) {
            throw GatewayException(400, "invalid_request", e.message ?: "Invalid connector request.")
        }
        val result = try {
            connectorExecutor.execute(prepared)
        } catch (e: ConnectorCallException) {
            throw GatewayException(502, "connector_error", e.message ?: "Connector request failed.")
        }
        val detail = "connector=${connector.name} method=${httpMethod.wire} upstream_status=${result.status} duration_ms=${result.durationMs}"
        return ApiCallOutcome(connector, httpMethod, result, detail)
    }

    private fun JsonObjectBuilder.putOrNull(key: String, value: String?) {
        if (value != null) put(key, value) else put(key, JsonNull)
    }
}

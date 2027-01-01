package com.sunnyssh.app.core

import java.net.URI
import java.time.Instant
import java.util.Locale

const val APP_VERSION_NAME = "2.0.0"
const val DEFAULT_API_PORT = 8787

fun isoTime(millis: Long): String = Instant.ofEpochMilli(millis).toString()

// ---------------------------------------------------------------------------
// Scopes
// ---------------------------------------------------------------------------

enum class ApiScope(
    val wire: String,
    val label: String,
    val endpoint: String,
    val description: String,
    val defaultEnabled: Boolean,
    val readOnly: Boolean
) {
    STATUS(
        "status", "Status", "GET /status",
        "Server, device, Tailscale and capability summary.",
        defaultEnabled = true, readOnly = true
    ),
    CONNECTORS(
        "connectors", "Connectors", "GET /connectors",
        "List configured connectors, base URLs, auth types and scope state. No credentials.",
        defaultEnabled = true, readOnly = true
    ),
    HOSTS(
        "hosts", "Hosts", "GET /hosts",
        "List configured SSH hosts, pinned host keys and scope state. No private keys.",
        defaultEnabled = true, readOnly = true
    ),
    SSH_EXEC(
        "ssh.exec", "SSH exec", "POST /ssh/{host}/exec",
        "Run a command on a configured host. Also gated by each host's read / full-shell scopes.",
        defaultEnabled = false, readOnly = false
    ),
    API_CALL(
        "api.call", "API calls", "POST /api/{connector}/call",
        "Call a configured HTTP connector with vault-injected auth. Also gated by each connector's read / write scopes.",
        defaultEnabled = false, readOnly = false
    ),
    LOGS(
        "logs", "Audit logs", "GET /logs",
        "Read the SunnySSH audit log.",
        defaultEnabled = true, readOnly = true
    ),
    SCOPES(
        "scopes", "Scopes", "GET /scopes",
        "Read global, host and connector scope state.",
        defaultEnabled = true, readOnly = true
    );

    companion object {
        fun defaults(): Map<ApiScope, Boolean> = entries.associateWith { it.defaultEnabled }
        fun fromWire(value: String?): ApiScope? = entries.firstOrNull { it.wire == value }
    }
}

data class AppSettings(
    val apiPort: Int = DEFAULT_API_PORT,
    val startOnBoot: Boolean = false,
    val onboardingComplete: Boolean = false,
    val scopes: Map<ApiScope, Boolean> = ApiScope.defaults(),
    /** Persistable Storage Access Framework tree URIs the user explicitly granted for discovery. */
    val grantedFolders: List<String> = emptyList()
) {
    fun isScopeEnabled(scope: ApiScope): Boolean = scopes[scope] ?: scope.defaultEnabled
    val activeScopeCount: Int get() = ApiScope.entries.count { isScopeEnabled(it) }

    companion object {
        fun default(): AppSettings = AppSettings()
    }
}

// ---------------------------------------------------------------------------
// Vault
// ---------------------------------------------------------------------------

enum class VaultKind(val wire: String, val label: String) {
    SSH_KEY("ssh_key", "SSH key"),
    API_KEY("api_key", "API key"),
    TOKEN("token", "Token"),
    PASSWORD("password", "Password");

    companion object {
        fun fromWire(value: String?): VaultKind? = entries.firstOrNull { it.wire == value }
    }
}

/** Metadata only. Secret material lives encrypted in the Android Keystore-backed vault. */
data class VaultItem(
    val id: String,
    val name: String,
    val kind: VaultKind,
    val fingerprint: String,
    val publicKey: String? = null,
    val createdAtMillis: Long = 0L,
    val source: String = "manual",
    val hasPassphrase: Boolean = false
)

/** Internal secret payload. Never serialized to metadata, logs, API responses or UI. */
data class VaultSecret(
    val value: String,
    val passphrase: String? = null
)

data class VaultSummary(
    val sshKeys: Int = 0,
    val apiKeys: Int = 0,
    val tokens: Int = 0,
    val passwords: Int = 0
) {
    val total: Int get() = sshKeys + apiKeys + tokens + passwords
}

// ---------------------------------------------------------------------------
// SSH hosts
// ---------------------------------------------------------------------------

data class HostConfig(
    val id: String,
    val name: String,
    val hostname: String,
    val port: Int = 22,
    val username: String,
    val keyId: String,
    val enabled: Boolean = true,
    val readScope: Boolean = true,
    val allowlistEnabled: Boolean = true,
    val fullShellScope: Boolean = false,
    val pinnedFingerprint: String = "",
    val createdAtMillis: Long = 0L,
    /** Timestamp of the last successful connection/test; persisted across restarts. */
    val lastSuccessMillis: Long? = null
) {
    val isPinned: Boolean get() = pinnedFingerprint.isNotBlank()

    /**
     * Returns a user-readable validation error, or null when valid.
     * Discovered hosts from known_hosts may be imported before a user/key is known
     * (allowIncomplete=true); manual editing still requires full connection details.
     * A blank pinned fingerprint is valid until the first Test/connection pins it.
     */
    fun validate(requireConnectionDetails: Boolean = true): String? {
        if (!isValidSlug(name)) return "Host name must be 2-32 lowercase letters, digits, '-' or '_'."
        if (hostname.isBlank() || hostname.length > 253 || hostname.any { it.isWhitespace() } || hostname.contains("/") || hostname.contains("@")) {
            return "Hostname must be a hostname or IP address without scheme, path or spaces."
        }
        if (port !in 1..65535) return "Port must be between 1 and 65535."
        if (requireConnectionDetails) {
            if (username.isBlank() || username.length > 64 || username.any { it.isWhitespace() }) {
                return "SSH username is required and cannot contain spaces."
            }
            if (keyId.isBlank()) return "Choose an SSH key from the vault."
        } else {
            if (username.length > 64 || username.any { it.isWhitespace() }) {
                return "SSH username cannot contain spaces."
            }
        }
        if (pinnedFingerprint.isNotBlank() && !isValidHostFingerprint(pinnedFingerprint)) {
            return "Host key fingerprint must be SHA256: followed by 43 base64 characters."
        }
        if (!allowlistEnabled && !fullShellScope) {
            return "Turning the command allowlist off requires the full-shell opt-in scope."
        }
        return null
    }
}

data class SshExecResult(
    val stdout: String,
    val stderr: String,
    val exitCode: Int,
    val durationMs: Long,
    val stdoutTruncated: Boolean = false,
    val stderrTruncated: Boolean = false
)

data class SshCommandDecision(
    val allowed: Boolean,
    val mode: String? = null,
    val reason: String? = null
)

// ---------------------------------------------------------------------------
// Connectors
// ---------------------------------------------------------------------------

enum class AuthType(val wire: String, val label: String) {
    NONE("none", "No auth"),
    BEARER("bearer", "Bearer token"),
    HEADER("header", "Custom header"),
    BASIC("basic", "Basic auth");

    companion object {
        fun fromWire(value: String?): AuthType? = entries.firstOrNull { it.wire == value?.trim()?.lowercase(Locale.US) }
    }
}

data class ConnectorTemplate(
    val id: String,
    val name: String,
    val description: String,
    val defaultBaseUrl: String,
    val authType: AuthType,
    val defaultHeaderName: String = ""
)

data class ConnectorConfig(
    val id: String,
    val name: String,
    val label: String,
    val templateId: String,
    val baseUrl: String,
    val authType: AuthType,
    val headerName: String = "",
    val username: String = "",
    val credentialId: String? = null,
    val enabled: Boolean = true,
    val readEnabled: Boolean = true,
    val writeEnabled: Boolean = false,
    val createdAtMillis: Long = 0L
) {
    fun validate(): String? {
        if (!isValidSlug(name)) return "Connector name must be 2-32 lowercase letters, digits, '-' or '_'."
        if (label.isBlank() || label.length > 60) return "Display label is required (max 60 characters)."
        if (!isValidHttpBaseUrl(baseUrl)) return "Base URL must be http(s)://host[:port][/path] without query, fragment or userinfo."
        if (authType != AuthType.NONE && credentialId.isNullOrBlank()) return "Choose a vault credential for ${authType.label}."
        if (authType == AuthType.HEADER) {
            if (!isValidHeaderName(headerName)) return "Header name is invalid or reserved."
        }
        if (authType == AuthType.BASIC && (username.isBlank() || username.length > 120)) {
            return "Basic auth requires a username."
        }
        if (!readEnabled && !writeEnabled) {
            // Allowed: effectively disabled, but warn-friendly. No validation error.
        }
        return null
    }
}

data class ConnectorCallResult(
    val status: Int,
    val headers: Map<String, String>,
    val body: String,
    val truncated: Boolean,
    val durationMs: Long
)

// ---------------------------------------------------------------------------
// Discovery
// ---------------------------------------------------------------------------

/**
 * Discovery metadata ONLY. There is intentionally no secret field here, so a
 * candidate can never leak a secret value through UI, logs or serialization.
 */
data class DiscoveryCandidate(
    val id: String,
    val name: String,
    val kind: VaultKind,
    val typeLabel: String,
    val fingerprint: String,
    val source: String,
    val fileName: String,
    val encrypted: Boolean = false
)

data class DiscoverySourceNote(
    val label: String,
    val accessible: Boolean,
    val note: String
)

/**
 * Metadata-only SSH host discovered from ~/.ssh/config or known_hosts.
 * It never contains private key material or secrets. [keyCandidateId] points
 * at a [DiscoveryCandidate] in the same scan when an IdentityFile was matched.
 */
data class DiscoveredHost(
    val id: String,
    val alias: String,
    val slug: String,
    val hostname: String,
    val port: Int = 22,
    val username: String = "",
    val identityFile: String? = null,
    val keyCandidateId: String? = null,
    val keyName: String? = null,
    val keyFingerprint: String? = null,
    val keyEncrypted: Boolean = false,
    val source: String,
    val sourceFile: String = "",
    val fromKnownHosts: Boolean = false,
    val note: String? = null
)

data class DiscoveryScanResult(
    val candidates: List<DiscoveryCandidate> = emptyList(),
    val sources: List<DiscoverySourceNote> = emptyList(),
    val hosts: List<DiscoveredHost> = emptyList()
)

// ---------------------------------------------------------------------------
// Server / audit / token
// ---------------------------------------------------------------------------

enum class ServerPhase { STOPPED, WAITING_FOR_TAILSCALE, RUNNING, ERROR }

data class ServerInfo(
    val tailscaleIp: String?,
    val port: Int,
    val listening: Boolean
)

data class ServerState(
    val phase: ServerPhase = ServerPhase.STOPPED,
    val tailscaleIp: String? = null,
    val port: Int = DEFAULT_API_PORT,
    val error: String? = null,
    val startedAtMillis: Long? = null
) {
    val running: Boolean get() = phase == ServerPhase.RUNNING
    val url: String? get() = if (running && tailscaleIp != null) "http://$tailscaleIp:$port" else null
}

data class DeviceInfo(
    val model: String,
    val androidVersion: String,
    val sdkInt: Int,
    val appVersion: String = APP_VERSION_NAME
)

data class TokenInfo(
    val configured: Boolean = false,
    val prefix: String = "",
    val last4: String = "",
    val createdAtMillis: Long = 0L
) {
    val masked: String get() = if (configured) "$prefix…$last4" else "not generated"
}

/** One audited API request or in-app action. Never contains tokens, keys or secrets. */
data class AuditEntry(
    val id: String,
    val timestampMillis: Long,
    val time: String,
    val endpoint: String,
    val method: String,
    val path: String,
    val scope: String,
    val source: String,
    val remoteIp: String?,
    val status: Int,
    val result: String,
    val ok: Boolean,
    val detail: String,
    val durationMs: Long
)

// ---------------------------------------------------------------------------
// Validation helpers
// ---------------------------------------------------------------------------

private val SLUG_REGEX = Regex("^[a-z0-9][a-z0-9_-]{1,31}$")
private val HEADER_NAME_REGEX = Regex("^[A-Za-z][A-Za-z0-9-]{1,47}$")
private val RESERVED_HEADERS = setOf(
    "host", "content-length", "transfer-encoding", "connection", "upgrade", "te", "trailer",
    "proxy-authorization", "proxy-authenticate", "cookie", "authorization"
)
private val HOST_FINGERPRINT_REGEX = Regex("^SHA256:[A-Za-z0-9+/]{43}$")

fun isValidSlug(value: String): Boolean = SLUG_REGEX.matches(value)

fun slugify(value: String): String {
    val base = value.trim().lowercase(Locale.US)
        .replace(Regex("[^a-z0-9_-]+"), "-")
        .trim('-', '_')
        .take(32)
    return base.ifEmpty { "item" }
}

fun isValidHeaderName(value: String): Boolean {
    val v = value.trim()
    return HEADER_NAME_REGEX.matches(v) && v.lowercase(Locale.US) !in RESERVED_HEADERS
}

fun isValidHostFingerprint(value: String): Boolean = HOST_FINGERPRINT_REGEX.matches(value.trim())

fun isValidHttpBaseUrl(raw: String): Boolean {
    return try {
        val uri = URI(raw.trim().trimEnd('/'))
        val scheme = uri.scheme?.lowercase(Locale.US)
        (scheme == "http" || scheme == "https") &&
            !uri.host.isNullOrBlank() &&
            uri.rawUserInfo == null &&
            uri.rawQuery == null &&
            uri.rawFragment == null &&
            uri.port in -1..65535
    } catch (_: Exception) {
        false
    }
}

fun hostKeyFingerprintSha256(publicKeyBlob: ByteArray): String {
    val digest = java.security.MessageDigest.getInstance("SHA-256").digest(publicKeyBlob)
    return "SHA256:" + java.util.Base64.getEncoder().withoutPadding().encodeToString(digest)
}

fun secretFingerprint(value: String): String {
    val digest = java.security.MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
    return "sha256:" + digest.take(8).joinToString("") { "%02x".format(it) }
}

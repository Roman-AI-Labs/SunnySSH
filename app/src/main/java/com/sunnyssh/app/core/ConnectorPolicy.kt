package com.sunnyssh.app.core

import java.net.URI
import java.util.Base64
import java.util.Locale

class ConnectorPolicyException(message: String) : Exception(message)

enum class ConnectorHttpMethod(val wire: String, val readOnly: Boolean) {
    GET("GET", true),
    HEAD("HEAD", true),
    POST("POST", false),
    PUT("PUT", false),
    PATCH("PATCH", false),
    DELETE("DELETE", false);

    companion object {
        fun fromWire(value: String?): ConnectorHttpMethod? =
            entries.firstOrNull { it.wire == value?.trim()?.uppercase(Locale.US) }
    }
}

data class PreparedConnectorRequest(
    val method: ConnectorHttpMethod,
    val url: String,
    val headers: Map<String, String>,
    val body: ByteArray?,
    val contentType: String?
)

/**
 * Pure policy for the HTTP connector broker: scope enforcement, path/URL
 * safety, body limits and auth injection. Sunny never supplies headers or a
 * credential; the gateway injects them from the vault.
 */
object ConnectorPolicy {
    const val MAX_PATH_LENGTH = 2000
    const val MAX_BODY_BYTES = 32 * 1024
    const val MAX_CONTENT_TYPE_LENGTH = 100
    private val CONTENT_TYPE_REGEX = Regex("^[A-Za-z0-9!#$&^_.+-]+/[A-Za-z0-9!#$&^_.+-]+(;\\s*[A-Za-z0-9=._\"-]+)*$")

    fun authorize(connector: ConnectorConfig, method: ConnectorHttpMethod): String? {
        if (!connector.enabled) return "Connector '${connector.name}' is disabled."
        return if (method.readOnly) {
            if (!connector.readEnabled) "Read scope is disabled for connector '${connector.name}'." else null
        } else {
            if (!connector.writeEnabled) "Write scope is disabled for connector '${connector.name}' (write is opt-in)." else null
        }
    }

    /**
     * Validates method/path/body and builds the outbound request with the
     * vault credential injected. Throws [ConnectorPolicyException] with a
     * user-readable message that never contains credential material.
     */
    fun prepare(
        connector: ConnectorConfig,
        credential: VaultSecret?,
        methodRaw: String,
        pathRaw: String,
        body: String?,
        contentTypeRaw: String? = null
    ): PreparedConnectorRequest {
        val method = ConnectorHttpMethod.fromWire(methodRaw)
            ?: throw ConnectorPolicyException("method must be one of GET, HEAD, POST, PUT, PATCH, DELETE.")
        authorize(connector, method)?.let { throw ConnectorPolicyException(it) }

        val path = pathRaw.trim()
        if (path.isEmpty() || !path.startsWith("/") || path.length > MAX_PATH_LENGTH) {
            throw ConnectorPolicyException("path must start with '/' and be at most $MAX_PATH_LENGTH characters.")
        }
        if (path.startsWith("//") || path.contains("://") || path.contains('\\') || path.contains('#') ||
            path.any { it.isWhitespace() || it.isISOControl() }
        ) {
            throw ConnectorPolicyException("path must be a safe relative path (no scheme/host, backslashes, whitespace or fragments).")
        }
        val pathPart = path.substringBefore('?')
        for (segment in pathPart.split('/')) {
            if (segment == "." || segment == "..") {
                throw ConnectorPolicyException("path must not contain '.' or '..' segments.")
            }
            val lower = segment.lowercase(Locale.US)
            if (lower.contains("%2e") || lower.contains("%2f") || lower.contains("%5c")) {
                throw ConnectorPolicyException("path must not contain encoded dot or slash characters.")
            }
        }
        val baseUri = try {
            URI(connector.baseUrl.trim().trimEnd('/'))
        } catch (_: Exception) {
            throw ConnectorPolicyException("Connector base URL is invalid.")
        }
        if (!isValidHttpBaseUrl(connector.baseUrl)) throw ConnectorPolicyException("Connector base URL is invalid.")
        val full = baseUri.toString().trimEnd('/') + path
        val fullUri = try {
            URI(full)
        } catch (_: Exception) {
            throw ConnectorPolicyException("Constructed URL is invalid.")
        }
        if (fullUri.scheme?.lowercase(Locale.US) != baseUri.scheme?.lowercase(Locale.US) ||
            !fullUri.host.equals(baseUri.host, ignoreCase = true) ||
            fullUri.port != baseUri.port ||
            fullUri.rawUserInfo != null
        ) {
            throw ConnectorPolicyException("path must stay on the connector's configured host.")
        }

        if (method == ConnectorHttpMethod.GET || method == ConnectorHttpMethod.HEAD) {
            if (!body.isNullOrEmpty()) throw ConnectorPolicyException("${method.wire} requests cannot include a body.")
        }
        val bodyBytes = body?.toByteArray(Charsets.UTF_8)
        if (bodyBytes != null && bodyBytes.size > MAX_BODY_BYTES) {
            throw ConnectorPolicyException("Request body is too large (max $MAX_BODY_BYTES bytes).")
        }

        val headers = LinkedHashMap<String, String>()
        headers["Accept"] = "application/json"
        headers["User-Agent"] = "SunnySSH/$APP_VERSION_NAME"

        if (connector.authType != AuthType.NONE) {
            val secret = credential?.value?.trim().orEmpty()
            if (secret.isEmpty()) throw ConnectorPolicyException("Connector credential is missing from the vault.")
            if (secret.contains('\r') || secret.contains('\n')) {
                throw ConnectorPolicyException("Connector credential contains invalid characters.")
            }
            when (connector.authType) {
                AuthType.BEARER -> headers["Authorization"] = "Bearer $secret"
                AuthType.HEADER -> {
                    if (!isValidHeaderName(connector.headerName)) throw ConnectorPolicyException("Connector auth header name is invalid.")
                    headers[connector.headerName.trim()] = secret
                }
                AuthType.BASIC -> {
                    if (connector.username.isBlank()) throw ConnectorPolicyException("Basic auth username is missing.")
                    val token = Base64.getEncoder().encodeToString((connector.username + ":" + secret).toByteArray(Charsets.UTF_8))
                    headers["Authorization"] = "Basic $token"
                }
                AuthType.NONE -> Unit
            }
        }

        var contentType: String? = null
        if (bodyBytes != null) {
            contentType = when {
                !contentTypeRaw.isNullOrBlank() -> {
                    val ct = contentTypeRaw.trim()
                    if (ct.length > MAX_CONTENT_TYPE_LENGTH || ct.contains('\r') || ct.contains('\n') || !CONTENT_TYPE_REGEX.matches(ct)) {
                        throw ConnectorPolicyException("content_type is invalid.")
                    }
                    ct
                }
                body.trimStart().startsWith("{") || body.trimStart().startsWith("[") -> "application/json"
                else -> "text/plain; charset=utf-8"
            }
            headers["Content-Type"] = contentType
        }
        return PreparedConnectorRequest(method, fullUri.toString(), headers, bodyBytes, contentType)
    }
}

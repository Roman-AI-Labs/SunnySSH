package com.sunnyssh.app.api

import com.sunnyssh.app.core.ApiScope
import com.sunnyssh.app.core.AppSettings
import com.sunnyssh.app.core.ServerInfo
import com.sunnyssh.app.data.AuditLog
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.net.URLDecoder
import java.util.Locale

/**
 * Pure request router: bearer auth, global/per-resource scopes, rate limits,
 * validation, JSON responses and audit logging. Every request is audited,
 * including auth failures, disabled scopes and rate limits.
 */
class ApiRouter(
    private val tokenVerifier: (String?) -> Boolean,
    private val settingsProvider: () -> AppSettings,
    private val gateway: Gateway,
    private val auditLog: AuditLog,
    private val serverInfoProvider: () -> ServerInfo,
    private val rateLimiter: SlidingWindowRateLimiter = SlidingWindowRateLimiter(),
    private val clock: () -> Long = System::currentTimeMillis
) {
    private data class Handled(val response: ApiResponse, val result: String, val detail: String = "", val scope: String)

    private sealed class Route {
        data class Fixed(val method: String, val scope: ApiScope) : Route()
        data class SshExec(val host: String) : Route()
        data class ApiCall(val connector: String) : Route()
    }

    fun handle(request: ApiRequest): ApiResponse {
        val started = clock()
        val method = request.method.uppercase(Locale.US)
        val path = normalizePath(request.path)
        val endpoint = "$method ${path.take(110)}"
        var source = "anonymous@${request.remoteIp}"
        var handled: Handled
        try {
            val general = rateLimiter.check("general:${request.remoteIp}", GENERAL_LIMIT, WINDOW_MS)
            if (!general.allowed) {
                handled = errorHandled(
                    status = 429,
                    code = "rate_limited",
                    message = "Too many requests. Retry after ${general.retryAfterSeconds}s.",
                    headers = mapOf("Retry-After" to general.retryAfterSeconds.toString()),
                    detail = "general limit=$GENERAL_LIMIT/${WINDOW_MS / 1000}s",
                    scope = "rate_limit"
                )
            } else if (!tokenVerifier(request.headers["authorization"])) {
                handled = errorHandled(
                    status = 401,
                    code = "unauthorized",
                    message = "Missing or invalid bearer token",
                    headers = mapOf("WWW-Authenticate" to "Bearer"),
                    detail = "invalid or missing bearer token",
                    scope = "auth"
                )
            } else {
                source = "sunny@${request.remoteIp}"
                handled = route(request, method, path)
            }
        } catch (e: GatewayException) {
            handled = Handled(
                response = errorResponse(e.status, e.code, e.message ?: "Request failed", e.headers),
                result = "${e.status} ${e.code}",
                detail = e.auditDetail ?: "",
                scope = if (e.scope == "gateway") scopeForPath(path) else e.scope
            )
        } catch (_: Exception) {
            handled = Handled(
                response = errorResponse(500, "internal_error", "Internal server error"),
                result = "500 internal_error",
                detail = "",
                scope = "internal"
            )
        }
        val duration = (clock() - started).coerceAtLeast(0L)
        auditLog.append(
            endpoint = endpoint,
            method = method,
            path = path,
            scope = handled.scope,
            source = source,
            remoteIp = request.remoteIp,
            status = handled.response.status,
            result = handled.result,
            detail = handled.detail,
            durationMs = duration
        )
        return handled.response
    }

    private fun route(request: ApiRequest, method: String, path: String): Handled {
        val route = resolveRoute(path)
            ?: return errorHandled(404, "not_found", "Not found", detail = "unknown endpoint", scope = "none")
        val expectedMethod = when (route) {
            is Route.Fixed -> route.method
            is Route.SshExec, is Route.ApiCall -> "POST"
        }
        if (method != expectedMethod) {
            return errorHandled(
                status = 405,
                code = "method_not_allowed",
                message = "Use $expectedMethod $path",
                headers = mapOf("Allow" to expectedMethod),
                detail = "method $method not allowed",
                scope = "none"
            )
        }
        return when (route) {
            is Route.Fixed -> {
                val cfg = settingsProvider()
                if (!cfg.isScopeEnabled(route.scope)) return scopeDisabled(route.scope)
                endpointRateLimit(route.scope, request.remoteIp)?.let { return it }
                when (path) {
                    "/status" -> routeStatus()
                    "/connectors" -> routeSimple(gateway.connectors(), route.scope)
                    "/hosts" -> routeSimple(gateway.hosts(), route.scope)
                    "/scopes" -> routeSimple(gateway.scopes(), route.scope)
                    "/logs" -> routeLogs(request)
                    else -> errorHandled(404, "not_found", "Not found", scope = "none")
                }
            }
            is Route.SshExec -> {
                val cfg = settingsProvider()
                if (!cfg.isScopeEnabled(ApiScope.SSH_EXEC)) return scopeDisabled(ApiScope.SSH_EXEC)
                endpointRateLimit(ApiScope.SSH_EXEC, request.remoteIp)?.let { return it }
                routeSshExec(request, route.host)
            }
            is Route.ApiCall -> {
                val cfg = settingsProvider()
                if (!cfg.isScopeEnabled(ApiScope.API_CALL)) return scopeDisabled(ApiScope.API_CALL)
                endpointRateLimit(ApiScope.API_CALL, request.remoteIp)?.let { return it }
                routeApiCall(request, route.connector)
            }
        }
    }

    private fun resolveRoute(path: String): Route? {
        when (path) {
            "/status" -> return Route.Fixed("GET", ApiScope.STATUS)
            "/connectors" -> return Route.Fixed("GET", ApiScope.CONNECTORS)
            "/hosts" -> return Route.Fixed("GET", ApiScope.HOSTS)
            "/logs" -> return Route.Fixed("GET", ApiScope.LOGS)
            "/scopes" -> return Route.Fixed("GET", ApiScope.SCOPES)
        }
        val segments = path.trim('/').split('/')
        if (segments.size == 3) {
            val (first, rawName, action) = segments
            val name = decodeSegment(rawName) ?: return null
            if (!name.matches(Regex("^[a-z0-9][a-z0-9_-]{1,31}$"))) return null
            if (first == "ssh" && action == "exec") return Route.SshExec(name)
            if (first == "api" && action == "call") return Route.ApiCall(name)
        }
        return null
    }

    private fun scopeForPath(path: String): String = when (val r = resolveRoute(path)) {
        is Route.SshExec -> ApiScope.SSH_EXEC.wire
        is Route.ApiCall -> ApiScope.API_CALL.wire
        is Route.Fixed -> r.scope.wire
        null -> "gateway"
    }

    private fun decodeSegment(raw: String): String? = try {
        URLDecoder.decode(raw, "UTF-8")
    } catch (_: Exception) {
        null
    }

    private fun routeStatus(): Handled {
        val obj = gateway.status(serverInfoProvider())
        return Handled(ApiResponse(200, obj.toString()), "200 OK", "", ApiScope.STATUS.wire)
    }

    private fun routeSimple(obj: JsonObject, scope: ApiScope): Handled =
        Handled(ApiResponse(200, obj.toString()), "200 OK", "", scope.wire)

    private fun routeLogs(request: ApiRequest): Handled {
        val limitRaw = request.query["limit"]
        val limit = if (limitRaw == null) 50 else {
            limitRaw.toIntOrNull() ?: throw GatewayException(400, "invalid_query", "limit must be an integer.", scope = ApiScope.LOGS.wire)
        }
        val n = limit.coerceIn(1, 200)
        val entries = auditLog.list(n)
        val body = buildJsonObject {
            put("ok", true)
            put("scope", ApiScope.LOGS.wire)
            put("limit", n)
            put("entries", buildJsonArray {
                for (e in entries) add(AuditLog.entryToJson(e))
            })
        }
        return Handled(ApiResponse(200, body.toString()), "200 OK", "limit=$n", ApiScope.LOGS.wire)
    }

    private fun routeSshExec(request: ApiRequest, host: String): Handled {
        val obj = parseJsonObject(request.body, ApiScope.SSH_EXEC.wire)
        val unknown = obj.keys - setOf("command")
        if (unknown.isNotEmpty()) {
            throw GatewayException(400, "invalid_request", "unexpected field(s): ${unknown.sorted().joinToString(", ")}", scope = ApiScope.SSH_EXEC.wire)
        }
        val commandPrim = obj["command"] as? JsonPrimitive
        if (commandPrim == null || !commandPrim.isString) {
            throw GatewayException(400, "invalid_request", "command is required and must be a string.", scope = ApiScope.SSH_EXEC.wire)
        }
        val command = commandPrim.content.trim()
        if (command.isEmpty()) throw GatewayException(400, "invalid_request", "command must not be empty.", scope = ApiScope.SSH_EXEC.wire)
        val outcome = gateway.sshExec(host, command)
        val r = outcome.result
        val body = buildJsonObject {
            put("ok", true)
            put("host", outcome.host.name)
            put("mode", outcome.mode)
            put("exit_code", r.exitCode)
            put("stdout", r.stdout)
            put("stderr", r.stderr)
            put("stdout_truncated", r.stdoutTruncated)
            put("stderr_truncated", r.stderrTruncated)
            put("duration_ms", r.durationMs)
        }
        return Handled(ApiResponse(200, body.toString()), "200 OK", outcome.auditDetail, ApiScope.SSH_EXEC.wire)
    }

    private fun routeApiCall(request: ApiRequest, connector: String): Handled {
        val obj = parseJsonObject(request.body, ApiScope.API_CALL.wire)
        val unknown = obj.keys - setOf("method", "path", "body", "content_type")
        if (unknown.isNotEmpty()) {
            throw GatewayException(400, "invalid_request", "unexpected field(s): ${unknown.sorted().joinToString(", ")}", scope = ApiScope.API_CALL.wire)
        }
        val methodPrim = obj["method"] as? JsonPrimitive
        if (methodPrim == null || !methodPrim.isString) {
            throw GatewayException(400, "invalid_request", "method is required and must be a string.", scope = ApiScope.API_CALL.wire)
        }
        val pathPrim = obj["path"] as? JsonPrimitive
        if (pathPrim == null || !pathPrim.isString) {
            throw GatewayException(400, "invalid_request", "path is required and must be a string.", scope = ApiScope.API_CALL.wire)
        }
        val bodyElement = obj["body"]
        val body: String? = when {
            bodyElement == null || bodyElement is JsonNull -> null
            bodyElement is JsonPrimitive && bodyElement.isString -> bodyElement.content
            else -> bodyElement.toString()
        }
        val contentTypePrim = obj["content_type"] as? JsonPrimitive
        val contentType = when {
            contentTypePrim == null || contentTypePrim is JsonNull -> null
            contentTypePrim.isString -> contentTypePrim.content
            else -> throw GatewayException(400, "invalid_request", "content_type must be a string.", scope = ApiScope.API_CALL.wire)
        }
        val outcome = gateway.apiCall(connector, methodPrim.content, pathPrim.content, body, contentType)
        val r = outcome.result
        val bodyObj = buildJsonObject {
            put("ok", true)
            put("connector", outcome.connector.name)
            put("method", outcome.method.wire)
            put("status", r.status)
            put("headers", buildJsonObject { for ((k, v) in r.headers) put(k, v) })
            put("body", r.body)
            put("truncated", r.truncated)
            put("duration_ms", r.durationMs)
        }
        return Handled(ApiResponse(200, bodyObj.toString()), "200 OK", outcome.auditDetail, ApiScope.API_CALL.wire)
    }

    private fun endpointRateLimit(scope: ApiScope, remoteIp: String): Handled? {
        val limit = ENDPOINT_LIMITS[scope] ?: return null
        val decision = rateLimiter.check("${scope.wire}:$remoteIp", limit, WINDOW_MS)
        if (decision.allowed) return null
        return errorHandled(
            status = 429,
            code = "rate_limited",
            message = "Rate limit for ${scope.endpoint} exceeded. Retry after ${decision.retryAfterSeconds}s.",
            headers = mapOf("Retry-After" to decision.retryAfterSeconds.toString()),
            detail = "endpoint=${scope.wire} limit=$limit/${WINDOW_MS / 1000}s",
            scope = scope.wire
        )
    }

    private fun scopeDisabled(scope: ApiScope): Handled = errorHandled(
        status = 403,
        code = "scope_disabled",
        message = "Endpoint disabled in SunnySSH settings (scope: ${scope.wire})",
        detail = "scope=${scope.wire} disabled",
        scope = scope.wire
    )

    private fun parseJsonObject(body: String, scope: String): JsonObject {
        val text = body.trim()
        if (text.isEmpty()) throw GatewayException(400, "invalid_json", "Request body must be a JSON object", scope = scope)
        val obj = try {
            Json.parseToJsonElement(text) as? JsonObject
        } catch (_: Exception) {
            null
        } ?: throw GatewayException(400, "invalid_json", "Request body must be a valid JSON object", scope = scope)
        return obj
    }

    private fun errorHandled(
        status: Int,
        code: String,
        message: String,
        headers: Map<String, String> = emptyMap(),
        detail: String = "",
        scope: String
    ): Handled = Handled(errorResponse(status, code, message, headers), "$status $code", detail, scope)

    private fun errorResponse(status: Int, code: String, message: String, headers: Map<String, String> = emptyMap()): ApiResponse {
        val body = buildJsonObject {
            put("ok", false)
            put("error", code)
            put("message", message)
        }.toString()
        return ApiResponse(status, body, headers)
    }

    private fun normalizePath(raw: String): String {
        if (raw.isEmpty()) return "/"
        if (raw.length > 1) {
            val trimmed = raw.trimEnd('/')
            return if (trimmed.isEmpty()) "/" else trimmed
        }
        return raw
    }

    companion object {
        const val WINDOW_MS = 60_000L
        const val GENERAL_LIMIT = 60
        val ENDPOINT_LIMITS: Map<ApiScope, Int> = mapOf(
            ApiScope.SSH_EXEC to 20,
            ApiScope.API_CALL to 30
        )
    }
}

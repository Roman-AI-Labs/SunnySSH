package com.sunnyssh.app.integration

import com.sunnyssh.app.core.ConnectorCallResult
import com.sunnyssh.app.core.ConnectorHttpMethod
import com.sunnyssh.app.core.ConnectorPolicy
import com.sunnyssh.app.core.ConnectorPolicyException
import com.sunnyssh.app.core.PreparedConnectorRequest
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit

class ConnectorCallException(message: String) : Exception(message)

interface ConnectorHttpExecutor {
    fun execute(prepared: PreparedConnectorRequest): ConnectorCallResult
}

/**
 * OkHttp transport for connector calls. Redirects are NOT followed so an
 * injected auth header can never be forwarded to another host. Response bodies
 * are capped at 1 MiB; sensitive response headers are stripped.
 */
class OkHttpConnectorExecutor(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()
) : ConnectorHttpExecutor {
    override fun execute(prepared: PreparedConnectorRequest): ConnectorCallResult {
        val start = System.currentTimeMillis()
        val builder = Request.Builder().url(prepared.url)
        for ((k, v) in prepared.headers) builder.header(k, v)
        val body = prepared.body?.let { bytes ->
            bytes.toRequestBody(prepared.contentType?.toMediaTypeOrNull())
        }
        val method = prepared.method
        val requestBody = when (method) {
            ConnectorHttpMethod.GET, ConnectorHttpMethod.HEAD -> null
            ConnectorHttpMethod.POST, ConnectorHttpMethod.PUT, ConnectorHttpMethod.PATCH -> body ?: ByteArray(0).toRequestBody(null)
            ConnectorHttpMethod.DELETE -> body
        }
        builder.method(method.wire, requestBody)
        val request = builder.build()
        val response = executeWithRetry(request, method)
        response.use { res ->
            val headers = LinkedHashMap<String, String>()
            for (name in res.headers.names()) {
                val lower = name.lowercase()
                if (lower in HIDDEN_RESPONSE_HEADERS) continue
                headers[name] = res.headers.values(name).joinToString(", ")
            }
            val capped = CappedStream(MAX_RESPONSE_BYTES)
            res.body?.byteStream()?.use { input -> readCapped(input, capped) }
            return ConnectorCallResult(
                status = res.code,
                headers = headers,
                body = capped.text(),
                truncated = capped.truncated,
                durationMs = System.currentTimeMillis() - start
            )
        }
    }

    private fun executeWithRetry(request: Request, method: ConnectorHttpMethod): Response {
        var attempts = 0
        while (true) {
            try {
                return client.newCall(request).execute()
            } catch (e: Exception) {
                // One extra attempt for idempotent reads only (stale keep-alive connections, transient resets).
                // Writes are never retried automatically to avoid duplicate side effects.
                val idempotent = method == ConnectorHttpMethod.GET || method == ConnectorHttpMethod.HEAD
                if (idempotent && attempts == 0 && e is IOException) {
                    attempts++
                    continue
                }
                throw ConnectorCallException("Connector request failed: ${e.message ?: "network error"}")
            }
        }
    }

    private fun readCapped(input: InputStream, sink: CappedStream) {
        val buf = ByteArray(4096)
        while (true) {
            val n = try {
                input.read(buf)
            } catch (_: Exception) {
                break
            }
            if (n < 0) break
            sink.write(buf, 0, n)
        }
    }

    private class CappedStream(private val cap: Int) {
        private val out = ByteArrayOutputStream()
        var truncated = false
            private set

        fun write(buf: ByteArray, off: Int, len: Int) {
            val remaining = cap - out.size()
            if (remaining <= 0) {
                if (len > 0) truncated = true
                return
            }
            val keep = minOf(remaining, len)
            out.write(buf, off, keep)
            if (keep < len) truncated = true
        }

        fun text(): String = out.toString(Charsets.UTF_8.name())
    }

    companion object {
        const val MAX_RESPONSE_BYTES = 1024 * 1024
        private val HIDDEN_RESPONSE_HEADERS = setOf(
            "set-cookie", "set-cookie2", "proxy-authenticate", "proxy-authorization", "connection", "keep-alive", "transfer-encoding"
        )
    }
}

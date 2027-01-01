package com.sunnyssh.app.api

import com.sunnyssh.app.core.TailscaleAddress
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadFactory
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

data class ApiRequest(
    val method: String,
    val target: String,
    val path: String,
    val query: Map<String, String>,
    val headers: Map<String, String>,
    val body: String,
    val remoteIp: String,
    val receivedAtMillis: Long
)

data class ApiResponse(
    val status: Int,
    val body: String,
    val headers: Map<String, String> = emptyMap(),
    val contentType: String = "application/json; charset=utf-8"
)

class HttpParseException(val status: Int, message: String) : Exception(message)

/** Bounded HTTP/1.1 request parser. Rejects oversized headers/bodies and chunked bodies. */
object HttpRequestParser {
    data class Parsed(
        val method: String,
        val target: String,
        val path: String,
        val query: Map<String, String>,
        val headers: Map<String, String>,
        val body: String
    )

    private const val MAX_REQUEST_LINE = 4096
    private const val MAX_HEADERS = 64
    private val METHOD_REGEX = Regex("^[A-Z]{3,8}$")
    private val HEADER_NAME_REGEX = Regex("^[A-Za-z0-9!#$%&'*+.^_`|~-]+$")

    fun parse(input: InputStream, maxBodyBytes: Int, maxHeaderBytes: Int): Parsed {
        val requestLine = readLine(input, MAX_REQUEST_LINE, "request line")
            ?: throw HttpParseException(400, "empty request")
        val parts = requestLine.split(" ")
        if (parts.size != 3 || parts.any { it.isEmpty() }) {
            throw HttpParseException(400, "malformed request line")
        }
        val method = parts[0].uppercase()
        val target = parts[1]
        val version = parts[2]
        if (!METHOD_REGEX.matches(method)) throw HttpParseException(400, "unsupported method")
        if (!target.startsWith("/") || target.length > 2048) throw HttpParseException(400, "malformed request target")
        if (version != "HTTP/1.1" && version != "HTTP/1.0") throw HttpParseException(400, "unsupported HTTP version")

        val headers = LinkedHashMap<String, String>()
        var headerBytes = 0
        var headerCount = 0
        while (true) {
            val line = readLine(input, maxHeaderBytes, "headers")
                ?: throw HttpParseException(400, "incomplete headers")
            headerBytes += line.length + 2
            if (headerBytes > maxHeaderBytes) throw HttpParseException(431, "request headers too large")
            if (line.isEmpty()) break
            if (line[0] == ' ' || line[0] == '\t') throw HttpParseException(400, "folded headers are not supported")
            headerCount += 1
            if (headerCount > MAX_HEADERS) throw HttpParseException(431, "too many headers")
            val idx = line.indexOf(':')
            if (idx <= 0) throw HttpParseException(400, "malformed header")
            val name = line.substring(0, idx).trim()
            if (!HEADER_NAME_REGEX.matches(name)) throw HttpParseException(400, "malformed header name")
            val lower = name.lowercase()
            val value = line.substring(idx + 1).trim()
            if (headers.containsKey(lower)) {
                if (lower == "content-length" || lower == "authorization" || lower == "host") {
                    if (headers[lower] != value) throw HttpParseException(400, "conflicting duplicate header")
                    continue
                }
            }
            headers[lower] = value
        }
        if (headers.containsKey("transfer-encoding")) {
            throw HttpParseException(400, "chunked request bodies are not supported")
        }
        val contentLength: Long = headers["content-length"]?.let { raw ->
            if (raw.isEmpty() || raw.any { !it.isDigit() }) throw HttpParseException(400, "invalid Content-Length")
            raw.toLongOrNull() ?: throw HttpParseException(400, "invalid Content-Length")
        } ?: 0L
        if (contentLength > maxBodyBytes) throw HttpParseException(413, "request body too large (max $maxBodyBytes bytes)")
        if (contentLength < 0) throw HttpParseException(400, "invalid Content-Length")

        val bodyBytes = ByteArray(contentLength.toInt())
        var read = 0
        while (read < bodyBytes.size) {
            val n = input.read(bodyBytes, read, bodyBytes.size - read)
            if (n < 0) throw HttpParseException(400, "incomplete request body")
            read += n
        }
        val body = String(bodyBytes, StandardCharsets.UTF_8)

        val path = target.substringBefore('?').ifEmpty { "/" }
        val rawQuery = target.substringAfter('?', "")
        val query = LinkedHashMap<String, String>()
        if (rawQuery.isNotEmpty()) {
            for (pair in rawQuery.split('&')) {
                if (pair.isEmpty()) continue
                val idx = pair.indexOf('=')
                val rawKey = if (idx >= 0) pair.substring(0, idx) else pair
                val rawValue = if (idx >= 0) pair.substring(idx + 1) else ""
                val key = try {
                    URLDecoder.decode(rawKey, "UTF-8")
                } catch (_: Exception) {
                    throw HttpParseException(400, "malformed query string")
                }
                val value = try {
                    URLDecoder.decode(rawValue, "UTF-8")
                } catch (_: Exception) {
                    throw HttpParseException(400, "malformed query string")
                }
                query[key] = value
            }
        }
        return Parsed(method, target, path, query, headers, body)
    }

    private fun readLine(input: InputStream, maxBytes: Int, what: String): String? {
        val out = ByteArrayOutputStream()
        var any = false
        while (true) {
            val b = input.read()
            if (b < 0) {
                if (!any) return null
                if (out.size() == 0) return null
                return out.toString(StandardCharsets.ISO_8859_1.name())
            }
            any = true
            if (b == '\n'.code) {
                val bytes = out.toByteArray()
                val len = if (bytes.isNotEmpty() && bytes.last() == '\r'.code.toByte()) bytes.size - 1 else bytes.size
                return String(bytes, 0, len, StandardCharsets.ISO_8859_1)
            }
            if (out.size() >= maxBytes) throw HttpParseException(431, "$what too large")
            out.write(b)
        }
    }
}

/**
 * Small threaded HTTP server that can ONLY bind to a Tailscale 100.64.0.0/10
 * IPv4 address. It refuses loopback, LAN, cellular and wildcard addresses.
 */
class TailscaleHttpServer(
    private val bindAddress: InetAddress,
    val port: Int,
    private val handler: (ApiRequest) -> ApiResponse,
    private val maxBodyBytes: Int = 64 * 1024,
    private val maxHeaderBytes: Int = 8 * 1024,
    private val clock: () -> Long = System::currentTimeMillis,
    private val parseErrorAuditor: ((remoteIp: String, status: Int, message: String) -> Unit)? = null
) {
    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null
    private var executor: ThreadPoolExecutor? = null

    @Volatile
    var boundAddress: String? = null
        private set

    fun start() {
        require(TailscaleAddress.isTailscale(bindAddress)) {
            "Refusing to bind SunnySSH API to a non-Tailscale address: ${bindAddress.hostAddress}. Only 100.64.0.0/10 is allowed."
        }
        require(port in 1024..65535) { "Port must be in 1024..65535" }
        check(!running.get()) { "Server already running" }
        val socket = ServerSocket()
        socket.reuseAddress = true
        try {
            socket.bind(InetSocketAddress(bindAddress, port), 50)
        } catch (e: Exception) {
            try {
                socket.close()
            } catch (_: Exception) {
            }
            throw e
        }
        val counter = AtomicInteger(0)
        val factory = ThreadFactory { r ->
            Thread(r, "sunnyssh-http-${counter.incrementAndGet()}").apply { isDaemon = true }
        }
        executor = ThreadPoolExecutor(2, 8, 30L, TimeUnit.SECONDS, ArrayBlockingQueue(32), factory, ThreadPoolExecutor.AbortPolicy())
        serverSocket = socket
        boundAddress = bindAddress.hostAddress
        running.set(true)
        acceptThread = Thread({
            while (running.get()) {
                val client = try {
                    socket.accept()
                } catch (_: Exception) {
                    if (!running.get()) break
                    continue
                }
                try {
                    executor?.execute { handleClient(client) }
                } catch (_: Exception) {
                    try {
                        client.close()
                    } catch (_: Exception) {
                    }
                }
            }
        }, "sunnyssh-http-accept").apply {
            isDaemon = true
            start()
        }
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
        try {
            executor?.shutdownNow()
        } catch (_: Exception) {
        }
        try {
            acceptThread?.join(1000)
        } catch (_: Exception) {
        }
        serverSocket = null
        executor = null
        acceptThread = null
        boundAddress = null
    }

    private fun handleClient(socket: Socket) {
        socket.use { client ->
            try {
                client.soTimeout = 5000
                val input = BufferedInputStream(client.getInputStream())
                val parsed = try {
                    HttpRequestParser.parse(input, maxBodyBytes, maxHeaderBytes)
                } catch (e: HttpParseException) {
                    val remoteIp = client.inetAddress?.hostAddress ?: "unknown"
                    try {
                        parseErrorAuditor?.invoke(remoteIp, e.status, e.message ?: "bad request")
                    } catch (_: Exception) {
                    }
                    writeResponse(client.getOutputStream(), errorResponse(e.status, "bad_request", e.message ?: "Bad request"))
                    return
                }
                val request = ApiRequest(
                    method = parsed.method,
                    target = parsed.target,
                    path = parsed.path,
                    query = parsed.query,
                    headers = parsed.headers,
                    body = parsed.body,
                    remoteIp = client.inetAddress?.hostAddress ?: "unknown",
                    receivedAtMillis = clock()
                )
                val response = try {
                    handler(request)
                } catch (_: Exception) {
                    errorResponse(500, "internal_error", "Internal server error")
                }
                writeResponse(client.getOutputStream(), response)
            } catch (_: SocketTimeoutException) {
            } catch (_: Exception) {
                try {
                    writeResponse(client.getOutputStream(), errorResponse(500, "internal_error", "Internal server error"))
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun writeResponse(output: OutputStream, response: ApiResponse) {
        val bytes = response.body.toByteArray(StandardCharsets.UTF_8)
        val head = StringBuilder()
        head.append("HTTP/1.1 ").append(response.status).append(' ').append(reasonPhrase(response.status)).append("\r\n")
        head.append("Content-Type: ").append(response.contentType).append("\r\n")
        head.append("Content-Length: ").append(bytes.size).append("\r\n")
        head.append("Cache-Control: no-store\r\n")
        head.append("X-Content-Type-Options: nosniff\r\n")
        head.append("Connection: close\r\n")
        for ((k, v) in response.headers) {
            if (k.contains('\r') || k.contains('\n') || v.contains('\r') || v.contains('\n')) continue
            head.append(k).append(": ").append(v).append("\r\n")
        }
        head.append("\r\n")
        try {
            output.write(head.toString().toByteArray(StandardCharsets.US_ASCII))
            output.write(bytes)
            output.flush()
        } catch (_: Exception) {
        }
    }

    companion object {
        fun errorResponse(status: Int, code: String, message: String): ApiResponse {
            val body = buildJsonObject {
                put("ok", false)
                put("error", code)
                put("message", message)
            }.toString()
            return ApiResponse(status, body)
        }

        fun reasonPhrase(status: Int): String = when (status) {
            200 -> "OK"
            201 -> "Created"
            202 -> "Accepted"
            204 -> "No Content"
            400 -> "Bad Request"
            401 -> "Unauthorized"
            403 -> "Forbidden"
            404 -> "Not Found"
            405 -> "Method Not Allowed"
            409 -> "Conflict"
            413 -> "Payload Too Large"
            423 -> "Locked"
            429 -> "Too Many Requests"
            431 -> "Request Header Fields Too Large"
            500 -> "Internal Server Error"
            502 -> "Bad Gateway"
            503 -> "Service Unavailable"
            else -> "Error"
        }
    }
}

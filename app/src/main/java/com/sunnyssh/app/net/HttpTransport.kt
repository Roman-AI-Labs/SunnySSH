package com.sunnyssh.app.net

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

data class HttpRequest(
    val method: String,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val body: String? = null,
    val connectTimeoutMs: Int = 5_000,
    val readTimeoutMs: Int = 15_000,
    val maxResponseBytes: Int = 512 * 1024
)

data class HttpResponse(
    val status: Int,
    val body: String,
    val error: String? = null
) {
    val ok: Boolean get() = status in 200..299
}

interface HttpTransport {
    fun execute(request: HttpRequest): HttpResponse
}

/** Minimal HttpURLConnection transport. Never logs headers or bodies (they may carry credentials). */
class UrlConnectionHttpTransport : HttpTransport {
    override fun execute(request: HttpRequest): HttpResponse {
        var conn: HttpURLConnection? = null
        return try {
            val url = URL(request.url)
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = request.method.uppercase()
                connectTimeout = request.connectTimeoutMs
                readTimeout = request.readTimeoutMs
                instanceFollowRedirects = false
                useCaches = false
                setRequestProperty("User-Agent", "SunnySSH/1.0")
                for ((k, v) in request.headers) setRequestProperty(k, v)
            }
            val body = request.body
            if (body != null && request.method.uppercase() != "GET") {
                conn.doOutput = true
                if (request.headers.keys.none { it.equals("Content-Type", ignoreCase = true) }) {
                    conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                }
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream: InputStream? = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.use { readLimited(it, request.maxResponseBytes) } ?: ""
            HttpResponse(code, text, null)
        } catch (e: Exception) {
            HttpResponse(0, "", e.message ?: e.javaClass.simpleName)
        } finally {
            conn?.disconnect()
        }
    }

    private fun readLimited(input: InputStream, maxBytes: Int): String {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(4096)
        var total = 0
        while (total < maxBytes) {
            val toRead = minOf(buf.size, maxBytes - total)
            val n = input.read(buf, 0, toRead)
            if (n < 0) break
            out.write(buf, 0, n)
            total += n
        }
        return out.toString(Charsets.UTF_8.name())
    }
}

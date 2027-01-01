package com.sunnyssh.app

import com.sunnyssh.app.api.ApiResponse
import com.sunnyssh.app.api.TailscaleHttpServer
import com.sunnyssh.app.core.TailscaleAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket

/**
 * Real socket smoke test. Runs only when this machine actually has a Tailscale
 * 100.x address (skipped elsewhere); it never binds a non-Tailscale address.
 */
class TailscaleHttpServerIntegrationTest {
    private fun freePort(): Int = ServerSocket(0).use { it.localPort }

    private fun roundTrip(host: String, port: Int, raw: String): String {
        Socket().use { socket ->
            socket.connect(InetSocketAddress(host, port), 2000)
            socket.soTimeout = 3000
            socket.getOutputStream().write(raw.toByteArray(Charsets.UTF_8))
            socket.getOutputStream().flush()
            return socket.getInputStream().readBytes().toString(Charsets.UTF_8)
        }
    }

    @Test
    fun servesHttpAndAuditsParseErrorsOnRealTailscaleInterface() {
        val addr = TailscaleAddress.find()
        assumeTrue("No Tailscale 100.x address in this environment", addr != null)
        val host = addr!!.hostAddress!!
        val port = freePort()
        val parseErrors = mutableListOf<String>()
        var receivedPath = ""
        val server = TailscaleHttpServer(
            bindAddress = addr,
            port = port,
            handler = { req ->
                receivedPath = req.path
                ApiResponse(200, """{"ok":true,"path":"${req.path}","body":${if (req.body.isEmpty()) "null" else "\"${req.body.replace("\"", "'")}\""}}""")
            },
            parseErrorAuditor = { _, status, message -> parseErrors.add("$status:$message") }
        )
        server.start()
        try {
            assertEquals(host, server.boundAddress)
            val body = """{"hello":"sunny"}"""
            val ok = roundTrip(
                host, port,
                "POST /echo?x=1 HTTP/1.1\r\nHost: $host:$port\r\nContent-Length: ${body.toByteArray().size}\r\n\r\n$body"
            )
            assertTrue(ok.startsWith("HTTP/1.1 200 OK\r\n"))
            assertTrue(ok.contains("Cache-Control: no-store"))
            assertTrue(ok.contains("Connection: close"))
            assertTrue(ok.contains("\"path\":\"/echo\""))
            assertEquals("/echo", receivedPath)

            val bad = roundTrip(host, port, "BROKEN\r\n\r\n")
            assertTrue(bad.startsWith("HTTP/1.1 400 Bad Request\r\n"))
            assertTrue(bad.contains("\"error\":\"bad_request\""))
            assertEquals(1, parseErrors.size)
            assertTrue(parseErrors[0].startsWith("400:"))
        } finally {
            server.stop()
        }
    }
}

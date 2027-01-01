package com.sunnyssh.app

import com.sunnyssh.app.api.HttpParseException
import com.sunnyssh.app.api.HttpRequestParser
import com.sunnyssh.app.api.TailscaleHttpServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream

class HttpParserTest {
    private fun parse(raw: String, maxBody: Int = 1024, maxHeaders: Int = 1024) =
        HttpRequestParser.parse(ByteArrayInputStream(raw.toByteArray(Charsets.UTF_8)), maxBody, maxHeaders)

    @Test
    fun parsesGetWithQueryAndHeaders() {
        val req = parse("GET /logs?source=audit&limit=5 HTTP/1.1\r\nHost: 100.105.8.57:8787\r\nAuthorization: Bearer abc\r\n\r\n")
        assertEquals("GET", req.method)
        assertEquals("/logs", req.path)
        assertEquals("audit", req.query["source"])
        assertEquals("5", req.query["limit"])
        assertEquals("Bearer abc", req.headers["authorization"])
        assertEquals("", req.body)
    }

    @Test
    fun parsesPostJsonBodyAndCaseInsensitiveHeaderNames() {
        val body = """{"pair":"SOLCAD","action":"HOLD"}"""
        val raw = "POST /signal HTTP/1.1\r\nContent-Type: application/json\r\nContent-Length: ${body.toByteArray().size}\r\nX-Test: yes\r\n\r\n$body"
        val req = parse(raw)
        assertEquals("POST", req.method)
        assertEquals("/signal", req.path)
        assertEquals(body, req.body)
        assertEquals("yes", req.headers["x-test"])
    }

    @Test
    fun rejectsOversizedBodyAndChunkedEncoding() {
        expectStatus(413) { parse("POST /signal HTTP/1.1\r\nContent-Length: 5000\r\n\r\n", maxBody = 1024) }
        expectStatus(400) { parse("POST /signal HTTP/1.1\r\nTransfer-Encoding: chunked\r\n\r\n0\r\n\r\n") }
        expectStatus(400) { parse("POST /signal HTTP/1.1\r\nContent-Length: -1\r\n\r\n") }
        expectStatus(400) { parse("POST /signal HTTP/1.1\r\nContent-Length: 10\r\n\r\nshort") }
    }

    @Test
    fun rejectsMalformedRequestsAndOversizedHeaders() {
        expectStatus(400) { parse("") }
        expectStatus(400) { parse("GET /status\r\n\r\n") }
        expectStatus(400) { parse("GET status HTTP/1.1\r\n\r\n") }
        expectStatus(400) { parse("GET /status HTTP/2.0\r\n\r\n") }
        expectStatus(400) { parse("GET /status HTTP/1.1\r\nBad Header: x\r\n\r\n") }
        expectStatus(400) { parse("GET /status HTTP/1.1\r\nContent-Length: 1\r\nContent-Length: 2\r\n\r\nx") }
        expectStatus(431) { parse("GET /status HTTP/1.1\r\nX-Long: ${"a".repeat(200)}\r\n\r\n", maxHeaders = 100) }
        expectStatus(400) { parse("GET /status HTTP/1.1\r\nHost: x\r\nHost: y\r\n\r\n") }
    }

    @Test
    fun responseErrorShapeIsJson() {
        val resp = TailscaleHttpServer.errorResponse(413, "bad_request", "too large")
        assertTrue(resp.body.contains("\"ok\":false"))
        assertTrue(resp.body.contains("\"error\":\"bad_request\""))
        assertFalse(resp.body.contains("token"))
    }

    private fun expectStatus(status: Int, block: () -> Unit) {
        try {
            block()
            fail("Expected HttpParseException $status")
        } catch (e: HttpParseException) {
            assertEquals(status, e.status)
        }
    }
}

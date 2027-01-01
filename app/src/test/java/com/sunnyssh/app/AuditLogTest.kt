package com.sunnyssh.app

import com.sunnyssh.app.data.AuditLog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class AuditLogTest {
    @Test
    fun recordsScopeEndpointSourceResultAndPersistsWithoutSecrets() {
        val dir = Files.createTempDirectory("sunnyssh-audit-test").toFile()
        val file = File(dir, "audit.jsonl")
        var now = 1_800_000_000_000L
        val log = AuditLog(file) { now }
        log.append("GET /status", "GET", "/status", "status", "sunny@100.64.0.9", "100.64.0.9", 200, "200 OK", "", 12)
        now += 1000
        log.append(
            "POST /ssh/thinkcentre/exec", "POST", "/ssh/thinkcentre/exec", "ssh.exec",
            "sunny@100.64.0.9", "100.64.0.9", 403, "403 command_not_allowed",
            "command=cat .env rejected; Authorization: Bearer supersecret123 password=hunter2", 3
        )
        now += 1000
        log.append("APP /kill-switch", "APP", "/kill-switch", "kill_switch", "app-ui", null, 200, "token_revoked_server_stopped", "Kill switch engaged", 0)

        val list = log.list(10)
        assertEquals(3, list.size)
        assertEquals("APP /kill-switch", list[0].endpoint)
        assertEquals("kill_switch", list[0].scope)
        assertEquals("POST /ssh/thinkcentre/exec", list[1].endpoint)
        assertEquals("ssh.exec", list[1].scope)
        assertEquals("GET /status", list[2].endpoint)
        assertTrue(list[0].ok)
        assertFalse(list[1].ok)
        assertFalse(list[1].detail.contains("supersecret123"))
        assertFalse(list[1].detail.contains("hunter2"))
        assertTrue(list[1].detail.contains("Bearer [redacted]"))
        assertEquals("app-ui", list[0].source)

        val reloaded = AuditLog(file)
        assertEquals(3, reloaded.count())
        val oldest = reloaded.list(10).last()
        assertEquals("GET /status", oldest.endpoint)
        assertEquals("status", oldest.scope)
        assertEquals("200 OK", oldest.result)

        val exported = reloaded.exportJson()
        assertTrue(exported.contains("\"service\":\"sunnyssh\""))
        assertTrue(exported.contains("\"count\":3"))
        assertTrue(exported.contains("\"scope\":\"ssh.exec\""))
        assertFalse(exported.contains("supersecret123"))
        assertFalse(exported.contains("hunter2"))
        dir.deleteRecursively()
    }

    @Test
    fun sanitizesTokensBasicAuthAssignmentsAndPrivateKeyBlocks() {
        val sanitized = AuditLog.sanitizeDetail(
            "token=abc123 password: hunter2 Authorization: basic dXNlcjpwYXNz -----BEGIN OPENSSH PRIVATE KEY----- b3BlbnNzaC1rZXktdjEAAAA"
        )
        assertFalse(sanitized.contains("abc123"))
        assertFalse(sanitized.contains("hunter2"))
        assertFalse(sanitized.contains("dXNlcjpwYXNz"))
        assertFalse(sanitized.contains("b3BlbnNzaC1rZXktdjEAAAA"))
        assertTrue(sanitized.contains("[redacted]"))
        assertEquals(300, AuditLog.sanitizeDetail("x".repeat(500)).length)
    }
}

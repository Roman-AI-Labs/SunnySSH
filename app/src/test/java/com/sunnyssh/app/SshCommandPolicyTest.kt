package com.sunnyssh.app

import com.sunnyssh.app.core.HostConfig
import com.sunnyssh.app.core.SshCommandPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SshCommandPolicyTest {
    private val fingerprint = "SHA256:" + "A".repeat(43)

    private fun host(
        enabled: Boolean = true,
        readScope: Boolean = true,
        allowlistEnabled: Boolean = true,
        fullShellScope: Boolean = false
    ) = HostConfig(
        id = "host-1",
        name = "thinkcentre",
        hostname = "thinkcentre.local",
        port = 22,
        username = "daniel",
        keyId = "key-1",
        enabled = enabled,
        readScope = readScope,
        allowlistEnabled = allowlistEnabled,
        fullShellScope = fullShellScope,
        pinnedFingerprint = fingerprint
    )

    @Test
    fun allowlistAcceptsOnlyExactSafeReadCommands() {
        val expected = listOf("uptime", "date -u", "whoami", "id", "hostname", "uname -a", "df -h", "free -m")
        assertEquals(expected, SshCommandPolicy.allowlistedCommands())
        for (cmd in expected) {
            assertTrue("should allow $cmd", SshCommandPolicy.isAllowlisted(cmd))
        }
        assertTrue(SshCommandPolicy.isAllowlisted("  date   -u  "))
        val rejected = listOf(
            "", "sudo uptime", "rm -rf /", "cat .env", "cat ~/.ssh/id_rsa", "cat /etc/passwd",
            "uptime; reboot", "uptime && id", "uptime | cat", "uptime > /tmp/x", "uptime `id`", "uptime \$(id)",
            "uptime\nreboot", "date", "date +%s", "df", "free", "uname", "id -u", "hostname -f", "uptime -p",
            "/usr/bin/uptime", "uptime extra", "ls -la", "env", "printenv", "docker ps", "systemctl status ssh"
        )
        for (cmd in rejected) {
            assertFalse("should reject: ${cmd.replace("\n", "\\n")}", SshCommandPolicy.isAllowlisted(cmd))
        }
    }

    @Test
    fun defaultHostAllowsAllowlistedReadsAndDeniesEverythingElse() {
        val h = host()
        val ok = SshCommandPolicy.authorize(h, "uptime")
        assertTrue(ok.allowed)
        assertEquals("read", ok.mode)
        val denied = SshCommandPolicy.authorize(h, "cat /etc/shadow")
        assertFalse(denied.allowed)
        assertNotNull(denied.reason)
        val injected = SshCommandPolicy.authorize(h, "uptime; rm -rf /")
        assertFalse(injected.allowed)
    }

    @Test
    fun readScopeOffDeniesAllowlistedCommandsUnlessFullShellAllows() {
        val h = host(readScope = false)
        assertFalse(SshCommandPolicy.authorize(h, "uptime").allowed)
        // Full shell on but allowlist still on: allowlisted commands work, arbitrary still denied.
        val mixed = host(readScope = false, allowlistEnabled = true, fullShellScope = true)
        assertTrue(SshCommandPolicy.authorize(mixed, "uptime").allowed)
        assertFalse(SshCommandPolicy.authorize(mixed, "cat /etc/hostname").allowed)
    }

    @Test
    fun allowlistOffWithoutFullShellOptInDeniesEverything() {
        val h = host(allowlistEnabled = false, fullShellScope = false)
        val decision = SshCommandPolicy.authorize(h, "uptime")
        assertFalse(decision.allowed)
        assertTrue(decision.reason!!.contains("full-shell opt-in"))
        // Host config itself is invalid in this state.
        assertNotNull(h.validate())
    }

    @Test
    fun fullShellRequiresBothOptInAndAllowlistOff() {
        val h = host(allowlistEnabled = false, fullShellScope = true)
        assertNull(h.validate())
        val decision = SshCommandPolicy.authorize(h, "cat /etc/hostname | tr a-z A-Z; echo done")
        assertTrue(decision.allowed)
        assertEquals("full", decision.mode)
        assertFalse(SshCommandPolicy.authorize(h, "").allowed)
        assertFalse(SshCommandPolicy.authorize(h, "x".repeat(SshCommandPolicy.MAX_FULL_COMMAND_LENGTH + 1)).allowed)
        assertFalse(SshCommandPolicy.authorize(h, "echo hi\u0000").allowed)
    }

    @Test
    fun disabledHostIsAlwaysDenied() {
        val h = host(enabled = false, allowlistEnabled = false, fullShellScope = true)
        assertFalse(SshCommandPolicy.authorize(h, "uptime").allowed)
        assertFalse(SshCommandPolicy.authorize(h, "cat /etc/hostname").allowed)
    }

    @Test
    fun hostConfigValidationRequiresPinnedFingerprintAndSafeFlags() {
        val valid = host()
        assertNull(valid.validate())
        assertNotNull(valid.copy(name = "Bad Name").validate())
        assertNotNull(valid.copy(hostname = "https://host/path").validate())
        assertNotNull(valid.copy(port = 0).validate())
        assertNotNull(valid.copy(username = "").validate())
        assertNotNull(valid.copy(keyId = "").validate())
        // Unpinned hosts are valid until the first Test confirms and pins the host key.
        assertNull(valid.copy(pinnedFingerprint = "").validate())
        assertNotNull(valid.copy(pinnedFingerprint = "MD5:aa:bb").validate())
        assertNotNull(valid.copy(allowlistEnabled = false, fullShellScope = false).validate())
        assertNull(valid.copy(allowlistEnabled = false, fullShellScope = true).validate())
    }
}

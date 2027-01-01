package com.sunnyssh.app.integration

import com.sunnyssh.app.core.HostConfig
import com.sunnyssh.app.core.VaultKind
import com.sunnyssh.app.core.isValidHostFingerprint
import com.sunnyssh.app.data.AuditLog
import com.sunnyssh.app.data.HostRepository
import com.sunnyssh.app.data.VaultRepository

sealed class HostTestOutcome {
    abstract val host: HostConfig
    data class NeedsPin(override val host: HostConfig, val fingerprint: String) : HostTestOutcome()
    data class Success(
        override val host: HostConfig,
        val output: String,
        val exitCode: Int,
        val durationMs: Long
    ) : HostTestOutcome()
    data class Mismatch(
        override val host: HostConfig,
        val pinned: String,
        val presented: String
    ) : HostTestOutcome()
    data class Failure(override val host: HostConfig, val message: String) : HostTestOutcome()
}

/**
 * Explicit UI-driven host health checks and first-use host-key pinning.
 * Never auto-accepts a changed host key: a mismatch is returned as [HostTestOutcome.Mismatch]
 * and requires [repinAndTest] after explicit user confirmation.
 */
class HostHealthService(
    private val hosts: HostRepository,
    private val vault: VaultRepository,
    private val sshExecutor: SshExecutor,
    private val auditLog: AuditLog? = null,
    private val clock: () -> Long = System::currentTimeMillis
) {
    fun beginTest(hostId: String): HostTestOutcome {
        val host = hosts.findById(hostId) ?: throw IllegalArgumentException("Host not found.")
        if (!host.isPinned) {
            return try {
                val fingerprint = sshExecutor.probeHostKey(host.hostname, host.port)
                audit("APP /hosts/probe", "200 host_key_probed", 200, "host=${host.name} fingerprint=$fingerprint")
                HostTestOutcome.NeedsPin(host, fingerprint)
            } catch (e: Exception) {
                val message = e.message ?: "Could not probe host key."
                audit("APP /hosts/probe", "500 host_probe_failed", 500, "host=${host.name} error=$message")
                HostTestOutcome.Failure(host, message)
            }
        }
        return executeTest(host)
    }

    /** Called only after the user explicitly confirms the probed fingerprint. */
    fun confirmPinAndTest(hostId: String, fingerprint: String): HostTestOutcome {
        val host = hosts.findById(hostId) ?: throw IllegalArgumentException("Host not found.")
        val clean = fingerprint.trim()
        if (!isValidHostFingerprint(clean)) {
            return HostTestOutcome.Failure(host, "Invalid host key fingerprint.")
        }
        val updated = try {
            hosts.upsert(host.copy(pinnedFingerprint = clean), allowIncomplete = true)
        } catch (e: Exception) {
            return HostTestOutcome.Failure(host, e.message ?: "Could not save pinned host key.")
        }
        audit("APP /hosts/pin", "200 host_key_pinned", 200, "host=${updated.name} fingerprint=$clean")
        return executeTest(updated)
    }

    /** Called only after the user explicitly confirms "server was rebuilt, re-pin". */
    fun repinAndTest(hostId: String, presentedFingerprint: String): HostTestOutcome {
        val host = hosts.findById(hostId) ?: throw IllegalArgumentException("Host not found.")
        val clean = presentedFingerprint.trim()
        if (!isValidHostFingerprint(clean)) {
            return HostTestOutcome.Failure(host, "Invalid host key fingerprint.")
        }
        val old = host.pinnedFingerprint
        val updated = try {
            hosts.upsert(host.copy(pinnedFingerprint = clean), allowIncomplete = true)
        } catch (e: Exception) {
            return HostTestOutcome.Failure(host, e.message ?: "Could not re-pin host key.")
        }
        audit("APP /hosts/repin", "200 host_key_repinned", 200, "host=${updated.name} old=$old new=$clean")
        return executeTest(updated)
    }

    private fun executeTest(host: HostConfig): HostTestOutcome {
        if (host.keyId.isBlank()) {
            val message = "No SSH key is linked to this host. Edit the host to choose a vault key."
            audit("APP /hosts/test", "409 ssh_key_missing", 409, "host=${host.name} error=$message")
            return HostTestOutcome.Failure(host, message)
        }
        val keyItem = vault.find(host.keyId)
        if (keyItem == null || keyItem.kind != VaultKind.SSH_KEY) {
            val message = "The vault SSH key for this host is missing."
            audit("APP /hosts/test", "409 ssh_key_missing", 409, "host=${host.name} error=$message")
            return HostTestOutcome.Failure(host, message)
        }
        val secret = vault.secretFor(host.keyId)
        if (secret == null) {
            val message = "The vault SSH key for this host could not be decrypted."
            audit("APP /hosts/test", "409 ssh_key_missing", 409, "host=${host.name} error=$message")
            return HostTestOutcome.Failure(host, message)
        }
        return try {
            val result = sshExecutor.exec(host, secret, TEST_COMMAND)
            val updated = hosts.recordSuccess(host.id, clock()) ?: host
            val output = buildString {
                append(result.stdout.trim())
                if (result.stderr.isNotBlank()) {
                    if (isNotEmpty()) append('\n')
                    append("stderr: ")
                    append(result.stderr.trim())
                }
                if (result.exitCode != 0) {
                    if (isNotEmpty()) append('\n')
                    append("exit code: ${result.exitCode}")
                }
            }.ifBlank { "(no output)" }
            audit(
                "APP /hosts/test",
                "200 host_test_ok",
                200,
                "host=${host.name} test=$TEST_COMMAND exit=${result.exitCode} duration_ms=${result.durationMs}"
            )
            HostTestOutcome.Success(updated, output, result.exitCode, result.durationMs)
        } catch (e: HostKeyMismatchException) {
            audit(
                "APP /hosts/test",
                "502 host_key_mismatch",
                502,
                "host=${host.name} pinned=${e.pinnedFingerprint} presented=${e.presentedFingerprint}"
            )
            HostTestOutcome.Mismatch(host, e.pinnedFingerprint, e.presentedFingerprint)
        } catch (e: SshException) {
            val message = e.message ?: "SSH test failed."
            val mismatch = parseMismatch(message)
            if (mismatch != null) {
                audit(
                    "APP /hosts/test",
                    "502 host_key_mismatch",
                    502,
                    "host=${host.name} pinned=${mismatch.pinned} presented=${mismatch.presented}"
                )
                HostTestOutcome.Mismatch(host, mismatch.pinned, mismatch.presented)
            } else {
                audit("APP /hosts/test", "502 host_test_failed", 502, "host=${host.name} error=$message")
                HostTestOutcome.Failure(host, message)
            }
        } catch (e: Exception) {
            val message = e.message ?: "SSH test failed."
            audit("APP /hosts/test", "500 host_test_failed", 500, "host=${host.name} error=$message")
            HostTestOutcome.Failure(host, message)
        }
    }

    private data class ParsedMismatch(val pinned: String, val presented: String)

    private fun parseMismatch(message: String): ParsedMismatch? {
        if (!message.contains("Host key verification failed", ignoreCase = true)) return null
        val match = Regex("pinned\\s+(SHA256:[A-Za-z0-9+/]{43}),\\s*presented\\s+(SHA256:[A-Za-z0-9+/]{43})")
            .find(message) ?: return null
        return ParsedMismatch(match.groupValues[1], match.groupValues[2])
    }

    private fun audit(endpoint: String, result: String, status: Int, detail: String) {
        auditLog?.append(
            endpoint = endpoint,
            method = "APP",
            path = endpoint.removePrefix("APP "),
            scope = "config",
            source = "app-ui",
            remoteIp = null,
            status = status,
            result = result,
            detail = detail
        )
    }

    companion object {
        const val TEST_COMMAND = "hostname; whoami"
    }
}

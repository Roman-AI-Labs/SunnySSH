package com.sunnyssh.app.core

/**
 * Per-host SSH command policy. Safe read commands are a strict allowlist; full
 * shell is a separate opt-in (allowlist OFF + fullShellScope ON). Policy is
 * enforced in the gateway before any network/key access.
 */
object SshCommandPolicy {
    const val MAX_FULL_COMMAND_LENGTH = 4000

    private val ALLOWED: Set<String> = linkedSetOf(
        "uptime",
        "date -u",
        "whoami",
        "id",
        "hostname",
        "uname -a",
        "df -h",
        "free -m"
    )

    private val SAFE_CHARS = Regex("^[A-Za-z0-9 ._-]+$")

    fun allowlistedCommands(): List<String> = ALLOWED.toList()

    fun isAllowlisted(command: String): Boolean {
        val trimmed = command.trim()
        if (trimmed.isEmpty() || trimmed.length > 200) return false
        if (trimmed.any { it == '\n' || it == '\r' || it == '\u0000' }) return false
        if (!SAFE_CHARS.matches(trimmed)) return false
        val normalized = trimmed.split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")
        return normalized in ALLOWED
    }

    fun authorize(host: HostConfig, command: String): SshCommandDecision {
        if (!host.enabled) {
            return SshCommandDecision(false, reason = "Host '${host.name}' is disabled.")
        }
        val trimmed = command.trim()
        if (trimmed.isEmpty()) return SshCommandDecision(false, reason = "command is required.")
        if (trimmed.length > MAX_FULL_COMMAND_LENGTH) {
            return SshCommandDecision(false, reason = "command is too long (max $MAX_FULL_COMMAND_LENGTH characters).")
        }
        if (trimmed.contains('\u0000')) return SshCommandDecision(false, reason = "command contains a NUL byte.")
        if (host.allowlistEnabled) {
            if (!host.readScope && !host.fullShellScope) {
                return SshCommandDecision(false, reason = "Read scope is disabled for host '${host.name}'.")
            }
            if (!isAllowlisted(trimmed)) {
                return SshCommandDecision(
                    false,
                    reason = "Command is not in the safe read allowlist for host '${host.name}'. " +
                        "Enable full-shell opt-in and turn the allowlist off for arbitrary commands."
                )
            }
            return SshCommandDecision(true, mode = "read")
        }
        if (!host.fullShellScope) {
            return SshCommandDecision(
                false,
                reason = "Command allowlist is off but full-shell opt-in is not enabled for host '${host.name}'."
            )
        }
        return SshCommandDecision(true, mode = "full")
    }
}

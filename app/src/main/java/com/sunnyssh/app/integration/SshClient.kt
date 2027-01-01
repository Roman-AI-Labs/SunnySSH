package com.sunnyssh.app.integration

import com.jcraft.jsch.ChannelExec
import com.jcraft.jsch.HostKey
import com.jcraft.jsch.HostKeyRepository
import com.jcraft.jsch.JSch
import com.jcraft.jsch.JSchException
import com.jcraft.jsch.Session
import com.jcraft.jsch.UserInfo
import com.sunnyssh.app.core.HostConfig
import com.sunnyssh.app.core.SshExecResult
import com.sunnyssh.app.core.VaultSecret
import com.sunnyssh.app.core.hostKeyFingerprintSha256
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.security.MessageDigest

open class SshException(message: String) : Exception(message)

/** Raised when a pinned host presents a different host key; never auto-accepted. */
class HostKeyMismatchException(
    val hostName: String,
    val pinnedFingerprint: String,
    val presentedFingerprint: String
) : SshException(
    "Host key verification failed for '$hostName': pinned $pinnedFingerprint, " +
        "presented $presentedFingerprint. Connection refused."
)

interface SshExecutor {
    fun exec(host: HostConfig, key: VaultSecret, command: String): SshExecResult
    fun probeHostKey(hostname: String, port: Int): String
}

/**
 * JSch-backed SSH broker. Host keys are strictly pinned per host using SHA-256
 * fingerprints; authentication is publickey-only using a vault key. Exec is
 * non-interactive (no PTY), bounded by timeout and output caps.
 */
class JschSshExecutor(
    private val connectTimeoutMs: Int = 10_000,
    private val commandTimeoutMs: Long = 20_000L
) : SshExecutor {
    override fun probeHostKey(hostname: String, port: Int): String {
        val repo = ProbeHostKeyRepository()
        val jsch = JSch().apply { hostKeyRepository = repo }
        var session: Session? = null
        try {
            session = jsch.getSession("sunnyssh-probe", hostname, port)
            session.setConfig("StrictHostKeyChecking", "yes")
            session.setConfig("PreferredAuthentications", "none")
            try {
                session.connect(connectTimeoutMs)
            } catch (_: JSchException) {
                // Host key verification happens before auth; auth failure is expected after capture.
            }
        } catch (e: Exception) {
            throw SshException("Could not probe host key from $hostname:$port: ${e.message ?: "connection failed"}")
        } finally {
            try {
                session?.disconnect()
            } catch (_: Exception) {
            }
        }
        return repo.fingerprint
            ?: throw SshException("Could not read a host key from $hostname:$port. Check the address, port and network.")
    }

    override fun exec(host: HostConfig, key: VaultSecret, command: String): SshExecResult {
        val start = System.currentTimeMillis()
        val repo = PinnedHostKeyRepository(host.pinnedFingerprint)
        val jsch = JSch().apply { hostKeyRepository = repo }
        var session: Session? = null
        try {
            val passphrase = key.passphrase?.takeIf { it.isNotEmpty() }?.toByteArray(Charsets.UTF_8)
            try {
                jsch.addIdentity("sunnyssh-${host.id}", key.value.toByteArray(Charsets.UTF_8), null, passphrase)
            } catch (e: Exception) {
                throw SshException("Could not load SSH key for host '${host.name}': ${e.message ?: "invalid key or passphrase"}")
            }
            session = jsch.getSession(host.username, host.hostname, host.port)
            session.setConfig("StrictHostKeyChecking", "yes")
            session.setConfig("PreferredAuthentications", "publickey")
            try {
                session.connect(connectTimeoutMs)
            } catch (e: JSchException) {
                val presented = repo.presentedFingerprint
                if (presented != null && presented != host.pinnedFingerprint) {
                    throw HostKeyMismatchException(host.name, host.pinnedFingerprint, presented)
                }
                throw SshException("SSH connection to '${host.name}' failed: ${e.message ?: "connection error"}")
            }

            val channel = session.openChannel("exec") as ChannelExec
            channel.setCommand(command)
            channel.setInputStream(null)
            channel.connect(connectTimeoutMs)
            val stdout = CappedBuffer(MAX_STDOUT_BYTES)
            val stderr = CappedBuffer(MAX_STDERR_BYTES)
            val outThread = Thread { pump(channel.inputStream, stdout) }.apply {
                isDaemon = true
                name = "sunnyssh-ssh-out"
                start()
            }
            val errThread = Thread { pump(channel.extInputStream, stderr) }.apply {
                isDaemon = true
                name = "sunnyssh-ssh-err"
                start()
            }
            val deadline = System.currentTimeMillis() + commandTimeoutMs
            while (!channel.isClosed && System.currentTimeMillis() < deadline) {
                try {
                    Thread.sleep(40)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    break
                }
            }
            val timedOut = !channel.isClosed
            if (timedOut) {
                try {
                    channel.disconnect()
                } catch (_: Exception) {
                }
                throw SshException("SSH command timed out after ${commandTimeoutMs / 1000}s on '${host.name}'.")
            }
            val exit = channel.exitStatus
            try {
                channel.disconnect()
            } catch (_: Exception) {
            }
            try {
                outThread.join(750)
                errThread.join(750)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
            return SshExecResult(
                stdout = stdout.text(),
                stderr = stderr.text(),
                exitCode = exit,
                durationMs = System.currentTimeMillis() - start,
                stdoutTruncated = stdout.truncated,
                stderrTruncated = stderr.truncated
            )
        } finally {
            try {
                session?.disconnect()
            } catch (_: Exception) {
            }
        }
    }

    private fun pump(input: InputStream, sink: CappedBuffer) {
        try {
            input.use { stream ->
                val buf = ByteArray(2048)
                while (true) {
                    val n = stream.read(buf)
                    if (n < 0) break
                    sink.write(buf, 0, n)
                }
            }
        } catch (_: Exception) {
        }
    }

    private class CappedBuffer(private val cap: Int) {
        private val out = ByteArrayOutputStream()
        var truncated: Boolean = false
            private set

        @Synchronized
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

        @Synchronized
        fun text(): String = out.toString(Charsets.UTF_8.name())
    }

    companion object {
        const val MAX_STDOUT_BYTES = 64 * 1024
        const val MAX_STDERR_BYTES = 16 * 1024
    }
}

/** Strict host-key pinning: only the exact pinned SHA256 fingerprint is accepted. */
class PinnedHostKeyRepository(private val expectedFingerprint: String) : HostKeyRepository {
    @Volatile
    var presentedFingerprint: String? = null
        private set

    override fun check(host: String?, key: ByteArray?): Int {
        if (key == null) return HostKeyRepository.NOT_INCLUDED
        val presented = hostKeyFingerprintSha256(key)
        presentedFingerprint = presented
        return if (MessageDigest.isEqual(presented.toByteArray(Charsets.UTF_8), expectedFingerprint.toByteArray(Charsets.UTF_8))) {
            HostKeyRepository.OK
        } else {
            HostKeyRepository.CHANGED
        }
    }

    override fun add(hostkey: HostKey?, ui: UserInfo?) {}
    override fun remove(host: String?, type: String?) {}
    override fun remove(host: String?, type: String?, key: ByteArray?) {}
    override fun getKnownHostsRepositoryID(): String = "sunnyssh-pinned"
    override fun getHostKey(): Array<HostKey> = emptyArray()
    override fun getHostKey(host: String?, type: String?): Array<HostKey> = emptyArray()
}

private class ProbeHostKeyRepository : HostKeyRepository {
    @Volatile
    var fingerprint: String? = null
        private set

    override fun check(host: String?, key: ByteArray?): Int {
        if (key != null) fingerprint = hostKeyFingerprintSha256(key)
        return HostKeyRepository.OK
    }

    override fun add(hostkey: HostKey?, ui: UserInfo?) {}
    override fun remove(host: String?, type: String?) {}
    override fun remove(host: String?, type: String?, key: ByteArray?) {}
    override fun getKnownHostsRepositoryID(): String = "sunnyssh-probe"
    override fun getHostKey(): Array<HostKey> = emptyArray()
    override fun getHostKey(host: String?, type: String?): Array<HostKey> = emptyArray()
}

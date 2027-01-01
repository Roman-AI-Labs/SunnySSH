package com.sunnyssh.app

import com.sunnyssh.app.api.GatewayException
import com.sunnyssh.app.core.DiscoveredHost
import com.sunnyssh.app.core.DiscoveryScanResult
import com.sunnyssh.app.core.HostConfig
import com.sunnyssh.app.core.ServerInfo
import com.sunnyssh.app.core.SshExecResult
import com.sunnyssh.app.core.VaultKind
import com.sunnyssh.app.core.VaultSecret
import com.sunnyssh.app.data.AuditLog
import com.sunnyssh.app.data.ConnectorRepository
import com.sunnyssh.app.data.DiscoverySession
import com.sunnyssh.app.data.HostRepository
import com.sunnyssh.app.data.VaultRepository
import com.sunnyssh.app.integration.ConnectorCallException
import com.sunnyssh.app.integration.ConnectorHttpExecutor
import com.sunnyssh.app.integration.GatewayService
import com.sunnyssh.app.integration.GeneratedSshKey
import com.sunnyssh.app.integration.HostHealthService
import com.sunnyssh.app.integration.HostKeyMismatchException
import com.sunnyssh.app.integration.HostTestOutcome
import com.sunnyssh.app.integration.KeyDiscovery
import com.sunnyssh.app.integration.SshException
import com.sunnyssh.app.integration.SshExecutor
import com.sunnyssh.app.integration.SshKeyGenerator
import com.sunnyssh.app.security.SecretStore
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.nio.file.Files

class HostDiscoveryTest {
    private class FakeSecretStore : SecretStore {
        val values = mutableMapOf<String, String>()
        override fun put(key: String, value: String) { values[key] = value }
        override fun get(key: String): String? = values[key]
        override fun remove(key: String) { values.remove(key) }
        override fun contains(key: String): Boolean = values.containsKey(key)
    }

    private class FakeSsh : SshExecutor {
        var probeFingerprint = FP1
        var presentedFingerprint = FP1
        val execCommands = mutableListOf<String>()
        val execHosts = mutableListOf<HostConfig>()
        override fun exec(host: HostConfig, key: VaultSecret, command: String): SshExecResult {
            execCommands.add(command)
            execHosts.add(host)
            if (host.pinnedFingerprint != presentedFingerprint) {
                throw HostKeyMismatchException(host.name, host.pinnedFingerprint, presentedFingerprint)
            }
            return SshExecResult("gpu-host\nalice\n", "", 0, 42)
        }
        override fun probeHostKey(hostname: String, port: Int): String = probeFingerprint
    }

    private class FakeHttp : ConnectorHttpExecutor {
        override fun execute(prepared: com.sunnyssh.app.core.PreparedConnectorRequest) =
            throw ConnectorCallException("not used")
    }

    private fun makeFakeSshTree(): Triple<File, GeneratedSshKey, com.sunnyssh.app.integration.DirectoryScan> {
        val dir = Files.createTempDirectory("sunnyssh-host-discovery").toFile()
        val generated = SshKeyGenerator.generateRsa("throwaway-host-discovery", bits = 2048)
        File(dir, "id_throwaway").writeText(generated.privateKeyPem)
        File(dir, "id_throwaway.pub").writeText(generated.publicKeyLine)
        File(dir, "config").writeText(
            """
            Host alpha
                HostName 192.0.2.10
                User alice
                Port 2222
                IdentityFile ~/.ssh/id_throwaway

            Host beta gamma
                HostName beta.example.test
                User bob
                IdentityFile ~/.ssh/id_throwaway

            Host delta
                HostName 198.51.100.7

            Host *
                User defaultuser
            """.trimIndent() + "\n"
        )
        File(dir, "known_hosts").writeText(
            """
            192.0.2.10 ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAITest
            192.0.2.44 ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAITest
            [203.0.113.9]:2200 ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAITest
            |1|abcdefgh|ijklmnop ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAITest
            *.wild ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAITest
            """.trimIndent() + "\n"
        )
        val scan = KeyDiscovery.scanDirectory(dir, "Fake .ssh")
        return Triple(dir, generated, scan)
    }

    @Test
    fun discoveryFindsConfigAndKnownHostsWithMetadataOnly() {
        val (dir, generated, scan) = makeFakeSshTree()
        try {
            assertTrue(scan.note.accessible)
            assertEquals(6, scan.hosts.size)
            val alpha = scan.hosts.first { it.alias == "alpha" }
            assertEquals("192.0.2.10", alpha.hostname)
            assertEquals(2222, alpha.port)
            assertEquals("alice", alpha.username)
            assertEquals("~/.ssh/id_throwaway", alpha.identityFile)
            assertFalse(alpha.fromKnownHosts)
            assertNotNull(alpha.keyCandidateId)
            assertEquals(generated.fingerprint, alpha.keyFingerprint)
            assertEquals("id_throwaway", alpha.keyName)
            assertTrue(scan.candidates.any { it.id == alpha.keyCandidateId && it.kind == VaultKind.SSH_KEY })

            val gamma = scan.hosts.first { it.alias == "gamma" }
            assertEquals("beta.example.test", gamma.hostname)
            assertEquals("bob", gamma.username)
            assertEquals(generated.fingerprint, gamma.keyFingerprint)

            val delta = scan.hosts.first { it.alias == "delta" }
            assertEquals("defaultuser", delta.username)
            assertNull(delta.identityFile)
            assertNull(delta.keyCandidateId)

            val known = scan.hosts.first { it.hostname == "192.0.2.44" }
            assertTrue(known.fromKnownHosts)
            assertEquals("", known.username)
            assertNull(known.identityFile)
            assertNull(known.keyCandidateId)
            val knownPort = scan.hosts.first { it.hostname == "203.0.113.9" }
            assertEquals(2200, knownPort.port)
            assertFalse(scan.hosts.any { it.hostname == "192.0.2.10" && it.fromKnownHosts })
            assertFalse(scan.hosts.any { it.hostname == "*.wild" })
            assertFalse(scan.hosts.any { it.hostname.contains("|") })

            // Metadata (what UI/API see) never contains private key material.
            val metadata = scan.hosts.joinToString("\n") + scan.candidates.joinToString("\n")
            assertFalse(metadata.contains("BEGIN OPENSSH PRIVATE KEY"))
            assertFalse(metadata.contains(generated.privateKeyPem.take(40)))
            // In-memory material is held only for explicit per-item approval.
            assertNotNull(scan.materials[alpha.keyCandidateId])
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun approvalImportsHostAndKeyThenPersistsAcrossRestart() {
        val (dir, generated, scan) = makeFakeSshTree()
        try {
            val store = FakeSecretStore()
            val vaultFile = File(dir, "vault_meta.json")
            val hostsFile = File(dir, "hosts.json")
            val vault = VaultRepository(store, vaultFile) { 1_800_000_000_000L }
            val hosts = HostRepository(hostsFile) { 1_800_000_000_000L }
            val session = DiscoverySession(vault, hosts) { 1_800_000_000_000L }
            session.replace(
                DiscoveryScanResult(candidates = scan.candidates, sources = listOf(scan.note), hosts = scan.hosts),
                scan.materials
            )

            // Scanning alone imports nothing.
            assertEquals(0, vault.list().size)
            assertEquals(0, hosts.list().size)

            val alphaDiscovery = session.snapshot().hosts.first { it.alias == "alpha" }
            val alpha = session.approveHost(alphaDiscovery.id)
            assertTrue(alpha.keyImported)
            assertEquals("alpha", alpha.host.name)
            assertEquals("alice", alpha.host.username)
            assertEquals("192.0.2.10", alpha.host.hostname)
            assertEquals(2222, alpha.host.port)
            assertEquals("", alpha.host.pinnedFingerprint)
            assertTrue(alpha.host.readScope)
            assertTrue(alpha.host.allowlistEnabled)
            assertFalse(alpha.host.fullShellScope)
            assertEquals(generated.fingerprint, alpha.key!!.fingerprint)
            assertEquals(alpha.key!!.id, alpha.host.keyId)
            assertEquals(alpha.key!!.id, vault.findSshKeyByFingerprint(generated.fingerprint)!!.id)
            assertEquals(1, vault.list().size)
            assertNotNull(vault.secretFor(alpha.key!!.id))
            assertFalse(hostsFile.readText().contains("BEGIN OPENSSH PRIVATE KEY"))
            assertFalse(hostsFile.readText().contains(generated.privateKeyPem.take(40)))

            // A second host referencing the same key links the existing vault key.
            val betaDiscovery = session.snapshot().hosts.first { it.alias == "beta" }
            val beta = session.approveHost(betaDiscovery.id)
            assertFalse(beta.keyImported)
            assertEquals(alpha.key!!.id, beta.key!!.id)
            assertEquals(1, vault.list().size)
            assertEquals(alpha.key!!.id, beta.host.keyId)

            // Approve the last host referencing that key; the key candidate is consumed.
            val gammaDiscovery = session.snapshot().hosts.first { it.alias == "gamma" }
            val gamma = session.approveHost(gammaDiscovery.id)
            assertFalse(gamma.keyImported)
            assertEquals(alpha.key!!.id, gamma.host.keyId)
            assertTrue(session.snapshot().candidates.none { it.id == alphaDiscovery.keyCandidateId })
            assertTrue(session.snapshot().hosts.none { it.alias in setOf("alpha", "beta", "gamma") })

            // Simulate app restart: new repository instances load the same persisted files.
            val reloadedHosts = HostRepository(hostsFile) { 1_900_000_000_000L }
            val reloadedVault = VaultRepository(store, vaultFile) { 1_900_000_000_000L }
            val persisted = reloadedHosts.list()
            assertEquals(3, persisted.size)
            val persistedAlpha = persisted.first { it.name == "alpha" }
            assertEquals("alice", persistedAlpha.username)
            assertEquals(alpha.key!!.id, persistedAlpha.keyId)
            assertTrue(persistedAlpha.readScope)
            assertTrue(persistedAlpha.allowlistEnabled)
            assertFalse(persistedAlpha.fullShellScope)
            assertEquals(generated.fingerprint, reloadedVault.find(persistedAlpha.keyId)!!.fingerprint)
            assertEquals(1, reloadedVault.list().size)

            // known_hosts-only host can be approved with an explicit tap even before user/key are known.
            val knownDiscovery = session.snapshot().hosts.first { it.hostname == "192.0.2.44" }
            val known = session.approveHost(knownDiscovery.id)
            assertNull(known.key)
            assertEquals("", known.host.keyId)
            assertEquals("", known.host.username)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun hostHealthPinsOnFirstTestWarnsOnChangeAndRepinsExplicitly() {
        val dir = Files.createTempDirectory("sunnyssh-host-health").toFile()
        try {
            val generated = SshKeyGenerator.generateRsa("throwaway-health", bits = 2048)
            val store = FakeSecretStore()
            val vault = VaultRepository(store, File(dir, "vault_meta.json")) { NOW }
            val hostsFile = File(dir, "hosts.json")
            val hosts = HostRepository(hostsFile) { NOW }
            val key = vault.addSshKey("health-key", generated.privateKeyPem)
            val host = hosts.upsert(
                HostConfig(
                    id = "host-health",
                    name = "gpu",
                    hostname = "192.0.2.50",
                    port = 2222,
                    username = "alice",
                    keyId = key.id,
                    pinnedFingerprint = "",
                    createdAtMillis = NOW
                )
            )
            val ssh = FakeSsh()
            val audit = AuditLog(File(dir, "audit.jsonl")) { NOW }
            var now = NOW
            val health = HostHealthService(hosts, vault, ssh, audit) { now }

            // First Test probes and asks for confirmation; nothing is pinned or connected yet.
            val first = health.beginTest(host.id)
            assertTrue(first is HostTestOutcome.NeedsPin)
            val needsPin = first as HostTestOutcome.NeedsPin
            assertEquals(FP1, needsPin.fingerprint)
            assertEquals("", hosts.findById(host.id)!!.pinnedFingerprint)
            assertTrue(ssh.execCommands.isEmpty())
            assertTrue(audit.list(20).any { it.result == "200 host_key_probed" && it.detail.contains(FP1) })

            // Explicit confirmation pins the key and runs "hostname; whoami" through the broker.
            now = NOW + 5_000
            val tested = health.confirmPinAndTest(host.id, FP1)
            assertTrue(tested is HostTestOutcome.Success)
            val success = tested as HostTestOutcome.Success
            assertTrue(success.output.contains("gpu-host"))
            assertTrue(success.output.contains("alice"))
            assertEquals(FP1, hosts.findById(host.id)!!.pinnedFingerprint)
            assertEquals(NOW + 5_000, hosts.findById(host.id)!!.lastSuccessMillis)
            assertEquals(listOf("hostname; whoami"), ssh.execCommands)
            val auditDump = audit.list(50).joinToString("\n") { it.detail + " " + it.result }
            assertTrue(auditDump.contains("host_key_pinned"))
            assertTrue(auditDump.contains("host_test_ok"))
            assertFalse(auditDump.contains("BEGIN OPENSSH PRIVATE KEY"))
            assertFalse(auditDump.contains(generated.privateKeyPem.take(40)))

            // Persisted across a simulated restart.
            val reloaded = HostRepository(hostsFile) { NOW + 10_000 }
            val persisted = reloaded.findById(host.id)!!
            assertEquals(FP1, persisted.pinnedFingerprint)
            assertEquals(NOW + 5_000, persisted.lastSuccessMillis)
            assertEquals(key.id, persisted.keyId)
            assertTrue(persisted.readScope)
            assertTrue(persisted.allowlistEnabled)
            assertFalse(persisted.fullShellScope)

            // Changed host key: loud mismatch, old pin stays, no auto-accept, no success recorded.
            ssh.presentedFingerprint = FP2
            now = NOW + 20_000
            val mismatch = health.beginTest(host.id)
            assertTrue(mismatch is HostTestOutcome.Mismatch)
            val m = mismatch as HostTestOutcome.Mismatch
            assertEquals(FP1, m.pinned)
            assertEquals(FP2, m.presented)
            assertEquals(FP1, hosts.findById(host.id)!!.pinnedFingerprint)
            assertEquals(NOW + 5_000, hosts.findById(host.id)!!.lastSuccessMillis)
            assertTrue(audit.list(50).any { it.result == "502 host_key_mismatch" && it.detail.contains(FP2) })

            // Explicit re-pin flow updates the pin only when the user confirms it.
            val repinned = health.repinAndTest(host.id, FP2)
            assertTrue(repinned is HostTestOutcome.Success)
            assertEquals(FP2, hosts.findById(host.id)!!.pinnedFingerprint)
            assertEquals(NOW + 20_000, hosts.findById(host.id)!!.lastSuccessMillis)
            assertTrue(audit.list(50).any { it.result == "200 host_key_repinned" && it.detail.contains(FP2) })

            // Unknown host still fails clearly.
            try {
                health.beginTest("missing")
                fail("missing host should fail")
            } catch (e: IllegalArgumentException) {
                assertNotNull(e.message)
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun apiHostsSeparatesDiscoveredAndApprovedWithoutSecretsAndGatesExec() {
        val (dir, generated, scan) = makeFakeSshTree()
        try {
            val store = FakeSecretStore()
            val vault = VaultRepository(store, File(dir, "vault_meta.json")) { NOW }
            val hosts = HostRepository(File(dir, "hosts.json")) { NOW }
            val connectors = ConnectorRepository(File(dir, "connectors.json")) { NOW }
            val session = DiscoverySession(vault, hosts) { NOW }
            session.replace(
                DiscoveryScanResult(candidates = scan.candidates, sources = listOf(scan.note), hosts = scan.hosts),
                scan.materials
            )
            val alphaDiscovery = session.snapshot().hosts.first { it.alias == "alpha" }
            session.approveHost(alphaDiscovery.id)
            val pending = session.snapshot().hosts
            assertTrue(pending.isNotEmpty())

            val ssh = FakeSsh()
            val gateway = GatewayService(
                settingsProvider = { com.sunnyssh.app.core.AppSettings.default() },
                vault = vault,
                hosts = hosts,
                connectors = connectors,
                sshExecutor = ssh,
                connectorExecutor = FakeHttp(),
                discoveredHostsProvider = { pending },
                auditCountProvider = { 0 },
                deviceInfo = { com.sunnyssh.app.core.DeviceInfo("Test", "16", 36, "2.0.0-test") },
                clock = { NOW }
            )

            val json = gateway.hosts()
            val root = Json.parseToJsonElement(json.toString()).jsonObject
            assertEquals(1, root["count"]!!.jsonPrimitive.content.toInt())
            val approved = root["hosts"]!!.jsonArray[0].jsonObject
            assertEquals("alpha", approved["name"]!!.jsonPrimitive.content)
            assertEquals("", approved["pinned_fingerprint"]!!.jsonPrimitive.content)
            assertFalse(approved["host_key_pinned"]!!.jsonPrimitive.content.toBoolean())
            assertEquals(generated.fingerprint, approved["key_fingerprint"]!!.jsonPrimitive.content)
            assertEquals(pending.size, root["discovered_count"]!!.jsonPrimitive.content.toInt())
            assertEquals(pending.size, root["discovered_hosts"]!!.jsonArray.size)

            // A discovered-but-not-approved host appears separately with metadata only.
            val pendingBeforeApproval = scan.hosts
            val gatewayWithPending = GatewayService(
                settingsProvider = { com.sunnyssh.app.core.AppSettings.default() },
                vault = VaultRepository(FakeSecretStore(), File(dir, "empty_vault.json")) { NOW },
                hosts = HostRepository(File(dir, "empty_hosts.json")) { NOW },
                connectors = ConnectorRepository(File(dir, "empty_connectors.json")) { NOW },
                sshExecutor = ssh,
                connectorExecutor = FakeHttp(),
                discoveredHostsProvider = { pendingBeforeApproval },
                auditCountProvider = { 0 },
                deviceInfo = { com.sunnyssh.app.core.DeviceInfo("Test", "16", 36, "2.0.0-test") },
                clock = { NOW }
            )
            val pendingJson = gatewayWithPending.hosts()
            val pendingRoot = Json.parseToJsonElement(pendingJson.toString()).jsonObject
            assertEquals(0, pendingRoot["count"]!!.jsonPrimitive.content.toInt())
            assertEquals(scan.hosts.size, pendingRoot["discovered_count"]!!.jsonPrimitive.content.toInt())
            val discoveredAlpha = pendingRoot["discovered_hosts"]!!.jsonArray
                .map { it.jsonObject }
                .first { it["alias"]!!.jsonPrimitive.content == "alpha" }
            assertEquals("192.0.2.10", discoveredAlpha["hostname"]!!.jsonPrimitive.content)
            assertEquals("alice", discoveredAlpha["username"]!!.jsonPrimitive.content)
            assertEquals("~/.ssh/id_throwaway", discoveredAlpha["identity_file"]!!.jsonPrimitive.content)
            assertEquals(generated.fingerprint, discoveredAlpha["key_fingerprint"]!!.jsonPrimitive.content)
            assertFalse(discoveredAlpha["approved"]!!.jsonPrimitive.content.toBoolean())
            assertFalse(discoveredAlpha.containsKey("private_key"))
            assertFalse(discoveredAlpha.containsKey("secret"))

            val dumps = listOf(json.toString(), pendingJson.toString())
            for (dump in dumps) {
                assertFalse(dump.contains("BEGIN OPENSSH PRIVATE KEY"))
                assertFalse(dump.contains(generated.privateKeyPem.take(40)))
                assertFalse(dump.contains("PRIVATE KEY"))
            }

            // Unpinned host cannot be executed via API; it must be confirmed/pinned via Test first.
            try {
                gateway.sshExec("alpha", "uptime")
                fail("unpinned host should be rejected")
            } catch (e: GatewayException) {
                assertEquals(409, e.status)
                assertEquals("host_key_unpinned", e.code)
                assertTrue(e.message!!.contains("Test"))
            }
            assertTrue(ssh.execCommands.isEmpty())

            // Pin it, then a changed host key maps to 502 host_key_mismatch with no auto-accept.
            val alphaHost = hosts.findByName("alpha")!!
            hosts.upsert(alphaHost.copy(pinnedFingerprint = FP1), allowIncomplete = true)
            ssh.presentedFingerprint = FP2
            try {
                gateway.sshExec("alpha", "uptime")
                fail("mismatch should be rejected")
            } catch (e: GatewayException) {
                assertEquals(502, e.status)
                assertEquals("host_key_mismatch", e.code)
                assertTrue(e.message!!.contains(FP1))
                assertTrue(e.message!!.contains(FP2))
            }
            assertEquals(FP1, hosts.findByName("alpha")!!.pinnedFingerprint)
            assertNull(hosts.findByName("alpha")!!.lastSuccessMillis)
            assertEquals(listOf("uptime"), ssh.execCommands)

            // Matching host key succeeds and updates last-success time.
            ssh.presentedFingerprint = FP1
            val outcome = gateway.sshExec("alpha", "uptime")
            assertEquals("read", outcome.mode)
            assertEquals("gpu-host\nalice\n", outcome.result.stdout)
            assertEquals(NOW, hosts.findByName("alpha")!!.lastSuccessMillis)
            assertEquals(listOf("uptime", "uptime"), ssh.execCommands)
            assertEquals(0, gateway.status(ServerInfo("100.64.0.1", 7777, true))["ok"]!!.jsonPrimitive.content.compareTo("true"))
        } finally {
            dir.deleteRecursively()
        }
    }

    companion object {
        private const val NOW = 1_800_000_000_000L
        private val FP1 = "SHA256:" + "A".repeat(43)
        private val FP2 = "SHA256:" + "B".repeat(43)
    }
}

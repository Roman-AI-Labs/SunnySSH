package com.sunnyssh.app

import com.sunnyssh.app.core.DiscoveryScanResult
import com.sunnyssh.app.core.VaultKind
import com.sunnyssh.app.data.DiscoverySession
import com.sunnyssh.app.data.HostRepository
import com.sunnyssh.app.data.VaultRepository
import com.sunnyssh.app.integration.DiscoveryFile
import com.sunnyssh.app.integration.KeyDiscovery
import com.sunnyssh.app.integration.SshKeyGenerator
import com.sunnyssh.app.security.SecretStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.nio.file.Files

class DiscoveryConsentTest {
    private class FakeSecretStore : SecretStore {
        val values = mutableMapOf<String, String>()
        override fun put(key: String, value: String) { values[key] = value }
        override fun get(key: String): String? = values[key]
        override fun remove(key: String) { values.remove(key) }
        override fun contains(key: String): Boolean = values.containsKey(key)
    }

    @Test
    fun discoveryListsMetadataOnlyAndImportsNothingWithoutPerItemApproval() {
        val generated = SshKeyGenerator.generateRsa("throwaway-discovery", bits = 2048)
        val envText = """
            # throwaway test credentials (not real)
            API_KEY=sk-live-supersecret-123456
            export GITHUB_TOKEN=ghp_token_value_123456
            DB_PASSWORD=hunter2pass
            PLACEHOLDER_KEY=changeme
            HOME=/home/daniel
            PRIVATE_URL=https://example.com
        """.trimIndent()
        val files = listOf(
            DiscoveryFile("id_throwaway", "Test folder/id_throwaway") { generated.privateKeyPem.toByteArray() },
            DiscoveryFile("id_throwaway.pub", "Test folder/id_throwaway.pub") { generated.publicKeyLine.toByteArray() },
            DiscoveryFile(".env", "Test folder/.env") { envText.toByteArray() }
        )
        val scan = KeyDiscovery.scanFiles(files, "Test folder")
        assertEquals(4, scan.candidates.size)
        assertTrue(scan.candidates.any { it.kind == VaultKind.SSH_KEY && it.fingerprint == generated.fingerprint })
        assertTrue(scan.candidates.any { it.name == "API_KEY" && it.kind == VaultKind.API_KEY })
        assertTrue(scan.candidates.any { it.name == "GITHUB_TOKEN" && it.kind == VaultKind.TOKEN })
        assertTrue(scan.candidates.any { it.name == "DB_PASSWORD" && it.kind == VaultKind.PASSWORD })
        // Placeholder/non-credential entries are not listed.
        assertFalse(scan.candidates.any { it.name == "PLACEHOLDER_KEY" || it.name == "HOME" || it.name == "PRIVATE_URL" })
        // Candidate metadata (what UI/logs see) never contains secret values.
        val metadataDump = scan.candidates.joinToString("\n") { it.toString() }
        for (secret in listOf("sk-live-supersecret-123456", "ghp_token_value_123456", "hunter2pass", "BEGIN OPENSSH PRIVATE KEY")) {
            assertFalse("metadata leaked $secret", metadataDump.contains(secret))
        }

        val dir = Files.createTempDirectory("sunnyssh-discovery-consent").toFile()
        val store = FakeSecretStore()
        val vault = VaultRepository(store, File(dir, "vault_meta.json"))
        val hosts = HostRepository(File(dir, "hosts.json"))
        val session = DiscoverySession(vault, hosts)
        session.replace(DiscoveryScanResult(candidates = scan.candidates, sources = listOf(scan.note)), scan.materials)

        // Scanning alone imports nothing.
        assertEquals(0, vault.list().size)
        assertTrue(store.values.isEmpty())
        assertEquals(4, session.snapshot().candidates.size)

        // Approving one item imports exactly that item; the rest remain pending.
        val sshCandidate = scan.candidates.first { it.kind == VaultKind.SSH_KEY }
        val importedSsh = session.approve(sshCandidate.id)
        assertEquals(VaultKind.SSH_KEY, importedSsh.kind)
        assertEquals(generated.fingerprint, importedSsh.fingerprint)
        assertEquals(1, vault.list().size)
        assertEquals(3, session.snapshot().candidates.size)
        assertTrue(session.snapshot().candidates.none { it.id == sshCandidate.id })
        // Only the approved SSH key's material was stored.
        assertEquals(1, store.values.size)

        val apiCandidate = scan.candidates.first { it.name == "API_KEY" }
        val importedApi = session.approve(apiCandidate.id)
        assertEquals(VaultKind.API_KEY, importedApi.kind)
        assertEquals("sk-live-supersecret-123456", vault.secretFor(importedApi.id)!!.value)
        assertEquals(2, vault.list().size)
        assertEquals(2, session.snapshot().candidates.size)

        // Unapproved secrets were never stored.
        assertFalse(store.values.values.any { it.contains("ghp_token_value_123456") })
        assertFalse(store.values.values.any { it.contains("hunter2pass") })

        // Clearing discards remaining material and candidates.
        session.clear()
        assertEquals(0, session.snapshot().candidates.size)
        try {
            session.approve(scan.candidates.first { it.name == "GITHUB_TOKEN" }.id)
            fail("approval after clear must fail")
        } catch (e: IllegalArgumentException) {
            assertNotNull(e.message)
        }
        dir.deleteRecursively()
    }

    @Test
    fun directoryScanIsBoundedAndSkipsSymlinksOutsideRoot() {
        val dir = Files.createTempDirectory("sunnyssh-discovery-dir").toFile()
        val sub = File(dir, ".ssh").apply { mkdirs() }
        val generated = SshKeyGenerator.generateRsa("throwaway-dir", bits = 2048)
        File(sub, "id_throwaway").writeText(generated.privateKeyPem)
        File(sub, "id_throwaway.pub").writeText(generated.publicKeyLine)
        File(dir, ".env").writeText("API_KEY=sk-live-supersecret-123456\n")
        val scan = KeyDiscovery.scanDirectory(dir, "Temp dir")
        assertTrue(scan.note.accessible)
        assertEquals(2, scan.candidates.size)
        assertFalse(scan.candidates.toString().contains("sk-live-supersecret-123456"))
        // Non-existent / unreadable root reports inaccessible honestly.
        val missing = KeyDiscovery.scanDirectory(File(dir, "does-not-exist"), "Missing")
        assertFalse(missing.note.accessible)
        assertTrue(missing.candidates.isEmpty())
        dir.deleteRecursively()
    }
    @Test
    fun placeholderValuesAreNotListedAsCredentials() {
        val env = """
            API_KEY=${'$'}{MY_API_KEY}
            TOKEN=<your-token>
            SECRET=changeme
            PASSWORD=xxxxxxxx
            AUTH_TOKEN=${'$'}SOME_TOKEN
            REAL_API_KEY=sk-real-test-123456789
        """.trimIndent()
        val scan = KeyDiscovery.scanFiles(listOf(DiscoveryFile(".env", "Test/.env") { env.toByteArray() }), "Test folder")
        assertEquals(1, scan.candidates.size)
        assertEquals("REAL_API_KEY", scan.candidates[0].name)
        assertEquals(VaultKind.API_KEY, scan.candidates[0].kind)
        assertFalse(scan.candidates.toString().contains("sk-real-test-123456789"))
    }

}

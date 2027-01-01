package com.sunnyssh.app

import com.sunnyssh.app.core.VaultKind
import com.sunnyssh.app.data.VaultRepository
import com.sunnyssh.app.security.AesGcmBox
import com.sunnyssh.app.security.BackupCrypto
import com.sunnyssh.app.security.BackupException
import com.sunnyssh.app.security.SecretStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.nio.file.Files
import javax.crypto.KeyGenerator

class VaultCryptoTest {
    private class FakeSecretStore : SecretStore {
        val values = mutableMapOf<String, String>()
        override fun put(key: String, value: String) { values[key] = value }
        override fun get(key: String): String? = values[key]
        override fun remove(key: String) { values.remove(key) }
        override fun contains(key: String): Boolean = values.containsKey(key)
    }

    @Test
    fun aesGcmBoxRoundTripAndTamperDetection() {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val aad = "vault_item_test".toByteArray()
        val plaintext = "super secret api key value".toByteArray()
        val encrypted = AesGcmBox.encrypt(key, aad, plaintext)
        assertFalse(encrypted.contains("super secret"))
        assertTrue(String(AesGcmBox.decrypt(key, aad, encrypted)!!).contains("super secret"))
        // Wrong AAD (moving ciphertext between vault fields) must fail.
        assertNull(AesGcmBox.decrypt(key, "vault_item_other".toByteArray(), encrypted))
        // Tampered ciphertext must fail authentication.
        val parts = encrypted.split(":")
        val tampered = parts[0] + ":" + parts[1] + ":" + parts[2].dropLast(2) + "AA"
        assertNull(AesGcmBox.decrypt(key, aad, tampered))
    }

    @Test
    fun backupCryptoRoundTripAndWrongPassphrase() {
        val payload = """{"items":[{"secret":"sk-very-secret-123"}]}"""
        val envelope = BackupCrypto.encrypt(payload, "correct horse battery staple")
        assertTrue(envelope.contains("sunnyssh-backup-v1"))
        assertFalse(envelope.contains("sk-very-secret-123"))
        assertEquals(payload, BackupCrypto.decrypt(envelope, "correct horse battery staple"))
        try {
            BackupCrypto.decrypt(envelope, "wrong passphrase")
            fail("wrong passphrase must fail")
        } catch (e: BackupException) {
            assertTrue(e.message!!.contains("Incorrect passphrase"))
        }
        try {
            BackupCrypto.encrypt(payload, "short")
            fail("short passphrase must fail")
        } catch (e: BackupException) {
            assertTrue(e.message!!.contains("at least 8"))
        }
    }

    @Test
    fun vaultEncryptsSecretsStoresMetadataOnlyAndBackupRestoresWithPassphrase() {
        val dir = Files.createTempDirectory("sunnyssh-vault-test").toFile()
        val store = FakeSecretStore()
        val meta = File(dir, "vault_meta.json")
        val vault = VaultRepository(store, meta) { 1_800_000_000_000L }

        val api = vault.addApiCredential("GitHub token", VaultKind.TOKEN, "ghp_super_secret_value_123456")
        assertEquals(VaultKind.TOKEN, api.kind)
        assertTrue(api.fingerprint.startsWith("sha256:"))
        assertEquals(16, api.fingerprint.removePrefix("sha256:").length)
        assertFalse(meta.readText().contains("ghp_super_secret_value_123456"))
        assertEquals("ghp_super_secret_value_123456", vault.secretFor(api.id)!!.value)
        assertTrue(store.contains("vault_item_${api.id}"))

        // Generate a throwaway RSA keypair for tests only (never a user key).
        val (keyItem, publicKey) = vault.generateSshKey("throwaway-key", bits = 2048)
        assertEquals(VaultKind.SSH_KEY, keyItem.kind)
        assertTrue(keyItem.fingerprint.startsWith("SHA256:"))
        assertTrue(publicKey.startsWith("ssh-rsa "))
        assertNotNull(keyItem.publicKey)
        val privateKey = vault.secretFor(keyItem.id)!!.value
        assertTrue(privateKey.contains("BEGIN OPENSSH PRIVATE KEY"))
        assertFalse(meta.readText().contains("BEGIN OPENSSH PRIVATE KEY"))
        assertFalse(meta.readText().contains("ghp_super_secret_value_123456"))

        // Encrypted backup never contains plaintext secrets.
        val envelope = vault.exportBackup("backup-passphrase-123")
        assertFalse(envelope.contains("ghp_super_secret_value_123456"))
        assertFalse(envelope.contains("BEGIN OPENSSH PRIVATE KEY"))
        assertFalse(envelope.contains("throwaway-key"))

        // Restore into a fresh vault with a fresh secret store.
        val dir2 = Files.createTempDirectory("sunnyssh-vault-restore").toFile()
        val store2 = FakeSecretStore()
        val vault2 = VaultRepository(store2, File(dir2, "vault_meta.json"))
        val count = vault2.importBackup(envelope, "backup-passphrase-123")
        assertEquals(2, count)
        assertEquals(2, vault2.list().size)
        assertEquals("ghp_super_secret_value_123456", vault2.secretFor(api.id)!!.value)
        assertEquals(privateKey, vault2.secretFor(keyItem.id)!!.value)

        // Wrong passphrase leaves vault2 untouched.
        val vault3 = VaultRepository(FakeSecretStore(), File(dir2, "other_meta.json"))
        try {
            vault3.importBackup(envelope, "wrong-passphrase")
            fail("expected wrong passphrase failure")
        } catch (_: BackupException) {
        }
        assertEquals(0, vault3.list().size)

        // Deleting removes both metadata and encrypted material.
        assertTrue(vault2.delete(api.id))
        assertNull(vault2.secretFor(api.id))
        assertFalse(store2.contains("vault_item_${api.id}"))
        dir.deleteRecursively()
        dir2.deleteRecursively()
    }

    @Test
    fun vaultRejectsDuplicateNamesAndInvalidKeys() {
        val dir = Files.createTempDirectory("sunnyssh-vault-test2").toFile()
        val vault = VaultRepository(FakeSecretStore(), File(dir, "meta.json"))
        vault.addApiCredential("name", VaultKind.API_KEY, "value-123456")
        try {
            vault.addApiCredential("NAME", VaultKind.API_KEY, "other-123456")
            fail("duplicate names must be rejected")
        } catch (e: Exception) {
            assertTrue(e.message!!.contains("already exists"))
        }
        try {
            vault.addSshKey("bad-key", "not a private key")
            fail("invalid SSH key must be rejected")
        } catch (e: Exception) {
            assertTrue(e.message!!.contains("SSH") || e.message!!.contains("key"))
        }
        dir.deleteRecursively()
    }
}

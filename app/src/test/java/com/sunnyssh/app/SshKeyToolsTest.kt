package com.sunnyssh.app

import com.jcraft.jsch.JSch
import com.jcraft.jsch.KeyPair
import com.sunnyssh.app.integration.SshKeyException
import com.sunnyssh.app.integration.SshKeyGenerator
import com.sunnyssh.app.integration.SshKeyInspector
import com.sunnyssh.app.integration.SshPublicKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SshKeyToolsTest {
    @Test
    fun generatesUsableOpenSshKeypairWithConsistentFingerprint() {
        val generated = SshKeyGenerator.generateRsa("sunnyssh-test", bits = 2048)
        assertTrue(generated.privateKeyPem.startsWith("-----BEGIN OPENSSH PRIVATE KEY-----"))
        assertTrue(generated.publicKeyLine.startsWith("ssh-rsa "))
        assertTrue(generated.fingerprint.startsWith("SHA256:"))
        assertEquals(43, generated.fingerprint.removePrefix("SHA256:").length)

        val parsedPub = SshPublicKey.parse(generated.publicKeyLine)
        assertNotNull(parsedPub)
        assertEquals("ssh-rsa", parsedPub!!.keyType)
        assertEquals(generated.fingerprint, parsedPub.fingerprint)

        val inspected = SshKeyInspector.inspectPrivateKey(generated.privateKeyPem, passphrase = null, requireUsable = true)
        assertTrue(inspected.usable)
        assertFalse(inspected.encrypted)
        assertEquals(generated.fingerprint, inspected.fingerprint)
        assertEquals("ssh-rsa", inspected.keyType)
        assertTrue(inspected.publicKey!!.startsWith("ssh-rsa "))

        // Metadata-only discovery inspection also works without requireUsable.
        val meta = SshKeyInspector.inspectPrivateKey(generated.privateKeyPem, passphrase = null, requireUsable = false)
        assertEquals(generated.fingerprint, meta.fingerprint)
    }

    @Test
    fun rejectsInvalidPrivateKeysAndBadPublicKeys() {
        try {
            SshKeyInspector.inspectPrivateKey("hello world", null, requireUsable = true)
            fail("expected invalid key error")
        } catch (e: SshKeyException) {
            assertTrue(e.message!!.contains("Not an SSH/PEM private key"))
        }
        try {
            SshKeyInspector.inspectPrivateKey("-----BEGIN PRIVATE KEY-----\nAAAA\n-----END PRIVATE KEY-----", null, requireUsable = true)
            fail("expected invalid key error")
        } catch (e: SshKeyException) {
            assertNotNull(e.message)
        }
        assertNotNull(SshKeyInspector.inspectPrivateKey("-----BEGIN PRIVATE KEY-----\nAAAA\n-----END PRIVATE KEY-----", null, requireUsable = false))
        assertEquals(null, SshPublicKey.parse("not a key"))
        assertEquals(null, SshPublicKey.parse("ssh-rsa !!!notbase64!!!"))
        assertEquals(null, SshPublicKey.parse("ssh-ed25519 AAAA"))
    }
    @Test
    fun ed25519KeysAreSupportedWithBundledCrypto() {
        val jsch = JSch()
        val kp = KeyPair.genKeyPair(jsch, KeyPair.ED25519)
        kp.setPublicKeyComment("ed-test")
        val out = java.io.ByteArrayOutputStream()
        kp.writeOpenSSHv1PrivateKey(out, null, "ed-test")
        val pem = out.toString("UTF-8")
        val inspected = SshKeyInspector.inspectPrivateKey(pem, passphrase = null, requireUsable = true)
        assertTrue(inspected.usable)
        assertFalse(inspected.encrypted)
        assertEquals("ssh-ed25519", inspected.keyType)
        assertTrue(inspected.fingerprint.startsWith("SHA256:"))
        assertTrue(inspected.publicKey!!.startsWith("ssh-ed25519 "))
    }

}

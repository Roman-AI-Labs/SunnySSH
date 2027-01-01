package com.sunnyssh.app.integration

import com.jcraft.jsch.JSch
import com.jcraft.jsch.KeyPair
import com.sunnyssh.app.core.hostKeyFingerprintSha256
import java.io.ByteArrayOutputStream
import java.util.Base64

class SshKeyException(message: String) : Exception(message)

data class SshKeyInspection(
    val keyType: String,
    val typeLabel: String,
    val fingerprint: String,
    val encrypted: Boolean,
    val publicKey: String?,
    /** True when JSch successfully loaded/decrypted the private key. */
    val usable: Boolean
)

data class GeneratedSshKey(
    val privateKeyPem: String,
    val publicKeyLine: String,
    val fingerprint: String,
    val keyType: String
)

/** Parses SSH public key lines and computes OpenSSH SHA256 fingerprints. */
object SshPublicKey {
    data class Parsed(val keyType: String, val blob: ByteArray, val fingerprint: String, val line: String)

    fun parse(line: String): Parsed? {
        val parts = line.trim().split(Regex("\\s+"))
        if (parts.size < 2) return null
        val type = parts[0]
        if (!type.startsWith("ssh-") && !type.startsWith("ecdsa-") && !type.startsWith("sk-")) return null
        val blob = try {
            Base64.getDecoder().decode(parts[1])
        } catch (_: Exception) {
            return null
        }
        if (blob.size < 8) return null
        val declaredType = readSshUtf8String(blob, 0)?.first ?: return null
        if (declaredType != type) return null
        return Parsed(
            keyType = type,
            blob = blob,
            fingerprint = hostKeyFingerprintSha256(blob),
            line = "$type ${Base64.getEncoder().encodeToString(blob)}"
        )
    }
}

/**
 * SSH key inspection and generation. Private key material is only used to
 * compute metadata (type, public key, fingerprint) and is never logged.
 */
object SshKeyInspector {
    private const val OPENSSH_MAGIC = "openssh-key-v1\u0000"

    /**
     * @param requireUsable when true, the private key must be loadable by JSch
     * (and decryptable with [passphrase] if encrypted). When false, metadata
     * from an encrypted key's public section is enough.
     */
    fun inspectPrivateKey(
        privateKeyText: String,
        passphrase: String? = null,
        requireUsable: Boolean = false,
        siblingPublicKey: String? = null
    ): SshKeyInspection {
        val text = privateKeyText.trim()
        if (text.isEmpty()) throw SshKeyException("Private key is empty.")
        if (!text.contains("PRIVATE KEY")) throw SshKeyException("Not an SSH/PEM private key.")
        val bytes = (text + "\n").toByteArray(Charsets.UTF_8)
        val pass = passphrase?.takeIf { it.isNotEmpty() }
        val openSsh = parseOpenSshPublicInfo(bytes)
        val encryptedHeader = text.contains("ENCRYPTED PRIVATE KEY") || openSsh?.encrypted == true

        val jsch = JSch()
        val keyPair = try {
            KeyPair.load(jsch, bytes, pass?.toByteArray(Charsets.UTF_8))
        } catch (_: Exception) {
            null
        }
        var decryptOk = keyPair != null
        if (keyPair != null && encryptedHeader) {
            decryptOk = if (pass == null) {
                false
            } else {
                try {
                    keyPair.decrypt(pass)
                } catch (_: Exception) {
                    false
                }
            }
        }
        if (keyPair != null && decryptOk) {
            val blob = keyPair.publicKeyBlob
            val type = keyPair.keyTypeString ?: openSsh?.keyType ?: "ssh-key"
            return SshKeyInspection(
                keyType = type,
                typeLabel = "SSH key · $type",
                fingerprint = hostKeyFingerprintSha256(blob),
                encrypted = encryptedHeader || keyPair.isEncrypted,
                publicKey = "$type ${Base64.getEncoder().encodeToString(blob)}",
                usable = true
            )
        }
        if (requireUsable) {
            throw SshKeyException(
                when {
                    encryptedHeader && pass == null -> "This SSH key is passphrase-protected. Enter its passphrase."
                    encryptedHeader && keyPair != null -> "Could not decrypt SSH key with that passphrase."
                    else -> "Could not parse SSH private key. Supported formats: OpenSSH, PKCS#8, PEM RSA/EC."
                }
            )
        }
        // Metadata-only fallback for encrypted/unsupported PEM keys.
        val fromSibling = siblingPublicKey?.let { SshPublicKey.parse(it) }
        if (openSsh != null) {
            return SshKeyInspection(
                keyType = openSsh.keyType,
                typeLabel = "SSH key · ${openSsh.keyType} (encrypted)",
                fingerprint = hostKeyFingerprintSha256(openSsh.publicBlob),
                encrypted = true,
                publicKey = "${openSsh.keyType} ${Base64.getEncoder().encodeToString(openSsh.publicBlob)}",
                usable = false
            )
        }
        if (fromSibling != null) {
            val label = if (encryptedHeader) "SSH key · ${fromSibling.keyType} (encrypted)" else "SSH key · ${fromSibling.keyType}"
            return SshKeyInspection(
                keyType = fromSibling.keyType,
                typeLabel = label,
                fingerprint = fromSibling.fingerprint,
                encrypted = encryptedHeader,
                publicKey = fromSibling.line,
                usable = false
            )
        }
        val guessedType = when {
            text.contains("RSA PRIVATE KEY") -> "RSA"
            text.contains("EC PRIVATE KEY") -> "EC"
            text.contains("OPENSSH PRIVATE KEY") -> "OpenSSH"
            else -> "PEM"
        }
        return SshKeyInspection(
            keyType = guessedType.lowercase(),
            typeLabel = "SSH private key · $guessedType" + if (encryptedHeader) " (encrypted)" else "",
            fingerprint = "unavailable" + if (encryptedHeader) " (passphrase-protected)" else "",
            encrypted = encryptedHeader,
            publicKey = null,
            usable = false
        )
    }

    private data class OpenSshPublicInfo(val keyType: String, val publicBlob: ByteArray, val encrypted: Boolean)

    /** OpenSSH private keys carry the public key blob in cleartext even when the private section is encrypted. */
    private fun parseOpenSshPublicInfo(pemBytes: ByteArray): OpenSshPublicInfo? {
        return try {
            val text = String(pemBytes, Charsets.UTF_8)
            val begin = text.indexOf("-----BEGIN OPENSSH PRIVATE KEY-----")
            if (begin < 0) return null
            val end = text.indexOf("-----END OPENSSH PRIVATE KEY-----", begin)
            if (end < 0) return null
            val body = text.substring(begin + "-----BEGIN OPENSSH PRIVATE KEY-----".length, end)
                .replace(Regex("\\s+"), "")
            val der = Base64.getDecoder().decode(body)
            val magic = OPENSSH_MAGIC.toByteArray(Charsets.UTF_8)
            if (der.size < magic.size) return null
            for (i in magic.indices) if (der[i] != magic[i]) return null
            var offset = magic.size
            val cipher = readSshUtf8String(der, offset) ?: return null
            offset = cipher.second
            val kdf = readSshUtf8String(der, offset) ?: return null
            offset = kdf.second
            val kdfOptions = readSshUtf8String(der, offset) ?: return null
            offset = kdfOptions.second
            if (offset + 4 > der.size) return null
            val nkeys = readUInt32(der, offset) ?: return null
            offset += 4
            if (nkeys < 1) return null
            val pub = readSshString(der, offset) ?: return null
            val type = readSshUtf8String(pub.first, 0)?.first ?: return null
            return OpenSshPublicInfo(type, pub.first, cipher.first != "none" || kdf.first != "none")
        } catch (_: Exception) {
            null
        }
    }

    private fun readUInt32(data: ByteArray, offset: Int): Int? {
        if (offset + 4 > data.size) return null
        return ((data[offset].toInt() and 0xff) shl 24) or
            ((data[offset + 1].toInt() and 0xff) shl 16) or
            ((data[offset + 2].toInt() and 0xff) shl 8) or
            (data[offset + 3].toInt() and 0xff)
    }

    private fun readSshString(data: ByteArray, offset: Int): Pair<ByteArray, Int>? {
        val len = readUInt32(data, offset) ?: return null
        if (len < 0 || len > data.size - offset - 4) return null
        val start = offset + 4
        return data.copyOfRange(start, start + len) to (start + len)
    }
}

private fun readSshUtf8String(data: ByteArray, offset: Int): Pair<String, Int>? {
    if (offset + 4 > data.size) return null
    val len = ((data[offset].toInt() and 0xff) shl 24) or
        ((data[offset + 1].toInt() and 0xff) shl 16) or
        ((data[offset + 2].toInt() and 0xff) shl 8) or
        (data[offset + 3].toInt() and 0xff)
    if (len < 0 || len > 4096 || len > data.size - offset - 4) return null
    val start = offset + 4
    return String(data, start, len, Charsets.UTF_8) to (start + len)
}

object SshKeyGenerator {
    /** Generates a new RSA keypair (OpenSSH private key + OpenSSH public key line). */
    fun generateRsa(comment: String = "sunnyssh", bits: Int = 3072): GeneratedSshKey {
        val jsch = JSch()
        val keyPair = KeyPair.genKeyPair(jsch, KeyPair.RSA, bits)
        keyPair.setPublicKeyComment(comment)
        val privateOut = ByteArrayOutputStream()
        try {
            keyPair.writeOpenSSHv1PrivateKey(privateOut, null, comment)
        } catch (e: Exception) {
            throw SshKeyException("Could not generate SSH key: ${e.message ?: "key generation error"}")
        }
        val publicOut = ByteArrayOutputStream()
        keyPair.writePublicKey(publicOut, comment)
        val blob = keyPair.publicKeyBlob
        val type = keyPair.keyTypeString ?: "ssh-rsa"
        return GeneratedSshKey(
            privateKeyPem = privateOut.toString(Charsets.UTF_8.name()).trim() + "\n",
            publicKeyLine = publicOut.toString(Charsets.UTF_8.name()).trim(),
            fingerprint = hostKeyFingerprintSha256(blob),
            keyType = type
        )
    }
}

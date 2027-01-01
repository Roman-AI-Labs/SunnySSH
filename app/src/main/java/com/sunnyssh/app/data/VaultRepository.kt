package com.sunnyssh.app.data

import com.sunnyssh.app.core.VaultItem
import com.sunnyssh.app.core.VaultKind
import com.sunnyssh.app.core.VaultSecret
import com.sunnyssh.app.core.VaultSummary
import com.sunnyssh.app.core.secretFingerprint
import com.sunnyssh.app.integration.SshKeyException
import com.sunnyssh.app.integration.SshKeyGenerator
import com.sunnyssh.app.integration.SshKeyInspector
import com.sunnyssh.app.security.BackupCrypto
import com.sunnyssh.app.security.BackupException
import com.sunnyssh.app.security.SecretStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.util.UUID

class VaultException(message: String) : Exception(message)

/**
 * Encrypted credential vault. Metadata (names, types, fingerprints, public keys)
 * is stored in app-private JSON; secret material is encrypted with Android
 * Keystore via [SecretStore]. No method here returns secret material except
 * [secretFor], which the gateway uses internally and never serializes.
 */
class VaultRepository(
    private val secretStore: SecretStore,
    private val metaFile: File,
    private val clock: () -> Long = System::currentTimeMillis
) {
    private val lock = Any()
    private val items = mutableListOf<VaultItem>()
    private val _items = MutableStateFlow<List<VaultItem>>(emptyList())
    val itemsFlow: StateFlow<List<VaultItem>> = _items.asStateFlow()

    init {
        load()
    }

    fun list(): List<VaultItem> = synchronized(lock) { items.sortedBy { it.name.lowercase() } }

    fun find(id: String): VaultItem? = synchronized(lock) { items.firstOrNull { it.id == id } }

    fun findSshKeyByFingerprint(fingerprint: String): VaultItem? = synchronized(lock) {
        if (fingerprint.isBlank()) null else items.firstOrNull { it.kind == VaultKind.SSH_KEY && it.fingerprint == fingerprint }
    }

    fun summary(): VaultSummary = synchronized(lock) {
        VaultSummary(
            sshKeys = items.count { it.kind == VaultKind.SSH_KEY },
            apiKeys = items.count { it.kind == VaultKind.API_KEY },
            tokens = items.count { it.kind == VaultKind.TOKEN },
            passwords = items.count { it.kind == VaultKind.PASSWORD }
        )
    }

    fun addApiCredential(name: String, kind: VaultKind, value: String, source: String = "manual"): VaultItem {
        if (kind == VaultKind.SSH_KEY) throw VaultException("Use addSshKey for SSH keys.")
        val cleanName = validateName(name)
        val cleanValue = value.trim()
        if (cleanValue.isEmpty()) throw VaultException("Secret value is required.")
        if (cleanValue.length > 16_384) throw VaultException("Secret value is too long.")
        synchronized(lock) {
            ensureUniqueName(cleanName, exceptId = null)
            val id = UUID.randomUUID().toString()
            val item = VaultItem(
                id = id,
                name = cleanName,
                kind = kind,
                fingerprint = secretFingerprint(cleanValue),
                publicKey = null,
                createdAtMillis = clock(),
                source = source.take(80),
                hasPassphrase = false
            )
            secretStore.put(secretKey(id), encodeSecret(VaultSecret(cleanValue, null)))
            items.add(item)
            saveLocked()
            publishLocked()
            return item
        }
    }

    /** Validates and imports an SSH private key. Passphrase-protected keys require their passphrase. */
    fun addSshKey(name: String, privateKey: String, passphrase: String? = null, source: String = "manual"): VaultItem {
        val cleanName = validateName(name)
        val cleanKey = privateKey.trim()
        if (cleanKey.isEmpty()) throw VaultException("Private key is required.")
        if (cleanKey.length > 64_000) throw VaultException("Private key is too long.")
        val cleanPass = passphrase?.takeIf { it.isNotEmpty() }
        val inspection = try {
            SshKeyInspector.inspectPrivateKey(cleanKey, cleanPass, requireUsable = true)
        } catch (e: SshKeyException) {
            throw VaultException(e.message ?: "Invalid SSH private key.")
        }
        synchronized(lock) {
            ensureUniqueName(cleanName, exceptId = null)
            val id = UUID.randomUUID().toString()
            val item = VaultItem(
                id = id,
                name = cleanName,
                kind = VaultKind.SSH_KEY,
                fingerprint = inspection.fingerprint,
                publicKey = inspection.publicKey,
                createdAtMillis = clock(),
                source = source.take(80),
                hasPassphrase = cleanPass != null
            )
            secretStore.put(secretKey(id), encodeSecret(VaultSecret(cleanKey + "\n", cleanPass)))
            items.add(item)
            saveLocked()
            publishLocked()
            return item
        }
    }

    /** Generates a fresh RSA keypair and stores the private key encrypted; returns public key for installation. */
    fun generateSshKey(name: String, bits: Int = 3072): Pair<VaultItem, String> {
        val cleanName = validateName(name)
        val generated = try {
            SshKeyGenerator.generateRsa(comment = "sunnyssh-$cleanName", bits = bits)
        } catch (e: SshKeyException) {
            throw VaultException(e.message ?: "Could not generate SSH key.")
        }
        val item = addSshKey(cleanName, generated.privateKeyPem, null, source = "generated")
        return item to generated.publicKeyLine
    }

    fun delete(id: String): Boolean {
        synchronized(lock) {
            val removed = items.firstOrNull { it.id == id } ?: return false
            items.remove(removed)
            secretStore.remove(secretKey(id))
            saveLocked()
            publishLocked()
            return true
        }
    }

    /** Internal gateway accessor. Secret values must never be logged, serialized or returned by an API. */
    fun secretFor(id: String): VaultSecret? {
        val raw = secretStore.get(secretKey(id)) ?: return null
        return try {
            val obj = Json.parseToJsonElement(raw) as? JsonObject ?: return null
            val value = (obj["value"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
            val passphrase = (obj["passphrase"] as? JsonPrimitive)?.takeIf { it.isString }?.content
            VaultSecret(value, passphrase)
        } catch (_: Exception) {
            null
        }
    }

    /** Exports an encrypted backup envelope. Returns ciphertext only; requires the user's passphrase. */
    fun exportBackup(passphrase: String): String {
        val snapshot = list()
        val payload = buildJsonObject {
            put("format", PAYLOAD_FORMAT)
            put("exported_at", clock())
            put("items", buildJsonArray {
                for (item in snapshot) {
                    val secret = secretFor(item.id) ?: continue
                    add(buildJsonObject {
                        put("id", item.id)
                        put("name", item.name)
                        put("kind", item.kind.wire)
                        put("fingerprint", item.fingerprint)
                        if (item.publicKey != null) put("public_key", item.publicKey) else put("public_key", kotlinx.serialization.json.JsonNull)
                        put("created_at", item.createdAtMillis)
                        put("source", item.source)
                        put("has_passphrase", item.hasPassphrase)
                        put("secret", buildJsonObject {
                            put("value", secret.value)
                            if (secret.passphrase != null) put("passphrase", secret.passphrase) else put("passphrase", kotlinx.serialization.json.JsonNull)
                        })
                    })
                }
            })
        }.toString()
        return BackupCrypto.encrypt(payload, passphrase)
    }

    /** Decrypts and imports a backup envelope. Returns the number of items imported. */
    fun importBackup(envelopeJson: String, passphrase: String): Int {
        val payload = BackupCrypto.decrypt(envelopeJson, passphrase)
        val root = try {
            Json.parseToJsonElement(payload) as? JsonObject
        } catch (_: Exception) {
            null
        } ?: throw BackupException("Backup payload is invalid.")
        if ((root["format"] as? JsonPrimitive)?.content != PAYLOAD_FORMAT) {
            throw BackupException("Backup payload format is not supported.")
        }
        val arr = root["items"] as? JsonArray ?: throw BackupException("Backup contains no items array.")
        data class Imported(val item: VaultItem, val secret: VaultSecret)

        val parsed = mutableListOf<Imported>()
        for (el in arr) {
            val obj = el as? JsonObject ?: throw BackupException("Backup contains an invalid item.")
            val id = obj.str("id")?.takeIf { it.matches(Regex("^[A-Za-z0-9_-]{8,64}$")) }
                ?: throw BackupException("Backup item has an invalid id.")
            val name = validateName(obj.str("name") ?: throw BackupException("Backup item is missing a name."))
            val kind = VaultKind.fromWire(obj.str("kind")) ?: throw BackupException("Backup item has an unknown kind.")
            val fingerprint = obj.str("fingerprint") ?: ""
            val publicKey = obj.str("public_key")
            val createdAt = (obj["created_at"] as? JsonPrimitive)?.content?.toLongOrNull() ?: clock()
            val source = obj.str("source") ?: "backup"
            val secretObj = obj["secret"] as? JsonObject ?: throw BackupException("Backup item is missing its secret.")
            val value = secretObj.str("value") ?: throw BackupException("Backup item secret is invalid.")
            val passphraseValue = secretObj.str("passphrase")
            if (value.isEmpty()) throw BackupException("Backup item secret is empty.")
            if (kind == VaultKind.SSH_KEY) {
                // Re-validate the key material on import; never trust backup metadata blindly.
                try {
                    SshKeyInspector.inspectPrivateKey(value, passphraseValue, requireUsable = true)
                } catch (_: Exception) {
                    throw BackupException("Backup contains an SSH key that could not be loaded.")
                }
            }
            parsed.add(
                Imported(
                    VaultItem(
                        id = id,
                        name = name,
                        kind = kind,
                        fingerprint = fingerprint,
                        publicKey = publicKey,
                        createdAtMillis = createdAt,
                        source = source,
                        hasPassphrase = !passphraseValue.isNullOrEmpty()
                    ),
                    VaultSecret(value, passphraseValue)
                )
            )
        }
        synchronized(lock) {
            // Validate all name conflicts before mutating anything (no partial imports).
            val incomingNames = mutableSetOf<String>()
            for (p in parsed) {
                val lower = p.item.name.lowercase()
                if (!incomingNames.add(lower)) {
                    throw BackupException("Backup contains duplicate item name '${p.item.name}'.")
                }
                val nameConflict = items.firstOrNull { it.id != p.item.id && it.name.equals(p.item.name, ignoreCase = true) }
                if (nameConflict != null) {
                    throw BackupException("Backup item '${p.item.name}' conflicts with an existing vault item name.")
                }
            }
            for (p in parsed) {
                val existingIndex = items.indexOfFirst { it.id == p.item.id }
                if (existingIndex >= 0) items[existingIndex] = p.item else items.add(p.item)
                secretStore.put(secretKey(p.item.id), encodeSecret(p.secret))
            }
            saveLocked()
            publishLocked()
        }
        return parsed.size
    }

    private fun validateName(name: String): String {
        val clean = name.trim()
        if (clean.isEmpty()) throw VaultException("Name is required.")
        if (clean.length > 80) throw VaultException("Name is too long (max 80 characters).")
        if (clean.any { it.isISOControl() }) throw VaultException("Name contains invalid characters.")
        return clean
    }

    private fun ensureUniqueName(name: String, exceptId: String?) {
        if (items.any { it.id != exceptId && it.name.equals(name, ignoreCase = true) }) {
            throw VaultException("A vault item named '$name' already exists.")
        }
    }

    private fun secretKey(id: String): String = "vault_item_$id"

    private fun encodeSecret(secret: VaultSecret): String = buildJsonObject {
        put("value", secret.value)
        if (secret.passphrase != null) put("passphrase", secret.passphrase) else put("passphrase", kotlinx.serialization.json.JsonNull)
    }.toString()

    private fun publishLocked() {
        _items.value = items.sortedBy { it.name.lowercase() }
    }

    private fun saveLocked() {
        try {
            metaFile.parentFile?.mkdirs()
            val arr = buildJsonArray {
                for (item in items) add(itemToJson(item))
            }
            val tmp = File(metaFile.parentFile, metaFile.name + ".tmp")
            tmp.writeText(arr.toString(), Charsets.UTF_8)
            if (!tmp.renameTo(metaFile)) {
                metaFile.writeText(arr.toString(), Charsets.UTF_8)
                tmp.delete()
            }
        } catch (_: Exception) {
        }
    }

    private fun load() {
        synchronized(lock) {
            try {
                if (!metaFile.exists()) return
                val arr = Json.parseToJsonElement(metaFile.readText(Charsets.UTF_8)) as? JsonArray ?: return
                for (el in arr) {
                    val obj = el as? JsonObject ?: continue
                    val id = obj.str("id") ?: continue
                    val name = obj.str("name") ?: continue
                    val kind = VaultKind.fromWire(obj.str("kind")) ?: continue
                    val fingerprint = obj.str("fingerprint") ?: ""
                    val publicKey = obj.str("public_key")
                    val createdAt = (obj["created_at"] as? JsonPrimitive)?.content?.toLongOrNull() ?: 0L
                    val source = obj.str("source") ?: "manual"
                    val hasPassphrase = (obj["has_passphrase"] as? JsonPrimitive)?.content?.toBooleanStrictOrNull() ?: false
                    items.add(VaultItem(id, name, kind, fingerprint, publicKey, createdAt, source, hasPassphrase))
                }
            } catch (_: Exception) {
                items.clear()
            }
            publishLocked()
        }
    }

    companion object {
        private const val PAYLOAD_FORMAT = "sunnyssh-vault-payload-v1"

        private fun itemToJson(item: VaultItem): JsonObject = buildJsonObject {
            put("id", item.id)
            put("name", item.name)
            put("kind", item.kind.wire)
            put("fingerprint", item.fingerprint)
            if (item.publicKey != null) put("public_key", item.publicKey) else put("public_key", kotlinx.serialization.json.JsonNull)
            put("created_at", item.createdAtMillis)
            put("source", item.source)
            put("has_passphrase", item.hasPassphrase)
        }

        private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
    }
}

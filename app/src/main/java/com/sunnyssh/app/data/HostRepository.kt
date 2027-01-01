package com.sunnyssh.app.data

import com.sunnyssh.app.core.HostConfig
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

class HostRepository(
    private val file: File,
    private val clock: () -> Long = System::currentTimeMillis
) {
    private val lock = Any()
    private val hosts = mutableListOf<HostConfig>()
    private val _hosts = MutableStateFlow<List<HostConfig>>(emptyList())
    val hostsFlow: StateFlow<List<HostConfig>> = _hosts.asStateFlow()

    init {
        load()
    }

    fun list(): List<HostConfig> = synchronized(lock) { hosts.sortedBy { it.name } }

    fun findByName(name: String): HostConfig? = synchronized(lock) { hosts.firstOrNull { it.name == name } }

    fun findById(id: String): HostConfig? = synchronized(lock) { hosts.firstOrNull { it.id == id } }

    fun upsert(config: HostConfig, allowIncomplete: Boolean = false): HostConfig {
        config.validate(requireConnectionDetails = !allowIncomplete)?.let { throw IllegalArgumentException(it) }
        synchronized(lock) {
            val conflict = hosts.firstOrNull { it.id != config.id && it.name.equals(config.name, ignoreCase = true) }
            if (conflict != null) throw IllegalArgumentException("A host named '${config.name}' already exists.")
            val idx = hosts.indexOfFirst { it.id == config.id }
            if (idx >= 0) hosts[idx] = config else hosts.add(config)
            saveLocked()
            publishLocked()
            return config
        }
    }

    fun recordSuccess(id: String, millis: Long): HostConfig? {
        synchronized(lock) {
            val idx = hosts.indexOfFirst { it.id == id }
            if (idx < 0) return null
            val updated = hosts[idx].copy(lastSuccessMillis = millis)
            hosts[idx] = updated
            saveLocked()
            publishLocked()
            return updated
        }
    }

    fun delete(id: String): Boolean {
        synchronized(lock) {
            val removed = hosts.firstOrNull { it.id == id } ?: return false
            hosts.remove(removed)
            saveLocked()
            publishLocked()
            return true
        }
    }

    fun isKeyInUse(keyId: String): Boolean = synchronized(lock) { hosts.any { it.keyId == keyId } }

    private fun publishLocked() {
        _hosts.value = hosts.sortedBy { it.name }
    }

    private fun saveLocked() {
        try {
            file.parentFile?.mkdirs()
            val arr = buildJsonArray { hosts.forEach { add(toJson(it)) } }
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(arr.toString(), Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                file.writeText(arr.toString(), Charsets.UTF_8)
                tmp.delete()
            }
        } catch (_: Exception) {
        }
    }

    private fun load() {
        synchronized(lock) {
            try {
                if (!file.exists()) return
                val arr = Json.parseToJsonElement(file.readText(Charsets.UTF_8)) as? JsonArray ?: return
                for (el in arr) {
                    val o = el as? JsonObject ?: continue
                    val id = o.str("id") ?: continue
                    val name = o.str("name") ?: continue
                    val hostname = o.str("hostname") ?: continue
                    val username = o.str("username") ?: continue
                    val keyId = o.str("key_id") ?: continue
                    val pinned = o.str("pinned_fingerprint") ?: continue
                    val host = HostConfig(
                        id = id,
                        name = name,
                        hostname = hostname,
                        port = o.int("port") ?: 22,
                        username = username,
                        keyId = keyId,
                        enabled = o.bool("enabled") ?: true,
                        readScope = o.bool("read_scope") ?: true,
                        allowlistEnabled = o.bool("allowlist_enabled") ?: true,
                        fullShellScope = o.bool("full_shell_scope") ?: false,
                        pinnedFingerprint = pinned,
                        createdAtMillis = o.long("created_at") ?: 0L,
                        lastSuccessMillis = o.long("last_success_at")
                    )
                    if (host.validate(requireConnectionDetails = false) == null) hosts.add(host)
                }
            } catch (_: Exception) {
                hosts.clear()
            }
            publishLocked()
        }
    }

    companion object {
        private fun toJson(h: HostConfig): JsonObject = buildJsonObject {
            put("id", h.id)
            put("name", h.name)
            put("hostname", h.hostname)
            put("port", h.port)
            put("username", h.username)
            put("key_id", h.keyId)
            put("enabled", h.enabled)
            put("read_scope", h.readScope)
            put("allowlist_enabled", h.allowlistEnabled)
            put("full_shell_scope", h.fullShellScope)
            put("pinned_fingerprint", h.pinnedFingerprint)
            put("created_at", h.createdAtMillis)
            if (h.lastSuccessMillis != null) put("last_success_at", h.lastSuccessMillis) else put("last_success_at", kotlinx.serialization.json.JsonNull)
        }

        private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
        private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.content?.toIntOrNull()
        private fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.content?.toLongOrNull()
        private fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.content?.toBooleanStrictOrNull()
    }
}

package com.sunnyssh.app.data

import com.sunnyssh.app.core.AuthType
import com.sunnyssh.app.core.ConnectorConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File

class ConnectorRepository(
    private val file: File,
    private val clock: () -> Long = System::currentTimeMillis
) {
    private val lock = Any()
    private val connectors = mutableListOf<ConnectorConfig>()
    private val _connectors = MutableStateFlow<List<ConnectorConfig>>(emptyList())
    val connectorsFlow: StateFlow<List<ConnectorConfig>> = _connectors.asStateFlow()

    init {
        load()
    }

    fun list(): List<ConnectorConfig> = synchronized(lock) { connectors.sortedBy { it.name } }

    fun findByName(name: String): ConnectorConfig? = synchronized(lock) { connectors.firstOrNull { it.name == name } }

    fun findById(id: String): ConnectorConfig? = synchronized(lock) { connectors.firstOrNull { it.id == id } }

    fun upsert(config: ConnectorConfig): ConnectorConfig {
        config.validate()?.let { throw IllegalArgumentException(it) }
        synchronized(lock) {
            val conflict = connectors.firstOrNull { it.id != config.id && it.name.equals(config.name, ignoreCase = true) }
            if (conflict != null) throw IllegalArgumentException("A connector named '${config.name}' already exists.")
            val idx = connectors.indexOfFirst { it.id == config.id }
            if (idx >= 0) connectors[idx] = config else connectors.add(config)
            saveLocked()
            publishLocked()
            return config
        }
    }

    fun delete(id: String): Boolean {
        synchronized(lock) {
            val removed = connectors.firstOrNull { it.id == id } ?: return false
            connectors.remove(removed)
            saveLocked()
            publishLocked()
            return true
        }
    }

    fun isCredentialInUse(credentialId: String): Boolean = synchronized(lock) { connectors.any { it.credentialId == credentialId } }

    private fun publishLocked() {
        _connectors.value = connectors.sortedBy { it.name }
    }

    private fun saveLocked() {
        try {
            file.parentFile?.mkdirs()
            val arr = buildJsonArray { connectors.forEach { add(toJson(it)) } }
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
                    val label = o.str("label") ?: continue
                    val baseUrl = o.str("base_url") ?: continue
                    val authType = AuthType.fromWire(o.str("auth_type")) ?: continue
                    val config = ConnectorConfig(
                        id = id,
                        name = name,
                        label = label,
                        templateId = o.str("template_id") ?: "generic",
                        baseUrl = baseUrl,
                        authType = authType,
                        headerName = o.str("header_name") ?: "",
                        username = o.str("username") ?: "",
                        credentialId = o.str("credential_id"),
                        enabled = o.bool("enabled") ?: true,
                        readEnabled = o.bool("read_enabled") ?: true,
                        writeEnabled = o.bool("write_enabled") ?: false,
                        createdAtMillis = o.long("created_at") ?: 0L
                    )
                    if (config.validate() == null) connectors.add(config)
                }
            } catch (_: Exception) {
                connectors.clear()
            }
            publishLocked()
        }
    }

    companion object {
        private fun toJson(c: ConnectorConfig): JsonObject = buildJsonObject {
            put("id", c.id)
            put("name", c.name)
            put("label", c.label)
            put("template_id", c.templateId)
            put("base_url", c.baseUrl)
            put("auth_type", c.authType.wire)
            put("header_name", c.headerName)
            put("username", c.username)
            if (c.credentialId != null) put("credential_id", c.credentialId) else put("credential_id", JsonNull)
            put("enabled", c.enabled)
            put("read_enabled", c.readEnabled)
            put("write_enabled", c.writeEnabled)
            put("created_at", c.createdAtMillis)
        }

        private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
        private fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.content?.toLongOrNull()
        private fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.content?.toBooleanStrictOrNull()
    }
}

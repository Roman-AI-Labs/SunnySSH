package com.sunnyssh.app.data

import com.sunnyssh.app.core.AuditEntry
import com.sunnyssh.app.core.isoTime
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.util.UUID

/**
 * Append-only JSONL audit trail. Every API request (including failures) and
 * every in-app action is recorded with timestamp, endpoint, scope, source and
 * result. Details are redacted and truncated; tokens, keys, passphrases,
 * request bodies and secret values are never stored.
 */
class AuditLog(
    private val file: File,
    private val clock: () -> Long = System::currentTimeMillis
) {
    private val lock = Any()
    private val entries = ArrayDeque<AuditEntry>()

    private val _entries = MutableStateFlow<List<AuditEntry>>(emptyList())
    /** Newest first, for UI and GET /logs. */
    val entriesFlow: StateFlow<List<AuditEntry>> = _entries.asStateFlow()

    init {
        load()
    }

    fun append(
        endpoint: String,
        method: String,
        path: String,
        scope: String,
        source: String,
        remoteIp: String?,
        status: Int,
        result: String,
        detail: String = "",
        durationMs: Long = 0L
    ): AuditEntry {
        val ts = clock()
        val entry = AuditEntry(
            id = UUID.randomUUID().toString(),
            timestampMillis = ts,
            time = isoTime(ts),
            endpoint = endpoint.replace(Regex("[\\r\\n]"), " ").take(120),
            method = method.uppercase().take(12),
            path = path.take(160),
            scope = scope.take(80),
            source = source.replace(Regex("[\\r\\n]"), " ").take(80),
            remoteIp = remoteIp?.take(64),
            status = status,
            result = result.take(80),
            ok = status in 200..299,
            detail = sanitizeDetail(detail),
            durationMs = durationMs.coerceAtLeast(0L)
        )
        synchronized(lock) {
            entries.addLast(entry)
            while (entries.size > MAX_ENTRIES) entries.removeFirst()
            persist(entry)
            publish()
        }
        return entry
    }

    fun list(limit: Int = 100): List<AuditEntry> {
        val n = limit.coerceIn(1, MAX_ENTRIES)
        synchronized(lock) {
            return entries.takeLast(n).reversed()
        }
    }

    fun count(): Int = synchronized(lock) { entries.size }

    fun exportJson(): String {
        val snapshot = list(MAX_ENTRIES)
        return buildJsonObject {
            put("service", "sunnyssh")
            put("exported_at", isoTime(clock()))
            put("count", snapshot.size)
            put("entries", buildJsonArray {
                for (e in snapshot) add(entryToJson(e))
            })
        }.toString()
    }

    private fun load() {
        synchronized(lock) {
            try {
                if (!file.exists()) return
                for (line in file.readLines(Charsets.UTF_8)) {
                    val entry = parseEntry(line) ?: continue
                    entries.addLast(entry)
                }
                while (entries.size > MAX_ENTRIES) entries.removeFirst()
            } catch (_: Exception) {
                entries.clear()
            }
            publish()
        }
    }

    private fun persist(entry: AuditEntry) {
        try {
            file.parentFile?.mkdirs()
            file.appendText(entryToJson(entry).toString() + "\n", Charsets.UTF_8)
            if (file.length() > MAX_FILE_BYTES) compact()
        } catch (_: Exception) {
            // Audit persistence failure must never leak secrets or crash the API.
        }
    }

    private fun compact() {
        try {
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(entries.joinToString("\n") { entryToJson(it).toString() } + "\n", Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                file.writeText(tmp.readText(Charsets.UTF_8), Charsets.UTF_8)
                tmp.delete()
            }
        } catch (_: Exception) {
        }
    }

    private fun publish() {
        _entries.value = entries.reversed()
    }

    private fun parseEntry(line: String): AuditEntry? {
        if (line.isBlank()) return null
        return try {
            val obj = Json.parseToJsonElement(line) as? JsonObject ?: return null
            AuditEntry(
                id = obj.str("id") ?: return null,
                timestampMillis = obj.long("timestamp") ?: return null,
                time = obj.str("time") ?: "",
                endpoint = obj.str("endpoint") ?: "",
                method = obj.str("method") ?: "",
                path = obj.str("path") ?: "",
                scope = obj.str("scope") ?: "",
                source = obj.str("source") ?: "",
                remoteIp = obj.str("remote_ip"),
                status = obj.int("status") ?: 0,
                result = obj.str("result") ?: "",
                ok = obj.bool("ok") ?: false,
                detail = obj.str("detail") ?: "",
                durationMs = obj.long("duration_ms") ?: 0L
            )
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        const val MAX_ENTRIES = 3000
        private const val MAX_FILE_BYTES = 3L * 1024 * 1024

        private val BEARER_REGEX = Regex("(?i)bearer\\s+[A-Za-z0-9._~+/=-]+")
        private val AUTH_BASIC_REGEX = Regex("(?i)basic\\s+[A-Za-z0-9+/=]+")
        private val SECRET_ASSIGN_REGEX = Regex("(?i)(api[_-]?key|token|secret|password|passwd|passphrase|private[_-]?key)\\s*[=:]\\s*[^\\s,;]+")
        private val PRIVATE_KEY_BLOCK_REGEX = Regex("-----BEGIN [A-Z ]*PRIVATE KEY-----[\\s\\S]*")

        fun sanitizeDetail(raw: String): String {
            var text = raw.replace(Regex("[\\r\\n\\t]"), " ")
            text = PRIVATE_KEY_BLOCK_REGEX.replace(text, "[redacted private key]")
            text = BEARER_REGEX.replace(text, "Bearer [redacted]")
            text = AUTH_BASIC_REGEX.replace(text, "Basic [redacted]")
            text = SECRET_ASSIGN_REGEX.replace(text, "$1=[redacted]")
            return text.take(300)
        }

        fun entryToJson(e: AuditEntry): JsonObject = buildJsonObject {
            put("id", e.id)
            put("timestamp", e.timestampMillis)
            put("time", e.time)
            put("endpoint", e.endpoint)
            put("method", e.method)
            put("path", e.path)
            put("scope", e.scope)
            put("source", e.source)
            put("remote_ip", e.remoteIp)
            put("status", e.status)
            put("result", e.result)
            put("ok", e.ok)
            put("detail", e.detail)
            put("duration_ms", e.durationMs)
        }

        private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
        private fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.content?.toLongOrNull()
        private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.content?.toIntOrNull()
        private fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.content?.toBooleanStrictOrNull()
    }
}

package com.sunnyssh.app.integration

import com.sunnyssh.app.core.DiscoveryCandidate
import com.sunnyssh.app.core.DiscoverySourceNote
import com.sunnyssh.app.core.VaultKind
import com.sunnyssh.app.core.secretFingerprint
import java.io.File
import java.security.MessageDigest

/** A readable candidate file supplied by a discovery source. */
data class DiscoveryFile(
    val name: String,
    val pathLabel: String,
    val readBytes: () -> ByteArray?
)

/** Secret material held in memory only for explicit per-item approval. */
data class DiscoveredMaterial(val value: String)

data class DirectoryScan(
    val candidates: List<DiscoveryCandidate>,
    val materials: Map<String, DiscoveredMaterial>,
    val note: DiscoverySourceNote
)

/**
 * Pure key/credential discovery. Reads candidate files internally only to
 * derive metadata; returned candidates never contain secret values. No import
 * happens here — [DiscoveryRepository] requires an explicit approval per item.
 */
object KeyDiscovery {
    const val MAX_FILE_BYTES = 256 * 1024
    private const val MAX_CONFIG_CANDIDATES_PER_FILE = 25

    private val CREDENTIAL_KEY_REGEX = Regex(
        "^\\s*(?:export\\s+)?[\"']?((?:[A-Za-z0-9]+[_.-])*(?:api[_-]?key|access[_-]?key|secret|token|password|passwd|credential|auth|private[_-]?key)(?:[_.-][A-Za-z0-9]+)*)[\"']?\\s*[:=]\\s*[\"']?([^\"'\\s#,]{6,4096})[\"']?\\s*,?\\s*$",
        RegexOption.IGNORE_CASE
    )
    private val ENV_REFERENCE_REGEX = Regex("^\\$[A-Z_][A-Z0-9_]*$")

    /** Explicit placeholder detection (avoids platform regex differences for ${'$'}{...}). */
    private fun isPlaceholder(value: String): Boolean {
        val v = value.trim().lowercase()
        if (v.isEmpty()) return true
        if (v.startsWith("your_") || v.startsWith("your-")) return true
        if (v.startsWith("replace_") || v.startsWith("replace-")) return true
        if (v.startsWith("example") || v.startsWith("placeholder")) return true
        if (v == "changeme" || v == "change_me" || v == "change-me") return true
        if (v == "none" || v == "null" || v == "true" || v == "false") return true
        if (v.length >= 3 && v.all { it == 'x' }) return true
        if (v.startsWith("<") && v.endsWith(">")) return true
        if (v.startsWith("${'$'}{") && v.endsWith("}")) return true
        if (ENV_REFERENCE_REGEX.matches(value.trim())) return true
        return false
    }

    private val CONFIG_EXTENSIONS = listOf(
        ".env", ".properties", ".json", ".yaml", ".yml", ".toml", ".ini", ".conf", ".cfg"
    )
    private val SKIP_DIRS = setOf(".git", "node_modules", "__pycache__", "cache", "tmp", "logs", "log")

    fun isPrivateKeyCandidateName(fileName: String): Boolean {
        val lower = fileName.lowercase()
        if (lower.endsWith(".pub")) return false
        if (lower.startsWith("id_")) return true
        return lower.endsWith(".pem") || lower.endsWith(".key") || lower.endsWith(".ppk")
    }

    fun isConfigCandidateName(fileName: String): Boolean {
        val lower = fileName.lowercase()
        if (lower == ".env" || lower.startsWith(".env.") || lower.endsWith(".env")) return true
        if (CONFIG_EXTENSIONS.any { lower.endsWith(it) }) return true
        return lower.contains("config") || lower.contains("credential") || lower.contains("secret")
    }

    fun isCandidateFileName(fileName: String): Boolean =
        isPrivateKeyCandidateName(fileName) || isConfigCandidateName(fileName) || fileName.lowercase().endsWith(".pub")

    fun scanFiles(files: List<DiscoveryFile>, sourceLabel: String): DirectoryScan {
        val candidates = mutableListOf<DiscoveryCandidate>()
        val materials = mutableMapOf<String, DiscoveredMaterial>()
        val pubKeys = mutableMapOf<String, String>()
        var scanned = 0
        var unreadable = 0

        // Pass 1: collect .pub lines (used only as fingerprint fallback for encrypted PEM keys).
        for (file in files) {
            if (!file.name.lowercase().endsWith(".pub")) continue
            val bytes = safeRead(file)
            if (bytes == null) {
                unreadable++
                continue
            }
            val text = String(bytes, Charsets.UTF_8).trim()
            if (SshPublicKey.parse(text) != null) {
                val key = file.name.lowercase().removeSuffix(".pub")
                pubKeys[key] = text
                pubKeys[key.substringBeforeLast('.')] = text
            }
        }

        for (file in files) {
            val lower = file.name.lowercase()
            if (lower.endsWith(".pub")) continue
            if (!isPrivateKeyCandidateName(file.name) && !isConfigCandidateName(file.name)) continue
            scanned++
            val bytes = safeRead(file) ?: run {
                unreadable++
                null
            } ?: continue
            val text = String(bytes, Charsets.UTF_8)
            val looksPrivateKey = text.contains("-----BEGIN") && text.contains("PRIVATE KEY")
            if (looksPrivateKey) {
                val siblingPub = pubKeys[file.name.lowercase()] ?: pubKeys[file.name.lowercase().substringBeforeLast('.')]
                val inspection = try {
                    SshKeyInspector.inspectPrivateKey(text, passphrase = null, requireUsable = false, siblingPublicKey = siblingPub)
                } catch (_: Exception) {
                    null
                }
                if (inspection != null) {
                    val name = file.name.removeSuffix(".pem").removeSuffix(".key")
                    val candidate = candidate(
                        name = name,
                        kind = VaultKind.SSH_KEY,
                        typeLabel = inspection.typeLabel,
                        fingerprint = inspection.fingerprint,
                        source = sourceLabel,
                        fileName = file.name
                    )
                    if (candidates.none { it.id == candidate.id }) {
                        candidates.add(candidate.copy(encrypted = inspection.encrypted))
                        materials[candidate.id] = DiscoveredMaterial(text.trim() + "\n")
                    }
                }
                continue
            }
            if (!isConfigCandidateName(file.name)) continue
            var foundInFile = 0
            for (rawLine in text.lineSequence()) {
                if (foundInFile >= MAX_CONFIG_CANDIDATES_PER_FILE) break
                val line = rawLine.trim()
                if (line.isEmpty() || line.startsWith("#") || line.startsWith("//") || line.startsWith(";")) continue
                if (line.length > 2000) continue
                val match = CREDENTIAL_KEY_REGEX.matchEntire(line) ?: continue
                val keyName = match.groupValues[1].trim()
                val value = match.groupValues[2].trim()
                if (value.length < 6) continue
                if (isPlaceholder(value)) continue
                if (value.startsWith("$") || value.startsWith("<") || value.startsWith("/") || value.startsWith("http://") || value.startsWith("https://")) continue
                val kind = when {
                    keyName.contains("token", ignoreCase = true) -> VaultKind.TOKEN
                    keyName.contains("password", ignoreCase = true) || keyName.contains("passwd", ignoreCase = true) -> VaultKind.PASSWORD
                    else -> VaultKind.API_KEY
                }
                val candidate = candidate(
                    name = keyName,
                    kind = kind,
                    typeLabel = "${kind.label} · ${file.name}",
                    fingerprint = secretFingerprint(value),
                    source = sourceLabel,
                    fileName = file.name
                )
                if (candidates.none { it.id == candidate.id }) {
                    candidates.add(candidate)
                    materials[candidate.id] = DiscoveredMaterial(value)
                    foundInFile++
                }
            }
        }
        val note = when {
            unreadable > 0 && candidates.isEmpty() -> "Scanned $scanned file(s); $unreadable could not be read."
            candidates.isEmpty() -> "No importable SSH keys or credential entries found in $scanned file(s)."
            else -> "Found ${candidates.size} item(s) across $scanned file(s). Nothing is imported until you approve each item."
        }
        return DirectoryScan(candidates, materials, DiscoverySourceNote(sourceLabel, accessible = true, note = note))
    }

    /** Scans a directory recursively with bounded depth/files; symlinks and huge files are skipped. */
    fun scanDirectory(root: File, sourceLabel: String, maxDepth: Int = 4, maxFiles: Int = 400): DirectoryScan {
        if (!root.exists()) {
            return DirectoryScan(
                candidates = emptyList(),
                materials = emptyMap(),
                note = DiscoverySourceNote(sourceLabel, accessible = false, note = "Location not found or not accessible from the app sandbox.")
            )
        }
        if (!root.isDirectory || !root.canRead()) {
            return DirectoryScan(
                candidates = emptyList(),
                materials = emptyMap(),
                note = DiscoverySourceNote(sourceLabel, accessible = false, note = "Not readable from the Android app sandbox. Use Grant folder or Import file.")
            )
        }
        val rootCanonical = try {
            root.canonicalFile
        } catch (_: Exception) {
            root.absoluteFile
        }
        val files = mutableListOf<DiscoveryFile>()
        fun walk(dir: File, depth: Int) {
            if (depth > maxDepth || files.size >= maxFiles) return
            val children = try {
                dir.listFiles() ?: return
            } catch (_: SecurityException) {
                return
            }
            for (child in children.sortedBy { it.name }) {
                if (files.size >= maxFiles) return
                val name = child.name
                val canonical = try {
                    child.canonicalFile
                } catch (_: Exception) {
                    continue
                }
                val rootPath = rootCanonical.path + File.separator
                if (!canonical.path.startsWith(rootPath)) continue // symlink escape or outside root
                if (child.isDirectory) {
                    if (name.lowercase() in SKIP_DIRS) continue
                    walk(child, depth + 1)
                } else if (child.isFile && isCandidateFileName(name)) {
                    val size = child.length()
                    if (size <= 0 || size > MAX_FILE_BYTES) continue
                    val pathLabel = canonical.path
                    files.add(
                        DiscoveryFile(
                            name = name,
                            pathLabel = pathLabel,
                            readBytes = {
                                try {
                                    if (child.length() in 1..MAX_FILE_BYTES) child.readBytes() else null
                                } catch (_: Exception) {
                                    null
                                }
                            }
                        )
                    )
                }
            }
        }
        try {
            walk(root, 0)
        } catch (_: SecurityException) {
            return DirectoryScan(
                candidates = emptyList(),
                materials = emptyMap(),
                note = DiscoverySourceNote(sourceLabel, accessible = false, note = "Permission denied while scanning. Use Grant folder or Import file.")
            )
        }
        return scanFiles(files, sourceLabel)
    }

    private fun safeRead(file: DiscoveryFile): ByteArray? {
        return try {
            val bytes = file.readBytes() ?: return null
            if (bytes.isEmpty() || bytes.size > MAX_FILE_BYTES) null else bytes
        } catch (_: Exception) {
            null
        }
    }

    private fun candidate(
        name: String,
        kind: VaultKind,
        typeLabel: String,
        fingerprint: String,
        source: String,
        fileName: String
    ): DiscoveryCandidate {
        val id = candidateId(source, fileName, kind, name, fingerprint)
        return DiscoveryCandidate(
            id = id,
            name = name.take(80),
            kind = kind,
            typeLabel = typeLabel,
            fingerprint = fingerprint,
            source = source,
            fileName = fileName,
            encrypted = false
        )
    }

    private fun candidateId(source: String, fileName: String, kind: VaultKind, name: String, fingerprint: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$source|$fileName|${kind.wire}|$name|$fingerprint".toByteArray(Charsets.UTF_8))
        return digest.take(12).joinToString("") { "%02x".format(it) }
    }
}

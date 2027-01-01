package com.sunnyssh.app.integration

import com.sunnyssh.app.core.isValidSlug
import com.sunnyssh.app.core.slugify
import java.security.MessageDigest

/** A parsed concrete host from an OpenSSH config file. No secrets. */
data class ParsedSshHost(
    val alias: String,
    val hostname: String,
    val port: Int = 22,
    val username: String = "",
    val identityFiles: List<String> = emptyList()
)

/** A concrete hostname/port entry parsed from known_hosts. Hashed/wildcard entries are skipped. */
data class KnownHostEntry(
    val hostname: String,
    val port: Int = 22
)

/**
 * Pure parser for OpenSSH client config and known_hosts files. It only returns
 * host metadata (alias, address, user, port, identity file references) and
 * never reads or returns private key material.
 */
object SshHostDiscovery {
    private data class HostBlock(
        val patterns: List<String>,
        val options: MutableMap<String, MutableList<String>> = mutableMapOf()
    )

    fun parseConfig(text: String): List<ParsedSshHost> {
        val global = mutableMapOf<String, MutableList<String>>()
        val wildcardDefaults = mutableMapOf<String, MutableList<String>>()
        val blocks = mutableListOf<HostBlock>()
        var current: HostBlock? = null
        var inMatchBlock = false

        for (rawLine in text.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val (keyRaw, valueRaw) = splitDirective(line) ?: continue
            val key = keyRaw.lowercase()
            val value = stripQuotes(valueRaw.trim())
            when (key) {
                "host" -> {
                    inMatchBlock = false
                    val patterns = splitArgs(value)
                    val block = HostBlock(patterns)
                    blocks.add(block)
                    current = block
                }
                "match" -> {
                    inMatchBlock = true
                    current = null
                }
                else -> {
                    if (inMatchBlock) continue
                    if (value.isBlank()) continue
                    val target = current?.options ?: global
                    target.getOrPut(key) { mutableListOf() }.add(value)
                }
            }
        }

        // Collect Host * / wildcard-only blocks first as fallback defaults for concrete hosts.
        for (block in blocks) {
            val aliases = block.patterns.filter { pattern ->
                pattern.isNotBlank() && pattern.none { it == '*' || it == '?' || it == '!' }
            }
            if (aliases.isEmpty()) {
                for ((key, values) in block.options) {
                    wildcardDefaults.getOrPut(key) { mutableListOf() }.addAll(values)
                }
            }
        }

        val result = mutableListOf<ParsedSshHost>()
        val seenAliases = mutableSetOf<String>()
        for (block in blocks) {
            val aliases = block.patterns.filter { pattern ->
                pattern.isNotBlank() && pattern.none { it == '*' || it == '?' || it == '!' }
            }
            if (aliases.isEmpty()) continue
            for (aliasRaw in aliases) {
                val alias = aliasRaw.trim()
                if (alias.isEmpty() || alias.length > 128) continue
                if (!seenAliases.add(alias.lowercase())) continue

                val hostNameRaw = firstOption(block, global, wildcardDefaults, "hostname")
                val hostname = hostNameRaw
                    ?.replace("%h", alias)
                    ?.replace("%n", alias)
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() && it.length <= 253 && it.none { c -> c.isWhitespace() } }
                    ?: alias
                val username = firstOption(block, global, wildcardDefaults, "user")?.trim().orEmpty().take(64)
                val port = firstOption(block, global, wildcardDefaults, "port")?.trim()?.toIntOrNull()?.takeIf { it in 1..65535 } ?: 22
                val identityFiles = options(block, global, wildcardDefaults, "identityfile")
                    .map { it.trim() }
                    .filter { it.isNotEmpty() && !it.equals("none", ignoreCase = true) }
                    .distinct()

                result.add(
                    ParsedSshHost(
                        alias = alias,
                        hostname = hostname,
                        port = port,
                        username = username,
                        identityFiles = identityFiles
                    )
                )
            }
        }
        return result
    }

    fun parseKnownHosts(text: String): List<KnownHostEntry> {
        val result = mutableListOf<KnownHostEntry>()
        val seen = mutableSetOf<String>()
        for (rawLine in text.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("@")) continue
            val first = line.split(Regex("\\s+"), limit = 2).firstOrNull()?.trim().orEmpty()
            if (first.isEmpty() || first.contains('|')) continue // skip hashed hostnames
            for (patternRaw in first.split(',')) {
                val pattern = patternRaw.trim()
                if (pattern.isEmpty() || pattern.any { it == '*' || it == '?' || it == '!' }) continue
                val bracketed = Regex("^\\[(.+)](?::(\\d+))?$").matchEntire(pattern)
                val hostname = bracketed?.groupValues?.get(1)?.trim() ?: pattern
                val port = bracketed?.groupValues?.get(2)?.toIntOrNull()?.takeIf { it in 1..65535 } ?: 22
                if (hostname.isEmpty() || hostname.any { it.isWhitespace() }) continue
                if (seen.add("${hostname.lowercase()}:$port")) {
                    result.add(KnownHostEntry(hostname, port))
                }
            }
        }
        return result
    }

    fun hostSlug(alias: String): String {
        var slug = slugify(alias).take(32)
        if (slug.length < 2) slug = (slug + "-host").take(32)
        if (!isValidSlug(slug)) slug = "host-${Math.abs(alias.hashCode())}".take(32)
        return slug
    }

    fun hostId(
        source: String,
        sourceFile: String,
        alias: String,
        hostname: String,
        port: Int,
        username: String,
        identityFile: String?,
        fromKnownHosts: Boolean
    ): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(
                "$source|$sourceFile|$alias|$hostname|$port|$username|${identityFile.orEmpty()}|$fromKnownHosts"
                    .toByteArray(Charsets.UTF_8)
            )
        return digest.take(12).joinToString("") { "%02x".format(it) }
    }

    private fun firstOption(
        block: HostBlock,
        global: Map<String, List<String>>,
        wildcardDefaults: Map<String, List<String>>,
        key: String
    ): String? = options(block, global, wildcardDefaults, key).firstOrNull()

    private fun options(
        block: HostBlock,
        global: Map<String, List<String>>,
        wildcardDefaults: Map<String, List<String>>,
        key: String
    ): List<String> {
        val local = block.options[key].orEmpty()
        if (local.isNotEmpty()) return local
        val glob = global[key].orEmpty()
        if (glob.isNotEmpty()) return glob
        return wildcardDefaults[key].orEmpty()
    }

    private fun splitDirective(line: String): Pair<String, String>? {
        var eqIndex = -1
        var wsIndex = -1
        for (i in line.indices) {
            val c = line[i]
            if (c == '=' && eqIndex < 0) eqIndex = i
            if (c.isWhitespace() && wsIndex < 0) wsIndex = i
            if (eqIndex >= 0 && wsIndex >= 0) break
        }
        return when {
            eqIndex > 0 && (wsIndex < 0 || eqIndex < wsIndex) ->
                line.substring(0, eqIndex).trim() to line.substring(eqIndex + 1).trim()
            wsIndex > 0 ->
                line.substring(0, wsIndex).trim() to line.substring(wsIndex + 1).trim()
            else -> null
        }
    }

    private fun stripQuotes(value: String): String {
        if (value.length >= 2) {
            val first = value.first()
            val last = value.last()
            if ((first == '"' && last == '"') || (first == '\'' && last == '\'')) {
                return value.substring(1, value.length - 1)
            }
        }
        return value
    }

    private fun splitArgs(value: String): List<String> {
        val result = mutableListOf<String>()
        val current = StringBuilder()
        var quote: Char? = null
        for (c in value) {
            when {
                quote != null && c == quote -> quote = null
                quote != null -> current.append(c)
                c == '"' || c == '\'' -> quote = c
                c.isWhitespace() -> {
                    if (current.isNotEmpty()) {
                        result.add(current.toString())
                        current.clear()
                    }
                }
                else -> current.append(c)
            }
        }
        if (current.isNotEmpty()) result.add(current.toString())
        return result
    }
}

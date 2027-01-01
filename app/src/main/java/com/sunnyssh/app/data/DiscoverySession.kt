package com.sunnyssh.app.data

import com.sunnyssh.app.core.DiscoveredHost
import com.sunnyssh.app.core.DiscoveryCandidate
import com.sunnyssh.app.core.DiscoveryScanResult
import com.sunnyssh.app.core.HostConfig
import com.sunnyssh.app.core.VaultItem
import com.sunnyssh.app.core.VaultKind
import com.sunnyssh.app.integration.DiscoveredMaterial
import java.util.UUID

data class HostImportResult(
    val host: HostConfig,
    val key: VaultItem?,
    val keyImported: Boolean
)

/**
 * Pure in-memory consent session for discovery. Scanning produces metadata +
 * in-memory material; [approve] and [approveHost] are the ONLY paths from
 * discovery into the vault/hosts and import exactly one explicitly chosen item.
 */
class DiscoverySession(
    private val vault: VaultRepository,
    private val hosts: HostRepository,
    private val clock: () -> Long = System::currentTimeMillis
) {
    private val lock = Any()
    private var result = DiscoveryScanResult()
    private val materials = mutableMapOf<String, DiscoveredMaterial>()

    fun replace(scan: DiscoveryScanResult, newMaterials: Map<String, DiscoveredMaterial>) {
        synchronized(lock) {
            result = scan
            materials.clear()
            materials.putAll(newMaterials.filterKeys { id -> scan.candidates.any { it.id == id } })
        }
    }

    fun snapshot(): DiscoveryScanResult = synchronized(lock) { result }

    fun approve(candidateId: String, passphrase: String? = null): VaultItem {
        synchronized(lock) {
            val candidate = result.candidates.firstOrNull { it.id == candidateId }
                ?: throw IllegalArgumentException("This discovered item is no longer available. Scan again.")
            val material = materials[candidateId]
                ?: throw IllegalArgumentException("Secret material is no longer in memory. Scan again.")
            val item = if (candidate.kind == VaultKind.SSH_KEY) {
                val existing = vault.findSshKeyByFingerprint(candidate.fingerprint)
                if (existing != null) {
                    existing
                } else {
                    vault.addSshKey(
                        name = uniqueVaultName(candidate.name, VaultKind.SSH_KEY),
                        privateKey = material.value,
                        passphrase = passphrase,
                        source = "discovered:${candidate.source}"
                    )
                }
            } else {
                vault.addApiCredential(
                    name = uniqueVaultName(candidate.name, candidate.kind),
                    kind = candidate.kind,
                    value = material.value,
                    source = "discovered:${candidate.source}"
                )
            }
            materials.remove(candidateId)
            result = result.copy(candidates = result.candidates.filterNot { it.id == candidateId })
            return item
        }
    }

    /**
     * Explicitly approves one discovered SSH host. If it references a matched
     * IdentityFile, imports that key into the vault (or links an existing vault
     * key with the same fingerprint) in the same approval tap. The host starts
     * read-only with allowlist ON and no pinned host key; the first Test pins it
     * only after explicit confirmation.
     */
    fun approveHost(hostId: String, passphrase: String? = null): HostImportResult {
        synchronized(lock) {
            val discovered = result.hosts.firstOrNull { it.id == hostId }
                ?: throw IllegalArgumentException("This discovered host is no longer available. Scan again.")
            val keyCandidate: DiscoveryCandidate? = discovered.keyCandidateId?.let { id ->
                result.candidates.firstOrNull { it.id == id && it.kind == VaultKind.SSH_KEY }
            }
            var keyItem: VaultItem? = null
            var keyImported = false
            if (keyCandidate != null) {
                val existing = vault.findSshKeyByFingerprint(keyCandidate.fingerprint)
                if (existing != null) {
                    keyItem = existing
                } else {
                    val material = materials[keyCandidate.id]
                        ?: throw IllegalArgumentException("Key material is no longer in memory. Scan again.")
                    keyItem = vault.addSshKey(
                        name = uniqueVaultName(keyCandidate.name, VaultKind.SSH_KEY),
                        privateKey = material.value,
                        passphrase = passphrase,
                        source = "discovered-host:${discovered.source}"
                    )
                    keyImported = true
                }
            } else if (!discovered.keyFingerprint.isNullOrBlank()) {
                keyItem = vault.findSshKeyByFingerprint(discovered.keyFingerprint)
                    ?: throw IllegalArgumentException("The key for this host is no longer available. Scan again.")
            }

            val host = HostConfig(
                id = UUID.randomUUID().toString(),
                name = uniqueHostName(discovered.slug),
                hostname = discovered.hostname,
                port = discovered.port,
                username = discovered.username.trim(),
                keyId = keyItem?.id.orEmpty(),
                enabled = true,
                readScope = true,
                allowlistEnabled = true,
                fullShellScope = false,
                pinnedFingerprint = "",
                createdAtMillis = clock(),
                lastSuccessMillis = null
            )
            hosts.upsert(host, allowIncomplete = true)

            val usedKeyCandidateId = keyCandidate?.id
            val remainingHosts = result.hosts.filterNot { it.id == hostId }
            val keyStillReferenced = usedKeyCandidateId != null && remainingHosts.any { it.keyCandidateId == usedKeyCandidateId }
            val remainingCandidates = if (usedKeyCandidateId != null && !keyStillReferenced) {
                result.candidates.filterNot { it.id == usedKeyCandidateId }
            } else {
                result.candidates
            }
            if (usedKeyCandidateId != null && !keyStillReferenced) {
                materials.remove(usedKeyCandidateId)
            }
            result = result.copy(hosts = remainingHosts, candidates = remainingCandidates)
            return HostImportResult(host, keyItem, keyImported)
        }
    }

    fun clear() {
        synchronized(lock) {
            materials.clear()
            result = DiscoveryScanResult()
        }
    }

    private fun uniqueVaultName(base: String, kind: VaultKind): String {
        val clean = base.trim().ifEmpty { if (kind == VaultKind.SSH_KEY) "SSH key" else kind.label }.take(72)
        val existing = vault.list().filter { it.kind == kind }.map { it.name.lowercase() }.toSet()
        if (clean.lowercase() !in existing) return clean
        for (i in 2..99) {
            val candidate = "$clean-$i"
            if (candidate.lowercase() !in existing) return candidate
        }
        return "$clean-${UUID.randomUUID().toString().take(8)}"
    }

    private fun uniqueHostName(base: String): String {
        val clean = base.trim().ifEmpty { "host" }.take(32)
        val existing = hosts.list().map { it.name.lowercase() }.toSet()
        if (clean.lowercase() !in existing) return clean
        for (i in 2..99) {
            val suffix = "-$i"
            val candidate = clean.take(32 - suffix.length) + suffix
            if (candidate.lowercase() !in existing) return candidate
        }
        return ("h-" + UUID.randomUUID().toString().take(8)).take(32)
    }
}

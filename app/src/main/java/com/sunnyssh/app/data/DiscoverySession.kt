package com.sunnyssh.app.data

import com.sunnyssh.app.core.DiscoveryCandidate
import com.sunnyssh.app.core.DiscoveryScanResult
import com.sunnyssh.app.core.VaultItem
import com.sunnyssh.app.core.VaultKind
import com.sunnyssh.app.integration.DiscoveredMaterial

/**
 * Pure in-memory consent session for discovery. Scanning produces metadata +
 * in-memory material; [approve] is the ONLY path from discovery into the vault
 * and imports exactly one explicitly chosen candidate.
 */
class DiscoverySession(private val vault: VaultRepository) {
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
                vault.addSshKey(
                    name = candidate.name,
                    privateKey = material.value,
                    passphrase = passphrase,
                    source = "discovered:${candidate.source}"
                )
            } else {
                vault.addApiCredential(
                    name = candidate.name,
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

    fun clear() {
        synchronized(lock) {
            materials.clear()
            result = DiscoveryScanResult()
        }
    }
}

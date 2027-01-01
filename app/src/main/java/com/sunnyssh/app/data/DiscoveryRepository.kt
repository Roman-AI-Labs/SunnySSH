package com.sunnyssh.app.data

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import com.sunnyssh.app.core.DiscoveryCandidate
import com.sunnyssh.app.core.DiscoveryScanResult
import com.sunnyssh.app.core.DiscoverySourceNote
import com.sunnyssh.app.core.VaultItem
import com.sunnyssh.app.integration.DiscoveredMaterial
import com.sunnyssh.app.integration.KeyDiscovery
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/**
 * Android discovery coordinator. Scans known locations + user-granted SAF
 * folders and exposes metadata-only candidates. Secret material is held in
 * memory only until explicit per-item approval via [DiscoverySession].
 */
class DiscoveryRepository(
    private val context: Context,
    private val vault: VaultRepository,
    private val settingsStore: SettingsStore,
    private val clock: () -> Long = System::currentTimeMillis
) {
    private val session = DiscoverySession(vault)
    private val _scan = MutableStateFlow(DiscoveryScanResult())
    val scan: StateFlow<DiscoveryScanResult> = _scan.asStateFlow()

    /** Blocking scan; call from Dispatchers.IO. Clears any previous unapproved session. */
    // Termux's private directory is a fixed, intentionally probed location; access fails safely when absent.
    @SuppressLint("SdCardPath")
    fun scanLocations(): DiscoveryScanResult {
        val notes = mutableListOf<DiscoverySourceNote>()
        val candidates = mutableListOf<DiscoveryCandidate>()
        val newMaterials = mutableMapOf<String, DiscoveredMaterial>()

        fun merge(scan: com.sunnyssh.app.integration.DirectoryScan) {
            notes.add(scan.note)
            for (c in scan.candidates) {
                if (candidates.none { it.id == c.id }) {
                    candidates.add(c)
                    scan.materials[c.id]?.let { newMaterials[c.id] = it }
                }
            }
        }

        val dropDir = File(context.filesDir, "discovery").apply { runCatching { mkdirs() } }
        merge(KeyDiscovery.scanDirectory(dropDir, "App drop folder"))

        // Known Termux locations. Normal Android app sandboxes cannot read another app's private data;
        // when inaccessible this is reported honestly and the user can Grant folder / Import file.
        merge(KeyDiscovery.scanDirectory(File("/data/data/com.termux/files/home/.ssh"), "Termux ~/.ssh"))
        merge(KeyDiscovery.scanDirectory(File("/data/data/com.termux/files/home/.config"), "Termux ~/.config"))

        val saf = SafDiscoverySource(context)
        for (uriString in settingsStore.value.grantedFolders) {
            val uri = runCatching { Uri.parse(uriString) }.getOrNull()
            if (uri == null) {
                notes.add(DiscoverySourceNote("Granted folder", false, "Invalid folder grant."))
                continue
            }
            val listing = saf.list(uri)
            if (listing.error != null) {
                notes.add(DiscoverySourceNote(listing.label, false, listing.error))
                continue
            }
            merge(KeyDiscovery.scanFiles(listing.files, listing.label))
            if (listing.truncated) {
                notes.add(DiscoverySourceNote(listing.label, true, "Scan limit reached for this folder (first 200 candidate files / 200 folders). Grant a smaller folder for complete results."))
            }
        }

        val result = DiscoveryScanResult(candidates = candidates, sources = notes)
        session.replace(result, newMaterials)
        _scan.value = session.snapshot()
        return _scan.value
    }

    fun approve(candidateId: String, passphrase: String? = null): VaultItem {
        val item = session.approve(candidateId, passphrase)
        _scan.value = session.snapshot()
        return item
    }

    fun clear() {
        session.clear()
        _scan.value = session.snapshot()
    }

    fun forgetGrantedFolders() {
        for (uri in settingsStore.value.grantedFolders) {
            runCatching {
                context.contentResolver.releasePersistableUriPermission(Uri.parse(uri), android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            settingsStore.removeGrantedFolder(uri)
        }
        clear()
    }
}

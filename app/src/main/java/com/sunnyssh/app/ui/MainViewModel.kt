package com.sunnyssh.app.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.sunnyssh.app.SunnySshApplication
import com.sunnyssh.app.core.ApiScope
import com.sunnyssh.app.core.AuthType
import com.sunnyssh.app.core.ConnectorConfig
import com.sunnyssh.app.core.ConnectorTemplate
import com.sunnyssh.app.core.DiscoveredHost
import com.sunnyssh.app.core.DiscoveryCandidate
import com.sunnyssh.app.core.HostConfig
import com.sunnyssh.app.core.TailscaleAddress
import com.sunnyssh.app.core.VaultItem
import com.sunnyssh.app.core.VaultKind
import com.sunnyssh.app.core.secretFingerprint
import com.sunnyssh.app.integration.HostTestOutcome
import com.sunnyssh.app.integration.SshKeyInspector
import com.sunnyssh.app.security.BackupException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.UUID

data class GeneratedKeyInfo(val name: String, val publicKey: String, val fingerprint: String)

data class FileImportPreview(
    val fileName: String,
    val kind: VaultKind,
    val fingerprint: String,
    val typeLabel: String,
    val encrypted: Boolean
)

data class HostProbeState(
    val loading: Boolean = false,
    val fingerprint: String? = null,
    val error: String? = null
)

data class HostTestState(
    val loadingHostId: String? = null,
    val pendingPinHostId: String? = null,
    val pendingPinHostName: String? = null,
    val pendingPinFingerprint: String? = null,
    val resultHostId: String? = null,
    val output: String? = null,
    val errorHostId: String? = null,
    val error: String? = null,
    val mismatchHostId: String? = null,
    val mismatchHostName: String? = null,
    val mismatchPinned: String? = null,
    val mismatchPresented: String? = null
)

data class UiState(
    val busyAction: String? = null,
    val scanningDiscovery: Boolean = false
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as SunnySshApplication
    private val container = app.container

    val settings = container.settingsStore.settings
    val tokenInfo = container.tokenManager.info
    val serverState = container.serverController.state
    val vaultItems = container.vault.itemsFlow
    val hosts = container.hosts.hostsFlow
    val connectors = container.connectors.connectorsFlow
    val audit = container.auditLog.entriesFlow
    val discoveryScan = container.discovery.scan

    private val _ui = MutableStateFlow(UiState())
    val ui = _ui.asStateFlow()

    private val _newToken = MutableStateFlow<String?>(null)
    val newToken = _newToken.asStateFlow()

    private val _generatedKey = MutableStateFlow<GeneratedKeyInfo?>(null)
    val generatedKey = _generatedKey.asStateFlow()

    private val _pendingImport = MutableStateFlow<FileImportPreview?>(null)
    val pendingImport = _pendingImport.asStateFlow()
    private var pendingImportText: String? = null

    private val _hostProbe = MutableStateFlow(HostProbeState())
    val hostProbe = _hostProbe.asStateFlow()

    private val _hostTest = MutableStateFlow(HostTestState())
    val hostTest = _hostTest.asStateFlow()

    private val _tailscaleIp = MutableStateFlow<String?>(null)
    val tailscaleIp = _tailscaleIp.asStateFlow()

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val events = _events.asSharedFlow()

    init {
        refreshTailscaleIp()
        // Discover SSH config/known_hosts hosts and candidate keys in the background;
        // nothing is imported until the user approves each item.
        scanDiscovery(announce = false)
    }

    private fun event(message: String) {
        _events.tryEmit(message)
    }

    private fun audit(endpoint: String, scope: String, result: String, status: Int = 200, detail: String = "") {
        container.auditUi(endpoint, scope, result, status, detail)
    }

    private fun launchBusy(action: String, block: suspend () -> Unit) {
        if (_ui.value.busyAction != null) return
        _ui.update { it.copy(busyAction = action) }
        viewModelScope.launch {
            try {
                block()
            } finally {
                _ui.update { it.copy(busyAction = null) }
            }
        }
    }

    // ---- Tailscale / onboarding / server ---------------------------------

    fun refreshTailscaleIp() {
        viewModelScope.launch {
            _tailscaleIp.value = withContext(Dispatchers.IO) { TailscaleAddress.find()?.hostAddress }
        }
    }

    fun completeOnboarding(startServer: Boolean) {
        container.settingsStore.setOnboardingComplete(true)
        var started = false
        if (startServer && container.tokenManager.isConfigured()) {
            started = container.startServer()
        }
        audit(
            "APP /onboarding", "onboarding", "200 completed", 200,
            "Onboarding completed; default read-only scopes; server " + if (started) "start requested" else "not started"
        )
        event(if (started) "Setup complete. Starting SunnySSH server…" else "Setup complete. Welcome to SunnySSH.")
    }

    fun restartOnboarding() {
        container.settingsStore.setOnboardingComplete(false)
        audit("APP /onboarding", "onboarding", "200 restarted", 200, "Onboarding restarted from Settings")
    }

    fun startServer() {
        if (!container.tokenManager.isConfigured()) {
            event("Generate Sunny's token first.")
            return
        }
        val ok = container.startServer()
        event(if (ok) "Starting SunnySSH API server…" else "Could not start foreground service.")
    }

    fun stopServer() {
        container.stopServer()
        event("Stopping SunnySSH API server…")
    }

    /** One tap: revokes the token and stops the server. */
    fun killSwitch() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { container.killSwitch() }
            event("Kill switch engaged: Sunny's token revoked and server stopped.")
        }
    }

    fun setPort(text: String): Boolean {
        val port = text.trim().toIntOrNull()
        if (port == null || !container.settingsStore.setApiPort(port)) {
            event("Port must be a number between 1024 and 65535.")
            return false
        }
        audit("APP /settings", "server", "200 port_changed", 200, "API port set to $port")
        container.requestServerSync()
        event("API port set to $port.")
        return true
    }

    fun setStartOnBoot(enabled: Boolean) {
        container.settingsStore.setStartOnBoot(enabled)
        audit("APP /settings", "server", "200 start_on_boot_${if (enabled) "on" else "off"}", 200, "Start on boot ${if (enabled) "enabled" else "disabled"}")
        event("Start on boot ${if (enabled) "enabled" else "disabled"}.")
    }

    // ---- Token -----------------------------------------------------------

    fun generateToken() {
        launchBusy("token") {
            try {
                val token = withContext(Dispatchers.IO) { container.tokenManager.generate() }
                _newToken.value = token
                audit("APP /token", "token", "200 generated", 200, "New Sunny bearer token generated; previous token invalidated. Plaintext shown once.")
                container.requestServerSync()
                event("New token generated. Copy it now — it will not be shown again.")
            } catch (e: Exception) {
                event("Could not generate token: ${e.message ?: "vault error"}")
            }
        }
    }

    fun revokeToken() {
        launchBusy("token") {
            withContext(Dispatchers.IO) { container.tokenManager.revoke() }
            audit("APP /token", "token", "200 revoked", 200, "Sunny bearer token revoked; all API requests will be rejected.")
            container.requestServerSync()
            event("Token revoked. Sunny's requests are now rejected.")
        }
    }

    fun clearNewToken() {
        _newToken.value = null
    }

    // ---- Scopes ----------------------------------------------------------

    fun setScope(scope: ApiScope, enabled: Boolean) {
        container.settingsStore.setScope(scope, enabled)
        audit("APP /scopes", "scopes", "200 scope_${scope.wire}_${if (enabled) "on" else "off"}", 200, "Scope ${scope.wire} ${if (enabled) "enabled" else "disabled"}")
        event("${scope.label} ${if (enabled) "enabled" else "disabled"}.")
    }

    // ---- Vault -----------------------------------------------------------

    fun addApiCredential(name: String, kind: VaultKind, value: String) {
        launchBusy("vault_add") {
            try {
                val item = withContext(Dispatchers.IO) { container.vault.addApiCredential(name, kind, value, "manual") }
                audit("APP /vault", "vault", "200 item_added", 200, "Added ${item.kind.label} '${item.name}' (${item.fingerprint})")
                event("Saved '${item.name}' to the encrypted vault.")
            } catch (e: Exception) {
                event(e.message ?: "Could not save credential.")
            }
        }
    }

    fun addSshKey(name: String, privateKey: String, passphrase: String?) {
        launchBusy("vault_add") {
            try {
                val item = withContext(Dispatchers.IO) { container.vault.addSshKey(name, privateKey, passphrase, "manual") }
                audit("APP /vault", "vault", "200 ssh_key_added", 200, "Added SSH key '${item.name}' (${item.fingerprint})")
                event("SSH key '${item.name}' saved to the encrypted vault.")
            } catch (e: Exception) {
                event(e.message ?: "Could not save SSH key.")
            }
        }
    }

    fun generateSshKey(name: String) {
        launchBusy("generate_key") {
            try {
                val (item, publicKey) = withContext(Dispatchers.IO) { container.vault.generateSshKey(name, 3072) }
                _generatedKey.value = GeneratedKeyInfo(item.name, publicKey, item.fingerprint)
                audit("APP /vault/generate", "vault", "200 ssh_key_generated", 200, "Generated RSA-3072 SSH key '${item.name}' (${item.fingerprint})")
                event("Generated SSH key '${item.name}'. Add the public key to your host.")
            } catch (e: Exception) {
                event(e.message ?: "Could not generate SSH key.")
            }
        }
    }

    fun clearGeneratedKey() {
        _generatedKey.value = null
    }

    fun deleteVaultItem(id: String) {
        val item = container.vault.find(id) ?: return
        if (container.hosts.isKeyInUse(id)) {
            event("'${item.name}' is used by an SSH host. Remove or update that host first.")
            return
        }
        if (container.connectors.isCredentialInUse(id)) {
            event("'${item.name}' is used by a connector. Remove or update that connector first.")
            return
        }
        launchBusy("vault_delete") {
            withContext(Dispatchers.IO) { container.vault.delete(id) }
            audit("APP /vault", "vault", "200 item_deleted", 200, "Deleted vault item '${item.name}' (${item.kind.wire})")
            event("Deleted '${item.name}' from the vault.")
        }
    }

    // ---- File import -----------------------------------------------------

    fun prepareFileImport(uri: Uri) {
        launchBusy("import_file") {
            try {
                val (name, text) = withContext(Dispatchers.IO) {
                    val resolver = getApplication<Application>().contentResolver
                    val fileName = queryDisplayName(uri) ?: "imported-secret"
                    val bytes = resolver.openInputStream(uri)?.use { input ->
                        val out = java.io.ByteArrayOutputStream()
                        val buf = ByteArray(4096)
                        var total = 0
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            total += n
                            if (total > 128 * 1024) throw IllegalArgumentException("File is too large (max 128 KiB).")
                            out.write(buf, 0, n)
                        }
                        out.toByteArray()
                    } ?: throw IllegalArgumentException("Could not open the selected file.")
                    if (bytes.isEmpty()) throw IllegalArgumentException("The selected file is empty.")
                    fileName to String(bytes, Charsets.UTF_8)
                }
                val trimmed = text.trim()
                if (trimmed.isEmpty()) throw IllegalArgumentException("The selected file is empty.")
                val looksPrivateKey = trimmed.contains("-----BEGIN") && trimmed.contains("PRIVATE KEY")
                if (looksPrivateKey) {
                    val inspection = SshKeyInspector.inspectPrivateKey(trimmed, null, requireUsable = false)
                    pendingImportText = trimmed
                    _pendingImport.value = FileImportPreview(
                        fileName = name,
                        kind = VaultKind.SSH_KEY,
                        fingerprint = inspection.fingerprint,
                        typeLabel = inspection.typeLabel,
                        encrypted = inspection.encrypted
                    )
                } else {
                    pendingImportText = trimmed
                    _pendingImport.value = FileImportPreview(
                        fileName = name,
                        kind = VaultKind.API_KEY,
                        fingerprint = secretFingerprint(trimmed),
                        typeLabel = "API key / token file",
                        encrypted = false
                    )
                }
            } catch (e: Exception) {
                event(e.message ?: "Could not read the selected file.")
            }
        }
    }

    fun confirmFileImport(name: String, kind: VaultKind, passphrase: String?) {
        val preview = _pendingImport.value ?: return
        val text = pendingImportText ?: run {
            event("File import expired. Choose the file again.")
            _pendingImport.value = null
            return
        }
        val effectiveKind = if (preview.kind == VaultKind.SSH_KEY) VaultKind.SSH_KEY else kind
        launchBusy("import_file") {
            try {
                val item = withContext(Dispatchers.IO) {
                    if (effectiveKind == VaultKind.SSH_KEY) {
                        container.vault.addSshKey(name, text, passphrase, "file:${preview.fileName}")
                    } else {
                        container.vault.addApiCredential(name, effectiveKind, text, "file:${preview.fileName}")
                    }
                }
                pendingImportText = null
                _pendingImport.value = null
                audit("APP /vault/import", "vault", "200 item_imported", 200, "Imported ${item.kind.label} '${item.name}' from file (${item.fingerprint})")
                event("Imported '${item.name}' into the encrypted vault.")
            } catch (e: Exception) {
                event(e.message ?: "Could not import file.")
            }
        }
    }

    fun cancelFileImport() {
        pendingImportText = null
        _pendingImport.value = null
    }

    // ---- Discovery with per-item consent ---------------------------------

    fun scanDiscovery(announce: Boolean = true) {
        if (_ui.value.scanningDiscovery) return
        _ui.update { it.copy(scanningDiscovery = true) }
        viewModelScope.launch {
            try {
                val result = withTimeoutOrNull(SCAN_TIMEOUT_MS) {
                    withContext(Dispatchers.IO) { container.discovery.scanLocations() }
                }
                if (result == null) {
                    audit("APP /discovery", "discovery", "504 scan_timeout", 504, "Discovery scan exceeded ${SCAN_TIMEOUT_MS / 1000}s; grant a smaller folder")
                    if (announce) event("Discovery scan timed out. Grant a smaller folder (for example a dedicated keys folder) and try again.")
                } else {
                    val hostCount = result.hosts.size
                    val itemCount = result.candidates.size
                    audit("APP /discovery", "discovery", "200 scan", 200, "Scanned SSH config/known_hosts and folders: $hostCount host(s), $itemCount key/credential candidate(s); nothing auto-imported")
                    if (announce) {
                        event(
                            when {
                                hostCount == 0 && itemCount == 0 -> "No importable hosts or keys found."
                                else -> "$hostCount host(s) and $itemCount key/credential item(s) found. Approve each item you want to import."
                            }
                        )
                    }
                }
            } catch (e: Exception) {
                audit("APP /discovery", "discovery", "500 scan_failed", 500, "Discovery scan failed: ${e.message ?: "error"}")
                if (announce) event("Discovery scan failed: ${e.message ?: "error"}")
            } finally {
                _ui.update { it.copy(scanningDiscovery = false) }
            }
        }
    }

    fun grantFolder(uri: Uri) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.takePersistableUriPermission(
                        uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                    container.settingsStore.addGrantedFolder(uri.toString())
                }
                audit("APP /discovery/grant", "discovery", "200 folder_granted", 200, "User granted read-only SAF folder for discovery")
                event("Folder granted. Scanning for keys and credential names…")
                scanDiscovery()
            } catch (e: Exception) {
                event("Could not keep access to that folder: ${e.message ?: "permission error"}")
            }
        }
    }

    fun forgetGrantedFolders() {
        launchBusy("discovery_forget") {
            withContext(Dispatchers.IO) { container.discovery.forgetGrantedFolders() }
            audit("APP /discovery/forget", "discovery", "200 folders_forgotten", 200, "Forgot all user-granted discovery folders")
            event("Forgot granted folders and cleared discovery results.")
        }
    }

    fun approveDiscovery(candidate: DiscoveryCandidate, passphrase: String? = null) {
        launchBusy("discovery_approve_${candidate.id}") {
            try {
                val item = withContext(Dispatchers.IO) { container.discovery.approve(candidate.id, passphrase) }
                audit("APP /discovery/approve", "vault", "200 item_imported", 200, "Approved import of discovered ${item.kind.label} '${item.name}' (${item.fingerprint})")
                event("Imported '${item.name}' after your approval.")
            } catch (e: Exception) {
                audit(
                    "APP /discovery/approve",
                    "vault",
                    "400 import_failed",
                    400,
                    "Failed import of discovered ${candidate.kind.label} '${candidate.name}': ${e.message ?: "error"}"
                )
                event(e.message ?: "Could not import discovered item.")
            }
        }
    }

    fun approveDiscoveredHost(host: DiscoveredHost, passphrase: String? = null) {
        launchBusy("discovery_host_${host.id}") {
            try {
                val result = withContext(Dispatchers.IO) { container.discovery.approveHost(host.id, passphrase) }
                val keyDetail = result.key?.let {
                    " key='${it.name}' (${it.fingerprint}) ${if (result.keyImported) "imported" else "linked existing"}"
                } ?: " no key linked"
                audit(
                    "APP /discovery/host",
                    "config",
                    "200 host_imported",
                    200,
                    "Approved discovered host '${result.host.name}' (${result.host.hostname}:${result.host.port})$keyDetail"
                )
                event("Imported host '${result.host.name}'" + if (result.keyImported) " and encrypted its SSH key." else ".")
            } catch (e: Exception) {
                audit(
                    "APP /discovery/host",
                    "config",
                    "400 host_import_failed",
                    400,
                    "Failed import of discovered host '${host.alias}': ${e.message ?: "error"}"
                )
                event(e.message ?: "Could not import discovered host.")
            }
        }
    }

    fun dismissDiscovery() {
        container.discovery.clear()
    }

    // ---- Encrypted backup ------------------------------------------------

    fun exportBackup(uri: Uri, passphrase: String) {
        launchBusy("backup_export") {
            try {
                val envelope = withContext(Dispatchers.IO) { container.vault.exportBackup(passphrase) }
                withContext(Dispatchers.IO) {
                    val out = getApplication<Application>().contentResolver.openOutputStream(uri)
                        ?: throw IllegalStateException("Could not open export destination.")
                    out.use { it.write(envelope.toByteArray(Charsets.UTF_8)) }
                }
                audit("APP /vault/backup", "vault", "200 backup_exported", 200, "Encrypted vault backup exported (passphrase-encrypted; no plaintext secrets)")
                event("Encrypted backup exported.")
            } catch (e: BackupException) {
                event(e.message ?: "Backup failed.")
            } catch (e: Exception) {
                event("Backup export failed: ${e.message ?: "I/O error"}")
            }
        }
    }

    fun importBackup(uri: Uri, passphrase: String) {
        launchBusy("backup_import") {
            try {
                val envelope = withContext(Dispatchers.IO) {
                    val resolver = getApplication<Application>().contentResolver
                    val text = resolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
                        ?: throw BackupException("Could not open the backup file.")
                    if (text.length > 4 * 1024 * 1024) throw BackupException("Backup file is too large.")
                    container.vault.importBackup(text, passphrase)
                }
                audit("APP /vault/backup/import", "vault", "200 backup_imported", 200, "Imported $envelope vault item(s) from encrypted backup")
                event("Imported $envelope item(s) from encrypted backup.")
            } catch (e: BackupException) {
                event(e.message ?: "Backup import failed.")
            } catch (e: Exception) {
                event("Backup import failed: ${e.message ?: "I/O error"}")
            }
        }
    }

    // ---- Hosts -----------------------------------------------------------

    fun saveHost(
        id: String?,
        name: String,
        hostname: String,
        port: Int,
        username: String,
        keyId: String,
        enabled: Boolean,
        readScope: Boolean,
        allowlistEnabled: Boolean,
        fullShellScope: Boolean,
        pinnedFingerprint: String
    ) {
        val existing = id?.let { container.hosts.findById(it) }
        val config = HostConfig(
            id = id ?: UUID.randomUUID().toString(),
            name = name.trim().lowercase(Locale.US),
            hostname = hostname.trim(),
            port = port,
            username = username.trim(),
            keyId = keyId,
            enabled = enabled,
            readScope = readScope,
            allowlistEnabled = allowlistEnabled,
            fullShellScope = fullShellScope,
            pinnedFingerprint = pinnedFingerprint.trim(),
            createdAtMillis = existing?.createdAtMillis ?: System.currentTimeMillis(),
            lastSuccessMillis = existing?.lastSuccessMillis
        )
        try {
            container.hosts.upsert(config)
            audit("APP /hosts", "config", "200 host_saved", 200, "Host '${config.name}' saved (${config.hostname}:${config.port}); read=${config.readScope} allowlist=${config.allowlistEnabled} full_shell=${config.fullShellScope}")
            event("Host '${config.name}' saved.")
        } catch (e: IllegalArgumentException) {
            event(e.message ?: "Could not save host.")
        }
    }

    fun deleteHost(id: String) {
        val host = container.hosts.findById(id) ?: return
        container.hosts.delete(id)
        audit("APP /hosts", "config", "200 host_deleted", 200, "Host '${host.name}' deleted")
        event("Host '${host.name}' deleted.")
    }

    fun probeHostKey(hostname: String, port: Int) {
        if (_hostProbe.value.loading) return
        if (hostname.isBlank() || port !in 1..65535) {
            _hostProbe.value = HostProbeState(error = "Enter a valid hostname and port first.")
            return
        }
        _hostProbe.value = HostProbeState(loading = true)
        viewModelScope.launch {
            try {
                val fingerprint = withContext(Dispatchers.IO) { container.sshExecutor.probeHostKey(hostname.trim(), port) }
                _hostProbe.value = HostProbeState(loading = false, fingerprint = fingerprint)
                audit("APP /hosts/probe", "config", "200 host_key_probed", 200, "Probed ${hostname.trim()}:$port host key $fingerprint")
            } catch (e: Exception) {
                _hostProbe.value = HostProbeState(loading = false, error = e.message ?: "Could not probe host key.")
            }
        }
    }

    fun clearHostProbe() {
        _hostProbe.value = HostProbeState()
    }

    fun updateHostScopes(hostId: String, readScope: Boolean, fullShellScope: Boolean) {
        val host = container.hosts.findById(hostId) ?: return
        val updated = host.copy(
            readScope = readScope,
            fullShellScope = fullShellScope,
            // Turning full shell off always restores the safe default allowlist.
            allowlistEnabled = if (!fullShellScope) true else host.allowlistEnabled
        )
        try {
            container.hosts.upsert(updated, allowIncomplete = host.username.isBlank() || host.keyId.isBlank())
            audit(
                "APP /hosts",
                "config",
                "200 host_scopes_updated",
                200,
                "Host '${host.name}' read=${updated.readScope} full_shell=${updated.fullShellScope} allowlist=${updated.allowlistEnabled}"
            )
            event("Host '${host.name}' scopes updated.")
        } catch (e: IllegalArgumentException) {
            event(e.message ?: "Could not update host scopes.")
        }
    }

    fun requestHostTest(hostId: String) {
        if (_hostTest.value.loadingHostId != null) return
        if (container.hosts.findById(hostId) == null) return
        _hostTest.value = HostTestState(loadingHostId = hostId)
        viewModelScope.launch {
            try {
                val outcome = withContext(Dispatchers.IO) { container.hostHealth.beginTest(hostId) }
                applyHostTestOutcome(outcome)
            } catch (e: Exception) {
                _hostTest.value = HostTestState(errorHostId = hostId, error = e.message ?: "Test failed.")
            }
        }
    }

    fun confirmHostPin(hostId: String, fingerprint: String) {
        if (_hostTest.value.loadingHostId != null) return
        _hostTest.value = HostTestState(loadingHostId = hostId)
        viewModelScope.launch {
            try {
                val outcome = withContext(Dispatchers.IO) { container.hostHealth.confirmPinAndTest(hostId, fingerprint) }
                applyHostTestOutcome(outcome)
            } catch (e: Exception) {
                _hostTest.value = HostTestState(errorHostId = hostId, error = e.message ?: "Could not pin host key.")
            }
        }
    }

    fun confirmHostRepin(hostId: String, presentedFingerprint: String) {
        if (_hostTest.value.loadingHostId != null) return
        _hostTest.value = HostTestState(loadingHostId = hostId)
        viewModelScope.launch {
            try {
                val outcome = withContext(Dispatchers.IO) { container.hostHealth.repinAndTest(hostId, presentedFingerprint) }
                applyHostTestOutcome(outcome)
            } catch (e: Exception) {
                _hostTest.value = HostTestState(errorHostId = hostId, error = e.message ?: "Could not re-pin host key.")
            }
        }
    }

    fun clearPendingHostPin() {
        _hostTest.update {
            it.copy(pendingPinHostId = null, pendingPinHostName = null, pendingPinFingerprint = null)
        }
    }

    private fun applyHostTestOutcome(outcome: HostTestOutcome) {
        when (outcome) {
            is HostTestOutcome.NeedsPin -> {
                _hostTest.value = HostTestState(
                    pendingPinHostId = outcome.host.id,
                    pendingPinHostName = outcome.host.name,
                    pendingPinFingerprint = outcome.fingerprint
                )
            }
            is HostTestOutcome.Success -> {
                _hostTest.value = HostTestState(resultHostId = outcome.host.id, output = outcome.output)
                event("Test passed for '${outcome.host.name}'.")
            }
            is HostTestOutcome.Mismatch -> {
                _hostTest.value = HostTestState(
                    mismatchHostId = outcome.host.id,
                    mismatchHostName = outcome.host.name,
                    mismatchPinned = outcome.pinned,
                    mismatchPresented = outcome.presented
                )
                event("HOST KEY CHANGED for '${outcome.host.name}'. Review and confirm re-pin.")
            }
            is HostTestOutcome.Failure -> {
                _hostTest.value = HostTestState(errorHostId = outcome.host.id, error = outcome.message)
                event("Test failed: ${outcome.message}")
            }
        }
    }

    // ---- Connectors ------------------------------------------------------

    fun saveConnector(
        id: String?,
        name: String,
        label: String,
        template: ConnectorTemplate,
        baseUrl: String,
        authType: AuthType,
        headerName: String,
        username: String,
        credentialId: String?,
        enabled: Boolean,
        readEnabled: Boolean,
        writeEnabled: Boolean
    ) {
        val existing = id?.let { container.connectors.findById(it) }
        val config = ConnectorConfig(
            id = id ?: UUID.randomUUID().toString(),
            name = name.trim().lowercase(Locale.US),
            label = label.trim(),
            templateId = template.id,
            baseUrl = baseUrl.trim().trimEnd('/'),
            authType = authType,
            headerName = headerName.trim(),
            username = username.trim(),
            credentialId = if (authType == AuthType.NONE) null else credentialId,
            enabled = enabled,
            readEnabled = readEnabled,
            writeEnabled = writeEnabled,
            createdAtMillis = existing?.createdAtMillis ?: System.currentTimeMillis()
        )
        try {
            container.connectors.upsert(config)
            audit("APP /connectors", "config", "200 connector_saved", 200, "Connector '${config.name}' saved (${config.templateId}, auth=${config.authType.wire}); read=${config.readEnabled} write=${config.writeEnabled}")
            event("Connector '${config.name}' saved.")
        } catch (e: IllegalArgumentException) {
            event(e.message ?: "Could not save connector.")
        }
    }

    fun deleteConnector(id: String) {
        val connector = container.connectors.findById(id) ?: return
        container.connectors.delete(id)
        audit("APP /connectors", "config", "200 connector_deleted", 200, "Connector '${connector.name}' deleted")
        event("Connector '${connector.name}' deleted.")
    }

    // ---- Audit export ----------------------------------------------------

    fun exportAudit(uri: Uri) {
        launchBusy("audit_export") {
            try {
                val json = withContext(Dispatchers.IO) { container.auditLog.exportJson() }
                withContext(Dispatchers.IO) {
                    val out = getApplication<Application>().contentResolver.openOutputStream(uri)
                        ?: throw IllegalStateException("Could not open export destination.")
                    out.use { it.write(json.toByteArray(Charsets.UTF_8)) }
                }
                audit("APP /audit/export", "audit", "200 exported", 200, "Audit log exported as JSON (${container.auditLog.count()} entries)")
                event("Audit log exported.")
            } catch (e: Exception) {
                event("Audit export failed: ${e.message ?: "I/O error"}")
            }
        }
    }

    fun auditFileName(): String {
        val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(java.util.Date())
        return "sunnyssh-audit-$stamp.json"
    }

    fun backupFileName(): String {
        val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(java.util.Date())
        return "sunnyssh-vault-backup-$stamp.json"
    }

    companion object {
        private const val SCAN_TIMEOUT_MS = 25_000L
    }

    private fun queryDisplayName(uri: Uri): String? {
        return try {
            getApplication<Application>().contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        } catch (_: Exception) {
            null
        }
    }
}

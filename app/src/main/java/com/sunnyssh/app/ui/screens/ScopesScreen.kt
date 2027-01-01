package com.sunnyssh.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import com.sunnyssh.app.core.ApiScope
import com.sunnyssh.app.core.AppSettings
import com.sunnyssh.app.core.HostConfig
import com.sunnyssh.app.core.SshCommandPolicy
import com.sunnyssh.app.core.VaultItem
import com.sunnyssh.app.core.VaultKind
import com.sunnyssh.app.ui.HostProbeState
import com.sunnyssh.app.ui.MainViewModel
import com.sunnyssh.app.ui.UiState
import com.sunnyssh.app.ui.components.ActionButton
import com.sunnyssh.app.ui.components.Banner
import com.sunnyssh.app.ui.components.MonoText
import com.sunnyssh.app.ui.components.Pill
import com.sunnyssh.app.ui.components.SunnyCard
import com.sunnyssh.app.ui.theme.SunnyColors
import java.util.UUID

@Composable
fun ScopesScreen(
    viewModel: MainViewModel,
    settings: AppSettings,
    hosts: List<HostConfig>,
    vaultItems: List<VaultItem>,
    hostProbe: HostProbeState,
    ui: UiState
) {
    var showHostEditor by remember { mutableStateOf(false) }
    var editingHost by remember { mutableStateOf<HostConfig?>(null) }
    var deleteHostTarget by remember { mutableStateOf<HostConfig?>(null) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Column {
            Text("Scopes", style = MaterialTheme.typography.headlineSmall, color = SunnyColors.Text)
            Text("Read-only by default. Every action is opt-in, per endpoint and per resource.", style = MaterialTheme.typography.bodySmall, color = SunnyColors.Muted)
        }

        SunnyCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("API endpoint scopes", style = MaterialTheme.typography.titleMedium, color = SunnyColors.Text)
                    Text("Global gate for Sunny's API. ${settings.activeScopeCount} of ${ApiScope.entries.size} enabled.", style = MaterialTheme.typography.bodySmall, color = SunnyColors.Muted)
                }
                Pill("${settings.activeScopeCount} ON", SunnyColors.Cyan)
            }
            Spacer(Modifier.height(8.dp))
            ApiScope.entries.forEachIndexed { index, scope ->
                if (index > 0) Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.Top, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Pill(if (scope.readOnly) "READ-ONLY" else "ACTION", if (scope.readOnly) SunnyColors.Green else SunnyColors.Amber)
                            Spacer(Modifier.width(6.dp))
                            Text(scope.label, style = MaterialTheme.typography.titleSmall, color = SunnyColors.Text)
                        }
                        Spacer(Modifier.height(2.dp))
                        MonoText(scope.endpoint, size = 11, color = SunnyColors.Cyan)
                        Spacer(Modifier.height(2.dp))
                        Text(scope.description, style = MaterialTheme.typography.bodySmall, color = SunnyColors.TextDim)
                    }
                    Spacer(Modifier.width(8.dp))
                    Switch(checked = settings.isScopeEnabled(scope), onCheckedChange = { viewModel.setScope(scope, it) })
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "Action scopes (ssh.exec, api.call) are OFF by default. Even when ON, each host/connector must also allow the action. Kill switch + token auth always protect the server.",
                style = MaterialTheme.typography.bodySmall, color = SunnyColors.Muted
            )
        }

        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.weight(1f)) {
                Text("SSH hosts", style = MaterialTheme.typography.titleMedium, color = SunnyColors.Text)
                Text("Host keys are pinned. Keys stay in the vault; Sunny never sees them.", style = MaterialTheme.typography.bodySmall, color = SunnyColors.Muted)
            }
            ActionButton("Add host", { editingHost = null; viewModel.clearHostProbe(); showHostEditor = true }, color = SunnyColors.Cyan, leading = Icons.Default.Add)
        }

        if (hosts.isEmpty()) {
            SunnyCard {
                Text("No SSH hosts yet", style = MaterialTheme.typography.titleMedium, color = SunnyColors.Text)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Add a machine (ThinkCentre, ThinkPad, Termux, a VPS…) with its hostname, username, a vault SSH key and a pinned host-key fingerprint. " +
                        "Read-only allowlisted commands are ON by default; full shell is a separate opt-in.",
                    style = MaterialTheme.typography.bodySmall, color = SunnyColors.TextDim
                )
                Spacer(Modifier.height(10.dp))
                ActionButton("Add your first host", { editingHost = null; viewModel.clearHostProbe(); showHostEditor = true }, color = SunnyColors.Cyan, leading = Icons.Default.Add, modifier = Modifier.fillMaxWidth())
            }
        } else {
            hosts.forEach { host ->
                HostCard(host, vaultItems, onEdit = {
                    viewModel.clearHostProbe()
                    editingHost = host
                    showHostEditor = true
                }, onDelete = { deleteHostTarget = host })
            }
        }

        SunnyCard(color = SunnyColors.BgElevated) {
            Text("Safe read allowlist (default)", style = MaterialTheme.typography.titleSmall, color = SunnyColors.Text, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            MonoText(SshCommandPolicy.allowlistedCommands().joinToString("  ·  "), size = 11, color = SunnyColors.Green)
            Spacer(Modifier.height(4.dp))
            Text(
                "Allowlist commands are exact (whitespace-normalized) and cannot contain shell metacharacters, paths or extra arguments. " +
                    "Full shell requires turning BOTH the command allowlist off and the full-shell opt-in on for that host.",
                style = MaterialTheme.typography.bodySmall, color = SunnyColors.Muted
            )
        }
        Spacer(Modifier.height(8.dp))
    }

    if (showHostEditor) {
        HostEditorDialog(
            initial = editingHost,
            vaultItems = vaultItems,
            hostProbe = hostProbe,
            onDismiss = { showHostEditor = false; viewModel.clearHostProbe() },
            onProbe = { hostname, port -> viewModel.probeHostKey(hostname, port) },
            onSave = { id, name, hostname, port, username, keyId, enabled, readScope, allowlistEnabled, fullShellScope, pinned ->
                viewModel.saveHost(id, name, hostname, port, username, keyId, enabled, readScope, allowlistEnabled, fullShellScope, pinned)
                showHostEditor = false
                viewModel.clearHostProbe()
            }
        )
    }

    deleteHostTarget?.let { host ->
        AlertDialog(
            onDismissRequest = { deleteHostTarget = null },
            containerColor = SunnyColors.SurfaceHigh,
            title = { Text("Delete host '${host.name}'?", color = SunnyColors.Red, fontWeight = FontWeight.Bold) },
            text = { Text("Sunny will no longer be able to reach this host. The vault SSH key is kept until you delete it separately.", style = MaterialTheme.typography.bodyMedium, color = SunnyColors.TextDim) },
            confirmButton = { TextButton(onClick = { viewModel.deleteHost(host.id); deleteHostTarget = null }) { Text("DELETE", color = SunnyColors.Red, fontWeight = FontWeight.Bold) } },
            dismissButton = { TextButton(onClick = { deleteHostTarget = null }) { Text("Cancel", color = SunnyColors.Muted) } }
        )
    }
}

@Composable
private fun HostCard(host: HostConfig, vaultItems: List<VaultItem>, onEdit: () -> Unit, onDelete: () -> Unit) {
    val key = vaultItems.firstOrNull { it.id == host.keyId }
    SunnyCard(padding = androidx.compose.foundation.layout.PaddingValues(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                MonoText(host.name, size = 15, weight = FontWeight.Bold)
                Text("${host.username}@${host.hostname}:${host.port}", style = MaterialTheme.typography.bodySmall, color = SunnyColors.TextDim, maxLines = 1)
            }
            if (!host.enabled) Pill("OFF", SunnyColors.Muted)
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Pill(if (host.readScope) "READ ON" else "READ OFF", if (host.readScope) SunnyColors.Green else SunnyColors.Muted)
            Pill(if (host.allowlistEnabled) "ALLOWLIST" else "ALLOWLIST OFF", if (host.allowlistEnabled) SunnyColors.Green else SunnyColors.Amber)
            if (host.fullShellScope) Pill("FULL SHELL ON", if (host.allowlistEnabled) SunnyColors.Amber else SunnyColors.Red)
        }
        Spacer(Modifier.height(8.dp))
        Text("Key: ${key?.name ?: "MISSING"} ${key?.fingerprint ?: ""}", style = MaterialTheme.typography.bodySmall, color = if (key != null) SunnyColors.TextDim else SunnyColors.Red)
        Spacer(Modifier.height(2.dp))
        MonoText("Host key: ${host.pinnedFingerprint}", size = 10, color = SunnyColors.Muted, maxLines = 2)
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            ActionButton("Edit", onEdit, outlined = true, color = SunnyColors.Cyan, modifier = Modifier.weight(1f))
            ActionButton("Delete", onDelete, outlined = true, color = SunnyColors.Red, leading = Icons.Default.Delete, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun HostEditorDialog(
    initial: HostConfig?,
    vaultItems: List<VaultItem>,
    hostProbe: HostProbeState,
    onDismiss: () -> Unit,
    onProbe: (String, Int) -> Unit,
    onSave: (String?, String, String, Int, String, String, Boolean, Boolean, Boolean, Boolean, String) -> Unit
) {
    var name by remember(initial) { mutableStateOf(initial?.name ?: "") }
    var hostname by remember(initial) { mutableStateOf(initial?.hostname ?: "") }
    var portText by remember(initial) { mutableStateOf((initial?.port ?: 22).toString()) }
    var username by remember(initial) { mutableStateOf(initial?.username ?: "") }
    var keyId by remember(initial) { mutableStateOf(initial?.keyId ?: "") }
    var pinned by remember(initial) { mutableStateOf(initial?.pinnedFingerprint ?: "") }
    var enabled by remember(initial) { mutableStateOf(initial?.enabled ?: true) }
    var readScope by remember(initial) { mutableStateOf(initial?.readScope ?: true) }
    var allowlistEnabled by remember(initial) { mutableStateOf(initial?.allowlistEnabled ?: true) }
    var fullShellScope by remember(initial) { mutableStateOf(initial?.fullShellScope ?: false) }
    var error by remember { mutableStateOf<String?>(null) }

    val sshKeys = vaultItems.filter { it.kind == VaultKind.SSH_KEY }

    LaunchedEffect(hostProbe.fingerprint) {
        val fp = hostProbe.fingerprint
        if (!fp.isNullOrBlank()) {
            pinned = fp
            error = null
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SunnyColors.SurfaceHigh,
        title = { Text(if (initial == null) "Add SSH host" else "Edit SSH host", color = SunnyColors.Text, fontWeight = FontWeight.Bold) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = name, onValueChange = { name = it.lowercase().filter { ch -> ch.isLetterOrDigit() || ch == '-' || ch == '_' }.take(32); error = null },
                    label = { Text("Host name used in API path (lowercase slug)") },
                    singleLine = true, enabled = initial == null, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = hostname, onValueChange = { hostname = it.take(253); error = null },
                        label = { Text("Hostname or IP") },
                        singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(2f)
                    )
                    OutlinedTextField(
                        value = portText, onValueChange = { portText = it.filter { ch -> ch.isDigit() }.take(5); error = null },
                        label = { Text("Port") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = username, onValueChange = { username = it.take(64); error = null },
                    label = { Text("SSH username") },
                    singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                Text("SSH key from vault", style = MaterialTheme.typography.bodySmall, color = SunnyColors.Muted)
                Spacer(Modifier.height(4.dp))
                if (sshKeys.isEmpty()) {
                    Banner(text = "No SSH keys in the vault. Generate or add one in Vault first.", color = SunnyColors.Amber, background = SunnyColors.WarningBg, icon = Icons.Default.Warning)
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (key in sshKeys) {
                            val selected = keyId == key.id
                            Surface(
                                onClick = { keyId = key.id; error = null },
                                shape = RoundedCornerShape(12.dp),
                                color = if (selected) SunnyColors.Cyan.copy(alpha = 0.12f) else SunnyColors.BgElevated,
                                border = BorderStroke(1.dp, if (selected) SunnyColors.Cyan.copy(alpha = 0.6f) else SunnyColors.Border),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Text(key.name, style = MaterialTheme.typography.bodyMedium, color = SunnyColors.Text, fontWeight = FontWeight.SemiBold)
                                    MonoText(key.fingerprint, size = 10, color = SunnyColors.Muted, maxLines = 1)
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text("Pinned host key (SHA256 fingerprint)", style = MaterialTheme.typography.bodySmall, color = SunnyColors.Muted)
                Spacer(Modifier.height(4.dp))
                OutlinedTextField(
                    value = pinned, onValueChange = { pinned = it.trim().take(120); error = null },
                    label = { Text("SHA256:…") },
                    singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ActionButton(
                        text = if (hostProbe.loading) "Probing…" else "Probe & pin host key",
                        onClick = { onProbe(hostname, portText.toIntOrNull() ?: 0) },
                        enabled = !hostProbe.loading && hostname.isNotBlank(),
                        outlined = true,
                        color = SunnyColors.Cyan,
                        leading = Icons.Default.Refresh
                    )
                    if (hostProbe.loading) CircularProgressIndicator(color = SunnyColors.Cyan, strokeWidth = 2.dp, modifier = Modifier.width(18.dp).height(18.dp))
                }
                hostProbe.error?.let {
                    Spacer(Modifier.height(4.dp))
                    Text(it, style = MaterialTheme.typography.bodySmall, color = SunnyColors.Red)
                }
                if (!hostProbe.fingerprint.isNullOrBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text("Probed host key and pinned it above. Verify it matches your host if you can.", style = MaterialTheme.typography.bodySmall, color = SunnyColors.Green)
                }
                Spacer(Modifier.height(12.dp))
                EditorToggle("Enabled", "Master switch for this host.", enabled) { enabled = it }
                EditorToggle("Read scope (allowlisted safe commands)", "On by default. Required for allowlisted commands when full shell is off.", readScope) { readScope = it }
                EditorToggle("Full shell opt-in", "Allows arbitrary non-interactive commands ONLY when the command allowlist is also turned off.", fullShellScope) { checked ->
                    fullShellScope = checked
                    if (!checked) allowlistEnabled = true
                    error = null
                }
                EditorToggle(
                    title = "Command allowlist",
                    subtitle = if (fullShellScope) "Turn this OFF to permit arbitrary commands with full shell." else "On by default. Turn on full shell opt-in first to disable it.",
                    checked = allowlistEnabled,
                    enabled = fullShellScope,
                    onChange = { allowlistEnabled = it; error = null }
                )
                if (!allowlistEnabled && fullShellScope) {
                    Spacer(Modifier.height(4.dp))
                    Text("FULL SHELL ENABLED: Sunny can run arbitrary commands on this host. Only enable this if you trust Sunny completely.", style = MaterialTheme.typography.bodySmall, color = SunnyColors.Red)
                }
                if (allowlistEnabled && fullShellScope) {
                    Spacer(Modifier.height(4.dp))
                    Text("Allowlist is still ON, so only safe read commands are allowed. Turn the allowlist off above to allow arbitrary commands.", style = MaterialTheme.typography.bodySmall, color = SunnyColors.Amber)
                }
                error?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, style = MaterialTheme.typography.bodySmall, color = SunnyColors.Red)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val port = portText.toIntOrNull() ?: 0
                val candidate = HostConfig(
                    id = initial?.id ?: UUID.randomUUID().toString(),
                    name = name.trim(),
                    hostname = hostname.trim(),
                    port = port,
                    username = username.trim(),
                    keyId = keyId,
                    enabled = enabled,
                    readScope = readScope,
                    allowlistEnabled = allowlistEnabled,
                    fullShellScope = fullShellScope,
                    pinnedFingerprint = pinned.trim(),
                    createdAtMillis = initial?.createdAtMillis ?: System.currentTimeMillis()
                )
                val validation = candidate.validate()
                if (validation != null) {
                    error = validation
                } else {
                    onSave(initial?.id, candidate.name, candidate.hostname, candidate.port, candidate.username, candidate.keyId, enabled, readScope, allowlistEnabled, fullShellScope, candidate.pinnedFingerprint)
                }
            }) { Text("SAVE HOST", color = SunnyColors.Cyan, fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = SunnyColors.Muted) } }
    )
}

@Composable
private fun EditorToggle(title: String, subtitle: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = if (enabled) SunnyColors.Text else SunnyColors.TextDim)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = SunnyColors.Muted)
        }
        Spacer(Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

package com.sunnyssh.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sunnyssh.app.core.AuthType
import com.sunnyssh.app.core.ConnectorConfig
import com.sunnyssh.app.core.ConnectorTemplate
import com.sunnyssh.app.core.VaultItem
import com.sunnyssh.app.core.VaultKind
import com.sunnyssh.app.core.isValidHttpBaseUrl
import com.sunnyssh.app.core.isValidSlug
import com.sunnyssh.app.core.slugify
import com.sunnyssh.app.integration.ConnectorTemplates
import com.sunnyssh.app.ui.MainViewModel
import com.sunnyssh.app.ui.UiState
import com.sunnyssh.app.ui.components.ActionButton
import com.sunnyssh.app.ui.components.Banner
import com.sunnyssh.app.ui.components.MonoText
import com.sunnyssh.app.ui.components.Pill
import com.sunnyssh.app.ui.components.SunnyCard
import com.sunnyssh.app.ui.theme.SunnyColors

@Composable
fun ConnectorsScreen(
    viewModel: MainViewModel,
    connectors: List<ConnectorConfig>,
    vaultItems: List<VaultItem>,
    ui: UiState
) {
    var showEditor by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<ConnectorConfig?>(null) }
    var deleteTarget by remember { mutableStateOf<ConnectorConfig?>(null) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Connectors", style = MaterialTheme.typography.headlineSmall, color = SunnyColors.Text)
                Text("APIs Sunny can call with vault-injected credentials.", style = MaterialTheme.typography.bodySmall, color = SunnyColors.Muted)
            }
            ActionButton("Add", { editing = null; showEditor = true }, color = SunnyColors.Purple, leading = Icons.Default.Add)
        }

        SunnyCard(color = SunnyColors.InfoBg, borderColor = SunnyColors.Purple.copy(alpha = 0.35f)) {
            Text("How connector calls work", style = MaterialTheme.typography.titleSmall, color = SunnyColors.Purple, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text(
                "Sunny sends only method, path and body. SunnySSH validates the path, injects the credential from the vault, forwards the request and returns the upstream response. " +
                    "Read methods (GET, HEAD) are on by default; write methods (POST, PUT, PATCH, DELETE) are opt-in per connector. Redirects are not followed.",
                style = MaterialTheme.typography.bodySmall, color = SunnyColors.TextDim
            )
        }

        if (connectors.isEmpty()) {
            SunnyCard {
                Text("No connectors yet", style = MaterialTheme.typography.titleMedium, color = SunnyColors.Text)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Start with a generic HTTP API or a built-in template: Home Assistant, GitHub, OctoPrint, Radarr, Sonarr or ntfy. " +
                        "You choose the base URL and the vault credential.",
                    style = MaterialTheme.typography.bodySmall, color = SunnyColors.TextDim
                )
                Spacer(Modifier.height(10.dp))
                ActionButton("Add your first connector", { editing = null; showEditor = true }, color = SunnyColors.Purple, leading = Icons.Default.Add, modifier = Modifier.fillMaxWidth())
            }
        } else {
            connectors.forEach { c ->
                ConnectorCard(
                    connector = c,
                    credentialName = c.credentialId?.let { id -> vaultItems.firstOrNull { it.id == id }?.name },
                    onEdit = { editing = c; showEditor = true },
                    onDelete = { deleteTarget = c }
                )
            }
        }
        Spacer(Modifier.height(8.dp))
    }

    if (showEditor) {
        ConnectorEditorDialog(
            initial = editing,
            vaultItems = vaultItems,
            onDismiss = { showEditor = false },
            onSave = { template, name, label, baseUrl, authType, headerName, username, credentialId, enabled, readEnabled, writeEnabled ->
                viewModel.saveConnector(
                    id = editing?.id,
                    name = name,
                    label = label,
                    template = template,
                    baseUrl = baseUrl,
                    authType = authType,
                    headerName = headerName,
                    username = username,
                    credentialId = credentialId,
                    enabled = enabled,
                    readEnabled = readEnabled,
                    writeEnabled = writeEnabled
                )
                showEditor = false
            }
        )
    }

    deleteTarget?.let { c ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            containerColor = SunnyColors.SurfaceHigh,
            title = { Text("Delete connector '${c.name}'?", color = SunnyColors.Red, fontWeight = FontWeight.Bold) },
            text = { Text("Sunny will no longer be able to call this connector. The vault credential stays in the vault until you delete it.", style = MaterialTheme.typography.bodyMedium, color = SunnyColors.TextDim) },
            confirmButton = { TextButton(onClick = { viewModel.deleteConnector(c.id); deleteTarget = null }) { Text("DELETE", color = SunnyColors.Red, fontWeight = FontWeight.Bold) } },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Cancel", color = SunnyColors.Muted) } }
        )
    }
}

@Composable
private fun ConnectorCard(connector: ConnectorConfig, credentialName: String?, onEdit: () -> Unit, onDelete: () -> Unit) {
    SunnyCard(padding = androidx.compose.foundation.layout.PaddingValues(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(connector.label, style = MaterialTheme.typography.titleMedium, color = SunnyColors.Text, fontWeight = FontWeight.Bold)
                MonoText("${connector.name} · ${ConnectorTemplates.byId(connector.templateId).name}", size = 11, color = SunnyColors.Muted, maxLines = 1)
            }
            if (!connector.enabled) Pill("OFF", SunnyColors.Muted)
        }
        Spacer(Modifier.height(8.dp))
        MonoText(connector.baseUrl, size = 12, color = SunnyColors.Cyan, maxLines = 2)
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Pill(connector.authType.label.uppercase(), SunnyColors.Purple)
            if (connector.authType != AuthType.NONE) {
                Pill(credentialName?.let { "KEY: $it" } ?: "CREDENTIAL MISSING", if (credentialName != null) SunnyColors.Green else SunnyColors.Red)
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Pill(if (connector.readEnabled) "READ ON" else "READ OFF", if (connector.readEnabled) SunnyColors.Green else SunnyColors.Muted)
            Pill(if (connector.writeEnabled) "WRITE ON" else "READ-ONLY", if (connector.writeEnabled) SunnyColors.Amber else SunnyColors.Muted)
        }
        if (connector.authType == AuthType.HEADER) {
            Spacer(Modifier.height(4.dp))
            Text("Injects header: ${connector.headerName}", style = MaterialTheme.typography.bodySmall, color = SunnyColors.Muted)
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            ActionButton("Edit", onEdit, outlined = true, color = SunnyColors.Cyan, modifier = Modifier.weight(1f))
            ActionButton("Delete", onDelete, outlined = true, color = SunnyColors.Red, leading = Icons.Default.Delete, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun ConnectorEditorDialog(
    initial: ConnectorConfig?,
    vaultItems: List<VaultItem>,
    onDismiss: () -> Unit,
    onSave: (
        template: ConnectorTemplate, name: String, label: String, baseUrl: String, authType: AuthType,
        headerName: String, username: String, credentialId: String?, enabled: Boolean, readEnabled: Boolean, writeEnabled: Boolean
    ) -> Unit
) {
    val startTemplate = remember(initial) { ConnectorTemplates.byId(initial?.templateId ?: "generic") }
    var template by remember(initial) { mutableStateOf(startTemplate) }
    var name by remember(initial) { mutableStateOf(initial?.name ?: "") }
    var label by remember(initial) { mutableStateOf(initial?.label ?: "") }
    var baseUrl by remember(initial) { mutableStateOf(initial?.baseUrl ?: "") }
    var authType by remember(initial) { mutableStateOf(initial?.authType ?: startTemplate.authType) }
    var headerName by remember(initial) { mutableStateOf(initial?.headerName ?: startTemplate.defaultHeaderName) }
    var username by remember(initial) { mutableStateOf(initial?.username ?: "") }
    var credentialId by remember(initial) { mutableStateOf(initial?.credentialId) }
    var enabled by remember(initial) { mutableStateOf(initial?.enabled ?: true) }
    var readEnabled by remember(initial) { mutableStateOf(initial?.readEnabled ?: true) }
    var writeEnabled by remember(initial) { mutableStateOf(initial?.writeEnabled ?: false) }
    var error by remember { mutableStateOf<String?>(null) }

    val credentials = vaultItems.filter { it.kind == VaultKind.API_KEY || it.kind == VaultKind.TOKEN || it.kind == VaultKind.PASSWORD }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SunnyColors.SurfaceHigh,
        title = { Text(if (initial == null) "Add connector" else "Edit connector", color = SunnyColors.Text, fontWeight = FontWeight.Bold) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text("Template", style = MaterialTheme.typography.bodySmall, color = SunnyColors.Muted)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                    for (t in ConnectorTemplates.all) {
                        SelectChip(t.name, template.id == t.id) {
                            template = t
                            label = t.name
                            baseUrl = t.defaultBaseUrl
                            authType = t.authType
                            headerName = t.defaultHeaderName
                            credentialId = null
                            error = null
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(template.description, style = MaterialTheme.typography.bodySmall, color = SunnyColors.TextDim)
                Spacer(Modifier.height(10.dp))

                OutlinedTextField(
                    value = name, onValueChange = { name = it.lowercase().filter { ch -> ch.isLetterOrDigit() || ch == '-' || ch == '_' }.take(32); error = null },
                    label = { Text("Name used in API path (lowercase slug)") },
                    singleLine = true, enabled = initial == null, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = label, onValueChange = { label = it.take(60); error = null },
                    label = { Text("Display label") },
                    singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = baseUrl, onValueChange = { baseUrl = it.take(300); error = null },
                    label = { Text("Base URL (e.g. https://api.example.com/v1)") },
                    singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))

                Text("Authentication", style = MaterialTheme.typography.bodySmall, color = SunnyColors.Muted)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                    for (type in AuthType.entries) {
                        SelectChip(type.label, authType == type) { authType = type; error = null }
                    }
                }
                if (authType == AuthType.HEADER) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = headerName, onValueChange = { headerName = it.take(48); error = null },
                        label = { Text("Header name (e.g. X-Api-Key)") },
                        singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()
                    )
                }
                if (authType == AuthType.BASIC) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = username, onValueChange = { username = it.take(120); error = null },
                        label = { Text("Basic auth username") },
                        singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()
                    )
                }
                if (authType != AuthType.NONE) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (authType == AuthType.BASIC) "Password from vault" else "Credential from vault",
                        style = MaterialTheme.typography.bodySmall, color = SunnyColors.Muted
                    )
                    Spacer(Modifier.height(4.dp))
                    if (credentials.isEmpty()) {
                        Banner(
                            text = "Add an API key, token or password in the Vault first, then choose it here.",
                            color = SunnyColors.Amber, background = SunnyColors.WarningBg, icon = Icons.Default.Warning
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (cred in credentials) {
                                val selected = credentialId == cred.id
                                Surface(
                                    onClick = { credentialId = cred.id; error = null },
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (selected) SunnyColors.Purple.copy(alpha = 0.14f) else SunnyColors.BgElevated,
                                    border = BorderStroke(1.dp, if (selected) SunnyColors.Purple.copy(alpha = 0.6f) else SunnyColors.Border),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(10.dp)) {
                                        Text(cred.name, style = MaterialTheme.typography.bodyMedium, color = SunnyColors.Text, fontWeight = FontWeight.SemiBold)
                                        MonoText("${cred.kind.label} · ${cred.fingerprint}", size = 10, color = SunnyColors.Muted, maxLines = 1)
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                EditorToggle("Enabled", "Master switch for this connector.", enabled) { enabled = it }
                EditorToggle("Read scope (GET, HEAD)", "Read-only calls. On by default.", readEnabled) { readEnabled = it }
                EditorToggle("Write scope (POST, PUT, PATCH, DELETE)", "Opt-in. Allows changing data in the remote service.", writeEnabled) { writeEnabled = it; error = null }
                if (writeEnabled) {
                    Spacer(Modifier.height(4.dp))
                    Text("Write scope is ON: Sunny can send state-changing requests through this connector.", style = MaterialTheme.typography.bodySmall, color = SunnyColors.Amber)
                }
                error?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, style = MaterialTheme.typography.bodySmall, color = SunnyColors.Red)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val candidate = ConnectorConfig(
                    id = initial?.id ?: "new",
                    name = name.trim(),
                    label = label.trim(),
                    templateId = template.id,
                    baseUrl = baseUrl.trim().trimEnd('/'),
                    authType = authType,
                    headerName = headerName.trim(),
                    username = username.trim(),
                    credentialId = if (authType == AuthType.NONE) null else credentialId,
                    enabled = enabled,
                    readEnabled = readEnabled,
                    writeEnabled = writeEnabled
                )
                val validation = candidate.validate()
                if (validation != null) {
                    error = validation
                } else {
                    onSave(template, candidate.name, candidate.label, candidate.baseUrl, candidate.authType, candidate.headerName, candidate.username, candidate.credentialId, enabled, readEnabled, writeEnabled)
                }
            }) { Text("SAVE CONNECTOR", color = SunnyColors.Purple, fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = SunnyColors.Muted) } }
    )
}

@Composable
private fun EditorToggle(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = SunnyColors.Text)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = SunnyColors.Muted)
        }
        Spacer(Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun SelectChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = if (selected) SunnyColors.Purple.copy(alpha = 0.18f) else SunnyColors.Surface,
        border = BorderStroke(1.dp, if (selected) SunnyColors.Purple.copy(alpha = 0.6f) else SunnyColors.Border)
    ) {
        Text(
            label,
            color = if (selected) SunnyColors.Purple else SunnyColors.TextDim,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp)
        )
    }
}

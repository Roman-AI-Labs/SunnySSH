package com.sunnyssh.app.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.sunnyssh.app.core.DiscoveryScanResult
import com.sunnyssh.app.core.VaultItem
import com.sunnyssh.app.core.VaultKind
import com.sunnyssh.app.integration.SshKeyInspector
import com.sunnyssh.app.ui.FileImportPreview
import com.sunnyssh.app.ui.Format
import com.sunnyssh.app.ui.MainViewModel
import com.sunnyssh.app.ui.UiState
import com.sunnyssh.app.ui.components.ActionButton
import com.sunnyssh.app.ui.components.DiscoveryPanel
import com.sunnyssh.app.ui.components.MonoText
import com.sunnyssh.app.ui.components.Pill
import com.sunnyssh.app.ui.components.SunnyCard
import com.sunnyssh.app.ui.theme.SunnyColors

@Composable
fun VaultScreen(
    viewModel: MainViewModel,
    items: List<VaultItem>,
    pendingImport: FileImportPreview?,
    discoveryScan: DiscoveryScanResult,
    ui: UiState
) {
    var showAdd by remember { mutableStateOf(false) }
    var showGenerate by remember { mutableStateOf(false) }
    var showBackup by remember { mutableStateOf(false) }
    var showDiscovery by rememberSaveable { mutableStateOf(false) }
    var deleteItem by remember { mutableStateOf<VaultItem?>(null) }
    var publicKeyItem by remember { mutableStateOf<VaultItem?>(null) }
    var backupPassphrase by remember { mutableStateOf("") }

    val fileImportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.prepareFileImport(uri)
    }
    val backupExportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) viewModel.exportBackup(uri, backupPassphrase)
        backupPassphrase = ""
    }
    val backupImportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.importBackup(uri, backupPassphrase)
        backupPassphrase = ""
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Column {
            Text("Vault", style = MaterialTheme.typography.headlineSmall, color = SunnyColors.Text)
            Text("Secrets encrypted with Android Keystore. Never shown again after entry, never returned by the API.", style = MaterialTheme.typography.bodySmall, color = SunnyColors.Muted)
        }

        SunnyCard {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                ActionButton("Add key", { showAdd = true }, color = SunnyColors.Amber, leading = Icons.Default.Add, modifier = Modifier.weight(1f))
                ActionButton("Generate SSH", { showGenerate = true }, outlined = true, color = SunnyColors.Cyan, modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                ActionButton("Import file", { fileImportLauncher.launch(arrayOf("*/*")) }, outlined = true, color = SunnyColors.Cyan, modifier = Modifier.weight(1f))
                ActionButton(if (showDiscovery) "Hide discovery" else "Discover keys", { showDiscovery = !showDiscovery }, outlined = true, color = SunnyColors.Purple, modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
            ActionButton("Encrypted backup / restore", { showBackup = true }, outlined = true, color = SunnyColors.Green, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            Text(
                "Backups are encrypted with your passphrase (PBKDF2 + AES-256-GCM). There is no plaintext export.",
                style = MaterialTheme.typography.bodySmall, color = SunnyColors.Muted
            )
        }

        if (showDiscovery) {
            SunnyCard(borderColor = SunnyColors.Purple.copy(alpha = 0.4f)) {
                Text("Key discovery", style = MaterialTheme.typography.titleMedium, color = SunnyColors.Purple, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                DiscoveryPanel(viewModel, discoveryScan, ui.scanningDiscovery)
            }
        }

        if (items.isEmpty()) {
            SunnyCard {
                Text("Your vault is empty", style = MaterialTheme.typography.titleMedium, color = SunnyColors.Text)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Add SSH keys, API keys, tokens or passwords. You can paste them, generate a new SSH keypair on-device, import a file, or approve items found by discovery.",
                    style = MaterialTheme.typography.bodySmall, color = SunnyColors.TextDim
                )
            }
        } else {
            items.forEach { item ->
                VaultItemCard(
                    item = item,
                    onShowPublicKey = { publicKeyItem = item },
                    onDelete = { deleteItem = item }
                )
            }
        }
        Spacer(Modifier.height(8.dp))
    }

    if (showAdd) {
        AddCredentialDialog(
            onDismiss = { showAdd = false },
            onSave = { kind, name, secret, passphrase ->
                if (kind == VaultKind.SSH_KEY) viewModel.addSshKey(name, secret, passphrase) else viewModel.addApiCredential(name, kind, secret)
                showAdd = false
            }
        )
    }

    if (showGenerate) {
        GenerateKeyDialog(
            onDismiss = { showGenerate = false },
            onGenerate = { name ->
                viewModel.generateSshKey(name)
                showGenerate = false
            }
        )
    }

    if (showBackup) {
        BackupDialog(
            onDismiss = { showBackup = false },
            onExport = { passphrase ->
                backupPassphrase = passphrase
                showBackup = false
                backupExportLauncher.launch(viewModel.backupFileName())
            },
            onImport = { passphrase ->
                backupPassphrase = passphrase
                showBackup = false
                backupImportLauncher.launch(arrayOf("application/json", "*/*"))
            }
        )
    }

    pendingImport?.let { preview ->
        FileImportDialog(
            preview = preview,
            onDismiss = { viewModel.cancelFileImport() },
            onConfirm = { name, kind, passphrase ->
                viewModel.confirmFileImport(name, kind, passphrase)
            }
        )
    }

    publicKeyItem?.let { item ->
        val pub = item.publicKey
        AlertDialog(
            onDismissRequest = { publicKeyItem = null },
            containerColor = SunnyColors.SurfaceHigh,
            title = { Text("Public key · ${item.name}", color = SunnyColors.Text, fontWeight = FontWeight.Bold) },
            text = {
                Column {
                    Text("This public key is safe to install on hosts (for example in ~/.ssh/authorized_keys). The private key stays encrypted in the vault.", style = MaterialTheme.typography.bodySmall, color = SunnyColors.TextDim)
                    Spacer(Modifier.height(10.dp))
                    if (pub.isNullOrBlank()) {
                        Text("No public key was available for this key.", style = MaterialTheme.typography.bodySmall, color = SunnyColors.Muted)
                    } else {
                        Surface(shape = RoundedCornerShape(12.dp), color = SunnyColors.Bg, border = BorderStroke(1.dp, SunnyColors.Border), modifier = Modifier.fillMaxWidth()) {
                            SelectionContainer { MonoText(pub, size = 11, color = SunnyColors.Amber, modifier = Modifier.padding(12.dp)) }
                        }
                        Spacer(Modifier.height(8.dp))
                        MonoText(item.fingerprint, size = 11, color = SunnyColors.Muted)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (!pub.isNullOrBlank()) {
                        val clipboard = viewModel.getApplication<android.app.Application>().getSystemService(android.content.ClipboardManager::class.java)
                        clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("SunnySSH public key", pub))
                    }
                    publicKeyItem = null
                }) { Text("Copy public key", color = SunnyColors.Amber, fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { publicKeyItem = null }) { Text("Close", color = SunnyColors.Muted) } }
        )
    }

    deleteItem?.let { item ->
        AlertDialog(
            onDismissRequest = { deleteItem = null },
            containerColor = SunnyColors.SurfaceHigh,
            title = { Text("Delete '${item.name}'?", color = SunnyColors.Red, fontWeight = FontWeight.Bold) },
            text = { Text("This removes the encrypted secret from the vault. Hosts or connectors using it must be updated first. This cannot be undone.", style = MaterialTheme.typography.bodyMedium, color = SunnyColors.TextDim) },
            confirmButton = {
                TextButton(onClick = { viewModel.deleteVaultItem(item.id); deleteItem = null }) { Text("DELETE", color = SunnyColors.Red, fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { deleteItem = null }) { Text("Cancel", color = SunnyColors.Muted) } }
        )
    }
}

@Composable
private fun VaultItemCard(item: VaultItem, onShowPublicKey: () -> Unit, onDelete: () -> Unit) {
    SunnyCard(padding = androidx.compose.foundation.layout.PaddingValues(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Pill(
                when (item.kind) {
                    VaultKind.SSH_KEY -> "SSH KEY"
                    VaultKind.API_KEY -> "API KEY"
                    VaultKind.TOKEN -> "TOKEN"
                    VaultKind.PASSWORD -> "PASSWORD"
                },
                if (item.kind == VaultKind.SSH_KEY) SunnyColors.Cyan else SunnyColors.Purple
            )
            Spacer(Modifier.width(8.dp))
            MonoText(item.name, size = 15, weight = FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 1)
            if (item.hasPassphrase) {
                Spacer(Modifier.width(6.dp))
                Pill("PASSPHRASE", SunnyColors.Amber)
            }
        }
        Spacer(Modifier.height(6.dp))
        MonoText(item.fingerprint, size = 12, color = SunnyColors.Amber, maxLines = 2)
        Spacer(Modifier.height(4.dp))
        Text(
            "source ${item.source} · added ${Format.dateTime(item.createdAtMillis)}",
            style = MaterialTheme.typography.bodySmall, color = SunnyColors.Muted
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (item.kind == VaultKind.SSH_KEY) {
                ActionButton("Public key", onShowPublicKey, outlined = true, color = SunnyColors.Cyan, modifier = Modifier.weight(1f))
            }
            ActionButton("Delete", onDelete, outlined = true, color = SunnyColors.Red, leading = Icons.Default.Delete, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun AddCredentialDialog(
    onDismiss: () -> Unit,
    onSave: (VaultKind, String, String, String?) -> Unit
) {
    var kind by remember { mutableStateOf(VaultKind.API_KEY) }
    var name by remember { mutableStateOf("") }
    var secret by remember { mutableStateOf("") }
    var passphrase by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SunnyColors.SurfaceHigh,
        title = { Text("Add a secret", color = SunnyColors.Text, fontWeight = FontWeight.Bold) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text("Choose the type", style = MaterialTheme.typography.bodySmall, color = SunnyColors.Muted)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    for (k in listOf(VaultKind.API_KEY, VaultKind.TOKEN, VaultKind.PASSWORD, VaultKind.SSH_KEY)) {
                        SelectPill(
                            label = when (k) {
                                VaultKind.SSH_KEY -> "SSH key"
                                VaultKind.API_KEY -> "API key"
                                VaultKind.TOKEN -> "Token"
                                VaultKind.PASSWORD -> "Password"
                            },
                            selected = kind == k,
                            onClick = { kind = k; error = null }
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = name, onValueChange = { name = it.take(80) },
                    label = { Text("Name (e.g. thinkcentre-key, github-token)") },
                    singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = secret, onValueChange = { secret = it.take(65536); error = null },
                    label = { Text(if (kind == VaultKind.SSH_KEY) "Paste private key (OpenSSH / PEM)" else "Secret value (never shown again)") },
                    singleLine = kind != VaultKind.SSH_KEY,
                    minLines = if (kind == VaultKind.SSH_KEY) 4 else 1,
                    maxLines = if (kind == VaultKind.SSH_KEY) 8 else 1,
                    visualTransformation = if (kind == VaultKind.SSH_KEY) androidx.compose.ui.text.input.VisualTransformation.None else PasswordVisualTransformation(),
                    shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()
                )
                if (kind == VaultKind.SSH_KEY) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = passphrase, onValueChange = { passphrase = it.take(512); error = null },
                        label = { Text("Key passphrase (if encrypted)") },
                        singleLine = true, visualTransformation = PasswordVisualTransformation(),
                        shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()
                    )
                }
                error?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, style = MaterialTheme.typography.bodySmall, color = SunnyColors.Red)
                }
                Spacer(Modifier.height(6.dp))
                Text("The value is encrypted immediately and cannot be viewed again.", style = MaterialTheme.typography.bodySmall, color = SunnyColors.Muted)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (name.isBlank()) { error = "Name is required."; return@TextButton }
                if (secret.isBlank()) { error = "Secret value is required."; return@TextButton }
                if (kind == VaultKind.SSH_KEY) {
                    val result = runCatching { SshKeyInspector.inspectPrivateKey(secret, passphrase.takeIf { it.isNotEmpty() }, requireUsable = true) }
                    if (result.isFailure) {
                        error = result.exceptionOrNull()?.message ?: "Invalid SSH private key."
                        return@TextButton
                    }
                }
                onSave(kind, name.trim(), secret, passphrase.takeIf { it.isNotEmpty() })
            }) { Text("SAVE TO VAULT", color = SunnyColors.Amber, fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = SunnyColors.Muted) } }
    )
}

@Composable
private fun GenerateKeyDialog(onDismiss: () -> Unit, onGenerate: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SunnyColors.SurfaceHigh,
        icon = { Icon(Icons.Default.Lock, contentDescription = null, tint = SunnyColors.Cyan) },
        title = { Text("Generate SSH keypair", color = SunnyColors.Text, fontWeight = FontWeight.Bold) },
        text = {
            Column {
                Text("SunnySSH generates an RSA-3072 keypair on this device. The private key goes straight into the encrypted vault; only the public key is shown for you to install on hosts.", style = MaterialTheme.typography.bodySmall, color = SunnyColors.TextDim)
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = name, onValueChange = { name = it.take(80) },
                    label = { Text("Key name (e.g. thinkcentre-2027)") },
                    singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { if (name.isNotBlank()) onGenerate(name.trim()) }) { Text("GENERATE", color = SunnyColors.Cyan, fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = SunnyColors.Muted) } }
    )
}

@Composable
private fun FileImportDialog(
    preview: FileImportPreview,
    onDismiss: () -> Unit,
    onConfirm: (String, VaultKind, String?) -> Unit
) {
    var name by remember(preview) { mutableStateOf(preview.fileName.substringBeforeLast('.').ifBlank { "imported-secret" }.take(60)) }
    var kind by remember(preview) { mutableStateOf(preview.kind) }
    var passphrase by remember(preview) { mutableStateOf("") }
    val isSsh = preview.kind == VaultKind.SSH_KEY
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SunnyColors.SurfaceHigh,
        title = { Text("Import file", color = SunnyColors.Text, fontWeight = FontWeight.Bold) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(preview.typeLabel, style = MaterialTheme.typography.titleSmall, color = SunnyColors.Text)
                Text("from ${preview.fileName}", style = MaterialTheme.typography.bodySmall, color = SunnyColors.Muted)
                Spacer(Modifier.height(4.dp))
                MonoText(preview.fingerprint, size = 12, color = SunnyColors.Amber)
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(value = name, onValueChange = { name = it.take(80) }, label = { Text("Vault name") }, singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
                if (!isSsh) {
                    Spacer(Modifier.height(8.dp))
                    Text("Type", style = MaterialTheme.typography.bodySmall, color = SunnyColors.Muted)
                    Spacer(Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (k in listOf(VaultKind.API_KEY, VaultKind.TOKEN, VaultKind.PASSWORD)) {
                            SelectPill(
                                label = when (k) {
                                    VaultKind.API_KEY -> "API key"
                                    VaultKind.TOKEN -> "Token"
                                    else -> "Password"
                                },
                                selected = kind == k,
                                onClick = { kind = k }
                            )
                        }
                    }
                } else if (preview.encrypted) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = passphrase, onValueChange = { passphrase = it.take(512) },
                        label = { Text("Key passphrase (required)") },
                        singleLine = true, visualTransformation = PasswordVisualTransformation(),
                        shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text("The file content is never displayed; it is stored encrypted after you confirm.", style = MaterialTheme.typography.bodySmall, color = SunnyColors.Muted)
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(name.trim(), kind, passphrase.takeIf { it.isNotEmpty() }) }, enabled = name.isNotBlank()) {
                Text("IMPORT TO VAULT", color = SunnyColors.Green, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = SunnyColors.Muted) } }
    )
}

@Composable
private fun BackupDialog(onDismiss: () -> Unit, onExport: (String) -> Unit, onImport: (String) -> Unit) {
    var passphrase by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SunnyColors.SurfaceHigh,
        title = { Text("Encrypted backup", color = SunnyColors.Text, fontWeight = FontWeight.Bold) },
        text = {
            Column {
                Text("Export all vault items into a passphrase-encrypted backup, or restore one. The backup contains no plaintext secrets.", style = MaterialTheme.typography.bodySmall, color = SunnyColors.TextDim)
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = passphrase, onValueChange = { passphrase = it.take(256); error = null },
                    label = { Text("Backup passphrase (min 8 characters)") },
                    singleLine = true, visualTransformation = PasswordVisualTransformation(),
                    shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = confirm, onValueChange = { confirm = it.take(256); error = null },
                    label = { Text("Confirm passphrase (for export)") },
                    singleLine = true, visualTransformation = PasswordVisualTransformation(),
                    shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()
                )
                error?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, style = MaterialTheme.typography.bodySmall, color = SunnyColors.Red)
                }
                Spacer(Modifier.height(8.dp))
                Text("Use a unique passphrase you can remember. If you lose it, the backup cannot be recovered.", style = MaterialTheme.typography.bodySmall, color = SunnyColors.Muted)
            }
        },
        confirmButton = {
            Row {
                TextButton(onClick = {
                    if (passphrase.length < 8) { error = "Passphrase must be at least 8 characters."; return@TextButton }
                    onImport(passphrase)
                }, enabled = passphrase.length >= 8) { Text("RESTORE", color = SunnyColors.Cyan, fontWeight = FontWeight.Bold) }
                TextButton(onClick = {
                    if (passphrase.length < 8) { error = "Passphrase must be at least 8 characters."; return@TextButton }
                    if (passphrase != confirm) { error = "Passphrases do not match."; return@TextButton }
                    onExport(passphrase)
                }, enabled = passphrase.length >= 8) { Text("EXPORT", color = SunnyColors.Green, fontWeight = FontWeight.Bold) }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = SunnyColors.Muted) } }
    )
}

@Composable
private fun SelectPill(label: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = if (selected) SunnyColors.Amber.copy(alpha = 0.18f) else SunnyColors.Surface,
        border = BorderStroke(1.dp, if (selected) SunnyColors.Amber.copy(alpha = 0.6f) else SunnyColors.Border)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)) {
            if (selected) {
                Icon(Icons.Default.Check, contentDescription = null, tint = SunnyColors.Amber, modifier = Modifier.width(14.dp).height(14.dp))
                Spacer(Modifier.width(4.dp))
            }
            Text(label, color = if (selected) SunnyColors.Amber else SunnyColors.TextDim, style = MaterialTheme.typography.labelMedium, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
        }
    }
}

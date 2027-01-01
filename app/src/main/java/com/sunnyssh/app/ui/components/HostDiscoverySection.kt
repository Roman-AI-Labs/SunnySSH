package com.sunnyssh.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.sunnyssh.app.core.DiscoveredHost
import com.sunnyssh.app.core.DiscoveryScanResult
import com.sunnyssh.app.ui.MainViewModel
import com.sunnyssh.app.ui.theme.SunnyColors

/**
 * Consent-based SSH host discovery list. Hosts come from SSH config and
 * known_hosts; metadata only, and every host requires its own approval tap.
 * There is intentionally no import-all action.
 */
@Composable
fun HostDiscoverySection(
    viewModel: MainViewModel,
    scan: DiscoveryScanResult,
    scanning: Boolean,
    showHeader: Boolean = true,
    showScanButton: Boolean = false
) {
    var passphraseHost by remember { mutableStateOf<DiscoveredHost?>(null) }
    var passphrase by remember { mutableStateOf("") }

    Column(modifier = Modifier.fillMaxWidth()) {
        if (showHeader) {
            Text(
                "Found on this device",
                style = MaterialTheme.typography.titleMedium,
                color = SunnyColors.Cyan,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(4.dp))
        }
        Text(
            "SSH config and known_hosts entries are listed with alias, address, user and key reference only. " +
                "Secret key contents are never shown. Each host needs your explicit approval — there is no import-all.",
            style = MaterialTheme.typography.bodySmall,
            color = SunnyColors.TextDim
        )
        if (showScanButton) {
            Spacer(Modifier.height(8.dp))
            ActionButton(
                text = if (scanning) "Scanning…" else "Scan SSH config & known_hosts",
                onClick = { viewModel.scanDiscovery() },
                enabled = !scanning,
                color = SunnyColors.Cyan,
                leading = Icons.Default.Refresh,
                modifier = Modifier.fillMaxWidth()
            )
        }
        Spacer(Modifier.height(8.dp))
        if (scan.hosts.isEmpty()) {
            Text(
                "No SSH hosts found yet. SunnySSH scans Termux ~/.ssh/config and known_hosts when readable, its drop folder, and folders you grant.",
                style = MaterialTheme.typography.bodySmall,
                color = SunnyColors.Muted
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (host in scan.hosts) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = SunnyColors.BgElevated,
                        border = BorderStroke(1.dp, SunnyColors.Border),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Pill("HOST", SunnyColors.Cyan)
                                Spacer(Modifier.width(8.dp))
                                MonoText(
                                    host.alias,
                                    size = 14,
                                    weight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1
                                )
                                if (host.fromKnownHosts) {
                                    Spacer(Modifier.width(6.dp))
                                    Pill("KNOWN_HOSTS", SunnyColors.Muted)
                                }
                                if (host.keyEncrypted) {
                                    Spacer(Modifier.width(6.dp))
                                    Pill("PASSPHRASE", SunnyColors.Amber)
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            val userLabel = host.username.ifBlank { "user not set" }
                            Text(
                                "$userLabel@${host.hostname}:${host.port}",
                                style = MaterialTheme.typography.bodySmall,
                                color = SunnyColors.TextDim
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                "Key file: ${host.identityFile ?: "not specified in SSH config"}",
                                style = MaterialTheme.typography.bodySmall,
                                color = SunnyColors.Muted
                            )
                            host.keyFingerprint?.let { fingerprint ->
                                Spacer(Modifier.height(2.dp))
                                MonoText(
                                    "Key fingerprint: $fingerprint",
                                    size = 11,
                                    color = SunnyColors.Amber,
                                    maxLines = 2
                                )
                            }
                            Spacer(Modifier.height(2.dp))
                            Text(
                                "from ${host.source}" + (if (host.sourceFile.isNotBlank()) " · ${host.sourceFile}" else ""),
                                style = MaterialTheme.typography.bodySmall,
                                color = SunnyColors.Muted
                            )
                            host.note?.let { note ->
                                Spacer(Modifier.height(3.dp))
                                Text(note, style = MaterialTheme.typography.bodySmall, color = SunnyColors.Amber)
                            }
                            Spacer(Modifier.height(8.dp))
                            val hasMatchedKey = host.keyCandidateId != null
                            ActionButton(
                                text = when {
                                    hasMatchedKey && host.keyEncrypted -> "Approve host & key…"
                                    hasMatchedKey -> "Approve host & key"
                                    else -> "Approve host"
                                },
                                onClick = {
                                    if (hasMatchedKey && host.keyEncrypted) {
                                        passphrase = ""
                                        passphraseHost = host
                                    } else {
                                        viewModel.approveDiscoveredHost(host, null)
                                    }
                                },
                                color = SunnyColors.Green,
                                contentColor = Color(0xFF00291B),
                                leading = Icons.Default.Check,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
        }
    }

    passphraseHost?.let { host ->
        AlertDialog(
            onDismissRequest = { passphraseHost = null; passphrase = "" },
            containerColor = SunnyColors.SurfaceHigh,
            icon = { Icon(Icons.Default.Lock, contentDescription = null, tint = SunnyColors.Amber) },
            title = { Text("Passphrase for ${host.alias}", color = SunnyColors.Text, fontWeight = FontWeight.Bold) },
            text = {
                Column {
                    Text(
                        "The key file referenced by this host is passphrase-protected. The passphrase is stored encrypted with the key in the vault and is never shown again.",
                        style = MaterialTheme.typography.bodySmall,
                        color = SunnyColors.TextDim
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = passphrase,
                        onValueChange = { passphrase = it.take(512) },
                        label = { Text("Key passphrase") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val chosen = passphraseHost
                    passphraseHost = null
                    if (chosen != null) viewModel.approveDiscoveredHost(chosen, passphrase.ifEmpty { null })
                    passphrase = ""
                }) { Text("APPROVE HOST & KEY", color = SunnyColors.Green, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { passphraseHost = null; passphrase = "" }) { Text("Cancel", color = SunnyColors.Muted) }
            }
        )
    }
}

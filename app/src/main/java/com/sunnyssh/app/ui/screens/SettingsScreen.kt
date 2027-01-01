package com.sunnyssh.app.ui.screens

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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.sunnyssh.app.core.AppSettings
import com.sunnyssh.app.core.ServerPhase
import com.sunnyssh.app.core.ServerState
import com.sunnyssh.app.core.TokenInfo
import com.sunnyssh.app.core.VaultItem
import com.sunnyssh.app.ui.Format
import com.sunnyssh.app.ui.MainViewModel
import com.sunnyssh.app.ui.components.ActionButton
import com.sunnyssh.app.ui.components.Banner
import com.sunnyssh.app.ui.components.KeyValueRow
import com.sunnyssh.app.ui.components.MonoText
import com.sunnyssh.app.ui.components.Pill
import com.sunnyssh.app.ui.components.SectionHeader
import com.sunnyssh.app.ui.components.SunnyCard
import com.sunnyssh.app.ui.theme.SunnyColors

@Composable
fun SettingsScreen(
    viewModel: MainViewModel,
    settings: AppSettings,
    tokenInfo: TokenInfo,
    serverState: ServerState,
    tailscaleIp: String?,
    vaultItems: List<VaultItem>,
    onOpenAudit: () -> Unit
) {
    var showRegenerateConfirm by remember { mutableStateOf(false) }
    var showRevokeConfirm by remember { mutableStateOf(false) }
    var portText by rememberSaveable(settings.apiPort) { mutableStateOf(settings.apiPort.toString()) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Column {
            Text("Settings", style = MaterialTheme.typography.headlineSmall, color = SunnyColors.Text)
            Text("Server, token, audit and privacy.", style = MaterialTheme.typography.bodySmall, color = SunnyColors.Muted)
        }

        SunnyCard {
            SectionHeader("API server") {
                val color = when (serverState.phase) {
                    ServerPhase.RUNNING -> SunnyColors.Green
                    ServerPhase.WAITING_FOR_TAILSCALE -> SunnyColors.Amber
                    ServerPhase.ERROR -> SunnyColors.Red
                    ServerPhase.STOPPED -> SunnyColors.Muted
                }
                Pill(serverState.phase.name.replace('_', ' '), color)
            }
            Spacer(Modifier.height(10.dp))
            when (serverState.phase) {
                ServerPhase.RUNNING -> {
                    KeyValueRow("Listen URL", serverState.url ?: "http://${serverState.tailscaleIp}:${serverState.port}", mono = true, valueColor = SunnyColors.Green)
                    KeyValueRow("Tailscale IP", serverState.tailscaleIp ?: "—", mono = true)
                    KeyValueRow("Port", serverState.port.toString(), mono = true)
                }
                ServerPhase.WAITING_FOR_TAILSCALE -> Text("Waiting for a Tailscale 100.x address. Never binds 0.0.0.0, Wi-Fi, LAN or loopback.", style = MaterialTheme.typography.bodySmall, color = SunnyColors.Amber)
                ServerPhase.ERROR -> Text(serverState.error ?: "Server error", style = MaterialTheme.typography.bodySmall, color = SunnyColors.Red)
                ServerPhase.STOPPED -> Text("API server is stopped.", style = MaterialTheme.typography.bodySmall, color = SunnyColors.TextDim)
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                if (serverState.phase == ServerPhase.STOPPED) {
                    ActionButton(
                        text = "Start server",
                        onClick = { viewModel.startServer() },
                        enabled = tokenInfo.configured,
                        color = SunnyColors.Green,
                        contentColor = Color(0xFF00291B),
                        leading = Icons.Default.PlayArrow,
                        modifier = Modifier.weight(1f)
                    )
                } else {
                    ActionButton("Stop server", { viewModel.stopServer() }, outlined = true, color = SunnyColors.Red, modifier = Modifier.weight(1f))
                }
                ActionButton("Refresh IP", { viewModel.refreshTailscaleIp() }, outlined = true, color = SunnyColors.Cyan, leading = Icons.Default.Refresh, modifier = Modifier.weight(1f))
            }
            if (tailscaleIp != null && serverState.phase != ServerPhase.RUNNING) {
                Spacer(Modifier.height(6.dp))
                Text("Detected Tailscale IP: $tailscaleIp", style = MaterialTheme.typography.bodySmall, color = SunnyColors.Muted)
            }
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = portText,
                    onValueChange = { portText = it.filter { ch -> ch.isDigit() }.take(5) },
                    label = { Text("API port (1024–65535)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f)
                )
                ActionButton("Save port", { viewModel.setPort(portText) }, outlined = true, color = SunnyColors.Cyan)
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Start on boot", style = MaterialTheme.typography.titleSmall, color = SunnyColors.Text)
                    Text("Restart the foreground service after reboot (open the app once after installing).", style = MaterialTheme.typography.bodySmall, color = SunnyColors.Muted)
                }
                Spacer(Modifier.width(8.dp))
                Switch(checked = settings.startOnBoot, onCheckedChange = { viewModel.setStartOnBoot(it) })
            }
            Spacer(Modifier.height(4.dp))
            Text(
                "Binds ONLY to this phone's Tailscale 100.x address (100.64.0.0/10). The foreground notification keeps the server alive and includes Stop server and Kill switch actions.",
                style = MaterialTheme.typography.bodySmall, color = SunnyColors.Muted
            )
        }

        SunnyCard {
            SectionHeader("Access token") {
                Pill(if (tokenInfo.configured) "CONFIGURED" else "NOT GENERATED", if (tokenInfo.configured) SunnyColors.Green else SunnyColors.Amber)
            }
            Spacer(Modifier.height(10.dp))
            if (tokenInfo.configured) {
                MonoText(tokenInfo.masked, color = SunnyColors.Text, size = 16, weight = FontWeight.Bold)
                if (tokenInfo.createdAtMillis > 0) {
                    Spacer(Modifier.height(3.dp))
                    Text("Generated ${Format.dateTime(tokenInfo.createdAtMillis)}", style = MaterialTheme.typography.bodySmall, color = SunnyColors.Muted)
                }
            } else {
                Text("No Sunny token exists yet. Generate one so Sunny can authenticate; the server will not start without it.", style = MaterialTheme.typography.bodySmall, color = SunnyColors.TextDim)
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "The full token is shown once in a one-time dialog. Only its SHA-256 hash is stored, encrypted in the Keystore vault. Revoking or regenerating invalidates the old token immediately.",
                style = MaterialTheme.typography.bodySmall, color = SunnyColors.Muted
            )
            Spacer(Modifier.height(10.dp))
            if (tokenInfo.configured) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    ActionButton("Regenerate", { showRegenerateConfirm = true }, color = SunnyColors.Amber, modifier = Modifier.weight(1f))
                    ActionButton("Revoke token", { showRevokeConfirm = true }, outlined = true, color = SunnyColors.Red, modifier = Modifier.weight(1f))
                }
            } else {
                ActionButton("Generate Sunny token", { viewModel.generateToken() }, color = SunnyColors.Amber, leading = Icons.Default.Lock, modifier = Modifier.fillMaxWidth())
            }
        }

        SunnyCard {
            SectionHeader("Audit & onboarding")
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                ActionButton("Open audit log", onOpenAudit, outlined = true, color = SunnyColors.Cyan, modifier = Modifier.weight(1f))
                ActionButton("Run onboarding again", { viewModel.restartOnboarding() }, outlined = true, color = SunnyColors.Amber, modifier = Modifier.weight(1f))
            }
        }

        SunnyCard {
            SectionHeader("Privacy & data handling")
            Spacer(Modifier.height(6.dp))
            PrivacyLine("No analytics, trackers, ads or crash-reporting SDKs.")
            PrivacyLine("No data leaves this device except requests you configure: SSH to your hosts and HTTP calls to your connectors. Sunny's API runs only on your Tailscale interface.")
            PrivacyLine("Secrets are encrypted at rest with Android Keystore (AES-256-GCM). Secret values are never shown again after entry, never logged, never returned by any API endpoint, and never exported in plaintext.")
            PrivacyLine("Encrypted backups use your passphrase (PBKDF2-HMAC-SHA256 + AES-256-GCM); losing the passphrase makes the backup unrecoverable.")
            PrivacyLine("Audit log stays in app-private storage and contains no secrets or request bodies. Export is user-initiated.")
            PrivacyLine("Vault items: ${vaultItems.size}. Uninstalling the app or clearing app data destroys the Keystore-encrypted vault unless you exported an encrypted backup.")
        }

        SunnyCard {
            SectionHeader("Permissions & about")
            KeyValueRow("App", "SunnySSH 2.0.0")
            KeyValueRow("Publisher", "Roman AI Labs")
            KeyValueRow("API binding", "Tailscale 100.64.0.0/10 only")
            KeyValueRow("Auth", "Bearer token · SHA-256 hash at rest")
            KeyValueRow("Vault", "AES-256-GCM · Android Keystore")
            KeyValueRow("Limits", "64 KiB body · 60 req/min · 20 SSH/min · 30 API/min")
            Spacer(Modifier.height(8.dp))
            Text(
                "Permissions: Internet + network state (Tailscale API, SSH, connectors), notifications (foreground service), foreground service (keep API alive), receive boot completed (optional start on boot). " +
                    "No storage, contacts, location, camera, microphone or accessibility permissions. File access uses Android's system document picker only.",
                style = MaterialTheme.typography.bodySmall, color = SunnyColors.Muted
            )
            Spacer(Modifier.height(6.dp))
            Text("See README.md for the Sunny API reference, security model and privacy summary.", style = MaterialTheme.typography.bodySmall, color = SunnyColors.Muted)
        }
        Spacer(Modifier.height(8.dp))
    }

    if (showRegenerateConfirm) {
        AlertDialog(
            onDismissRequest = { showRegenerateConfirm = false },
            containerColor = SunnyColors.SurfaceHigh,
            title = { Text("Regenerate Sunny's token?", color = SunnyColors.Amber, fontWeight = FontWeight.Bold) },
            text = { Text("The current token stops working immediately. The new token is shown once in the next dialog; update Sunny's configuration right away.", style = MaterialTheme.typography.bodyMedium, color = SunnyColors.TextDim) },
            confirmButton = { TextButton(onClick = { showRegenerateConfirm = false; viewModel.generateToken() }) { Text("REGENERATE", color = SunnyColors.Amber, fontWeight = FontWeight.Bold) } },
            dismissButton = { TextButton(onClick = { showRegenerateConfirm = false }) { Text("Cancel", color = SunnyColors.Muted) } }
        )
    }

    if (showRevokeConfirm) {
        AlertDialog(
            onDismissRequest = { showRevokeConfirm = false },
            containerColor = SunnyColors.SurfaceHigh,
            title = { Text("Revoke Sunny's token?", color = SunnyColors.Red, fontWeight = FontWeight.Bold) },
            text = { Text("Sunny loses API access immediately. Every request using the old token will be rejected, and the server stops listening until you generate a new token.", style = MaterialTheme.typography.bodyMedium, color = SunnyColors.TextDim) },
            confirmButton = { TextButton(onClick = { showRevokeConfirm = false; viewModel.revokeToken() }) { Text("REVOKE TOKEN", color = SunnyColors.Red, fontWeight = FontWeight.Bold) } },
            dismissButton = { TextButton(onClick = { showRevokeConfirm = false }) { Text("Cancel", color = SunnyColors.Muted) } }
        )
    }
}

@Composable
private fun PrivacyLine(text: String) {
    Row(verticalAlignment = Alignment.Top, modifier = Modifier.padding(vertical = 3.dp)) {
        Text("•", color = SunnyColors.Green, fontWeight = FontWeight.Bold)
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = SunnyColors.TextDim)
    }
}

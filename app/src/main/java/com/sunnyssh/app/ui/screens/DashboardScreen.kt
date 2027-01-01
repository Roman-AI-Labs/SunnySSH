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
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sunnyssh.app.core.AppSettings
import com.sunnyssh.app.core.AuditEntry
import com.sunnyssh.app.core.ConnectorConfig
import com.sunnyssh.app.core.HostConfig
import com.sunnyssh.app.core.ServerPhase
import com.sunnyssh.app.core.ServerState
import com.sunnyssh.app.core.TokenInfo
import com.sunnyssh.app.core.VaultItem
import com.sunnyssh.app.ui.Format
import com.sunnyssh.app.ui.MainViewModel
import com.sunnyssh.app.ui.UiState
import com.sunnyssh.app.ui.components.ActionButton
import com.sunnyssh.app.ui.components.Banner
import com.sunnyssh.app.ui.components.MonoText
import com.sunnyssh.app.ui.components.OutlineBox
import com.sunnyssh.app.ui.components.Pill
import com.sunnyssh.app.ui.components.SectionHeader
import com.sunnyssh.app.ui.components.StatusDot
import com.sunnyssh.app.ui.components.SunnyCard
import com.sunnyssh.app.ui.theme.SunnyColors

@Composable
fun DashboardScreen(
    viewModel: MainViewModel,
    settings: AppSettings,
    serverState: ServerState,
    tokenInfo: TokenInfo,
    vaultItems: List<VaultItem>,
    hosts: List<HostConfig>,
    connectors: List<ConnectorConfig>,
    audit: List<AuditEntry>,
    ui: UiState,
    onOpenAudit: () -> Unit,
    onNavigate: (Int) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Column {
            Text("Dashboard", style = MaterialTheme.typography.headlineSmall, color = SunnyColors.Text)
            Text("One gateway. Every app and machine. Nothing exposed.", style = MaterialTheme.typography.bodySmall, color = SunnyColors.Muted)
        }

        if (!tokenInfo.configured) {
            SunnyCard(color = SunnyColors.WarningBg, borderColor = SunnyColors.Amber.copy(alpha = 0.45f)) {
                Text("Sunny has no token yet", style = MaterialTheme.typography.titleMedium, color = SunnyColors.Amber)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Generate a revocable token in Settings and share it with Sunny. The server will not start without one.",
                    style = MaterialTheme.typography.bodySmall, color = SunnyColors.TextDim
                )
                Spacer(Modifier.height(10.dp))
                ActionButton("Open Settings", { onNavigate(4) }, outlined = true, color = SunnyColors.Amber)
            }
        }

        ServerCard(viewModel, settings, serverState, tokenInfo)

        SunnyCard(color = SunnyColors.DangerBg, borderColor = SunnyColors.Red.copy(alpha = 0.45f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Kill switch", style = MaterialTheme.typography.titleMedium, color = SunnyColors.Red, fontWeight = FontWeight.Bold)
                    Text(
                        "One tap revokes Sunny's token and stops the server. She cannot reconnect until you generate a new token.",
                        style = MaterialTheme.typography.bodySmall, color = SunnyColors.TextDim
                    )
                }
                Spacer(Modifier.width(8.dp))
                Pill("ONE TAP", SunnyColors.Red)
            }
            Spacer(Modifier.height(12.dp))
            ActionButton(
                text = "KILL SWITCH · REVOKE TOKEN & STOP SERVER",
                onClick = { viewModel.killSwitch() },
                enabled = ui.busyAction == null,
                color = SunnyColors.Red,
                contentColor = Color(0xFF2A0505),
                leading = Icons.Default.Warning,
                modifier = Modifier.fillMaxWidth()
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            StatCard("VAULT", vaultItems.size.toString(), "items encrypted", SunnyColors.Amber, Modifier.weight(1f)) { onNavigate(1) }
            StatCard("HOSTS", hosts.size.toString(), "SSH targets", SunnyColors.Cyan, Modifier.weight(1f)) { onNavigate(3) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            StatCard("CONNECTORS", connectors.size.toString(), "HTTP services", SunnyColors.Purple, Modifier.weight(1f)) { onNavigate(2) }
            StatCard("AUDIT", audit.size.toString(), "events logged", SunnyColors.Green, Modifier.weight(1f)) { onOpenAudit() }
        }

        SunnyCard {
            SectionHeader("SSH hosts") {
                TextButton(onClick = { onNavigate(3) }) { Text("Manage", color = SunnyColors.Cyan, style = MaterialTheme.typography.labelMedium) }
            }
            Spacer(Modifier.height(4.dp))
            if (hosts.isEmpty()) {
                Text(
                    "No SSH hosts yet. Add ThinkCentre, ThinkPad, Termux or any server, pin its host key and keep keys in the vault.",
                    style = MaterialTheme.typography.bodySmall, color = SunnyColors.TextDim
                )
                Spacer(Modifier.height(10.dp))
                ActionButton("Set up a host", { onNavigate(3) }, outlined = true, color = SunnyColors.Cyan)
            } else {
                hosts.take(4).forEachIndexed { index, host ->
                    if (index > 0) Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.weight(1f)) {
                            MonoText(host.name, size = 14, weight = FontWeight.Bold)
                            Text("${host.username}@${host.hostname}:${host.port}", style = MaterialTheme.typography.bodySmall, color = SunnyColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Spacer(Modifier.width(8.dp))
                        if (!host.enabled) Pill("OFF", SunnyColors.Muted)
                        if (host.allowlistEnabled) Pill("ALLOWLIST", SunnyColors.Green)
                        if (!host.allowlistEnabled && host.fullShellScope) Pill("FULL SHELL", SunnyColors.Red)
                    }
                }
            }
        }

        SunnyCard {
            SectionHeader("Connectors") {
                TextButton(onClick = { onNavigate(2) }) { Text("Manage", color = SunnyColors.Purple, style = MaterialTheme.typography.labelMedium) }
            }
            Spacer(Modifier.height(4.dp))
            if (connectors.isEmpty()) {
                Text(
                    "No connectors yet. Add a generic HTTP API or a built-in template like Home Assistant, GitHub, OctoPrint, Radarr, Sonarr or ntfy.",
                    style = MaterialTheme.typography.bodySmall, color = SunnyColors.TextDim
                )
                Spacer(Modifier.height(10.dp))
                ActionButton("Add a connector", { onNavigate(2) }, outlined = true, color = SunnyColors.Purple)
            } else {
                connectors.take(4).forEachIndexed { index, c ->
                    if (index > 0) Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(c.label, style = MaterialTheme.typography.bodyMedium, color = SunnyColors.Text, fontWeight = FontWeight.SemiBold)
                            Text("${c.name} · ${c.baseUrl}", style = MaterialTheme.typography.bodySmall, color = SunnyColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Spacer(Modifier.width(8.dp))
                        if (!c.enabled) Pill("OFF", SunnyColors.Muted)
                        Pill(if (c.writeEnabled) "READ+WRITE" else "READ", if (c.writeEnabled) SunnyColors.Amber else SunnyColors.Green)
                    }
                }
            }
        }

        SunnyCard {
            SectionHeader("Recent audit") {
                TextButton(onClick = onOpenAudit) { Text("View all", color = SunnyColors.Amber, style = MaterialTheme.typography.labelMedium) }
            }
            Spacer(Modifier.height(6.dp))
            if (audit.isEmpty()) {
                Text("No activity yet. Every API request and in-app action will be logged here.", style = MaterialTheme.typography.bodySmall, color = SunnyColors.Muted)
            } else {
                audit.take(6).forEachIndexed { index, e ->
                    if (index > 0) Spacer(Modifier.height(8.dp))
                    AuditMiniRow(e)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun ServerCard(viewModel: MainViewModel, settings: AppSettings, state: ServerState, tokenInfo: TokenInfo) {
    val color = when (state.phase) {
        ServerPhase.RUNNING -> SunnyColors.Green
        ServerPhase.WAITING_FOR_TAILSCALE -> SunnyColors.Amber
        ServerPhase.ERROR -> SunnyColors.Red
        ServerPhase.STOPPED -> SunnyColors.Muted
    }
    val label = when (state.phase) {
        ServerPhase.RUNNING -> "ONLINE"
        ServerPhase.WAITING_FOR_TAILSCALE -> "WAITING FOR TAILSCALE"
        ServerPhase.ERROR -> "NEEDS ATTENTION"
        ServerPhase.STOPPED -> "STOPPED"
    }
    SunnyCard {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            StatusDot(color, size = 10.dp)
            Spacer(Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("Sunny API server", style = MaterialTheme.typography.titleMedium, color = SunnyColors.Text)
                Text("Tailscale-only · bearer auth · ${settings.activeScopeCount} of ${com.sunnyssh.app.core.ApiScope.entries.size} scopes on", style = MaterialTheme.typography.bodySmall, color = SunnyColors.Muted)
            }
            Pill(label, color)
        }
        Spacer(Modifier.height(12.dp))
        when (state.phase) {
            ServerPhase.RUNNING -> {
                OutlineBox(color = SunnyColors.Green.copy(alpha = 0.4f)) {
                    SelectionContainer { MonoText(state.url ?: "http://${state.tailscaleIp}:${state.port}", color = SunnyColors.Green, size = 15, weight = FontWeight.Bold) }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "Share this URL and Sunny's token with Sunny. The server is reachable only inside your Tailscale network.",
                    style = MaterialTheme.typography.bodySmall, color = SunnyColors.TextDim
                )
                Spacer(Modifier.height(10.dp))
                ActionButton("Stop server", { viewModel.stopServer() }, outlined = true, color = SunnyColors.Red, modifier = Modifier.fillMaxWidth())
            }
            ServerPhase.WAITING_FOR_TAILSCALE -> {
                Banner(
                    text = "Connect Tailscale so this phone has a 100.x address. SunnySSH is waiting and never binds 0.0.0.0, Wi-Fi, LAN or loopback.",
                    color = SunnyColors.Amber, background = SunnyColors.WarningBg, icon = Icons.Default.Warning
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ActionButton("Refresh", { viewModel.refreshTailscaleIp(); viewModel.startServer() }, color = SunnyColors.Amber, leading = Icons.Default.Refresh, modifier = Modifier.weight(1f))
                    ActionButton("Stop", { viewModel.stopServer() }, outlined = true, color = SunnyColors.Red, modifier = Modifier.weight(1f))
                }
            }
            ServerPhase.ERROR -> {
                Banner(text = state.error ?: "Server error", color = SunnyColors.Red, background = SunnyColors.DangerBg, icon = Icons.Default.Warning)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ActionButton("Retry", { viewModel.startServer() }, color = SunnyColors.Amber, enabled = tokenInfo.configured, modifier = Modifier.weight(1f))
                    ActionButton("Stop", { viewModel.stopServer() }, outlined = true, color = SunnyColors.Red, modifier = Modifier.weight(1f))
                }
            }
            ServerPhase.STOPPED -> {
                Text(
                    "The API server is stopped. Start it to let Sunny call your hosts and connectors over Tailscale.",
                    style = MaterialTheme.typography.bodySmall, color = SunnyColors.TextDim
                )
                Spacer(Modifier.height(10.dp))
                ActionButton(
                    text = if (tokenInfo.configured) "Start server" else "Generate a token first",
                    onClick = { viewModel.startServer() },
                    enabled = tokenInfo.configured,
                    color = SunnyColors.Green,
                    contentColor = Color(0xFF00291B),
                    leading = Icons.Default.PlayArrow,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun StatCard(label: String, value: String, caption: String, color: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = SunnyColors.Surface,
        border = androidx.compose.foundation.BorderStroke(1.dp, SunnyColors.Border),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = SunnyColors.Muted, letterSpacing = androidx.compose.ui.unit.TextUnit.Unspecified)
            Spacer(Modifier.height(2.dp))
            Text(value, style = MaterialTheme.typography.headlineSmall, color = color, fontWeight = FontWeight.ExtraBold)
            Text(caption, style = MaterialTheme.typography.bodySmall, color = SunnyColors.Muted)
        }
    }
}

@Composable
private fun AuditMiniRow(e: AuditEntry) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Pill(e.result.take(22), if (e.ok) SunnyColors.Green else if (e.status in 400..499) SunnyColors.Amber else SunnyColors.Red)
        Spacer(Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            MonoText(e.endpoint, size = 12, weight = FontWeight.SemiBold, maxLines = 1)
            Text("${e.scope} · ${e.source}", style = MaterialTheme.typography.bodySmall, color = SunnyColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(6.dp))
        Text(Format.time(e.timestampMillis), style = MaterialTheme.typography.labelSmall, color = SunnyColors.Muted)
    }
}

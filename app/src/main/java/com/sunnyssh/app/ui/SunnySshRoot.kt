package com.sunnyssh.app.ui

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sunnyssh.app.core.ServerPhase
import com.sunnyssh.app.core.ServerState
import com.sunnyssh.app.ui.components.MonoText
import com.sunnyssh.app.ui.components.Pill
import com.sunnyssh.app.ui.components.SunnyLogo
import com.sunnyssh.app.ui.screens.AuditScreen
import com.sunnyssh.app.ui.screens.ConnectorsScreen
import com.sunnyssh.app.ui.screens.DashboardScreen
import com.sunnyssh.app.ui.screens.OnboardingScreen
import com.sunnyssh.app.ui.screens.ScopesScreen
import com.sunnyssh.app.ui.screens.SettingsScreen
import com.sunnyssh.app.ui.screens.VaultScreen
import com.sunnyssh.app.ui.theme.SunnyColors

private data class TabItem(val label: String, val icon: ImageVector)

@Composable
fun SunnySshRoot(viewModel: MainViewModel) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val tokenInfo by viewModel.tokenInfo.collectAsStateWithLifecycle()
    val serverState by viewModel.serverState.collectAsStateWithLifecycle()
    val vaultItems by viewModel.vaultItems.collectAsStateWithLifecycle()
    val hosts by viewModel.hosts.collectAsStateWithLifecycle()
    val connectors by viewModel.connectors.collectAsStateWithLifecycle()
    val audit by viewModel.audit.collectAsStateWithLifecycle()
    val discoveryScan by viewModel.discoveryScan.collectAsStateWithLifecycle()
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val newToken by viewModel.newToken.collectAsStateWithLifecycle()
    val generatedKey by viewModel.generatedKey.collectAsStateWithLifecycle()
    val pendingImport by viewModel.pendingImport.collectAsStateWithLifecycle()
    val hostProbe by viewModel.hostProbe.collectAsStateWithLifecycle()
    val hostTest by viewModel.hostTest.collectAsStateWithLifecycle()
    val tailscaleIp by viewModel.tailscaleIp.collectAsStateWithLifecycle()

    var tab by rememberSaveable { mutableIntStateOf(0) }
    var showAudit by rememberSaveable { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        viewModel.events.collect { message -> snackbarHostState.showSnackbar(message) }
    }

    val tabs = listOf(
        TabItem("Home", Icons.Default.Home),
        TabItem("Vault", Icons.Default.Lock),
        TabItem("Connectors", Icons.Default.Build),
        TabItem("Scopes", Icons.Default.CheckCircle),
        TabItem("Settings", Icons.Default.Settings)
    )

    Box(modifier = Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(SunnyColors.Bg, SunnyColors.BgElevated)))) {
        when {
            !settings.onboardingComplete -> {
                Box(modifier = Modifier.fillMaxSize()) {
                    OnboardingScreen(viewModel, tokenInfo, tailscaleIp, discoveryScan, ui.scanningDiscovery)
                    SnackbarHost(
                        snackbarHostState,
                        modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(12.dp)
                    )
                }
            }
            showAudit -> {
                Box(modifier = Modifier.fillMaxSize()) {
                    AuditScreen(viewModel, audit, onBack = { showAudit = false })
                    SnackbarHost(
                        snackbarHostState,
                        modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(12.dp)
                    )
                }
            }
            else -> {
                Scaffold(
                    containerColor = Color.Transparent,
                    topBar = { SunnyTopBar(serverState) },
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    bottomBar = {
                        NavigationBar(containerColor = SunnyColors.BgElevated, tonalElevation = 0.dp) {
                            tabs.forEachIndexed { index, item ->
                                NavigationBarItem(
                                    selected = tab == index,
                                    onClick = { tab = index },
                                    icon = { Icon(item.icon, contentDescription = item.label) },
                                    label = { Text(item.label, style = MaterialTheme.typography.labelMedium, maxLines = 1) },
                                    alwaysShowLabel = true,
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = SunnyColors.Amber,
                                        selectedTextColor = SunnyColors.Amber,
                                        indicatorColor = SunnyColors.Amber.copy(alpha = 0.16f),
                                        unselectedIconColor = SunnyColors.Muted,
                                        unselectedTextColor = SunnyColors.Muted
                                    )
                                )
                            }
                        }
                    }
                ) { innerPadding ->
                    Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                        when (tab) {
                            0 -> DashboardScreen(
                                viewModel = viewModel,
                                settings = settings,
                                serverState = serverState,
                                tokenInfo = tokenInfo,
                                vaultItems = vaultItems,
                                hosts = hosts,
                                connectors = connectors,
                                audit = audit,
                                ui = ui,
                                onOpenAudit = { showAudit = true },
                                onNavigate = { tab = it }
                            )
                            1 -> VaultScreen(viewModel, vaultItems, pendingImport, discoveryScan, ui)
                            2 -> ConnectorsScreen(viewModel, connectors, vaultItems, ui)
                            3 -> ScopesScreen(viewModel, settings, hosts, vaultItems, discoveryScan, hostProbe, hostTest, ui)
                            else -> SettingsScreen(
                                viewModel = viewModel,
                                settings = settings,
                                tokenInfo = tokenInfo,
                                serverState = serverState,
                                tailscaleIp = tailscaleIp,
                                vaultItems = vaultItems,
                                onOpenAudit = { showAudit = true }
                            )
                        }
                    }
                }
            }
        }
    }

    if (newToken != null) {
        TokenRevealDialog(token = newToken.orEmpty(), onDismiss = { viewModel.clearNewToken() })
    }
    if (generatedKey != null) {
        GeneratedKeyDialog(info = generatedKey!!, onDismiss = { viewModel.clearGeneratedKey() })
    }
}

@Composable
private fun SunnyTopBar(serverState: ServerState) {
    Surface(color = SunnyColors.BgElevated, tonalElevation = 0.dp) {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SunnyLogo(size = 36.dp)
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("SunnySSH", style = MaterialTheme.typography.titleLarge, color = SunnyColors.Text, fontWeight = FontWeight.ExtraBold)
                    Text("by Roman AI Labs · scoped gateway", style = MaterialTheme.typography.labelSmall, color = SunnyColors.Muted)
                }
                val (label, color) = when (serverState.phase) {
                    ServerPhase.RUNNING -> "API ONLINE" to SunnyColors.Green
                    ServerPhase.WAITING_FOR_TAILSCALE -> "WAITING" to SunnyColors.Amber
                    ServerPhase.ERROR -> "NEEDS SETUP" to SunnyColors.Red
                    ServerPhase.STOPPED -> "OFFLINE" to SunnyColors.Muted
                }
                Pill(label, color)
            }
            Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(SunnyColors.Border))
        }
    }
}

@Composable
private fun TokenRevealDialog(token: String, onDismiss: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    var copied by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        containerColor = SunnyColors.SurfaceHigh,
        icon = { Icon(Icons.Default.Lock, contentDescription = null, tint = SunnyColors.Amber) },
        title = { Text("Save Sunny's token", color = SunnyColors.Text, fontWeight = FontWeight.Bold) },
        text = {
            Column {
                Text(
                    "This bearer token is shown ONCE. Copy it now and give it to Sunny over a trusted channel. SunnySSH stores only a SHA-256 hash, so it cannot be shown again.",
                    style = MaterialTheme.typography.bodyMedium, color = SunnyColors.TextDim
                )
                Spacer(Modifier.height(12.dp))
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = SunnyColors.Bg,
                    border = BorderStroke(1.dp, SunnyColors.Amber.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    SelectionContainer {
                        MonoText(token, color = SunnyColors.Amber, size = 14, weight = FontWeight.Bold, modifier = Modifier.padding(14.dp))
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    "Use it as:  Authorization: Bearer <token>\nRevoking or regenerating in Settings invalidates this token immediately. Clear your clipboard after sharing.",
                    style = MaterialTheme.typography.bodySmall, color = SunnyColors.Muted
                )
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = {
                    clipboard.setText(AnnotatedString(token))
                    copied = true
                    Toast.makeText(context, "Token copied — clear your clipboard after sharing it.", Toast.LENGTH_LONG).show()
                }) { Text(if (copied) "Copied" else "Copy token", color = SunnyColors.Amber, fontWeight = FontWeight.Bold) }
                TextButton(onClick = onDismiss) { Text("I've saved it", color = SunnyColors.Green, fontWeight = FontWeight.Bold) }
            }
        }
    )
}

@Composable
private fun GeneratedKeyDialog(info: GeneratedKeyInfo, onDismiss: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SunnyColors.SurfaceHigh,
        icon = { Icon(Icons.Default.Lock, contentDescription = null, tint = SunnyColors.Cyan) },
        title = { Text("Public key for ${info.name}", color = SunnyColors.Text, fontWeight = FontWeight.Bold) },
        text = {
            Column {
                Text(
                    "Install this public key on the host (for example in ~/.ssh/authorized_keys). The private key was generated on-device and stays encrypted in the vault — it is never shown.",
                    style = MaterialTheme.typography.bodyMedium, color = SunnyColors.TextDim
                )
                Spacer(Modifier.height(10.dp))
                Surface(shape = RoundedCornerShape(12.dp), color = SunnyColors.Bg, border = BorderStroke(1.dp, SunnyColors.Border), modifier = Modifier.fillMaxWidth()) {
                    SelectionContainer { MonoText(info.publicKey, size = 11, color = SunnyColors.Cyan, modifier = Modifier.padding(12.dp)) }
                }
                Spacer(Modifier.height(8.dp))
                MonoText(info.fingerprint, size = 11, color = SunnyColors.Amber)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                clipboard.setText(AnnotatedString(info.publicKey))
                Toast.makeText(context, "Public key copied.", Toast.LENGTH_SHORT).show()
            }) { Text("Copy public key", color = SunnyColors.Cyan, fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Done", color = SunnyColors.Muted) } }
    )
}

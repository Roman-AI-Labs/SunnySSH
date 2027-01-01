package com.sunnyssh.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sunnyssh.app.core.ApiScope
import com.sunnyssh.app.core.DiscoveryScanResult
import com.sunnyssh.app.core.TokenInfo
import com.sunnyssh.app.ui.MainViewModel
import com.sunnyssh.app.ui.components.ActionButton
import com.sunnyssh.app.ui.components.Banner
import com.sunnyssh.app.ui.components.DiscoveryPanel
import com.sunnyssh.app.ui.components.MonoText
import com.sunnyssh.app.ui.components.Pill
import com.sunnyssh.app.ui.components.SunnyCard
import com.sunnyssh.app.ui.components.SunnyLogo
import com.sunnyssh.app.ui.theme.SunnyColors

@Composable
fun OnboardingScreen(
    viewModel: MainViewModel,
    tokenInfo: TokenInfo,
    tailscaleIp: String?,
    discoveryScan: DiscoveryScanResult,
    scanning: Boolean
) {
    var step by rememberSaveable { mutableIntStateOf(0) }
    val totalSteps = 4

    LaunchedEffect(Unit) { viewModel.refreshTailscaleIp() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(SunnyColors.Bg, SunnyColors.BgElevated)))
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                SunnyLogo(size = 38.dp)
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("SunnySSH", style = MaterialTheme.typography.titleLarge, color = SunnyColors.Text, fontWeight = FontWeight.ExtraBold)
                    Text("by Roman AI Labs", style = MaterialTheme.typography.labelSmall, color = SunnyColors.Muted)
                }
                Pill("STEP ${step + 1} OF $totalSteps", SunnyColors.Amber)
            }
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                repeat(totalSteps) { index ->
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(if (index <= step) SunnyColors.Amber else SunnyColors.Border)
                    )
                }
            }
            Spacer(Modifier.height(22.dp))

            when (step) {
                0 -> WelcomeStep()
                1 -> TokenAndTailscaleStep(viewModel, tokenInfo, tailscaleIp)
                2 -> DiscoveryStep(viewModel, discoveryScan, scanning)
                else -> ScopesStep()
            }

            Spacer(Modifier.height(22.dp))
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                if (step > 0) {
                    ActionButton("Back", { step -= 1 }, outlined = true, color = SunnyColors.Muted)
                } else {
                    Spacer(Modifier.width(1.dp))
                }
                Spacer(Modifier.weight(1f))
                when (step) {
                    0 -> ActionButton("Get started", { step = 1 }, color = SunnyColors.Amber, modifier = Modifier.width(180.dp))
                    1 -> ActionButton(
                        text = "Continue",
                        onClick = { step = 2 },
                        enabled = tokenInfo.configured,
                        color = SunnyColors.Amber,
                        modifier = Modifier.width(180.dp)
                    )
                    2 -> ActionButton("Continue", { step = 3 }, color = SunnyColors.Amber, modifier = Modifier.width(180.dp))
                    else -> ActionButton(
                        text = "Finish & start",
                        onClick = { viewModel.completeOnboarding(startServer = tokenInfo.configured) },
                        enabled = tokenInfo.configured,
                        color = SunnyColors.Green,
                        contentColor = Color(0xFF00291B),
                        leading = Icons.Default.CheckCircle,
                        modifier = Modifier.width(200.dp)
                    )
                }
            }
            if (step == 1 && !tokenInfo.configured) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "Generate Sunny's token above to continue. It is shown once and stored only as a hash.",
                    style = MaterialTheme.typography.bodySmall,
                    color = SunnyColors.Muted,
                    textAlign = TextAlign.End,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (step == 3) {
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = { viewModel.completeOnboarding(startServer = false) }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                    Text("Finish without starting the server", color = SunnyColors.Muted)
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun WelcomeStep() {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        SunnyLogo(size = 72.dp)
        Spacer(Modifier.height(12.dp))
        Text(
            "Your keys stay here.\nSunny gets scoped access.",
            style = MaterialTheme.typography.headlineSmall,
            color = SunnyColors.Text,
            textAlign = TextAlign.Center,
            fontWeight = FontWeight.ExtraBold
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "SunnySSH is a local gateway on your phone. Sunny sends requests over Tailscale with a revocable token; SunnySSH uses your vault credentials locally and returns only the result.",
            style = MaterialTheme.typography.bodyMedium,
            color = SunnyColors.TextDim,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(18.dp))
        SunnyCard {
            ModelStep("1", "Sunny sends a request", "Only over Tailscale, authenticated with her revocable bearer token.")
            Spacer(Modifier.height(12.dp))
            ModelStep("2", "SunnySSH unlocks locally", "Your SSH keys, API keys and tokens stay encrypted with Android Keystore.")
            Spacer(Modifier.height(12.dp))
            ModelStep("3", "Sunny sees only the result", "Never your keys or passwords. Every action is scoped, audited and revocable.")
        }
        Spacer(Modifier.height(12.dp))
        Text(
            "Setup takes about two minutes: token, hosts/keys, scopes.",
            style = MaterialTheme.typography.bodySmall,
            color = SunnyColors.Muted,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun ModelStep(number: String, title: String, body: String) {
    Row(verticalAlignment = Alignment.Top) {
        Box(
            modifier = Modifier.size(28.dp).clip(CircleShape).background(SunnyColors.Amber.copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center
        ) {
            Text(number, color = SunnyColors.Amber, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = SunnyColors.Text, fontWeight = FontWeight.Bold)
            Text(body, style = MaterialTheme.typography.bodySmall, color = SunnyColors.TextDim)
        }
    }
}

@Composable
private fun TokenAndTailscaleStep(viewModel: MainViewModel, tokenInfo: TokenInfo, tailscaleIp: String?) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Connect Sunny to this phone", style = MaterialTheme.typography.headlineSmall, color = SunnyColors.Text)
        SunnyCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Tailscale address", style = MaterialTheme.typography.titleMedium, color = SunnyColors.Text)
                    Text("SunnySSH binds only to 100.64.0.0/10.", style = MaterialTheme.typography.bodySmall, color = SunnyColors.Muted)
                }
                Pill(if (tailscaleIp != null) "DETECTED" else "NOT FOUND", if (tailscaleIp != null) SunnyColors.Green else SunnyColors.Amber)
            }
            Spacer(Modifier.height(10.dp))
            if (tailscaleIp != null) {
                MonoText("http://$tailscaleIp:${settings.apiPort}", color = SunnyColors.Green, size = 17, weight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                Text("Your port can be changed later in Settings.", style = MaterialTheme.typography.bodySmall, color = SunnyColors.Muted)
            } else {
                Banner(
                    text = "Connect the Tailscale Android app and make sure this phone has a 100.x address. You can continue now; the server will wait and never fall back to 0.0.0.0, Wi-Fi or loopback.",
                    color = SunnyColors.Amber,
                    background = SunnyColors.WarningBg,
                    icon = Icons.Default.Warning
                )
            }
            Spacer(Modifier.height(10.dp))
            ActionButton("Refresh Tailscale IP", { viewModel.refreshTailscaleIp() }, outlined = true, color = SunnyColors.Cyan, leading = Icons.Default.Refresh)
        }

        SunnyCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Sunny's access token", style = MaterialTheme.typography.titleMedium, color = SunnyColors.Text)
                    Text("Shown once. Only a SHA-256 hash is stored.", style = MaterialTheme.typography.bodySmall, color = SunnyColors.Muted)
                }
                Pill(if (tokenInfo.configured) "READY" else "NEEDED", if (tokenInfo.configured) SunnyColors.Green else SunnyColors.Amber)
            }
            Spacer(Modifier.height(10.dp))
            if (tokenInfo.configured) {
                MonoText(tokenInfo.masked, color = SunnyColors.Text, size = 16, weight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                Text("Keep this token secret. You can copy it again only by regenerating it.", style = MaterialTheme.typography.bodySmall, color = SunnyColors.Muted)
                Spacer(Modifier.height(10.dp))
                ActionButton("Regenerate token", { viewModel.generateToken() }, outlined = true, color = SunnyColors.Amber, leading = Icons.Default.Lock)
            } else {
                Text(
                    "Generate a token now, copy it from the one-time dialog, and give it to Sunny. Revoking or regenerating it later takes effect immediately.",
                    style = MaterialTheme.typography.bodySmall, color = SunnyColors.TextDim
                )
                Spacer(Modifier.height(10.dp))
                ActionButton(
                    text = "Generate Sunny token",
                    onClick = { viewModel.generateToken() },
                    color = SunnyColors.Amber,
                    leading = Icons.Default.Lock,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun DiscoveryStep(viewModel: MainViewModel, discoveryScan: DiscoveryScanResult, scanning: Boolean) {
    LaunchedEffect(Unit) { viewModel.scanDiscovery() }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Bring in your hosts and keys — with consent", style = MaterialTheme.typography.headlineSmall, color = SunnyColors.Text)
        Text(
            "SunnySSH reads Termux's ~/.ssh/config and known_hosts when readable, looks for SSH keys and API credentials in known folders, and scans folders you grant. " +
                "It lists host aliases, addresses, key file references and fingerprints only — nothing is imported until you approve each host or item.",
            style = MaterialTheme.typography.bodyMedium, color = SunnyColors.TextDim
        )
        SunnyCard {
            DiscoveryPanel(viewModel, discoveryScan, scanning)
        }
        Text(
            "You can skip this now and discover again later in Scopes or Vault. A new host starts read-only with the safe command allowlist; Test pins its host key after your confirmation.",
            style = MaterialTheme.typography.bodySmall, color = SunnyColors.Muted
        )
    }
}

@Composable
private fun ScopesStep() {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Safe defaults, ready to adjust", style = MaterialTheme.typography.headlineSmall, color = SunnyColors.Text)
        Text(
            "SunnySSH starts read-only. You can enable each action scope later from the Scopes and Connectors screens.",
            style = MaterialTheme.typography.bodyMedium, color = SunnyColors.TextDim
        )
        SunnyCard {
            Text("API scopes", style = MaterialTheme.typography.titleMedium, color = SunnyColors.Text)
            Spacer(Modifier.height(8.dp))
            for (scope in ApiScope.entries) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
                    Pill(if (scope.defaultEnabled) "ON" else "OFF", if (scope.defaultEnabled) SunnyColors.Green else SunnyColors.Muted)
                    Spacer(Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(scope.endpoint, style = MaterialTheme.typography.bodyMedium, color = SunnyColors.Text, fontWeight = FontWeight.SemiBold)
                        Text(if (scope.readOnly) "Read-only" else "Action · opt-in", style = MaterialTheme.typography.bodySmall, color = SunnyColors.Muted)
                    }
                }
            }
        }
        SunnyCard {
            Text("Per-resource defaults", style = MaterialTheme.typography.titleMedium, color = SunnyColors.Text)
            Spacer(Modifier.height(6.dp))
            Text("• SSH hosts: read-only allowlist ON, full shell OFF.", style = MaterialTheme.typography.bodyMedium, color = SunnyColors.TextDim)
            Text("• Connectors: read ON, write OFF, credential injected from the vault.", style = MaterialTheme.typography.bodyMedium, color = SunnyColors.TextDim)
            Text("• Vault: encrypted with Android Keystore; secrets are never returned by the API.", style = MaterialTheme.typography.bodyMedium, color = SunnyColors.TextDim)
            Spacer(Modifier.height(8.dp))
            Text("The red Kill switch on the Dashboard revokes Sunny's token and stops the server in one tap.", style = MaterialTheme.typography.bodySmall, color = SunnyColors.Amber)
        }
    }
}

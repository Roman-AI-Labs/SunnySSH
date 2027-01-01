package com.sunnyssh.app.ui.components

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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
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
import com.sunnyssh.app.core.DiscoveryCandidate
import com.sunnyssh.app.core.DiscoveryScanResult
import com.sunnyssh.app.core.VaultKind
import com.sunnyssh.app.ui.MainViewModel
import com.sunnyssh.app.ui.theme.SunnyColors

/**
 * Reusable consent-based discovery panel. It lists metadata only and requires
 * an explicit Approve tap per item; there is no "import all" action.
 */
@Composable
fun DiscoveryPanel(
    viewModel: MainViewModel,
    scan: DiscoveryScanResult,
    scanning: Boolean,
    compact: Boolean = false
) {
    var passphraseFor by remember { mutableStateOf<DiscoveryCandidate?>(null) }
    var passphrase by remember { mutableStateOf("") }
    val grantLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) viewModel.grantFolder(uri)
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            "Discovery reads SSH config/known_hosts and candidate files only to show host metadata, key file references, names and fingerprints. " +
                "Secret values are never displayed. Every import needs your explicit approval — there is no import-all.",
            style = MaterialTheme.typography.bodySmall,
            color = SunnyColors.TextDim
        )
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            ActionButton(
                text = if (scanning) "Scanning…" else "Scan hosts & keys",
                onClick = { viewModel.scanDiscovery() },
                enabled = !scanning,
                color = SunnyColors.Amber,
                leading = Icons.Default.Refresh,
                modifier = Modifier.weight(1f)
            )
            ActionButton(
                text = "Grant folder",
                onClick = { grantLauncher.launch(null) },
                enabled = !scanning,
                outlined = true,
                color = SunnyColors.Cyan,
                modifier = Modifier.weight(1f)
            )
        }
        if (scanning) {
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(color = SunnyColors.Amber, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Text("Scanning SSH config, known_hosts, app drop folder, Termux paths (if readable) and granted folders…", style = MaterialTheme.typography.bodySmall, color = SunnyColors.Muted)
            }
        }
        if (scan.sources.isNotEmpty() && !compact) {
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for (note in scan.sources) {
                    Row(verticalAlignment = Alignment.Top) {
                        Pill(if (note.accessible) "OK" else "SKIP", if (note.accessible) SunnyColors.Green else SunnyColors.Muted)
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(note.label, style = MaterialTheme.typography.labelMedium, color = SunnyColors.TextDim)
                            Text(note.note, style = MaterialTheme.typography.bodySmall, color = SunnyColors.Muted)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        HostDiscoverySection(viewModel, scan, scanning)
        Spacer(Modifier.height(12.dp))
        Text(
            "Found keys & credentials",
            style = MaterialTheme.typography.titleMedium,
            color = SunnyColors.Amber,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(6.dp))
        if (scan.candidates.isEmpty()) {
            Text(
                "No key or credential candidates to approve yet. Scan, grant a folder, or add keys manually in the Vault.",
                style = MaterialTheme.typography.bodySmall,
                color = SunnyColors.Muted
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (candidate in scan.candidates) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = SunnyColors.BgElevated,
                        border = BorderStroke(1.dp, SunnyColors.Border),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Pill(
                                    when (candidate.kind) {
                                        VaultKind.SSH_KEY -> "SSH KEY"
                                        VaultKind.API_KEY -> "API KEY"
                                        VaultKind.TOKEN -> "TOKEN"
                                        VaultKind.PASSWORD -> "PASSWORD"
                                    },
                                    if (candidate.kind == VaultKind.SSH_KEY) SunnyColors.Cyan else SunnyColors.Purple
                                )
                                Spacer(Modifier.width(8.dp))
                                MonoText(candidate.name, size = 14, weight = FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 1)
                                if (candidate.encrypted) {
                                    Spacer(Modifier.width(6.dp))
                                    Pill("PASSPHRASE", SunnyColors.Amber)
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(candidate.typeLabel, style = MaterialTheme.typography.bodySmall, color = SunnyColors.TextDim)
                            Text("from ${candidate.source} · ${candidate.fileName}", style = MaterialTheme.typography.bodySmall, color = SunnyColors.Muted)
                            Spacer(Modifier.height(3.dp))
                            MonoText(candidate.fingerprint, size = 11, color = SunnyColors.Amber, maxLines = 2)
                            Spacer(Modifier.height(8.dp))
                            ActionButton(
                                text = if (candidate.encrypted) "Approve with passphrase…" else "Approve & import",
                                onClick = {
                                    if (candidate.encrypted) {
                                        passphrase = ""
                                        passphraseFor = candidate
                                    } else {
                                        viewModel.approveDiscovery(candidate, null)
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
        Spacer(Modifier.height(8.dp))
        TextButton(onClick = { viewModel.forgetGrantedFolders() }) {
            Text("Forget granted folders & clear results", color = SunnyColors.Muted, style = MaterialTheme.typography.labelMedium)
        }
    }

    passphraseFor?.let { candidate ->
        AlertDialog(
            onDismissRequest = { passphraseFor = null; passphrase = "" },
            containerColor = SunnyColors.SurfaceHigh,
            icon = { androidx.compose.material3.Icon(Icons.Default.Lock, contentDescription = null, tint = SunnyColors.Amber) },
            title = { Text("Passphrase for ${candidate.name}", color = SunnyColors.Text, fontWeight = FontWeight.Bold) },
            text = {
                Column {
                    Text(
                        "This SSH key is passphrase-protected. The passphrase is stored encrypted with the key in the vault and is never shown again.",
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
                    if (passphraseFor?.kind != VaultKind.SSH_KEY) {
                        Text("Passphrase is not used for API keys/tokens.", style = MaterialTheme.typography.bodySmall, color = SunnyColors.Muted)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val chosen = passphraseFor
                    passphraseFor = null
                    if (chosen != null) viewModel.approveDiscovery(chosen, passphrase.ifEmpty { null })
                    passphrase = ""
                }) { Text("APPROVE & IMPORT", color = SunnyColors.Green, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { passphraseFor = null; passphrase = "" }) { Text("Cancel", color = SunnyColors.Muted) }
            }
        )
    }
}

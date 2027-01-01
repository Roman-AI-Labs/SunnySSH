package com.sunnyssh.app.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sunnyssh.app.core.AuditEntry
import com.sunnyssh.app.ui.Format
import com.sunnyssh.app.ui.MainViewModel
import com.sunnyssh.app.ui.components.ActionButton
import com.sunnyssh.app.ui.components.MonoText
import com.sunnyssh.app.ui.components.Pill
import com.sunnyssh.app.ui.components.SunnyCard
import com.sunnyssh.app.ui.theme.SunnyColors

@Composable
fun AuditScreen(viewModel: MainViewModel, entries: List<AuditEntry>, onBack: () -> Unit) {
    var filter by rememberSaveable { mutableStateOf("all") }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) viewModel.exportAudit(uri)
    }
    val apiCount = entries.count { it.method != "APP" }
    val appCount = entries.count { it.method == "APP" }
    val errorCount = entries.count { !it.ok }
    val filtered = when (filter) {
        "api" -> entries.filter { it.method != "APP" }
        "app" -> entries.filter { it.method == "APP" }
        "errors" -> entries.filter { !it.ok }
        else -> entries
    }

    Column(modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = SunnyColors.Text) }
                Column(modifier = Modifier.weight(1f)) {
                    Text("Audit log", style = MaterialTheme.typography.headlineSmall, color = SunnyColors.Text)
                    Text("Every request and in-app action · no secrets stored", style = MaterialTheme.typography.bodySmall, color = SunnyColors.Muted)
                }
                ActionButton(
                    text = "Export",
                    onClick = { exportLauncher.launch(viewModel.auditFileName()) },
                    enabled = entries.isNotEmpty(),
                    outlined = true,
                    color = SunnyColors.Cyan,
                    leading = Icons.Default.Share
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Pill("$apiCount API", SunnyColors.Cyan)
                Pill("$appCount APP", SunnyColors.Amber)
                Pill("$errorCount ERRORS", if (errorCount > 0) SunnyColors.Red else SunnyColors.Muted)
                Pill("${entries.size} TOTAL", SunnyColors.Muted)
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip("All", filter == "all") { filter = "all" }
                FilterChip("API", filter == "api") { filter = "api" }
                FilterChip("App", filter == "app") { filter = "app" }
                FilterChip("Errors", filter == "errors") { filter = "errors" }
            }
        }
        if (filtered.isEmpty()) {
            Column(modifier = Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(if (entries.isEmpty()) "No audit entries yet." else "No entries match this filter.", style = MaterialTheme.typography.titleMedium, color = SunnyColors.TextDim)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Requests to /status, /connectors, /hosts, /scopes, /logs, /ssh/{host}/exec and /api/{connector}/call are recorded here with timestamp, endpoint, scope, source and result.",
                    style = MaterialTheme.typography.bodySmall, color = SunnyColors.Muted
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(filtered, key = { it.id }) { entry -> AuditEntryCard(entry) }
            }
        }
    }
}

@Composable
private fun FilterChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = if (selected) SunnyColors.Amber.copy(alpha = 0.18f) else SunnyColors.Surface,
        border = BorderStroke(1.dp, if (selected) SunnyColors.Amber.copy(alpha = 0.6f) else SunnyColors.Border)
    ) {
        Text(label, color = if (selected) SunnyColors.Amber else SunnyColors.TextDim, style = MaterialTheme.typography.labelMedium, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp))
    }
}

@Composable
private fun AuditEntryCard(entry: AuditEntry) {
    val color = when {
        entry.ok -> SunnyColors.Green
        entry.status in 400..499 -> SunnyColors.Amber
        else -> SunnyColors.Red
    }
    SunnyCard(padding = PaddingValues(14.dp), borderColor = if (entry.ok) SunnyColors.Border else color.copy(alpha = 0.35f)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Pill(entry.result.ifBlank { entry.status.toString() }, color)
            Spacer(Modifier.width(8.dp))
            MonoText(entry.endpoint, size = 12, weight = FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 1)
            Spacer(Modifier.width(6.dp))
            Text(Format.time(entry.timestampMillis), style = MaterialTheme.typography.labelSmall, color = SunnyColors.Muted)
        }
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Pill(entry.scope.ifBlank { "—" }, SunnyColors.Purple)
            Spacer(Modifier.width(8.dp))
            Text("source ", style = MaterialTheme.typography.labelSmall, color = SunnyColors.Muted)
            MonoText(entry.source, size = 11, color = SunnyColors.TextDim, maxLines = 1)
            entry.remoteIp?.let {
                Text(" · ip ", style = MaterialTheme.typography.labelSmall, color = SunnyColors.Muted)
                MonoText(it, size = 11, color = SunnyColors.TextDim, maxLines = 1)
            }
            Spacer(Modifier.weight(1f))
            if (entry.durationMs > 0) Text("${entry.durationMs} ms", style = MaterialTheme.typography.labelSmall, color = SunnyColors.Muted)
        }
        if (entry.detail.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(entry.detail, style = MaterialTheme.typography.bodySmall, color = SunnyColors.TextDim, maxLines = 4, overflow = TextOverflow.Ellipsis)
        }
    }
}

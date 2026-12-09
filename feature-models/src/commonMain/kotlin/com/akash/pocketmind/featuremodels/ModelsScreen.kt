package com.akash.pocketmind.featuremodels

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.akash.pocketmind.coredesignsystem.AppCard
import com.akash.pocketmind.coredesignsystem.ConfirmDialog
import com.akash.pocketmind.coredesignsystem.Pill
import com.akash.pocketmind.coredesignsystem.ProgressLine
import com.akash.pocketmind.coredesignsystem.formatBytes
import com.akash.pocketmind.coremodel.ModelState
import com.akash.pocketmind.inferenceapi.ModelKind
import com.akash.pocketmind.modelmanager.ModelItem

@Composable
fun ModelsScreen(viewModel: ModelsViewModel, modifier: Modifier = Modifier) {
    val items by viewModel.items.collectAsStateWithLifecycle()
    var confirmDelete by remember { mutableStateOf<ModelItem?>(null) }
    // Android 13+: ask to show the download-progress notification; the download starts either way.
    val askNotifications = rememberNotificationPermissionRequest()
    LazyColumn(modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text(
                "Free space: ${formatBytes(viewModel.freeBytes())}. Models download once and then work offline.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 4.dp),
            )
        }
        items(items, key = { it.entry.id }) { item ->
            ModelCard(
                item = item,
                onDownload = { askNotifications { viewModel.download(item.entry.id) } },
                onPause = { viewModel.pause(item.entry.id) },
                onDelete = { confirmDelete = item },
                onActivate = { viewModel.setActive(item.entry.id) },
            )
        }
    }
    confirmDelete?.let { item ->
        ConfirmDialog(
            title = "Delete ${item.entry.displayName}?",
            body = "Frees ${formatBytes(item.entry.sizeBytes)}. You can download it again later.",
            confirmLabel = "Delete",
            onConfirm = { viewModel.delete(item.entry.id) },
            onDismiss = { confirmDelete = null },
        )
    }
}

@Composable
private fun ModelCard(item: ModelItem, onDownload: () -> Unit, onPause: () -> Unit, onDelete: () -> Unit, onActivate: () -> Unit) {
    val e = item.entry
    AppCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(e.displayName, style = MaterialTheme.typography.titleSmall)
            if (item.recommended || item.active) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (item.active) Pill("Active")
                    if (item.recommended) Pill("Recommended for this phone")
                }
            }
            Text(e.description, style = MaterialTheme.typography.bodySmall)
            Text("${formatBytes(e.sizeBytes)} · ${e.quant} · Licence: ${e.licence}", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            when (item.state) {
                ModelState.DOWNLOADING, ModelState.VERIFYING -> {
                    ProgressLine(if (item.state == ModelState.VERIFYING) null else item.progress)
                    Text(if (item.state == ModelState.VERIFYING) "Checking file…" else
                        "${formatBytes(item.downloadedBytes)} of ${formatBytes(e.sizeBytes)}", style = MaterialTheme.typography.labelSmall)
                }
                ModelState.PAUSED -> Text("Paused at ${formatBytes(item.downloadedBytes)}" + (item.errorMessage?.let { " · $it" } ?: ""),
                    style = MaterialTheme.typography.labelSmall)
                ModelState.FAILED -> Text(item.errorMessage ?: "Download failed", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error)
                else -> Unit
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                when (item.state) {
                    ModelState.NOT_DOWNLOADED, ModelState.FAILED -> Button(onClick = onDownload) { Text("Download") }
                    ModelState.PAUSED -> {
                        TextButton(onClick = onDelete) { Text("Delete") }
                        Button(onClick = onDownload) { Text("Resume") }
                    }
                    ModelState.DOWNLOADING -> OutlinedButton(onClick = onPause) { Text("Pause") }
                    ModelState.VERIFYING -> Unit
                    ModelState.READY -> {
                        TextButton(onClick = onDelete) { Text("Delete") }
                        if (!item.active && e.kind == ModelKind.Chat) Button(onClick = onActivate) { Text("Use this model") }
                    }
                }
            }
        }
    }
}

/** First run (design §4.6): privacy promise, free-space check, recommended model, Download. */
@Composable
fun FirstRunScreen(viewModel: ModelsViewModel, modifier: Modifier = Modifier) {
    val entry = viewModel.recommended
    val enoughSpace = viewModel.hasSpaceFor(entry)
    val askNotifications = rememberNotificationPermissionRequest()
    Column(modifier.fillMaxSize().padding(24.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Spacer(Modifier.height(24.dp))
        Text("PocketMind", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
        Text("Your private AI assistant: chat, summarise, rewrite, and ask about your own PDFs and notes.", style = MaterialTheme.typography.titleMedium)
        Text(
            "Everything stays on your phone. The only thing PocketMind downloads is the AI model.",
            style = MaterialTheme.typography.bodyLarge,
        )
        AppCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Recommended for this phone", style = MaterialTheme.typography.labelLarge)
                Text(entry.displayName, style = MaterialTheme.typography.titleMedium)
                Text("${formatBytes(entry.sizeBytes)} + search model (37 MB) · ${entry.licence}", style = MaterialTheme.typography.bodySmall)
                Text("Free space: ${formatBytes(viewModel.freeBytes())}", style = MaterialTheme.typography.bodySmall)
                if (!enoughSpace) {
                    Text("Not enough free space. Free up some storage, then come back.",
                        color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        Text("Downloads use Wi-Fi only by default. You can change this in Settings.", style = MaterialTheme.typography.bodySmall)
        Button(onClick = { askNotifications { viewModel.finishFirstRun(downloadRecommended = true) } }, enabled = enoughSpace, modifier = Modifier.fillMaxWidth()) {
            Text("Download and continue")
        }
        TextButton(onClick = { viewModel.finishFirstRun(downloadRecommended = false) }, modifier = Modifier.fillMaxWidth()) {
            Text("Choose a model later")
        }
    }
}

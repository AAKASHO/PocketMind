package com.akash.pocketmind.featuremodels

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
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
import com.akash.pocketmind.coredesignsystem.Hairline
import com.akash.pocketmind.coredesignsystem.MetaText
import com.akash.pocketmind.coredesignsystem.MetricText
import com.akash.pocketmind.coredesignsystem.MetricTextStyle
import com.akash.pocketmind.coredesignsystem.Pill
import com.akash.pocketmind.coredesignsystem.PocketIcons
import com.akash.pocketmind.coredesignsystem.PocketMindPalette
import com.akash.pocketmind.coredesignsystem.PocketShapes
import com.akash.pocketmind.coredesignsystem.PrimaryButton
import com.akash.pocketmind.coredesignsystem.QuietButton
import com.akash.pocketmind.coredesignsystem.SecondaryButton
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.Surface
import com.akash.pocketmind.coredesignsystem.AppCard
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.sp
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
    LazyColumn(modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 18.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text(
                "Free space: ${formatBytes(viewModel.freeBytes())}. Models download once and then work offline.",
                style = MaterialTheme.typography.bodySmall,
                color = PocketMindPalette.InkMuted,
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
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(e.displayName, style = MaterialTheme.typography.titleMedium)
            if (item.recommended || item.active) {
                Text(
                    listOfNotNull(if (item.active) "Active" else null, if (item.recommended) "Recommended for this phone" else null).joinToString(" · "),
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimaryContainer, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                )
            }
            Text(e.description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            MetricText("${formatBytes(e.sizeBytes)} · ${e.quant} · ${e.licence}")
            when (item.state) {
                ModelState.DOWNLOADING, ModelState.VERIFYING -> {
                    ProgressLine(if (item.state == ModelState.VERIFYING) null else item.progress)
                    MetricText(if (item.state == ModelState.VERIFYING) "Checking file…" else
                        "${formatBytes(item.downloadedBytes)} of ${formatBytes(e.sizeBytes)}")
                }
                ModelState.PAUSED -> MetricText("Paused at ${formatBytes(item.downloadedBytes)}" + (item.errorMessage?.let { " · $it" } ?: ""))
                ModelState.FAILED -> Text(item.errorMessage ?: "Download failed", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error)
                else -> Unit
            }
            Spacer(Modifier.height(6.dp))
            Hairline()
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                when (item.state) {
                    ModelState.NOT_DOWNLOADED, ModelState.FAILED -> PrimaryButton("Download", onClick = onDownload)
                    ModelState.PAUSED -> {
                        QuietButton("Delete", onClick = onDelete)
                        PrimaryButton("Resume", onClick = onDownload)
                    }
                    ModelState.DOWNLOADING -> SecondaryButton("Pause", onClick = onPause)
                    ModelState.VERIFYING -> Unit
                    ModelState.READY -> {
                        QuietButton("Delete", onClick = onDelete)
                        if (!item.active && e.kind == ModelKind.Chat) PrimaryButton("Use this model", onClick = onActivate)
                    }
                }
            }
        }
    }
}

/**
 * First run, three steps (design handoff): 1 privacy promise, 2 choose the model, 3 summary with the
 * two start actions. Progress bar and "Skip setup" on top, Back / Continue in the footer.
 */
@Composable
fun FirstRunScreen(viewModel: ModelsViewModel, modifier: Modifier = Modifier) {
    val items by viewModel.items.collectAsStateWithLifecycle()
    val choices = items.filter { it.entry.kind == ModelKind.Chat }.map { it.entry }
    val recommended = viewModel.recommended
    var step by remember { mutableStateOf(0) }
    var chosenId by remember { mutableStateOf(recommended.id) }
    val chosen = choices.firstOrNull { it.id == chosenId } ?: recommended
    val enoughSpace = viewModel.hasSpaceFor(chosen)
    val askNotifications = rememberNotificationPermissionRequest()
    fun start() = askNotifications { viewModel.finishFirstRun(chosen.id) }

    Column(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                repeat(3) { i ->
                    Box(
                        Modifier.width(if (i == step) 44.dp else 22.dp).height(5.dp).clip(RoundedCornerShape(3.dp))
                            .background(if (i <= step) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline),
                    )
                }
                Spacer(Modifier.width(4.dp))
                MetricText("${step + 1} / 3")
            }
            QuietButton("Skip setup", onClick = { viewModel.finishFirstRun(downloadRecommended = false) })
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            when (step) {
                0 -> {
                    Box(
                        Modifier.fillMaxWidth().aspectRatio(4f / 3f).clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(24.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(Modifier.size(width = 110.dp, height = 84.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.outlineVariant))
                        Icon(PocketIcons.Lock, null, Modifier.size(44.dp), tint = MaterialTheme.colorScheme.primary)
                    }
                    Text("PocketMind · Android & iOS", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimaryContainer, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                    Text("An AI assistant that never leaves your pocket.", style = MaterialTheme.typography.displaySmall)
                    Text(
                        "The language and search models run directly on your phone, with citations from your own PDFs and notes.",
                        style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Hairline()
                    Pledge(PocketIcons.Lock, "Zero network after download", "No accounts, analytics, or ads.")
                    Pledge(PocketIcons.Cpu, "Everything runs on this phone", "Search combines meaning and keywords, all stored locally.")
                }
                1 -> {
                    Text("Choose your model", style = MaterialTheme.typography.displaySmall)
                    Text("You can change this later on the Models screen.", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    choices.forEach { e ->
                        val on = e.id == chosen.id
                        Surface(
                            onClick = { chosenId = e.id },
                            shape = PocketShapes.Card,
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            border = BorderStroke(if (on) 1.5.dp else 1.dp, if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(Modifier.padding(18.dp), verticalAlignment = Alignment.Top) {
                                Box(
                                    Modifier.padding(top = 2.dp).size(20.dp).clip(CircleShape)
                                        .border(1.5.dp, if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, CircleShape),
                                    contentAlignment = Alignment.Center,
                                ) { if (on) Box(Modifier.size(10.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary)) }
                                Spacer(Modifier.width(14.dp))
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(e.displayName + if (e.id == recommended.id) " (Recommended)" else "", style = MaterialTheme.typography.titleMedium)
                                    Text(e.description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    MetricText("${formatBytes(e.sizeBytes)} · ${e.quant} · ${e.licence}")
                                }
                            }
                        }
                    }
                    Text("The search model (about 37 MB) downloads with it so your PDFs and notes can be searched locally.", style = MaterialTheme.typography.bodySmall, color = PocketMindPalette.InkMuted)
                }
                else -> {
                    Text("Ready when you are", style = MaterialTheme.typography.displaySmall)
                    AppCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(horizontal = 18.dp, vertical = 6.dp)) {
                            SummaryRow("Active model", chosen.displayName)
                            Hairline()
                            SummaryRow("Search model", "Downloads with it (about 37 MB)")
                            Hairline()
                            SummaryRow("Free space", formatBytes(viewModel.freeBytes()))
                            Hairline()
                            SummaryRow("Network", "Model downloads only")
                        }
                    }
                    if (!enoughSpace) {
                        Text("Not enough free space. Free up some storage, then come back.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                    Text("Downloads use Wi-Fi only by default. You can change this in Settings.", style = MaterialTheme.typography.bodySmall, color = PocketMindPalette.InkMuted)
                    PrimaryButton("Start offline chat", onClick = { start() }, enabled = enoughSpace, modifier = Modifier.fillMaxWidth())
                    SecondaryButton("Open PDFs & Notes", onClick = { start() }, enabled = enoughSpace, modifier = Modifier.fillMaxWidth())
                }
            }
        }
        Hairline()
        Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (step > 0) SecondaryButton("Back", onClick = { step-- }, modifier = Modifier.weight(1f))
            if (step < 2) PrimaryButton("Continue →", onClick = { step++ }, modifier = Modifier.weight(if (step > 0) 2f else 1f))
        }
    }
}

@Composable
private fun Pledge(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, body: String) {
    Row(verticalAlignment = Alignment.Top) {
        Icon(icon, null, Modifier.padding(top = 2.dp).size(18.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
        Spacer(Modifier.width(12.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(body, style = MaterialTheme.typography.bodySmall, color = PocketMindPalette.InkMuted)
        }
    }
}

@Composable
private fun SummaryRow(key: String, value: String) {
    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text(key, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(12.dp))
        Text(value, style = MaterialTheme.typography.titleSmall, textAlign = androidx.compose.ui.text.style.TextAlign.End)
    }
}

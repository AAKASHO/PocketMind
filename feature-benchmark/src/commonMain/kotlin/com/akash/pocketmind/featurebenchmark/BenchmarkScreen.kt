package com.akash.pocketmind.featurebenchmark

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.akash.pocketmind.coredesignsystem.AppCard
import com.akash.pocketmind.coredesignsystem.KeyValueRow
import com.akash.pocketmind.coredesignsystem.ProgressLine
import com.akash.pocketmind.coremodel.BenchmarkRun
import com.akash.pocketmind.coremodel.Platform
import kotlin.math.roundToInt

const val METHOD_TEXT = "Method (${BenchmarkRunner.PROMPT_ID}): fixed prompt, 128 generated tokens, greedy, fixed seed, " +
    "end-of-text ignored, model loaded fresh for each of 3 runs; medians shown, raw values saved. " +
    "Memory is sampled every 50 ms. Keep the phone unplugged with the screen on. Numbers are from this phone only."

@Composable
fun BenchmarkScreen(viewModel: BenchmarkViewModel, modifier: Modifier = Modifier) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val runs by viewModel.runs.collectAsStateWithLifecycle()
    val models by viewModel.models.collectAsStateWithLifecycle()
    LazyColumn(modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Text(METHOD_TEXT, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        item {
            if (models.isEmpty()) {
                Text("Download a chat model on the Models screen to run the benchmark.")
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val selected = state.selectedModelId ?: models.first().id
                    models.forEach { m ->
                        FilterChip(selected = m.id == selected, onClick = { viewModel.select(m.id) }, label = { Text(m.name) })
                    }
                }
            }
        }
        item {
            if (viewModel.platform == Platform.ANDROID) {
                Text("Threads: ${state.threads}")
                Slider(state.threads.toFloat(), { viewModel.setThreads(it.roundToInt()) }, valueRange = 1f..8f, steps = 6)
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("GPU (Metal)", Modifier.weight(1f))
                    Switch(state.useGpu, viewModel::setGpu)
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (state.running) {
                    OutlinedButton(onClick = viewModel::cancel) { Text("Cancel") }
                } else {
                    Button(onClick = viewModel::run, enabled = models.isNotEmpty()) { Text("Run") }
                    OutlinedButton(onClick = viewModel::sweep, enabled = models.isNotEmpty()) {
                        Text(if (viewModel.platform == Platform.ANDROID) "Thread sweep" else "GPU on/off")
                    }
                }
            }
            state.progress?.let { Text(it, style = MaterialTheme.typography.labelMedium); ProgressLine(null) }
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Saved runs (${runs.size})", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                TextButton(onClick = viewModel::share, enabled = runs.isNotEmpty()) { Text("Export CSV") }
                TextButton(onClick = viewModel::clearHistory, enabled = runs.isNotEmpty() && !state.running) { Text("Clear") }
            }
        }
        items(runs, key = { it.id }) { RunCard(it) }
    }
}

@Composable
private fun RunCard(r: BenchmarkRun) {
    AppCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text("${r.modelId} · ${r.quant}", style = MaterialTheme.typography.titleSmall)
            Text("${r.deviceModel} · ${r.chip} · ${r.osVersion}", style = MaterialTheme.typography.bodySmall)
            KeyValueRow("Threads / GPU layers", "${r.threads} / ${r.gpuLayers}")
            KeyValueRow("Load time", "${r.loadMs} ms")
            KeyValueRow("Time to first token", "${r.ttftMs} ms (${r.promptTokens} prompt tokens)")
            KeyValueRow("Prompt processing", "${r.prefillTokPerSec.oneDecimal()} tok/s")
            KeyValueRow("Generation", "${r.genTokPerSec.oneDecimal()} tok/s")
            KeyValueRow(r.memoryMetric.replaceFirstChar { it.uppercase() }, "${r.peakMemoryMb} MB")
            r.retrievalMs?.let { KeyValueRow("Retrieval (median of 20)", "${it.oneDecimal()} ms over ${r.chunkCount} chunks") }
            Text("${r.thermalNote} · llama.cpp ${r.llamaCppCommit} · app ${r.appVersion}", style = MaterialTheme.typography.labelSmall)
            Text(r.notes, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun Double.oneDecimal(): String = ((this * 10).roundToInt() / 10.0).toString()

package com.akash.pocketmind.featuresettings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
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
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.akash.pocketmind.coremodel.AnswerLength
import com.akash.pocketmind.coremodel.AppSettings
import com.akash.pocketmind.coremodel.Platform
import com.akash.pocketmind.coremodel.SettingsRepository
import com.akash.pocketmind.platform.DeviceInfo
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class SettingsViewModel(private val repository: SettingsRepository, deviceInfo: DeviceInfo) : ViewModel() {
    val platform: Platform = deviceInfo.describe().platform
    val settings: StateFlow<AppSettings> = repository.settings.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())
    fun update(transform: (AppSettings) -> AppSettings) = viewModelScope.launch { repository.update(transform) }
}

@Composable
fun SettingsScreen(viewModel: SettingsViewModel, modifier: Modifier = Modifier) {
    val s by viewModel.settings.collectAsStateWithLifecycle()
    var page by remember { mutableStateOf("main") }
    when (page) {
        "licences" -> return TextPage("Open-source licences", Licences.TEXT, onBack = { page = "main" }, modifier = modifier)
        "privacy" -> return TextPage("Privacy", Licences.PRIVACY, onBack = { page = "main" }, modifier = modifier)
    }
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Answers", style = MaterialTheme.typography.titleMedium)
        Text("Creativity (temperature): ${(s.temperature * 10).roundToInt() / 10.0}")
        Slider(value = s.temperature, onValueChange = { v -> viewModel.update { it.copy(temperature = (v * 10).roundToInt() / 10f) } },
            valueRange = 0f..1f, steps = 9)
        Text("Answer length")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AnswerLength.entries.forEach { len ->
                FilterChip(selected = s.answerLength == len, onClick = { viewModel.update { it.copy(answerLength = len) } },
                    label = { Text(len.name.lowercase().replaceFirstChar { c -> c.uppercase() }) })
            }
        }
        SwitchRow("Use the previous answer as context", s.includePreviousExchange) { v -> viewModel.update { it.copy(includePreviousExchange = v) } }
        HorizontalDivider()
        Text("Performance", style = MaterialTheme.typography.titleMedium)
        if (viewModel.platform == Platform.ANDROID) {
            Text("CPU threads: ${if (s.threads == 0) "default" else s.threads.toString()}")
            Slider(value = s.threads.toFloat(), onValueChange = { v -> viewModel.update { it.copy(threads = v.roundToInt()) } },
                valueRange = 0f..8f, steps = 7)
            Text("0 = the default picked from benchmark runs on this phone class.", style = MaterialTheme.typography.bodySmall)
        } else {
            SwitchRow("Use GPU (Metal)", s.useGpu) { v -> viewModel.update { it.copy(useGpu = v) } }
        }
        HorizontalDivider()
        Text("Downloads", style = MaterialTheme.typography.titleMedium)
        SwitchRow("Download models on Wi-Fi only", s.wifiOnlyDownloads) { v -> viewModel.update { it.copy(wifiOnlyDownloads = v) } }
        HorizontalDivider()
        TextButton(onClick = { page = "privacy" }) { Text("Privacy statement") }
        TextButton(onClick = { page = "licences" }) { Text("Open-source licences") }
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun TextPage(title: String, text: String, onBack: () -> Unit, modifier: Modifier) {
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = onBack) { Text("‹ Back") }
        Text(title, style = MaterialTheme.typography.titleLarge)
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

object Licences {
    val PRIVACY = """
        PocketMind runs entirely on your phone.

        • Your documents, notes, questions and answers are stored only in this app's private storage. They are never uploaded.
        • The app uses the network for one thing: downloading AI model files from Hugging Face when you ask it to.
        • No accounts, analytics, ads, crash reporters or cloud services.
        • "Report this answer" only opens an email draft in your mail app; nothing is sent unless you send it.
        • Deleting a document removes the file and its search index from the phone.
    """.trimIndent()

    val TEXT = """
        llama.cpp / ggml — MIT License, Copyright (c) 2023-2026 The ggml authors.
        Qwen2.5 models — Apache License 2.0, Alibaba Cloud.
        BGE small en v1.5 — MIT License, BAAI.
        PdfBox-Android — Apache License 2.0 (Android).
        Kotlin, kotlinx.coroutines, kotlinx-io — Apache License 2.0, JetBrains.
        Compose Multiplatform, AndroidX (Room, SQLite, DataStore, Lifecycle, WorkManager) — Apache License 2.0.
        Koin — Apache License 2.0.

        Full licence texts: https://www.apache.org/licenses/LICENSE-2.0 and https://opensource.org/license/mit
    """.trimIndent()
}

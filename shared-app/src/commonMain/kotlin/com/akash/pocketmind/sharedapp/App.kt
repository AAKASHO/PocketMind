package com.akash.pocketmind.sharedapp

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.akash.pocketmind.coredesignsystem.PocketIcons
import com.akash.pocketmind.coredesignsystem.PocketMindTheme
import com.akash.pocketmind.coremodel.AppSettings
import com.akash.pocketmind.coremodel.ModelSessions
import com.akash.pocketmind.coremodel.SettingsRepository
import com.akash.pocketmind.featurebenchmark.BenchmarkScreen
import com.akash.pocketmind.featurechat.ChatScreen
import com.akash.pocketmind.featurelibrary.LibraryScreen
import com.akash.pocketmind.featuremodels.FirstRunScreen
import com.akash.pocketmind.featuremodels.ModelsScreen
import com.akash.pocketmind.featuresettings.SettingsScreen
import com.akash.pocketmind.platform.MemoryPressureMonitor
import com.akash.pocketmind.platform.ReportSender
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel

enum class Tab(val label: String, val icon: ImageVector) {
    Chat("Ask", PocketIcons.Chat), Library("Library", PocketIcons.Folder), Models("Models", PocketIcons.Cpu),
    Benchmark("Benchmark", PocketIcons.Clock), Settings("Settings", PocketIcons.Sliders)
}

/** Root of the shared UI, used by MainActivity (Android) and MainViewController (iOS). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun App() {
    PocketMindTheme {
        val settingsRepository = koinInject<SettingsRepository>()
        val sessions = koinInject<ModelSessions>()
        val memoryPressure = koinInject<MemoryPressureMonitor>()
        val settings: AppSettings? by settingsRepository.settings.collectAsState(initial = null)

        // Memory warning (Android onTrimMemory / iOS memory warning): free the chat model.
        LaunchedEffect(Unit) { memoryPressure.events.collect { sessions.unloadChat() } }

        val current = settings ?: return@PocketMindTheme
        if (!current.firstRunDone) {
            FirstRunScreen(koinViewModel())
            return@PocketMindTheme
        }

        var tab by rememberSaveable { mutableStateOf(Tab.Chat) }
        val reporter = koinInject<ReportSender>()
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                if (tab != Tab.Chat) {
                    Text(
                        tab.label,
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.statusBarsPadding().padding(start = 20.dp, top = 16.dp, bottom = 8.dp),
                    )
                }
            },
            bottomBar = {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest, tonalElevation = 0.dp) {
                    Tab.entries.forEach { t ->
                        NavigationBarItem(
                            selected = t == tab,
                            onClick = { tab = t },
                            icon = { Icon(t.icon, contentDescription = null, modifier = Modifier.size(22.dp)) },
                            label = { Text(t.label, style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                            colors = NavigationBarItemDefaults.colors(
                                indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                selectedTextColor = MaterialTheme.colorScheme.onSurface,
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            ),
                        )
                    }
                }
            },
        ) { padding ->
            // consumeWindowInsets tells children the nav bar area is already handled by this
            // Scaffold's bottomBar padding, so ChatScreen's imePadding() adds only the part of the
            // keyboard that extends past it. Without this the input floats a nav-bar-height gap
            // above the keyboard.
            Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
                when (tab) {
                    Tab.Chat -> ChatScreen(
                        viewModel = koinViewModel(),
                        onOpenModels = { tab = Tab.Models },
                        onReportAnswer = { q, a ->
                            reporter.draftEmail(
                                to = "",
                                subject = "PocketMind: problem with an answer",
                                body = "Question:\n$q\n\nAnswer:\n$a\n\n(What was wrong?)\n",
                            )
                        },
                    )
                    Tab.Library -> LibraryScreen(koinViewModel())
                    Tab.Models -> ModelsScreen(koinViewModel())
                    Tab.Benchmark -> BenchmarkScreen(koinViewModel())
                    Tab.Settings -> SettingsScreen(koinViewModel())
                }
            }
        }
    }
}

package com.akash.pocketmind.sharedapp

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.input.pointer.pointerInput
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import com.akash.pocketmind.coredesignsystem.Hairline
import com.akash.pocketmind.coredesignsystem.PocketMindPalette
import com.akash.pocketmind.coredesignsystem.ScreenHeader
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
    Chat("Chat", PocketIcons.Chat), Library("Library", PocketIcons.Folder), Models("Models", PocketIcons.Cpu),
    Benchmark("Bench", PocketIcons.Clock), Settings("Settings", PocketIcons.Sliders)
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
        // The note editor is full screen: the design hides the bottom bar there.
        var fullScreen by remember { mutableStateOf(false) }
        val reporter = koinInject<ReportSender>()
        val chatListState = androidx.compose.foundation.lazy.rememberLazyListState()
        val chatViewModel: com.akash.pocketmind.featurechat.ChatViewModel = koinViewModel()
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                if (!fullScreen) PocketBottomBar(tab, onSelect = { tab = it })
            },
        ) { padding ->
            // consumeWindowInsets tells children the nav bar area is already handled by this
            // Scaffold's bottomBar padding, so ChatScreen's imePadding() adds only the part of the
            // keyboard that extends past it. Without this the input floats a nav-bar-height gap
            // above the keyboard.
            // Tapping anywhere that isn't a control (taps on buttons/fields are consumed first) drops
            // focus, which also collapses the keyboard.
            val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
            Box(
                Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)
                    .pointerInput(Unit) { detectTapGestures { focusManager.clearFocus() } },
            ) {
                when (tab) {
                    Tab.Chat -> ChatScreen(
                        viewModel = chatViewModel,
                        listState = chatListState,
                        onOpenModels = { tab = Tab.Models },
                        onReportAnswer = { q, a ->
                            reporter.draftEmail(
                                to = "",
                                subject = "PocketMind: problem with an answer",
                                body = "Question:\n$q\n\nAnswer:\n$a\n\n(What was wrong?)\n",
                            )
                        },
                    )
                    Tab.Library -> LibraryScreen(
                        koinViewModel(),
                        onFullScreenChange = { fullScreen = it },
                        onAsk = { id, prompt ->
                            chatViewModel.setScope(id)
                            tab = Tab.Chat
                            if (prompt != null) {
                                chatViewModel.setMode(com.akash.pocketmind.featurechat.ChatMode.Ask)
                                chatViewModel.onInputChange(prompt)
                                chatViewModel.send()
                            }
                        },
                    )
                    Tab.Models -> { ScreenColumn("Models") { ModelsScreen(koinViewModel()) } }
                    Tab.Benchmark -> { ScreenColumn("Benchmark") { BenchmarkScreen(koinViewModel()) } }
                    Tab.Settings -> { ScreenColumn("Settings") { SettingsScreen(koinViewModel()) } }
                }
            }
        }
    }
}

/** Serif screen title + hairline above the screen body (Models, Benchmark, Settings). */
@Composable
private fun ScreenColumn(title: String, content: @Composable () -> Unit) {
    androidx.compose.foundation.layout.Column(Modifier.fillMaxSize()) {
        ScreenHeader(title)
        androidx.compose.foundation.layout.Box(Modifier.weight(1f).padding(top = 12.dp)) { content() }
    }
}

/** 64dp white bar, hairline on top; active tab sits on AccentSoft with AccentText (design tokens). */
@Composable
private fun PocketBottomBar(selected: Tab, onSelect: (Tab) -> Unit) {
    androidx.compose.foundation.layout.Column(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLowest).navigationBarsPadding(),
    ) {
        Hairline()
        androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 4.dp)) {
            Tab.entries.forEach { t ->
                val active = t == selected
                val tint = if (active) MaterialTheme.colorScheme.onPrimaryContainer else PocketMindPalette.InkMuted
                androidx.compose.foundation.layout.Column(
                    Modifier.weight(1f).fillMaxHeight().clickable(onClick = { onSelect(t) }),
                    horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
                    verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
                ) {
                    androidx.compose.foundation.layout.Box(
                        Modifier.height(28.dp).width(52.dp).clip(RoundedCornerShape(10.dp))
                            .background(if (active) MaterialTheme.colorScheme.primaryContainer else androidx.compose.ui.graphics.Color.Transparent),
                        contentAlignment = androidx.compose.ui.Alignment.Center,
                    ) { Icon(t.icon, contentDescription = null, modifier = Modifier.size(20.dp), tint = tint) }
                    Text(
                        t.label, style = MaterialTheme.typography.labelSmall, maxLines = 1, color = tint,
                        fontWeight = if (active) androidx.compose.ui.text.font.FontWeight.SemiBold else androidx.compose.ui.text.font.FontWeight.Normal,
                    )
                }
            }
        }
    }
}

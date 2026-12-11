package com.akash.pocketmind.featurechat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.akash.pocketmind.coredesignsystem.ConfirmDialog
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.unit.sp
import com.akash.pocketmind.coredesignsystem.AppCard
import com.akash.pocketmind.coredesignsystem.Hairline
import com.akash.pocketmind.coredesignsystem.MetricTextStyle
import com.akash.pocketmind.coredesignsystem.PocketMindPalette
import com.akash.pocketmind.coredesignsystem.PocketShapes
import com.akash.pocketmind.coredesignsystem.QuietButton
import com.akash.pocketmind.coredesignsystem.PocketIcons
import com.akash.pocketmind.coremodel.Chunk
import com.akash.pocketmind.coremodel.Message
import com.akash.pocketmind.inferenceapi.FinishReason
import com.akash.pocketmind.inferenceapi.Role

/** A tapped source: the document and every passage of it the answer used, shown in the sheet. */
data class SourcePassage(val title: String, val chunks: List<Chunk>)

/** One source chip: [label] shows on the chip; [title]/[chunks] open in the passage sheet. */
private data class SourceChip(val label: String, val title: String, val chunks: List<Chunk>)

/** Raw per-passage data before grouping. */
private data class SourceChipData(val documentTitle: String?, val chunk: Chunk?, val openLabel: String)

/**
 * Collapses several passages from the same document into one chip, so a four-chunk answer from a
 * single file shows one "Resume" chip, not four look-alikes. Tapping the chip opens all of that
 * document's used passages in the sheet. Long file-name titles are shortened for the chip.
 */
private fun sourceChips(sources: List<SourceChipData>): List<SourceChip> =
    sources.groupBy { it.documentTitle }.map { (title, group) ->
        SourceChip(
            label = shortenSourceTitle(title),
            title = title ?: "Deleted document",
            chunks = group.mapNotNull { it.chunk },
        )
    }

private fun shortenSourceTitle(title: String?, maxChars: Int = 22): String {
    if (title == null) return "Deleted document"
    val clean = title.replace('_', ' ').removeSuffix(".pdf").trim()
    return if (clean.length <= maxChars) clean else clean.take(maxChars).trimEnd() + "…"
}

/** True when the last item's end is within ~96px of the viewport end (or the list is empty). */
private fun nearBottom(state: androidx.compose.foundation.lazy.LazyListState): Boolean {
    val info = state.layoutInfo
    val last = info.visibleItemsInfo.lastOrNull() ?: return true
    return last.index == info.totalItemsCount - 1 && last.offset + last.size - info.viewportEndOffset <= 96
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    viewModel: ChatViewModel,
    onOpenModels: () -> Unit,
    onReportAnswer: (question: String, answer: String) -> Unit,
    modifier: Modifier = Modifier,
    /** Hoisted by the caller so the scroll position survives switching tabs. */
    listState: androidx.compose.foundation.lazy.LazyListState = rememberLazyListState(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val messages by viewModel.messages.collectAsStateWithLifecycle()
    val documents by viewModel.readyDocuments.collectAsStateWithLifecycle()
    val conversations by viewModel.conversationList.collectAsStateWithLifecycle()
    var openSource by remember { mutableStateOf<SourcePassage?>(null) }
    var showHistory by remember { mutableStateOf(false) }
    var firstRun by remember { mutableStateOf(true) }
    // Follow the live answer only while the user is at the bottom; scrolling up to read stops it.
    var follow by remember { mutableStateOf(listState.layoutInfo.totalItemsCount == 0 || !listState.canScrollForward) }
    // Also resume when a fling settles near the bottom.
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }.collect { scrolling -> if (!scrolling && nearBottom(listState)) follow = true }
    }
    val followConnection = remember(listState) {
        object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
            override fun onPreScroll(available: androidx.compose.ui.geometry.Offset, source: androidx.compose.ui.input.nestedscroll.NestedScrollSource): androidx.compose.ui.geometry.Offset {
                // Finger moving down = reading earlier text: stop following immediately.
                if (source == androidx.compose.ui.input.nestedscroll.NestedScrollSource.UserInput && available.y > 0f) follow = false
                return androidx.compose.ui.geometry.Offset.Zero
            }
            override fun onPostScroll(consumed: androidx.compose.ui.geometry.Offset, available: androidx.compose.ui.geometry.Offset, source: androidx.compose.ui.input.nestedscroll.NestedScrollSource): androidx.compose.ui.geometry.Offset {
                if (source != androidx.compose.ui.input.nestedscroll.NestedScrollSource.SideEffect && nearBottom(listState)) follow = true
                return androidx.compose.ui.geometry.Offset.Zero
            }
        }
    }
    val lastIsUser = messages.lastOrNull()?.role == Role.User
    LaunchedEffect(messages.size) { if (lastIsUser) follow = true }

    LaunchedEffect(messages.size, state.live?.text?.length) {
        // Coming back to the tab with a retained list state: keep the user's position.
        if (firstRun) { firstRun = false; if (listState.layoutInfo.totalItemsCount > 0) return@LaunchedEffect }
        if (!follow) return@LaunchedEffect
        val count = messages.size + (if (state.live != null) 1 else 0)
        // Int.MAX_VALUE offset clamps to the very end of a tall last item, so its tail is never clipped.
        if (count > 0) listState.scrollToItem(count - 1, Int.MAX_VALUE)
    }

    Column(modifier.fillMaxSize().statusBarsPadding().imePadding().background(MaterialTheme.colorScheme.background)) {
        val scopeLabel = documents.firstOrNull { it.id == state.scopeDocumentId }?.title
        ChatAppBar(
            title = conversations.firstOrNull { it.id == state.conversationId }?.title ?: "New offline chat",
            scopeLabel = scopeLabel ?: "All library (${documents.size})",
            scopeOptions = listOf<Pair<Long?, String>>(null to "All library (${documents.size})") + documents.map { it.id to it.title },
            onScope = viewModel::setScope,
            onHistory = { showHistory = true },
            onNew = viewModel::newConversation,
            newEnabled = !state.isAnswering,
        )

        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (messages.isEmpty() && state.live == null) {
                ChatEmptyState(onSuggestion = viewModel::onInputChange)
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().nestedScroll(followConnection),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    items(messages, key = { it.id }) { m ->
                        MessageBubble(
                            message = m,
                            onSource = { openSource = it },
                            onReport = {
                                val question = messages.lastOrNull { q -> q.role == Role.User && q.id < m.id }?.text ?: ""
                                onReportAnswer(question, m.text)
                            },
                        )
                    }
                    state.live?.let { live -> item(key = "live") { LiveBubble(live) { openSource = it } } }
                }
            }
        }

        state.error?.let { error ->
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = PocketShapes.Card,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            ) {
                Row(Modifier.padding(start = 16.dp, top = 4.dp, bottom = 4.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(error, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer)
                    if (state.needsModel) QuietButton("Models", onClick = { viewModel.dismissError(); onOpenModels() })
                    QuietButton("OK", onClick = viewModel::dismissError)
                }
            }
        }

        Hairline()
        Row(
            Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLowest)
                .horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            ChatMode.entries.forEach { m ->
                val on = m == state.mode
                Box(
                    Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(8.dp))
                        .background(if (on) MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.Transparent)
                        .clickable { viewModel.setMode(m) }.padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(m.label, style = MaterialTheme.typography.labelMedium, maxLines = 1,
                        color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        Box(Modifier.background(MaterialTheme.colorScheme.surfaceContainerLowest)) { InputBar(
            value = state.input,
            placeholder = state.mode.placeholder,
            onValueChange = viewModel::onInputChange,
            isAnswering = state.isAnswering,
            onSend = viewModel::send,
            onStop = viewModel::stop,
        ) }
    }

    openSource?.let { source ->
        ModalBottomSheet(onDismissRequest = { openSource = null }, containerColor = MaterialTheme.colorScheme.surfaceContainerLowest, shape = PocketShapes.SheetTop) { SourceSheet(source, onClose = { openSource = null }) }
    }
    if (showHistory) {
        ModalBottomSheet(onDismissRequest = { showHistory = false }, containerColor = MaterialTheme.colorScheme.surfaceContainerLowest, shape = PocketShapes.SheetTop) {
            ConversationList(
                conversations = conversations,
                onOpen = { viewModel.openConversation(it); showHistory = false },
                onDelete = viewModel::deleteConversation,
            )
        }
    }
}

@Composable
private fun BrandMark(size: Dp, iconSize: Dp, corner: Dp) {
    Box(
        Modifier.size(size).clip(RoundedCornerShape(corner)).background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Icon(PocketIcons.Sparkle, null, Modifier.size(iconSize), tint = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun ChatAppBar(title: String, scopeLabel: String, scopeOptions: List<Pair<Long?, String>>, onScope: (Long?) -> Unit, onHistory: () -> Unit, onNew: () -> Unit, newEnabled: Boolean) {
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLowest)) {
        Row(
            Modifier.fillMaxWidth().height(64.dp).padding(start = 4.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onHistory, modifier = Modifier.size(44.dp)) { Icon(PocketIcons.Clock, "History", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
            Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("On-device · Offline", style = MetricTextStyle.copy(fontSize = 11.sp), color = PocketMindPalette.InkMuted, maxLines = 1)
            }
            ScopeSelector(scopeLabel, scopeOptions, onScope)
            Spacer(Modifier.width(8.dp))
            IconButton(
                onClick = onNew, enabled = newEnabled, modifier = Modifier.size(44.dp),
            ) { Icon(PocketIcons.Plus, "New chat", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Hairline()
    }
}

@Composable
private fun ChatEmptyState(onSuggestion: (String) -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        BrandMark(64.dp, 32.dp, 20.dp)
        Spacer(Modifier.height(12.dp))
        Text("What can I help with?", style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
        Spacer(Modifier.height(12.dp))
        Text(
            "Private AI that runs entirely on your phone — even in airplane mode.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        listOf(
            Triple(PocketIcons.File, "Summarise a document", "Summarise my document"),
            Triple(PocketIcons.Edit, "Draft an email or message", "Help me write a short, polite email to "),
            Triple(PocketIcons.Chat, "Explain something simply", "Explain in simple words: "),
            Triple(PocketIcons.Sparkle, "Brainstorm ideas", "Give me 5 ideas for "),
        ).forEach { (icon, label, prompt) ->
            Surface(
                onClick = { onSuggestion(prompt) },
                shape = PocketShapes.Card,
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            ) {
                Row(Modifier.padding(start = 12.dp, end = 14.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(36.dp).clip(PocketShapes.Control).background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) { Icon(icon, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary) }
                    Spacer(Modifier.width(12.dp))
                    Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    Icon(PocketIcons.ChevronRight, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.outline)
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(PocketIcons.Lock, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(6.dp))
            Text("Nothing leaves this device", style = MaterialTheme.typography.labelMedium, color = PocketMindPalette.InkMuted)
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun InputBar(value: String, placeholder: String, onValueChange: (String) -> Unit, isAnswering: Boolean, onSend: () -> Unit, onStop: () -> Unit) {
    val canSend = value.isNotBlank()
    Row(
        Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, bottom = 12.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.background)
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(14.dp))
            .padding(start = 14.dp, end = 5.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.weight(1f).padding(vertical = 8.dp),
            textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            maxLines = 5,
            decorationBox = { inner ->
                Box {
                    if (value.isEmpty()) Text(placeholder, style = MaterialTheme.typography.bodyMedium, color = PocketMindPalette.InkMuted)
                    inner()
                }
            },
        )
        Spacer(Modifier.width(8.dp))
        FilledIconButton(
            onClick = if (isAnswering) onStop else onSend,
            enabled = isAnswering || canSend,
            modifier = Modifier.size(44.dp),
            shape = PocketShapes.Control,
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                disabledContentColor = PocketMindPalette.InkMuted,
            ),
        ) {
            Icon(if (isAnswering) PocketIcons.Stop else PocketIcons.ArrowUp, if (isAnswering) "Stop" else "Send", Modifier.size(20.dp))
        }
    }
}

@Composable
private fun ScopeSelector(label: String, options: List<Pair<Long?, String>>, onSelect: (Long?) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val display = if (label.startsWith("All library")) label else shortenSourceTitle(label, maxChars = 16)
    Box {
        Surface(
            onClick = { expanded = true },
            shape = PocketShapes.Control,
            color = if (label.startsWith("All library")) MaterialTheme.colorScheme.surfaceContainerLowest else MaterialTheme.colorScheme.primaryContainer,
            border = BorderStroke(1.dp, if (label.startsWith("All library")) MaterialTheme.colorScheme.outlineVariant else MaterialTheme.colorScheme.primary),
            modifier = Modifier.heightIn(min = 44.dp),
        ) {
            Row(Modifier.padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(PocketIcons.Folder, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(6.dp))
                Text(
                    display, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.widthIn(max = 110.dp),
                )
            }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { (id, title) ->
                DropdownMenuItem(
                    text = { Text(if (title.startsWith("All library")) title else shortenSourceTitle(title, maxChars = 40), maxLines = 2) },
                    onClick = { onSelect(id); expanded = false },
                )
            }
        }
    }
}

@Composable
private fun SourceChipView(chip: SourceChip, number: Int, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.background,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(22.dp).clip(PocketShapes.CitationChip).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
                Text("$number", style = MetricTextStyle.copy(fontSize = 11.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold), color = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Spacer(Modifier.width(10.dp))
            Text(chip.label, style = MaterialTheme.typography.titleSmall.copy(fontSize = 12.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun AssistantRow(content: @Composable ColumnScope.() -> Unit) {
    AppCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp), content = content)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MessageBubble(message: Message, onSource: (SourcePassage) -> Unit, onReport: () -> Unit) {
    val isUser = message.role == Role.User
    var menu by remember { mutableStateOf(false) }
    var confirmReport by remember { mutableStateOf(false) }
    if (isUser) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Box(
                Modifier.widthIn(max = 300.dp)
                    .background(MaterialTheme.colorScheme.surfaceVariant, PocketShapes.Card)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Text(message.text, style = MaterialTheme.typography.bodyLarge)
            }
        }
    } else {
        AssistantRow {
            Text(message.text, style = MaterialTheme.typography.bodyLarge)
            if (message.finishReason == FinishReason.Cancelled) {
                Text(
                    "Stopped", style = MaterialTheme.typography.labelSmall, fontStyle = FontStyle.Italic,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp),
                )
            }
            val tokPerSec = if (message.generatedTokens != null && (message.decodeMs ?: 0L) > 0L)
                (message.generatedTokens!! * 10_000L / message.decodeMs!!) / 10.0 else null
            if (tokPerSec != null || message.ttftMs != null) {
                Spacer(Modifier.height(10.dp))
                Text(
                    listOfNotNull(
                        tokPerSec?.let { "$it tok/s" }, message.ttftMs?.let { "TTFT $it ms" }, message.generatedTokens?.let { "$it tokens" },
                    ).joinToString(" · "),
                    style = MetricTextStyle.copy(fontSize = 11.sp), color = PocketMindPalette.InkMuted,
                )
            }
            val chips = sourceChips(message.sources.map { SourceChipData(it.documentTitle, it.chunk, it.label) })
            if (chips.isNotEmpty()) {
                Spacer(Modifier.height(14.dp))
                Hairline()
                Spacer(Modifier.height(10.dp))
                Text("Sources cited (${chips.size})", style = MaterialTheme.typography.labelMedium, color = PocketMindPalette.InkMuted)
                Spacer(Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    chips.forEachIndexed { i, chip -> SourceChipView(chip, i + 1) { onSource(SourcePassage(chip.title, chip.chunks)) } }
                }
            }
            Box {
                IconButton(onClick = { menu = true }, modifier = Modifier.size(44.dp)) {
                    Text("⋯", style = MaterialTheme.typography.titleMedium, color = PocketMindPalette.InkMuted)
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Report this answer") }, onClick = { menu = false; confirmReport = true })
                }
            }
        }
    }
    if (confirmReport) {
        ConfirmDialog(
            title = "Report this answer?",
            body = "This opens an email draft with only this answer and your question. Nothing is sent unless you send it.",
            confirmLabel = "Open draft",
            onConfirm = onReport,
            onDismiss = { confirmReport = false },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LiveBubble(live: LiveAnswer, onSource: (SourcePassage) -> Unit) {
    // The question is already committed to the message list and rendered there as a user bubble,
    // so this shows only the assistant's in-progress answer (rendering live.question too made
    // every just-sent message appear twice).
    AssistantRow {
        if (live.text.isEmpty()) {
            Text(live.status ?: "Thinking…", style = MaterialTheme.typography.labelMedium, color = PocketMindPalette.InkMuted)
        } else {
            live.status?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimaryContainer) }
            Text(live.text + "▍", style = MaterialTheme.typography.bodyLarge)
        }
        val chips = sourceChips(
            live.sources.map { hit ->
                val openLabel = hit.chunk.page?.let { "${hit.documentTitle}, p. $it" } ?: hit.documentTitle
                SourceChipData(hit.documentTitle, hit.chunk, openLabel)
            },
        )
        if (chips.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            Hairline()
            Spacer(Modifier.height(10.dp))
            Text("Sources cited (${chips.size})", style = MaterialTheme.typography.labelMedium, color = PocketMindPalette.InkMuted)
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                chips.forEachIndexed { i, chip -> SourceChipView(chip, i + 1) { onSource(SourcePassage(chip.title, chip.chunks)) } }
            }
        }
    }
}

@Composable
fun SourceSheet(source: SourcePassage, onClose: () -> Unit = {}) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).verticalScroll(rememberScrollState())) {
        Text("Source", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
        Spacer(Modifier.height(2.dp))
        Text(shortenSourceTitle(source.title, maxChars = 60), style = MaterialTheme.typography.titleMedium)
        Text(
            if (source.chunks.size <= 1) "The passage this answer used" else "${source.chunks.size} passages this answer used",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))
        if (source.chunks.isEmpty()) {
            Text(
                "This document was deleted after the answer was written, so its passage can no longer be shown.",
                style = MaterialTheme.typography.bodyMedium,
            )
        } else {
            source.chunks.forEachIndexed { i, c ->
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(12.dp)) {
                        c.page?.let {
                            Text("Page $it", style = MetricTextStyle, color = PocketMindPalette.InkMuted)
                            Spacer(Modifier.height(4.dp))
                        }
                        Text(c.text.trim(), style = MaterialTheme.typography.bodyMedium)
                    }
                }
                if (i < source.chunks.lastIndex) Spacer(Modifier.height(8.dp))
            }
        }
        Spacer(Modifier.height(16.dp))
        QuietButton("Done", onClick = onClose, modifier = Modifier.align(Alignment.End))
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
fun ConversationList(
    conversations: List<com.akash.pocketmind.coremodel.Conversation>,
    onOpen: (com.akash.pocketmind.coremodel.Conversation) -> Unit,
    onDelete: (Long) -> Unit,
) {
    var confirm by remember { mutableStateOf<Long?>(null) }
    Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
        Text("Conversations", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(16.dp))
        if (conversations.isEmpty()) {
            Text("No conversations yet.", Modifier.padding(16.dp))
        }
        conversations.forEach { c ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { onOpen(c) }, modifier = Modifier.weight(1f)) {
                    Text(c.title, Modifier.fillMaxWidth(), maxLines = 1)
                }
                IconButton(onClick = { confirm = c.id }) {
                    Icon(PocketIcons.Trash, "Delete", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
    confirm?.let { id ->
        ConfirmDialog("Delete conversation?", "Its questions and answers will be removed.", "Delete",
            onConfirm = { onDelete(id) }, onDismiss = { confirm = null })
    }
}

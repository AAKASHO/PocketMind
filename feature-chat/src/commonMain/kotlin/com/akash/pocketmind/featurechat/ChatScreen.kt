package com.akash.pocketmind.featurechat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.akash.pocketmind.coredesignsystem.ConfirmDialog
import com.akash.pocketmind.coredesignsystem.EmptyState
import com.akash.pocketmind.coredesignsystem.Pill
import com.akash.pocketmind.coremodel.Chunk
import com.akash.pocketmind.coremodel.Message
import com.akash.pocketmind.inferenceapi.FinishReason
import com.akash.pocketmind.inferenceapi.Role

/** A passage to show in the source sheet. */
data class SourcePassage(val title: String, val chunk: Chunk?)

/** One source chip: [label] is what the chip shows, [openLabel]/[chunk] what its passage sheet opens. */
private data class SourceChip(val label: String, val openLabel: String, val chunk: Chunk?)

/** Raw per-passage data before grouping. */
private data class SourceChipData(val documentTitle: String?, val chunk: Chunk?, val openLabel: String)

/**
 * Collapses several passages from the same document into one chip (keeping the best-ranked one),
 * so a four-chunk answer from a single file shows one "Resume" chip, not four look-alikes. Long
 * file-name titles are shortened for the chip.
 */
private fun sourceChips(sources: List<SourceChipData>): List<SourceChip> =
    sources.groupBy { it.documentTitle }.map { (title, group) ->
        val best = group.first()
        // One chip per source document, labelled with just the document name -- the passage count
        // is noise to the reader; tapping opens the best-ranked passage.
        SourceChip(label = shortenSourceTitle(title), openLabel = best.openLabel, chunk = best.chunk)
    }

private fun shortenSourceTitle(title: String?, maxChars: Int = 22): String {
    if (title == null) return "Deleted document"
    val clean = title.replace('_', ' ').removeSuffix(".pdf").trim()
    return if (clean.length <= maxChars) clean else clean.take(maxChars).trimEnd() + "…"
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ChatScreen(
    viewModel: ChatViewModel,
    onOpenModels: () -> Unit,
    onReportAnswer: (question: String, answer: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val messages by viewModel.messages.collectAsStateWithLifecycle()
    val documents by viewModel.readyDocuments.collectAsStateWithLifecycle()
    val conversations by viewModel.conversationList.collectAsStateWithLifecycle()
    var openSource by remember { mutableStateOf<SourcePassage?>(null) }
    var showHistory by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    LaunchedEffect(messages.size, state.live?.text?.length) {
        val count = messages.size + (if (state.live != null) 1 else 0)
        if (count > 0) listState.animateScrollToItem(count - 1)
    }

    Column(modifier.fillMaxSize().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            ScopeSelector(
                label = documents.firstOrNull { it.id == state.scopeDocumentId }?.title ?: "All documents",
                options = listOf<Pair<Long?, String>>(null to "All documents") + documents.map { it.id to it.title },
                onSelect = viewModel::setScope,
            )
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { showHistory = true }) { Text("History") }
            TextButton(onClick = viewModel::newConversation, enabled = !state.isAnswering) { Text("New") }
        }
        HorizontalDivider()

        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (messages.isEmpty() && state.live == null) {
                EmptyState(
                    title = "Ask anything",
                    body = "Chat, summarise, rewrite or brainstorm. When your Library has a matching PDF or note, " +
                        "the answer uses it and shows the source. Everything stays on this phone. " +
                        "Answers come from a small on-phone model and can be wrong.",
                )
            } else {
                LazyColumn(state = listState, modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
            Surface(color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(error, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    if (state.needsModel) TextButton(onClick = { viewModel.dismissError(); onOpenModels() }) { Text("Models") }
                    TextButton(onClick = viewModel::dismissError) { Text("OK") }
                }
            }
        }

        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.Bottom) {
            OutlinedTextField(
                value = state.input,
                onValueChange = viewModel::onInputChange,
                modifier = Modifier.weight(1f),
                placeholder = { Text("Ask anything…") },
                maxLines = 4,
            )
            Spacer(Modifier.padding(4.dp))
            // Stop replaces Send while an answer is being written.
            if (state.isAnswering) {
                FilledTonalButton(onClick = viewModel::stop) { Text("Stop") }
            } else {
                Button(onClick = viewModel::send, enabled = state.input.isNotBlank()) { Text("Send") }
            }
        }
    }

    openSource?.let { source ->
        ModalBottomSheet(onDismissRequest = { openSource = null }) { SourceSheet(source) }
    }
    if (showHistory) {
        ModalBottomSheet(onDismissRequest = { showHistory = false }) {
            ConversationList(
                conversations = conversations,
                onOpen = { viewModel.openConversation(it); showHistory = false },
                onDelete = viewModel::deleteConversation,
            )
        }
    }
}

@Composable
private fun ScopeSelector(label: String, options: List<Pair<Long?, String>>, onSelect: (Long?) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        Pill("Search: $label", onClick = { expanded = true })
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { (id, title) ->
                DropdownMenuItem(text = { Text(title) }, onClick = { onSelect(id); expanded = false })
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MessageBubble(message: Message, onSource: (SourcePassage) -> Unit, onReport: () -> Unit) {
    val isUser = message.role == Role.User
    var menu by remember { mutableStateOf(false) }
    var confirmReport by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalAlignment = if (isUser) Alignment.End else Alignment.Start) {
        Box(
            Modifier.widthIn(max = 340.dp)
                .background(
                    if (isUser) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                    RoundedCornerShape(16.dp),
                )
                .padding(12.dp),
        ) {
            Text(message.text, style = MaterialTheme.typography.bodyLarge)
        }
        if (!isUser) {
            if (message.finishReason == FinishReason.Cancelled) {
                Text("Stopped", style = MaterialTheme.typography.labelSmall, fontStyle = FontStyle.Italic,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
                // One chip per source document, not one per passage: several passages from the same
                // file previously rendered as several near-identical chips ("the same attachment
                // multiple times"). Tapping opens the best-ranked passage from that document.
                sourceChips(message.sources.map { SourceChipData(it.documentTitle, it.chunk, it.label) }).forEach { chip ->
                    Pill(chip.label, onClick = { onSource(SourcePassage(chip.openLabel, chip.chunk)) })
                }
                Box {
                    Pill("⋯", onClick = { menu = true })
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("Report this answer") }, onClick = { menu = false; confirmReport = true })
                    }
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
    // so the live bubble shows only the assistant's in-progress answer -- rendering live.question
    // here too made every just-sent message appear twice.
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        Box(Modifier.widthIn(max = 340.dp).background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(16.dp)).padding(12.dp)) {
            Column {
                live.status?.let {
                    Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }
                if (live.text.isNotEmpty()) Text(live.text + "▍", style = MaterialTheme.typography.bodyLarge)
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
            sourceChips(
                live.sources.map { hit ->
                    val openLabel = hit.chunk.page?.let { "${hit.documentTitle}, p. $it" } ?: hit.documentTitle
                    SourceChipData(hit.documentTitle, hit.chunk, openLabel)
                },
            ).forEach { chip ->
                Pill(chip.label, onClick = { onSource(SourcePassage(chip.openLabel, chip.chunk)) })
            }
        }
    }
}

@Composable
fun SourceSheet(source: SourcePassage) {
    Column(Modifier.fillMaxWidth().padding(16.dp).verticalScroll(rememberScrollState())) {
        Text(source.title, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.padding(4.dp))
        Text(
            source.chunk?.text ?: "This document was deleted after the answer was written.",
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(Modifier.padding(16.dp))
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
                TextButton(onClick = { confirm = c.id }) { Text("Delete") }
            }
        }
    }
    confirm?.let { id ->
        ConfirmDialog("Delete conversation?", "Its questions and answers will be removed.", "Delete",
            onConfirm = { onDelete(id) }, onDismiss = { confirm = null })
    }
}

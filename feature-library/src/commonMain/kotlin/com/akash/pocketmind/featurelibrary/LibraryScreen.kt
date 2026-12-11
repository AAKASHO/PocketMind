package com.akash.pocketmind.featurelibrary

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.layout.size
import androidx.compose.ui.text.style.TextOverflow
import com.akash.pocketmind.coredesignsystem.AppCard
import com.akash.pocketmind.coredesignsystem.IconTile
import com.akash.pocketmind.coredesignsystem.PocketIcons
import com.akash.pocketmind.coredesignsystem.ConfirmDialog
import com.akash.pocketmind.coredesignsystem.EmptyState
import com.akash.pocketmind.coredesignsystem.ProgressLine
import com.akash.pocketmind.coredesignsystem.formatBytes
import com.akash.pocketmind.coremodel.DocumentKind

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.akash.pocketmind.coredesignsystem.Hairline
import com.akash.pocketmind.coredesignsystem.MetaText
import com.akash.pocketmind.coredesignsystem.MetricTextStyle
import com.akash.pocketmind.coredesignsystem.PocketMindPalette
import com.akash.pocketmind.coredesignsystem.PocketShapes
import com.akash.pocketmind.coredesignsystem.PrimaryButton
import com.akash.pocketmind.coredesignsystem.QuietButton
import com.akash.pocketmind.coredesignsystem.ScreenHeader
import com.akash.pocketmind.coremodel.Document
import androidx.compose.foundation.horizontalScroll

private enum class LibraryFilter(val label: String) { All("All"), Notes("Notes"), Pdfs("PDFs") }

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    viewModel: LibraryViewModel,
    modifier: Modifier = Modifier,
    onFullScreenChange: (Boolean) -> Unit = {},
    /** Open Chat scoped to a document; [prompt] (optional) is sent straight away. */
    onAsk: (documentId: Long, prompt: String?) -> Unit = { _, _ -> },
) {
    val rows by viewModel.rows.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    var editingNote by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Document?>(null) }
    var chunksFor by remember { mutableStateOf<Document?>(null) }
    var confirmDelete by remember { mutableStateOf<DocumentRow?>(null) }
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(LibraryFilter.All) }
    val snackbar = remember { SnackbarHostState() }
    val pick = rememberDocumentPicker(viewModel::import)

    LaunchedEffect(message) {
        message?.let { snackbar.showSnackbar(it); viewModel.messageShown() }
    }
    LaunchedEffect(editingNote) { onFullScreenChange(editingNote) }

    if (editingNote) {
        val existing = editing
        NoteEditorScreen(
            existing = existing,
            initialText = remember(existing?.id) { existing?.let(viewModel::noteText).orEmpty() },
            loadChunks = { id -> viewModel.chunksOf(id) },
            onSave = { title, text ->
                if (existing == null) viewModel.createNote(title, text) else viewModel.updateNote(existing.id, title, text)
                editingNote = false; editing = null
            },
            onDelete = existing?.let { d -> { viewModel.delete(d.id); editingNote = false; editing = null } },
            onAskNote = existing?.let { d -> { prompt -> editingNote = false; editing = null; onAsk(d.id, prompt) } },
            onCancel = { editingNote = false; editing = null },
            modifier = modifier,
        )
        return
    }

    val notes = rows.count { it.document.kind != DocumentKind.PDF }
    val pdfs = rows.count { it.document.kind == DocumentKind.PDF }
    val visible = rows.filter { r ->
        val d = r.document
        (when (filter) { LibraryFilter.All -> true; LibraryFilter.Notes -> d.kind != DocumentKind.PDF; LibraryFilter.Pdfs -> d.kind == DocumentKind.PDF }) &&
            (query.isBlank() || d.title.contains(query, ignoreCase = true))
    }

    Column(modifier.fillMaxSize()) {
        ScreenHeader(
            title = "Library",
            subtitle = "${rows.size} items · ${rows.filter { it.document.status != com.akash.pocketmind.coremodel.DocumentStatus.IMPORTING }.sumOf { it.document.chunkCount }} chunks",
            trailing = {
                QuietButton("Import", onClick = pick)
                androidx.compose.foundation.layout.Spacer(Modifier.width(4.dp))
                PrimaryButton("+ New note", onClick = { editing = null; editingNote = true }, modifier = Modifier.heightIn(min = 44.dp))
            },
        )
        if (rows.isEmpty()) {
            EmptyState(
                title = "Your library is empty",
                body = "Import a PDF or a text/Markdown file, or write a note. Files are copied into the app and never leave your phone.",
            )
        } else {
            LazyColumn(
                Modifier.weight(1f),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 18.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        SearchField(query) { query = it }
                        Segmented(
                            listOf("All (${rows.size})", "Notes ($notes)", "PDFs ($pdfs)"), LibraryFilter.entries.indexOf(filter),
                        ) { filter = LibraryFilter.entries[it] }
                    }
                }
                items(visible, key = { it.document.id }) { row ->
                    DocumentCard(
                        row,
                        onDelete = { confirmDelete = row },
                        onRetry = { viewModel.retry(row.document.id) },
                        onAsk = { onAsk(row.document.id, "Summarise the key takeaways from \"${row.document.title}\" with citations.") },
                        onPin = { viewModel.togglePin(row.document.id) },
                        onOpen = { if (row.document.kind == DocumentKind.PDF) chunksFor = row.document else { editing = row.document; editingNote = true } },
                    )
                }
            }
        }
        SnackbarHost(snackbar)
    }

    chunksFor?.let { d ->
        var chunks by remember(d.id) { mutableStateOf<List<com.akash.pocketmind.coremodel.Chunk>?>(null) }
        LaunchedEffect(d.id) { chunks = viewModel.chunksOf(d.id) }
        androidx.compose.material3.ModalBottomSheet(
            onDismissRequest = { chunksFor = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest, shape = PocketShapes.SheetTop,
        ) { ChunkList(d.title, chunks) }
    }

    confirmDelete?.let { row ->
        ConfirmDialog(
            title = "Delete “${row.document.title}”?",
            body = "The file, its passages and its search index are removed from this phone. Answers that cited it will show \"Deleted document\".",
            confirmLabel = "Delete",
            onConfirm = { viewModel.delete(row.document.id) },
            onDismiss = { confirmDelete = null },
        )
    }
}

@Composable
private fun SearchField(query: String, onChange: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp)).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(PocketIcons.Search, null, Modifier.size(16.dp), tint = PocketMindPalette.InkMuted)
        androidx.compose.foundation.layout.Spacer(Modifier.width(10.dp))
        BasicTextField(
            value = query, onValueChange = onChange, singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            modifier = Modifier.weight(1f),
            decorationBox = { inner ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) Text("Search titles, notes, or PDFs…", style = MaterialTheme.typography.bodyMedium, color = PocketMindPalette.InkMuted)
                    inner()
                }
            },
        )
    }
}

/** Segmented control: SurfaceSubtle track, white selected segment (tokens). */
@Composable
private fun Segmented(labels: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(11.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        labels.forEachIndexed { i, label ->
            val on = i == selected
            Box(
                Modifier.heightIn(min = 36.dp).clip(RoundedCornerShape(8.dp))
                    .background(if (on) MaterialTheme.colorScheme.surfaceContainerLowest else androidx.compose.ui.graphics.Color.Transparent)
                    .clickable { onSelect(i) }.padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun DocumentCard(row: DocumentRow, onDelete: () -> Unit, onRetry: () -> Unit, onAsk: () -> Unit, onPin: () -> Unit, onOpen: () -> Unit) {
    val d = row.document
    val kind = when (d.kind) { DocumentKind.PDF -> "PDF"; DocumentKind.TEXT -> "Text"; DocumentKind.NOTE -> "Note" }
    AppCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(start = 18.dp, top = 14.dp, end = 8.dp, bottom = 6.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f).clickable(onClick = onOpen).padding(top = 4.dp, end = 8.dp)) {
                    Row {
                        MetaText(kind, row.statusText)
                        if (row.pinned) Text(" · Pinned", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(d.title.replace('_', ' ').removeSuffix(".pdf"), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    row.snippet?.takeIf { it.isNotBlank() }?.let {
                        Spacer(Modifier.height(6.dp))
                        Text(it + "…", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                IconButton(onClick = onPin, modifier = Modifier.size(44.dp)) {
                    Icon(PocketIcons.Pin, if (row.pinned) "Unpin" else "Pin", Modifier.size(18.dp),
                        tint = if (row.pinned) MaterialTheme.colorScheme.onPrimaryContainer else PocketMindPalette.InkMuted)
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(44.dp)) { Icon(PocketIcons.Trash, "Delete", Modifier.size(18.dp), tint = PocketMindPalette.InkMuted) }
            }
            if (row.progress != null || d.status.name == "IMPORTING") {
                Spacer(Modifier.height(6.dp))
                ProgressLine(row.progress)
            }
            Spacer(Modifier.height(8.dp))
            Hairline(Modifier.padding(end = 10.dp))
            Row(Modifier.fillMaxWidth().padding(end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    listOfNotNull(if (d.status == com.akash.pocketmind.coremodel.DocumentStatus.IMPORTING) null else "${d.chunkCount} ${if (d.chunkCount == 1) "chunk" else "chunks"}", if (d.kind == DocumentKind.PDF && d.pageCount > 0) "${d.pageCount} pages" else formatBytes(d.sizeBytes)).joinToString(" · "),
                    style = MetricTextStyle.copy(fontSize = 11.sp), color = PocketMindPalette.InkMuted, modifier = Modifier.weight(1f),
                )
                if (row.canRetry) QuietButton("Retry", onClick = onRetry)
                if (d.status == com.akash.pocketmind.coremodel.DocumentStatus.READY) {
                    QuietButton(if (d.kind == DocumentKind.PDF) "Chunks" else "Edit", onClick = onOpen)
                    QuietButton("Ask", onClick = onAsk)
                }
            }
        }
    }
}

/** Indexed passages of one document, in reading order. */
@Composable
private fun ChunkList(title: String, chunks: List<com.akash.pocketmind.coremodel.Chunk>?) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp).verticalScroll(rememberScrollState())) {
        Text("Indexed passages", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
        Text(title.replace('_', ' ').removeSuffix(".pdf"), style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(12.dp))
        when {
            chunks == null -> Text("Loading…", style = MaterialTheme.typography.bodyMedium, color = PocketMindPalette.InkMuted)
            chunks.isEmpty() -> Text("No passages indexed yet.", style = MaterialTheme.typography.bodyMedium, color = PocketMindPalette.InkMuted)
            else -> chunks.forEach { c ->
                AppCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp)) {
                        Text(listOfNotNull("Chunk ${c.ordinal + 1}", c.page?.let { "page $it" }).joinToString(" · "), style = MetricTextStyle.copy(fontSize = 11.sp), color = PocketMindPalette.InkMuted)
                        Spacer(Modifier.height(4.dp))
                        Text(c.text.trim(), style = MaterialTheme.typography.bodyMedium)
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

/**
 * Note editor (design handoff): full-bleed white, no bottom bar. Back, status and the primary
 * action on top; borderless serif title, hairline, borderless body; a toolbar with the six
 * formatting actions (they insert Markdown). For a saved note it also offers Index preview,
 * Delete, "Ask note" and the three assistant actions, which open Chat scoped to this note.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun NoteEditorScreen(
    onSave: (title: String, text: String) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
    existing: Document? = null,
    initialText: String = "",
    loadChunks: suspend (Long) -> List<com.akash.pocketmind.coremodel.Chunk> = { emptyList() },
    onDelete: (() -> Unit)? = null,
    onAskNote: ((prompt: String?) -> Unit)? = null,
) {
    var title by remember { mutableStateOf(existing?.title.orEmpty()) }
    var body by remember { mutableStateOf(TextFieldValue(initialText)) }
    var showIndex by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val words = body.text.split(Regex("\\s+")).count { it.isNotBlank() }
    val noteTitle = title.ifBlank { "this note" }

    fun insert(prefix: String, suffix: String = "") {
        val t = body.text; val sel = body.selection
        val chosen = t.substring(sel.min, sel.max)
        val atLineStart = sel.min == 0 || t[sel.min - 1] == '\n'
        val lead = if (prefix.endsWith(" ") && !atLineStart) "\n" else ""
        val out = t.substring(0, sel.min) + lead + prefix + chosen + suffix + t.substring(sel.max)
        val cursor = sel.min + lead.length + prefix.length + chosen.length
        body = TextFieldValue(out, TextRange(cursor))
    }

    Column(modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerLowest).statusBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(start = 4.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onCancel, modifier = Modifier.size(44.dp)) { Icon(PocketIcons.ArrowLeft, "Back", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
            Text(
                if (existing == null) "Not saved yet" else "Saved locally · ${existing.chunkCount} ${if (existing.chunkCount == 1) "chunk" else "chunks"}",
                style = MetricTextStyle.copy(fontSize = 11.sp), color = PocketMindPalette.InkMuted, maxLines = 1, modifier = Modifier.weight(1f),
            )
            if (existing != null) QuietButton("Index preview", onClick = { showIndex = true })
            PrimaryButton(if (existing == null) "Save note" else "Save", onClick = { onSave(title, body.text) }, enabled = body.text.isNotBlank(), modifier = Modifier.heightIn(min = 44.dp))
        }
        Hairline()
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MetaText("$words words", if (existing == null) "Draft" else "Note", modifier = Modifier.weight(1f))
                if (onDelete != null) QuietButton("Delete", onClick = { confirmDelete = true })
            }
            Spacer(Modifier.height(8.dp))
            BasicTextField(
                value = title, onValueChange = { title = it },
                textStyle = MaterialTheme.typography.displaySmall.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                modifier = Modifier.fillMaxWidth(),
                decorationBox = { inner ->
                    Box { if (title.isEmpty()) Text("Title", style = MaterialTheme.typography.displaySmall, color = PocketMindPalette.BorderStrong); inner() }
                },
            )
            Spacer(Modifier.height(14.dp))
            Hairline()
            Spacer(Modifier.height(14.dp))
            BasicTextField(
                value = body, onValueChange = { body = it },
                textStyle = TextStyle(
                    fontFamily = com.akash.pocketmind.coredesignsystem.PocketFonts.body, fontSize = 16.sp, lineHeight = 28.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                ),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                modifier = Modifier.fillMaxWidth().heightIn(min = 240.dp),
                decorationBox = { inner ->
                    Box { if (body.text.isEmpty()) Text("Write your note. It is searchable by the assistant once saved.", style = MaterialTheme.typography.bodyLarge, color = PocketMindPalette.InkMuted); inner() }
                },
            )
        }
        Hairline()
        Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background)) {
            if (onAskNote != null) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        "Summarise" to "Summarise the key takeaways from \"$noteTitle\" with citations.",
                        "Rewrite clearer" to "Rewrite \"$noteTitle\" in clearer, tighter prose.",
                        "Next steps" to "List concrete next steps from \"$noteTitle\".",
                    ).forEach { (label, prompt) ->
                        androidx.compose.material3.Surface(
                            onClick = { onAskNote(prompt) }, shape = PocketShapes.Control,
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.heightIn(min = 44.dp),
                        ) { Box(Modifier.padding(horizontal = 14.dp), contentAlignment = Alignment.Center) { Text(label, style = MaterialTheme.typography.labelMedium) } }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                @Composable fun Tool(icon: androidx.compose.ui.graphics.vector.ImageVector?, text: String?, desc: String, action: () -> Unit) {
                    IconButton(onClick = action, modifier = Modifier.size(44.dp)) {
                        if (icon != null) Icon(icon, desc, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        else Text(text.orEmpty(), style = MetricTextStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Tool(null, "H2", "Heading") { insert("## ") }
                Tool(PocketIcons.Bold, null, "Bold") { insert("**", "**") }
                Tool(PocketIcons.List, null, "List") { insert("- ") }
                Tool(PocketIcons.CheckSquare, null, "Checklist") { insert("- [ ] ") }
                Tool(PocketIcons.Quote, null, "Quote") { insert("> ") }
                Tool(PocketIcons.Code, null, "Code") { insert("`", "`") }
            }
        }
    }

    if (showIndex && existing != null) {
        var chunks by remember(existing.id) { mutableStateOf<List<com.akash.pocketmind.coremodel.Chunk>?>(null) }
        LaunchedEffect(existing.id) { chunks = loadChunks(existing.id) }
        androidx.compose.material3.ModalBottomSheet(
            onDismissRequest = { showIndex = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest, shape = PocketShapes.SheetTop,
        ) { ChunkList(existing.title, chunks) }
    }
    if (confirmDelete) {
        ConfirmDialog("Delete this note?", "The note and its search index are removed from this phone.", "Delete",
            onConfirm = { onDelete?.invoke() }, onDismiss = { confirmDelete = false })
    }
}

package com.akash.pocketmind.featurelibrary

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.Card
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
import com.akash.pocketmind.coredesignsystem.ConfirmDialog
import com.akash.pocketmind.coredesignsystem.EmptyState
import com.akash.pocketmind.coredesignsystem.Pill
import com.akash.pocketmind.coredesignsystem.ProgressLine
import com.akash.pocketmind.coredesignsystem.formatBytes
import com.akash.pocketmind.coremodel.DocumentKind

@Composable
fun LibraryScreen(viewModel: LibraryViewModel, modifier: Modifier = Modifier) {
    val rows by viewModel.rows.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    var editingNote by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<DocumentRow?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val pick = rememberDocumentPicker(viewModel::import)

    LaunchedEffect(message) {
        message?.let { snackbar.showSnackbar(it); viewModel.messageShown() }
    }

    if (editingNote) {
        NoteEditorScreen(
            onSave = { title, text -> viewModel.createNote(title, text); editingNote = false },
            onCancel = { editingNote = false },
            modifier = modifier,
        )
        return
    }

    Column(modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = pick, modifier = Modifier.weight(1f)) { Text("Import PDF or text") }
            OutlinedButton(onClick = { editingNote = true }, modifier = Modifier.weight(1f)) { Text("New note") }
        }
        if (rows.isEmpty()) {
            EmptyState(
                title = "Your library is empty",
                body = "Import a PDF or a text/Markdown file, or write a note. Files are copied into the app and never leave your phone.",
            )
        } else {
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(rows, key = { it.document.id }) { row ->
                    DocumentCard(row, onDelete = { confirmDelete = row }, onRetry = { viewModel.retry(row.document.id) })
                }
            }
        }
        SnackbarHost(snackbar)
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
private fun DocumentCard(row: DocumentRow, onDelete: () -> Unit, onRetry: () -> Unit) {
    val d = row.document
    Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Pill(when (d.kind) { DocumentKind.PDF -> "PDF"; DocumentKind.TEXT -> "Text"; DocumentKind.NOTE -> "Note" })
                Spacer(Modifier.padding(4.dp))
                Text(d.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f), maxLines = 2)
            }
            Spacer(Modifier.height(4.dp))
            Text("${row.statusText} · ${formatBytes(d.sizeBytes)}", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (row.progress != null || d.status.name == "IMPORTING") {
                Spacer(Modifier.height(6.dp))
                ProgressLine(row.progress)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                if (row.canRetry) TextButton(onClick = onRetry) { Text("Retry") }
                TextButton(onClick = onDelete) { Text("Delete") }
            }
        }
    }
}

@Composable
fun NoteEditorScreen(onSave: (title: String, text: String) -> Unit, onCancel: () -> Unit, modifier: Modifier = Modifier) {
    var title by remember { mutableStateOf("") }
    var text by remember { mutableStateOf("") }
    Column(modifier.fillMaxSize().padding(12.dp).imePadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("New note", style = MaterialTheme.typography.titleLarge)
        OutlinedTextField(title, { title = it }, Modifier.fillMaxWidth(), label = { Text("Title") }, singleLine = true)
        OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth().weight(1f), label = { Text("Note") })
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onCancel) { Text("Cancel") }
            Button(onClick = { onSave(title, text) }, enabled = text.isNotBlank()) { Text("Save") }
        }
    }
}

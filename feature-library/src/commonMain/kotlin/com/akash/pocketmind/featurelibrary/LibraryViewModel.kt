package com.akash.pocketmind.featurelibrary

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.akash.pocketmind.coremodel.Chunk
import com.akash.pocketmind.coremodel.ChunkRepository
import com.akash.pocketmind.coremodel.Document
import com.akash.pocketmind.coremodel.SettingsRepository
import com.akash.pocketmind.platform.FileOps
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import com.akash.pocketmind.coremodel.DocumentRepository
import com.akash.pocketmind.coremodel.DocumentStatus
import com.akash.pocketmind.ingest.ImportResult
import com.akash.pocketmind.ingest.IngestPipeline
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class DocumentRow(
    val document: Document,
    val statusText: String,
    val progress: Float?,
    val canRetry: Boolean,
    val pinned: Boolean = false,
    /** First lines of the document, shown on the card. */
    val snippet: String? = null,
)

class LibraryViewModel(
    documents: DocumentRepository,
    private val pipeline: IngestPipeline,
    private val chunks: ChunkRepository,
    private val settings: SettingsRepository,
) : ViewModel() {

    /** Card text per document id; loaded once a document is READY. */
    private val snippets = MutableStateFlow<Map<Long, String>>(emptyMap())

    val rows: StateFlow<List<DocumentRow>> = combine(documents.observeAll(), settings.settings, snippets) { list, s, snips ->
        list.map { it.toRow(pinned = it.id in s.pinnedDocumentIds, snippet = snips[it.id]) }
            .sortedByDescending { it.pinned }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    init {
        // Load a short snippet for every READY document that does not have one yet.
        viewModelScope.launch {
            documents.observeAll().collect { list ->
                val missing = list.filter { it.status == DocumentStatus.READY && it.id !in snippets.value }
                if (missing.isEmpty()) return@collect
                val loaded = missing.associate { d ->
                    d.id to chunks.chunksOf(d.id).take(2).joinToString(" ") { it.text.trim() }
                        .replace(Regex("#{1,3}\\s+"), "").replace(Regex("\\s+"), " ").take(160)
                }
                snippets.update { it + loaded }
            }
        }
    }

    fun togglePin(id: Long) = viewModelScope.launch {
        settings.update { s -> s.copy(pinnedDocumentIds = if (id in s.pinnedDocumentIds) s.pinnedDocumentIds - id else s.pinnedDocumentIds + id) }
    }

    /** All passages of a document, for the "Chunks" sheet. */
    suspend fun chunksOf(documentId: Long): List<Chunk> = chunks.chunksOf(documentId)

    /** The text of a saved note, to edit it. */
    fun noteText(document: Document): String = runCatching { FileOps.readText(document.localPath) }.getOrDefault("")

    /** Saving an edited note replaces it: the old note and its index are removed, the new text is indexed. */
    fun updateNote(oldId: Long, title: String, text: String) = viewModelScope.launch {
        if (text.isBlank()) return@launch
        val wasPinned = oldId in settings.settings.first().pinnedDocumentIds
        pipeline.delete(oldId)
        val r = pipeline.createNote(title, text)
        if (r is ImportResult.Added && wasPinned) togglePin(r.documentId)
        if (r is ImportResult.Failed) _message.value = r.message
    }

    private val _message = MutableStateFlow<String?>(null)
    /** One-off message (duplicate, import failed). */
    val message: StateFlow<String?> = _message.asStateFlow()

    fun import(uri: String) = viewModelScope.launch {
        when (val r = pipeline.importFile(uri)) {
            is ImportResult.Added -> _message.value = "Added. Indexing starts now."
            is ImportResult.Duplicate -> _message.value = "“${r.existing.title}” is already in your library."
            is ImportResult.Failed -> _message.value = r.message
        }
    }

    fun createNote(title: String, text: String) = viewModelScope.launch {
        if (text.isBlank()) return@launch
        when (val r = pipeline.createNote(title, text)) {
            is ImportResult.Duplicate -> _message.value = "This note is already in your library."
            is ImportResult.Failed -> _message.value = r.message
            is ImportResult.Added -> Unit
        }
    }

    fun delete(id: Long) = viewModelScope.launch { pipeline.delete(id) }

    fun retry(id: Long) = viewModelScope.launch { pipeline.retry(id) }

    fun messageShown() { _message.value = null }

    companion object {
        /** Status text from design §4.1. */
        fun statusText(d: Document): String = when (d.status) {
            DocumentStatus.IMPORTING -> if (d.chunkCount > 0) "Reading page ${d.indexedChunks} of ${d.chunkCount}" else "Importing"
            DocumentStatus.INDEXING -> "Indexing ${d.indexedChunks}/${d.chunkCount}"
            DocumentStatus.READY -> buildString {
                append("Ready")
                if (d.pageCount > 1) append(" · ${d.pageCount} pages")
            }
            DocumentStatus.NO_TEXT -> "No text found (scanned PDF?)"
            DocumentStatus.FAILED -> "Failed" + (d.errorMessage?.let { ": $it" } ?: "")
        }

        fun Document.toRow(pinned: Boolean = false, snippet: String? = null) = DocumentRow(
            document = this,
            statusText = statusText(this),
            progress = when (status) {
                DocumentStatus.IMPORTING -> if (chunkCount == 0) null else indexedChunks.toFloat() / chunkCount
                DocumentStatus.INDEXING -> if (chunkCount == 0) null else indexedChunks.toFloat() / chunkCount
                else -> 1f
            }.takeIf { status == DocumentStatus.IMPORTING || status == DocumentStatus.INDEXING },
            canRetry = status == DocumentStatus.FAILED,
            pinned = pinned,
            snippet = snippet,
        )
    }
}

package com.akash.pocketmind.featurelibrary

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.akash.pocketmind.coremodel.Document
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

data class DocumentRow(val document: Document, val statusText: String, val progress: Float?, val canRetry: Boolean)

class LibraryViewModel(
    documents: DocumentRepository,
    private val pipeline: IngestPipeline,
) : ViewModel() {

    val rows: StateFlow<List<DocumentRow>> = documents.observeAll()
        .map { list -> list.map { it.toRow() } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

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
            DocumentStatus.IMPORTING -> "Importing"
            DocumentStatus.INDEXING -> "Indexing ${d.indexedChunks}/${d.chunkCount}"
            DocumentStatus.READY -> buildString {
                append("Ready")
                if (d.pageCount > 1) append(" · ${d.pageCount} pages")
            }
            DocumentStatus.NO_TEXT -> "No text found (scanned PDF?)"
            DocumentStatus.FAILED -> "Failed" + (d.errorMessage?.let { ": $it" } ?: "")
        }

        fun Document.toRow() = DocumentRow(
            document = this,
            statusText = statusText(this),
            progress = when (status) {
                DocumentStatus.IMPORTING -> null
                DocumentStatus.INDEXING -> if (chunkCount == 0) null else indexedChunks.toFloat() / chunkCount
                else -> 1f
            }.takeIf { status == DocumentStatus.IMPORTING || status == DocumentStatus.INDEXING },
            canRetry = status == DocumentStatus.FAILED,
        )
    }
}

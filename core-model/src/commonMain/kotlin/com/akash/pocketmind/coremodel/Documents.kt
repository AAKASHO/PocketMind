package com.akash.pocketmind.coremodel

enum class DocumentKind { PDF, TEXT, NOTE }

enum class DocumentStatus { IMPORTING, INDEXING, READY, NO_TEXT, FAILED }

data class Document(
    val id: Long,
    val title: String,
    val kind: DocumentKind,
    val localPath: String,
    val sha256: String,
    val sizeBytes: Long,
    val pageCount: Int,
    val status: DocumentStatus,
    val errorMessage: String?,
    val embeddingModelId: String?,
    val chunkCount: Int,
    /** Chunks embedded so far; drives "Indexing x/y". */
    val indexedChunks: Int,
    val createdAt: Long,
    val updatedAt: Long,
)

/** A passage of a document. [page] is 1-based; null for notes and text files. */
data class Chunk(
    val id: Long,
    val documentId: Long,
    val ordinal: Int,
    val page: Int?,
    val text: String,
)

/** A chunk found by search, with the document title for source chips. */
data class ChunkHit(val chunk: Chunk, val documentTitle: String, val score: Float)

/** A new chunk before it has an id. */
data class NewChunk(val ordinal: Int, val page: Int?, val text: String)

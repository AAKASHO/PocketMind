package com.akash.pocketmind.coremodel

import kotlinx.coroutines.flow.Flow

/**
 * Persistence contracts. Room implementations live in `core-database`; in-memory fakes in
 * `inference-testing` for tests. Features and RAG depend only on these interfaces.
 */
interface DocumentRepository {
    fun observeAll(): Flow<List<Document>>
    suspend fun get(id: Long): Document?
    suspend fun findBySha256(sha256: String): Document?
    suspend fun insert(document: Document): Long
    suspend fun update(document: Document)
    suspend fun updateStatus(id: Long, status: DocumentStatus, errorMessage: String? = null)
    suspend fun updateProgress(id: Long, indexedChunks: Int, chunkCount: Int)
    /** Deletes the document with its chunks, vectors and FTS rows. */
    suspend fun delete(id: Long)
    suspend fun readyDocumentCount(): Int
}

interface ChunkRepository {
    /** Inserts chunks (and their FTS rows); returns ids in the same order. */
    suspend fun insertChunks(documentId: Long, chunks: List<NewChunk>): List<Long>
    suspend fun insertVectors(modelId: String, vectors: Map<Long, FloatArray>)
    suspend fun chunksWithoutVectors(documentId: Long, modelId: String, limit: Int): List<Chunk>
    suspend fun chunkCount(documentId: Long): Int
    /** All vectors for [modelId], optionally only from one document. */
    suspend fun loadVectors(modelId: String, documentId: Long? = null): List<Pair<Long, FloatArray>>
    /** Keyword search (FTS), best first. */
    suspend fun keywordSearch(query: String, limit: Int, documentId: Long? = null): List<Long>
    suspend fun getChunks(ids: List<Long>): List<ChunkHit>
    suspend fun totalChunkCount(): Int
}

interface ConversationRepository {
    fun observeConversations(): Flow<List<Conversation>>
    fun observeMessages(conversationId: Long): Flow<List<Message>>
    suspend fun createConversation(title: String, documentScopeId: Long?): Long
    suspend fun setScope(conversationId: Long, documentScopeId: Long?)
    suspend fun addMessage(message: Message): Long
    suspend fun updateMessage(message: Message)
    suspend fun saveSources(messageId: Long, sources: List<Triple<Int, Long, Float>>)
    /** The latest user question + answer, for optional one-exchange memory. */
    suspend fun lastExchange(conversationId: Long): Pair<Message, Message>?
    suspend fun deleteConversation(id: Long)
}

interface ModelRepository {
    fun observeAll(): Flow<List<InstalledModel>>
    suspend fun get(id: String): InstalledModel?
    suspend fun upsert(model: InstalledModel)
    suspend fun updateProgress(id: String, downloadedBytes: Long, state: ModelState)
}

interface BenchmarkRepository {
    fun observeRuns(): Flow<List<BenchmarkRun>>
    suspend fun insert(run: BenchmarkRun): Long
    suspend fun deleteAll()
}

interface SettingsRepository {
    val settings: Flow<AppSettings>
    suspend fun update(transform: (AppSettings) -> AppSettings)
}

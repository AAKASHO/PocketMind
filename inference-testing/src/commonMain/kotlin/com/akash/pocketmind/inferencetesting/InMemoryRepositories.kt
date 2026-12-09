package com.akash.pocketmind.inferencetesting

import com.akash.pocketmind.coremodel.AppSettings
import com.akash.pocketmind.coremodel.BenchmarkRepository
import com.akash.pocketmind.coremodel.pairExchanges
import com.akash.pocketmind.coremodel.BenchmarkRun
import com.akash.pocketmind.coremodel.Chunk
import com.akash.pocketmind.coremodel.ChunkHit
import com.akash.pocketmind.coremodel.ChunkRepository
import com.akash.pocketmind.coremodel.Conversation
import com.akash.pocketmind.coremodel.ConversationRepository
import com.akash.pocketmind.coremodel.Document
import com.akash.pocketmind.coremodel.DocumentRepository
import com.akash.pocketmind.coremodel.DocumentStatus
import com.akash.pocketmind.coremodel.InstalledModel
import com.akash.pocketmind.coremodel.Message
import com.akash.pocketmind.coremodel.MessageSource
import com.akash.pocketmind.coremodel.ModelRepository
import com.akash.pocketmind.coremodel.ModelState
import com.akash.pocketmind.coremodel.NewChunk
import com.akash.pocketmind.coremodel.SettingsRepository
import com.akash.pocketmind.inferenceapi.Role
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

/*
 * In-memory repositories for tests of RAG, ingest and ViewModels (no SQLite needed).
 * Behaviour mirrors the Room versions closely enough for unit tests; Room itself is tested
 * with instrumented tests on the device.
 */

class InMemoryDocumentRepository(private val chunks: InMemoryChunkRepository? = null) : DocumentRepository {
    val docs = MutableStateFlow<Map<Long, Document>>(emptyMap())
    private var nextId = 1L

    override fun observeAll(): Flow<List<Document>> = docs.map { it.values.sortedByDescending { d -> d.createdAt } }
    override suspend fun get(id: Long) = docs.value[id]
    override suspend fun findBySha256(sha256: String) = docs.value.values.firstOrNull { it.sha256 == sha256 }
    override suspend fun insert(document: Document): Long {
        val id = nextId++
        docs.value = docs.value + (id to document.copy(id = id))
        return id
    }
    override suspend fun update(document: Document) { if (document.id in docs.value) docs.value = docs.value + (document.id to document) }
    override suspend fun updateStatus(id: Long, status: DocumentStatus, errorMessage: String?) {
        docs.value[id]?.let { docs.value = docs.value + (id to it.copy(status = status, errorMessage = errorMessage)) }
    }
    override suspend fun updateProgress(id: Long, indexedChunks: Int, chunkCount: Int) {
        docs.value[id]?.let { docs.value = docs.value + (id to it.copy(indexedChunks = indexedChunks, chunkCount = chunkCount)) }
    }
    override suspend fun delete(id: Long) {
        docs.value = docs.value - id
        chunks?.deleteDocument(id)
    }
    override suspend fun readyDocumentCount() = docs.value.values.count { it.status == DocumentStatus.READY }
}

class InMemoryChunkRepository : ChunkRepository {
    val chunks = mutableMapOf<Long, Chunk>()
    val vectors = mutableMapOf<Pair<String, Long>, FloatArray>()
    var titles: (Long) -> String = { "Doc $it" }
    /** Scripted keyword results; when null, a simple "contains any word" search is used. */
    var keywordResults: List<Long>? = null
    private var nextId = 1L

    override suspend fun insertChunks(documentId: Long, chunks: List<NewChunk>): List<Long> = chunks.map {
        val id = nextId++
        this.chunks[id] = Chunk(id, documentId, it.ordinal, it.page, it.text)
        id
    }
    override suspend fun insertVectors(modelId: String, vectors: Map<Long, FloatArray>) {
        vectors.forEach { (id, v) -> if (id in chunks) this.vectors[modelId to id] = v }
    }
    override suspend fun chunksWithoutVectors(documentId: Long, modelId: String, limit: Int) =
        chunks.values.filter { it.documentId == documentId && (modelId to it.id) !in vectors }.sortedBy { it.ordinal }.take(limit)
    override suspend fun chunkCount(documentId: Long) = chunks.values.count { it.documentId == documentId }
    override suspend fun chunksOf(documentId: Long) = chunks.values.filter { it.documentId == documentId }.sortedBy { it.ordinal }
    override suspend fun loadVectors(modelId: String, documentId: Long?) =
        vectors.filterKeys { it.first == modelId }
            .filter { (key, _) -> documentId == null || chunks[key.second]?.documentId == documentId }
            .map { (key, v) -> key.second to v }
    override suspend fun keywordSearch(query: String, limit: Int, documentId: Long?): List<Long> {
        keywordResults?.let { return it.take(limit) }
        val words = query.lowercase().split(Regex("\\W+")).filter { it.length > 3 }
        return chunks.values.filter { c -> (documentId == null || c.documentId == documentId) && words.any { c.text.lowercase().contains(it) } }
            .map { it.id }.take(limit)
    }
    override suspend fun getChunks(ids: List<Long>) = ids.mapNotNull { id -> chunks[id]?.let { ChunkHit(it, titles(it.documentId), 0f) } }
    override suspend fun totalChunkCount() = chunks.size

    fun deleteDocument(documentId: Long) {
        val ids = chunks.values.filter { it.documentId == documentId }.map { it.id }.toSet()
        ids.forEach { chunks.remove(it) }
        vectors.keys.removeAll { it.second in ids }
    }
}

class InMemoryConversationRepository(private val chunks: InMemoryChunkRepository = InMemoryChunkRepository()) : ConversationRepository {
    private val conversations = MutableStateFlow<Map<Long, Conversation>>(emptyMap())
    val messages = MutableStateFlow<Map<Long, Message>>(emptyMap())
    val sources = MutableStateFlow<Map<Long, List<Triple<Int, Long, Float>>>>(emptyMap())
    private var nextConv = 1L
    private var nextMsg = 1L

    override fun observeConversations() = conversations.map { it.values.sortedByDescending { c -> c.updatedAt } }
    override fun observeMessages(conversationId: Long): Flow<List<Message>> = combine(messages, sources) { all, src ->
        all.values.filter { it.conversationId == conversationId }.sortedBy { it.id }.map { m ->
            m.copy(sources = src[m.id].orEmpty().map { (rank, chunkId, score) ->
                val c = chunks.chunks[chunkId]
                MessageSource(rank, score, chunkId.takeIf { c != null }, c, c?.let { chunks.titles(it.documentId) })
            })
        }
    }
    override suspend fun createConversation(title: String, documentScopeId: Long?): Long {
        val id = nextConv++
        conversations.value = conversations.value + (id to Conversation(id, title, documentScopeId, id, id))
        return id
    }
    override suspend fun setScope(conversationId: Long, documentScopeId: Long?) {
        conversations.value[conversationId]?.let { conversations.value = conversations.value + (conversationId to it.copy(documentScopeId = documentScopeId)) }
    }
    override suspend fun addMessage(message: Message): Long {
        val id = nextMsg++
        messages.value = messages.value + (id to message.copy(id = id))
        return id
    }
    override suspend fun updateMessage(message: Message) { messages.value = messages.value + (message.id to message) }
    override suspend fun saveSources(messageId: Long, sources: List<Triple<Int, Long, Float>>) {
        this.sources.value = this.sources.value + (messageId to sources)
    }
    override suspend fun recentExchanges(conversationId: Long, max: Int): List<Pair<Message, Message>> =
        pairExchanges(messages.value.values.filter { it.conversationId == conversationId }.sortedBy { it.id }, max)
    override suspend fun deleteConversation(id: Long) {
        conversations.value = conversations.value - id
        messages.value = messages.value.filterValues { it.conversationId != id }
    }
}

class InMemoryModelRepository : ModelRepository {
    val models = MutableStateFlow<Map<String, InstalledModel>>(emptyMap())
    override fun observeAll() = models.map { it.values.toList() }
    override suspend fun get(id: String) = models.value[id]
    override suspend fun upsert(model: InstalledModel) { models.value = models.value + (model.id to model) }
    override suspend fun updateProgress(id: String, downloadedBytes: Long, state: ModelState) {
        models.value[id]?.let { models.value = models.value + (id to it.copy(downloadedBytes = downloadedBytes, state = state)) }
    }
}

class InMemoryBenchmarkRepository : BenchmarkRepository {
    val runs = MutableStateFlow<List<BenchmarkRun>>(emptyList())
    override fun observeRuns() = runs
    override suspend fun insert(run: BenchmarkRun): Long {
        val id = runs.value.size + 1L
        runs.value = listOf(run.copy(id = id)) + runs.value
        return id
    }
    override suspend fun deleteAll() { runs.value = emptyList() }
}

class InMemorySettingsRepository(initial: AppSettings = AppSettings()) : SettingsRepository {
    private val state = MutableStateFlow(initial)
    override val settings: Flow<AppSettings> = state
    val current: AppSettings get() = state.value
    override suspend fun update(transform: (AppSettings) -> AppSettings) { state.value = transform(state.value) }
}

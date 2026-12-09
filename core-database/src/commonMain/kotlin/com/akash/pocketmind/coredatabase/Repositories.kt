package com.akash.pocketmind.coredatabase

import com.akash.pocketmind.corecommon.AppClock
import com.akash.pocketmind.coremodel.BenchmarkRepository
import com.akash.pocketmind.coremodel.BenchmarkRun
import com.akash.pocketmind.coremodel.Chunk
import com.akash.pocketmind.coremodel.pairExchanges
import com.akash.pocketmind.coremodel.ChunkHit
import com.akash.pocketmind.coremodel.ChunkRepository
import com.akash.pocketmind.coremodel.Conversation
import com.akash.pocketmind.coremodel.ConversationRepository
import com.akash.pocketmind.coremodel.Document
import com.akash.pocketmind.coremodel.DocumentKind
import com.akash.pocketmind.coremodel.DocumentRepository
import com.akash.pocketmind.coremodel.DocumentStatus
import com.akash.pocketmind.coremodel.InstalledModel
import com.akash.pocketmind.coremodel.Message
import com.akash.pocketmind.coremodel.MessageSource
import com.akash.pocketmind.coremodel.ModelRepository
import com.akash.pocketmind.coremodel.ModelState
import com.akash.pocketmind.coremodel.NewChunk
import com.akash.pocketmind.coremodel.Platform
import com.akash.pocketmind.inferenceapi.FinishReason
import com.akash.pocketmind.inferenceapi.ModelKind
import com.akash.pocketmind.inferenceapi.Role
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

class RoomDocumentRepository(private val db: PocketMindDatabase, private val clock: AppClock) : DocumentRepository {
    private val dao = db.documentDao()
    override fun observeAll(): Flow<List<Document>> = dao.observeAll().map { list -> list.map { it.toDomain() } }
    override suspend fun get(id: Long) = dao.get(id)?.toDomain()
    override suspend fun findBySha256(sha256: String) = dao.findBySha256(sha256)?.toDomain()
    override suspend fun insert(document: Document) = dao.insert(document.toEntity().copy(id = 0))
    override suspend fun update(document: Document) = dao.update(document.toEntity())
    override suspend fun updateStatus(id: Long, status: DocumentStatus, errorMessage: String?) =
        dao.updateStatus(id, status.name, errorMessage, clock.nowMillis())
    override suspend fun updateProgress(id: Long, indexedChunks: Int, chunkCount: Int) =
        dao.updateProgress(id, indexedChunks, chunkCount, clock.nowMillis())
    override suspend fun delete(id: Long) {
        // Explicit chunk delete as well as the FK cascade: the FTS triggers fire per chunk row.
        db.chunkDao().deleteForDocument(id)
        dao.delete(id)
    }
    override suspend fun readyDocumentCount() = dao.readyCount()
}

class RoomChunkRepository(db: PocketMindDatabase) : ChunkRepository {
    private val dao = db.chunkDao()

    override suspend fun insertChunks(documentId: Long, chunks: List<NewChunk>): List<Long> =
        dao.insertAll(chunks.map { ChunkEntity(0, documentId, it.ordinal, it.page, it.text, it.text.length) })

    override suspend fun insertVectors(modelId: String, vectors: Map<Long, FloatArray>) =
        dao.insertVectors(vectors.map { (id, v) -> ChunkVectorEntity(id, modelId, v.size, VectorPacking.pack(v)) })

    override suspend fun chunksWithoutVectors(documentId: Long, modelId: String, limit: Int): List<Chunk> =
        dao.withoutVectors(documentId, modelId, limit).map { Chunk(it.id, it.documentId, it.ordinal, it.page, it.text) }

    override suspend fun chunkCount(documentId: Long) = dao.count(documentId)

    override suspend fun chunksOf(documentId: Long): List<Chunk> =
        dao.forDocument(documentId).map { Chunk(it.id, it.documentId, it.ordinal, it.page, it.text) }

    override suspend fun loadVectors(modelId: String, documentId: Long?): List<Pair<Long, FloatArray>> =
        (if (documentId == null) dao.allVectors(modelId) else dao.vectorsForDocument(modelId, documentId))
            .map { it.chunkId to VectorPacking.unpack(it.vector) }

    override suspend fun keywordSearch(query: String, limit: Int, documentId: Long?): List<Long> {
        val match = FtsQuery.build(query) ?: return emptyList()
        return if (documentId == null) dao.keywordSearch(match, limit) else dao.keywordSearchInDocument(match, limit, documentId)
    }

    override suspend fun getChunks(ids: List<Long>): List<ChunkHit> {
        if (ids.isEmpty()) return emptyList()
        val byId = dao.getWithTitles(ids).associateBy { it.id }
        return ids.mapNotNull { id ->
            byId[id]?.let { ChunkHit(Chunk(it.id, it.documentId, it.ordinal, it.page, it.text), it.title, 0f) }
        }
    }

    override suspend fun totalChunkCount() = dao.totalCount()
}

class RoomConversationRepository(db: PocketMindDatabase, private val clock: AppClock) : ConversationRepository {
    private val dao = db.conversationDao()
    private val chunkDao = db.chunkDao()

    override fun observeConversations(): Flow<List<Conversation>> = dao.observeAll().map { list ->
        list.map { Conversation(it.id, it.title, it.documentScopeId, it.createdAt, it.updatedAt) }
    }

    override fun observeMessages(conversationId: Long): Flow<List<Message>> =
        combine(dao.observeMessages(conversationId), dao.observeSources(conversationId)) { messages, sources ->
            val chunkIds = sources.mapNotNull { it.chunkId }.distinct()
            val chunks = if (chunkIds.isEmpty()) emptyMap() else chunkDao.getWithTitles(chunkIds).associateBy { it.id }
            val byMessage = sources.groupBy { it.messageId }
            messages.map { m ->
                m.toDomain(
                    byMessage[m.id].orEmpty().map { s ->
                        val c = s.chunkId?.let { chunks[it] }
                        MessageSource(
                            rank = s.rank,
                            score = s.score,
                            chunkId = s.chunkId,
                            chunk = c?.let { Chunk(it.id, it.documentId, it.ordinal, it.page, it.text) },
                            documentTitle = c?.title,
                        )
                    },
                )
            }
        }

    override suspend fun createConversation(title: String, documentScopeId: Long?): Long {
        val now = clock.nowMillis()
        return dao.insert(ConversationEntity(0, title, documentScopeId, now, now))
    }

    override suspend fun setScope(conversationId: Long, documentScopeId: Long?) =
        dao.setScope(conversationId, documentScopeId, clock.nowMillis())

    override suspend fun addMessage(message: Message): Long {
        dao.touch(message.conversationId, clock.nowMillis())
        return dao.insertMessage(message.toEntity().copy(id = 0))
    }

    override suspend fun updateMessage(message: Message) = dao.updateMessage(message.toEntity())

    override suspend fun saveSources(messageId: Long, sources: List<Triple<Int, Long, Float>>) =
        dao.insertSources(sources.map { (rank, chunkId, score) -> MessageSourceEntity(messageId, chunkId, rank, score) })

    override suspend fun recentExchanges(conversationId: Long, max: Int): List<Pair<Message, Message>> =
        pairExchanges(dao.lastMessages(conversationId, max * 3).asReversed().map { it.toDomain(emptyList()) }, max)

    override suspend fun deleteConversation(id: Long) = dao.delete(id)
}

class RoomModelRepository(db: PocketMindDatabase) : ModelRepository {
    private val dao = db.modelDao()
    override fun observeAll(): Flow<List<InstalledModel>> = dao.observeAll().map { l -> l.map { it.toDomain() } }
    override suspend fun get(id: String) = dao.get(id)?.toDomain()
    override suspend fun upsert(model: InstalledModel) = dao.upsert(
        ModelEntity(model.id, model.kind.name, model.fileName, model.sizeBytes, model.sha256, model.state.name,
            model.downloadedBytes, model.localPath, model.errorMessage),
    )
    override suspend fun updateProgress(id: String, downloadedBytes: Long, state: ModelState) =
        dao.updateProgress(id, downloadedBytes, state.name)

    private fun ModelEntity.toDomain() = InstalledModel(id, ModelKind.valueOf(kind), fileName, sizeBytes, sha256,
        ModelState.valueOf(state), downloadedBytes, localPath, errorMessage)
}

class RoomBenchmarkRepository(db: PocketMindDatabase) : BenchmarkRepository {
    private val dao = db.benchmarkDao()
    override fun observeRuns(): Flow<List<BenchmarkRun>> = dao.observeAll().map { l -> l.map { it.toDomain() } }
    override suspend fun insert(run: BenchmarkRun) = dao.insert(run.toEntity())
    override suspend fun deleteAll() = dao.deleteAll()

    private fun BenchmarkRunEntity.toDomain() = BenchmarkRun(id, createdAt, Platform.valueOf(platform), appVersion,
        llamaCppCommit, deviceModel, chip, osVersion, totalRamMb, modelId, quant, threads, gpuLayers, contextSize,
        promptTokens, genTokens, loadMs, ttftMs, prefillTokPerSec, genTokPerSec, peakMemoryMb, memoryMetric,
        retrievalMs, chunkCount, thermalNote, notes)

    private fun BenchmarkRun.toEntity() = BenchmarkRunEntity(id, createdAt, platform.name, appVersion,
        llamaCppCommit, deviceModel, chip, osVersion, totalRamMb, modelId, quant, threads, gpuLayers, contextSize,
        promptTokens, genTokens, loadMs, ttftMs, prefillTokPerSec, genTokPerSec, peakMemoryMb, memoryMetric,
        retrievalMs, chunkCount, thermalNote, notes)
}

internal fun DocumentEntity.toDomain() = Document(id, title, DocumentKind.valueOf(kind), localPath, sha256, sizeBytes,
    pageCount, DocumentStatus.valueOf(status), errorMessage, embeddingModelId, chunkCount, indexedChunks, createdAt, updatedAt)

internal fun Document.toEntity() = DocumentEntity(id, title, kind.name, localPath, sha256, sizeBytes, pageCount,
    status.name, errorMessage, embeddingModelId, chunkCount, indexedChunks, createdAt, updatedAt)

internal fun MessageEntity.toDomain(sources: List<MessageSource>) = Message(id, conversationId, Role.valueOf(role), text,
    createdAt, finishReason?.let { FinishReason.valueOf(it) }, modelId, promptTokens, generatedTokens, ttftMs, decodeMs, sources)

internal fun Message.toEntity() = MessageEntity(id, conversationId, role.name, text, createdAt, finishReason?.name,
    modelId, promptTokens, generatedTokens, ttftMs, decodeMs)

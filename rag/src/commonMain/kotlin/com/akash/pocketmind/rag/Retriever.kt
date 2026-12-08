package com.akash.pocketmind.rag

import com.akash.pocketmind.coremodel.ChunkHit
import com.akash.pocketmind.coremodel.ChunkRepository
import com.akash.pocketmind.inferenceapi.EmbeddingEngine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class RetrievalResult(
    /** Top chunks after fusion, best first; ChunkHit.score is the chunk's cosine (0 if keyword-only). */
    val hits: List<ChunkHit>,
    val bestVectorScore: Float,
    val keywordHitCount: Int,
)

/**
 * Hybrid search: vector top-[candidates] + keyword (FTS) top-[candidates], fused with RRF,
 * best [k] kept. The vector index is cached until the set of chunks changes.
 */
class Retriever(
    private val chunks: ChunkRepository,
    private val embedder: EmbeddingEngine,
    private val candidates: Int = 20,
) {
    private val mutex = Mutex()
    private var cacheKey: String? = null
    private var index: VectorIndex = BruteForceVectorIndex(emptyList())

    suspend fun retrieve(question: String, embeddingModelId: String, documentId: Long?, k: Int = 4): RetrievalResult {
        val query = embedder.embedQuery(question)
        val vectorTop = index(embeddingModelId, documentId).search(query, candidates)
        val keywordTop = chunks.keywordSearch(question, candidates, documentId)
        val fused = RankFusion.fuse(listOf(vectorTop.map { it.first }, keywordTop)).take(k)
        val cosine = vectorTop.toMap()
        val hits = chunks.getChunks(fused.map { it.first }).map { it.copy(score = cosine[it.chunk.id] ?: 0f) }
        return RetrievalResult(hits, vectorTop.firstOrNull()?.second ?: 0f, keywordTop.size)
    }

    /** True if any document has been indexed, i.e. a search can find something. */
    suspend fun hasContent(): Boolean = chunks.totalChunkCount() > 0

    /** Forget the cached index (after a document is added or deleted). */
    suspend fun invalidate() = mutex.withLock { cacheKey = null }

    private suspend fun index(modelId: String, documentId: Long?): VectorIndex = mutex.withLock {
        val key = "$modelId/$documentId/${chunks.totalChunkCount()}"
        if (key != cacheKey) {
            index = BruteForceVectorIndex(chunks.loadVectors(modelId, documentId))
            cacheKey = key
        }
        index
    }
}

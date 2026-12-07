package com.akash.pocketmind.inferencellamacpp

import com.akash.pocketmind.inferenceapi.EmbeddingEngine
import com.akash.pocketmind.inferenceapi.LoadConfig
import com.akash.pocketmind.inferenceapi.LocalModel
import com.akash.pocketmind.inferenceapi.ModelLoadException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.sqrt

/**
 * Embeddings with the same llama.cpp runtime (bge-small / MiniLM GGUF). One text per decode,
 * KV cleared between texts, output L2-normalised so cosine similarity = dot product.
 * [queryPrefixFor] gives the model's query instruction (e.g. bge's "Represent this sentence…").
 */
class LlamaEmbeddingEngine(
    private val backend: LlamaBackend,
    private val queryPrefixFor: (modelId: String) -> String = { "" },
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default.limitedParallelism(1),
) : EmbeddingEngine {

    private val mutex = Mutex()
    private var handle: Long = 0
    private var maxTokens: Int = 512
    private var queryPrefix: String = ""
    private var dims: Int = 0

    override val dimensions: Int get() = dims

    override suspend fun load(model: LocalModel, config: LoadConfig) = withContext(dispatcher) {
        mutex.withLock {
            if (handle != 0L) backend.free(handle)
            // Embedding models are small: one batch holds a whole chunk.
            val cfg = config.copy(batchSize = config.contextSize)
            val h = backend.load(model.path, cfg, embeddings = true)
            if (h == 0L) throw ModelLoadException(LlamaInferenceEngine.userMessage(backend.lastError()))
            handle = h
            maxTokens = minOf(backend.contextSize(h), cfg.batchSize)
            dims = backend.embeddingSize(h)
            queryPrefix = queryPrefixFor(model.id)
        }
    }

    override suspend fun unload() = withContext(dispatcher) {
        mutex.withLock {
            if (handle != 0L) backend.free(handle)
            handle = 0
        }
    }

    override suspend fun embed(texts: List<String>): List<FloatArray> = withContext(dispatcher) {
        mutex.withLock { texts.map { currentCoroutineContext().ensureActive(); embedOne(it) } }
    }

    override suspend fun embedQuery(text: String): FloatArray = withContext(dispatcher) {
        mutex.withLock { embedOne(queryPrefix + text) }
    }

    private fun embedOne(text: String): FloatArray {
        check(handle != 0L) { "Embedding model not loaded" }
        var tokens = backend.tokenize(handle, text, addSpecial = true) ?: error(backend.lastError())
        if (tokens.isEmpty()) return FloatArray(dims)
        if (tokens.size > maxTokens) tokens = tokens.copyOf(maxTokens)
        backend.clearKv(handle)
        val rc = backend.decode(handle, tokens, 0, wantOutput = true)
        check(rc == LlamaBackend.DECODE_OK) { backend.lastError() }
        val v = backend.embedding(handle) ?: error(backend.lastError())
        backend.clearKv(handle)
        return normalize(v)
    }

    internal companion object {
        fun normalize(v: FloatArray): FloatArray {
            var sum = 0.0
            for (x in v) sum += x * x
            val norm = sqrt(sum).toFloat()
            if (norm == 0f) return v
            return FloatArray(v.size) { v[it] / norm }
        }
    }
}

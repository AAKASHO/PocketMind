package com.akash.pocketmind.inferencellamacpp

import com.akash.pocketmind.inferenceapi.ChatMessage
import com.akash.pocketmind.inferenceapi.LoadConfig

/**
 * Low-level llama.cpp calls, one implementation per platform: `AndroidLlamaBackend` (JNI) and
 * `IosLlamaBackend` (cinterop). Everything else (batch loop, stop, UTF-8, stats) is shared Kotlin
 * in [LlamaInferenceEngine] and [LlamaEmbeddingEngine]. Design §5.4.
 *
 * Rules for implementations: never throw for bad input; return 0 / null / an error code and keep
 * the reason for [lastError]. Calls on one handle are never concurrent (the engines serialise them).
 */
interface LlamaBackend {
    /** Loads model + context. Returns a handle, or 0 on failure (see [lastError]). */
    fun load(path: String, config: LoadConfig, embeddings: Boolean): Long

    fun free(handle: Long)

    /** Token ids, or null on failure. [addSpecial] adds BOS etc. as the model expects. */
    fun tokenize(handle: Long, text: String, addSpecial: Boolean): IntArray?

    /** Prompt formatted with the model's built-in chat template, or null if it has none. */
    fun applyChatTemplate(handle: Long, messages: List<ChatMessage>): String?

    /**
     * Decodes [tokens] at positions [startPos].. into the KV cache. When [wantOutput], the last
     * token's logits/embedding are kept for [sample] / [embedding].
     * Returns [DECODE_OK], [DECODE_CONTEXT_FULL] or another (error) code.
     */
    fun decode(handle: Long, tokens: IntArray, startPos: Int, wantOutput: Boolean): Int

    /** temperature <= 0 means greedy. seed null means random. */
    fun setSampler(handle: Long, temperature: Float, topP: Float, seed: Int?)

    /** Next token id from the last output, or a negative value on error. */
    fun sample(handle: Long): Int

    fun isEndOfGeneration(handle: Long, token: Int): Boolean

    /** Raw UTF-8 bytes of a token; may be only part of a character. */
    fun tokenPiece(handle: Long, token: Int): ByteArray

    fun clearKv(handle: Long)

    fun contextSize(handle: Long): Int

    fun embeddingSize(handle: Long): Int

    /** Pooled embedding after a [decode] on an embedding context (not normalised), or null. */
    fun embedding(handle: Long): FloatArray?

    fun lastError(): String

    companion object {
        const val DECODE_OK = 0
        const val DECODE_CONTEXT_FULL = 1
    }
}

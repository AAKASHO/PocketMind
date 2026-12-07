package com.akash.pocketmind.inferencellamacpp

import com.akash.pocketmind.inferenceapi.ChatMessage
import com.akash.pocketmind.inferenceapi.LoadConfig

/**
 * Scripted backend for shared engine tests. The prompt tokenizes to one token per character.
 * [pieces] are the bytes of each generated token, in order; after them it returns [eogToken].
 */
class FakeLlamaBackend(
    private val pieces: List<ByteArray> = emptyList(),
    private val contextSize: Int = 2048,
    private val failLoad: String? = null,
    private val embeddingVector: FloatArray = floatArrayOf(3f, 4f),
) : LlamaBackend {
    val eogToken = 999_999
    var decodeCalls = 0; private set
    val decodedBatchSizes = mutableListOf<Int>()
    var clearKvCalls = 0; private set
    var freed = 0; private set
    private var next = 0
    private var error = ""

    override fun load(path: String, config: LoadConfig, embeddings: Boolean): Long {
        if (failLoad != null) { error = failLoad; return 0 }
        return 42
    }
    override fun free(handle: Long) { freed++ }
    override fun tokenize(handle: Long, text: String, addSpecial: Boolean): IntArray =
        IntArray(text.length) { text[it].code }
    override fun applyChatTemplate(handle: Long, messages: List<ChatMessage>): String =
        messages.joinToString("") { it.content }
    override fun decode(handle: Long, tokens: IntArray, startPos: Int, wantOutput: Boolean): Int {
        decodeCalls++
        decodedBatchSizes += tokens.size
        return if (startPos + tokens.size > contextSize) LlamaBackend.DECODE_CONTEXT_FULL else LlamaBackend.DECODE_OK
    }
    override fun setSampler(handle: Long, temperature: Float, topP: Float, seed: Int?) { next = 0 }
    override fun sample(handle: Long): Int = if (next < pieces.size) next++ else eogToken
    override fun isEndOfGeneration(handle: Long, token: Int) = token == eogToken
    override fun tokenPiece(handle: Long, token: Int): ByteArray =
        if (token == eogToken) ByteArray(0) else pieces[token]
    override fun clearKv(handle: Long) { clearKvCalls++ }
    override fun contextSize(handle: Long) = contextSize
    override fun embeddingSize(handle: Long) = embeddingVector.size
    override fun embedding(handle: Long): FloatArray = embeddingVector.copyOf()
    override fun lastError() = error
}

package com.akash.pocketmind.inferencellamacpp

import com.akash.pocketmind.inferenceapi.ChatMessage
import com.akash.pocketmind.inferenceapi.LoadConfig
import com.akash.pocketmind.inferenceapi.Role

/** [LlamaBackend] over JNI. CPU only on Android (design §3.2), so `gpuLayers` is ignored. */
class AndroidLlamaBackend : LlamaBackend {

    private var libraryError: String? = null

    override fun load(path: String, config: LoadConfig, embeddings: Boolean): Long {
        NativeLlama.loadError?.let { libraryError = it; return 0 }
        return NativeLlama.load(path, config.contextSize, config.batchSize, config.threads, embeddings)
    }

    override fun free(handle: Long) = NativeLlama.free(handle)

    override fun tokenize(handle: Long, text: String, addSpecial: Boolean): IntArray? =
        NativeLlama.tokenize(handle, text.encodeToByteArray(), addSpecial)

    override fun applyChatTemplate(handle: Long, messages: List<ChatMessage>): String? {
        val roles = messages.map {
            when (it.role) { Role.System -> "system"; Role.User -> "user"; Role.Assistant -> "assistant" }
        }.toTypedArray()
        val contents = messages.map { it.content.encodeToByteArray() }.toTypedArray()
        return NativeLlama.applyChatTemplate(handle, roles, contents)?.decodeToString()
    }

    override fun decode(handle: Long, tokens: IntArray, startPos: Int, wantOutput: Boolean): Int =
        NativeLlama.decode(handle, tokens, startPos, wantOutput)

    override fun setSampler(handle: Long, temperature: Float, topP: Float, seed: Int?) {
        NativeLlama.setSampler(handle, temperature, topP, seed ?: -1)
    }

    override fun sample(handle: Long): Int = NativeLlama.sample(handle)

    override fun isEndOfGeneration(handle: Long, token: Int): Boolean = NativeLlama.isEndOfGeneration(handle, token)

    override fun tokenPiece(handle: Long, token: Int): ByteArray = NativeLlama.tokenPiece(handle, token) ?: ByteArray(0)

    override fun clearKv(handle: Long) = NativeLlama.clearKv(handle)

    override fun contextSize(handle: Long): Int = NativeLlama.contextSize(handle)

    override fun embeddingSize(handle: Long): Int = NativeLlama.embeddingSize(handle)

    override fun embedding(handle: Long): FloatArray? = NativeLlama.embedding(handle)

    override fun lastError(): String = libraryError ?: NativeLlama.lastError()

    fun systemInfo(): String = NativeLlama.loadError ?: NativeLlama.systemInfo()
}

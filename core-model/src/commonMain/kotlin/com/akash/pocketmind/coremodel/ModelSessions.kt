package com.akash.pocketmind.coremodel

import com.akash.pocketmind.inferenceapi.EmbeddingEngine
import com.akash.pocketmind.inferenceapi.InferenceEngine

data class ReadyChat(val engine: InferenceEngine, val modelId: String, val contextSize: Int)
data class ReadyEmbedder(val engine: EmbeddingEngine, val modelId: String)

/**
 * Loads the active models on demand and keeps them loaded (implemented in shared-app with the
 * model manager and the llama.cpp engines). Throws ModelLoadException with a user-facing message
 * when no model is downloaded or it cannot be loaded.
 */
interface ModelSessions {
    suspend fun chat(): ReadyChat
    suspend fun embedder(): ReadyEmbedder
    /** Frees the chat model (memory warning, model change). */
    suspend fun unloadChat()
}

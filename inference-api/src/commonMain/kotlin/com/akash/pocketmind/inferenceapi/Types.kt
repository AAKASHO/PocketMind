package com.akash.pocketmind.inferenceapi

enum class ModelKind { Chat, Embedding }

/** A model file already on the device. */
data class LocalModel(val id: String, val path: String, val kind: ModelKind)

data class LoadConfig(
    val contextSize: Int = 2048,
    val threads: Int,
    val batchSize: Int = 256,
    /** Layers offloaded to the GPU (iOS Metal). Always 0 on Android (CPU only). */
    val gpuLayers: Int = 0,
)

enum class Role { System, User, Assistant }

data class ChatMessage(val role: Role, val content: String)

/** Messages only; the engine applies the model's own chat template. */
data class ChatRequest(val messages: List<ChatMessage>)

data class SamplingParams(
    val temperature: Float,
    val topP: Float,
    val maxTokens: Int,
    val seed: Int? = null,
    /** Keep generating past end-of-text. Only for benchmarks, so every run produces [maxTokens]. */
    val ignoreEos: Boolean = false,
)

enum class FinishReason { EndOfText, MaxTokens, Cancelled, ContextFull }

data class GenerationStats(
    val promptTokens: Int,
    val generatedTokens: Int,
    val prefillMs: Long,
    val timeToFirstTokenMs: Long,
    val decodeMs: Long,
)

sealed interface GenerationEvent {
    data class PrefillProgress(val done: Int, val total: Int) : GenerationEvent
    data class Token(val text: String) : GenerationEvent
    data class Finished(val reason: FinishReason, val stats: GenerationStats) : GenerationEvent
}

sealed interface EngineState {
    data object Unloaded : EngineState
    data object Loading : EngineState
    data class Ready(val model: LocalModel) : EngineState
    data object Busy : EngineState
    data class Failed(val reason: String) : EngineState
}

/** Thrown by `load` when a model cannot be loaded. The message is shown to the user. */
class ModelLoadException(message: String, cause: Throwable? = null) : Exception(message, cause)

package com.akash.pocketmind.inferenceapi

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * A chat model running on the device. Implementations: llama.cpp (`inference-llamacpp`);
 * later possibly MediaPipe/LiteRT. Features depend only on this interface.
 */
interface InferenceEngine {
    val state: StateFlow<EngineState>

    /** @throws ModelLoadException when the model cannot be loaded (bad file, not enough memory). */
    suspend fun load(model: LocalModel, config: LoadConfig)

    suspend fun unload()

    /**
     * Streams the answer. Cancelling the collecting coroutine stops generation, including
     * during prompt processing; in that case no [GenerationEvent.Finished] is emitted.
     */
    fun generate(request: ChatRequest, params: SamplingParams): Flow<GenerationEvent>

    /** Exact token count with the loaded model's tokenizer. */
    suspend fun countTokens(text: String): Int
}

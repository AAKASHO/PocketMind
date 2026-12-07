package com.akash.pocketmind.inferencetesting

import com.akash.pocketmind.inferenceapi.*

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onCompletion

/** Scripted engine for tests: emits [tokens] one by one, with an optional delay per token. */
class FakeInferenceEngine(
    private val tokens: List<String>,
    private val delayPerTokenMs: Long = 0,
) : InferenceEngine {

    private val _state = MutableStateFlow<EngineState>(EngineState.Unloaded)
    override val state: StateFlow<EngineState> = _state

    /** How many times [generate] was collected. */
    var generateCalls: Int = 0
        private set

    /** The last request passed to [generate]. */
    var lastRequest: ChatRequest? = null
        private set

    private var model: LocalModel? = null

    override suspend fun load(model: LocalModel, config: LoadConfig) {
        this.model = model
        _state.value = EngineState.Ready(model)
    }

    override suspend fun unload() {
        model = null
        _state.value = EngineState.Unloaded
    }

    override fun generate(request: ChatRequest, params: SamplingParams): Flow<GenerationEvent> = flow {
        val loaded = checkNotNull(model) { "FakeInferenceEngine: load() was not called" }
        generateCalls++
        lastRequest = request
        _state.value = EngineState.Busy
        val promptTokens = request.messages.sumOf { countTokens(it.content) }
        emit(GenerationEvent.PrefillProgress(promptTokens, promptTokens))
        val toEmit = tokens.take(params.maxTokens)
        toEmit.forEach { token ->
            if (delayPerTokenMs > 0) delay(delayPerTokenMs)
            emit(GenerationEvent.Token(token))
        }
        val reason = if (tokens.size > params.maxTokens) FinishReason.MaxTokens else FinishReason.EndOfText
        emit(
            GenerationEvent.Finished(
                reason,
                GenerationStats(
                    promptTokens = promptTokens,
                    generatedTokens = toEmit.size,
                    prefillMs = 0,
                    timeToFirstTokenMs = delayPerTokenMs,
                    decodeMs = delayPerTokenMs * toEmit.size,
                ),
            ),
        )
        _state.value = EngineState.Ready(loaded)
    }.onCompletion { model?.let { _state.value = EngineState.Ready(it) } }

    /** Rough estimate: one token per 4 characters. */
    override suspend fun countTokens(text: String): Int = (text.length + 3) / 4
}

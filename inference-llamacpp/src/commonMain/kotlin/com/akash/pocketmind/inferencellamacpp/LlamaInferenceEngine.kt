package com.akash.pocketmind.inferencellamacpp

import com.akash.pocketmind.inferenceapi.ChatMessage
import com.akash.pocketmind.inferenceapi.ChatRequest
import com.akash.pocketmind.inferenceapi.EngineState
import com.akash.pocketmind.inferenceapi.FinishReason
import com.akash.pocketmind.inferenceapi.GenerationEvent
import com.akash.pocketmind.inferenceapi.GenerationStats
import com.akash.pocketmind.inferenceapi.InferenceEngine
import com.akash.pocketmind.inferenceapi.LoadConfig
import com.akash.pocketmind.inferenceapi.LocalModel
import com.akash.pocketmind.inferenceapi.ModelLoadException
import com.akash.pocketmind.inferenceapi.Role
import com.akash.pocketmind.inferenceapi.SamplingParams
import com.akash.pocketmind.inferenceapi.Utf8StreamDecoder
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.time.TimeSource

/** Thrown when native generation fails for a reason other than a stop or a full context. */
class GenerationException(message: String) : Exception(message)

/**
 * The chat engine on both platforms: the streaming loop written once over [LlamaBackend].
 * All native calls run on one serial [dispatcher] (llama contexts are not thread-safe).
 * Stop = cancel the collector: checked between every prefill batch and every token; afterwards
 * the KV cache is cleared and the model stays loaded. Design §5.4.
 */
class LlamaInferenceEngine(
    private val backend: LlamaBackend,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default.limitedParallelism(1),
) : InferenceEngine {

    private val _state = MutableStateFlow<EngineState>(EngineState.Unloaded)
    override val state: StateFlow<EngineState> = _state.asStateFlow()

    private val mutex = Mutex()
    private var handle: Long = 0
    private var model: LocalModel? = null
    private var batchSize: Int = 256

    override suspend fun load(model: LocalModel, config: LoadConfig) = withContext(dispatcher) {
        mutex.withLock {
            freeLocked()
            _state.value = EngineState.Loading
            val h = backend.load(model.path, config, embeddings = false)
            if (h == 0L) {
                val reason = backend.lastError()
                _state.value = EngineState.Failed(reason)
                throw ModelLoadException(userMessage(reason))
            }
            handle = h
            this@LlamaInferenceEngine.model = model
            batchSize = config.batchSize
            _state.value = EngineState.Ready(model)
        }
    }

    override suspend fun unload() = withContext(dispatcher) {
        mutex.withLock { freeLocked() }
    }

    private fun freeLocked() {
        if (handle != 0L) backend.free(handle)
        handle = 0
        model = null
        _state.value = EngineState.Unloaded
    }

    override suspend fun countTokens(text: String): Int = withContext(dispatcher) {
        mutex.withLock {
            check(handle != 0L) { "No model loaded" }
            backend.tokenize(handle, text, addSpecial = false)?.size
                ?: throw GenerationException(backend.lastError())
        }
    }

    override fun generate(request: ChatRequest, params: SamplingParams): Flow<GenerationEvent> = flow {
        mutex.withLock {
            val h = handle
            val loaded = model
            check(h != 0L && loaded != null) { "No model loaded" }
            _state.value = EngineState.Busy
            try {
                runGeneration(h, request, params)
            } finally {
                backend.clearKv(h)
                _state.value = EngineState.Ready(loaded)
            }
        }
    }
        // Rendezvous: the native loop never runs ahead of the collector, so a stop lands fast.
        .buffer(Channel.RENDEZVOUS)
        .flowOn(dispatcher)

    private suspend fun kotlinx.coroutines.flow.FlowCollector<GenerationEvent>.runGeneration(
        h: Long,
        request: ChatRequest,
        params: SamplingParams,
    ) {
        val clock = TimeSource.Monotonic
        val start = clock.markNow()
        val prompt = backend.applyChatTemplate(h, request.messages) ?: chatMl(request.messages)
        val tokens = backend.tokenize(h, prompt, addSpecial = true)
            ?: throw GenerationException(backend.lastError())
        val contextSize = backend.contextSize(h)
        backend.clearKv(h)

        fun stats(generated: Int, prefillMs: Long, ttftMs: Long, decodeMs: Long) =
            GenerationStats(tokens.size, generated, prefillMs, ttftMs, decodeMs)

        if (tokens.size >= contextSize) {
            emit(GenerationEvent.Finished(FinishReason.ContextFull, stats(0, 0, 0, 0)))
            return
        }

        // Prefill in batches; a stop lands within one batch.
        emit(GenerationEvent.PrefillProgress(0, tokens.size))
        var pos = 0
        while (pos < tokens.size) {
            currentCoroutineContext().ensureActive()
            val end = minOf(pos + batchSize, tokens.size)
            val rc = backend.decode(h, tokens.copyOfRange(pos, end), pos, wantOutput = end == tokens.size)
            if (rc == LlamaBackend.DECODE_CONTEXT_FULL) {
                emit(GenerationEvent.Finished(FinishReason.ContextFull, stats(0, 0, 0, 0)))
                return
            }
            if (rc != LlamaBackend.DECODE_OK) throw GenerationException(backend.lastError())
            pos = end
            emit(GenerationEvent.PrefillProgress(pos, tokens.size))
        }
        val prefillMs = start.elapsedNow().inWholeMilliseconds

        // Decode one token at a time; a stop lands within one token.
        backend.setSampler(h, params.temperature, params.topP, params.seed)
        val decoder = Utf8StreamDecoder()
        var generated = 0
        var ttftMs = 0L
        var nextPos = tokens.size
        val reason: FinishReason
        while (true) {
            currentCoroutineContext().ensureActive()
            if (generated >= params.maxTokens) { reason = FinishReason.MaxTokens; break }
            val token = backend.sample(h)
            if (token < 0) throw GenerationException(backend.lastError())
            if (!params.ignoreEos && backend.isEndOfGeneration(h, token)) { reason = FinishReason.EndOfText; break }
            generated++
            if (generated == 1) ttftMs = start.elapsedNow().inWholeMilliseconds
            val text = decoder.feed(backend.tokenPiece(h, token))
            if (text.isNotEmpty()) emit(GenerationEvent.Token(text))
            if (nextPos + 1 >= contextSize) { reason = FinishReason.ContextFull; break }
            val rc = backend.decode(h, intArrayOf(token), nextPos, wantOutput = true)
            if (rc == LlamaBackend.DECODE_CONTEXT_FULL) { reason = FinishReason.ContextFull; break }
            if (rc != LlamaBackend.DECODE_OK) throw GenerationException(backend.lastError())
            nextPos++
        }
        val tail = decoder.flush()
        if (tail.isNotEmpty()) emit(GenerationEvent.Token(tail))
        val totalMs = start.elapsedNow().inWholeMilliseconds
        emit(GenerationEvent.Finished(reason, stats(generated, prefillMs, ttftMs, totalMs - ttftMs)))
    }

    internal companion object {
        /** Fallback when the GGUF has no usable template. Qwen2.5 uses ChatML. */
        fun chatMl(messages: List<ChatMessage>): String = buildString {
            messages.forEach { m ->
                val role = when (m.role) { Role.System -> "system"; Role.User -> "user"; Role.Assistant -> "assistant" }
                append("<|im_start|>").append(role).append('\n').append(m.content).append("<|im_end|>\n")
            }
            append("<|im_start|>assistant\n")
        }

        fun userMessage(reason: String): String = when {
            reason.contains("not found") -> "The model file is missing. Download it again from the Models screen."
            reason.contains("GGUF") || reason.contains("corrupt") ->
                "The model file is damaged. Delete it and download it again."
            reason.contains("memory") -> "Not enough free memory to load this model. Try a smaller model."
            else -> "Could not load the model ($reason)."
        }
    }
}

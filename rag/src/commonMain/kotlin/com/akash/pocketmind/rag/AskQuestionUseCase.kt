package com.akash.pocketmind.rag

import com.akash.pocketmind.coremodel.ChunkHit
import com.akash.pocketmind.inferenceapi.FinishReason
import com.akash.pocketmind.inferenceapi.GenerationEvent
import com.akash.pocketmind.inferenceapi.GenerationStats
import com.akash.pocketmind.inferenceapi.InferenceEngine
import com.akash.pocketmind.inferenceapi.SamplingParams
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

sealed interface AnswerEvent {
    data object Searching : AnswerEvent
    /** Sources chosen for the prompt, best first; shown under the answer. */
    data class Sources(val hits: List<ChunkHit>) : AnswerEvent
    data class ReadingSources(val done: Int, val total: Int) : AnswerEvent
    data class Token(val text: String) : AnswerEvent
    data class Finished(val reason: FinishReason, val stats: GenerationStats?) : AnswerEvent
    /** Nothing relevant was found; the LLM was not called. */
    data class NotFound(val message: String) : AnswerEvent
}

data class AskOptions(
    val embeddingModelId: String,
    val documentScopeId: Long?,
    val sampling: SamplingParams,
    val previousExchange: Pair<String, String>? = null,
    val topK: Int = 4,
    /** Best cosine below this and no keyword hit → "not found" (tuned with the eval set). */
    val threshold: Float = 0.35f,
)

/**
 * Embed question → hybrid search → threshold check → grounded prompt within budget → stream.
 * Cancelling the collector stops generation (Stop button). Design §5.5.
 */
class AskQuestionUseCase(
    private val retriever: Retriever,
    private val engine: InferenceEngine,
    private val contextSize: Int = 2048,
) {
    operator fun invoke(question: String, options: AskOptions): Flow<AnswerEvent> = flow {
        emit(AnswerEvent.Searching)
        val result = retriever.retrieve(question, options.embeddingModelId, options.documentScopeId, options.topK)
        if (result.hits.isEmpty() || (result.bestVectorScore < options.threshold && result.keywordHitCount == 0)) {
            emit(AnswerEvent.NotFound(PromptBuilder.NOT_FOUND))
            return@flow
        }
        val prompt = PromptBuilder(contextSize) { engine.countTokens(it) }
            .build(question, result.hits, options.sampling.maxTokens, options.previousExchange)
        emit(AnswerEvent.Sources(prompt.usedChunks))
        engine.generate(prompt.request, options.sampling).collect { event ->
            when (event) {
                is GenerationEvent.PrefillProgress -> emit(AnswerEvent.ReadingSources(event.done, event.total))
                is GenerationEvent.Token -> emit(AnswerEvent.Token(event.text))
                is GenerationEvent.Finished -> emit(AnswerEvent.Finished(event.reason, event.stats))
            }
        }
    }
}

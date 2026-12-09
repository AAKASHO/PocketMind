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
}

data class AskOptions(
    /** Search model, or null to skip document search (empty library / general chat). */
    val embeddingModelId: String?,
    /** One document to talk to (its passages are always used), or null for all documents. */
    val documentScopeId: Long?,
    val sampling: SamplingParams,
    /** Earlier question + answer pairs of this chat, oldest first; trimmed to fit the context. */
    val history: List<Pair<String, String>> = emptyList(),
    val topK: Int = 4,
    /**
     * All-documents scope: passages are added only if the best cosine reaches this or a keyword
     * matched; otherwise it is a plain chat answer. Provisional: on the first device test (resume,
     * bge-small) related questions scored 0.52-0.63 and a plain greeting ("yo") scored 0.50 -- the
     * two ranges are too close for a clean cut, so the margin above is intentional, not just
     * rounding up. Tune with the eval set once there is more than one data point per side.
     */
    val relevance: Float = 0.58f,
)

/**
 * General assistant with optional grounding: search the user's documents (if any), add the
 * relevant passages as numbered sources, otherwise answer as a normal chat. Then stream.
 * Cancelling the collector stops generation (Stop button). Design §5.5.
 */
class AskQuestionUseCase(
    private val retriever: Retriever,
    private val engine: InferenceEngine,
    private val contextSize: Int = 2048,
) {
    private companion object {
        const val MIN_SEARCH_CHARS = 4
    }

    operator fun invoke(question: String, options: AskOptions): Flow<AnswerEvent> = flow {
        // A few words of filler ("hi", "yo", "thanks") are chitchat, not a question about the
        // library: skip search outright so a short embedding-score coincidence can never pull in
        // sources that have nothing to do with it (see the `relevance` doc above).
        val worthSearching = options.documentScopeId != null || question.trim().length >= MIN_SEARCH_CHARS
        val hits = options.embeddingModelId?.takeIf { worthSearching }?.let { modelId ->
            emit(AnswerEvent.Searching)
            val result = retriever.retrieve(question, modelId, options.documentScopeId, options.topK)
            val relevant = options.documentScopeId != null ||
                result.bestVectorScore >= options.relevance || result.keywordHitCount > 0
            if (relevant) result.hits else emptyList()
        }.orEmpty()
        val prompt = PromptBuilder(contextSize) { engine.countTokens(it) }
            .build(question, hits, options.sampling.maxTokens, options.history)
        if (prompt.usedChunks.isNotEmpty()) emit(AnswerEvent.Sources(prompt.usedChunks))
        engine.generate(prompt.request, options.sampling).collect { event ->
            when (event) {
                is GenerationEvent.PrefillProgress -> emit(AnswerEvent.ReadingSources(event.done, event.total))
                is GenerationEvent.Token -> emit(AnswerEvent.Token(event.text))
                is GenerationEvent.Finished -> emit(AnswerEvent.Finished(event.reason, event.stats))
            }
        }
    }
}

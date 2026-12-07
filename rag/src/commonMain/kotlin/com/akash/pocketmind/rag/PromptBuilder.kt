package com.akash.pocketmind.rag

import com.akash.pocketmind.coremodel.ChunkHit
import com.akash.pocketmind.inferenceapi.ChatMessage
import com.akash.pocketmind.inferenceapi.ChatRequest
import com.akash.pocketmind.inferenceapi.Role

data class BuiltPrompt(val request: ChatRequest, val usedChunks: List<ChunkHit>, val usedPreviousExchange: Boolean, val tokens: Int)

/**
 * Builds the grounded prompt within the context budget (design §5.5, 2048 tokens):
 * system ~120, chunks 4 × ~250, previous exchange 0–200, question, answer reserve.
 * Uses the engine's exact token count; drops the previous exchange first, then the
 * lowest-ranked chunks, until it fits.
 */
class PromptBuilder(
    private val contextSize: Int = 2048,
    private val countTokens: suspend (String) -> Int,
) {
    suspend fun build(
        question: String,
        chunks: List<ChunkHit>,
        answerReserve: Int,
        previous: Pair<String, String>? = null,
    ): BuiltPrompt {
        // Chat template overhead (role markers) per message.
        val templateOverhead = 16
        val budget = contextSize - answerReserve - templateOverhead
        var used = chunks
        var usePrevious = previous != null
        while (true) {
            val request = request(question, used, if (usePrevious) previous else null)
            var total = 0
            for (m in request.messages) total += countTokens(m.content) + 4
            if (total <= budget || (used.isEmpty() && !usePrevious)) {
                return BuiltPrompt(request, used, usePrevious, total)
            }
            if (usePrevious) usePrevious = false else used = used.dropLast(1)
        }
    }

    private fun request(question: String, chunks: List<ChunkHit>, previous: Pair<String, String>?): ChatRequest {
        val sources = chunks.mapIndexed { i, hit ->
            val where = hit.chunk.page?.let { "${hit.documentTitle}, page $it" } ?: hit.documentTitle
            "[${i + 1}] ($where)\n${hit.chunk.text}"
        }.joinToString("\n\n")
        val messages = buildList {
            add(ChatMessage(Role.System, SYSTEM_PROMPT))
            if (previous != null) {
                add(ChatMessage(Role.User, previous.first))
                add(ChatMessage(Role.Assistant, previous.second))
            }
            add(ChatMessage(Role.User, "Sources:\n$sources\n\nQuestion: $question"))
        }
        return ChatRequest(messages)
    }

    companion object {
        const val NOT_FOUND = "I couldn't find this in your documents."

        val SYSTEM_PROMPT = """
            You are PocketMind, an assistant that answers questions about the user's own documents.
            Use only the numbered sources given with the question. Do not use outside knowledge.
            If the sources do not contain the answer, reply exactly: $NOT_FOUND
            Keep the answer short and cite sources like [1] or [2].
        """.trimIndent()
    }
}

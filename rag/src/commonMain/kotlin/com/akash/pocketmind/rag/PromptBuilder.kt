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
            add(ChatMessage(Role.User, if (chunks.isEmpty()) question else "Sources:\n$sources\n\nQuestion: $question"))
        }
        return ChatRequest(messages)
    }

    companion object {
        /** The fixed reply older versions gave; such answers are never sent back as context. */
        const val NOT_FOUND = "I couldn't find this in your documents."

        val SYSTEM_PROMPT = """
            You are PocketMind, a helpful assistant that runs offline on the user's phone.
            Help with whatever the user asks: questions, summaries, rewriting, ideas and conversation.
            Sometimes the message includes numbered sources from the user's own documents. When they are relevant, write a full answer in your own words and add a citation like [1] after the sentence it supports. Never answer with only a citation marker and nothing else. If the sources do not cover the question, say so briefly, then help as best you can.
            You have no internet and your knowledge stops at a cutoff date, so for people currently in office, recent events, prices or dates, say your information may be out of date.
            Be concise: a short paragraph or a few bullets, never repeat a point. If you are not sure about a fact, say so instead of guessing.
        """.trimIndent()
    }
}

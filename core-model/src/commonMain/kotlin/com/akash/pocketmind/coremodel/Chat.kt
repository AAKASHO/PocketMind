package com.akash.pocketmind.coremodel

import com.akash.pocketmind.inferenceapi.FinishReason
import com.akash.pocketmind.inferenceapi.Role

data class Conversation(
    val id: Long,
    val title: String,
    /** Search only this document; null = all documents. */
    val documentScopeId: Long?,
    val createdAt: Long,
    val updatedAt: Long,
)

data class Message(
    val id: Long,
    val conversationId: Long,
    val role: Role,
    val text: String,
    val createdAt: Long,
    val finishReason: FinishReason?,
    val modelId: String?,
    val promptTokens: Int?,
    val generatedTokens: Int?,
    val ttftMs: Long?,
    val decodeMs: Long?,
    val sources: List<MessageSource> = emptyList(),
)

/** A passage cited under an answer. [chunk] is null if its document was deleted since. */
data class MessageSource(
    val rank: Int,
    val score: Float,
    val chunkId: Long?,
    val chunk: Chunk?,
    val documentTitle: String?,
) {
    /**
     * Short label for a source chip. Includes a snippet of the passage, not just the
     * document/page: two chunks from the same page of a one-page document would otherwise show
     * an identical label ("Resume, p. 1" three times), with no way to tell them apart before
     * tapping. The snippet makes each chip distinct at a glance.
     */
    val label: String
        get() = when {
            chunk == null || documentTitle == null -> "Deleted document"
            else -> {
                val where = chunk.page?.let { "$documentTitle, p. $it" } ?: documentTitle
                "$where \u2014 ${snippet(chunk.text)}"
            }
        }

    private fun snippet(text: String, maxChars: Int = 26): String {
        val oneLine = text.trim().replace(Regex("\\s+"), " ")
        if (oneLine.length <= maxChars) return oneLine
        val cut = oneLine.substring(0, maxChars)
        val lastSpace = cut.lastIndexOf(' ')
        return (if (lastSpace > maxChars / 2) cut.substring(0, lastSpace) else cut) + "\u2026"
    }
}

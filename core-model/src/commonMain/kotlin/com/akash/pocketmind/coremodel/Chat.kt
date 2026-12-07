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
    val label: String
        get() = when {
            chunk == null || documentTitle == null -> "Deleted document"
            chunk.page != null -> "$documentTitle, p. ${chunk.page}"
            else -> documentTitle
        }
}

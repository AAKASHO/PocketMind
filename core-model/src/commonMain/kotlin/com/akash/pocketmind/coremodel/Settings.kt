package com.akash.pocketmind.coremodel

enum class AnswerLength(val maxTokens: Int) { SHORT(256), MEDIUM(400), LONG(512) }

data class AppSettings(
    /** CPU threads for inference (Android). 0 = default chosen from the benchmark. */
    val threads: Int = 0,
    /** Metal GPU offload (iOS). */
    val useGpu: Boolean = true,
    val temperature: Float = 0.2f,
    val wifiOnlyDownloads: Boolean = true,
    val answerLength: AnswerLength = AnswerLength.MEDIUM,
    /** Send the previous question and answer with a new question (design §4.2). Off by default: small models copy it. */
    val includePreviousExchange: Boolean = false,
    val activeChatModelId: String? = null,
    val activeEmbeddingModelId: String? = null,
    val firstRunDone: Boolean = false,
)

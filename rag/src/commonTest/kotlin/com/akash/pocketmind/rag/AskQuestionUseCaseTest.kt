package com.akash.pocketmind.rag

import com.akash.pocketmind.coremodel.Chunk
import com.akash.pocketmind.coremodel.ChunkHit
import com.akash.pocketmind.coremodel.NewChunk
import com.akash.pocketmind.inferenceapi.LoadConfig
import com.akash.pocketmind.inferenceapi.LocalModel
import com.akash.pocketmind.inferenceapi.ModelKind
import com.akash.pocketmind.inferenceapi.SamplingParams
import com.akash.pocketmind.inferencetesting.FakeEmbeddingEngine
import com.akash.pocketmind.inferencetesting.FakeInferenceEngine
import com.akash.pocketmind.inferencetesting.InMemoryChunkRepository
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class AskQuestionUseCaseTest {
    private val params = SamplingParams(temperature = 0f, topP = 1f, maxTokens = 400)

    private suspend fun setup(questionVector: FloatArray, keywordHits: List<Long> = emptyList()): Triple<AskQuestionUseCase, FakeInferenceEngine, InMemoryChunkRepository> {
        val chunks = InMemoryChunkRepository().apply { keywordResults = keywordHits }
        val ids = chunks.insertChunks(1, listOf(NewChunk(0, 3, "The router resets with the pin button."), NewChunk(1, 4, "Warranty is two years.")))
        chunks.insertVectors("emb", mapOf(ids[0] to floatArrayOf(1f, 0f), ids[1] to floatArrayOf(0f, 1f)))
        val embedder = FakeEmbeddingEngine(2, mapOf("how to reset?" to questionVector, "weather?" to questionVector))
        val engine = FakeInferenceEngine(listOf("Press ", "the pin [1]."))
        engine.load(LocalModel("chat", "/x", ModelKind.Chat), LoadConfig(threads = 2))
        return Triple(AskQuestionUseCase(Retriever(chunks, embedder), engine), engine, chunks)
    }

    @Test
    fun relevantQuestion_streamsAnswer_withSourcesBestFirst() = runTest {
        val (ask, engine, _) = setup(floatArrayOf(0.9f, 0.1f))
        val events = ask("how to reset?", AskOptions("emb", null, params)).toList()
        assertIs<AnswerEvent.Searching>(events.first())
        val sources = events.filterIsInstance<AnswerEvent.Sources>().single().hits
        assertEquals(3, sources.first().chunk.page)
        assertEquals("Press the pin [1].", events.filterIsInstance<AnswerEvent.Token>().joinToString("") { it.text })
        assertIs<AnswerEvent.Finished>(events.last())
        assertEquals(1, engine.generateCalls)
        assertTrue(engine.lastRequest!!.messages.last().content.contains("pin button"))
    }

    @Test
    fun noRelevantContent_answersGenerally_withoutSources() = runTest {
        val (ask, engine, _) = setup(floatArrayOf(-0.7f, -0.7f))
        val events = ask("weather?", AskOptions("emb", null, params)).toList()
        assertTrue(events.none { it is AnswerEvent.Sources })
        assertIs<AnswerEvent.Finished>(events.last())
        assertEquals(1, engine.generateCalls)
        assertEquals("weather?", engine.lastRequest!!.messages.last().content)
    }

    @Test
    fun scopedToOneDocument_alwaysUsesItsPassages() = runTest {
        val (ask, engine, _) = setup(floatArrayOf(-0.7f, -0.7f))
        val events = ask("weather?", AskOptions("emb", documentScopeId = 1, sampling = params)).toList()
        assertTrue(events.filterIsInstance<AnswerEvent.Sources>().single().hits.isNotEmpty())
        assertTrue(engine.lastRequest!!.messages.last().content.contains("Sources:"))
    }

    @Test
    fun noSearchModel_skipsSearch_andStillAnswers() = runTest {
        val (ask, engine, _) = setup(floatArrayOf(0.9f, 0.1f))
        val events = ask("how to reset?", AskOptions(null, null, params)).toList()
        assertTrue(events.none { it is AnswerEvent.Sources })
        assertEquals("how to reset?", engine.lastRequest!!.messages.last().content)
    }

    @Test
    fun systemPrompt_isGeneral_notDocumentOnly() {
        assertTrue(!PromptBuilder.SYSTEM_PROMPT.contains("reply exactly"))
        assertTrue(!PromptBuilder.SYSTEM_PROMPT.contains("Do not use outside knowledge"))
    }

    @Test
    fun systemPrompt_admitsOutdatedKnowledge_andForbidsRepeats() {
        assertTrue(PromptBuilder.SYSTEM_PROMPT.contains("out of date"))
        assertTrue(PromptBuilder.SYSTEM_PROMPT.contains("never repeat"))
    }

    @Test
    fun lowVectorScore_butKeywordHit_stillAnswers() = runTest {
        val (ask, engine, chunks) = setup(floatArrayOf(-0.7f, -0.7f), keywordHits = listOf(1L))
        ask("weather?", AskOptions("emb", null, params)).toList()
        assertEquals(1, engine.generateCalls)
        assertTrue(chunks.chunks.isNotEmpty())
    }

    @Test
    fun promptFitsBudget_dropsLowestRankedChunks() = runTest {
        val hits = (1..4).map { ChunkHit(Chunk(it.toLong(), 1, it, it, "x".repeat(2000)), "Doc", 0.9f) }
        // 4 tokens per char-quad estimate: each chunk ≈ 500 tokens. Budget 2048 - 512 reserve.
        val built = PromptBuilder(2048) { (it.length + 3) / 4 }.build("q?", hits, answerReserve = 512)
        assertTrue(built.tokens <= 2048 - 512)
        assertEquals(listOf(1L, 2L), built.usedChunks.map { it.chunk.id })
    }

    @Test
    fun shortGreeting_skipsSearchEntirely_evenIfEmbeddingLooksSimilar() = runTest {
        // "hi" scored ~0.5 against a real resume on device -- close enough to a real question's
        // 0.52-0.63 to cross a naive threshold. It must never even search, regardless of score.
        val (ask, engine, _) = setup(floatArrayOf(0.95f, 0.05f))
        val events = ask("hi", AskOptions("emb", null, params)).toList()
        assertTrue(events.none { it is AnswerEvent.Searching })
        assertTrue(events.none { it is AnswerEvent.Sources })
        assertEquals(1, engine.generateCalls)
    }

    @Test
    fun borderlineVectorScore_belowMargin_isTreatedAsChitchatNotDocumentMatch() = runTest {
        // 0.5 dot product is the exact score a plain greeting got on device; a real question must
        // clear a visible margin above it, not just barely tie with chitchat.
        val (ask, engine, _) = setup(floatArrayOf(0.5f, 0.0f))
        val events = ask("weather?", AskOptions("emb", null, params)).toList()
        assertTrue(events.none { it is AnswerEvent.Sources })
        assertEquals(1, engine.generateCalls)
    }

    @Test
    fun promptDropsPreviousExchangeBeforeChunks() = runTest {
        val hits = (1..3).map { ChunkHit(Chunk(it.toLong(), 1, it, null, "y".repeat(1600)), "Doc", 0.9f) }
        val previous = listOf("old question" to "z".repeat(2000))
        val built = PromptBuilder(2048) { (it.length + 3) / 4 }.build("q?", hits, 400, previous)
        assertEquals(0, built.usedHistory)
        assertEquals(3, built.usedChunks.size)
    }

    @Test
    fun history_keepsOrder_andDropsOldestFirstWhenFull() = runTest {
        val history = (1..4).map { "q$it" to "a$it " + "w".repeat(1500) }
        val built = PromptBuilder(2048) { (it.length + 3) / 4 }.build("now?", emptyList(), 400, history)
        val users = built.request.messages.filter { it.role == com.akash.pocketmind.inferenceapi.Role.User }.map { it.content }
        assertTrue(built.usedHistory in 1..3)
        assertEquals("q4", users[users.size - 2])
        assertEquals("now?", users.last())
    }

    @Test
    fun history_allKept_whenItFits() = runTest {
        val history = (1..3).map { "q$it" to "a$it" }
        val built = PromptBuilder(2048) { (it.length + 3) / 4 }.build("now?", emptyList(), 400, history)
        assertEquals(3, built.usedHistory)
        assertEquals(1 + 6 + 1, built.request.messages.size)
    }
}

package com.akash.pocketmind.inferenceapi

import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FakeInferenceEngineTest {

    private val model = LocalModel(id = "fake", path = "/dev/null", kind = ModelKind.Chat)
    private val req = ChatRequest(listOf(ChatMessage(Role.User, "hi")))
    private val params = SamplingParams(temperature = 0f, topP = 1f, maxTokens = 16)

    @Test
    fun `fake engine streams tokens then finishes`() = runTest {
        val engine = FakeInferenceEngine(listOf("Hel", "lo"))
        engine.load(model, LoadConfig(threads = 4))
        val events = engine.generate(req, params).toList()
        assertEquals(listOf("Hel", "lo"), events.filterIsInstance<GenerationEvent.Token>().map { it.text })
        val finished = events.last() as GenerationEvent.Finished
        assertEquals(FinishReason.EndOfText, finished.reason)
        assertEquals(2, finished.stats.generatedTokens)
        assertEquals(1, engine.generateCalls)
    }

    @Test
    fun `stops at maxTokens`() = runTest {
        val engine = FakeInferenceEngine(listOf("a", "b", "c"))
        engine.load(model, LoadConfig(threads = 4))
        val events = engine.generate(req, params.copy(maxTokens = 2)).toList()
        assertEquals(2, events.filterIsInstance<GenerationEvent.Token>().size)
        assertEquals(FinishReason.MaxTokens, (events.last() as GenerationEvent.Finished).reason)
    }

    @Test
    fun `state moves through load busy and unload`() = runTest {
        val engine = FakeInferenceEngine(listOf("x"))
        assertEquals(EngineState.Unloaded, engine.state.value)
        engine.load(model, LoadConfig(threads = 4))
        assertEquals(EngineState.Ready(model), engine.state.value)
        engine.generate(req, params).toList()
        assertEquals(EngineState.Ready(model), engine.state.value)
        engine.unload()
        assertEquals(EngineState.Unloaded, engine.state.value)
    }

    @Test
    fun `cancelling the collector stops tokens and returns to Ready`() = runTest {
        val engine = FakeInferenceEngine(listOf("a", "b", "c", "d"), delayPerTokenMs = 50)
        engine.load(model, LoadConfig(threads = 4))
        val seen = mutableListOf<GenerationEvent>()
        val job = launch { engine.generate(req, params).collect { seen += it } }
        advanceTimeBy(120)
        job.cancel()
        job.join()
        val tokens = seen.filterIsInstance<GenerationEvent.Token>().map { it.text }
        assertEquals(listOf("a", "b"), tokens)
        assertTrue(seen.none { it is GenerationEvent.Finished })
        assertEquals(EngineState.Ready(model), engine.state.value)
    }

    @Test
    fun `fake embedding is normalised and deterministic`() = runTest {
        val embedder = FakeEmbeddingEngine(dimensions = 8)
        val (a, b) = embedder.embed(listOf("same text", "same text"))
        assertEquals(8, a.size)
        assertTrue(a.contentEquals(b))
        val norm = kotlin.math.sqrt(a.sumOf { (it * it).toDouble() })
        assertEquals(1.0, norm, 1e-5)
    }

    @Test
    fun `fake embedding uses scripted vectors`() = runTest {
        val v = floatArrayOf(1f, 0f, 0f)
        val embedder = FakeEmbeddingEngine(dimensions = 3, vectors = mapOf("cat" to v))
        assertTrue(embedder.embedQuery("cat").contentEquals(v))
    }
}

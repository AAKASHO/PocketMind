package com.akash.pocketmind.inferencellamacpp

import com.akash.pocketmind.inferenceapi.ChatMessage
import com.akash.pocketmind.inferenceapi.ChatRequest
import com.akash.pocketmind.inferenceapi.EngineState
import com.akash.pocketmind.inferenceapi.FinishReason
import com.akash.pocketmind.inferenceapi.GenerationEvent
import com.akash.pocketmind.inferenceapi.LoadConfig
import com.akash.pocketmind.inferenceapi.LocalModel
import com.akash.pocketmind.inferenceapi.ModelKind
import com.akash.pocketmind.inferenceapi.ModelLoadException
import com.akash.pocketmind.inferenceapi.Role
import com.akash.pocketmind.inferenceapi.SamplingParams
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

class LlamaInferenceEngineTest {
    private val model = LocalModel("qwen-test", "/models/q.gguf", ModelKind.Chat)
    private val greedy = SamplingParams(temperature = 0f, topP = 1f, maxTokens = 64)
    private fun pieces(vararg s: String) = s.map { it.encodeToByteArray() }
    private fun request(prompt: String) = ChatRequest(listOf(ChatMessage(Role.User, prompt)))

    private suspend fun TestScope.loadedEngine(backend: FakeLlamaBackend, batch: Int = 256): LlamaInferenceEngine {
        val engine = LlamaInferenceEngine(backend, StandardTestDispatcher(testScheduler))
        engine.load(model, LoadConfig(threads = 4, batchSize = batch))
        return engine
    }

    @Test
    fun streamsTokensThenFinishesWithEndOfText() = runTest {
        val backend = FakeLlamaBackend(pieces("Hel", "lo"))
        val engine = loadedEngine(backend)
        val events = engine.generate(request("hi"), greedy).toList()
        assertEquals("Hello", events.filterIsInstance<GenerationEvent.Token>().joinToString("") { it.text })
        val finished = assertIs<GenerationEvent.Finished>(events.last())
        assertEquals(FinishReason.EndOfText, finished.reason)
        assertEquals(2, finished.stats.generatedTokens)
        assertEquals(2, finished.stats.promptTokens)
        assertEquals(EngineState.Ready(model), engine.state.value)
    }

    @Test
    fun prefillRunsInBatches_andReportsProgress() = runTest {
        val backend = FakeLlamaBackend(pieces("x"))
        val engine = loadedEngine(backend, batch = 4)
        val events = engine.generate(request("abcdefghij"), greedy).toList()
        val progress = events.filterIsInstance<GenerationEvent.PrefillProgress>().map { it.done }
        assertEquals(listOf(0, 4, 8, 10), progress)
        assertEquals(listOf(4, 4, 2), backend.decodedBatchSizes.take(3))
    }

    @Test
    fun stopDuringPrefill_stopsWithinOneBatch_andEngineStaysReady() = runTest {
        val backend = FakeLlamaBackend(pieces("a"))
        val engine = loadedEngine(backend, batch = 10)
        val longPrompt = "p".repeat(1000) // 100 batches
        val job = launch {
            engine.generate(request(longPrompt), greedy).collect {
                if (it is GenerationEvent.PrefillProgress && it.done >= 10) cancel()
            }
        }
        job.join()
        assertTrue(backend.decodeCalls <= 2, "decoded ${backend.decodeCalls} batches after stop")
        assertTrue(backend.clearKvCalls >= 1)
        assertEquals(EngineState.Ready(model), engine.state.value)
        // Engine is usable straight away.
        val again = engine.generate(request("hi"), greedy).toList()
        assertIs<GenerationEvent.Finished>(again.last())
    }

    @Test
    fun stopDuringDecode_noFinishedEvent() = runTest {
        val backend = FakeLlamaBackend(pieces("a", "b", "c", "d", "e"))
        val engine = loadedEngine(backend)
        val seen = mutableListOf<GenerationEvent>()
        val job = launch {
            engine.generate(request("hi"), greedy).collect {
                seen += it
                if (it is GenerationEvent.Token && it.text == "b") cancel()
            }
        }
        job.join()
        assertEquals(listOf("a", "b"), seen.filterIsInstance<GenerationEvent.Token>().map { it.text })
        assertTrue(seen.none { it is GenerationEvent.Finished })
        assertEquals(EngineState.Ready(model), engine.state.value)
    }

    @Test
    fun splitEmoji_isDecodedWhole() = runTest {
        val emoji = "😀".encodeToByteArray()
        val backend = FakeLlamaBackend(listOf(emoji.copyOfRange(0, 1), emoji.copyOfRange(1, 4), "!".encodeToByteArray()))
        val engine = loadedEngine(backend)
        val tokens = engine.generate(request("hi"), greedy).toList().filterIsInstance<GenerationEvent.Token>()
        assertEquals(listOf("😀", "!"), tokens.map { it.text })
    }

    @Test
    fun maxTokens_finishesWithMaxTokens() = runTest {
        val engine = loadedEngine(FakeLlamaBackend(pieces("a", "b", "c")))
        val events = engine.generate(request("hi"), greedy.copy(maxTokens = 2)).toList()
        assertEquals(FinishReason.MaxTokens, assertIs<GenerationEvent.Finished>(events.last()).reason)
        assertEquals(2, events.filterIsInstance<GenerationEvent.Token>().size)
    }

    @Test
    fun ignoreEos_keepsGeneratingUntilMaxTokens() = runTest {
        val engine = loadedEngine(FakeLlamaBackend(pieces("a")))
        val events = engine.generate(request("hi"), greedy.copy(maxTokens = 5, ignoreEos = true)).toList()
        val finished = assertIs<GenerationEvent.Finished>(events.last())
        assertEquals(FinishReason.MaxTokens, finished.reason)
        assertEquals(5, finished.stats.generatedTokens)
    }

    @Test
    fun promptLongerThanContext_finishesWithContextFull_withoutDecoding() = runTest {
        val backend = FakeLlamaBackend(pieces("a"), contextSize = 8)
        val engine = loadedEngine(backend)
        val events = engine.generate(request("this prompt is too long"), greedy).toList()
        assertEquals(FinishReason.ContextFull, assertIs<GenerationEvent.Finished>(events.single()).reason)
        assertEquals(0, backend.decodeCalls)
    }

    @Test
    fun contextFillsDuringDecode_finishesWithContextFull() = runTest {
        val backend = FakeLlamaBackend(List(20) { "t".encodeToByteArray() }, contextSize = 6)
        val engine = loadedEngine(backend)
        val events = engine.generate(request("abc"), greedy).toList()
        assertEquals(FinishReason.ContextFull, assertIs<GenerationEvent.Finished>(events.last()).reason)
    }

    @Test
    fun loadFailure_throwsModelLoadException_stateFailed() = runTest {
        val engine = LlamaInferenceEngine(FakeLlamaBackend(failLoad = "not a GGUF file"), StandardTestDispatcher(testScheduler))
        val e = assertFailsWith<ModelLoadException> { engine.load(model, LoadConfig(threads = 2)) }
        assertTrue(e.message!!.contains("damaged"))
        assertIs<EngineState.Failed>(engine.state.value)
    }

    @Test
    fun unload_freesNativeHandle() = runTest {
        val backend = FakeLlamaBackend()
        val engine = loadedEngine(backend)
        engine.unload()
        assertEquals(1, backend.freed)
        assertEquals(EngineState.Unloaded, engine.state.value)
    }

    @Test
    fun chatMlFallback_formatsRoles() {
        val text = LlamaInferenceEngine.chatMl(listOf(ChatMessage(Role.System, "s"), ChatMessage(Role.User, "u")))
        assertEquals("<|im_start|>system\ns<|im_end|>\n<|im_start|>user\nu<|im_end|>\n<|im_start|>assistant\n", text)
    }

    @Test
    fun embeddingEngine_normalisesAndAddsQueryPrefix() = runTest {
        val backend = FakeLlamaBackend(embeddingVector = floatArrayOf(3f, 4f))
        val engine = LlamaEmbeddingEngine(backend, { "query: " }, StandardTestDispatcher(testScheduler))
        engine.load(LocalModel("bge", "/m/bge.gguf", ModelKind.Embedding), LoadConfig(contextSize = 512, threads = 2))
        val v = engine.embedQuery("cats")
        assertEquals(0.6f, v[0], 1e-6f)
        assertEquals(0.8f, v[1], 1e-6f)
        assertEquals(1.0, sqrt(v.sumOf { (it * it).toDouble() }), 1e-6)
        assertEquals(2, engine.dimensions)
    }
}

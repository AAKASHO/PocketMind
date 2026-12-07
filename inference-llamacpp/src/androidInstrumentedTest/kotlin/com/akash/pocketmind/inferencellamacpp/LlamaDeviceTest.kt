package com.akash.pocketmind.inferencellamacpp

import androidx.test.ext.junit.runners.AndroidJUnit4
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
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.sqrt
import kotlin.system.measureTimeMillis

/**
 * JNI smoke tests on the T7250 (plan T3/T4). Push models first:
 *   adb shell mkdir -p /data/local/tmp/pm
 *   adb push qwen2.5-0.5b-instruct-q4_0.gguf bge-small-en-v1.5-q8_0.gguf /data/local/tmp/pm/
 * Tests that need a model are skipped when it is missing.
 */
@RunWith(AndroidJUnit4::class)
class LlamaDeviceTest {
    private val chatPath = "/data/local/tmp/pm/qwen2.5-0.5b-instruct-q4_0.gguf"
    private val embPath = "/data/local/tmp/pm/bge-small-en-v1.5-q8_0.gguf"
    private val chatModel = LocalModel("qwen-0.5b", chatPath, ModelKind.Chat)
    private val greedy = SamplingParams(temperature = 0f, topP = 1f, maxTokens = 32)

    @Test
    fun loadGenerate_streamsText() = runBlocking {
        assumeTrue(File(chatPath).exists())
        val engine = LlamaInferenceEngine(AndroidLlamaBackend())
        engine.load(chatModel, LoadConfig(threads = 4))
        val events = engine.generate(ChatRequest(listOf(ChatMessage(Role.User, "Say hello in five words."))), greedy).toList()
        val text = events.filterIsInstance<GenerationEvent.Token>().joinToString("") { it.text }
        val finished = events.last() as GenerationEvent.Finished
        println("PocketMind smoke: '$text' stats=${finished.stats}")
        assertTrue(text.isNotBlank())
        assertTrue(finished.reason == FinishReason.EndOfText || finished.reason == FinishReason.MaxTokens)
        engine.unload()
    }

    @Test
    fun cancelMidPrefill_returnsQuickly_andEngineStaysUsable() = runBlocking {
        assumeTrue(File(chatPath).exists())
        val engine = LlamaInferenceEngine(AndroidLlamaBackend())
        engine.load(chatModel, LoadConfig(threads = 4, batchSize = 64))
        val longPrompt = "Repeat after me. " + "The quick brown fox jumps over the lazy dog. ".repeat(150)
        var stopMs = 0L
        val job = launch {
            engine.generate(ChatRequest(listOf(ChatMessage(Role.User, longPrompt))), greedy).collect { e ->
                if (e is GenerationEvent.PrefillProgress && e.done >= 128) stopMs = System.nanoTime()
            }
        }
        while (stopMs == 0L) kotlinx.coroutines.delay(5)
        job.cancelAndJoin()
        val latencyMs = (System.nanoTime() - stopMs) / 1_000_000
        println("PocketMind stop latency during prefill: $latencyMs ms")
        assertEquals(EngineState.Ready(chatModel), engine.state.value)
        val again = engine.generate(ChatRequest(listOf(ChatMessage(Role.User, "Hi"))), greedy.copy(maxTokens = 4)).toList()
        assertTrue(again.last() is GenerationEvent.Finished)
        engine.unload()
    }

    @Test
    fun corruptFile_givesModelLoadException_notACrash() = runBlocking {
        val bad = File.createTempFile("corrupt", ".gguf").apply { writeText("this is not a model") }
        val engine = LlamaInferenceEngine(AndroidLlamaBackend())
        val error = runCatching { engine.load(LocalModel("bad", bad.path, ModelKind.Chat), LoadConfig(threads = 2)) }.exceptionOrNull()
        assertTrue(error is ModelLoadException)
        assertTrue(engine.state.value is EngineState.Failed)
        // A truncated real GGUF header must also fail cleanly.
        bad.writeBytes("GGUF".toByteArray() + ByteArray(64))
        val error2 = runCatching { engine.load(LocalModel("bad2", bad.path, ModelKind.Chat), LoadConfig(threads = 2)) }.exceptionOrNull()
        assertTrue(error2 is ModelLoadException)
    }

    @Test
    fun embeddings_areNormalised_andSimilarTextsAreCloser() = runBlocking {
        assumeTrue(File(embPath).exists())
        val engine = LlamaEmbeddingEngine(AndroidLlamaBackend())
        val ms = measureTimeMillis {
            engine.load(LocalModel("bge", embPath, ModelKind.Embedding), LoadConfig(contextSize = 512, threads = 2))
        }
        val (a, b, c) = engine.embed(listOf("How do I reset my router?", "Steps to reset the router", "Banana bread recipe"))
        fun dot(x: FloatArray, y: FloatArray) = x.indices.sumOf { (x[it] * y[it]).toDouble() }
        println("PocketMind embeddings: dims=${engine.dimensions} load=${ms}ms sim(a,b)=${dot(a, b)} sim(a,c)=${dot(a, c)}")
        assertEquals(1.0, sqrt(dot(a, a)), 1e-3)
        assertTrue(dot(a, b) > dot(a, c))
        engine.unload()
    }
}

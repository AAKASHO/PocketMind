package com.akash.pocketmind

import android.util.Log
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
import com.akash.pocketmind.inferencellamacpp.AndroidLlamaBackend
import com.akash.pocketmind.inferencellamacpp.LlamaEmbeddingEngine
import com.akash.pocketmind.inferencellamacpp.LlamaInferenceEngine
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.sqrt

private const val TAG = "PocketMindSmoke"

/**
 * Runs the device checks from plan T3/T4 inside the already-installed debug app, so it works
 * without `adb install` (HyperOS gates that; this phone's normal "tap to install" doesn't).
 * Results go to Logcat; read with:
 *   adb logcat -s PocketMindSmoke:V
 * Models must already be pushed to /data/local/tmp/pm/ (chat + embedding GGUF files).
 */
object SmokeTest {
    private const val CHAT_PATH = "/data/local/tmp/pm/qwen2.5-0.5b-instruct-q4_0.gguf"
    private const val EMB_PATH = "/data/local/tmp/pm/bge-small-en-v1.5-q8_0.gguf"

    suspend fun runAll(filesDir: File) = coroutineScope {
        Log.i(TAG, "===== PocketMind native smoke test starting =====")
        var passed = 0
        var failed = 0
        fun pass(name: String) { passed++; Log.i(TAG, "PASS: $name") }
        fun fail(name: String, reason: String) { failed++; Log.e(TAG, "FAIL: $name -- $reason") }

        // 1. Load + generate
        try {
            if (!File(CHAT_PATH).exists()) {
                fail("loadGenerate", "chat model not found at $CHAT_PATH")
            } else {
                val engine = LlamaInferenceEngine(AndroidLlamaBackend())
                val model = LocalModel("qwen-0.5b", CHAT_PATH, ModelKind.Chat)
                val t0 = System.nanoTime()
                engine.load(model, LoadConfig(threads = 4))
                val loadMs = (System.nanoTime() - t0) / 1_000_000
                val greedy = SamplingParams(temperature = 0f, topP = 1f, maxTokens = 32)
                val events = engine.generate(ChatRequest(listOf(ChatMessage(Role.User, "Say hello in five words."))), greedy).toList()
                val text = events.filterIsInstance<GenerationEvent.Token>().joinToString("") { it.text }
                val finished = events.last() as GenerationEvent.Finished
                Log.i(TAG, "loadGenerate: loadMs=$loadMs text='$text' stats=${finished.stats} reason=${finished.reason}")
                if (text.isNotBlank() && (finished.reason == FinishReason.EndOfText || finished.reason == FinishReason.MaxTokens)) {
                    pass("loadGenerate")
                } else {
                    fail("loadGenerate", "empty text or bad finish reason")
                }

                // 2. Stop mid-prefill, engine stays usable
                try {
                    val longPrompt = "Repeat after me. " + "The quick brown fox jumps over the lazy dog. ".repeat(150)
                    var stopAtNanos = 0L
                    val job = launch {
                        engine.generate(ChatRequest(listOf(ChatMessage(Role.User, longPrompt))), greedy).collect { e ->
                            if (e is GenerationEvent.PrefillProgress && e.done >= 128 && stopAtNanos == 0L) stopAtNanos = System.nanoTime()
                        }
                    }
                    var waited = 0
                    while (stopAtNanos == 0L && waited < 20_000) { delay(10); waited += 10 }
                    job.cancelAndJoin()
                    val latencyMs = if (stopAtNanos > 0) (System.nanoTime() - stopAtNanos) / 1_000_000 else -1
                    val stillReady = engine.state.value is EngineState.Ready
                    Log.i(TAG, "stopMidPrefill: latencyMs=$latencyMs engineReady=$stillReady")
                    val again = engine.generate(ChatRequest(listOf(ChatMessage(Role.User, "Hi"))), greedy.copy(maxTokens = 4)).toList()
                    if (stillReady && again.last() is GenerationEvent.Finished) pass("stopMidPrefill")
                    else fail("stopMidPrefill", "engine not usable after stop")
                } catch (e: Exception) {
                    fail("stopMidPrefill", e.message ?: e.toString())
                }
                engine.unload()
            }
        } catch (e: Exception) {
            fail("loadGenerate", e.message ?: e.toString())
        }

        // 3. Corrupt file handling
        try {
            val bad = File(filesDir, "smoketest-corrupt.gguf")
            bad.writeBytes("GGUF".toByteArray() + ByteArray(64))
            val engine = LlamaInferenceEngine(AndroidLlamaBackend())
            val error = runCatching { engine.load(LocalModel("bad", bad.path, ModelKind.Chat), LoadConfig(threads = 2)) }.exceptionOrNull()
            bad.delete()
            if (error is ModelLoadException && engine.state.value is EngineState.Failed) {
                Log.i(TAG, "corruptFile: ${error.message}")
                pass("corruptFile")
            } else {
                fail("corruptFile", "expected ModelLoadException, got $error")
            }
        } catch (e: Exception) {
            fail("corruptFile", e.message ?: e.toString())
        }

        // 4. Embeddings
        try {
            if (!File(EMB_PATH).exists()) {
                fail("embeddings", "embedding model not found at $EMB_PATH")
            } else {
                val engine = LlamaEmbeddingEngine(AndroidLlamaBackend())
                val t0 = System.nanoTime()
                engine.load(LocalModel("bge", EMB_PATH, ModelKind.Embedding), LoadConfig(contextSize = 512, threads = 2))
                val loadMs = (System.nanoTime() - t0) / 1_000_000
                val (a, b, c) = engine.embed(listOf("How do I reset my router?", "Steps to reset the router", "Banana bread recipe"))
                fun dot(x: FloatArray, y: FloatArray) = x.indices.sumOf { (x[it] * y[it]).toDouble() }
                val norm = sqrt(dot(a, a))
                Log.i(TAG, "embeddings: loadMs=$loadMs dims=${engine.dimensions} norm=$norm sim(a,b)=${dot(a, b)} sim(a,c)=${dot(a, c)}")
                if (norm in 0.99..1.01 && dot(a, b) > dot(a, c)) pass("embeddings") else fail("embeddings", "norm or similarity wrong")
                engine.unload()
            }
        } catch (e: Exception) {
            fail("embeddings", e.message ?: e.toString())
        }

        Log.i(TAG, "===== PocketMind native smoke test done: $passed passed, $failed failed =====")
    }
}

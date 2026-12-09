package com.akash.pocketmind.sharedapp

import com.akash.pocketmind.coremodel.ConversationRepository
import com.akash.pocketmind.coremodel.DocumentRepository
import com.akash.pocketmind.coremodel.ModelSessions
import com.akash.pocketmind.coremodel.SettingsRepository
import com.akash.pocketmind.featurechat.ChatViewModel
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
import com.akash.pocketmind.inferencellamacpp.IosLlamaBackend
import com.akash.pocketmind.inferencellamacpp.LlamaEmbeddingEngine
import com.akash.pocketmind.inferencellamacpp.LlamaInferenceEngine
import com.akash.pocketmind.platform.AppPaths
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import org.koin.mp.KoinPlatform
import platform.Foundation.NSLog
import kotlin.math.sqrt

/**
 * On-device verification for iOS, run since there is no way to simulate a tap on a real iPhone
 * (unlike `adb shell input tap` on Android, `devicectl` has no touch-injection command). Drives
 * the real `IosLlamaBackend` (never run before -- compiled clean, but never executed) and the
 * real `ChatViewModel` against this phone's real database and the pushed model files.
 * Triggered by a launch argument (`--run-smoke-test`) checked in iOSApp.swift. Writes results to
 * Documents/smoke-test-result.txt, pulled back with:
 *   devicectl device copy from --domain-type appDataContainer --domain-identifier com.akash.pocketmind --source Documents/smoke-test-result.txt --destination ...
 */
object IosSmokeTest {
    private val lines = mutableListOf<String>()
    private var passed = 0
    private var failed = 0

    private fun pass(name: String, detail: String = "") {
        passed++; log("PASS: $name${if (detail.isNotEmpty()) " -- $detail" else ""}")
    }
    private fun fail(name: String, reason: String) {
        failed++; log("FAIL: $name -- $reason")
    }
    private fun log(s: String) {
        lines += s
        NSLog("[PocketMindSmoke] %s", s)
    }

    fun run() {
        kotlinx.coroutines.MainScope().launch {
            runSuspending()
            writeResult()
        }
    }

    private suspend fun runSuspending() = coroutineScope {
        log("===== PocketMind iOS smoke test starting =====")
        val koin = KoinPlatform.getKoin()
        val paths = koin.get<AppPaths>()
        val chatPath = "${paths.modelsDir}/qwen2.5-0.5b-instruct-q4_0.gguf"
        val embPath = "${paths.modelsDir}/bge-small-en-v1.5-q8_0.gguf"
        val greedy = SamplingParams(temperature = 0f, topP = 1f, maxTokens = 32)

        // 1. Native: load + generate (first ever run of IosLlamaBackend).
        if (!SystemFileSystem.exists(Path(chatPath))) {
            fail("loadGenerate", "chat model not found at $chatPath")
        } else {
            try {
                val engine = LlamaInferenceEngine(IosLlamaBackend())
                engine.load(LocalModel("qwen-0.5b", chatPath, ModelKind.Chat), LoadConfig(threads = 4))
                val events = engine.generate(
                    ChatRequest(listOf(ChatMessage(Role.User, "Say hello in five words."))), greedy,
                ).toList()
                val text = events.filterIsInstance<GenerationEvent.Token>().joinToString("") { it.text }
                val finished = events.last() as GenerationEvent.Finished
                log("loadGenerate: text='$text' stats=${finished.stats} reason=${finished.reason}")
                if (text.isNotBlank()) pass("loadGenerate") else fail("loadGenerate", "empty text")

                // 2. Stop mid-prefill, engine stays usable.
                val longPrompt = "Repeat after me. " + "The quick brown fox jumps over the lazy dog. ".repeat(150)
                var stoppedAt = false
                val job = launch {
                    engine.generate(ChatRequest(listOf(ChatMessage(Role.User, longPrompt))), greedy).collect { e ->
                        if (e is GenerationEvent.PrefillProgress && e.done >= 128) stoppedAt = true
                    }
                }
                var waited = 0
                while (!stoppedAt && waited < 20_000) { delay(10); waited += 10; yield() }
                job.cancelAndJoin()
                val stillReady = engine.state.value is EngineState.Ready
                val again = engine.generate(ChatRequest(listOf(ChatMessage(Role.User, "Hi"))), greedy.copy(maxTokens = 4)).toList()
                if (stillReady && again.last() is GenerationEvent.Finished) pass("stopMidPrefill")
                else fail("stopMidPrefill", "engine not usable after stop (ready=$stillReady)")
                engine.unload()
            } catch (e: Exception) {
                fail("loadGenerate/stopMidPrefill", e.message ?: e.toString())
            }
        }

        // 3. Corrupt file handling.
        try {
            val badPath = "${paths.filesDir}/smoke-corrupt.gguf"
            SystemFileSystem.sink(Path(badPath)).buffered().use { it.write("GGUF".encodeToByteArray() + ByteArray(64)) }
            val engine = LlamaInferenceEngine(IosLlamaBackend())
            val error = runCatching { engine.load(LocalModel("bad", badPath, ModelKind.Chat), LoadConfig(threads = 2)) }.exceptionOrNull()
            SystemFileSystem.delete(Path(badPath), mustExist = false)
            if (error is ModelLoadException && engine.state.value is EngineState.Failed) {
                log("corruptFile: ${error.message}"); pass("corruptFile")
            } else fail("corruptFile", "expected ModelLoadException, got $error")
        } catch (e: Exception) {
            fail("corruptFile", e.message ?: e.toString())
        }

        // 4. Embeddings.
        if (!SystemFileSystem.exists(Path(embPath))) {
            fail("embeddings", "embedding model not found at $embPath")
        } else {
            try {
                val engine = LlamaEmbeddingEngine(IosLlamaBackend())
                engine.load(LocalModel("bge", embPath, ModelKind.Embedding), LoadConfig(contextSize = 512, threads = 2))
                val (a, b, c) = engine.embed(listOf("How do I reset my router?", "Steps to reset the router", "Banana bread recipe"))
                fun dot(x: FloatArray, y: FloatArray) = x.indices.sumOf { (x[it] * y[it]).toDouble() }
                val norm = sqrt(dot(a, a))
                log("embeddings: dims=${engine.dimensions} norm=$norm sim(a,b)=${dot(a, b)} sim(a,c)=${dot(a, c)}")
                if (norm in 0.99..1.01 && dot(a, b) > dot(a, c)) pass("embeddings") else fail("embeddings", "norm or similarity wrong")
                engine.unload()
            } catch (e: Exception) {
                fail("embeddings", e.message ?: e.toString())
            }
        }

        // 5. Real ChatViewModel against the real on-device DB: resume + greeting has no sources.
        try {
            val conversations = koin.get<ConversationRepository>()
            val sessions = koin.get<ModelSessions>()
            val documents = koin.get<DocumentRepository>()
            val settings = koin.get<SettingsRepository>()
            val retriever = koin.get<com.akash.pocketmind.rag.Retriever>()

            suspend fun waitForAnswer(vm: ChatViewModel, timeoutMs: Long = 60_000) {
                val start = com.akash.pocketmind.corecommon.AppClock.System.nowMillis()
                while (vm.state.value.isAnswering) {
                    if (com.akash.pocketmind.corecommon.AppClock.System.nowMillis() - start > timeoutMs) error("timed out")
                    delay(100)
                }
            }

            val before = conversations.observeConversations().first()
            val mostRecent = before.maxByOrNull { it.updatedAt }
            val vm = ChatViewModel(sessions, retriever, conversations, documents, settings)
            delay(500)
            if (mostRecent != null) {
                if (vm.state.value.conversationId == mostRecent.id) pass("resumesLastConversation", "id=${mostRecent.id}")
                else fail("resumesLastConversation", "expected ${mostRecent.id}, got ${vm.state.value.conversationId}")
            } else {
                log("SKIP: resumesLastConversation -- no prior conversation on this device yet")
            }

            vm.onInputChange("hi")
            vm.send()
            waitForAnswer(vm)
            val convId = vm.state.value.conversationId
            if (convId != null) {
                val answer = conversations.observeMessages(convId).first().last()
                if (vm.state.value.error != null) fail("greetingHasNoSources", "error: ${vm.state.value.error}")
                else if (answer.sources.isEmpty()) pass("greetingHasNoSources", "answer=\"${answer.text.take(60)}\"")
                else fail("greetingHasNoSources", "got ${answer.sources.size} sources")
            } else {
                fail("greetingHasNoSources", "no conversation id after send")
            }
        } catch (e: Exception) {
            fail("chatViewModel", e.message ?: e.toString())
        }

        log("===== PocketMind iOS smoke test done: $passed passed, $failed failed =====")
    }

    private fun writeResult() {
        val koin = KoinPlatform.getKoin()
        val paths = koin.get<AppPaths>()
        val docsDir = paths.filesDir.substringBeforeLast("/Library/") + "/Documents"
        runCatching {
            SystemFileSystem.createDirectories(Path(docsDir))
            SystemFileSystem.sink(Path("$docsDir/smoke-test-result.txt")).buffered().use {
                it.write(lines.joinToString("\n").encodeToByteArray())
            }
        }.onFailure { NSLog("[PocketMindSmoke] failed to write result file: %s", it.message ?: "?") }
    }
}

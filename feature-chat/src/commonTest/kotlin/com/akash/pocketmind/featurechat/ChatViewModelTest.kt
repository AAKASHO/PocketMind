package com.akash.pocketmind.featurechat

import app.cash.turbine.test
import com.akash.pocketmind.coremodel.AppSettings
import com.akash.pocketmind.coremodel.ModelSessions
import com.akash.pocketmind.coremodel.NewChunk
import com.akash.pocketmind.coremodel.ReadyChat
import com.akash.pocketmind.coremodel.ReadyEmbedder
import com.akash.pocketmind.inferenceapi.FinishReason
import com.akash.pocketmind.inferenceapi.LoadConfig
import com.akash.pocketmind.inferenceapi.LocalModel
import com.akash.pocketmind.inferenceapi.ModelKind
import com.akash.pocketmind.inferenceapi.ModelLoadException
import com.akash.pocketmind.inferenceapi.Role
import com.akash.pocketmind.inferencetesting.FakeEmbeddingEngine
import com.akash.pocketmind.inferencetesting.FakeInferenceEngine
import com.akash.pocketmind.inferencetesting.InMemoryChunkRepository
import com.akash.pocketmind.inferencetesting.InMemoryConversationRepository
import com.akash.pocketmind.inferencetesting.InMemoryDocumentRepository
import com.akash.pocketmind.inferencetesting.InMemorySettingsRepository
import com.akash.pocketmind.rag.PromptBuilder
import com.akash.pocketmind.rag.Retriever
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val chunks = InMemoryChunkRepository().apply { titles = { "Manual" } }
    private val conversations = InMemoryConversationRepository(chunks)
    private val embedder = FakeEmbeddingEngine(2, mapOf("How do I reset it?" to floatArrayOf(1f, 0f), "Weather?" to floatArrayOf(-1f, 0f)))
    private var engine = FakeInferenceEngine(listOf("Hold ", "the ", "pin ", "[1]."), delayPerTokenMs = 100)
    private var loadError: String? = null

    private val sessions = object : ModelSessions {
        override suspend fun chat(): ReadyChat {
            loadError?.let { throw ModelLoadException(it) }
            engine.load(LocalModel("qwen", "/q", ModelKind.Chat), LoadConfig(threads = 2))
            return ReadyChat(engine, "qwen", 2048)
        }
        override suspend fun embedder() = ReadyEmbedder(embedder, "emb")
        override suspend fun unloadChat() = Unit
    }

    @BeforeTest
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    private suspend fun TestScope.viewModel(settings: AppSettings = AppSettings()): ChatViewModel {
        val ids = chunks.insertChunks(1, listOf(NewChunk(0, 7, "Hold the pin for ten seconds to reset.")))
        chunks.insertVectors("emb", mapOf(ids[0] to floatArrayOf(1f, 0f)))
        return ChatViewModel(sessions, Retriever(chunks, embedder), conversations, InMemoryDocumentRepository(chunks), InMemorySettingsRepository(settings))
    }

    private suspend fun TestScope.ask(vm: ChatViewModel, question: String) {
        vm.onInputChange(question)
        vm.send()
        advanceUntilIdle()
    }

    @Test
    fun previousExchange_isNotSentByDefault() = runTest(dispatcher) {
        val vm = viewModel()
        ask(vm, "How do I reset it?")
        ask(vm, "How do I reset it?")
        val roles = engine.lastRequest!!.messages.map { it.role }
        assertEquals(listOf(Role.System, Role.User), roles)
    }

    @Test
    fun previousExchange_whenEnabled_neverCarriesANotFoundAnswer() = runTest(dispatcher) {
        val vm = viewModel(AppSettings(includePreviousExchange = true))
        ask(vm, "Weather?") // nothing relevant -> "I couldn't find this in your documents."
        ask(vm, "How do I reset it?")
        assertEquals(listOf(Role.System, Role.User), engine.lastRequest!!.messages.map { it.role })
        ask(vm, "How do I reset it?")
        assertEquals(listOf(Role.System, Role.User, Role.Assistant, Role.User), engine.lastRequest!!.messages.map { it.role })
    }

    @Test
    fun answer_isStreamed_thenSavedWithSources() = runTest(dispatcher) {
        val vm = viewModel()
        vm.onInputChange("How do I reset it?")
        vm.send()
        advanceUntilIdle()
        val saved = conversations.messages.value.values.sortedBy { it.id }
        assertEquals(listOf(Role.User, Role.Assistant), saved.map { it.role })
        assertEquals("Hold the pin [1].", saved[1].text)
        assertEquals(FinishReason.EndOfText, saved[1].finishReason)
        val sources = conversations.sources.value[saved[1].id]!!
        assertEquals(1, sources.single().first) // rank 1
        assertFalse(vm.state.value.isAnswering)
    }

    @Test
    fun stop_savesPartialAsCancelled() = runTest(dispatcher) {
        val vm = viewModel()
        vm.onInputChange("How do I reset it?")
        vm.send()
        advanceTimeBy(250) // two tokens
        vm.stop()
        advanceUntilIdle()
        val answer = conversations.messages.value.values.last { it.role == Role.Assistant }
        assertEquals(FinishReason.Cancelled, answer.finishReason)
        assertEquals("Hold the ", answer.text)
        assertFalse(vm.state.value.isAnswering)
    }

    @Test
    fun statusLine_followsEvents() = runTest(dispatcher) {
        val vm = viewModel()
        vm.onInputChange("How do I reset it?")
        vm.state.test {
            vm.send()
            val statuses = mutableListOf<String?>()
            while (true) {
                val s = awaitItem()
                statuses += s.live?.status
                if (s.live == null && statuses.size > 1) break
            }
            assertTrue(statuses.contains("Searching your documents…"))
            assertTrue(statuses.any { it?.startsWith("Reading sources") == true })
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun notFound_isSaved_withoutCallingLlm() = runTest(dispatcher) {
        val vm = viewModel()
        vm.onInputChange("Weather?")
        vm.send()
        advanceUntilIdle()
        assertEquals(PromptBuilder.NOT_FOUND, conversations.messages.value.values.last().text)
        assertEquals(0, engine.generateCalls)
    }

    @Test
    fun deletedSource_showsDeleted() = runTest(dispatcher) {
        val vm = viewModel()
        vm.onInputChange("How do I reset it?")
        vm.send()
        advanceUntilIdle()
        chunks.deleteDocument(1)
        // Room re-emits when message_sources.chunkId is set to NULL; the in-memory repo is re-read.
        val answer = conversations.observeMessages(vm.state.value.conversationId!!).first().last()
        assertEquals("Deleted document", answer.sources.single().label)
    }

    @Test
    fun missingModel_showsErrorWithModelsLink() = runTest(dispatcher) {
        loadError = "Download a model first."
        val vm = viewModel()
        vm.onInputChange("How do I reset it?")
        vm.send()
        advanceUntilIdle()
        assertEquals("Download a model first.", vm.state.value.error)
        assertTrue(vm.state.value.needsModel)
        assertNotNull(vm.state.value)
    }
}

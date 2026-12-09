package com.akash.pocketmind.featurechat

import app.cash.turbine.test
import com.akash.pocketmind.coremodel.AppSettings
import com.akash.pocketmind.coremodel.Message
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
import kotlin.test.assertNotEquals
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
    fun previousExchange_isSentByDefault_forFollowUps() = runTest(dispatcher) {
        val vm = viewModel()
        ask(vm, "How do I reset it?")
        ask(vm, "How do I reset it?")
        assertEquals(listOf(Role.System, Role.User, Role.Assistant, Role.User), engine.lastRequest!!.messages.map { it.role })
    }

    @Test
    fun recentExchanges_areAllSent_oldestFirst_forChatMemory() = runTest(dispatcher) {
        val vm = viewModel()
        ask(vm, "How do I reset it?")
        ask(vm, "How do I reset it?")
        ask(vm, "How do I reset it?")
        assertEquals(
            listOf(Role.System, Role.User, Role.Assistant, Role.User, Role.Assistant, Role.User),
            engine.lastRequest!!.messages.map { it.role },
        )
    }

    @Test
    fun previousExchange_off_sendsOnlyTheQuestion() = runTest(dispatcher) {
        val vm = viewModel(AppSettings(includePreviousExchange = false))
        ask(vm, "How do I reset it?")
        ask(vm, "How do I reset it?")
        assertEquals(listOf(Role.System, Role.User), engine.lastRequest!!.messages.map { it.role })
    }

    @Test
    fun oldNotFoundAnswer_isNeverSentBack() = runTest(dispatcher) {
        val vm = viewModel()
        val id = conversations.createConversation("old", null)
        conversations.addMessage(Message(0, id, Role.User, "hey", 1, null, null, null, null, null, null))
        conversations.addMessage(Message(0, id, Role.Assistant, PromptBuilder.NOT_FOUND, 2, FinishReason.EndOfText, null, null, null, null, null))
        vm.openConversation(conversations.observeConversations().first().single { it.id == id })
        ask(vm, "How do I reset it?")
        assertEquals(listOf(Role.System, Role.User), engine.lastRequest!!.messages.map { it.role })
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
    fun unrelatedQuestion_getsGeneralAnswer_withoutSources() = runTest(dispatcher) {
        val vm = viewModel()
        ask(vm, "Weather?")
        val answer = conversations.messages.value.values.last()
        assertEquals("Hold the pin [1].", answer.text)
        assertEquals(1, engine.generateCalls)
        assertTrue(conversations.sources.value[answer.id].isNullOrEmpty())
    }

    @Test
    fun emptyLibrary_answersWithoutLoadingSearchModel() = runTest(dispatcher) {
        var embedderLoads = 0
        val noSearch = object : ModelSessions by sessions {
            override suspend fun embedder(): ReadyEmbedder { embedderLoads++; throw ModelLoadException("no search model") }
        }
        val vm = ChatViewModel(noSearch, Retriever(chunks, embedder), conversations, InMemoryDocumentRepository(chunks), InMemorySettingsRepository())
        ask(vm, "Write a haiku about rain")
        assertEquals(0, embedderLoads)
        assertEquals("Hold the pin [1].", conversations.messages.value.values.last().text)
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
    fun reopeningTheApp_resumesLastConversation_insteadOfStartingANewOne() = runTest(dispatcher) {
        val first = viewModel()
        first.onInputChange("How do I reset it?")
        first.send()
        advanceUntilIdle()
        val resumedConversationId = first.state.value.conversationId
        assertNotEquals(null, resumedConversationId)

        // A fresh ViewModel (as if the app/process restarted) must pick up where that left off.
        val second = ChatViewModel(sessions, Retriever(chunks, embedder), conversations, InMemoryDocumentRepository(chunks), InMemorySettingsRepository())
        advanceUntilIdle()
        assertEquals(resumedConversationId, second.state.value.conversationId)
        assertEquals(1, conversations.observeConversations().first().size)
    }

    @Test
    fun bareCitationAnswer_isReplacedWithAClearMessage() = runTest(dispatcher) {
        // Seen on device: a tiny model sometimes answers with just "[2]", no actual words.
        engine = FakeInferenceEngine(listOf("[2]"))
        val vm = viewModel()
        vm.onInputChange("How do I reset it?")
        vm.send()
        advanceUntilIdle()
        val answer = conversations.messages.value.values.last { it.role == Role.Assistant }
        assertTrue(answer.text.contains("rephrasing"))
        assertFalse(answer.text == "[2]")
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

package com.akash.pocketmind.featurechat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.akash.pocketmind.corecommon.AppClock
import com.akash.pocketmind.coremodel.ChunkHit
import com.akash.pocketmind.coremodel.Conversation
import com.akash.pocketmind.coremodel.ConversationRepository
import com.akash.pocketmind.coremodel.Document
import com.akash.pocketmind.coremodel.DocumentRepository
import com.akash.pocketmind.coremodel.DocumentStatus
import com.akash.pocketmind.coremodel.Message
import com.akash.pocketmind.coremodel.ModelSessions
import com.akash.pocketmind.coremodel.SettingsRepository
import com.akash.pocketmind.inferenceapi.FinishReason
import com.akash.pocketmind.inferenceapi.GenerationStats
import com.akash.pocketmind.inferenceapi.ModelLoadException
import com.akash.pocketmind.inferenceapi.Role
import com.akash.pocketmind.inferenceapi.SamplingParams
import com.akash.pocketmind.rag.AnswerEvent
import com.akash.pocketmind.rag.AskOptions
import com.akash.pocketmind.rag.AskQuestionUseCase
import com.akash.pocketmind.rag.PromptBuilder
import com.akash.pocketmind.rag.Retriever
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The answer being written right now (not yet saved). */
data class LiveAnswer(
    val question: String,
    val text: String = "",
    val sources: List<ChunkHit> = emptyList(),
    val status: String? = "Thinking…",
)

/** What the user wants done with their message (the prototype's four composer modes). */
enum class ChatMode(val label: String, val placeholder: String, private val instruction: String?) {
    Ask("Ask Library", "Ask your PDFs and notes offline…", null),
    Summarise("Summarise", "Paste text or name a note to summarise…", "Summarise the following clearly and briefly:\n\n"),
    Rewrite("Rewrite", "Paste prose to tighten and clarify offline…", "Rewrite the following to be clearer and tighter, keeping the meaning:\n\n"),
    Brainstorm("Brainstorm", "Topic or problem to brainstorm locally…", "Brainstorm a short list of distinct ideas for:\n\n");

    /** The text sent to the model: Ask is unchanged, other modes add a short instruction. */
    fun wrap(question: String): String = (instruction ?: "") + question
}

data class ChatUiState(
    val mode: ChatMode = ChatMode.Ask,
    val conversationId: Long? = null,
    val input: String = "",
    val live: LiveAnswer? = null,
    val scopeDocumentId: Long? = null,
    val error: String? = null,
    val needsModel: Boolean = false,
) {
    val isAnswering: Boolean get() = live != null
}

/**
 * Ask → stream → save. Stop cancels the job; the partial answer is saved as Cancelled.
 * The current question plus as many earlier exchanges as fit goes into the prompt (chat memory).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModel(
    private val sessions: ModelSessions,
    private val retriever: Retriever,
    private val conversations: ConversationRepository,
    documents: DocumentRepository,
    private val settings: SettingsRepository,
    private val clock: AppClock = AppClock.System,
) : ViewModel() {

    private val _state = MutableStateFlow(ChatUiState())
    val state: StateFlow<ChatUiState> = _state.asStateFlow()

    val messages: StateFlow<List<Message>> = _state.map { it.conversationId }
        .distinctUntilChanged()
        .flatMapLatest { id -> if (id == null) flowOf(emptyList()) else conversations.observeMessages(id) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val conversationList: StateFlow<List<Conversation>> = conversations.observeConversations()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    init {
        // Resume the most recent conversation instead of silently opening a new one every time
        // the app (and so this ViewModel) is recreated: otherwise one ongoing chat fragments into
        // a new, mostly-empty conversation on every launch (seen on device: 6 conversations from
        // one testing session).
        viewModelScope.launch {
            val latest = conversations.observeConversations().first().firstOrNull()
            if (latest != null && _state.value.conversationId == null) {
                _state.update { it.copy(conversationId = latest.id, scopeDocumentId = latest.documentScopeId) }
            }
        }
    }

    /** Ready documents, for the scope selector. */
    val readyDocuments: StateFlow<List<Document>> = documents.observeAll()
        .map { list -> list.filter { it.status == DocumentStatus.READY } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private var answerJob: Job? = null

    fun onInputChange(text: String) = _state.update { it.copy(input = text) }

    fun setMode(mode: ChatMode) = _state.update { it.copy(mode = mode) }

    fun dismissError() = _state.update { it.copy(error = null, needsModel = false) }

    fun setScope(documentId: Long?) {
        _state.update { it.copy(scopeDocumentId = documentId) }
        _state.value.conversationId?.let { id -> viewModelScope.launch { conversations.setScope(id, documentId) } }
    }

    fun openConversation(conversation: Conversation) {
        stop()
        _state.update { it.copy(conversationId = conversation.id, scopeDocumentId = conversation.documentScopeId, error = null) }
    }

    fun newConversation() {
        stop()
        _state.update { ChatUiState(scopeDocumentId = it.scopeDocumentId, mode = it.mode) }
    }

    fun deleteConversation(id: Long) {
        viewModelScope.launch {
            if (_state.value.conversationId == id) newConversation()
            conversations.deleteConversation(id)
        }
    }

    fun send() {
        val question = _state.value.input.trim()
        if (question.isEmpty() || _state.value.isAnswering) return
        _state.update { it.copy(input = "", live = LiveAnswer(question), error = null) }
        val mode = _state.value.mode
        answerJob = viewModelScope.launch { answer(question, mode.wrap(question)) }
    }

    /** Stop button: generation halts within one batch/token; the partial answer is kept. */
    fun stop() {
        answerJob?.cancel()
        answerJob = null
    }

    /** [question] is what the user typed (saved and shown); [prompt] is what the model receives. */
    private suspend fun answer(question: String, prompt: String) {
        var conversationId = _state.value.conversationId
        var saved = false
        var text = ""
        var sources: List<ChunkHit> = emptyList()
        var modelId: String? = null
        suspend fun save(reason: FinishReason?, stats: GenerationStats?) {
            val id = conversationId ?: return
            if (saved) return
            saved = true
            // The 0.5B model occasionally collapses a grounded answer to a bare "[2]" with no
            // prose (seen on device). Catch that here rather than saving/showing it as-is.
            if (reason != FinishReason.Cancelled && isDegenerateAnswer(text)) {
                text = "I couldn't put together a clear answer for that. Could you try rephrasing the question?"
            }
            val messageId = conversations.addMessage(
                Message(0, id, Role.Assistant, text, clock.nowMillis(), reason, modelId,
                    stats?.promptTokens, stats?.generatedTokens, stats?.timeToFirstTokenMs, stats?.decodeMs),
            )
            if (sources.isNotEmpty()) {
                conversations.saveSources(messageId, sources.mapIndexed { i, h -> Triple(i + 1, h.chunk.id, h.score) })
            }
        }
        try {
            val s = settings.settings.first()
            val scope = _state.value.scopeDocumentId
            // Chat memory (setting, on by default): the last few exchanges, trimmed to fit the context later.
            // An old fixed "not found" reply is never sent back: small models copy it.
            val history = conversationId?.takeIf { s.includePreviousExchange }
                ?.let { conversations.recentExchanges(it, MEMORY_EXCHANGES) }.orEmpty()
                .filter { (_, a) -> a.text != PromptBuilder.NOT_FOUND && a.text.isNotBlank() }
                .map { (q, a) -> q.text.take(400) to a.text.take(600) }
            if (conversationId == null) {
                conversationId = conversations.createConversation(question.take(60), scope)
                _state.update { it.copy(conversationId = conversationId) }
            }
            conversations.addMessage(Message(0, conversationId, Role.User, question, clock.nowMillis(), null, null, null, null, null, null))

            // Search only when something is indexed; general chat needs just the chat model.
            val embeddingModelId = if (retriever.hasContent()) sessions.embedder().modelId else null
            val chat = sessions.chat()
            modelId = chat.modelId
            val ask = AskQuestionUseCase(retriever, chat.engine, chat.contextSize)
            val options = AskOptions(
                embeddingModelId = embeddingModelId,
                documentScopeId = scope,
                sampling = SamplingParams(s.temperature, topP = 0.9f, maxTokens = s.answerLength.maxTokens),
                history = history,
            )
            ask(prompt, options).collect { event ->
                when (event) {
                    AnswerEvent.Searching -> setLive { it.copy(status = "Searching your documents…") }
                    is AnswerEvent.Sources -> { sources = event.hits; setLive { it.copy(sources = event.hits, status = "Reading sources…") } }
                    is AnswerEvent.ReadingSources -> setLive {
                        val pct = if (event.total == 0) 0 else event.done * 100 / event.total
                        it.copy(status = if (sources.isEmpty()) "Thinking… $pct%" else "Reading sources… $pct%")
                    }
                    is AnswerEvent.Token -> { text += event.text; setLive { it.copy(text = text, status = null) } }
                    is AnswerEvent.Finished -> save(event.reason, event.stats)
                }
            }
        } catch (e: CancellationException) {
            withContext(NonCancellable) { if (text.isNotEmpty() || sources.isNotEmpty()) save(FinishReason.Cancelled, null) }
            throw e
        } catch (e: ModelLoadException) {
            _state.update { it.copy(error = e.message, needsModel = true) }
        } catch (e: Exception) {
            withContext(NonCancellable) { if (text.isNotEmpty()) save(FinishReason.Cancelled, null) }
            _state.update { it.copy(error = "Something went wrong: ${e.message}") }
        } finally {
            _state.update { it.copy(live = null) }
        }
    }

    /** True for an answer that is empty, or only citation markers/punctuation with no real words. */
    private fun isDegenerateAnswer(text: String): Boolean {
        val withoutCitations = text.replace(Regex("\\[\\d+\\]"), "")
        return withoutCitations.none { it.isLetterOrDigit() }
    }

    private fun setLive(transform: (LiveAnswer) -> LiveAnswer) =
        _state.update { st -> st.live?.let { st.copy(live = transform(it)) } ?: st }

    override fun onCleared() {
        // viewModelScope is cancelled; the answer job saves its partial text as Cancelled.
        stop()
    }
}

/** How many earlier question+answer pairs a chat sends along; the prompt builder trims to what fits. */
private const val MEMORY_EXCHANGES = 6

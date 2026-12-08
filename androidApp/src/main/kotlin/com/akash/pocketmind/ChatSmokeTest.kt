package com.akash.pocketmind

import android.util.Log
import com.akash.pocketmind.coremodel.ConversationRepository
import com.akash.pocketmind.coremodel.DocumentRepository
import com.akash.pocketmind.coremodel.ModelSessions
import com.akash.pocketmind.coremodel.SettingsRepository
import com.akash.pocketmind.featurechat.ChatViewModel
import com.akash.pocketmind.rag.Retriever
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import org.koin.core.context.GlobalContext

private const val TAG = "PocketMindChatTest"

/**
 * Drives the real ChatViewModel against the real on-device database, model and embedder --
 * the same path the Chat screen uses, just invoked directly instead of by tapping, since adb
 * input injection is blocked on this device (HyperOS). Triggered by:
 *   adb shell am start -n com.akash.pocketmind/.MainActivity --ez run_chat_test true
 * Results go to Logcat: adb logcat -s PocketMindChatTest:V
 */
object ChatSmokeTest {
    suspend fun run() {
        Log.i(TAG, "===== Chat behaviour test starting =====")
        var passed = 0
        var failed = 0
        fun pass(name: String, detail: String = "") { passed++; Log.i(TAG, "PASS: $name${if (detail.isNotEmpty()) " -- $detail" else ""}") }
        fun fail(name: String, reason: String) { failed++; Log.e(TAG, "FAIL: $name -- $reason") }

        val koin = GlobalContext.get()
        val conversations = koin.get<ConversationRepository>()
        val retriever = koin.get<Retriever>()
        val sessions = koin.get<ModelSessions>()
        val documents = koin.get<DocumentRepository>()
        val settings = koin.get<SettingsRepository>()

        suspend fun waitForAnswer(vm: ChatViewModel, timeoutMs: Long = 60_000) {
            val start = System.currentTimeMillis()
            while (vm.state.value.isAnswering) {
                if (System.currentTimeMillis() - start > timeoutMs) error("timed out waiting for an answer")
                delay(100)
            }
        }

        // Test 1: a fresh ViewModel resumes the most recent conversation, it does not start blank.
        try {
            val before = conversations.observeConversations().first()
            val mostRecent = before.maxByOrNull { it.updatedAt }
            val vm = ChatViewModel(sessions, retriever, conversations, documents, settings)
            delay(500) // let the init{} coroutine run
            val resumed = vm.state.value.conversationId
            if (mostRecent == null) {
                fail("resumesLastConversation", "no existing conversation to resume (run Chat once manually first)")
            } else if (resumed == mostRecent.id) {
                pass("resumesLastConversation", "resumed conversation ${mostRecent.id} (\"${mostRecent.title}\")")
            } else {
                fail("resumesLastConversation", "expected ${mostRecent.id}, got $resumed")
            }
        } catch (e: Exception) {
            fail("resumesLastConversation", e.message ?: e.toString())
        }

        // Test 2: a plain greeting must not pull in any document sources.
        try {
            val vm = ChatViewModel(sessions, retriever, conversations, documents, settings)
            delay(500)
            val beforeCount = conversations.observeMessages(vm.state.value.conversationId ?: -1).first().size
            vm.onInputChange("hi")
            vm.send()
            waitForAnswer(vm)
            val convId = vm.state.value.conversationId ?: error("no conversation id after send")
            val messages = conversations.observeMessages(convId).first()
            val answer = messages.last()
            if (vm.state.value.error != null) {
                fail("greetingHasNoSources", "error instead of an answer: ${vm.state.value.error}")
            } else if (answer.sources.isEmpty()) {
                pass("greetingHasNoSources", "answer=\"${answer.text.take(60)}\"")
            } else {
                fail("greetingHasNoSources", "got ${answer.sources.size} sources: ${answer.sources.map { it.label }}")
            }
        } catch (e: Exception) {
            fail("greetingHasNoSources", e.message ?: e.toString())
        }

        // Test 3: a real question, if a document is indexed, should get distinct-looking sources
        // (not required to pass if nothing is indexed -- logged, not failed, in that case).
        try {
            if (!retriever.hasContent()) {
                Log.i(TAG, "SKIP: relevantQuestionGetsDistinctSources -- no document indexed on this device")
            } else {
                val vm = ChatViewModel(sessions, retriever, conversations, documents, settings)
                delay(500)
                vm.onInputChange("What are the main skills listed in my documents?")
                vm.send()
                waitForAnswer(vm)
                val convId = vm.state.value.conversationId ?: error("no conversation id after send")
                val answer = conversations.observeMessages(convId).first().last()
                val labels = answer.sources.map { it.label }
                val distinct = labels.toSet().size == labels.size
                Log.i(TAG, "relevantQuestionGetsDistinctSources: sources=$labels")
                if (answer.sources.isEmpty()) {
                    Log.i(TAG, "SKIP: relevantQuestionGetsDistinctSources -- no sources came back for this question")
                } else if (distinct) {
                    pass("relevantQuestionGetsDistinctSources", "${answer.sources.size} source(s), all labels distinct")
                } else {
                    fail("relevantQuestionGetsDistinctSources", "duplicate-looking labels: $labels")
                }
            }
        } catch (e: Exception) {
            fail("relevantQuestionGetsDistinctSources", e.message ?: e.toString())
        }

        Log.i(TAG, "===== Chat behaviour test done: $passed passed, $failed failed =====")
    }
}

package com.akash.pocketmind.sharedapp

import com.akash.pocketmind.coremodel.Document
import com.akash.pocketmind.coremodel.DocumentKind
import com.akash.pocketmind.coremodel.DocumentStatus
import com.akash.pocketmind.coremodel.InstalledModel
import com.akash.pocketmind.coremodel.ModelState
import com.akash.pocketmind.inferenceapi.ModelKind
import com.akash.pocketmind.platform.LiveKind
import com.akash.pocketmind.platform.LiveOutcome
import com.akash.pocketmind.platform.LiveProgress
import com.akash.pocketmind.platform.LiveTask
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class LiveProgressTrackerTest {
    private class Recorder : LiveProgress {
        val events = mutableListOf<String>()
        val tasks = mutableListOf<LiveTask>()
        override fun start(task: LiveTask) { events += "start:${task.id}"; tasks += task }
        override fun update(task: LiveTask) { events += "update:${task.id}"; tasks += task }
        override fun finish(id: String, outcome: LiveOutcome, message: String) { events += "finish:$id:$outcome" }
    }

    private fun model(state: ModelState, bytes: Long) =
        InstalledModel("m1", ModelKind.Chat, "m.gguf", 1000, "x", state, bytes, null)

    private fun doc(status: DocumentStatus, done: Int, total: Int) = Document(
        1, "Report.pdf", DocumentKind.PDF, "/p", "s", 10, 5, status, null, null, total, done, 0, 0,
    )

    private val models = MutableStateFlow<List<InstalledModel>>(emptyList())
    private val docs = MutableStateFlow<List<Document>>(emptyList())
    private val waiting = MutableStateFlow(false)

    @Test
    fun modelDownloadStartsUpdatesAndFinishes() = runTest(UnconfinedTestDispatcher()) {
        val rec = Recorder()
        val job = launch { LiveProgressTracker(models, docs, waiting, { "Qwen" }, rec).run() }
        models.value = listOf(model(ModelState.DOWNLOADING, 100))
        models.value = listOf(model(ModelState.DOWNLOADING, 500))
        models.value = listOf(model(ModelState.READY, 1000))
        assertEquals(listOf("start:model:m1", "update:model:m1", "finish:model:m1:DONE"), rec.events)
        assertEquals(0.1f, rec.tasks.first().fraction)
        assertEquals(LiveKind.MODEL_DOWNLOAD, rec.tasks.first().kind)
        job.cancel()
    }

    @Test
    fun sameProgressPercentDoesNotSpamUpdates() = runTest(UnconfinedTestDispatcher()) {
        val rec = Recorder()
        val job = launch { LiveProgressTracker(models, docs, waiting, { "Qwen" }, rec).run() }
        models.value = listOf(model(ModelState.DOWNLOADING, 100))
        models.value = listOf(model(ModelState.DOWNLOADING, 101))
        assertEquals(listOf("start:model:m1"), rec.events)
        job.cancel()
    }

    @Test
    fun pausedAndFailedModelsFinishWithMatchingOutcome() = runTest(UnconfinedTestDispatcher()) {
        val rec = Recorder()
        val job = launch { LiveProgressTracker(models, docs, waiting, { "Qwen" }, rec).run() }
        models.value = listOf(model(ModelState.DOWNLOADING, 100))
        models.value = listOf(model(ModelState.PAUSED, 100))
        assertEquals("finish:model:m1:PAUSED", rec.events.last())
        models.value = listOf(model(ModelState.DOWNLOADING, 100))
        models.value = listOf(model(ModelState.FAILED, 100))
        assertEquals("finish:model:m1:FAILED", rec.events.last())
        job.cancel()
    }

    @Test
    fun documentImportReportsPagesThenFinishes() = runTest(UnconfinedTestDispatcher()) {
        val rec = Recorder()
        val job = launch { LiveProgressTracker(models, docs, waiting, { "Qwen" }, rec).run() }
        docs.value = listOf(doc(DocumentStatus.IMPORTING, 0, 0))
        docs.value = listOf(doc(DocumentStatus.IMPORTING, 2, 4))
        docs.value = listOf(doc(DocumentStatus.READY, 4, 4))
        assertEquals(listOf("start:doc:1", "update:doc:1", "finish:doc:1:DONE"), rec.events)
        assertEquals(null, rec.tasks.first().fraction)
        assertEquals(0.5f, rec.tasks[1].fraction)
        assertEquals("Report.pdf", rec.tasks[1].title)
        job.cancel()
    }

    @Test
    fun deletedWhileActiveFinishesAsFailed() = runTest(UnconfinedTestDispatcher()) {
        val rec = Recorder()
        val job = launch { LiveProgressTracker(models, docs, waiting, { "Qwen" }, rec).run() }
        docs.value = listOf(doc(DocumentStatus.INDEXING, 1, 4))
        docs.value = emptyList()
        assertEquals("finish:doc:1:FAILED", rec.events.last())
        job.cancel()
    }

    @Test
    fun downloadShowsWaitingForWifiAndResumes() = runTest(UnconfinedTestDispatcher()) {
        val rec = Recorder()
        val job = launch { LiveProgressTracker(models, docs, waiting, { "Qwen" }, rec).run() }
        models.value = listOf(model(ModelState.DOWNLOADING, 100))
        waiting.value = true
        assertEquals("update:model:m1", rec.events.last())
        assertEquals("Waiting for Wi-Fi", rec.tasks.last().detail)
        assertEquals(true, rec.tasks.last().waiting)
        waiting.value = false
        assertEquals("Downloading", rec.tasks.last().detail)
        assertEquals(false, rec.tasks.last().waiting)
        job.cancel()
    }

    @Test
    fun waitingDoesNotAffectDocumentImports() = runTest(UnconfinedTestDispatcher()) {
        val rec = Recorder()
        val job = launch { LiveProgressTracker(models, docs, waiting, { "Qwen" }, rec).run() }
        waiting.value = true
        docs.value = listOf(doc(DocumentStatus.IMPORTING, 1, 4))
        assertEquals(false, rec.tasks.last().waiting)
        job.cancel()
    }
}

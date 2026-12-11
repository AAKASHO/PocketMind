package com.akash.pocketmind.sharedapp

import com.akash.pocketmind.coremodel.Document
import com.akash.pocketmind.coremodel.DocumentStatus
import com.akash.pocketmind.coremodel.InstalledModel
import com.akash.pocketmind.coremodel.ModelState
import com.akash.pocketmind.platform.LiveKind
import com.akash.pocketmind.platform.LiveOutcome
import com.akash.pocketmind.platform.LiveProgress
import com.akash.pocketmind.platform.LiveTask
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

/**
 * Watches model downloads and document imports (the same repository flows the UI uses) and mirrors
 * the active ones to [LiveProgress]. Because it only observes state, the downloaders and the ingest
 * pipeline stay unchanged and it works the same whichever platform scheduler is running the job.
 */
class LiveProgressTracker(
    private val models: Flow<List<InstalledModel>>,
    private val documents: Flow<List<Document>>,
    /** true while downloads are held back because Wi-Fi-only is on and the device is not on Wi-Fi. */
    private val waitingForWifi: Flow<Boolean>,
    private val modelName: (String) -> String,
    private val live: LiveProgress,
) {
    private val active = mutableMapOf<String, LiveTask>()
    private val lastPercent = mutableMapOf<String, Int>()

    suspend fun run() {
        combine(models, documents, waitingForWifi) { m, d, w -> Triple(m, d, w) }.collect { (m, d, w) -> apply(m, d, w) }
    }

    private fun apply(models: List<InstalledModel>, docs: List<Document>, waitingForWifi: Boolean) {
        val now = LinkedHashMap<String, LiveTask>()
        val outcomes = HashMap<String, Pair<LiveOutcome, String>>()
        for (m in models) {
            val id = "model:${m.id}"
            val name = modelName(m.id)
            when (m.state) {
                ModelState.DOWNLOADING -> now[id] = LiveTask(
                    id, LiveKind.MODEL_DOWNLOAD, name, if (waitingForWifi) "Waiting for Wi-Fi" else "Downloading",
                    if (m.sizeBytes > 0) (m.downloadedBytes.toFloat() / m.sizeBytes).coerceIn(0f, 1f) else null,
                    waiting = waitingForWifi,
                )
                ModelState.VERIFYING -> now[id] = LiveTask(id, LiveKind.MODEL_DOWNLOAD, name, "Verifying", 1f)
                ModelState.READY -> outcomes[id] = LiveOutcome.DONE to "Downloaded"
                ModelState.PAUSED -> outcomes[id] = LiveOutcome.PAUSED to "Paused"
                ModelState.FAILED, ModelState.NOT_DOWNLOADED -> outcomes[id] = LiveOutcome.FAILED to "Download failed"
            }
        }
        for (d in docs) {
            val id = "doc:${d.id}"
            val fraction = if (d.chunkCount > 0) (d.indexedChunks.toFloat() / d.chunkCount).coerceIn(0f, 1f) else null
            when (d.status) {
                DocumentStatus.IMPORTING -> now[id] = LiveTask(
                    id, LiveKind.DOCUMENT_IMPORT, d.title,
                    if (d.chunkCount > 0) "Reading page ${d.indexedChunks} of ${d.chunkCount}" else "Importing", fraction,
                )
                DocumentStatus.INDEXING -> now[id] = LiveTask(
                    id, LiveKind.DOCUMENT_IMPORT, d.title, "Indexing ${d.indexedChunks}/${d.chunkCount}", fraction,
                )
                DocumentStatus.READY -> outcomes[id] = LiveOutcome.DONE to "Ready to chat with"
                DocumentStatus.NO_TEXT -> outcomes[id] = LiveOutcome.FAILED to "No text found"
                DocumentStatus.FAILED -> outcomes[id] = LiveOutcome.FAILED to "Import failed"
            }
        }

        for ((id, task) in now) {
            val percent = ((task.fraction ?: -0.01f) * 100).toInt()
            if (id !in active) {
                live.start(task)
                lastPercent[id] = percent
            } else if (lastPercent[id] != percent || active[id]?.detail != task.detail) {
                live.update(task)
                lastPercent[id] = percent
            }
            active[id] = task
        }
        for (id in active.keys.toList()) {
            if (id in now) continue
            val (outcome, message) = outcomes[id] ?: (LiveOutcome.FAILED to "Cancelled")
            live.finish(id, outcome, message)
            active.remove(id)
            lastPercent.remove(id)
        }
    }
}

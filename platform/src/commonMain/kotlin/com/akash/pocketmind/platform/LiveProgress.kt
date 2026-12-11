package com.akash.pocketmind.platform

enum class LiveKind { MODEL_DOWNLOAD, DOCUMENT_IMPORT }

enum class LiveOutcome { DONE, PAUSED, FAILED }

/**
 * One long-running job shown outside the app (iOS Live Activity / Dynamic Island).
 * [fraction] is 0..1, or null when the job has no measurable progress yet.
 */
data class LiveTask(
    val id: String,
    val kind: LiveKind,
    val title: String,
    val detail: String,
    val fraction: Float?,
    /** The job is stalled until Wi-Fi returns (downloads with "Wi-Fi only" on). */
    val waiting: Boolean = false,
)

/** Shows progress of [LiveTask]s outside the app window. iOS: ActivityKit; Android: no-op (WorkManager notifications already cover downloads). */
interface LiveProgress {
    fun start(task: LiveTask)
    fun update(task: LiveTask)
    fun finish(id: String, outcome: LiveOutcome, message: String)
}

object NoOpLiveProgress : LiveProgress {
    override fun start(task: LiveTask) = Unit
    override fun update(task: LiveTask) = Unit
    override fun finish(id: String, outcome: LiveOutcome, message: String) = Unit
}

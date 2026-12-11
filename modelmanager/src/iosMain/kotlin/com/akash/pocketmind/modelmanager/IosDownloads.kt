@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package com.akash.pocketmind.modelmanager

import com.akash.pocketmind.coremodel.ModelRepository
import com.akash.pocketmind.coremodel.ModelState
import com.akash.pocketmind.platform.FileOps
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.akash.pocketmind.coremodel.CatalogEntry
import platform.Foundation.NSData
import platform.Foundation.dataWithContentsOfFile
import platform.Foundation.NSError
import platform.Foundation.NSFileManager
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSMutableURLRequest
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSURL
import platform.Foundation.NSURLErrorCancelled
import platform.Foundation.NSURLSession
import platform.Foundation.NSURLSessionConfiguration
import platform.Foundation.NSURLSessionDownloadDelegateProtocol
import platform.Foundation.NSURLSessionDownloadTask
import platform.Foundation.NSURLSessionTask
import platform.Foundation.NSURLSessionDownloadTaskResumeData
import platform.Foundation.setValue
import platform.Foundation.writeToFile
import platform.darwin.NSObject

/**
 * Model downloads on iOS with a **background** NSURLSession (design §8): iOS keeps downloading
 * while the app is suspended and may relaunch it to deliver the file. On failure the resume data
 * is kept and used on the next start. Finished files go through the shared [ModelInstaller].
 */
class IosDownloadScheduler(
    private val repository: ModelRepository,
    private val installer: ModelInstaller,
    private val modelsDir: String,
) : ModelDownloadScheduler {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val delegate = Delegate()
    /**
     * NSURLSession fixes cellular access when the session is created, and tasks keep it. So there is
     * one background session per rule; changing the "Wi-Fi only" setting then simply starts the task
     * in the other session (from its resume data) instead of being silently ignored.
     */
    private val wifiSession: NSURLSession by lazy { makeSession(SESSION_ID_WIFI, cellular = false) }
    private val anySession: NSURLSession by lazy { makeSession(SESSION_ID_ANY, cellular = true) }

    init {
        // Re-attach to downloads iOS kept running (or finished) while the app was not running.
        wifiSession; anySession
    }

    /** Called by the app delegate's handleEventsForBackgroundURLSession completion handler. */
    var backgroundCompletion: (() -> Unit)? = null

    private fun makeSession(id: String, cellular: Boolean): NSURLSession {
        val config = NSURLSessionConfiguration.backgroundSessionConfigurationWithIdentifier(id).apply {
            allowsCellularAccess = cellular
            sessionSendsLaunchEvents = true
            discretionary = false
        }
        return NSURLSession.sessionWithConfiguration(config, delegate, NSOperationQueue.mainQueue)
    }

    override fun enqueue(modelId: String, wifiOnly: Boolean) {
        val entry = ModelCatalog.get(modelId) ?: return
        FileOps.createDirectories(modelsDir)
        val target = if (wifiOnly) wifiSession else anySession
        val other = if (wifiOnly) anySession else wifiSession
        // A task already running under the other rule (e.g. started with Wi-Fi only, now turned off)
        // is stopped with resume data and restarted in the right session.
        other.getAllTasksWithCompletionHandler { tasks ->
            val stale = tasks?.filterIsInstance<NSURLSessionDownloadTask>()?.filter { it.taskDescription == modelId }.orEmpty()
            if (stale.isEmpty()) {
                start(target, entry, modelId)
            } else {
                stale.forEachIndexed { i, task ->
                    task.cancelByProducingResumeData { data ->
                        if (i == 0) {
                            data?.writeToFile(resumeDataPath(modelId), atomically = true)
                            start(target, entry, modelId)
                        }
                    }
                }
            }
        }
    }

    private fun start(session: NSURLSession, entry: CatalogEntry, modelId: String) {
        val url = entry.url
        // After any PAUSED written by the cancelled task's callback, which iOS delivers around now.
        scope.launch { delay(300); repository.upsert(entry.toInstalled(ModelState.DOWNLOADING, 0)) }
        val resumePath = resumeDataPath(modelId)
        val task: NSURLSessionDownloadTask = if (FileOps.exists(resumePath)) {
            val data = NSData.dataWithContentsOfFile(resumePath)
            FileOps.delete(resumePath)
            if (data != null) session.downloadTaskWithResumeData(data) else newTask(session, url)
        } else newTask(session, url)
        task.taskDescription = modelId
        task.resume()
    }

    private fun newTask(session: NSURLSession, url: String): NSURLSessionDownloadTask {
        val request = NSMutableURLRequest.requestWithURL(NSURL.URLWithString(url)!!)
        request.setValue("PocketMind", forHTTPHeaderField = "User-Agent")
        return session.downloadTaskWithRequest(request)
    }

    override fun cancel(modelId: String) {
        listOf(wifiSession, anySession).forEach { session ->
            session.getAllTasksWithCompletionHandler { tasks ->
                tasks?.filterIsInstance<NSURLSessionDownloadTask>()?.filter { it.taskDescription == modelId }?.forEach { task ->
                    task.cancelByProducingResumeData { data -> data?.writeToFile(resumeDataPath(modelId), atomically = true) }
                }
            }
        }
    }

    private fun resumeDataPath(modelId: String) = "$modelsDir/$modelId.resume"

    private inner class Delegate : NSObject(), NSURLSessionDownloadDelegateProtocol {
        override fun URLSession(
            session: NSURLSession,
            downloadTask: NSURLSessionDownloadTask,
            didWriteData: Long,
            totalBytesWritten: Long,
            totalBytesExpectedToWrite: Long,
        ) {
            val id = downloadTask.taskDescription ?: return
            scope.launch { repository.updateProgress(id, totalBytesWritten, ModelState.DOWNLOADING) }
        }

        override fun URLSession(session: NSURLSession, downloadTask: NSURLSessionDownloadTask, didFinishDownloadingToURL: NSURL) {
            val id = downloadTask.taskDescription ?: return
            val entry = ModelCatalog.get(id) ?: return
            val status = (downloadTask.response as? NSHTTPURLResponse)?.statusCode?.toInt() ?: 0
            // The temporary file is deleted when this method returns: move it now, verify later.
            val staged = "$modelsDir/${entry.fileName}.part"
            FileOps.delete(staged)
            NSFileManager.defaultManager.moveItemAtURL(didFinishDownloadingToURL, NSURL.fileURLWithPath(staged), null)
            scope.launch {
                if (status !in 200..299) {
                    FileOps.delete(staged)
                    repository.upsert(entry.toInstalled(ModelState.FAILED, 0, error = "Server returned $status"))
                } else {
                    installer.install(entry, staged)
                    NSURL.fileURLWithPath("$modelsDir/${entry.fileName}")
                        .setResourceValue(true, forKey = platform.Foundation.NSURLIsExcludedFromBackupKey, error = null)
                }
            }
        }

        override fun URLSession(session: NSURLSession, task: NSURLSessionTask, didCompleteWithError: NSError?) {
            val error = didCompleteWithError ?: return
            val id = task.taskDescription ?: return
            val resume = error.userInfo[NSURLSessionDownloadTaskResumeData] as? NSData
            // A cancel writes its own resume data (cancelByProducingResumeData); writing it again here
            // would leave a stale file that a later restart would pick up.
            if (error.code != NSURLErrorCancelled) resume?.writeToFile(resumeDataPath(id), atomically = true)
            scope.launch {
                repository.get(id)?.let {
                    repository.upsert(it.copy(state = ModelState.PAUSED, errorMessage = error.localizedDescription))
                }
            }
        }

        override fun URLSessionDidFinishEventsForBackgroundURLSession(session: NSURLSession) {
            backgroundCompletion?.invoke()
            backgroundCompletion = null
        }
    }

    companion object {
        const val SESSION_ID_WIFI = "com.akash.pocketmind.models.wifi"
        const val SESSION_ID_ANY = "com.akash.pocketmind.models.any"
    }
}

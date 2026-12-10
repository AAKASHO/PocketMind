package com.akash.pocketmind.modelmanager

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.util.concurrent.TimeUnit

/** Downloads one catalog model in the background, as a foreground `dataSync` job with a notification. */
class DownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params), KoinComponent {
    private val downloader: ModelDownloader by inject()

    override suspend fun doWork(): Result {

        val id = inputData.getString(KEY_MODEL_ID) ?: return Result.failure()
        val entry = ModelCatalog.get(id) ?: return Result.failure()
        runCatching { setForeground(foregroundInfo(entry.displayName, 0)) }

        val outcome = downloader.download(entry) { bytes ->
            val pct = (bytes * 100 / entry.sizeBytes).toInt()
            runCatching { setForegroundAsync(foregroundInfo(entry.displayName, pct)) }
        }
        return when (outcome) {
            DownloadOutcome.Installed -> Result.success()
            is DownloadOutcome.Failed -> if (outcome.retryable && runAttemptCount < 5) Result.retry() else Result.failure()
        }
    }

    override suspend fun getForegroundInfo(): ForegroundInfo = foregroundInfo("model", 0)

    private fun foregroundInfo(name: String, percent: Int): ForegroundInfo {
        val nm = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Model downloads", NotificationManager.IMPORTANCE_LOW))
        }
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Downloading $name")
            .setProgress(100, percent, percent == 0)
            .setOngoing(true)
            .setSilent(true)
            .build()
        val notificationId = 1000 + (inputData.getString(KEY_MODEL_ID)?.hashCode() ?: 0) % 1000
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(notificationId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(notificationId, notification)
        }
    }

    companion object {
        const val KEY_MODEL_ID = "model_id"
        private const val CHANNEL = "downloads"
    }
}

class WorkManagerDownloadScheduler(private val context: Context) : ModelDownloadScheduler {
    override fun enqueue(modelId: String, wifiOnly: Boolean) {
        val request = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(workDataOf(DownloadWorker.KEY_MODEL_ID to modelId))
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                    .setRequiresStorageNotLow(true)
                    .build(),
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .addTag("model-download")
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(workName(modelId), ExistingWorkPolicy.KEEP, request)
    }

    override fun cancel(modelId: String) {
        WorkManager.getInstance(context).cancelUniqueWork(workName(modelId))
    }

    private fun workName(id: String) = "download-$id"
}

package com.akash.pocketmind.sharedapp

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import com.akash.pocketmind.corecommon.AppLogger
import com.akash.pocketmind.coredatabase.PocketMindDatabase
import com.akash.pocketmind.coredatabase.androidDatabase
import com.akash.pocketmind.inferencellamacpp.AndroidLlamaBackend
import com.akash.pocketmind.inferencellamacpp.LlamaBackend
import com.akash.pocketmind.ingest.AndroidDocumentImporter
import com.akash.pocketmind.ingest.DocumentImporter
import com.akash.pocketmind.ingest.IngestScheduler
import com.akash.pocketmind.ingest.PdfBoxTextExtractor
import com.akash.pocketmind.ingest.TextExtractor
import com.akash.pocketmind.ingest.WorkManagerIngestScheduler
import com.akash.pocketmind.modelmanager.DownloadTransport
import com.akash.pocketmind.modelmanager.HttpUrlConnectionTransport
import com.akash.pocketmind.modelmanager.ModelDownloadScheduler
import com.akash.pocketmind.modelmanager.WorkManagerDownloadScheduler
import com.akash.pocketmind.platform.AndroidAppPaths
import com.akash.pocketmind.platform.AndroidConnectivityMonitor
import com.akash.pocketmind.platform.AndroidDeviceInfo
import com.akash.pocketmind.platform.AndroidMemoryInfo
import com.akash.pocketmind.platform.AndroidMemoryPressureMonitor
import com.akash.pocketmind.platform.AndroidMemorySampler
import com.akash.pocketmind.platform.AndroidReportSender
import com.akash.pocketmind.platform.AndroidSharer
import com.akash.pocketmind.platform.AndroidStorageInfo
import com.akash.pocketmind.platform.AndroidThermalInfo
import com.akash.pocketmind.platform.AppPaths
import com.akash.pocketmind.platform.ConnectivityMonitor
import com.akash.pocketmind.platform.DeviceInfo
import com.akash.pocketmind.platform.MemoryInfo
import com.akash.pocketmind.platform.MemoryPressureMonitor
import com.akash.pocketmind.platform.MemorySampler
import com.akash.pocketmind.platform.ReportSender
import com.akash.pocketmind.platform.Sharer
import com.akash.pocketmind.platform.StorageInfo
import com.akash.pocketmind.platform.ThermalInfo
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin
import org.koin.dsl.module

fun androidModule(context: Context) = module {
    val app = context.applicationContext
    single<AppPaths> { AndroidAppPaths(app) }
    single<PocketMindDatabase> { androidDatabase(app) }
    single<LlamaBackend> { AndroidLlamaBackend() }
    single<DownloadTransport> { HttpUrlConnectionTransport() }
    single<ModelDownloadScheduler> { WorkManagerDownloadScheduler(app) }
    single<TextExtractor> { PdfBoxTextExtractor(app) }
    single<DocumentImporter> { AndroidDocumentImporter(app) }
    single<IngestScheduler> { WorkManagerIngestScheduler(app) }
    // Android already shows download progress via WorkManager notifications.
    single<com.akash.pocketmind.platform.LiveProgress> { com.akash.pocketmind.platform.NoOpLiveProgress }
    single<StorageInfo> { AndroidStorageInfo() }
    single<MemoryInfo> { AndroidMemoryInfo(app) }
    single<MemoryPressureMonitor> { AndroidMemoryPressureMonitor(app) }
    single<MemorySampler> { AndroidMemorySampler() }
    single<ConnectivityMonitor> { AndroidConnectivityMonitor(app) }
    single<DeviceInfo> { AndroidDeviceInfo(app, get()) }
    single<ThermalInfo> { AndroidThermalInfo(app) }
    single<Sharer> { AndroidSharer(app) }
    single<ReportSender> { AndroidReportSender(app) }
    single<AppLogger> {
        object : AppLogger {
            override fun info(tag: String, message: String) { Log.i(tag, message) }
            override fun error(tag: String, message: String, throwable: Throwable?) { Log.e(tag, message, throwable) }
        }
    }
}

/** Called once from Application.onCreate. */
fun startPocketMind(context: Context) {
    startKoin {
        androidContext(context.applicationContext)
        modules(androidModule(context), commonModule, downloaderModule)
    }
    // A crash or kill mid-import leaves documents in IMPORTING/INDEXING with no job left to finish them.
    CoroutineScope(Dispatchers.Default).launch {
        runCatching { org.koin.mp.KoinPlatform.getKoin().get<com.akash.pocketmind.ingest.IngestPipeline>().resumePending() }
            .onFailure { Log.w("PocketMind", "could not resume pending imports", it) }
    }
}

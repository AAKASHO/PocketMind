package com.akash.pocketmind.sharedapp

import androidx.compose.ui.window.ComposeUIViewController
import com.akash.pocketmind.corecommon.AppLogger
import com.akash.pocketmind.coredatabase.PocketMindDatabase
import com.akash.pocketmind.coredatabase.iosDatabase
import com.akash.pocketmind.inferencellamacpp.IosLlamaBackend
import com.akash.pocketmind.inferencellamacpp.LlamaBackend
import com.akash.pocketmind.ingest.DocumentImporter
import com.akash.pocketmind.ingest.IngestPipeline
import com.akash.pocketmind.ingest.IngestScheduler
import com.akash.pocketmind.ingest.IosDocumentImporter
import com.akash.pocketmind.ingest.IosIngestScheduler
import com.akash.pocketmind.ingest.PdfKitTextExtractor
import com.akash.pocketmind.ingest.TextExtractor
import com.akash.pocketmind.modelmanager.IosDownloadScheduler
import com.akash.pocketmind.modelmanager.ModelDownloadScheduler
import com.akash.pocketmind.platform.AppPaths
import com.akash.pocketmind.platform.ConnectivityMonitor
import com.akash.pocketmind.platform.DeviceInfo
import com.akash.pocketmind.platform.IosAppPaths
import com.akash.pocketmind.platform.IosConnectivityMonitor
import com.akash.pocketmind.platform.IosDeviceInfo
import com.akash.pocketmind.platform.IosMemoryInfo
import com.akash.pocketmind.platform.IosMemoryPressureMonitor
import com.akash.pocketmind.platform.IosMemorySampler
import com.akash.pocketmind.platform.IosReportSender
import com.akash.pocketmind.platform.IosSharer
import com.akash.pocketmind.platform.IosStorageInfo
import com.akash.pocketmind.platform.IosThermalInfo
import com.akash.pocketmind.platform.LiveProgress
import com.akash.pocketmind.platform.MemoryInfo
import com.akash.pocketmind.platform.MemoryPressureMonitor
import com.akash.pocketmind.platform.MemorySampler
import com.akash.pocketmind.platform.ReportSender
import com.akash.pocketmind.platform.Sharer
import com.akash.pocketmind.platform.StorageInfo
import com.akash.pocketmind.platform.ThermalInfo
import com.akash.pocketmind.coremodel.DocumentRepository
import com.akash.pocketmind.coremodel.DocumentStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.koin.core.context.startKoin
import org.koin.dsl.module
import org.koin.mp.KoinPlatform
import platform.Foundation.NSLog
import platform.UIKit.UIViewController

private fun iosModule(liveProgress: LiveProgress) = module {
    single<LiveProgress> { liveProgress }
    single<AppPaths> { IosAppPaths() }
    single<PocketMindDatabase> { iosDatabase(get<AppPaths>().databasePath) }
    single<LlamaBackend> { IosLlamaBackend() }
    single { IosDownloadScheduler(get(), get(), get<AppPaths>().modelsDir) }
    single<ModelDownloadScheduler> { get<IosDownloadScheduler>() }
    single<TextExtractor> { PdfKitTextExtractor() }
    single<DocumentImporter> { IosDocumentImporter() }
    single<IngestScheduler> { IosIngestScheduler { get<IngestPipeline>() } }
    single<StorageInfo> { IosStorageInfo() }
    single<MemoryInfo> { IosMemoryInfo() }
    single<MemoryPressureMonitor> { IosMemoryPressureMonitor() }
    single<MemorySampler> { IosMemorySampler() }
    single<ConnectivityMonitor> { IosConnectivityMonitor() }
    single<DeviceInfo> { IosDeviceInfo(get()) }
    single<ThermalInfo> { IosThermalInfo() }
    single<Sharer> { IosSharer() }
    single<ReportSender> { IosReportSender() }
    single<AppLogger> {
        object : AppLogger {
            override fun info(tag: String, message: String) = NSLog("[$tag] $message")
            override fun error(tag: String, message: String, throwable: Throwable?) =
                NSLog("[$tag] ERROR $message ${throwable?.message ?: ""}")
        }
    }
}

/**
 * Called once from iOSApp.swift. [liveProgress] is the Swift ActivityKit bridge (Live Activity /
 * Dynamic Island); the tracker feeds it model-download and document-import progress.
 */
fun startPocketMind(liveProgress: LiveProgress) {
    startKoin { modules(iosModule(liveProgress), commonModule) }
    startLiveProgress()
    // Finish indexing left over from the last session (iOS has no WorkManager).
    resumePendingIndexing()
    if (platform.Foundation.NSProcessInfo.processInfo.arguments.contains("--run-smoke-test")) {
        IosSmokeTest.run()
    }
}

/** Also called from the BGProcessingTask handler registered in Swift. */
fun resumePendingIndexing() {
    val koin = KoinPlatform.getKoin()
    CoroutineScope(Dispatchers.Default).launch {
        val docs = koin.get<DocumentRepository>().observeAll().first()
        docs.filter { it.status == DocumentStatus.IMPORTING || it.status == DocumentStatus.INDEXING }
            .forEach { koin.get<IngestScheduler>().schedule(it.id) }
    }
}

/** handleEventsForBackgroundURLSession: iOS relaunched the app to deliver a finished model download. */
fun handleBackgroundDownloadEvents(completion: () -> Unit) {
    val scheduler = KoinPlatform.getKoin().get<IosDownloadScheduler>()
    scheduler.backgroundCompletion = completion
}

/** The Compose UI inside a UIViewController, shown by ContentView.swift. */
fun MainViewController(): UIViewController = ComposeUIViewController { App() }

private fun startLiveProgress() {
    val koin = KoinPlatform.getKoin()
    val tracker = LiveProgressTracker(
        models = koin.get<com.akash.pocketmind.coremodel.ModelRepository>().observeAll(),
        documents = koin.get<DocumentRepository>().observeAll(),
        modelName = { id -> com.akash.pocketmind.modelmanager.ModelCatalog.get(id)?.displayName ?: id },
        waitingForWifi = combine(
            koin.get<ConnectivityMonitor>().isUnmetered,
            koin.get<com.akash.pocketmind.coremodel.SettingsRepository>().settings.map { it.wifiOnlyDownloads },
        ) { onWifi, wifiOnly -> wifiOnly && !onWifi }.distinctUntilChanged(),
        live = koin.get<LiveProgress>(),
    )
    CoroutineScope(Dispatchers.Default).launch { tracker.run() }
}

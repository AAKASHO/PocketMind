package com.akash.pocketmind.sharedapp

import com.akash.pocketmind.corecommon.AppClock
import com.akash.pocketmind.coredatabase.DataStoreSettingsRepository
import com.akash.pocketmind.coredatabase.PocketMindDatabase
import com.akash.pocketmind.coredatabase.RoomBenchmarkRepository
import com.akash.pocketmind.coredatabase.RoomChunkRepository
import com.akash.pocketmind.coredatabase.RoomConversationRepository
import com.akash.pocketmind.coredatabase.RoomDocumentRepository
import com.akash.pocketmind.coredatabase.RoomModelRepository
import com.akash.pocketmind.coremodel.BenchmarkRepository
import com.akash.pocketmind.coremodel.ChunkRepository
import com.akash.pocketmind.coremodel.ConversationRepository
import com.akash.pocketmind.coremodel.DocumentRepository
import com.akash.pocketmind.coremodel.ModelRepository
import com.akash.pocketmind.coremodel.ModelSessions
import com.akash.pocketmind.coremodel.SettingsRepository
import com.akash.pocketmind.featurebenchmark.BenchmarkRunner
import com.akash.pocketmind.featurebenchmark.BenchmarkViewModel
import com.akash.pocketmind.featurechat.ChatViewModel
import com.akash.pocketmind.featurelibrary.LibraryViewModel
import com.akash.pocketmind.featuremodels.ModelsViewModel
import com.akash.pocketmind.featuresettings.SettingsViewModel
import com.akash.pocketmind.inferenceapi.EmbeddingEngine
import com.akash.pocketmind.inferenceapi.InferenceEngine
import com.akash.pocketmind.inferencellamacpp.LlamaBackend
import com.akash.pocketmind.inferencellamacpp.LlamaEmbeddingEngine
import com.akash.pocketmind.inferencellamacpp.LlamaInferenceEngine
import com.akash.pocketmind.ingest.IngestPipeline
import com.akash.pocketmind.modelmanager.ModelCatalog
import com.akash.pocketmind.modelmanager.ModelDownloader
import com.akash.pocketmind.modelmanager.ModelInstaller
import com.akash.pocketmind.modelmanager.ModelManager
import com.akash.pocketmind.platform.AppPaths
import com.akash.pocketmind.platform.DeviceInfo
import com.akash.pocketmind.rag.Retriever
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

/**
 * Wiring shared by Android and iOS. Each platform adds a module with: AppPaths, PocketMindDatabase,
 * LlamaBackend, DownloadTransport (Android) / scheduler, TextExtractor, DocumentImporter,
 * IngestScheduler, ModelDownloadScheduler and the platform services (design §7).
 */
val commonModule: Module = module {
    single { AppClock.System }

    single<DocumentRepository> { RoomDocumentRepository(get<PocketMindDatabase>(), get()) }
    single<ChunkRepository> { RoomChunkRepository(get<PocketMindDatabase>()) }
    single<ConversationRepository> { RoomConversationRepository(get<PocketMindDatabase>(), get()) }
    single<ModelRepository> { RoomModelRepository(get<PocketMindDatabase>()) }
    single<BenchmarkRepository> { RoomBenchmarkRepository(get<PocketMindDatabase>()) }
    single<SettingsRepository> { DataStoreSettingsRepository("${get<AppPaths>().filesDir}/settings.preferences_pb") }

    single<InferenceEngine> { LlamaInferenceEngine(get<LlamaBackend>()) }
    single<EmbeddingEngine> { LlamaEmbeddingEngine(get<LlamaBackend>(), ModelCatalog::queryPrefix) }
    single { Retriever(get(), get()) }

    single { ModelInstaller(get(), get<AppPaths>().modelsDir) }
    single { ModelManager(get(), get(), get(), get(), get<AppPaths>().modelsDir, get<DeviceInfo>().describe().platform) }
    single<ModelSessions> {
        DefaultModelSessions(get(), get(), get(), get(), get(), get<DeviceInfo>().describe().platform)
    }

    single { IngestPipeline(get(), get(), get(), get(), get(), get(), get(), get(), get()) }
    single { BenchmarkRunner({ LlamaInferenceEngine(get<LlamaBackend>()) }, get(), get(), get(), get()) }

    viewModel { ChatViewModel(get(), get(), get(), get(), get(), get()) }
    viewModel { LibraryViewModel(get(), get(), get(), get()) }
    viewModel { ModelsViewModel(get(), get(), get(), get()) }
    viewModel { SettingsViewModel(get(), get()) }
    viewModel { BenchmarkViewModel(get(), get(), get(), get(), get(), get(), get(), get()) }
}

/** Android only: the WorkManager download worker uses the common downloader. */
val downloaderModule: Module = module {
    single { ModelDownloader(get(), get(), get(), get(), get<AppPaths>().modelsDir) }
}

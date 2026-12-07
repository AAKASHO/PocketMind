package com.akash.pocketmind.modelmanager

import com.akash.pocketmind.coremodel.CatalogEntry
import com.akash.pocketmind.coremodel.InstalledModel
import com.akash.pocketmind.coremodel.ModelRepository
import com.akash.pocketmind.coremodel.ModelState
import com.akash.pocketmind.coremodel.Platform
import com.akash.pocketmind.coremodel.SettingsRepository
import com.akash.pocketmind.inferenceapi.ModelKind
import com.akash.pocketmind.platform.FileOps
import com.akash.pocketmind.platform.MemoryInfo
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first

/** Starts/stops background downloads. Android: WorkManager; iOS: background NSURLSession. */
interface ModelDownloadScheduler {
    fun enqueue(modelId: String, wifiOnly: Boolean)
    fun cancel(modelId: String)
}

data class ModelItem(
    val entry: CatalogEntry,
    val state: ModelState,
    val downloadedBytes: Long,
    val errorMessage: String?,
    val recommended: Boolean,
    val active: Boolean,
) {
    val progress: Float get() = if (entry.sizeBytes == 0L) 0f else downloadedBytes.toFloat() / entry.sizeBytes
}

/** What the Models screen and first-run flow use. */
class ModelManager(
    private val repository: ModelRepository,
    private val settings: SettingsRepository,
    private val scheduler: ModelDownloadScheduler,
    private val memory: MemoryInfo,
    private val modelsDir: String,
    private val platform: Platform,
) {
    val items: Flow<List<ModelItem>> = combine(repository.observeAll(), settings.settings) { installed, s ->
        val byId = installed.associateBy { it.id }
        val recommendedId = ModelCatalog.recommendedChatModel(memory.totalRamMb(), platform).id
        ModelCatalog.entries.map { e ->
            val i = byId[e.id]
            ModelItem(
                entry = e,
                state = i?.state ?: ModelState.NOT_DOWNLOADED,
                downloadedBytes = i?.downloadedBytes ?: 0,
                errorMessage = i?.errorMessage,
                recommended = e.id == recommendedId,
                active = e.id == s.activeChatModelId || e.id == s.activeEmbeddingModelId,
            )
        }
    }

    fun recommended(): CatalogEntry = ModelCatalog.recommendedChatModel(memory.totalRamMb(), platform)

    /** Downloads a chat model, plus the search model with the first chat model (design §4.3). */
    suspend fun download(modelId: String) {
        val wifiOnly = settings.settings.first().wifiOnlyDownloads
        scheduler.enqueue(modelId, wifiOnly)
        val entry = ModelCatalog.get(modelId) ?: return
        if (entry.kind == ModelKind.Chat) {
            val embedding = repository.get(ModelCatalog.BGE_SMALL)
            if (embedding == null || embedding.state != ModelState.READY) scheduler.enqueue(ModelCatalog.BGE_SMALL, wifiOnly)
        }
    }

    suspend fun pause(modelId: String) {
        scheduler.cancel(modelId)
        repository.get(modelId)?.let { repository.updateProgress(modelId, it.downloadedBytes, ModelState.PAUSED) }
    }

    suspend fun delete(modelId: String) {
        scheduler.cancel(modelId)
        val entry = ModelCatalog.get(modelId) ?: return
        FileOps.delete("$modelsDir/${entry.fileName}")
        FileOps.delete("$modelsDir/${entry.fileName}.part")
        repository.upsert(entry.toInstalled(ModelState.NOT_DOWNLOADED, 0))
        settings.update { s ->
            s.copy(
                activeChatModelId = s.activeChatModelId.takeIf { it != modelId },
                activeEmbeddingModelId = s.activeEmbeddingModelId.takeIf { it != modelId },
            )
        }
    }

    suspend fun setActive(modelId: String) {
        val entry = ModelCatalog.get(modelId) ?: return
        settings.update {
            if (entry.kind == ModelKind.Chat) it.copy(activeChatModelId = modelId) else it.copy(activeEmbeddingModelId = modelId)
        }
    }

    /** Local file of a downloaded model, or null. */
    suspend fun readyPath(modelId: String): String? =
        repository.get(modelId)?.takeIf { it.state == ModelState.READY }?.localPath

    /** Ready file for the active chat/embedding model; falls back to any ready model of that kind. */
    suspend fun activeModel(kind: ModelKind): InstalledModel? {
        val s = settings.settings.first()
        val wanted = if (kind == ModelKind.Chat) s.activeChatModelId else s.activeEmbeddingModelId
        val all = repository.observeAll().first().filter { it.kind == kind && it.state == ModelState.READY && it.localPath != null }
        return all.firstOrNull { it.id == wanted } ?: all.firstOrNull()
    }
}

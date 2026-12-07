package com.akash.pocketmind.sharedapp

import com.akash.pocketmind.coremodel.ModelSessions
import com.akash.pocketmind.coremodel.Platform
import com.akash.pocketmind.coremodel.ReadyChat
import com.akash.pocketmind.coremodel.ReadyEmbedder
import com.akash.pocketmind.coremodel.SettingsRepository
import com.akash.pocketmind.inferenceapi.EmbeddingEngine
import com.akash.pocketmind.inferenceapi.InferenceEngine
import com.akash.pocketmind.inferenceapi.LoadConfig
import com.akash.pocketmind.inferenceapi.LocalModel
import com.akash.pocketmind.inferenceapi.ModelKind
import com.akash.pocketmind.inferenceapi.ModelLoadException
import com.akash.pocketmind.modelmanager.ModelManager
import com.akash.pocketmind.platform.MemoryInfo
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Provisional defaults until the device benchmarks pick them (plan T5/T8, BUILD-NOTES):
 * 4 threads on Android (T7250: 2 big + 6 little cores), full Metal offload on iOS.
 */
const val DEFAULT_ANDROID_THREADS = 4
const val DEFAULT_IOS_THREADS = 4
const val IOS_ALL_GPU_LAYERS = 99
const val CONTEXT_SIZE = 2048
const val EMBEDDING_CONTEXT = 512

/** Loads the active chat and search models on first use and keeps them loaded. */
class DefaultModelSessions(
    private val manager: ModelManager,
    private val settings: SettingsRepository,
    private val chatEngine: InferenceEngine,
    private val embeddingEngine: EmbeddingEngine,
    private val memory: MemoryInfo,
    private val platform: Platform,
) : ModelSessions {
    private val mutex = Mutex()
    private var chatKey: String? = null
    private var embeddingKey: String? = null

    override suspend fun chat(): ReadyChat = mutex.withLock {
        val model = manager.activeModel(ModelKind.Chat)
            ?: throw ModelLoadException("No chat model yet. Download one on the Models screen.")
        val s = settings.settings.first()
        val threads = s.threads.takeIf { it > 0 } ?: if (platform == Platform.ANDROID) DEFAULT_ANDROID_THREADS else DEFAULT_IOS_THREADS
        val gpuLayers = if (platform == Platform.IOS && s.useGpu) IOS_ALL_GPU_LAYERS else 0
        val key = "${model.id}/$threads/$gpuLayers"
        if (key != chatKey) {
            // Model weights are memory-mapped; the KV cache and buffers come on top (~300 MB at 2048 ctx).
            val neededMb = (model.sizeBytes / (1024 * 1024)).toInt() + 300
            if (memory.availableMb() in 1 until neededMb) {
                throw ModelLoadException("Not enough free memory for this model (needs about $neededMb MB). Close other apps or pick a smaller model.")
            }
            chatKey = null
            chatEngine.load(LocalModel(model.id, model.localPath!!, ModelKind.Chat),
                LoadConfig(contextSize = CONTEXT_SIZE, threads = threads, gpuLayers = gpuLayers))
            chatKey = key
        }
        ReadyChat(chatEngine, model.id, CONTEXT_SIZE)
    }

    override suspend fun embedder(): ReadyEmbedder = mutex.withLock {
        val model = manager.activeModel(ModelKind.Embedding)
            ?: throw ModelLoadException("The search model is not downloaded yet. Download it on the Models screen.")
        if (model.id != embeddingKey) {
            embeddingKey = null
            embeddingEngine.load(LocalModel(model.id, model.localPath!!, ModelKind.Embedding),
                LoadConfig(contextSize = EMBEDDING_CONTEXT, threads = 2, gpuLayers = 0))
            embeddingKey = model.id
        }
        ReadyEmbedder(embeddingEngine, model.id)
    }

    override suspend fun unloadChat() = mutex.withLock {
        chatEngine.unload()
        chatKey = null
    }
}

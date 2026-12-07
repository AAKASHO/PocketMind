package com.akash.pocketmind.featurebenchmark

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.akash.pocketmind.coremodel.BenchmarkRepository
import com.akash.pocketmind.coremodel.BenchmarkRun
import com.akash.pocketmind.coremodel.ChunkRepository
import com.akash.pocketmind.coremodel.ModelSessions
import com.akash.pocketmind.coremodel.ModelState
import com.akash.pocketmind.coremodel.Platform
import com.akash.pocketmind.inferenceapi.LocalModel
import com.akash.pocketmind.inferenceapi.ModelKind
import com.akash.pocketmind.modelmanager.ModelManager
import com.akash.pocketmind.platform.DeviceInfo
import com.akash.pocketmind.platform.Sharer
import com.akash.pocketmind.rag.Retriever
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.time.TimeSource

data class BenchmarkUiState(
    val selectedModelId: String? = null,
    val threads: Int = 4,
    val useGpu: Boolean = true,
    val running: Boolean = false,
    val progress: String? = null,
    val error: String? = null,
)

data class ReadyModelOption(val id: String, val name: String, val path: String, val quant: String)

class BenchmarkViewModel(
    private val runner: BenchmarkRunner,
    private val repository: BenchmarkRepository,
    private val manager: ModelManager,
    private val sessions: ModelSessions,
    private val retriever: Retriever,
    private val chunks: ChunkRepository,
    private val sharer: Sharer,
    deviceInfo: DeviceInfo,
) : ViewModel() {
    val platform: Platform = deviceInfo.describe().platform

    private val _state = MutableStateFlow(BenchmarkUiState())
    val state: StateFlow<BenchmarkUiState> = _state.asStateFlow()

    val runs: StateFlow<List<BenchmarkRun>> = repository.observeRuns().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val models: StateFlow<List<ReadyModelOption>> = manager.items.map { items ->
        items.filter { it.state == ModelState.READY && it.entry.kind == ModelKind.Chat }
            .map { ReadyModelOption(it.entry.id, it.entry.displayName, "", it.entry.quant) }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private var job: Job? = null

    fun select(modelId: String) = _state.update { it.copy(selectedModelId = modelId) }
    fun setThreads(t: Int) = _state.update { it.copy(threads = t.coerceIn(1, 8)) }
    fun setGpu(on: Boolean) = _state.update { it.copy(useGpu = on) }
    fun dismissError() = _state.update { it.copy(error = null) }

    /** One config (3 runs). */
    fun run() = start { listOf(_state.value.threads to gpuLayers(_state.value.useGpu)) }

    /** Android: thread sweep 1, 2, 4, 6, 8. iOS: GPU on vs off. */
    fun sweep() = start {
        if (platform == Platform.ANDROID) listOf(1, 2, 4, 6, 8).map { it to 0 }
        else listOf(_state.value.threads to 99, _state.value.threads to 0)
    }

    fun cancel() { job?.cancel() }

    fun share() = sharer.shareText("PocketMind benchmark", "text/csv", CsvExporter.toCsv(runs.value))

    fun clearHistory() = viewModelScope.launch { repository.deleteAll() }

    private fun gpuLayers(on: Boolean) = if (platform == Platform.IOS && on) 99 else 0

    private fun start(configs: () -> List<Pair<Int, Int>>) {
        if (_state.value.running) return
        job = viewModelScope.launch {
            _state.update { it.copy(running = true, error = null) }
            try {
                val id = _state.value.selectedModelId ?: models.value.firstOrNull()?.id
                    ?: throw IllegalStateException("Download a chat model on the Models screen first.")
                val path = manager.readyPath(id) ?: throw IllegalStateException("This model is not downloaded.")
                val quant = models.value.first { it.id == id }.quant
                // Free the chat model so the benchmark measures one model at a time.
                sessions.unloadChat()
                val retrieval = measureRetrieval()
                for ((threads, gpu) in configs()) {
                    val run = runner.run(
                        BenchConfig(LocalModel(id, path, ModelKind.Chat), quant, threads, gpu),
                        retrieval,
                    ) { p -> _state.update { it.copy(progress = "threads $threads${if (gpu > 0) ", GPU" else ""}: $p") } }
                    repository.insert(run)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message ?: "Benchmark failed") }
            } finally {
                _state.update { it.copy(running = false, progress = null) }
            }
        }
    }

    /** Median of 20 searches over the indexed documents; null when nothing is indexed. */
    private suspend fun measureRetrieval(): RetrievalMeasurement? {
        val count = chunks.totalChunkCount()
        if (count == 0) return null
        val embedder = runCatching { sessions.embedder() }.getOrNull() ?: return null
        val times = (1..20).map {
            val mark = TimeSource.Monotonic.markNow()
            retriever.retrieve("How do I reset the device to factory settings?", embedder.modelId, null)
            mark.elapsedNow().inWholeMicroseconds / 1000.0
        }.sorted()
        return RetrievalMeasurement(times[10], count)
    }
}

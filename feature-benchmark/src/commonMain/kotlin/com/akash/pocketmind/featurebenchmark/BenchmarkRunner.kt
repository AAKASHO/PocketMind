package com.akash.pocketmind.featurebenchmark

import com.akash.pocketmind.corecommon.AppClock
import com.akash.pocketmind.coremodel.BenchmarkRun
import com.akash.pocketmind.inferenceapi.ChatMessage
import com.akash.pocketmind.inferenceapi.ChatRequest
import com.akash.pocketmind.inferenceapi.GenerationEvent
import com.akash.pocketmind.inferenceapi.InferenceEngine
import com.akash.pocketmind.inferenceapi.LoadConfig
import com.akash.pocketmind.inferenceapi.LocalModel
import com.akash.pocketmind.inferenceapi.Role
import com.akash.pocketmind.inferenceapi.SamplingParams
import com.akash.pocketmind.platform.DeviceInfo
import com.akash.pocketmind.platform.MemorySampler
import com.akash.pocketmind.platform.ThermalInfo
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.time.TimeSource

/** llama.cpp version compiled into the app (submodule tag). Recorded with every run. */
const val LLAMA_CPP_COMMIT = "b13013 (489b744)"

data class BenchConfig(
    val model: LocalModel,
    val quant: String,
    val threads: Int,
    val gpuLayers: Int = 0,
    val contextSize: Int = 2048,
    val runs: Int = 3,
)

/** One measured run (raw values; the saved row holds medians). */
data class RawRun(val loadMs: Long, val ttftMs: Long, val promptTokens: Int, val genTokens: Int,
                  val prefillTokPerSec: Double, val genTokPerSec: Double, val peakMemoryMb: Int)

/**
 * Fixed, versioned benchmark (design §9): prompt `bench-prompt-v1`, 128 generated tokens,
 * greedy, fixed seed, end-of-text ignored; fresh load per run; memory sampled every 50 ms;
 * 3 runs, medians saved plus the raw values in `notes`.
 */
class BenchmarkRunner(
    private val newEngine: () -> InferenceEngine,
    private val sampler: MemorySampler,
    private val deviceInfo: DeviceInfo,
    private val thermal: ThermalInfo,
    private val clock: AppClock = AppClock.System,
) {
    suspend fun run(config: BenchConfig, retrieval: RetrievalMeasurement? = null, onProgress: (String) -> Unit = {}): BenchmarkRun {
        val raws = (1..config.runs).map { i ->
            onProgress("Run $i of ${config.runs}…")
            runOnce(config)
        }
        val device = deviceInfo.describe()
        fun medianL(f: (RawRun) -> Long) = raws.map(f).sorted()[raws.size / 2]
        fun medianD(f: (RawRun) -> Double) = raws.map(f).sorted()[raws.size / 2]
        fun medianI(f: (RawRun) -> Int) = raws.map(f).sorted()[raws.size / 2]
        return BenchmarkRun(
            createdAt = clock.nowMillis(),
            platform = device.platform,
            appVersion = device.appVersion,
            llamaCppCommit = LLAMA_CPP_COMMIT,
            deviceModel = device.model,
            chip = device.chip,
            osVersion = device.osVersion,
            totalRamMb = device.totalRamMb,
            modelId = config.model.id,
            quant = config.quant,
            threads = config.threads,
            gpuLayers = config.gpuLayers,
            contextSize = config.contextSize,
            promptTokens = raws.first().promptTokens,
            genTokens = medianI { it.genTokens },
            loadMs = medianL { it.loadMs },
            ttftMs = medianL { it.ttftMs },
            prefillTokPerSec = medianD { it.prefillTokPerSec },
            genTokPerSec = medianD { it.genTokPerSec },
            peakMemoryMb = raws.maxOf { it.peakMemoryMb },
            memoryMetric = sampler.metricName,
            retrievalMs = retrieval?.medianMs,
            chunkCount = retrieval?.chunkCount,
            thermalNote = thermal.note(),
            notes = "$PROMPT_ID; ${config.runs} runs; raw ttftMs=${raws.map { it.ttftMs }}; " +
                "raw prefill t/s=${raws.map { it.prefillTokPerSec.r1() }}; raw gen t/s=${raws.map { it.genTokPerSec.r1() }}; " +
                "raw loadMs=${raws.map { it.loadMs }}",
        )
    }

    private suspend fun runOnce(config: BenchConfig): RawRun = coroutineScope {
        var peak = sampler.currentMb()
        val sampling = launch {
            while (isActive) { peak = maxOf(peak, sampler.currentMb()); delay(50) }
        }
        val engine = newEngine()
        try {
            val loadStart = TimeSource.Monotonic.markNow()
            engine.load(config.model, LoadConfig(contextSize = config.contextSize, threads = config.threads, gpuLayers = config.gpuLayers))
            val loadMs = loadStart.elapsedNow().inWholeMilliseconds
            var finished: GenerationEvent.Finished? = null
            engine.generate(REQUEST, PARAMS).collect { if (it is GenerationEvent.Finished) finished = it }
            val stats = checkNotNull(finished) { "benchmark generation did not finish" }.stats
            peak = maxOf(peak, sampler.currentMb())
            RawRun(
                loadMs = loadMs,
                ttftMs = stats.timeToFirstTokenMs,
                promptTokens = stats.promptTokens,
                genTokens = stats.generatedTokens,
                prefillTokPerSec = perSecond(stats.promptTokens, stats.prefillMs),
                // The first token is in TTFT; decodeMs covers the remaining ones.
                genTokPerSec = perSecond(stats.generatedTokens - 1, stats.decodeMs),
                peakMemoryMb = peak,
            )
        } finally {
            sampling.cancel()
            engine.unload()
        }
    }

    companion object {
        const val PROMPT_ID = "bench-prompt-v1"
        val PARAMS = SamplingParams(temperature = 0f, topP = 1f, maxTokens = 128, seed = 42, ignoreEos = true)

        /** Fixed text (~512 tokens with the chat template). Changing it requires a new PROMPT_ID. */
        val PROMPT: String = buildString {
            append("Summarise the following maintenance notes in five short bullet points.\n\n")
            val notes = listOf(
                "The pump in the north building was inspected on Monday. The inlet filter was clogged with fine sand and was replaced. Pressure returned to the normal range of two to three bar after the change.",
                "The backup generator started on the first attempt during the monthly test. It ran for thirty minutes under a light load. Fuel level dropped from eighty to seventy-four percent, which is expected.",
                "Two ceiling lights in the east corridor flicker when the lift is in use. The electrician suspects a loose neutral connection in the distribution board and will check it next week.",
                "The rooftop water tank was cleaned and disinfected. A small crack near the overflow pipe was sealed. The tank should be inspected again after the rainy season.",
                "Residents reported that the main gate closes too quickly. The closing delay was increased from eight to fifteen seconds and the safety sensor was cleaned.",
                "The fire extinguishers on floors one to four were checked. Three units were past their service date and were sent for refilling. Temporary units were placed in their positions.",
                "The parking area drain was blocked by leaves. It was cleared and a mesh cover was added to stop leaves from entering. Staff will check the cover every two weeks.",
                "The intercom on the third floor has a weak speaker. A replacement part has been ordered and should arrive within ten days. Until then, residents can use the phone number posted at the entrance.",
            )
            notes.forEachIndexed { i, n -> append("Note ${i + 1}: ").append(n).append("\n") }
        }
        val REQUEST = ChatRequest(listOf(ChatMessage(Role.User, PROMPT)))

        fun perSecond(tokens: Int, ms: Long): Double = if (ms <= 0 || tokens <= 0) 0.0 else tokens * 1000.0 / ms
        private fun Double.r1(): Double = kotlin.math.round(this * 10) / 10
    }
}

/** Median search time over 20 queries, with the number of chunks searched. */
data class RetrievalMeasurement(val medianMs: Double, val chunkCount: Int)

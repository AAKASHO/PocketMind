package com.akash.pocketmind.featurebenchmark

import com.akash.pocketmind.corecommon.AppClock
import com.akash.pocketmind.coremodel.BenchmarkRun
import com.akash.pocketmind.coremodel.Platform
import com.akash.pocketmind.inferenceapi.LocalModel
import com.akash.pocketmind.inferenceapi.ModelKind
import com.akash.pocketmind.inferencetesting.FakeInferenceEngine
import com.akash.pocketmind.platform.DeviceDescription
import com.akash.pocketmind.platform.DeviceInfo
import com.akash.pocketmind.platform.MemorySampler
import com.akash.pocketmind.platform.ThermalInfo
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BenchmarkRunnerTest {
    private val device = object : DeviceInfo {
        override fun describe() = DeviceDescription(Platform.ANDROID, "Test Phone", "T7250", "Android 15", 5800, "0.1.0")
    }
    private val sampler = object : MemorySampler {
        var mb = 100
        override val metricName = "peak RSS, sampled"
        override fun currentMb() = mb++
    }

    @Test
    fun runsThreeTimes_andSavesMediansWithMethodAndDevice() = runTest {
        var created = 0
        val runner = BenchmarkRunner({ created++; FakeInferenceEngine(List(200) { "t" }) }, sampler, device,
            object : ThermalInfo { override fun note() = "battery 30 °C" }, AppClock { 1234 })
        val run = runner.run(BenchConfig(LocalModel("qwen", "/q", ModelKind.Chat), "Q4_0", threads = 4))
        assertEquals(3, created)
        assertEquals(128, run.genTokens) // maxTokens with ignoreEos
        assertEquals("peak RSS, sampled", run.memoryMetric)
        assertEquals("T7250", run.chip)
        assertEquals(LLAMA_CPP_COMMIT, run.llamaCppCommit)
        assertTrue(run.notes.startsWith(BenchmarkRunner.PROMPT_ID))
        assertTrue(run.peakMemoryMb >= 100)
    }

    @Test
    fun benchmarkPrompt_isAbout512Tokens() {
        val estimate = BenchmarkRunner.PROMPT.length / 4
        assertTrue(estimate in 300..600, "estimate $estimate")
    }

    @Test
    fun csv_escapesAndHasHeader() {
        val r = BenchmarkRun(1, 5, Platform.ANDROID, "0.1", "b1", "Phone, Inc", "chip", "os", 1, "m", "Q4_0", 4, 0, 2048,
            500, 128, 900, 3000, 166.7, 8.25, 700, "peak RSS, sampled", null, null, "ok", "note \"x\"")
        val csv = CsvExporter.toCsv(listOf(r)).lines()
        assertTrue(csv[0].startsWith("createdAt,platform"))
        assertTrue(csv[1].contains("\"Phone, Inc\""))
        assertTrue(csv[1].contains("\"note \"\"x\"\"\""))
        assertTrue(csv[1].contains(",8.25,"))
    }

    @Test
    fun perSecond_handlesZero() {
        assertEquals(0.0, BenchmarkRunner.perSecond(10, 0))
        assertEquals(50.0, BenchmarkRunner.perSecond(100, 2000))
    }
}

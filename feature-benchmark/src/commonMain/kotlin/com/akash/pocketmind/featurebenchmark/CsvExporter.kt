package com.akash.pocketmind.featurebenchmark

import com.akash.pocketmind.coremodel.BenchmarkRun

/** CSV of saved runs, for README/benchmarks.md. Numbers are exactly as measured. */
object CsvExporter {
    private val header = listOf(
        "createdAt", "platform", "deviceModel", "chip", "osVersion", "totalRamMb", "appVersion", "llamaCppCommit",
        "modelId", "quant", "threads", "gpuLayers", "contextSize", "promptTokens", "genTokens", "loadMs", "ttftMs",
        "prefillTokPerSec", "genTokPerSec", "peakMemoryMb", "memoryMetric", "retrievalMs", "chunkCount", "thermalNote", "notes",
    )

    fun toCsv(runs: List<BenchmarkRun>): String = buildString {
        appendLine(header.joinToString(","))
        runs.forEach { r ->
            appendLine(
                listOf(
                    r.createdAt, r.platform, r.deviceModel, r.chip, r.osVersion, r.totalRamMb, r.appVersion, r.llamaCppCommit,
                    r.modelId, r.quant, r.threads, r.gpuLayers, r.contextSize, r.promptTokens, r.genTokens, r.loadMs, r.ttftMs,
                    fmt(r.prefillTokPerSec), fmt(r.genTokPerSec), r.peakMemoryMb, r.memoryMetric, r.retrievalMs?.let(::fmt) ?: "",
                    r.chunkCount ?: "", r.thermalNote, r.notes,
                ).joinToString(",") { escape(it.toString()) },
            )
        }
    }

    private fun fmt(d: Double): String = (kotlin.math.round(d * 100) / 100).toString()

    private fun escape(v: String): String =
        if (v.any { it == ',' || it == '"' || it == '\n' }) "\"" + v.replace("\"", "\"\"") + "\"" else v
}

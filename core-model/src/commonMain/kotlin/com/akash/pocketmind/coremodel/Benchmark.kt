package com.akash.pocketmind.coremodel

enum class Platform { ANDROID, IOS }

/** One saved benchmark result (design §9). Every number here was measured, never typed in. */
data class BenchmarkRun(
    val id: Long = 0,
    val createdAt: Long,
    val platform: Platform,
    val appVersion: String,
    val llamaCppCommit: String,
    val deviceModel: String,
    val chip: String,
    val osVersion: String,
    val totalRamMb: Int,
    val modelId: String,
    val quant: String,
    val threads: Int,
    val gpuLayers: Int,
    val contextSize: Int,
    val promptTokens: Int,
    val genTokens: Int,
    val loadMs: Long,
    val ttftMs: Long,
    val prefillTokPerSec: Double,
    val genTokPerSec: Double,
    val peakMemoryMb: Int,
    /** "peak RSS, sampled" (Android) or "peak footprint, sampled" (iOS); never compared as equal. */
    val memoryMetric: String,
    val retrievalMs: Double?,
    val chunkCount: Int?,
    val thermalNote: String,
    val notes: String,
)

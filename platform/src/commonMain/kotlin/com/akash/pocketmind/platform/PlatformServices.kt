package com.akash.pocketmind.platform

import com.akash.pocketmind.coremodel.Platform
import kotlinx.coroutines.flow.Flow

/*
 * The parts that differ per OS (design §7). What to do lives in common code; how the OS does
 * it lives in androidMain / iosMain behind these interfaces, bound by Koin in shared-app.
 */

/** App-private folders. Model files are excluded from iCloud backup on iOS. */
interface AppPaths {
    val filesDir: String
    val modelsDir: String get() = "$filesDir/models"
    val documentsDir: String get() = "$filesDir/documents"
    val databasePath: String
}

interface StorageInfo {
    /** Bytes the app can still write on the volume holding [path]. */
    fun availableBytes(path: String): Long
}

interface MemoryInfo {
    fun totalRamMb(): Int
    /** Memory this process can still use before the OS is likely to kill it. */
    fun availableMb(): Int
}

/** Emits when the OS asks the app to free memory (Android onTrimMemory, iOS memory warning). */
interface MemoryPressureMonitor {
    val events: Flow<Unit>
}

/** Samples this process's memory for the benchmark. Android: VmRSS; iOS: phys_footprint. */
interface MemorySampler {
    /** Shown next to the number: "peak RSS, sampled" or "peak footprint, sampled". */
    val metricName: String
    fun currentMb(): Int
}

interface ConnectivityMonitor {
    /** true when on Wi-Fi / unmetered network. */
    val isUnmetered: Flow<Boolean>
}

data class DeviceDescription(
    val platform: Platform,
    val model: String,
    val chip: String,
    val osVersion: String,
    val totalRamMb: Int,
    val appVersion: String,
)

interface DeviceInfo {
    fun describe(): DeviceDescription
}

interface ThermalInfo {
    /** e.g. "battery 31.5 °C" (Android) or "thermal state nominal" (iOS). */
    fun note(): String
}

/** Opens the system share sheet with text (CSV export). Nothing is sent automatically. */
interface Sharer {
    fun shareText(subject: String, mimeType: String, text: String)
}

/** Opens a draft email the user must send themselves ("Report this answer"). */
interface ReportSender {
    fun draftEmail(to: String, subject: String, body: String)
}

package com.akash.pocketmind.modelmanager

import com.akash.pocketmind.coremodel.CatalogEntry
import com.akash.pocketmind.coremodel.InstalledModel
import com.akash.pocketmind.coremodel.ModelRepository
import com.akash.pocketmind.coremodel.ModelState
import com.akash.pocketmind.platform.FileOps
import com.akash.pocketmind.platform.StorageInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem

/** An open HTTP response. Platform code supplies it; common code never touches network APIs. */
interface DownloadResponse {
    val statusCode: Int
    /** Bytes in this response body, or -1 if unknown. */
    val contentLength: Long
    /** Reads up to buffer.size bytes; returns -1 at the end. Blocking. */
    fun read(buffer: ByteArray): Int
    fun close()
}

/** Opens `GET url` with `Range: bytes=fromByte-` when fromByte > 0. */
fun interface DownloadTransport {
    suspend fun open(url: String, fromByte: Long): DownloadResponse
}

sealed interface DownloadOutcome {
    data object Installed : DownloadOutcome
    data class Failed(val message: String, val retryable: Boolean) : DownloadOutcome
}

/** Bytes kept free on top of what the download still needs (design §8). */
const val SPACE_MARGIN_BYTES = 500L * 1024 * 1024

/**
 * Resumable download into `<file>.part`, then [ModelInstaller]: Range resume (206 appends,
 * 200 restarts), storage check before start/resume, progress to the repository.
 * Used by the Android WorkManager worker; iOS hands NSURLSession's finished file to the installer.
 */
class ModelDownloader(
    private val transport: DownloadTransport,
    private val repository: ModelRepository,
    private val installer: ModelInstaller,
    private val storage: StorageInfo,
    private val modelsDir: String,
) {
    /** Blocking reads, file writes and hashing, so the whole download runs on [Dispatchers.IO], not the CPU-sized Default pool. */
    suspend fun download(entry: CatalogEntry, onProgress: (Long) -> Unit = {}): DownloadOutcome =
        withContext(Dispatchers.IO) {  return@withContext downloadBlocking(entry, onProgress) }

    private suspend fun downloadBlocking(entry: CatalogEntry, onProgress: (Long) -> Unit): DownloadOutcome {
        FileOps.createDirectories(modelsDir)
        val part = "$modelsDir/${entry.fileName}.part"
        var have = if (FileOps.exists(part)) FileOps.size(part) else 0L
        if (have > entry.sizeBytes) { FileOps.delete(part); have = 0 }

        val needed = entry.sizeBytes - have + SPACE_MARGIN_BYTES
        if (storage.availableBytes(modelsDir) < needed) {
            return fail(entry, have, "Not enough free space. Free ${(needed / 1_000_000)} MB and try again.", retryable = false)
        }
        repository.upsert(entry.toInstalled(ModelState.DOWNLOADING, have))

        if (have < entry.sizeBytes) {
            val response = try {
                transport.open(entry.url, have)
            } catch (e: Exception) {
                return fail(entry, have, "Network error: ${e.message}", retryable = true)
            }
            try {
                val append = when (response.statusCode) {
                    206 -> true
                    200 -> { have = 0; false } // server ignored Range: start over
                    416 -> true // nothing left to send; verify what we have
                    else -> return fail(entry, have, "Server returned ${response.statusCode}", retryable = response.statusCode >= 500)
                }
                if (response.statusCode != 416) {
                    SystemFileSystem.sink(Path(part), append = append).buffered().use { sink ->
                        val buf = ByteArray(256 * 1024)
                        var lastReport = 0L
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val n = response.read(buf)
                            if (n < 0) break
                            sink.write(buf, 0, n)
                            have += n
                            if (have > entry.sizeBytes) return fail(entry, 0, "Server sent more data than expected", retryable = true).also { FileOps.delete(part) }
                            if (have - lastReport >= 4 * 1024 * 1024) {
                                lastReport = have
                                repository.updateProgress(entry.id, have, ModelState.DOWNLOADING)
                                onProgress(have)
                            }
                        }
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                repository.updateProgress(entry.id, FileOps.size(part), ModelState.PAUSED)
                throw e
            } catch (e: Exception) {
                return fail(entry, FileOps.size(part), "Download interrupted: ${e.message}", retryable = true)
            } finally {
                response.close()
            }
        }
        if (FileOps.size(part) != entry.sizeBytes) {
            return fail(entry, FileOps.size(part), "Download incomplete", retryable = true)
        }
        return installer.install(entry, part)
    }

    private suspend fun fail(entry: CatalogEntry, have: Long, message: String, retryable: Boolean): DownloadOutcome.Failed {
        repository.upsert(entry.toInstalled(if (retryable) ModelState.PAUSED else ModelState.FAILED, have, error = message))
        return DownloadOutcome.Failed(message, retryable)
    }
}

/** Verifies a finished file and moves it into place (design §8, both platforms). */
class ModelInstaller(private val repository: ModelRepository, private val modelsDir: String) {
    suspend fun install(entry: CatalogEntry, downloadedPath: String): DownloadOutcome {
        repository.upsert(entry.toInstalled(ModelState.VERIFYING, entry.sizeBytes))
        val size = FileOps.size(downloadedPath)
        val sha = if (size == entry.sizeBytes) FileOps.sha256(downloadedPath) else ""
        if (sha != entry.sha256) {
            FileOps.delete(downloadedPath)
            val msg = "The downloaded file was damaged (checksum mismatch). Please download again."
            repository.upsert(entry.toInstalled(ModelState.FAILED, 0, error = msg))
            return DownloadOutcome.Failed(msg, retryable = false)
        }
        val finalPath = "$modelsDir/${entry.fileName}"
        FileOps.delete(finalPath)
        FileOps.move(downloadedPath, finalPath)
        repository.upsert(entry.toInstalled(ModelState.READY, entry.sizeBytes, localPath = finalPath))
        return DownloadOutcome.Installed
    }
}

internal fun CatalogEntry.toInstalled(state: ModelState, downloaded: Long, localPath: String? = null, error: String? = null) =
    InstalledModel(id, kind, fileName, sizeBytes, sha256, state, downloaded, localPath, error)

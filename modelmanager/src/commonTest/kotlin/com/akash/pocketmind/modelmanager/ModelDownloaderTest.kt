package com.akash.pocketmind.modelmanager

import com.akash.pocketmind.coremodel.CatalogEntry
import com.akash.pocketmind.coremodel.ModelState
import com.akash.pocketmind.coremodel.Platform
import com.akash.pocketmind.inferenceapi.ModelKind
import com.akash.pocketmind.inferencetesting.InMemoryModelRepository
import com.akash.pocketmind.platform.FileOps
import com.akash.pocketmind.platform.Sha256
import com.akash.pocketmind.platform.StorageInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.test.runTest
import kotlinx.io.files.Path
import kotlinx.io.files.SystemTemporaryDirectory
import kotlin.coroutines.ContinuationInterceptor
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertSame
import kotlin.test.assertTrue

class ModelDownloaderTest {
    private val dir = Path(SystemTemporaryDirectory, "pm-dl-${Random.nextLong().toULong()}").toString()
    private val payload = Random(1).nextBytes(300_000)
    private val sha = Sha256().apply { update(payload) }.digestHex()
    private val entry = CatalogEntry("m", "M", ModelKind.Chat, "r/m", "abc", "m.gguf", payload.size.toLong(), sha, "MIT", "Q4_0", 0)
    private val repo = InMemoryModelRepository()
    private var space = Long.MAX_VALUE
    private val storage = object : StorageInfo { override fun availableBytes(path: String) = space }

    /** Serves [payload]; honours Range unless [ignoreRange]; can cut the body after [cutAfter] bytes. */
    private inner class FakeServer(val ignoreRange: Boolean = false, val cutAfter: Int = Int.MAX_VALUE, val body: ByteArray = payload) : DownloadTransport {
        val requestedFrom = mutableListOf<Long>()
        override suspend fun open(url: String, fromByte: Long): DownloadResponse {
            requestedFrom += fromByte
            val start = if (ignoreRange) 0 else fromByte.toInt()
            val status = if (ignoreRange || fromByte == 0L) 200 else 206
            var pos = start
            val end = minOf(body.size.toLong(), start.toLong() + cutAfter).toInt()
            return object : DownloadResponse {
                override val statusCode = status
                override val contentLength = (body.size - start).toLong()
                override fun read(buffer: ByteArray): Int {
                    if (pos >= end) { if (end < body.size) throw RuntimeException("connection reset"); return -1 }
                    val n = minOf(buffer.size, end - pos)
                    body.copyInto(buffer, 0, pos, pos + n)
                    pos += n
                    return n
                }
                override fun close() = Unit
            }
        }
    }

    private fun downloader(server: DownloadTransport) = ModelDownloader(server, repo, ModelInstaller(repo, dir), storage, dir)

    @AfterTest
    fun cleanUp() {
        FileOps.delete("$dir/m.gguf"); FileOps.delete("$dir/m.gguf.part"); FileOps.delete(dir)
    }

    @Test
    fun fullDownload_verifiesAndInstalls() = runTest {
        assertIs<DownloadOutcome.Installed>(downloader(FakeServer()).download(entry))
        assertEquals(ModelState.READY, repo.get("m")!!.state)
        assertEquals("$dir/m.gguf", repo.get("m")!!.localPath)
        assertFalse(FileOps.exists("$dir/m.gguf.part"))
    }

    @Test
    fun download_runsBlockingWorkOnIoDispatcher() = runTest {
        var seen: ContinuationInterceptor? = null
        val server = FakeServer()
        val spy = DownloadTransport { url, from ->
            seen = currentCoroutineContext()[ContinuationInterceptor]
            server.open(url, from)
        }
        assertIs<DownloadOutcome.Installed>(downloader(spy).download(entry))
        assertSame(Dispatchers.IO, seen)
    }

    @Test
    fun resume_206_appends() = runTest {
        val first = downloader(FakeServer(cutAfter = 100_000)).download(entry)
        assertIs<DownloadOutcome.Failed>(first)
        assertTrue(first.retryable)
        assertEquals(100_000, FileOps.size("$dir/m.gguf.part"))
        val server = FakeServer()
        assertIs<DownloadOutcome.Installed>(downloader(server).download(entry))
        assertEquals(listOf(100_000L), server.requestedFrom)
    }

    @Test
    fun serverIgnoresRange_200_restarts() = runTest {
        downloader(FakeServer(cutAfter = 100_000)).download(entry)
        assertIs<DownloadOutcome.Installed>(downloader(FakeServer(ignoreRange = true)).download(entry))
        assertEquals(sha, FileOps.sha256("$dir/m.gguf"))
    }

    @Test
    fun checksumMismatch_deletesFile_failed() = runTest {
        val corrupt = payload.copyOf().also { it[10] = (it[10] + 1).toByte() }
        val outcome = downloader(FakeServer(body = corrupt)).download(entry)
        assertIs<DownloadOutcome.Failed>(outcome)
        assertEquals(ModelState.FAILED, repo.get("m")!!.state)
        assertFalse(FileOps.exists("$dir/m.gguf"))
        assertFalse(FileOps.exists("$dir/m.gguf.part"))
    }

    @Test
    fun notEnoughSpace_doesNotStart() = runTest {
        space = 1000
        val server = FakeServer()
        val outcome = downloader(server).download(entry)
        assertIs<DownloadOutcome.Failed>(outcome)
        assertTrue(server.requestedFrom.isEmpty())
        assertEquals(ModelState.FAILED, repo.get("m")!!.state)
    }

    @Test
    fun recommendedModel_dependsOnRam() {
        assertEquals("qwen2.5-0.5b-instruct-q4_0", ModelCatalog.recommendedChatModel(4_000, Platform.IOS).id)
        assertEquals("qwen2.5-1.5b-instruct-q4_0", ModelCatalog.recommendedChatModel(5_800, Platform.IOS).id)
        // T7250 (~5.8 GB): 0.5B until the benchmark gate says 1.5B is acceptable.
        assertEquals("qwen2.5-0.5b-instruct-q4_0", ModelCatalog.recommendedChatModel(5_800, Platform.ANDROID).id)
        assertEquals("qwen2.5-1.5b-instruct-q4_0", ModelCatalog.recommendedChatModel(12_000, Platform.ANDROID).id)
    }

    @Test
    fun catalogEntries_arePinned() {
        ModelCatalog.entries.forEach {
            assertEquals(40, it.revision.length, it.id)
            assertEquals(64, it.sha256.length, it.id)
            assertTrue(it.sizeBytes > 0)
            assertTrue(it.url.contains("/resolve/${it.revision}/"))
        }
    }
}

package com.akash.pocketmind.ingest

import com.akash.pocketmind.coremodel.DocumentKind
import com.akash.pocketmind.coremodel.DocumentStatus
import com.akash.pocketmind.coremodel.ModelSessions
import com.akash.pocketmind.coremodel.ReadyChat
import com.akash.pocketmind.coremodel.ReadyEmbedder
import com.akash.pocketmind.inferencetesting.FakeEmbeddingEngine
import com.akash.pocketmind.inferencetesting.InMemoryChunkRepository
import com.akash.pocketmind.inferencetesting.InMemoryDocumentRepository
import com.akash.pocketmind.platform.AppPaths
import com.akash.pocketmind.platform.FileOps
import com.akash.pocketmind.rag.PageText
import com.akash.pocketmind.rag.Retriever
import kotlinx.coroutines.test.runTest
import kotlinx.io.files.Path
import kotlinx.io.files.SystemTemporaryDirectory
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class IngestPipelineTest {
    private val dir = Path(SystemTemporaryDirectory, "pm-ingest-${Random.nextLong().toULong()}").toString()
    private val chunkRepo = InMemoryChunkRepository()
    private val docs = InMemoryDocumentRepository(chunkRepo)
    private val scheduled = mutableListOf<Long>()
    private var pdfPages = listOf(PageText(1, "Chapter one. " + "The router resets when you hold the pin. ".repeat(60)), PageText(2, "Warranty lasts two years. ".repeat(40)))
    private var onEmbed: suspend () -> Unit = {}

    private val embedder = object : com.akash.pocketmind.inferenceapi.EmbeddingEngine by FakeEmbeddingEngine(8) {
        override suspend fun embed(texts: List<String>): List<FloatArray> { onEmbed(); return FakeEmbeddingEngine(8).embed(texts) }
    }
    private val sessions = object : ModelSessions {
        override suspend fun chat(): ReadyChat = error("not used")
        override suspend fun embedder() = ReadyEmbedder(embedder, "emb")
        override suspend fun unloadChat() = Unit
    }
    private val pipeline = IngestPipeline(
        documents = docs,
        chunks = chunkRepo,
        extractor = object : TextExtractor { override suspend fun extractPdf(path: String) = ExtractedText(pdfPages, pdfPages.size) },
        importer = object : DocumentImporter {
            override suspend fun copyIntoApp(uri: String, destinationDir: String): ImportedFile {
                val path = "$destinationDir/${Random.nextInt()}.pdf"
                FileOps.writeText(path, uri)
                return ImportedFile(path, "Manual", uri.length.toLong(), "sha-of-$uri", DocumentKind.PDF)
            }
        },
        scheduler = object : IngestScheduler { override fun schedule(documentId: Long) { scheduled += documentId } },
        sessions = sessions,
        retriever = Retriever(chunkRepo, embedder),
        paths = object : AppPaths { override val filesDir = dir; override val databasePath = "$dir/db" },
        embedBatch = 4,
    )

    @Test
    fun importThenIndex_marksReady_withVectorsForEveryChunk() = runTest {
        val added = assertIs<ImportResult.Added>(pipeline.importFile("content://manual"))
        assertEquals(listOf(added.documentId), scheduled)
        assertEquals(DocumentStatus.IMPORTING, docs.get(added.documentId)!!.status)
        pipeline.index(added.documentId)
        val doc = docs.get(added.documentId)!!
        assertEquals(DocumentStatus.READY, doc.status)
        assertEquals(2, doc.pageCount)
        assertTrue(doc.chunkCount > 2)
        assertEquals(doc.chunkCount, doc.indexedChunks)
        assertEquals(doc.chunkCount, chunkRepo.vectors.size)
        assertEquals(setOf(1, 2), chunkRepo.chunks.values.map { it.page }.toSet())
    }

    @Test
    fun duplicateFile_isSkipped() = runTest {
        pipeline.importFile("content://same")
        val second = pipeline.importFile("content://same")
        assertIs<ImportResult.Duplicate>(second)
        assertEquals(1, scheduled.size)
    }

    @Test
    fun scannedPdf_noText_status() = runTest {
        pdfPages = listOf(PageText(1, " "), PageText(2, "\n"))
        val id = assertIs<ImportResult.Added>(pipeline.importFile("content://scan")).documentId
        pipeline.index(id)
        assertEquals(DocumentStatus.NO_TEXT, docs.get(id)!!.status)
        assertEquals(0, chunkRepo.chunks.size)
    }

    @Test
    fun documentDeletedDuringIndexing_stopsCleanly() = runTest {
        val id = assertIs<ImportResult.Added>(pipeline.importFile("content://big")).documentId
        var calls = 0
        onEmbed = { calls++; if (calls == 1) docs.delete(id) }
        pipeline.index(id)
        assertNull(docs.get(id))
        assertEquals(1, calls)
        assertTrue(chunkRepo.vectors.isEmpty())
    }

    @Test
    fun note_isIndexedWithoutPages() = runTest {
        val id = assertIs<ImportResult.Added>(pipeline.createNote("Wi-Fi", "The guest Wi-Fi password is on the fridge door.")).documentId
        pipeline.index(id)
        val doc = docs.get(id)!!
        assertEquals(DocumentStatus.READY, doc.status)
        assertEquals(DocumentKind.NOTE, doc.kind)
        assertEquals(listOf<Int?>(null), chunkRepo.chunks.values.map { it.page })
    }

    @Test
    fun cleaner_removesRunningHeadersAndJoinsHyphens() {
        val bodies = listOf("Routers need po-\nwer.", "Cables carry data.", "Lights blink green.", "Fans keep it cool.")
        val pages = bodies.mapIndexed { i, b -> PageText(i + 1, "ACME Manual\n$b\nPage ${i + 1}") }
        val cleaned = TextCleaner.clean(pages)
        assertEquals(listOf("Routers need power.") + bodies.drop(1), cleaned.map { it.text })
    }
}

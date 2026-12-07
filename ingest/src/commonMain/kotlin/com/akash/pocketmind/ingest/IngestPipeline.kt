package com.akash.pocketmind.ingest

import com.akash.pocketmind.corecommon.AppClock
import com.akash.pocketmind.corecommon.AppLogger
import com.akash.pocketmind.coremodel.ChunkRepository
import com.akash.pocketmind.coremodel.Document
import com.akash.pocketmind.coremodel.DocumentKind
import com.akash.pocketmind.coremodel.DocumentRepository
import com.akash.pocketmind.coremodel.DocumentStatus
import com.akash.pocketmind.coremodel.ModelSessions
import com.akash.pocketmind.platform.AppPaths
import com.akash.pocketmind.platform.FileOps
import com.akash.pocketmind.platform.Sha256
import com.akash.pocketmind.rag.Chunker
import com.akash.pocketmind.rag.PageText
import com.akash.pocketmind.rag.Retriever
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

data class ExtractedText(val pages: List<PageText>, val pageCount: Int)

/** Reads text per page. Android: PdfBox-Android; iOS: PDFKit. Text/Markdown files are read in common code. */
interface TextExtractor {
    suspend fun extractPdf(path: String): ExtractedText
}

/** A file the user picked, copied into app storage. */
data class ImportedFile(val path: String, val displayName: String, val sizeBytes: Long, val sha256: String, val kind: DocumentKind)

/** Copies a picked file (Android content:// URI, iOS file URL) into app storage. */
interface DocumentImporter {
    suspend fun copyIntoApp(uri: String, destinationDir: String): ImportedFile
}

/** Runs indexing for a document in the background. Android: WorkManager; iOS: in-app + BGProcessingTask. */
interface IngestScheduler {
    fun schedule(documentId: Long)
}

sealed interface ImportResult {
    data class Added(val documentId: Long) : ImportResult
    data class Duplicate(val existing: Document) : ImportResult
    data class Failed(val message: String) : ImportResult
}

/**
 * Ingest (design §5.5): copy → SHA-256 dedupe → extract per page → clean → chunk (never across
 * pages) → embed in batches → store vectors (+FTS via triggers) → READY. Checks between batches
 * that the document still exists, so deleting it mid-indexing just stops the work.
 */
class IngestPipeline(
    private val documents: DocumentRepository,
    private val chunks: ChunkRepository,
    private val extractor: TextExtractor,
    private val importer: DocumentImporter,
    private val scheduler: IngestScheduler,
    private val sessions: ModelSessions,
    private val retriever: Retriever,
    private val paths: AppPaths,
    private val clock: AppClock = AppClock.System,
    private val logger: AppLogger = AppLogger.None,
    private val chunker: Chunker = Chunker(),
    private val embedBatch: Int = 16,
) {
    suspend fun importFile(uri: String): ImportResult {
        val file = try {
            FileOps.createDirectories(paths.documentsDir)
            importer.copyIntoApp(uri, paths.documentsDir)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.error(TAG, "import failed", e)
            return ImportResult.Failed("Could not read this file.")
        }
        return addDocument(file)
    }

    suspend fun createNote(title: String, text: String): ImportResult {
        FileOps.createDirectories(paths.documentsDir)
        val bytes = text.encodeToByteArray()
        val sha = Sha256().apply { update(bytes) }.digestHex()
        val path = "${paths.documentsDir}/note-${clock.nowMillis()}.md"
        FileOps.writeText(path, text)
        return addDocument(ImportedFile(path, title.ifBlank { text.lineSequence().first().take(40) }, bytes.size.toLong(), sha, DocumentKind.NOTE))
    }

    private suspend fun addDocument(file: ImportedFile): ImportResult {
        documents.findBySha256(file.sha256)?.let { existing ->
            FileOps.delete(file.path)
            return ImportResult.Duplicate(existing)
        }
        val now = clock.nowMillis()
        val id = documents.insert(
            Document(0, file.displayName, file.kind, file.path, file.sha256, file.sizeBytes, 0,
                DocumentStatus.IMPORTING, null, null, 0, 0, now, now),
        )
        scheduler.schedule(id)
        return ImportResult.Added(id)
    }

    /** Indexes one document; safe to call again after a crash (resumes at unembedded chunks). */
    suspend fun index(documentId: Long) {
        val doc = documents.get(documentId) ?: return
        try {
            if (chunks.chunkCount(documentId) == 0) {
                val extracted = when (doc.kind) {
                    DocumentKind.PDF -> extractor.extractPdf(doc.localPath)
                    DocumentKind.TEXT, DocumentKind.NOTE -> ExtractedText(listOf(PageText(null, FileOps.readText(doc.localPath))), 1)
                }
                val cleaned = TextCleaner.clean(extracted.pages)
                val newChunks = chunker.chunk(cleaned)
                if (documents.get(documentId) == null) return
                if (newChunks.sumOf { it.text.length } < MIN_TEXT_CHARS) {
                    documents.update(doc.copy(pageCount = extracted.pageCount, status = DocumentStatus.NO_TEXT,
                        errorMessage = "No text found (scanned PDF?)", updatedAt = clock.nowMillis()))
                    return
                }
                chunks.insertChunks(documentId, newChunks)
                documents.update(doc.copy(pageCount = extracted.pageCount, chunkCount = newChunks.size,
                    status = DocumentStatus.INDEXING, updatedAt = clock.nowMillis()))
            }
            val embedder = sessions.embedder()
            val total = chunks.chunkCount(documentId)
            documents.updateStatus(documentId, DocumentStatus.INDEXING)
            // Counted once; then each batch adds its size (no re-reading of remaining chunks).
            var done = total - chunks.chunksWithoutVectors(documentId, embedder.modelId, Int.MAX_VALUE).size
            while (true) {
                currentCoroutineContext().ensureActive()
                if (documents.get(documentId) == null) return // deleted while indexing
                val batch = chunks.chunksWithoutVectors(documentId, embedder.modelId, embedBatch)
                if (batch.isEmpty()) break
                val vectors = embedder.engine.embed(batch.map { it.text })
                chunks.insertVectors(embedder.modelId, batch.map { it.id }.zip(vectors).toMap())
                done += batch.size
                documents.updateProgress(documentId, done, total)
            }
            documents.get(documentId)?.let {
                documents.update(it.copy(status = DocumentStatus.READY, embeddingModelId = embedder.modelId,
                    errorMessage = null, indexedChunks = total, chunkCount = total, updatedAt = clock.nowMillis()))
            }
            retriever.invalidate()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.error(TAG, "indexing failed for $documentId", e)
            if (documents.get(documentId) != null) {
                documents.updateStatus(documentId, DocumentStatus.FAILED, e.message ?: "Indexing failed")
            }
        }
    }

    suspend fun retry(documentId: Long) {
        documents.updateStatus(documentId, DocumentStatus.IMPORTING)
        scheduler.schedule(documentId)
    }

    suspend fun delete(documentId: Long) {
        val doc = documents.get(documentId) ?: return
        documents.delete(documentId)
        FileOps.delete(doc.localPath)
        retriever.invalidate()
    }

    private companion object {
        const val TAG = "Ingest"
        /** Less text than this in the whole file means it is probably a scanned PDF. */
        const val MIN_TEXT_CHARS = 20
    }
}

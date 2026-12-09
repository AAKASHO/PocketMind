package com.akash.pocketmind.ingest

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.akash.pocketmind.coremodel.DocumentKind
import com.akash.pocketmind.platform.Sha256
import com.akash.pocketmind.rag.PageText
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.io.File

/** PDF text per page with PdfBox-Android (Apache 2.0). PdfRenderer cannot extract text before API 35. */
class PdfBoxTextExtractor(private val context: Context) : TextExtractor {
    override suspend fun extractPdf(path: String, onPage: suspend (Int, Int) -> Unit): ExtractedText = withContext(Dispatchers.IO) {
        PDFBoxResourceLoader.init(context.applicationContext)
        PDDocument.load(File(path)).use { doc ->
            val stripper = PDFTextStripper()
            val pages = (1..doc.numberOfPages).map { page ->
                ensureActive()
                stripper.startPage = page
                stripper.endPage = page
                val text = PageText(page, stripper.getText(doc))
                onPage(page, doc.numberOfPages)
                text
            }
            ExtractedText(pages, doc.numberOfPages)
        }
    }
}

/** Copies a SAF content:// URI into app storage, hashing it in the same pass. */
class AndroidDocumentImporter(private val context: Context) : DocumentImporter {
    override suspend fun copyIntoApp(uri: String, destinationDir: String): ImportedFile = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val parsed = Uri.parse(uri)
        var name = "document"
        resolver.query(parsed, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) name = c.getString(0) ?: name
        }
        val mime = resolver.getType(parsed) ?: ""
        val kind = when {
            mime == "application/pdf" || name.endsWith(".pdf", true) -> DocumentKind.PDF
            else -> DocumentKind.TEXT
        }
        val safeName = name.replace(Regex("[^A-Za-z0-9._ -]"), "_")
        val target = File(destinationDir, "${System.currentTimeMillis()}-$safeName")
        val sha = Sha256()
        var size = 0L
        resolver.openInputStream(parsed).use { input ->
            requireNotNull(input) { "cannot open $uri" }
            target.outputStream().use { out ->
                val buf = ByteArray(1 shl 16)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    sha.update(buf, 0, n)
                    size += n
                }
            }
        }
        ImportedFile(target.absolutePath, name.substringBeforeLast('.').ifBlank { name }, size, sha.digestHex(), kind)
    }
}

class IndexWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params), KoinComponent {
    private val pipeline: IngestPipeline by inject()

    override suspend fun doWork(): Result {
        val id = inputData.getLong(KEY_DOCUMENT_ID, -1)
        if (id < 0) return Result.failure()
        android.util.Log.i("PocketMind", "IndexWorker start document=$id")
        try {
            pipeline.index(id)
            android.util.Log.i("PocketMind", "IndexWorker done document=$id")
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            // OutOfMemoryError and other hard failures are not Exceptions: without this the document stays "Importing" forever.
            pipeline.markFailed(id, e.message ?: e::class.simpleName ?: "Indexing failed")
            return Result.failure()
        }
        return Result.success()
    }

    companion object { const val KEY_DOCUMENT_ID = "document_id" }
}

class WorkManagerIngestScheduler(private val context: Context) : IngestScheduler {
    override fun schedule(documentId: Long) {
        val request = OneTimeWorkRequestBuilder<IndexWorker>()
            .setInputData(workDataOf(IndexWorker.KEY_DOCUMENT_ID to documentId))
            .setConstraints(Constraints.Builder().setRequiresStorageNotLow(true).build())
            .build()
        // One indexing job at a time: embedding is CPU-heavy and shares the native runtime.
        WorkManager.getInstance(context).enqueueUniqueWork("index", ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }

    override fun clearQueue() {
        WorkManager.getInstance(context).cancelUniqueWork("index")
    }
}

@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.akash.pocketmind.ingest

import com.akash.pocketmind.coremodel.DocumentKind
import com.akash.pocketmind.platform.FileOps
import com.akash.pocketmind.rag.PageText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import platform.Foundation.NSDate
import platform.Foundation.NSURL
import platform.Foundation.timeIntervalSince1970
import platform.PDFKit.PDFDocument

/** PDF text per page with Apple's PDFKit (built in, design §3.5). */
class PdfKitTextExtractor : TextExtractor {
    override suspend fun extractPdf(path: String, onPage: suspend (Int, Int) -> Unit): ExtractedText = withContext(Dispatchers.IO) {
        val doc = PDFDocument(uRL = NSURL.fileURLWithPath(path))
        val count = doc.pageCount.toInt()
        val pages = (0 until count).map { i ->
            ensureActive()
            val text = PageText(i + 1, doc.pageAtIndex(i.toULong())?.string ?: "")
            onPage(i + 1, count)
            text
        }
        ExtractedText(pages, count)
    }
}

/**
 * Copies a file picked with UIDocumentPickerViewController (a file URL, possibly security-scoped)
 * into Application Support, hashing it on the way.
 */
class IosDocumentImporter : DocumentImporter {
    override suspend fun copyIntoApp(uri: String, destinationDir: String): ImportedFile = withContext(Dispatchers.IO) {
        val url = NSURL.URLWithString(uri) ?: NSURL.fileURLWithPath(uri)
        val scoped = url.startAccessingSecurityScopedResource()
        try {
            val name = url.lastPathComponent ?: "document"
            val kind = if (name.endsWith(".pdf", ignoreCase = true)) DocumentKind.PDF else DocumentKind.TEXT
            val safe = name.replace(Regex("[^A-Za-z0-9._ -]"), "_")
            val target = "$destinationDir/${NSDate().timeIntervalSince1970.toLong()}-$safe"
            val sha = FileOps.copyWithSha256(url.path!!, target)
            ImportedFile(target, name.substringBeforeLast('.').ifBlank { name }, FileOps.size(target), sha, kind)
        } finally {
            if (scoped) url.stopAccessingSecurityScopedResource()
        }
    }
}

/**
 * iOS has no WorkManager: indexing runs in the app while it is open (progress shows in the
 * Library), one document at a time. Leftovers are picked up again on the next launch and by
 * the BGProcessingTask registered in the Swift entry point (design §7).
 */
class IosIngestScheduler(private val pipeline: () -> IngestPipeline) : IngestScheduler {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val queue = Channel<Long>(Channel.UNLIMITED)

    init {
        scope.launch { for (id in queue) pipeline().index(id) }
    }

    override fun schedule(documentId: Long) {
        queue.trySend(documentId)
    }
}

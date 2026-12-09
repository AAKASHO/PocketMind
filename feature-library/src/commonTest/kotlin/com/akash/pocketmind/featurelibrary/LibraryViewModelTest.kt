package com.akash.pocketmind.featurelibrary

import com.akash.pocketmind.coremodel.Document
import com.akash.pocketmind.coremodel.DocumentKind
import com.akash.pocketmind.coremodel.DocumentStatus
import com.akash.pocketmind.featurelibrary.LibraryViewModel.Companion.toRow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LibraryViewModelTest {
    private fun doc(status: DocumentStatus, indexed: Int = 0, total: Int = 0, pages: Int = 1, error: String? = null) =
        Document(1, "Manual", DocumentKind.PDF, "/p", "s", 10, pages, status, error, null, total, indexed, 0, 0)

    @Test
    fun statuses_mapToDesignStrings() {
        assertEquals("Importing", LibraryViewModel.statusText(doc(DocumentStatus.IMPORTING)))
        assertEquals("Indexing 3/10", LibraryViewModel.statusText(doc(DocumentStatus.INDEXING, 3, 10)))
        assertEquals("Ready · 12 pages", LibraryViewModel.statusText(doc(DocumentStatus.READY, pages = 12)))
        assertEquals("No text found (scanned PDF?)", LibraryViewModel.statusText(doc(DocumentStatus.NO_TEXT)))
        assertEquals("Failed: disk full", LibraryViewModel.statusText(doc(DocumentStatus.FAILED, error = "disk full")))
    }

    @Test
    fun importing_showsPageProgress_whileThePdfIsRead() {
        val reading = doc(DocumentStatus.IMPORTING, 12, 98)
        assertEquals("Reading page 12 of 98", LibraryViewModel.statusText(reading))
        assertEquals(12f / 98f, reading.toRow().progress)
        assertNull(doc(DocumentStatus.IMPORTING).toRow().progress)
    }

    @Test
    fun progress_onlyWhileWorking() {
        assertEquals(0.3f, doc(DocumentStatus.INDEXING, 3, 10).toRow().progress)
        assertNull(doc(DocumentStatus.READY).toRow().progress)
        assertTrue(doc(DocumentStatus.FAILED).toRow().canRetry)
    }
}

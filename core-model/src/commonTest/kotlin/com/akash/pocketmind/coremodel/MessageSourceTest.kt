package com.akash.pocketmind.coremodel

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class MessageSourceTest {
    private fun source(rank: Int, page: Int?, text: String) =
        MessageSource(rank, 0.9f, rank.toLong(), Chunk(rank.toLong(), 1, rank, page, text), "Resume")

    @Test
    fun label_includesSnippet_soSamePageChunksLookDifferent() {
        val a = source(1, 1, "Android developer with five years of experience in Kotlin and Compose.")
        val b = source(2, 1, "Worked at MobiKwik building payments features used by millions.")
        val c = source(3, 1, "Skills: Kotlin, Java, Jetpack Compose, Hilt, Room, coroutines.")
        // All three share the same document and page; the labels must still be distinct.
        assertNotEquals(a.label, b.label)
        assertNotEquals(b.label, c.label)
        assertEquals(true, a.label.startsWith("Resume, p. 1"))
    }

    @Test
    fun label_deletedDocument_isUnchanged() {
        val deleted = MessageSource(1, 0f, null, null, null)
        assertEquals("Deleted document", deleted.label)
    }

    @Test
    fun label_shortPassage_isNotTruncated() {
        val s = source(1, 2, "Short note.")
        assertEquals("Resume, p. 2 — Short note.", s.label)
    }
}

package com.akash.pocketmind.rag

import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RagCoreTest {

    @Test
    fun chunker_neverCrossesPages() {
        val pages = listOf(PageText(1, "Alpha. ".repeat(300)), PageText(2, "Beta. ".repeat(300)))
        val chunks = Chunker().chunk(pages)
        assertTrue(chunks.isNotEmpty())
        chunks.forEach { c ->
            val hasAlpha = "Alpha" in c.text
            val hasBeta = "Beta" in c.text
            assertTrue(!(hasAlpha && hasBeta), "chunk ${c.ordinal} mixes pages")
            assertEquals(if (hasAlpha) 1 else 2, c.page)
        }
        assertEquals(chunks.indices.toList(), chunks.map { it.ordinal })
    }

    @Test
    fun chunker_sizeAndOverlapAreAboutRight() {
        val words = List(2000) { "word$it" }.joinToString(" ")
        val chunks = Chunker(targetTokens = 250, overlapRatio = 0.15).chunk(listOf(PageText(null, words)))
        chunks.dropLast(1).forEach { assertTrue(it.text.length in 700..1000, "size ${it.text.length}") }
        // Overlap: the start of each chunk appears near the end of the previous one.
        for (i in 1 until chunks.size) {
            val firstWord = chunks[i].text.substringBefore(' ')
            val prev = chunks[i - 1].text
            assertTrue(firstWord in prev, "chunk $i does not overlap")
            val overlap = prev.length - prev.indexOf(firstWord)
            assertTrue(overlap in 80..260, "overlap $overlap chars")
        }
    }

    @Test
    fun chunker_skipsEmptyPages() {
        assertTrue(Chunker().chunk(listOf(PageText(1, "   "), PageText(2, ""))).isEmpty())
    }

    @Test
    fun vectorIndex_matchesNaive() {
        val rnd = Random(7)
        fun unit(n: Int) = FloatArray(n) { rnd.nextFloat() - 0.5f }.let { v ->
            val norm = kotlin.math.sqrt(v.sumOf { (it * it).toDouble() }).toFloat(); FloatArray(n) { v[it] / norm }
        }
        val entries = (1L..500L).map { it to unit(32) }
        val q = unit(32)
        val naive = entries.map { (id, v) -> id to v.indices.sumOf { (v[it] * q[it]).toDouble() }.toFloat() }
            .sortedByDescending { it.second }.take(10)
        val got = BruteForceVectorIndex(entries).search(q, 10)
        assertEquals(naive.map { it.first }, got.map { it.first })
        got.zip(naive).forEach { (a, b) -> assertTrue(abs(a.second - b.second) < 1e-4f) }
    }

    @Test
    fun vectorIndex_emptyIsSafe() {
        assertTrue(BruteForceVectorIndex(emptyList()).search(floatArrayOf(1f), 5).isEmpty())
    }

    @Test
    fun rrf_ordersByFusedScore() {
        // 3 is 2nd in both lists, so it beats 1 and 2 which are 1st in one list only.
        val fused = RankFusion.fuse(listOf(listOf(1L, 3L, 4L), listOf(2L, 3L)))
        assertEquals(3L, fused.first().first)
        assertEquals(1.0 / 62 + 1.0 / 62, fused.first().second, 1e-12)
        assertEquals(setOf(1L, 2L, 3L, 4L), fused.map { it.first }.toSet())
    }
}

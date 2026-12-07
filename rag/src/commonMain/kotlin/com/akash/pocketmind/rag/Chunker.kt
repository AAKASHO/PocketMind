package com.akash.pocketmind.rag

import com.akash.pocketmind.coremodel.NewChunk

/** Text of one page (1-based), or of a whole note/text file (page = null). */
data class PageText(val page: Int?, val text: String)

/**
 * Splits pages into chunks of about [targetTokens] tokens (estimated as chars / 4) with about
 * [overlapRatio] overlap, preferring sentence and word boundaries. Never crosses a page, so every
 * source chip can say "p. 12". Design §5.5.
 */
class Chunker(
    private val targetTokens: Int = 250,
    private val overlapRatio: Double = 0.15,
) {
    private val targetChars = targetTokens * 4
    private val overlapChars = (targetChars * overlapRatio).toInt()

    fun chunk(pages: List<PageText>): List<NewChunk> {
        val out = mutableListOf<NewChunk>()
        for (page in pages) {
            val text = page.text.trim()
            if (text.isEmpty()) continue
            var start = 0
            while (start < text.length) {
                var end = minOf(start + targetChars, text.length)
                if (end < text.length) end = bestBreak(text, start, end)
                val piece = text.substring(start, end).trim()
                if (piece.isNotEmpty()) out += NewChunk(out.size, page.page, piece)
                if (end >= text.length) break
                // Next chunk starts ~overlap before the end, at a word start.
                var next = maxOf(end - overlapChars, start + 1)
                while (next < end && !text[next - 1].isWhitespace()) next++
                start = next
            }
        }
        return out
    }

    /** A sentence end in the last 30% of the window, else a space, else the hard limit. */
    private fun bestBreak(text: String, start: Int, end: Int): Int {
        val minEnd = start + (end - start) * 7 / 10
        for (i in end downTo minEnd) {
            val c = text[i - 1]
            if ((c == '.' || c == '?' || c == '!' || c == '\n') && (i == text.length || text[i].isWhitespace())) return i
        }
        for (i in end downTo minEnd) if (text[i - 1].isWhitespace()) return i
        return end
    }
}

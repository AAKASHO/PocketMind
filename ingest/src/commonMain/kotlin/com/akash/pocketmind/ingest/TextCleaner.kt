package com.akash.pocketmind.ingest

import com.akash.pocketmind.rag.PageText

/**
 * Cleans extracted text before chunking: joins words hyphenated across lines, removes running
 * headers/footers (a first or last line repeated on most pages, page numbers ignored),
 * collapses whitespace while keeping paragraph breaks.
 */
object TextCleaner {
    fun clean(pages: List<PageText>): List<PageText> {
        val repeated = repeatedEdgeLines(pages)
        return pages.map { page ->
            val lines = page.text.replace("\r\n", "\n").replace('\r', '\n').lines()
            val kept = lines.filterIndexed { i, line ->
                val isEdge = i < 2 || i >= lines.size - 2
                !(isEdge && normalise(line) in repeated) && !(isEdge && isPageNumber(line))
            }
            PageText(page.page, tidy(kept.joinToString("\n")))
        }
    }

    fun tidy(text: String): String = text
        .replace(Regex("(\\p{L})-\\n(\\p{Ll})"), "$1$2") // hyphenated line breaks
        .replace(Regex("[ \\t\\u00A0]+"), " ")
        .replace(Regex(" *\\n *"), "\n")
        .replace(Regex("\\n{3,}"), "\n\n")
        .replace(Regex("(?<![.!?:\\n])\\n(?!\\n)"), " ") // single line breaks inside sentences
        .trim()

    private fun repeatedEdgeLines(pages: List<PageText>): Set<String> {
        if (pages.size < 3) return emptySet()
        val counts = HashMap<String, Int>()
        pages.forEach { p ->
            val lines = p.text.lines().map { it.trim() }.filter { it.isNotEmpty() }
            (lines.take(2) + lines.takeLast(2)).map(::normalise).filter { it.length >= 3 }.toSet()
                .forEach { counts[it] = (counts[it] ?: 0) + 1 }
        }
        return counts.filterValues { it >= pages.size * 0.6 }.keys
    }

    private fun normalise(line: String) = line.trim().lowercase().replace(Regex("\\d+"), "#")

    private fun isPageNumber(line: String) = line.trim().matches(Regex("(page\\s*)?\\d{1,4}(\\s*(of|/)\\s*\\d{1,4})?", RegexOption.IGNORE_CASE))
}

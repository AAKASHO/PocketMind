package com.akash.pocketmind.rag

/**
 * Reciprocal rank fusion: score(d) = Σ 1 / (k + rank), rank starting at 1, over every ranking
 * that contains d. Merges vector and keyword rankings without tuning score scales. k = 60.
 */
object RankFusion {
    fun fuse(rankings: List<List<Long>>, k: Int = 60): List<Pair<Long, Double>> {
        val scores = LinkedHashMap<Long, Double>()
        for (ranking in rankings) {
            ranking.forEachIndexed { index, id ->
                scores[id] = (scores[id] ?: 0.0) + 1.0 / (k + index + 1)
            }
        }
        return scores.entries.sortedByDescending { it.value }.map { it.key to it.value }
    }
}

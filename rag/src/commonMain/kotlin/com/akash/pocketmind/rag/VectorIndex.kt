package com.akash.pocketmind.rag

/** Nearest-neighbour search over L2-normalised vectors. Swappable for HNSW later (design §3.4). */
interface VectorIndex {
    val size: Int
    /** Top [k] (chunkId, cosine) pairs, best first. */
    fun search(query: FloatArray, k: Int): List<Pair<Long, Float>>
}

/**
 * Brute force over one flat FloatArray: 5,000 chunks × 384 dims is ~2M multiply-adds per query,
 * far less than one LLM token. Vectors are normalised, so cosine = dot product.
 */
class BruteForceVectorIndex(entries: List<Pair<Long, FloatArray>>) : VectorIndex {
    private val ids = LongArray(entries.size) { entries[it].first }
    private val dims = entries.firstOrNull()?.second?.size ?: 0
    private val data = FloatArray(entries.size * dims).also { flat ->
        entries.forEachIndexed { row, (_, v) ->
            require(v.size == dims) { "all vectors must have $dims dimensions" }
            v.copyInto(flat, row * dims)
        }
    }

    override val size: Int get() = ids.size

    override fun search(query: FloatArray, k: Int): List<Pair<Long, Float>> {
        if (ids.isEmpty() || k <= 0) return emptyList()
        require(query.size == dims) { "query has ${query.size} dims, index has $dims" }
        val scores = FloatArray(ids.size)
        for (row in ids.indices) {
            var dot = 0f
            val base = row * dims
            for (d in 0 until dims) dot += data[base + d] * query[d]
            scores[row] = dot
        }
        return scores.indices.sortedByDescending { scores[it] }.take(k).map { ids[it] to scores[it] }
    }
}

package com.akash.pocketmind.coredatabase

/** float32 little-endian packing for vector BLOBs, without java.nio (works on iOS too). */
object VectorPacking {
    fun pack(v: FloatArray): ByteArray {
        val out = ByteArray(v.size * 4)
        for (i in v.indices) {
            val bits = v[i].toRawBits()
            out[i * 4] = bits.toByte()
            out[i * 4 + 1] = (bits ushr 8).toByte()
            out[i * 4 + 2] = (bits ushr 16).toByte()
            out[i * 4 + 3] = (bits ushr 24).toByte()
        }
        return out
    }

    fun unpack(bytes: ByteArray): FloatArray {
        require(bytes.size % 4 == 0) { "vector blob size ${bytes.size} is not a multiple of 4" }
        return FloatArray(bytes.size / 4) { i ->
            val b = i * 4
            Float.fromBits(
                (bytes[b].toInt() and 0xFF) or
                    ((bytes[b + 1].toInt() and 0xFF) shl 8) or
                    ((bytes[b + 2].toInt() and 0xFF) shl 16) or
                    ((bytes[b + 3].toInt() and 0xFF) shl 24),
            )
        }
    }
}

/**
 * Turns a free-text question into a safe FTS4 MATCH expression: words of 2+ letters/digits,
 * OR-ed, so punctuation or quotes in the question can never break the query.
 */
object FtsQuery {
    private val stopWords = setOf(
        "the", "a", "an", "is", "are", "was", "were", "of", "to", "in", "on", "for", "and", "or",
        "what", "how", "why", "when", "where", "who", "which", "does", "do", "did", "it", "this",
        "that", "with", "as", "by", "be", "can", "my", "me", "i", "you", "about", "from",
    )

    fun build(question: String): String? {
        val words = Regex("[\\p{L}\\p{N}]{2,}").findAll(question.lowercase())
            .map { it.value }
            .filter { it !in stopWords }
            .distinct()
            .take(12)
            .toList()
        return if (words.isEmpty()) null else words.joinToString(" OR ") { "$it*" }
    }
}

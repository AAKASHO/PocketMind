package com.akash.pocketmind.inferenceapi

/**
 * Turns token byte pieces into text. One token can end in the middle of a multi-byte
 * character (emoji, Devanagari), so incomplete bytes are held until the next [feed].
 * Pure Kotlin (no `java.nio`), so it runs on Android and iOS. Not thread-safe; use one per generation.
 */
class Utf8StreamDecoder {
    private var pending: ByteArray = ByteArray(0)

    /** Returns all text that is complete so far. Invalid bytes become U+FFFD. */
    fun feed(bytes: ByteArray): String {
        val all = if (pending.isEmpty()) bytes else pending + bytes
        val keep = incompleteTailLength(all)
        pending = all.copyOfRange(all.size - keep, all.size)
        return all.decodeToString(0, all.size - keep)
    }

    /** Ends the stream: leftover incomplete bytes become one U+FFFD. Resets for reuse. */
    fun flush(): String {
        val out = if (pending.isEmpty()) "" else REPLACEMENT
        pending = ByteArray(0)
        return out
    }

    private companion object {
        const val REPLACEMENT = "�"

        /**
         * Length of a valid-but-unfinished UTF-8 sequence at the end of [bytes] (0..3).
         * Looks back at most 3 bytes for a lead byte whose sequence runs past the end.
         */
        fun incompleteTailLength(bytes: ByteArray): Int {
            val n = bytes.size
            for (back in 1..minOf(3, n)) {
                val b = bytes[n - back].toInt() and 0xFF
                if (b and 0xC0 == 0x80) continue // continuation byte: keep looking back
                val needed = when {
                    b and 0xE0 == 0xC0 -> 2
                    b and 0xF0 == 0xE0 -> 3
                    b and 0xF8 == 0xF0 -> 4
                    else -> 1 // ASCII or invalid lead: nothing to hold
                }
                return if (needed > back) back else 0
            }
            return 0
        }
    }
}

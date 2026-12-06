package com.akash.pocketmind.inferenceapi

import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CharsetDecoder
import java.nio.charset.CodingErrorAction

/**
 * Turns token byte pieces into text. One token can end in the middle of a multi-byte
 * character (emoji, Devanagari), so incomplete bytes are held until the next [feed].
 * Not thread-safe; use one per generation.
 */
class Utf8StreamDecoder {
    private val decoder: CharsetDecoder = Charsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPLACE)
        .onUnmappableCharacter(CodingErrorAction.REPLACE)

    private var pending: ByteArray = ByteArray(0)

    /** Returns all text that is complete so far. */
    fun feed(bytes: ByteArray): String {
        val input = ByteBuffer.wrap(pending + bytes)
        val out = decode(input, endOfInput = false)
        pending = ByteArray(input.remaining()).also { input.get(it) }
        return out
    }

    /** Ends the stream: leftover incomplete bytes become U+FFFD. Resets for reuse. */
    fun flush(): String {
        val input = ByteBuffer.wrap(pending)
        val out = StringBuilder(decode(input, endOfInput = true))
        val tail = CharBuffer.allocate(8)
        decoder.flush(tail)
        tail.flip()
        out.append(tail)
        decoder.reset()
        pending = ByteArray(0)
        return out.toString()
    }

    private fun decode(input: ByteBuffer, endOfInput: Boolean): String {
        val out = CharBuffer.allocate(input.remaining() * 2 + 8)
        decoder.decode(input, out, endOfInput)
        out.flip()
        return out.toString()
    }
}

package com.akash.pocketmind.inferenceapi

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class Utf8StreamDecoderTest {

    private fun decodeInPieces(bytes: ByteArray, cuts: List<Int>): String {
        val d = Utf8StreamDecoder()
        val bounds = listOf(0) + cuts + listOf(bytes.size)
        return bounds.zipWithNext { a, b -> d.feed(bytes.copyOfRange(a, b)) }.joinToString("") + d.flush()
    }

    @Test
    fun emojiSplitAcrossThreeFeeds_decodesOnce() {
        val bytes = "a😀b".encodeToByteArray() // 😀 is 4 bytes
        val out = decodeInPieces(bytes, listOf(2, 4))
        assertEquals("a😀b", out)
        assertFalse(out.contains('�'))
    }

    @Test
    fun emojiSplit1Plus3_and2Plus2_and3Plus1() {
        val bytes = "😀".encodeToByteArray()
        for (cut in 1..3) assertEquals("😀", decodeInPieces(bytes, listOf(cut)), "cut at $cut")
    }

    @Test
    fun devanagariFedByteByByte() {
        val text = "नमस्ते"
        val d = Utf8StreamDecoder()
        val out = buildString {
            text.encodeToByteArray().forEach { append(d.feed(byteArrayOf(it))) }
            append(d.flush())
        }
        assertEquals(text, out)
    }

    @Test
    fun incompleteSequence_isHeldBackUntilCompleted() {
        val bytes = "😀".encodeToByteArray()
        val d = Utf8StreamDecoder()
        assertEquals("", d.feed(bytes.copyOfRange(0, 3)))
        assertEquals("😀", d.feed(bytes.copyOfRange(3, 4)))
    }

    @Test
    fun invalidByte_becomesOneReplacementChar() {
        val d = Utf8StreamDecoder()
        assertEquals("�", d.feed(byteArrayOf(0xFF.toByte())) + d.flush())
    }

    @Test
    fun strayContinuationByte_becomesReplacement_textAroundSurvives() {
        val d = Utf8StreamDecoder()
        assertEquals("a�b", d.feed(byteArrayOf('a'.code.toByte(), 0x80.toByte(), 'b'.code.toByte())) + d.flush())
    }

    @Test
    fun danglingPartialSequence_becomesReplacementOnFlush_andDecoderIsReusable() {
        val d = Utf8StreamDecoder()
        val partial = "😀".encodeToByteArray().copyOfRange(0, 2)
        assertEquals("�", d.feed(partial) + d.flush())
        assertEquals("ok", d.feed("ok".encodeToByteArray()) + d.flush())
    }
}

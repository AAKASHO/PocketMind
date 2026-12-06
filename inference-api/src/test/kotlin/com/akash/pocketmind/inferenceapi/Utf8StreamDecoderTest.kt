package com.akash.pocketmind.inferenceapi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class Utf8StreamDecoderTest {

    @Test
    fun `emoji split across three feeds decodes once`() {
        val bytes = "a😀b".toByteArray() // 😀 is 4 bytes
        val d = Utf8StreamDecoder()
        val out = d.feed(bytes.copyOfRange(0, 2)) +
            d.feed(bytes.copyOfRange(2, 4)) +
            d.feed(bytes.copyOfRange(4, bytes.size)) +
            d.flush()
        assertEquals("a😀b", out)
        assertFalse(out.contains('�'))
    }

    @Test
    fun `devanagari split mid character`() {
        val text = "नमस्ते"
        val d = Utf8StreamDecoder()
        val out = buildString {
            text.toByteArray().forEach { append(d.feed(byteArrayOf(it))) }
            append(d.flush())
        }
        assertEquals(text, out)
    }

    @Test
    fun `incomplete sequence is held back until completed`() {
        val bytes = "😀".toByteArray()
        val d = Utf8StreamDecoder()
        assertEquals("", d.feed(bytes.copyOfRange(0, 3)))
        assertEquals("😀", d.feed(bytes.copyOfRange(3, 4)))
    }

    @Test
    fun `invalid byte becomes one replacement char on flush`() {
        val d = Utf8StreamDecoder()
        assertEquals("�", d.feed(byteArrayOf(0xFF.toByte())) + d.flush())
    }

    @Test
    fun `dangling partial sequence becomes replacement on flush and decoder is reusable`() {
        val d = Utf8StreamDecoder()
        val partial = "😀".toByteArray().copyOfRange(0, 2)
        assertEquals("�", d.feed(partial) + d.flush())
        assertEquals("ok", d.feed("ok".toByteArray()) + d.flush())
    }
}

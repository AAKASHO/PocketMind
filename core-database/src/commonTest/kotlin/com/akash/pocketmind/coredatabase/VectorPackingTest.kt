package com.akash.pocketmind.coredatabase

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull

class VectorPackingTest {
    @Test
    fun vectorPacking_roundTrips() {
        val v = floatArrayOf(0f, 1f, -1f, 0.123456f, Float.MIN_VALUE, -3.5e7f)
        assertContentEquals(v, VectorPacking.unpack(VectorPacking.pack(v)))
    }

    @Test
    fun packing_isLittleEndian() {
        // 1.0f = 0x3F800000 → bytes 00 00 80 3F
        assertContentEquals(byteArrayOf(0, 0, 0x80.toByte(), 0x3F), VectorPacking.pack(floatArrayOf(1f)))
    }

    @Test
    fun ftsQuery_dropsPunctuationAndStopWords() {
        assertEquals("reset* router*", FtsQuery.build("How do I reset the \"router\"?")!!.replace(" OR ", " "))
        assertNull(FtsQuery.build("what is it?"))
    }

    @Test
    fun ftsQuery_ignoresTwoLetterWords_soGreetingsCannotWildcardMatch() {
        // "hi*" would otherwise match "high", "hire" etc. in an indexed document (found on device).
        assertNull(FtsQuery.build("hi"))
        assertNull(FtsQuery.build("yo"))
        assertNull(FtsQuery.build("ok"))
        assertEquals("router*", FtsQuery.build("my router")!!)
    }
}

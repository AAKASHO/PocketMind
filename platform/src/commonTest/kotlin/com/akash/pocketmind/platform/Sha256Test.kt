package com.akash.pocketmind.platform

import kotlin.test.Test
import kotlin.test.assertEquals

class Sha256Test {
    @Test
    fun knownVectors() {
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", Sha256().digestHex())
        val abc = Sha256().apply { update("abc".encodeToByteArray()) }
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", abc.digestHex())
    }

    @Test
    fun incrementalEqualsOneShot() {
        val data = ByteArray(10_000) { (it * 31).toByte() }
        val one = Sha256().apply { update(data) }.digestHex()
        val inc = Sha256().apply { update(data, 0, 3333); update(data, 3333, 6667) }.digestHex()
        assertEquals(one, inc)
    }
}

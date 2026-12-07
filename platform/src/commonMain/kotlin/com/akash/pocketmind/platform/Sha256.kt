package com.akash.pocketmind.platform

/** Incremental SHA-256: MessageDigest on Android, CommonCrypto on iOS (both hardware-accelerated). */
expect class Sha256() {
    fun update(bytes: ByteArray, offset: Int = 0, length: Int = bytes.size)
    /** Lowercase hex digest. The instance must not be reused afterwards. */
    fun digestHex(): String
}

internal fun ByteArray.toHex(): String {
    val digits = "0123456789abcdef"
    val sb = StringBuilder(size * 2)
    for (b in this) {
        val v = b.toInt() and 0xFF
        sb.append(digits[v ushr 4]).append(digits[v and 0x0F])
    }
    return sb.toString()
}

package com.akash.pocketmind.platform

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.UByteVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.free
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.ptr
import kotlinx.cinterop.usePinned
import platform.CoreCrypto.CC_SHA256_CTX
import platform.CoreCrypto.CC_SHA256_DIGEST_LENGTH
import platform.CoreCrypto.CC_SHA256_Final
import platform.CoreCrypto.CC_SHA256_Init
import platform.CoreCrypto.CC_SHA256_Update

/** CommonCrypto incremental SHA-256 (hardware accelerated on Apple chips). */
@OptIn(ExperimentalForeignApi::class)
actual class Sha256 actual constructor() {
    private val ctx = nativeHeap.alloc<CC_SHA256_CTX>().also { CC_SHA256_Init(it.ptr) }
    private var done = false

    actual fun update(bytes: ByteArray, offset: Int, length: Int) {
        if (length == 0) return
        bytes.usePinned { pinned -> CC_SHA256_Update(ctx.ptr, pinned.addressOf(offset), length.toUInt()) }
    }

    actual fun digestHex(): String {
        check(!done) { "Sha256 already finished" }
        done = true
        val hex = memScoped {
            val out = allocArray<UByteVar>(CC_SHA256_DIGEST_LENGTH)
            CC_SHA256_Final(out, ctx.ptr)
            ByteArray(CC_SHA256_DIGEST_LENGTH) { out[it].toByte() }.toHex()
        }
        nativeHeap.free(ctx)
        return hex
    }
}

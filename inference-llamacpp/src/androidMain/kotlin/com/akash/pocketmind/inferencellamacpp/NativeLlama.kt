package com.akash.pocketmind.inferencellamacpp

/** JNI entry points in `libpocketmind.so` (src/androidMain/cpp/pocketmind_jni.cpp). Text crosses as UTF-8 bytes. */
internal object NativeLlama {
    /** Null when loaded; otherwise why the library could not be loaded. */
    val loadError: String? = try {
        System.loadLibrary("pocketmind")
        null
    } catch (e: UnsatisfiedLinkError) {
        e.message ?: "native library missing"
    }

    external fun load(path: String, contextSize: Int, batchSize: Int, threads: Int, embeddings: Boolean): Long
    external fun free(handle: Long)
    external fun tokenize(handle: Long, text: ByteArray, addSpecial: Boolean): IntArray?
    external fun applyChatTemplate(handle: Long, roles: Array<String>, contents: Array<ByteArray>): ByteArray?
    external fun decode(handle: Long, tokens: IntArray, startPos: Int, wantOutput: Boolean): Int
    external fun setSampler(handle: Long, temperature: Float, topP: Float, seed: Int): Int
    external fun sample(handle: Long): Int
    external fun isEndOfGeneration(handle: Long, token: Int): Boolean
    external fun tokenPiece(handle: Long, token: Int): ByteArray?
    external fun clearKv(handle: Long)
    external fun contextSize(handle: Long): Int
    external fun embeddingSize(handle: Long): Int
    external fun embedding(handle: Long): FloatArray?
    external fun lastError(): String
    external fun systemInfo(): String
}

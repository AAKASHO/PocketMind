package com.akash.pocketmind.platform

import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readString

/** File helpers in common code over kotlinx-io (no java.io). */
object FileOps {
    private const val CHUNK = 1 shl 20

    fun exists(path: String): Boolean = SystemFileSystem.exists(Path(path))

    fun size(path: String): Long = SystemFileSystem.metadataOrNull(Path(path))?.size ?: 0L

    fun delete(path: String) {
        if (exists(path)) SystemFileSystem.delete(Path(path), mustExist = false)
    }

    fun createDirectories(path: String) = SystemFileSystem.createDirectories(Path(path))

    /** Atomic rename on the same volume. */
    fun move(from: String, to: String) = SystemFileSystem.atomicMove(Path(from), Path(to))

    fun readText(path: String): String = SystemFileSystem.source(Path(path)).buffered().use { it.readString() }

    fun writeText(path: String, text: String) {
        SystemFileSystem.sink(Path(path)).buffered().use { it.write(text.encodeToByteArray()) }
    }

    /** Streams the file through SHA-256 in 1 MB pieces; [onProgress] gets bytes read so far. */
    fun sha256(path: String, onProgress: (Long) -> Unit = {}): String {
        val hasher = Sha256()
        var total = 0L
        val buf = ByteArray(CHUNK)
        SystemFileSystem.source(Path(path)).buffered().use { source ->
            while (true) {
                val n = source.readAtMostTo(buf, 0, CHUNK)
                if (n <= 0) break
                hasher.update(buf, 0, n)
                total += n
                onProgress(total)
            }
        }
        return hasher.digestHex()
    }

    /** Copies [from] to [to], returning the SHA-256 of the copied bytes (one pass). */
    fun copyWithSha256(from: String, to: String): String {
        val hasher = Sha256()
        val buf = ByteArray(CHUNK)
        SystemFileSystem.source(Path(from)).buffered().use { src ->
            SystemFileSystem.sink(Path(to)).buffered().use { dst ->
                while (true) {
                    val n = src.readAtMostTo(buf, 0, CHUNK)
                    if (n <= 0) break
                    hasher.update(buf, 0, n)
                    dst.write(buf, 0, n)
                }
            }
        }
        return hasher.digestHex()
    }
}

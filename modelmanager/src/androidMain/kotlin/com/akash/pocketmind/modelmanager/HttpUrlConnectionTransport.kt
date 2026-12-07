package com.akash.pocketmind.modelmanager

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/** The app's only HTTP client (Android). Follows Hugging Face's redirect to its CDN. */
class HttpUrlConnectionTransport : DownloadTransport {
    override suspend fun open(url: String, fromByte: Long): DownloadResponse = withContext(Dispatchers.IO) {
        var current = URL(url)
        var connection: HttpURLConnection
        var redirects = 0
        while (true) {
            connection = (current.openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000
                readTimeout = 30_000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "PocketMind")
                if (fromByte > 0) setRequestProperty("Range", "bytes=$fromByte-")
            }
            val code = connection.responseCode
            if (code in 300..399 && redirects < 5) {
                val location = connection.getHeaderField("Location") ?: break
                connection.disconnect()
                current = URL(current, location)
                redirects++
                continue
            }
            break
        }
        val conn = connection
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else null
        object : DownloadResponse {
            override val statusCode = code
            override val contentLength = conn.contentLengthLong
            override fun read(buffer: ByteArray): Int = stream?.read(buffer) ?: -1
            override fun close() {
                runCatching { stream?.close() }
                conn.disconnect()
            }
        }
    }
}

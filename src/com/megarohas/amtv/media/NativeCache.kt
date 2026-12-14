package com.megarohas.amtv.media

import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** Small helpers shared by the animated-cover and logo caches. */
internal object NativeCache {
    fun sha1(s: String): String =
        MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    /** GET [url] (optionally one byte range) into memory, at most [max] bytes. */
    fun get(url: String, max: Long, range: Pair<Long, Long>? = null): ByteArray {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 8000
            c.readTimeout = 15000
            c.instanceFollowRedirects = true
            c.setRequestProperty("User-Agent", UA)
            if (range != null) c.setRequestProperty("Range", "bytes=${range.first}-${range.second}")
            val code = c.responseCode
            if (code !in 200..299) throw IOException("http $code")
            return c.inputStream.use { readCapped(it, max) }
        } finally {
            c.disconnect()
        }
    }

    fun text(url: String): String = String(get(url, 4L shl 20), Charsets.UTF_8)

    fun readCapped(input: InputStream, max: Long): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(65536)
        var total = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > max) throw IOException("too big")
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    /** Deletes the least recently used files of [dir] matching [suffix] until they fit in [budget] bytes. */
    fun trim(dir: File, suffix: String, budget: Long) {
        val files = dir.listFiles { f -> f.name.endsWith(suffix) }?.sortedBy { it.lastModified() } ?: return
        var total = files.sumOf { it.length() }
        for (f in files) {
            if (total <= budget) break
            total -= f.length()
            f.delete()
        }
    }

    fun status(code: Int, reason: String): WebResourceResponse =
        WebResourceResponse("text/plain", "utf-8", code, reason, mapOf("Access-Control-Allow-Origin" to "*"), ByteArrayInputStream(ByteArray(0)))

    /**
     * A cached file to the WebView, with byte ranges (a <video> asks for ranges when it seeks or loops).
     */
    fun serve(file: File, mime: String, rangeHeader: String?): WebResourceResponse {
        if (!file.isFile) return status(404, "Not Found")
        file.setLastModified(System.currentTimeMillis())
        val len = file.length()
        var start = 0L
        var end = len - 1
        val m = rangeHeader?.let { Regex("bytes=(\\d*)-(\\d*)").find(it) }
        if (m != null) {
            val (a, b) = m.destructured
            if (a.isEmpty() && b.isNotEmpty()) start = maxOf(0L, len - b.toLong())
            else if (a.isNotEmpty()) {
                start = a.toLong()
                if (b.isNotEmpty()) end = minOf(b.toLong(), len - 1)
            }
            if (start > end || start >= len) {
                return WebResourceResponse(mime, null, 416, "Range Not Satisfiable",
                    mapOf("Content-Range" to "bytes */$len", "Access-Control-Allow-Origin" to "*"), ByteArrayInputStream(ByteArray(0)))
            }
        }
        val count = end - start + 1
        val raf = RandomAccessFile(file, "r")
        raf.seek(start)
        val stream = object : FilterInputStream(java.io.FileInputStream(raf.fd)) {
            var left = count
            override fun read(): Int {
                if (left <= 0) return -1
                val r = super.read()
                if (r >= 0) left--
                return r
            }

            override fun read(b: ByteArray, off: Int, n: Int): Int {
                if (left <= 0) return -1
                val r = super.read(b, off, minOf(n.toLong(), left).toInt())
                if (r > 0) left -= r
                return r
            }

            override fun available(): Int = minOf(left, Int.MAX_VALUE.toLong()).toInt()
            override fun close() { raf.close() }
        }
        val headers = mutableMapOf(
            "Accept-Ranges" to "bytes",
            "Content-Length" to count.toString(),
            "Cache-Control" to "no-cache",
            "Access-Control-Allow-Origin" to "*",
        )
        return if (m != null) {
            headers["Content-Range"] = "bytes $start-$end/$len"
            WebResourceResponse(mime, null, 206, "Partial Content", headers, stream)
        } else {
            WebResourceResponse(mime, null, 200, "OK", headers, stream)
        }
    }

    const val UA = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
}

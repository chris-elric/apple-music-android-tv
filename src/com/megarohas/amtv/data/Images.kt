package com.megarohas.amtv.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import com.megarohas.amtv.media.NativeCache
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Pictures for the interface: Apple's artwork, asked for at exactly the size shown (the URL says so), decoded off
 * the main thread, kept in memory (an eighth of the app's heap) and on disk (120 MB, least recently used out).
 * One download per address at a time.
 */
object Images {
    private lateinit var dir: File
    private val pool = Executors.newFixedThreadPool(4)
    private val mem = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 8 / 1024).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount / 1024
    }
    private val waiting = ConcurrentHashMap<String, Task<Bitmap>>()
    private var writes = 0

    fun init(c: Context) { dir = File(c.cacheDir, "img").apply { mkdirs() } }

    fun cached(url: String): Bitmap? = if (url.isEmpty()) null else mem.get(url)

    fun load(url: String): Task<Bitmap> {
        if (url.isEmpty()) return Task.failed(IllegalArgumentException("no url"))
        mem.get(url)?.let { return Task.of(it) }
        waiting[url]?.let { return it }
        val t = Task.pending<Bitmap>()
        waiting[url] = t
        pool.execute {
            try {
                val f = File(dir, NativeCache.sha1(url))
                val bytes = if (f.isFile) {
                    f.setLastModified(System.currentTimeMillis())
                    f.readBytes()
                } else {
                    NativeCache.get(url, 20L shl 20).also { b ->
                        f.writeBytes(b)
                        if (++writes % 50 == 0) NativeCache.trim(dir, "", 120L shl 20)
                    }
                }
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply {
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }) ?: throw IllegalStateException("undecodable")
                mem.put(url, bmp)
                t.resolve(bmp)
            } catch (e: Throwable) {
                t.reject(e)
            } finally {
                waiting.remove(url)
            }
        }
        return t
    }

    /** Warm the cache for [url] without waiting. */
    fun prefetch(url: String) { if (url.isNotEmpty() && mem.get(url) == null) load(url) }
}

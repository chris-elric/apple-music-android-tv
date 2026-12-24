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
    // three workers at background priority: decoding never takes a core from the frame being drawn
    private val pool = Executors.newFixedThreadPool(3, Async.lowFactory("img", 4))
    private val mem = object : LruCache<String, Bitmap>(minOf(Runtime.getRuntime().maxMemory() / 8, 48L shl 20).toInt() / 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount / 1024
    }
    private val waiting = ConcurrentHashMap<String, Task<Bitmap>>()
    private var writes = 0

    fun init(c: Context) {
        dir = File(c.cacheDir, "img").apply { mkdirs() }
        // a box that says it is short of memory (1-1.5 GB) keeps half as many pictures in memory
        val am = c.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
        if (am?.isLowRamDevice == true) mem.resize(maxOf(8 shl 10, mem.maxSize() / 2))
    }

    /** The system asks for memory back: out of sight, the pictures in memory go (the disk keeps them). */
    fun trim(level: Int) {
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) mem.evictAll()
        else if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) mem.trimToSize(mem.maxSize() / 2)
    }

    fun cached(url: String): Bitmap? = if (url.isEmpty()) null else mem.get(url)

    /** Artwork only shown (never read back): kept in graphics memory (Android 8+), uploaded once when decoded. */
    fun cachedArt(url: String): Bitmap? = if (url.isEmpty()) null else mem.get(artKey(url))
    fun loadArt(url: String): Task<Bitmap> = load(url, hw = com.megarohas.amtv.ui.Gpu.ok)
    private fun artKey(url: String) = if (com.megarohas.amtv.ui.Gpu.ok) "hw|$url" else url

    /** A picture that came from elsewhere (AirPlay's cover) kept under [url], so [load] finds it like any other. */
    fun put(url: String, bytes: ByteArray) {
        try { val f = File(dir, NativeCache.sha1(url)); f.parentFile?.mkdirs(); f.writeBytes(bytes) } catch (e: Exception) {}
    }

    fun load(url: String, hw: Boolean = false): Task<Bitmap> {
        if (url.isEmpty()) return Task.failed(IllegalArgumentException("no url"))
        val key = if (hw) "hw|$url" else url
        mem.get(key)?.let { return Task.of(it) }
        waiting[key]?.let { return it }
        val t = Task.pending<Bitmap>()
        waiting[key] = t
        pool.execute {
            try {
                val f = File(dir, NativeCache.sha1(url))
                val bytes = if (f.isFile) {
                    f.setLastModified(System.currentTimeMillis())
                    f.readBytes()
                } else {
                    NativeCache.get(url, 20L shl 20).also { b ->
                        // a full disk must not cost the picture: it is shown anyway, just not kept
                        try { f.parentFile?.mkdirs(); f.writeBytes(b); if (++writes % 50 == 0) NativeCache.trim(dir, "", 120L shl 20) } catch (e: Exception) { f.delete() }
                    }
                }
                var bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply {
                    inPreferredConfig = if (hw && android.os.Build.VERSION.SDK_INT >= 26) Bitmap.Config.HARDWARE else Bitmap.Config.ARGB_8888
                })
                if (bmp == null && hw) bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                if (bmp == null) throw IllegalStateException("undecodable")
                if (!hw) bmp.prepareToDraw()
                mem.put(key, bmp)
                t.resolve(bmp)
            } catch (e: Throwable) {
                t.reject(e)
            } finally {
                waiting.remove(key)
            }
        }
        return t
    }

    /** Warm the cache for [url] without waiting. */
    fun prefetch(url: String) { if (url.isNotEmpty() && mem.get(url) == null) load(url) }
}

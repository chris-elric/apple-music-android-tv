package com.megarohas.amtv.media

import android.content.Context
import android.os.SystemClock
import android.util.Log
import android.webkit.WebResourceResponse
import com.megarohas.amtv.Core
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Animated covers, downloaded by the app instead of the WebView's JavaScript: the clip's rung is picked and its
 * fMP4 pieces listed by the native core (Rust), fetched here into one MP4 file on disk, and handed to the page as
 * https://music.apple.com/amtv/clip/<name>.mp4 (served with byte ranges). Nothing tens of megabytes large sits in
 * the page's memory any more, and a cover seen before starts from disk, without the network.
 */
class MotionClips(ctx: Context) {
    private val dir = File(ctx.cacheDir, "motion").apply { mkdirs() }
    private val pool = Executors.newFixedThreadPool(2, com.megarohas.amtv.data.Async.lowFactory("motion", 4))
    private val waiting = ConcurrentHashMap<String, MutableList<(JSONObject?) -> Unit>>()

    /**
     * The clip of [src] for a place that wants [need] p ([forced] or automatic), never above [cap] (0: no cap).
     * [done] gets {url, size, mb, ms, cached, sizes} or {error}, on a background thread.
     */
    fun request(src: String, need: Int, forced: Boolean, cap: Int, done: (JSONObject?) -> Unit) {
        if (!Core.loaded || !src.startsWith("https://")) { done(null); return }
        lastAsk = SystemClock.elapsedRealtime()
        val key = NativeCache.sha1("v3|$src|$need|$forced|$cap")
        val first = synchronized(waiting) {
            val list = waiting[key]
            if (list != null) { list.add(done); false } else { waiting[key] = mutableListOf(done); true }
        }
        if (!first) return
        pool.execute {
            val r = try {
                load(key, src, need, forced, cap)
            } catch (e: Exception) {
                Log.w(TAG, "clip $src: $e")
                JSONObject().put("error", e.message ?: e.javaClass.simpleName)
            }
            val all = synchronized(waiting) { waiting.remove(key) } ?: return@execute
            for (cb in all) cb(r)
        }
    }

    private fun load(key: String, src: String, need: Int, forced: Boolean, cap: Int): JSONObject {
        val t0 = SystemClock.elapsedRealtime()
        val meta = File(dir, "$key.json")
        if (meta.isFile) {
            try {
                val m = JSONObject(meta.readText())
                val f = File(dir, m.getString("file"))
                if (f.isFile && f.length() == m.optLong("bytes", -1)) {
                    return result(f, m.optInt("size"), m.optString("sizes"), t0, true, 0)
                }
            } catch (ignored: Exception) {
            }
        }
        var url = src
        var media = NativeCache.text(src)
        var size = 0
        var sizes = ""
        if (media.contains("#EXT-X-STREAM-INF")) {
            val pick = Core.clipPick(media, src, need, forced, cap)
            if (pick.isNullOrEmpty()) return JSONObject().put("error", "no H.264 rung")
            val parts = pick.split('\t')
            size = parts[0].toIntOrNull() ?: 0
            url = parts[1]
            sizes = parts.getOrElse(2) { "" }
            media = NativeCache.text(url)
        }
        // From here on the rung is known. Not kept yet: the cover starts at once on that rung's own playlist (never
        // the master — the player climbed to the top rung, whatever the setting said), and the file is made in the
        // background for next time. Waiting for the whole download first left covers still for seconds, or for good
        // behind other downloads.
        if (url != src) {
            val m = media; val sz = size; val ss = sizes
            if (synchronized(saving) { saving.add(key) }) saver.execute {
                try {
                    // One at a time, and only while no cover is starting: several clips downloading in full at once
                    // took the connection from the covers being streamed, and every cover after the first stood still
                    // for seconds. A cover that started less than 4 s ago, or the next one asked for, goes first.
                    while (true) {
                        val quiet = SystemClock.elapsedRealtime() - lastAsk
                        if (quiet >= 4000) break
                        Thread.sleep(4000 - quiet + 50)
                    }
                    keep(key, url, m, sz, ss, t0)
                } catch (e: Exception) { Log.w(TAG, "keep $url: $e") }
                finally { synchronized(saving) { saving.remove(key) } }
            }
            return JSONObject().put("stream", url).put("size", sz).put("sizes", ss).put("error", "aún no guardado")
        }
        return try { keep(key, url, media, size, sizes, t0) } catch (e: Exception) {
            JSONObject().put("error", e.message ?: e.javaClass.simpleName)
        }
    }

    private val saving = HashSet<String>()
    private val saver = Executors.newSingleThreadExecutor(com.megarohas.amtv.data.Async.lowFactory("motion-save", 10))
    /** When a cover last asked for its clip (a download waits until covers have been quiet for a while). */
    @Volatile private var lastAsk = 0L

    private fun keep(key: String, url: String, media0: String, size: Int, sizes: String, t0: Long): JSONObject {
        val meta = File(dir, "$key.json")
        val media = media0
        val plan = Core.clipPlan(media, url) ?: return JSONObject().put("error", "plan")
        if (plan == "!encrypted") return JSONObject().put("error", "encrypted")
        if (plan == "!noinit") return JSONObject().put("error", "no init part (TS)")
        val name = NativeCache.sha1(url) + "-d.mp4"
        val total = Regex("#EXTINF:([0-9.]+)").findAll(media).sumOf { it.groupValues[1].toDoubleOrNull() ?: 0.0 }
        val file = File(dir, name)
        val reqs = plan.split('\n').filter { it.isNotBlank() }.map { line ->
            val p = line.split('\t')
            val s = p[1].toLong()
            Triple(p[0], s, p[2].toLong())
        }
        if (!file.isFile) {
            val tmp = File(dir, "$name.part")
            var got = 0L
            var patched = false
            try {
                dir.mkdirs()                                    // the system may have emptied the cache folder
                FileOutputStream(tmp).use { out ->
                    for ((u, s, e) in reqs) {
                        var b = NativeCache.get(u, MAX_BYTES - got, if (s >= 0) s to e else null)
                        got += b.size
                        if (got > MAX_BYTES) throw IOException("too big")
                        if (!patched) { patched = true; b = withDuration(b, total) }
                        out.write(b)
                    }
                }
                // an MP4 starts with a box (ftyp, styp, moof, sidx…); anything else (an error page) is not kept
                val head = ByteArray(8)
                java.io.FileInputStream(tmp).use { it.read(head) }
                val box = String(head, 4, 4, Charsets.ISO_8859_1)
                if (box !in setOf("ftyp", "styp", "moof", "sidx", "moov", "free")) throw IOException("not an mp4 ($box)")
                if (!tmp.renameTo(file)) throw IOException("rename")
            } finally {
                tmp.delete()
            }
            NativeCache.trim(dir, ".mp4", BUDGET)
        }
        meta.writeText(JSONObject().put("file", name).put("bytes", file.length()).put("size", size).put("sizes", sizes).toString())
        return result(file, size, sizes, t0, false, reqs.size)
    }

    /**
     * The clip's length written into its header (an `mehd` box in moov/mvex, from the playlist's segment lengths):
     * pieces of an HLS stream joined into one file carry no length, and the player, not knowing where the clip
     * ends, only got the loop's next round ready once the last frame was shown — the cover stood still for seconds
     * each time it started over. Anything unexpected leaves the piece as it was.
     */
    private fun withDuration(b: ByteArray, seconds: Double): ByteArray {
        if (seconds <= 0) return b
        fun u32(o: Int) = ((b[o].toLong() and 0xff) shl 24) or ((b[o + 1].toLong() and 0xff) shl 16) or ((b[o + 2].toLong() and 0xff) shl 8) or (b[o + 3].toLong() and 0xff)
        fun type(o: Int) = String(b, o + 4, 4, Charsets.ISO_8859_1)
        fun child(start: Int, end: Int, t: String): Int {
            var o = start
            while (o + 8 <= end) { val sz = u32(o).toInt(); if (sz < 8 || o + sz > end) return -1; if (type(o) == t) return o; o += sz }
            return -1
        }
        return try {
            val moov = child(0, b.size, "moov"); if (moov < 0) return b
            val moovEnd = moov + u32(moov).toInt()
            val mvhd = child(moov + 8, moovEnd, "mvhd"); val mvex = child(moov + 8, moovEnd, "mvex")
            if (mvhd < 0 || mvex < 0) return b
            val mvexEnd = mvex + u32(mvex).toInt()
            if (child(mvex + 8, mvexEnd, "mehd") >= 0) return b
            val v1 = b[mvhd + 8].toInt() == 1
            val timescale = u32(mvhd + if (v1) 28 else 20)
            if (timescale <= 0) return b
            val dur = (seconds * timescale).toLong()
            val mehd = java.nio.ByteBuffer.allocate(20).apply { putInt(20); put("mehd".toByteArray()); putInt(0x01000000); putLong(dur) }.array()
            val out = java.io.ByteArrayOutputStream(b.size + 20)
            out.write(b, 0, mvex + 8)
            out.write(mehd)
            out.write(b, mvex + 8, b.size - (mvex + 8))
            val r = out.toByteArray()
            fun put32(o: Int, v: Long) { r[o] = (v shr 24).toByte(); r[o + 1] = (v shr 16).toByte(); r[o + 2] = (v shr 8).toByte(); r[o + 3] = v.toByte() }
            put32(moov, u32(moov) + 20); put32(mvex, u32(mvex) + 20)
            r
        } catch (e: Throwable) { b }
    }

    private fun result(f: File, size: Int, sizes: String, t0: Long, cached: Boolean, parts: Int): JSONObject =
        JSONObject()
            .put("url", "https://music.apple.com/amtv/clip/${f.name}")
            .put("size", size)
            .put("sizes", sizes)
            .put("mb", f.length() / 1e6)
            .put("ms", SystemClock.elapsedRealtime() - t0)
            .put("parts", parts)
            .put("cached", cached)

    /** The file behind a [request] answer's url (the native interface plays it directly). */
    fun file(url: String): File? {
        val name = url.substringAfterLast('/')
        // the clips are named "<sha1>-d.mp4" (the "-d" ones carry their length): the old pattern without "-d" found
        // none of them, so every cover played Apple's whole playlist at its top quality, whatever the setting said
        if (!name.matches(Regex("[0-9a-f]{40}(-d)?\\.mp4"))) return null
        return File(dir, name).takeIf { it.isFile }
    }

    /** /amtv/clip/<name>.mp4 */
    fun serve(name: String, range: String?): WebResourceResponse {
        if (!name.matches(Regex("[0-9a-f]{40}(-d)?\\.mp4"))) return NativeCache.status(404, "Not Found")
        return NativeCache.serve(File(dir, name), "video/mp4", range)
    }

    companion object {
        /** The app's one instance (the native interface asks it directly). */
        var shared: MotionClips? = null
        private const val TAG = "amtv.motion"
        private const val MAX_BYTES = 90_000_000L        // as before: a clip bigger than this is streamed instead
        private const val BUDGET = 300L * 1024 * 1024    // clips kept on disk, least recently shown let go first
    }
}

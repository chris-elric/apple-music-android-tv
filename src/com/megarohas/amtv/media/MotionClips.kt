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
        val key = NativeCache.sha1("$src|$need|$forced|$cap")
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
        val plan = Core.clipPlan(media, url) ?: return JSONObject().put("error", "plan")
        if (plan == "!encrypted") return JSONObject().put("error", "encrypted")
        if (plan == "!noinit") return JSONObject().put("error", "no init part (TS)")
        val name = NativeCache.sha1(url) + ".mp4"
        val file = File(dir, name)
        val reqs = plan.split('\n').filter { it.isNotBlank() }.map { line ->
            val p = line.split('\t')
            val s = p[1].toLong()
            Triple(p[0], s, p[2].toLong())
        }
        if (!file.isFile) {
            val tmp = File(dir, "$name.part")
            var total = 0L
            try {
                dir.mkdirs()                                    // the system may have emptied the cache folder
                FileOutputStream(tmp).use { out ->
                    for ((u, s, e) in reqs) {
                        val b = NativeCache.get(u, MAX_BYTES - total, if (s >= 0) s to e else null)
                        total += b.size
                        if (total > MAX_BYTES) throw IOException("too big")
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
        if (!name.matches(Regex("[0-9a-f]{40}\\.mp4"))) return null
        return File(dir, name).takeIf { it.isFile }
    }

    /** /amtv/clip/<name>.mp4 */
    fun serve(name: String, range: String?): WebResourceResponse {
        if (!name.matches(Regex("[0-9a-f]{40}\\.mp4"))) return NativeCache.status(404, "Not Found")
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

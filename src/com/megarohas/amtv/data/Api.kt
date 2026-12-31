package com.megarohas.amtv.data

import android.content.Context
import android.net.Uri
import com.megarohas.amtv.media.NativeCache
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/**
 * Apple's music API (amp-api.music.apple.com) with the session's tokens — what MusicKit's api.music() did for the
 * page (tv_core.js T.api / T.send):
 *  - GETs share a cache by path + parameters (5 min unless said), failures are not cached;
 *  - Apple's occasional 500 "Upstream Service Error" is tried twice more (400 ms, 800 ms);
 *  - `persist`: the last answer is also kept on disk (home, browse, radio) and shown at once on the next start,
 *    while a fresh copy loads quietly for the time after;
 *  - an expired session (401/403) gets fresh tokens from the page once, then the call is made again.
 */
object Api {
    private const val HOST = "https://amp-api.music.apple.com"
    private class Hit(val t: Long, val task: Task<JSONObject>)
    private val cache = HashMap<String, Hit>()
    private lateinit var dir: File

    fun init(c: Context) { dir = File(c.filesDir, "api").apply { mkdirs() } }

    /** Developer bench only: answers instead of Apple (path → JSON). */
    internal var debug: ((String) -> JSONObject?)? = null

    fun sf(): String = Session.storefront

    /** T.api: GET [path] ({sf} = storefront) with [params]; [ttl] ms; [persist] keeps it between launches. */
    fun get(path: String, params: Map<String, Any?> = emptyMap(), ttl: Long = 5 * 60_000L, persist: Boolean = false): Task<JSONObject> {
        val p = path.replace("{sf}", sf())
        val key = p + "?" + params.entries.joinToString("&") { it.key + "=" + it.value }
        synchronized(cache) {
            val hit = cache[key]
            if (hit != null && System.currentTimeMillis() - hit.t < (if (ttl <= 0) 5 * 60_000L else ttl)) return hit.task
            if (persist && hit == null) {
                val stored = File(dir, NativeCache.sha1(key) + ".json")
                if (stored.isFile) {
                    try {
                        val t = Task.of(JSONObject(stored.readText()))
                        cache[key] = Hit(System.currentTimeMillis(), t)
                        fetch(p, params).then { keep(key, it) }
                        return t
                    } catch (ignored: Exception) {
                    }
                }
            }
            val t = fetch(p, params)
            cache[key] = Hit(System.currentTimeMillis(), t)
            t.catch { synchronized(cache) { if (cache[key]?.task === t) cache.remove(key) } }
            if (persist) t.then { keep(key, it) }
            return t
        }
    }

    private fun keep(key: String, data: JSONObject) {
        synchronized(cache) { cache[key] = Hit(System.currentTimeMillis(), Task.of(data)) }
        Async.io { try { File(dir, NativeCache.sha1(key) + ".json").writeText(data.toString()) } catch (ignored: Exception) {} }
    }

    /** T.forget: drops cached answers whose path starts with [prefix] (memory and disk). */
    fun forget(prefix: String) {
        val p = prefix.replace("{sf}", sf())
        synchronized(cache) { cache.keys.removeAll { it.startsWith(p) } }
        if (p.isEmpty()) Async.io { dir.listFiles()?.forEach { it.delete() } }
    }

    /** Every cached answer (a storefront change). */
    fun clear() { synchronized(cache) { cache.clear() } }

    private fun fetch(path: String, params: Map<String, Any?>): Task<JSONObject> = Task.run {
        var i = 0
        while (true) {
            try {
                return@run request("GET", path, params) ?: JSONObject()
            } catch (e: ApiError) {
                val retry = i < 2 && (e.status in 500..599 || (e.message ?: "").contains("upstream", true))
                if (!retry) throw e
                Thread.sleep(400L * (i + 1))
                i++
            }
        }
        @Suppress("UNREACHABLE_CODE") JSONObject()
    }

    /** T.send: a write, or a read that must be fresh. null for 202/204. */
    fun send(method: String, path: String, params: Map<String, Any?> = emptyMap()): Task<JSONObject?> =
        Task.run { request(method, path.replace("{sf}", sf()), params) }

    /** One request (background thread); a 401/403 refreshes the session once and tries again. */
    fun request(method: String, path: String, params: Map<String, Any?>, again: Boolean = true): JSONObject? {
        debug?.let { return it(path) }
        val b = Uri.parse(if (path.startsWith("http")) path else HOST + path).buildUpon()
        if (!path.contains("offset=")) for ((k, v) in params) if (v != null) b.appendQueryParameter(k, v.toString())
        val c = URL(b.build().toString()).openConnection() as HttpURLConnection
        try {
            c.requestMethod = method
            c.connectTimeout = 8000
            c.readTimeout = 15000
            c.setRequestProperty("Authorization", "Bearer " + Session.dev)
            c.setRequestProperty("Music-User-Token", Session.user)
            c.setRequestProperty("Origin", "https://music.apple.com")
            c.setRequestProperty("Referer", "https://music.apple.com/")
            c.setRequestProperty("Accept-Language", Locale.getDefault().toLanguageTag())
            c.setRequestProperty("User-Agent", NativeCache.UA)
            if (method != "GET") c.setFixedLengthStreamingMode(0)
            val code = c.responseCode
            if ((code == 401 || code == 403) && again) {
                c.disconnect()
                try { Session.refresh().await() } catch (e: Throwable) { throw ApiError(code, "unauthorized") }
                return request(method, path, params, false)
            }
            val body = (if (code >= 400) c.errorStream else c.inputStream)?.use { NativeCache.readCapped(it, 24L shl 20) }
            val text = body?.toString(Charsets.UTF_8) ?: ""
            if (code >= 400) {
                val msg = try { JSONObject(text).optJSONArray("errors")?.optJSONObject(0)?.optString("title") } catch (e: Exception) { null }
                throw ApiError(code, msg ?: c.responseMessage ?: "error")
            }
            if (code == 202 || code == 204 || text.isBlank()) return null
            return JSONObject(text)
        } catch (e: ApiError) {
            throw e
        } catch (e: IOException) {
            throw ApiError(0, e.message ?: "network")
        } finally {
            c.disconnect()
        }
    }
}

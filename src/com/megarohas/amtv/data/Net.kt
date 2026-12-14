package com.megarohas.amtv.data

import com.megarohas.amtv.media.NativeCache
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Plain web requests for the lyrics sources and Apple's public pages (tv_lyrics.js net: the page went through the
 * app's /amtv/net proxy; here the app asks directly, with the same per-host headers). null on any failure.
 */
object Net {
    private const val UA = "Mozilla/5.0 (Linux; Android 12; Smart TV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Safari/537.36"

    fun text(url: String, ms: Int = 8000): String? {
        var c: HttpURLConnection? = null
        return try {
            val u = URL(url)
            c = u.openConnection() as HttpURLConnection
            c.connectTimeout = minOf(ms, 5000)
            c.readTimeout = ms
            c.instanceFollowRedirects = true
            c.setRequestProperty("Accept", "application/json, text/plain, */*")
            c.setRequestProperty("User-Agent", UA)
            when (u.host) {
                "c.y.qq.com" -> c.setRequestProperty("Referer", "https://y.qq.com/")
                "music.163.com" -> c.setRequestProperty("Referer", "https://music.163.com/")
                "apic-desktop.musixmatch.com" -> c.setRequestProperty("Cookie", "AWSELBCORS=0; AWSELB=0")
            }
            if (c.responseCode >= 400) return null
            val cap = if (u.host == "music.apple.com") 12L shl 20 else 4L shl 20
            val body = c.inputStream.use { NativeCache.readCapped(it, cap) }
            if (body.size > 4_000_000 && u.host != "music.apple.com") null else String(body, Charsets.UTF_8)
        } catch (e: Exception) {
            null
        } finally {
            c?.disconnect()
        }
    }

    fun json(url: String, ms: Int = 8000): JSONObject? = text(url, ms)?.let { t -> try { JSONObject(t) } catch (e: Exception) { null } }
    fun jsonArray(url: String, ms: Int = 8000): JSONArray? = text(url, ms)?.let { t -> try { JSONArray(t) } catch (e: Exception) { null } }
    fun any(url: String, ms: Int = 8000): Any? = text(url, ms)?.trim()?.let { t ->
        try { if (t.startsWith("[")) JSONArray(t) else JSONObject(t) } catch (e: Exception) { null }
    }

    /** a=1&b=2, empty values left out (tv_lyrics.js q). */
    fun q(vararg kv: Pair<String, Any?>): String = kv.filter { it.second != null && it.second.toString().isNotEmpty() }
        .joinToString("&") { enc(it.first) + "=" + enc(it.second.toString()) }

    fun enc(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
}

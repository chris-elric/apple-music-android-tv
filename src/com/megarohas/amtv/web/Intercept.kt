package com.megarohas.amtv.web

import android.content.res.AssetManager
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import com.megarohas.amtv.media.Logos
import com.megarohas.amtv.media.MotionClips
import com.megarohas.amtv.media.NativeCache
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * What the WebView asks for that the app answers itself, at https://music.apple.com/amtv/…:
 *  - /amtv/<font>     our fonts, straight from the APK
 *  - /amtv/net?u=…    third-party lyric and translation services (they send no CORS headers)
 *  - /amtv/clip/…     animated covers downloaded by the app (MotionClips)
 *  - /amtv/img/…      artist logos looked at by the app (Logos)
 * and what the hidden site would fetch for itself and we never show (answered empty, never sent).
 */
internal class Intercept(private val assets: AssetManager, private val clips: MotionClips, private val logos: Logos) {

    /** True while our own animated cover streams with hls.js: its HLS comes from the host the hidden site's videos use. */
    @Volatile var motionOn = false
    /** True while a music video plays in MusicKit: its HLS segments come from that same host and path. */
    @Volatile var videoOn = false

    fun answer(r: WebResourceRequest): WebResourceResponse? {
        val u = r.url
        val path = u.path
        if (u.host == "music.apple.com" && path != null && path.startsWith("/amtv/")) {
            return when {
                path == "/amtv/net" -> proxy(u.getQueryParameter("u"))
                path.startsWith("/amtv/clip/") -> clips.serve(path.substringAfterLast('/'), header(r, "Range"))
                path.startsWith("/amtv/img/") -> logos.serve(path.substringAfterLast('/'))
                else -> font(path)
            }
        }
        return if (useless(u)) NativeCache.status(204, "No Content") else null
    }

    private fun header(r: WebResourceRequest, name: String): String? =
        r.requestHeaders?.entries?.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value

    // The hidden site's animated artwork (video), its own artwork (webp; ours is always jpg) and Apple's analytics.
    private fun useless(u: Uri): Boolean {
        val host = u.host ?: return false
        val path = u.path ?: return false
        if (host == "mvod.itunes.apple.com" && path.startsWith("/itunes-assets/")) return !motionOn && !videoOn
        if (host.endsWith("mzstatic.com") && path.endsWith(".webp")) return true
        return host == "xp.apple.com"
    }

    /** Our own files at https://music.apple.com/amtv/… (the SF Pro font), straight from the APK. */
    private fun font(path: String): WebResourceResponse {
        val name = path.removePrefix("/amtv/")
        if (!name.matches(Regex("[A-Za-z0-9._-]+"))) return NativeCache.status(404, "Not Found")
        val type = when {
            name.endsWith(".woff2") -> "font/woff2"
            name.endsWith(".otf") -> "font/otf"
            name.endsWith(".ttf") -> "font/ttf"
            else -> "application/octet-stream"
        }
        return try {
            WebResourceResponse(type, null, 200, "OK",
                mapOf("Cache-Control" to "max-age=31536000", "Access-Control-Allow-Origin" to "*"), assets.open("fonts/$name"))
        } catch (e: IOException) {
            // A font this build does not ship (SF Pro Display is optional): a quiet 404, not a trip to Apple's servers.
            NativeCache.status(404, "Not Found")
        }
    }

    // Third-party lyric and translation services answer without CORS headers, so the page asks for them here.
    // Only these hosts, only GET, only https, 4 MB at most (12 MB for Apple's own album pages).
    private fun proxy(target: String?): WebResourceResponse {
        var code = 400
        var c: HttpURLConnection? = null
        try {
            val t = Uri.parse(target ?: "")
            val host = t.host
            if (t.scheme != "https" || host == null || host !in NET_HOSTS) throw IOException("host")
            c = URL(t.toString()).openConnection() as HttpURLConnection
            c.connectTimeout = 5000
            val page = host == "music.apple.com"                  // album pages are big HTML (animated covers)
            c.readTimeout = if (page) 20000 else 9000
            c.instanceFollowRedirects = true
            c.setRequestProperty("Accept", "application/json, text/plain, */*")
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 12; Smart TV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Safari/537.36")
            when (host) {
                "c.y.qq.com" -> c.setRequestProperty("Referer", "https://y.qq.com/")
                "music.163.com" -> c.setRequestProperty("Referer", "https://music.163.com/")
                "apic-desktop.musixmatch.com" -> c.setRequestProperty("Cookie", "AWSELBCORS=0; AWSELB=0")
            }
            code = c.responseCode
            val input = if (code >= 400) c.errorStream else c.inputStream
            val body = input?.use { NativeCache.readCapped(it, (if (page) 12L else 4L) shl 20) } ?: ByteArray(0)
            val ct = c.contentType
            return WebResourceResponse(ct?.replace(Regex(";.*"), "") ?: "text/plain", "utf-8", code, if (code < 400) "OK" else "Error",
                mapOf("Access-Control-Allow-Origin" to "*"), ByteArrayInputStream(body))
        } catch (e: Exception) {
            return NativeCache.status(if (code >= 400) code else 502, "Bad Gateway")
        } finally {
            c?.disconnect()
        }
    }

    private companion object {
        val NET_HOSTS = setOf(
            "itunes.apple.com", "music.163.com", "c.y.qq.com", "lrclib.net", "lyricsplus.binimum.org",
            "lyrics.paxsenix.org", "apic-desktop.musixmatch.com", "translate.googleapis.com",
            "lyrics-api.boidu.dev", "lyrics.kugou.com", "mobileservice.kugou.com", "api.lyrics.ovh",
            "music.apple.com", "amp-api.music.apple.com",
        )
    }
}

package com.megarohas.amtv.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import android.webkit.WebResourceResponse
import com.megarohas.amtv.Core
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Artist logos, looked at by the app instead of a canvas in the page. Apple's logo template can be asked for in
 * several ways and some come back laid on white: each candidate is downloaded, a 64 px copy is checked for
 * transparency (Rust), and the first that is still transparent is shown as Apple sent it. If every one is flattened,
 * the background is taken out (Rust) keeping the lettering's colours. The answer is kept on disk per logo, so an
 * artist seen before shows theirs at once, and served to the page as https://music.apple.com/amtv/img/<name>.
 */
class Logos(ctx: Context) {

    private val dir = File(ctx.cacheDir, "logos").apply { mkdirs() }
    private val pool = Executors.newFixedThreadPool(2, com.megarohas.amtv.data.Async.lowFactory("logos", 4))

    /** [tries]: [{label, url}…] in order; [key]: the logo template. [done] gets {src, note} on a background thread. */
    fun request(key: String, tries: JSONArray, done: (JSONObject) -> Unit) {
        if (!Core.loaded) { done(JSONObject().put("src", JSONObject.NULL).put("note", "núcleo nativo no disponible")); return }
        pool.execute {
            val r = try { look(key, tries) } catch (e: Throwable) {
                Log.w(TAG, "logo: $e")
                JSONObject().put("src", JSONObject.NULL).put("note", "error: ${e.message}")
            }
            done(r)
        }
    }

    private fun look(key: String, tries: JSONArray): JSONObject {
        val memo = File(dir, NativeCache.sha1(key) + ".json")
        if (memo.isFile && System.currentTimeMillis() - memo.lastModified() < MEMO_MS) {
            val m = JSONObject(memo.readText())
            val name = m.optString("file")
            if (name.isNotEmpty() && File(dir, name).isFile) return JSONObject().put("src", url(name)).put("note", "caché · " + m.optString("note"))
        }
        val log = ArrayList<String>()
        log.add("plantilla …" + key.split('/').takeLast(2).joinToString("/").takeLast(48))
        var flat: ByteArray? = null
        var unread: String? = null
        for (i in 0 until tries.length()) {
            val t = tries.getJSONObject(i)
            val label = t.optString("label")
            val u = t.optString("url")
            val bytes = try { NativeCache.get(u, 16L shl 20) } catch (e: Exception) { log.add("$label: no cargó"); continue }
            val probe = decode(bytes, 64)
            if (probe == null) { log.add("$label: sin analizar"); if (unread == null) unread = u; continue }
            val ratio = Core.logoClearRatio(rgba(probe))
            probe.recycle()
            if (ratio > 0.04f) {
                log.add("$label: transparente ✓")
                return keep(memo, bytes, ext(bytes), log.joinToString(" · "))
            }
            log.add("$label: opaco")
            if (flat == null) flat = bytes
        }
        flat?.let { bytes ->
            val big = decode(bytes, 1600)
            if (big != null) {
                val out = Core.logoUnflatten(rgba(big), big.width, big.height)
                big.recycle()
                when (out?.firstOrNull()?.toInt()) {
                    0 -> {
                        val w = ByteBuffer.wrap(out, 1, 4).int
                        val h = ByteBuffer.wrap(out, 5, 4).int
                        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        bmp.copyPixelsFromBuffer(ByteBuffer.wrap(out, 9, w * h * 4))
                        val png = java.io.ByteArrayOutputStream()
                        bmp.compress(Bitmap.CompressFormat.PNG, 100, png)
                        bmp.recycle()
                        return keep(memo, png.toByteArray(), "png", log.joinToString(" · ") + " → fondo quitado")
                    }
                    1 -> if (unread == null) return none(log, "imagen vacía (letras del mismo color que el fondo)")
                    2 -> if (unread == null) return none(log, "parece una foto, no letras")
                    else -> if (unread == null) return none(log, "sin analizar")
                }
            }
        }
        unread?.let { return JSONObject().put("src", it).put("note", log.joinToString(" · ") + " → se muestra sin analizar") }
        return JSONObject().put("src", JSONObject.NULL).put("note", if (log.size > 1) log.joinToString(" · ") else "sin direcciones")
    }

    private fun none(log: List<String>, why: String) = JSONObject().put("src", JSONObject.NULL).put("note", log.joinToString(" · ") + " → " + why)

    private fun keep(memo: File, bytes: ByteArray, ext: String, note: String): JSONObject {
        val name = NativeCache.sha1(memo.name + bytes.size) + "." + ext
        dir.mkdirs()                                            // the system may empty the cache folder (folders too) at any time
        FileOutputStream(File(dir, name)).use { it.write(bytes) }
        memo.writeText(JSONObject().put("file", name).put("note", note).toString())
        for (x in arrayOf(".png", ".webp", ".jpg")) NativeCache.trim(dir, x, BUDGET / 3)
        return JSONObject().put("src", url(name)).put("note", note)
    }

    private fun url(name: String) = "https://music.apple.com/amtv/img/$name"

    /** The file behind a [request] answer's src when the logo was kept here (null: a remote address). */
    fun file(src: String): File? {
        val p = "https://music.apple.com/amtv/img/"
        if (!src.startsWith(p)) return null
        return File(dir, src.substring(p.length).substringBefore('?')).takeIf { it.isFile }
    }

    /** The picture at most [maxW] px wide (exactly that when it is wider), as ARGB_8888; null if it can't be read. */
    private fun decode(bytes: ByteArray, maxW: Int): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        if (o.outWidth <= 0 || o.outHeight <= 0) return null
        var sample = 1
        while (o.outWidth / (sample * 2) >= maxW) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.ARGB_8888 }
        val b = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
        val bmp = if (b.config != Bitmap.Config.ARGB_8888) b.copy(Bitmap.Config.ARGB_8888, false).also { b.recycle() } else b
        if (bmp.width <= maxW) return bmp
        val h = max(1, (maxW.toFloat() * bmp.height / bmp.width).roundToInt())
        return Bitmap.createScaledBitmap(bmp, maxW, h, true).also { if (it !== bmp) bmp.recycle() }
    }

    /** RGBA bytes, row by row (ARGB_8888 is stored as R, G, B, A in memory). */
    private fun rgba(b: Bitmap): ByteArray {
        val buf = ByteBuffer.allocate(b.width * b.height * 4)
        b.copyPixelsToBuffer(buf)
        return buf.array()
    }

    private fun ext(b: ByteArray): String = when {
        b.size > 8 && b[0] == 0x89.toByte() && b[1] == 'P'.code.toByte() -> "png"
        b.size > 12 && String(b, 8, 4, Charsets.US_ASCII) == "WEBP" -> "webp"
        else -> "jpg"
    }

    /** /amtv/img/<name> */
    fun serve(name: String): WebResourceResponse {
        if (!name.matches(Regex("[0-9a-f]{40}\\.(png|webp|jpg)"))) return NativeCache.status(404, "Not Found")
        val mime = when (name.substringAfterLast('.')) { "png" -> "image/png"; "webp" -> "image/webp"; else -> "image/jpeg" }
        return NativeCache.serve(File(dir, name), mime, null)
    }

    companion object {
        /** The app's one instance (the native interface asks it directly). */
        var shared: Logos? = null
        private const val TAG = "amtv.logo"
        private const val MEMO_MS = 7L * 24 * 3600 * 1000
        private const val BUDGET = 40L * 1024 * 1024
    }
}

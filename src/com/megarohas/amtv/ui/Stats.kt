package com.megarohas.amtv.ui

import android.graphics.Color
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.megarohas.amtv.data.Async
import com.megarohas.amtv.data.Prefs
import com.megarohas.amtv.data.t
import org.json.JSONObject
import kotlin.math.roundToInt

/**
 * Developer overlays (tv_player.js stats panel, tv_core.js diagp): Settings → Playback statistics shows what really
 * plays (format, codec, bitrate, decoder, output, network) top right, once a second; Settings → Detailed playback
 * diagnostics shows the player's DRM / Atmos steps bottom left.
 */
object Stats {
    private fun dp(v: Int) = Theme.dp(v)
    private var box: LinearLayout? = null
    private var diag: LinearLayout? = null
    private var last: JSONObject? = null
    private var lastAt = 0L
    private var timer: Runnable? = null

    fun init() {
        apply()
        Prefs.listen { k ->
            if (k == "stats") apply()
            if (k == "verboseDiag") {
                try { Playback.player.setVerboseDiag(Prefs.bool("verboseDiag")) } catch (e: Exception) {}
                if (!Prefs.bool("verboseDiag")) diag?.visibility = View.GONE
            }
        }
        try { Playback.player.setVerboseDiag(Prefs.bool("verboseDiag")) } catch (e: Exception) {}
    }

    private fun mono(size: Float, color: Int) = TextView(Tv.act).apply {
        typeface = Typeface.MONOSPACE; setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Theme.dp(size)); setTextColor(color); Theme.lineHeight(this, 1.45f)
    }

    private fun panel(): LinearLayout = box ?: LinearLayout(Tv.act).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(18), dp(14), dp(18), dp(14))
        background = round(Theme.black(.74f), 14f, Theme.white(.14f), 1f)
        minimumWidth = dp(330)
        Tv.root.addView(this, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply { topMargin = dp(24); rightMargin = dp(24) })
        Overlays.views.add(this)
        box = this
    }

    private fun apply() {
        val on = Prefs.bool("stats")
        Async.cancel(timer)
        if (!on) { box?.visibility = View.GONE; return }
        panel().visibility = View.VISIBLE
        tick()
    }

    private fun tick() {
        Async.cancel(timer)
        if (!Prefs.bool("stats")) return
        render()
        timer = Async.later(1000) { tick() }
    }

    /** The player's events: stats (once a second while something plays) and the diagnostics snapshot. */
    fun onEvent(ev: JSONObject) {
        when (ev.optString("type")) {
            "stats" -> { if (ev.isNull("engine")) last = null else { last = ev; lastAt = System.currentTimeMillis() } }
            "diag" -> if (Prefs.bool("verboseDiag")) showDiag(ev.optJSONArray("lines")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList())
        }
    }

    private fun kbps(b: Long) = if (b > 0) (if (b >= 1_000_000) String.format(java.util.Locale.US, "%.2f Mbps", b / 1e6) else "${(b / 1000.0).roundToInt()} kbps") else ""
    private val AAC = mapOf("40.2" to "AAC-LC", "40.5" to "HE-AAC", "40.29" to "HE-AAC v2", "40.42" to "xHE-AAC")
    private fun audioCodec(f: JSONObject): String {
        val m = f.optString("mime"); val c = f.optString("codecs").lowercase()
        return when {
            m == "audio/alac" || c.startsWith("alac") -> "ALAC (Lossless)"
            m == "audio/eac3-joc" || Regex("ec\\+3|joc").containsMatchIn(c) -> "Dolby Atmos (E-AC-3 JOC)"
            m == "audio/eac3" || c.startsWith("ec-3") -> "Dolby Digital Plus (E-AC-3)"
            m == "audio/ac3" || c.startsWith("ac-3") -> "Dolby Digital (AC-3)"
            m == "audio/ac4" || c.startsWith("ac-4") -> "Dolby AC-4"
            m == "audio/flac" -> "FLAC"
            c.contains("mp4a") || Regex("aac|mp4a").containsMatchIn(m) -> AAC[Regex("mp4a\\.(40\\.\\d+)").find(c)?.groupValues?.get(1)] ?: "AAC"
            else -> m.ifEmpty { c }.ifEmpty { "?" }
        }
    }
    private fun videoCodec(f: JSONObject): String {
        val m = f.optString("mime"); val c = f.optString("codecs").lowercase()
        return when {
            m == "video/dolby-vision" || Regex("^dv(h|a)").containsMatchIn(c) -> "Dolby Vision"
            m == "video/hevc" || Regex("^(hvc1|hev1)").containsMatchIn(c) -> "HEVC (H.265)"
            m == "video/avc" || c.startsWith("avc") -> "H.264 (AVC)"
            m == "video/av01" || c.startsWith("av01") -> "AV1"
            else -> m.ifEmpty { c }.ifEmpty { "?" }
        }
    }
    private fun container(f: JSONObject) = mapOf("audio/mp4" to "fMP4", "video/mp4" to "fMP4", "video/mp2t" to "MPEG-TS", "audio/mpeg" to "MP3",
        "audio/aac" to "ADTS", "application/x-mpegURL" to "HLS")[f.optString("container")] ?: f.optString("container")
    private fun chans(n: Int) = when (n) { 1 -> "mono"; 2 -> "stereo"; 6 -> "5.1"; 8 -> "7.1"; else -> if (n > 0) "${n}ch" else "" }

    private fun row(sb: SpannableStringBuilder, label: String, vararg parts: String?) {
        val v = parts.filter { !it.isNullOrEmpty() }.joinToString(" · ")
        if (v.isEmpty()) return
        if (sb.isNotEmpty()) sb.append('\n')
        val st = sb.length
        sb.append(label.padEnd(12)).append(' ')
        sb.setSpan(ForegroundColorSpan(Theme.white(.55f)), st, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        sb.append(v)
    }

    private fun render() {
        val p = panel()
        p.removeAllViews()
        p.addView(mono(14f, 0xFFFF5A6E.toInt()).apply { text = t("Статистика воспроизведения"); setTypeface(Typeface.MONOSPACE, Typeface.BOLD) },
            LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = dp(6) })
        val e = last?.takeIf { System.currentTimeMillis() - lastAt < 3000 }
        val sb = SpannableStringBuilder()
        if (Perf.text.isNotEmpty()) row(sb, "Interfaz", Perf.text)
        if (Perf.stages.isNotEmpty()) row(sb, "Cuadros", Perf.stages)
        row(sb, "Cristal", (if (Gpu.ok) "GPU" else "CPU") + " · fondo " + (if (Tv.backdropShown) "sí" else "no (video)") +
            " · flotantes ${Gpu.liveCount} · imagen hace ${Gpu.liveAge()} ms · recuperadas ${Gpu.lostDrawings} · sin imagen ${Gpu.missed} · fallos ${Gpu.failed} · refracción ${Refraction.state} · Android ${android.os.Build.VERSION.RELEASE}" + if (Gpu.lastError.isNotEmpty()) " (${Gpu.lastError})" else "")
        run {
            val rt = Runtime.getRuntime(); val mb = 1024 * 1024
            row(sb, "Memoria", "Java ${(rt.totalMemory() - rt.freeMemory()) / mb}/${rt.maxMemory() / mb} MB · nativa ${android.os.Debug.getNativeHeapAllocatedSize() / mb} MB")
            row(sb, "Portadas", MotionView.census())
            row(sb, "Imágenes", "cargando ${ArtLoader.loading} · fallidas ${ArtLoader.failures}" + if (ArtLoader.lastError.isNotEmpty()) " (${ArtLoader.lastError})" else "")
        }
        val it = Playback.item
        if (e == null) {
            if (it == null) sb.append(t("Сейчас ничего не играет"))
            else row(sb, t("Движок"), "Media3 / ExoPlayer", if (Playback.state == 2) "▶" else "❚❚")
        } else {
            val a = e.optJSONObject("audio") ?: JSONObject()
            val v = e.optJSONObject("video")
            row(sb, t("Движок"), "Media3 / ExoPlayer", if (e.optString("engine") == "video") t("Видео") else t("Аудио"), if (e.optBoolean("playing")) "▶" else "❚❚", e.optString("state"))
            e.optString("error").takeIf { it.isNotEmpty() }?.let { er ->
                sb.append('\n'); val st = sb.length; sb.append(er); sb.setSpan(ForegroundColorSpan(0xFFFF8A8A.toInt()), st, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            row(sb, t("Источник"), e.optString("source"), "HLS", if (a.optString("drm").isNotEmpty() || v?.optString("drm").orEmpty().isNotEmpty()) "Widevine" else "")
            if (it != null) row(sb, "", it.title)
            row(sb, t("Аудио"), if (a.optBoolean("pending")) "⏳" else "", if (a.has("mime")) audioCodec(a) else "", container(a),
                kbps(a.optLong("bitrate").takeIf { it > 0 } ?: a.optLong("avgBitrate").takeIf { it > 0 } ?: a.optLong("peakBitrate")),
                if (a.optInt("sampleRate") > 0) "${a.optInt("sampleRate") / 1000.0} kHz" else "", chans(a.optInt("channels")), a.optString("lang"))
            if (a.optString("codecs").isNotEmpty()) row(sb, "", "codecs=" + a.optString("codecs") + if (a.has("mime")) "  " + a.optString("mime") else "")
            row(sb, t("Декодер"), a.optString("decoder"))
            row(sb, t("Вывод"), a.optString("output"))
            if (v != null) {
                row(sb, t("Видео"), if (v.optBoolean("pending")) "⏳" else "", if (v.has("mime")) videoCodec(v) else t("нет дорожки"),
                    if (v.optInt("width") > 0) "${v.optInt("width")}×${v.optInt("height")}" else "",
                    if (v.optDouble("fps", 0.0) > 0) "${(v.optDouble("fps") * 100).roundToInt() / 100.0} fps" else "",
                    kbps(v.optLong("bitrate").takeIf { it > 0 } ?: v.optLong("avgBitrate").takeIf { it > 0 } ?: v.optLong("peakBitrate")),
                    if (v.has("mime")) v.optString("hdr").ifEmpty { "SDR" } else "", container(v))
                if (v.optString("codecs").isNotEmpty()) row(sb, "", "codecs=" + v.optString("codecs"))
                row(sb, t("Декодер"), v.optString("decoder"))
                row(sb, t("Пропущено кадров"), v.optInt("dropped").toString())
            }
            row(sb, t("Сеть"), kbps(e.optLong("bandwidth")), if (e.has("buffered")) t("Буфер") + " " + String.format(java.util.Locale.US, "%.1f s", e.optLong("buffered") / 1000.0) else "")
        }
        val traits = it?.a?.optJSONArray("audioTraits")?.let { tr -> (0 until tr.length()).joinToString(", ") { k -> tr.optString(k) } }.orEmpty()
        if (e != null || it != null) row(sb, t("Доступно"), traits)
        p.addView(mono(13f, Color.WHITE).apply { text = sb; maxWidth = dp(470) })
        p.bringToFront()
    }

    private fun showDiag(lines: List<String>) {
        val d = diag ?: LinearLayout(Tv.act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = round(Theme.black(.72f), 10f)
            Tv.root.addView(this, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START).apply { leftMargin = dp(24); bottomMargin = dp(24) })
            Overlays.views.add(this)
            diag = this
        }
        d.visibility = View.VISIBLE
        d.removeAllViews()
        d.addView(mono(11.5f, 0xFFFF9F0A.toInt()).apply { text = t("Подробная диагностика воспроизведения"); setTypeface(Typeface.MONOSPACE, Typeface.BOLD) })
        for (ln in lines.takeLast(14)) {
            val col = when {
                Regex("\\[ERROR]|\\[DRM_REFUSED]|\\[DRM_INJECT_ERR]|\\[ATMOS_MISS]").containsMatchIn(ln) -> 0xFFFF6961.toInt()
                Regex("\\[FALLBACK]|\\[ATMOS_FP]").containsMatchIn(ln) -> 0xFFFFD60A.toInt()
                Regex("\\[DRM_OK]|\\[DRM_INJECT]|\\[ATMOS_OK]").containsMatchIn(ln) -> 0xFF63E6BE.toInt()
                else -> Theme.white(.85f)
            }
            d.addView(mono(10.5f, col).apply { text = ln; maxWidth = (Theme.screenW * .78f).roundToInt() })
        }
        d.bringToFront()
    }
}

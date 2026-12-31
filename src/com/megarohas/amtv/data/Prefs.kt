package com.megarohas.amtv.data

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject

/**
 * The interface's settings (tv_lyrics.js T.cfg): same keys, same defaults, same side effects. Kept in the app's
 * own preferences; values from the WebView version (localStorage amtv.*) are taken over once at first start.
 */
object Prefs {
    val DEF: Map<String, Any> = linkedMapOf(
        "mxm" to "", "extra" to "none", "trlang" to "es", "delay" to 0, "explicit" to true, "anim" to true, "full" to true,
        "atmos" to false, "audioQuality" to "aac_256", "stats" to false, "videoEngine" to "native", "subfont" to "",
        "verboseDiag" to false, "airplay" to true, "airplayName" to "", "airplayHw" to "", "airplayMode" to 1, "airplayInterrupt" to false, "airplayDelay" to 0, "airplayBoot" to false, "airplayEngine" to 2, "videoScale" to "fit", "devMenu" to false, "videoBars" to "black", "motionUi" to false, "refract" to false, "driftGuard" to false, "gpuGlass" to true,
        "artistLogo" to false, "nextUp" to false, "motionQThumb" to "360", "motionQAlbum" to "480",
        "motionQPlayer" to "1080", "motionQArtist" to "720", "aiTr" to false, "aiStyle" to "",
    )

    private lateinit var sp: SharedPreferences
    private val listeners = ArrayList<(String) -> Unit>()

    /** Bumped when something the lyrics depend on changes (cfg.stamp). */
    var stamp = 0L
        private set

    fun init(c: Context) {
        sp = c.getSharedPreferences("amtv.ui", Context.MODE_PRIVATE)
        // Once: the animation qualities become the new forced defaults (360/480/1080/720).
        if (!sp.getBoolean("_motionQ3", false)) {
            val keys = listOf("motionQThumb", "motionQAlbum", "motionQPlayer", "motionQArtist")
            val before = keys.joinToString { sp.all[it]?.toString() ?: "-" }
            val e = sp.edit()
            for (k in keys) e.putString(k, DEF[k] as String)
            e.putBoolean("_motionQ3", true).commit()
            com.megarohas.amtv.ui.Timeline.add("ajustes: calidades de animación $before → " + keys.joinToString { sp.getString(it, "?") ?: "?" })
        }
    }

    fun bool(k: String): Boolean = sp.getBoolean(k, DEF[k] as? Boolean ?: false)
    fun int(k: String): Int = sp.getInt(k, DEF[k] as? Int ?: 0)
    fun str(k: String): String = sp.getString(k, DEF[k] as? String ?: "") ?: ""

    fun set(k: String, value: Any) {
        var v = value
        if (k == "delay") v = (Math.round((v as Number).toFloat() / 50) * 50).coerceIn(-3000, 3000)
        if (k == "trlang") v = v.toString().trim().lowercase().take(12).ifEmpty { DEF["trlang"] as String }
        val e = sp.edit()
        when (v) {
            is Boolean -> e.putBoolean(k, v)
            is Int -> e.putInt(k, v)
            else -> e.putString(k, v.toString())
        }
        e.apply()
        if (k in setOf("explicit", "trlang", "extra", "mxm")) stamp = System.currentTimeMillis()
        if (k == "devMenu" && v == false) { set("stats", false); set("verboseDiag", false) }
        for (l in listeners.toList()) l(k)
    }

    fun toggle(k: String) = set(k, !bool(k))

    fun listen(fn: (String) -> Unit): () -> Unit { listeners.add(fn); return { listeners.remove(fn) } }

    /** Raw keys the app keeps for itself (search history, tokens…). */
    fun raw(): SharedPreferences = sp

    /** The WebView version's settings ("amtv.<key>" → "1"/"0"/text), taken once. */
    fun importFromWeb(json: String) {
        if (sp.getBoolean("_imported", false)) return
        try {
            val o = JSONObject(json)
            val e = sp.edit()
            for ((k, d) in DEF) {
                if (k == "videoEngine") continue
                val r = o.optString("amtv.$k", "")
                if (!o.has("amtv.$k")) continue
                when (d) {
                    is Boolean -> e.putBoolean(k, r == "1")
                    is Int -> e.putInt(k, r.toIntOrNull() ?: 0)
                    else -> e.putString(k, r)
                }
            }
            if (o.has("amtv.search")) e.putString("search", o.optString("amtv.search"))
            if (o.has("amtv.lyrics")) e.putString("lyricsPane", o.optString("amtv.lyrics"))
            e.putBoolean("_imported", true).apply()
        } catch (ignored: Exception) {
        }
    }
}

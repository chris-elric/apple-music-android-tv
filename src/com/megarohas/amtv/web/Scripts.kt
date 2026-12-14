package com.megarohas.amtv.web

import android.content.Context
import java.util.Locale

/**
 * The interface's scripts from res/raw, put together into the one script injected into the page.
 *
 * The build (tools/build-js.mjs) minifies them and splits tv_i18n.js into i18n_langs + one i18n_<code> table per
 * language: only English (the fallback), the language picked in Settings and the system's go into the page; any
 * other table is fetched through the bridge the moment it is asked for. A build without that step (tv_i18n only)
 * still works: the whole file goes in, as before.
 */
internal class Scripts(private val ctx: Context, private val res: (String, String) -> Int) {
    private val cache = HashMap<String, String>()

    /** A script from res/raw, or "" when a build leaves it out. */
    fun raw(name: String): String = synchronized(cache) {
        cache.getOrPut(name) {
            val id = res(name, "raw")
            if (id == 0) "" else ctx.resources.openRawResource(id).use { it.readBytes().toString(Charsets.UTF_8) }
        }
    }

    /** One language's table as JSON ("{}" when there is none). */
    fun table(code: String): String {
        if (!code.matches(Regex("[a-z]{2}"))) return "{}"
        return raw("i18n_$code").ifEmpty { "{}" }
    }

    private fun systemLang(): String {
        val l = Locale.getDefault()
        if (l.language == "zh") {
            val tag = l.toLanguageTag().lowercase()
            return if (Regex("hant|-tw|-hk|-mo").containsMatchIn(tag)) "en" else "zh"
        }
        return l.language
    }

    private fun i18n(lang: String): String {
        val langs = raw("i18n_langs")
        if (langs.isEmpty()) return raw("tv_i18n")
        val codes = linkedSetOf("en", lang, systemLang()).filter { it.matches(Regex("[a-z]{2}")) && it != "ru" }
        val sb = StringBuilder("window.__amtvI18n={LANGS:").append(langs)
        for (c in codes) {
            val t = raw("i18n_$c")
            if (t.isNotEmpty()) sb.append(",").append(c).append(":").append(t)
        }
        return sb.append("};").toString()
    }

    /**
     * The whole interface, once per document. The site's own router (pushState) can report the page again, and
     * re-running it would tear the interface down, so it guards itself. page.js and brand.js run at once (page.js
     * holds back the hidden site's animated artwork, the sooner the better); the interface itself waits for <body>.
     */
    fun page(version: String, lang: String): String {
        val sb = StringBuilder(1 shl 19)
        sb.append("window.__amtvVersion=").append(js(version)).append(";\n")
        sb.append("if(!window.__amtvLoaded){window.__amtvLoaded=true;\n")
        sb.append(raw("page")).append(";\n").append(raw("brand")).append(";\n")
        sb.append(i18n(lang)).append("\n")
        sb.append("(function(){var go=function(){\n")
        for (f in arrayOf("tv_core", "tv_screens", "tv_lyrics", "tv_player")) sb.append(raw(f)).append(";\n")
        sb.append("window.__tv&&__tv.boot();};\n")
        sb.append("if(document.body)go();else document.addEventListener('DOMContentLoaded',go,{once:true});})();\n}")
        return sb.toString()
    }

    companion object {
        fun js(s: String): String = "'" + s.replace("\\", "\\\\").replace("'", "\\'").replace("<", "\\x3c") + "'"
    }
}

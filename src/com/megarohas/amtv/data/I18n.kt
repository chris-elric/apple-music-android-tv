package com.megarohas.amtv.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * The interface's translations, from the same tables as the WebView version (tools/build-js.mjs splits
 * res/raw/tv_i18n.js into i18n_langs + i18n_<code>): strings are written in Russian in the code and looked up in the
 * chosen language, then English, then left as they are.
 */
object I18n {
    private val tables = HashMap<String, Map<String, String>>()
    private lateinit var ctx: Context

    /** [code, name] of every language, each under its own name. */
    var langs: List<Pair<String, String>> = listOf("en" to "English", "ru" to "Русский")
        private set

    /** The language in use. */
    var lang = "en"
        private set

    fun init(c: Context) {
        ctx = c
        try {
            val a = JSONArray(raw("i18n_langs"))
            langs = (0 until a.length()).map { a.getJSONArray(it).let { p -> p.getString(0) to p.getString(1) } }
        } catch (ignored: Exception) {
        }
        val chosen = Prefs.raw().getString("lang", "") ?: ""
        lang = if (known(chosen)) chosen else systemLang()
    }

    /** "" = follow the system. */
    val chosen: String get() = Prefs.raw().getString("lang", "") ?: ""

    fun setLang(l: String) {
        Prefs.raw().edit().putString("lang", l).apply()
        // the splash (MainActivity) reads the same preference file under "amtv"
        ctx.getSharedPreferences("amtv", Context.MODE_PRIVATE).edit().putString("lang", l).apply()
        lang = if (known(l)) l else systemLang()
    }

    private fun known(l: String) = l == "ru" || langs.any { it.first == l }

    private fun systemLang(): String {
        val loc = Locale.getDefault()
        val l = loc.language
        if (l == "zh") {
            val tag = loc.toLanguageTag().lowercase()
            return if (Regex("hant|-tw|-hk|-mo").containsMatchIn(tag) || !known("zh")) "en" else "zh"
        }
        return if (known(l)) l else "en"
    }

    private fun raw(name: String): String {
        val id = ctx.resources.getIdentifier(name, "raw", ctx.packageName).takeIf { it != 0 }
            ?: ctx.resources.getIdentifier(name, "raw", "com.megarohas.amtv")
        if (id == 0) return ""
        return ctx.resources.openRawResource(id).use { it.readBytes().toString(Charsets.UTF_8) }
    }

    private fun table(l: String): Map<String, String> = tables.getOrPut(l) {
        try {
            val o = JSONObject(raw("i18n_$l"))
            o.keys().asSequence().associateWith { o.getString(it) }
        } catch (e: Exception) {
            emptyMap()
        }
    }

    /** T.t: the Russian source string in the interface's language; each %s replaced in order. */
    fun t(ru: String, vararg args: Any?): String {
        var out = if (lang == "ru") ru else table(lang)[ru] ?: table("en")[ru] ?: ru
        for (a in args) out = out.replaceFirst("%s", a?.toString() ?: "")
        return out
    }
}

/** Shorthand used across the interface. */
fun t(ru: String, vararg args: Any?): String = I18n.t(ru, *args)

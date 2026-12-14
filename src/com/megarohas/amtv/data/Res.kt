package com.megarohas.amtv.data

import org.json.JSONArray
import org.json.JSONObject

/** An Apple Music API resource (id, type, attributes, relationships), read the way tv_core.js / tv_screens.js do. */
class Res(val o: JSONObject) {
    val id: String get() = o.optString("id")
    val type: String get() = o.optString("type")
    val a: JSONObject get() = o.optJSONObject("attributes") ?: EMPTY
    val hasAttrs: Boolean get() = o.has("attributes")

    /** Extra fields the interface hangs on a copy (the "_sub" caption of Top picks…). */
    val extra = HashMap<String, Any>()

    fun rel(k: String): List<Res> = list(o.optJSONObject("relationships")?.optJSONObject(k)?.optJSONArray("data"))

    fun view(k: String): List<Res> = list(o.optJSONObject("views")?.optJSONObject(k)?.optJSONArray("data"))

    fun s(k: String): String = a.optString(k, "").let { if (it == "null") "" else it }

    /** T.title: name, else title; object titles use stringForDisplay. */
    val title: String
        get() {
            val v = if (a.has("name")) a.opt("name") else a.opt("title")
            return when (v) {
                is JSONObject -> v.optString("stringForDisplay", "")
                null, JSONObject.NULL -> ""
                else -> v.toString()
            }
        }

    /** The artwork: attributes, else the catalogue resource's. */
    val artwork: JSONObject?
        get() = a.optJSONObject("artwork") ?: rel("catalog").firstOrNull()?.a?.optJSONObject("artwork")

    val isSong: Boolean get() = type == "songs" || type == "library-songs"
    val isVideo: Boolean get() = type.contains("music-videos")
    val isUploadedVideo: Boolean get() = type.contains("uploaded-videos")
    val isStation: Boolean get() = type == "stations"
    val isLibrary: Boolean get() = type.startsWith("library-") || id.matches(Regex("^[lpi]\\..*"))

    /** The catalogue id to play / look up (playParams.catalogId, or a numeric id). */
    val catalogId: String
        get() = a.optJSONObject("playParams")?.optString("catalogId")?.takeIf { it.isNotEmpty() }
            ?: id.takeIf { it.matches(Regex("\\d+")) } ?: ""

    fun copyWith(attrs: JSONObject? = null): Res {
        val c = JSONObject(o.toString())
        if (attrs != null) c.put("attributes", attrs)
        return Res(c).also { it.extra.putAll(extra) }
    }

    override fun equals(other: Any?) = other is Res && other.id == id && other.type == type
    override fun hashCode() = id.hashCode() * 31 + type.hashCode()

    companion object {
        val EMPTY = JSONObject()

        fun list(a: JSONArray?): List<Res> {
            if (a == null) return emptyList()
            return (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(::Res) }
        }

        /** The answer's data array. */
        fun data(r: JSONObject?): List<Res> = list(r?.optJSONArray("data"))

        /** T.notes: editorialNotes or description; a string, or its short (else standard) text. */
        fun notes(a: JSONObject?): String {
            val n = a?.opt("editorialNotes") ?: a?.opt("description") ?: return ""
            return when (n) {
                is String -> n
                is JSONObject -> n.optString("short").ifEmpty { n.optString("standard") }
                else -> ""
            }
        }

        /** The full notes: standard before short. */
        fun fullNotes(a: JSONObject?): String {
            val n = a?.opt("editorialNotes") ?: a?.opt("description") ?: return ""
            return when (n) {
                is String -> n
                is JSONObject -> n.optString("standard").ifEmpty { n.optString("short") }
                else -> ""
            }
        }

        /** T.plain: tags taken out. */
        fun plain(s: String?): String = (s ?: "").replace(Regex("<[^>]*>"), "")

        /** T.dur: m:ss. */
        fun dur(ms: Long): String {
            val s = Math.round(ms / 1000.0)
            return "${s / 60}:${(s % 60).toString().padStart(2, '0')}"
        }

        /** T.art: Apple's template at exactly the size shown ({w}, {h} defaulting to w, {f} → jpg). */
        fun art(a: JSONObject?, w: Int, h: Int = w, crop: String? = null): String {
            val u = a?.optString("url").orEmpty()
            if (u.isEmpty()) return ""
            var s = u.replace("{w}", w.toString()).replace("{h}", h.toString()).replace("{f}", "jpg")
            if (crop != null) s = s.replace("{c}", crop)
            return s.replace("{c}", "bb")
        }

        /** T.color: the artwork's background colour. */
        fun color(a: JSONObject?): String? = a?.optString("bgColor")?.takeIf { it.isNotEmpty() }?.let { "#$it" }
    }
}

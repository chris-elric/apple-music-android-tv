package com.megarohas.amtv.data

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.text.Normalizer
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import com.megarohas.amtv.ui.Timeline

/**
 * The lyrics engine (tv_lyrics.js T.lyr, tv_player.js parseTTML): Apple's own lyrics first (word-timed when it has
 * them, with its translation and romanization), then QQ Music, NetEase, LRCLIB, BetterLyrics, Kugou and lyrics.ovh.
 * A synced answer wins; plain text is the last resort. Translation / romanization rows that Apple lacks come from
 * Musixmatch, Google Translate, or (romanization) the device.
 */
object Lyrics {
    class Word(var s: Int, var e: Int, var t: String, var ends: Boolean = true)
    class Bg(var s: Int, var e: Int, var text: String, var words: List<Word>, var tr: String = "", var rm: String = "")
    class Line(
        var s: Int, var e: Int, var words: List<Word> = emptyList(), var bg: Bg? = null, var duet: Boolean = false,
        var tr: String = "", var rm: String = "", var text: String = "", var back: Boolean = false, var gap: Boolean = false,
    ) {
        /** The line as text (its words, or its line text). */
        val body: String get() = if (words.isNotEmpty()) words.joinToString(" ") { it.t } else text
    }
    class Result(val lines: List<Line>, val source: String, val synced: Boolean, val writers: List<String> = emptyList()) {
        @Volatile var extrasDone = false
        /** Where the translation rows came from ("Apple Music", "Musixmatch", "Google", "IA · …"), shown with the credits. */
        @Volatile var trSource = ""
        /** The AI translation's state while there is none yet: "", "…" (working) or why it did not come. */
        @Volatile var aiState = ""
        /** The Apple lyrics path these came from (for Apple's English translation, the AI's guide). */
        var applePath = ""
    }

    /** What is playing, as the engines see it. */
    class Req(val id: String, val title: String, val artist: String, val album: String, val durationMs: Long, val rating: String, val traits: List<String>,
              /** The library id (i.…) of a song in the user's library, for the words its owner gave it. */
              val libId: String = "")

    fun request(np: Res): Req {
        val a = np.a
        val traits = a.optJSONArray("audioTraits")?.let { t -> (0 until t.length()).map { t.optString(it) } } ?: emptyList()
        return Req(np.catalogId.ifEmpty { if (np.id.matches(Regex("\\d+"))) np.id else "" }, np.title, np.s("artistName"), np.s("albumName"),
            a.optLong("durationInMillis", 0), np.s("contentRating"), traits, if (np.id.startsWith("i.")) np.id else "")
    }

    // ---------------------------------------------------------------- text helpers

    private fun fold(s: String): String = Normalizer.normalize(s, Normalizer.Form.NFKD).lowercase().replace(Regex("\\p{M}+"), "")
    private fun alnum(s: String?): String = fold(s ?: "").replace(Regex("[^\\p{L}\\p{N}]+"), "")
    private val VNOISE = Regex("[\\[(][^\\])]*(?:feat|ft\\.?|remaster|version|edit|mix|live|acoustic|instrumental|karaoke)[^\\])]*[\\])]", RegexOption.IGNORE_CASE)
    private val VTRAIL = Regex("\\s*[-–—:]\\s*(?:\\d{4}\\s+)?(?:remaster(?:ed)?|version|edit|mix|live|acoustic|instrumental|karaoke|radio).*?$", RegexOption.IGNORE_CASE)
    private val FEAT_TAIL = Regex("\\s+(?:feat(?:uring)?\\.?|ft\\.?)\\s+.+$", RegexOption.IGNORE_CASE)
    private fun versionTag(title: String) = alnum((VNOISE.findAll(title).map { it.value } + VTRAIL.findAll(title).map { it.value }).joinToString(" "))
    fun cleanTitle(v: String?) = (v ?: "").replace(VNOISE, " ").replace(VTRAIL, " ").replace(Regex("\\s+"), " ").trim()
    fun primaryArtist(v: String?) = (v ?: "").replace(FEAT_TAIL, "").trim()
    private fun norm(v: String?) = alnum(cleanTitle(v))
    private fun closeMatch(a: String, b: String) = a == b || (a.isNotEmpty() && b.isNotEmpty() && (a.contains(b) || b.contains(a)))
    private fun matchScore(c: String, w: String): Int {
        if (w.isEmpty()) return 1
        if (c == w) return 180
        if (c.isEmpty()) return 0
        val sh = min(c.length, w.length); val lo = max(c.length, w.length)
        return if ((c.contains(w) || w.contains(c)) && sh >= 3 && sh.toFloat() / lo >= 0.45f) 95 else 0
    }

    // ---------------------------------------------------------------- Apple candidates (catalogue + iTunes)

    private class Item(val trackId: String, val trackName: String, val artistName: String, val collectionName: String,
                       val trackTimeMillis: Long, val trackExplicitness: String, val atmos: Boolean)
    class Cand(val id: String, val score: Int, val explicit: Boolean, val atmos: Boolean)

    private fun termsFor(r: Req): List<String> {
        val title = r.title.trim(); val artist = r.artist.trim(); val ct = cleanTitle(title); val pa = primaryArtist(artist)
        return linkedSetOf("$artist $title".trim(), "$pa $ct".trim(), "$ct $pa".trim(), ct).filter { it.isNotEmpty() }
    }

    private fun rank(items: List<Item>, r: Req, preferExplicit: Boolean): List<Cand> {
        val wt = norm(r.title); val wa = norm(r.artist); val wpa = norm(primaryArtist(r.artist)); val wal = norm(r.album); val wtag = versionTag(r.title)
        val out = ArrayList<Cand>()
        for (it in items) {
            val title = norm(it.trackName); val artist = norm(it.artistName); val pa = norm(primaryArtist(it.artistName)); val album = norm(it.collectionName)
            val base = norm(it.trackName.split("(")[0].split(" - ")[0].split("[")[0])
            val ts = max(matchScore(title, wt), if (wt.isNotEmpty() && base == wt) 140 else 0)
            val `as` = max(matchScore(artist, wa), matchScore(pa, wpa))
            if (ts <= 0 || (wa.isNotEmpty() && `as` <= 0)) continue
            val cd = it.trackTimeMillis; val hasD = r.durationMs > 0 && cd > 0; val diff = if (hasD) abs(r.durationMs - cd) else 0
            val exactId = ts == 180 && `as` == 180; val exactAlbum = wal.isNotEmpty() && album == wal
            if (hasD && diff > 90000 && !exactId && !exactAlbum) continue
            var score = ts + `as`
            if (wal.isNotEmpty()) score += if (album == wal) 110 else if (closeMatch(album, wal)) 45 else 0
            if (hasD) score += when {
                diff <= 2000 -> 65; diff <= 6000 -> 35; diff <= 15000 -> 15; diff <= 35000 -> 4
                else -> -min(120, (diff / 1000).toInt())
            }
            val ctag = versionTag(it.trackName)
            score += if (wtag == ctag) (if (wtag.isNotEmpty()) 120 else 0) else if (wtag.isNotEmpty() && ctag.isNotEmpty()) 10 else if (wtag.isNotEmpty()) -80 else -40
            val known = if (r.rating == "explicit") "explicit" else if (r.rating == "clean") "cleaned" else ""
            score += if (known.isNotEmpty()) (if (it.trackExplicitness == known) 60 else if (it.trackExplicitness == "notExplicit") 0 else -60)
            else when (it.trackExplicitness) { "explicit" -> if (preferExplicit) 60 else -60; "cleaned" -> if (preferExplicit) -60 else 60; else -> 0 }
            val id = it.trackId.toLongOrNull() ?: 0
            if (id > 0) out.add(Cand(id.toString(), score, it.trackExplicitness == "explicit", it.atmos))
        }
        return out.sortedWith(compareByDescending<Cand> { it.score }.thenBy { it.id.toLong() })
    }

    private fun catalogSearch(term: String): List<Item> = try {
        val r = Api.get("/v1/catalog/{sf}/search", linkedMapOf("term" to term, "types" to "songs", "limit" to 25)).await()
        Res.data(r.optJSONObject("results")?.optJSONObject("songs")).map { d ->
            val a = d.a
            val tr = a.optJSONArray("audioTraits")
            Item(d.id, a.optString("name"), a.optString("artistName"), a.optString("albumName"), a.optLong("durationInMillis"),
                if (a.optString("contentRating") == "explicit") "explicit" else "notExplicit",
                tr != null && (0 until tr.length()).any { tr.optString(it) == "atmos" || tr.optString(it) == "spatial" })
        }
    } catch (e: Throwable) { emptyList() }

    private fun itunesSearch(term: String, country: String): List<Item> {
        val j = Net.json("https://itunes.apple.com/search?" + Net.q("term" to term, "media" to "music", "entity" to "song", "country" to country, "limit" to 25), 6000)
        val res = j?.optJSONArray("results") ?: return emptyList()
        return (0 until res.length()).map { res.getJSONObject(it) }.map { it ->
            Item(it.optLong("trackId").toString(), it.optString("trackName"), it.optString("artistName"), it.optString("collectionName"),
                it.optLong("trackTimeMillis"), it.optString("trackExplicitness"), false)
        }
    }

    private val candCache = object : LinkedHashMap<String, List<Cand>>(16, .75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, List<Cand>>?) = size > 8
    }

    fun candidates(r: Req): List<Cand> {
        val pref = Prefs.bool("explicit")
        val key = listOf(r.title, r.artist, r.album, r.durationMs, pref, r.rating).joinToString("\u0000") { it.toString().trim().lowercase() }
        synchronized(candCache) { candCache[key]?.let { return it } }
        val sf = Session.storefront
        val terms = termsFor(r)
        val jobs = ArrayList<Future<List<Item>>>()
        terms.take(2).forEach { t -> jobs.add(pool.submit(Callable { catalogSearch(t) })) }
        linkedSetOf(sf, "us").forEach { c -> terms.take(2).forEach { t -> jobs.add(pool.submit(Callable { itunesSearch(t, c.uppercase()) })) } }
        val merged = LinkedHashMap<String, Cand>()
        for (j in jobs) {
            val l = try { j.get(10, TimeUnit.SECONDS) } catch (e: Exception) { emptyList() }
            for (c in rank(l, r, pref)) {
                val o = merged[c.id]
                merged[c.id] = if (o != null) Cand(c.id, max(o.score, c.score), o.explicit || c.explicit, o.atmos || c.atmos) else c
            }
        }
        val out = merged.values.sortedWith(compareByDescending<Cand> { it.score }.thenBy { it.id.toLong() })
        if (out.isNotEmpty()) synchronized(candCache) { candCache[key] = out }
        return out
    }

    // ---------------------------------------------------------------- LRC

    private val TS = Regex("\\[(\\d{1,3}):(\\d{2})(?:[.:](\\d{1,3}))?]")
    private fun tsMs(m: String, s: String, f: String?): Int =
        (m.toInt() * 60 + s.toInt()) * 1000 + if (!f.isNullOrEmpty()) ("0.$f".toDouble() * 1000).roundToInt() else 0

    class Row(val s: Int, val text: String)

    fun parseLRC(text: String?): List<Row> {
        val rows = ArrayList<Row>()
        for (raw in (text ?: "").split(Regex("\\r?\\n"))) {
            val stamps = TS.findAll(raw).toList()
            if (stamps.isEmpty()) continue
            val body = raw.replace(TS, "").trim().replace(Regex("<\\d{1,3}:\\d{2}(?:[.:]\\d{1,3})?>"), "").replace(Regex("\\s+"), " ").trim()
            for (m in stamps) rows.add(Row(tsMs(m.groupValues[1], m.groupValues[2], m.groupValues[3]), body))
        }
        return rows.sortedBy { it.s }
    }

    private fun fromRows(rows: List<Row>, durationMs: Long): List<Line> {
        val lines = ArrayList<Line>()
        rows.forEachIndexed { i, r ->
            if (r.text.isEmpty() && !(lines.isNotEmpty() && lines.last().text.isNotEmpty())) return@forEachIndexed
            val next = rows.getOrNull(i + 1)
            lines.add(Line(r.s, next?.s ?: if (durationMs > r.s) durationMs.toInt() else r.s + 6000, text = r.text))
        }
        while (lines.isNotEmpty() && lines.last().text.isEmpty()) lines.removeAt(lines.size - 1)
        return lines.filter { it.text.isNotEmpty() }
    }

    private fun fromPlain(text: String): List<Line> =
        text.split(Regex("\\r?\\n")).map { it.trim() }.filter { it.isNotEmpty() }.map { Line(-1, -1, text = it) }

    /** Words that came inside the song's own file (an upload): timed when they are LRC, else plain. */
    fun fromFile(text: String, durationMs: Long): Result? {
        val body = text.replace("\r\n", "\n").replace('\r', '\n').trim()
        if (body.isEmpty()) return null
        return if (looksSynced(body)) result(fromRows(parseLRC(body), durationMs), t("Файл песни"), true)
        else result(fromPlain(body), t("Файл песни"), false)
    }

    private fun looksSynced(text: String?) = TS.findAll(text ?: "").count() >= 3
    private fun result(lines: List<Line>?, source: String, synced: Boolean, writers: List<String> = emptyList()) =
        if (lines.isNullOrEmpty()) null else Result(lines, source, synced, writers)

    // ---------------------------------------------------------------- TTML

    private fun ms(v: String?): Int {
        if (v.isNullOrEmpty()) return -1
        return try {
            val p = v.removeSuffix("s").split(":").map { it.toDouble() }
            (1000 * p.fold(0.0) { acc, x -> acc * 60 + x }).roundToInt()
        } catch (e: Exception) { -1 }
    }

    private fun name(n: Node) = n.nodeName ?: ""
    private fun isSpan(n: Node) = n.nodeType == Node.ELEMENT_NODE && Regex("(^|:)span$").containsMatchIn(name(n))
    private fun role(n: Node) = (n as? Element)?.let { it.getAttribute("ttm:role").ifEmpty { it.getAttribute("role") } } ?: ""
    private fun isBg(n: Node) = role(n).contains("x-bg")
    private fun kids(n: Node): List<Node> = (0 until n.childNodes.length).map { n.childNodes.item(it) }
    private fun all(n: Node): List<Node> { val out = ArrayList<Node>(); fun w(x: Node) { for (k in kids(x)) { if (k.nodeType == Node.ELEMENT_NODE) { out.add(k); w(k) } } }; w(n); return out }
    private fun byName(n: Node, local: String): List<Element> = all(n).filter { Regex("(^|:)$local$").containsMatchIn(name(it)) }.map { it as Element }

    private fun leaves(node: Node, out: MutableList<Word>): MutableList<Word> {
        val ks = kids(node)
        ks.forEachIndexed { i, c ->
            if (!isSpan(c) || isBg(c) || Regex("x-(translation|roman)").containsMatchIn(role(c))) return@forEachIndexed
            if (kids(c).any { isSpan(it) && !isBg(it) }) { leaves(c, out); return@forEachIndexed }
            var ends = Regex("\\s$").containsMatchIn(c.textContent)
            var j = i + 1
            while (j < ks.size && !ends) {
                if (isSpan(ks[j])) break
                if (ks[j].nodeType == Node.TEXT_NODE && Regex("\\s").containsMatchIn(ks[j].textContent)) ends = true
                j++
            }
            val e = c as Element
            out.add(Word(ms(e.getAttribute("begin")), ms(e.getAttribute("end")), c.textContent, ends))
        }
        return out
    }

    private fun merge(entries: List<Word>): List<Word> {
        val out = ArrayList<Word>()
        var i = 0
        while (i < entries.size) {
            val w = Word(entries[i].s, entries[i].e, entries[i].t, entries[i].ends)
            while (!w.ends && i + 1 < entries.size) { val n = entries[++i]; w.t += n.t; w.e = n.e; w.ends = n.ends }
            w.t = w.t.trim()
            if (w.t.isNotEmpty()) out.add(w)
            i++
        }
        return if (out.size == 1 && entries.size > 3) entries.map { Word(it.s, it.e, it.t.trim(), it.ends) } else out
    }

    private fun baseLang(l: String?) = (l ?: "").lowercase().split("-")[0]
    private fun flat(n: Node) = n.textContent.replace(Regex("\\s+"), " ").trim()
    private fun clean(t: String?) = (t ?: "").replace(Regex("\\s+"), " ").trim()
    private fun unparen(t: String?) = clean(t).replace(Regex("^[(（\\[]+\\s*"), "").replace(Regex("\\s*[)）\\]]+$"), "")

    private class Split(val main: String, val bg: String)

    private fun splitBg(x: Node): Split {
        val main = StringBuilder(); val bg = StringBuilder()
        fun walk(n: Node) { for (c in kids(n)) { if (c.nodeType == Node.TEXT_NODE) main.append(c.textContent) else if (c.nodeType == Node.ELEMENT_NODE) { if (isBg(c)) bg.append(' ').append(c.textContent) else walk(c) } } }
        walk(x)
        return Split(clean(main.toString()), unparen(bg.toString()))
    }

    private fun xml(text: String): org.w3c.dom.Document? = try {
        val f = DocumentBuilderFactory.newInstance()
        f.isNamespaceAware = false
        f.isValidating = false
        f.newDocumentBuilder().parse(ByteArrayInputStream(text.toByteArray(Charsets.UTF_8)))
    } catch (e: Exception) { null }

    /** [lang]: the translation language wanted; [locs]: Apple's extra TTML documents (ttmlLocalizations). */
    fun parseTTML(text: String, lang: String? = null, locs: List<String> = emptyList()): Pair<List<Line>, List<String>> {
        val doc = xml(text) ?: return Pair(emptyList(), emptyList())
        val ps = byName(doc, "p")
        val lead = ps.firstOrNull()?.getAttribute("ttm:agent").orEmpty()
        val trs = HashMap<String, Split>(); val rms = HashMap<String, Split>()
        val want = baseLang(lang)
        for (d in listOf(doc) + locs.mapNotNull { xml(it) }) {
            for (t in byName(d, "translation")) {
                val l = t.getAttribute("xml:lang")
                if (want.isNotEmpty() && l.isNotEmpty() && baseLang(l) != want) continue
                for (x in byName(t, "text")) { val k = x.getAttribute("for"); if (k.isNotEmpty() && k !in trs && flat(x).isNotEmpty()) trs[k] = splitBg(x) }
            }
            val tl = byName(d, "transliteration").sortedByDescending { if (Regex("-latn", RegexOption.IGNORE_CASE).containsMatchIn(it.getAttribute("xml:lang"))) 1 else 0 }
            for (t in tl) for (x in byName(t, "text")) { val k = x.getAttribute("for"); if (k.isNotEmpty() && k !in rms && flat(x).isNotEmpty()) rms[k] = splitBg(x) }
        }
        val writers = byName(doc, "songwriter").map { it.textContent.replace(Regex("\\s+"), " ").trim() }.filter { it.isNotEmpty() }.distinct()
        val out = ps.map { p ->
            val line = Line(ms(p.getAttribute("begin")), ms(p.getAttribute("end")), merge(leaves(p, ArrayList())))
            if (line.e < 0) line.e = if (line.s >= 0) line.s + 5000 else -1
            val key = p.getAttribute("itunes:key")
            fun inl(re: Regex): String = all(p).firstOrNull { isSpan(it) && !isBg(it) && re.containsMatchIn(role(it)) }?.let { flat(it) } ?: ""
            val agent = p.getAttribute("ttm:agent")
            line.duet = lead.isNotEmpty() && agent.isNotEmpty() && agent != lead
            val bgEl = all(p).firstOrNull { isSpan(it) && isBg(it) } as? Element
            if (bgEl != null) {
                val bw = merge(leaves(bgEl, ArrayList()))
                val bs = ms(bgEl.getAttribute("begin")).takeIf { it >= 0 } ?: bw.firstOrNull()?.s ?: -1
                val be = ms(bgEl.getAttribute("end")).takeIf { it >= 0 } ?: bw.lastOrNull()?.e ?: -1
                line.bg = Bg(bs, be, unparen(if (bw.isNotEmpty()) bw.joinToString(" ") { it.t } else bgEl.textContent),
                    bw.map { Word(it.s, it.e, unparen(it.t).ifEmpty { it.t }, it.ends) })
            }
            fun pick(src: Map<String, Split>, inline: String): Split {
                val v = src[key] ?: return Split(inline, "")
                var main = v.main; var bg = v.bg
                if (line.bg != null && bg.isEmpty()) {
                    val m = Regex("^(.*?)\\s*[(（]([^()（）]+)[)）]\\s*$").find(main)
                    if (m != null && m.groupValues[1].isNotEmpty()) { main = clean(m.groupValues[1]); bg = clean(m.groupValues[2]) }
                    else if (Regex("^[(（].*[)）]$").matches(main)) { bg = unparen(main); main = "" }
                }
                if (line.bg == null) bg = ""
                return Split(main, bg)
            }
            val rm = pick(rms, inl(Regex("x-roman"))); val tr = pick(trs, inl(Regex("x-translation")))
            line.rm = rm.main; line.tr = tr.main
            line.bg?.let { it.rm = rm.bg; it.tr = tr.bg }
            val b = line.bg
            if (line.words.isEmpty() && b != null && b.text.isNotEmpty() && b.words.isNotEmpty()) {
                line.words = b.words
                line.s = if (line.s >= 0) line.s else b.s
                line.tr = line.tr.ifEmpty { b.tr }; line.rm = line.rm.ifEmpty { b.rm }
                line.bg = null
                line.back = true
            }
            if (line.words.isEmpty()) line.text = p.textContent.replace(Regex("\\s+"), " ").trim()
            line
        }.filter { it.words.isNotEmpty() || it.text.isNotEmpty() }
        return Pair(out, writers)
    }

    // ---------------------------------------------------------------- the sources

    private val APPLE_TAG = mapOf("es" to "es-MX", "en" to "en-US", "pt" to "pt-BR", "fr" to "fr-FR", "de" to "de-DE", "it" to "it-IT",
        "ja" to "ja-JP", "ko" to "ko-KR", "zh" to "zh-Hans-CN", "ru" to "ru-RU")
    private fun appleTag(l: String): String { val c = l.trim(); return if (c.isEmpty() || c.contains("-")) c else APPLE_TAG[c.lowercase()] ?: c }

    private fun localizationDocs(a: JSONObject): List<String> {
        val out = ArrayList<String>()
        fun walk(v: Any?) {
            when (v) {
                is String -> if (v.contains("<")) out.add(v)
                is JSONArray -> for (i in 0 until v.length()) walk(v.opt(i))
                is JSONObject -> v.keys().forEach { walk(v.opt(it)) }
            }
        }
        walk(a.opt("ttmlLocalizations"))
        return out
    }

    private fun fromApple(r: Req, wantTr: Boolean, wantRm: Boolean): Result? {
        val lang = Prefs.str("trlang")
        val ask = LinkedHashMap<String, Any?>()
        if (wantTr) ask["l[lyrics]"] = appleTag(lang)
        if (wantRm) ask["l[script]"] = "en-Latn"
        val extended: Map<String, Any?>? = if (ask.isNotEmpty()) linkedMapOf<String, Any?>("extend" to "ttmlLocalizations").apply { putAll(ask) } else null
        var first: Result? = null
        // a song already in Latin letters has no romanization to wait for
        fun missing(res: Result) = (wantTr && res.lines.none { it.tr.isNotEmpty() }) ||
            (wantRm && res.lines.any { needsRoman(it.body) } && res.lines.none { it.rm.isNotEmpty() })
        val t0 = System.currentTimeMillis()
        // a song of the user's library (an upload has no catalogue twin): the library's own words first
        val paths = ArrayList<String>()
        if (r.libId.isNotEmpty()) {
            // the words the user set on a library song in Apple Music: asked for under the library id, by both
            // the library's path and the catalogue's (the one MusicKit's song id led the old page to)
            paths.add("/v1/me/library/songs/${r.libId}/")
            paths.add("/v1/catalog/{sf}/songs/${r.libId}/")
        }
        // The song being played first, by its own id: searching for look-alikes (several seconds of catalogue and
        // iTunes searches) only when that id has no words. Searching first used up the time Apple gets, and an
        // explicit song fell through to NetEase although Apple had its lyrics.
        if (r.id.isNotEmpty()) paths.add("/v1/catalog/{sf}/songs/${r.id}/")
        val tried = HashSet<String>()
        var searched = false
        var i = 0
        while (true) {
            if (i >= paths.size) {
                // the played song's own words came (just without every extra row): those, not a slow search
                if (searched || first != null) break
                searched = true
                candidates(r).take(4).forEach { val p = "/v1/catalog/{sf}/songs/${it.id}/"; if (p !in paths) paths.add(p) }
                if (i >= paths.size) break
            }
            val base = paths[i++]
            if (!tried.add(base)) continue
            for (kind in listOf("syllable-lyrics", "lyrics")) {
                val path = base + kind
                var res: JSONObject? = null
                for (params in if (extended != null) listOf(extended, emptyMap()) else listOf(emptyMap())) {
                    res = try { Api.get(path, params, 30 * 60_000L).await() } catch (e: Throwable) { null }
                    if (res != null) break
                }
                val attrs = Res.data(res).firstOrNull()?.a ?: continue
                val locs = localizationDocs(attrs)
                val ttml = attrs.optString("ttml").ifEmpty { (attrs.opt("ttmlLocalizations") as? String).orEmpty() }
                if (ttml.isEmpty()) continue
                val (lines, writers) = parseTTML(ttml, lang, locs)
                if (lines.isEmpty()) continue
                dropSameRoman(lines)
                val got = Result(lines, "Apple Music", lines.any { it.s >= 0 }, writers)
                got.applePath = path
                if (lines.any { it.tr.isNotEmpty() }) got.trSource = "Apple Music"
                if (first == null) first = got
                if (!missing(got)) return got
                break
            }
        }
        Timeline.add("letra: Apple " + (if (first != null) "sin traducción/romanización completa" else "sin letra") +
            " tras ${paths.size} rutas, ${(System.currentTimeMillis() - t0) / 1000} s")
        return first
    }

    /** Apple sends a "romanization" of a song already in Latin letters that is the same words again: dropped, or
     *  the original line shows twice (once small, under it, like a translation). */
    private fun dropSameRoman(lines: List<Line>) {
        fun same(a: String, b: String) = a.isNotEmpty() && alnum(a) == alnum(b)
        for (l in lines) {
            if (same(l.rm, l.body)) l.rm = ""
            l.bg?.let { b -> if (same(b.rm, b.text)) b.rm = "" }
        }
    }

    private class Ranked(val x: JSONObject, val title: String, val artist: String, val dur: Long, var score: Int = 0)

    private fun rankBy(list: List<Ranked>, r: Req): List<Ranked> {
        val wt = norm(r.title); val wa = norm(primaryArtist(r.artist))
        val out = ArrayList<Ranked>()
        for (c in list) {
            val t = norm(c.title); val a = norm(c.artist)
            val ts = matchScore(t, wt); val `as` = if (wa.isNotEmpty()) (if (a.contains(wa) || wa.contains(a)) 100 else 0) else 1
            if (ts <= 0 || `as` <= 0) continue
            var score = ts + `as`
            if (r.durationMs > 0 && c.dur > 0) { val d = abs(r.durationMs - c.dur); score += if (d <= 2000) 60 else if (d <= 6000) 30 else if (d > 30000) -80 else 0 }
            c.score = score
            out.add(c)
        }
        return out.sortedByDescending { it.score }
    }

    private fun arr(a: JSONArray?): List<JSONObject> = if (a == null) emptyList() else (0 until a.length()).mapNotNull { a.optJSONObject(it) }
    private fun names(a: JSONArray?, key: String = "name") = arr(a).joinToString(" ") { it.optString(key) }
    private fun htmlDecode(t: String) = t.replace("&apos;", "'").replace("&quot;", "\"").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")

    private fun fromQq(r: Req): Result? {
        val term = (cleanTitle(r.title) + " " + primaryArtist(r.artist)).trim()
        val s = Net.json("https://c.y.qq.com/soso/fcgi-bin/client_search_cp?" + Net.q("w" to term, "format" to "json", "inCharset" to "utf-8",
            "outCharset" to "utf-8", "platform" to "yqq.json", "needNewCode" to 0, "n" to 10, "p" to 1, "t" to 0))
        val list = arr(s?.optJSONObject("data")?.optJSONObject("song")?.optJSONArray("list"))
        for (c in rankBy(list.map { Ranked(it, it.optString("songname"), names(it.optJSONArray("singer")), it.optLong("interval") * 1000) }, r).take(3)) {
            val j = Net.json("https://c.y.qq.com/lyric/fcgi-bin/fcg_query_lyric_new.fcg?" + Net.q("songmid" to c.x.optString("songmid"), "format" to "json",
                "nobase64" to 1, "g_tk" to 5381, "inCharset" to "utf8", "outCharset" to "utf-8"))
            val t = j?.optString("lyric").orEmpty()
            if (looksSynced(t)) return result(fromRows(parseLRC(htmlDecode(t)), r.durationMs), "QQ Music", true)
        }
        return null
    }

    private fun fromNetease(r: Req): Result? {
        val term = (cleanTitle(r.title) + " " + primaryArtist(r.artist)).trim()
        val s = Net.json("https://music.163.com/api/search/get/?" + Net.q("s" to term, "type" to 1, "offset" to 0, "limit" to 10))
        val list = arr(s?.optJSONObject("result")?.optJSONArray("songs"))
        for (c in rankBy(list.map { Ranked(it, it.optString("name"), names(it.optJSONArray("artists")), it.optLong("duration")) }, r).take(3)) {
            val j = Net.json("https://music.163.com/api/song/lyric?" + Net.q("id" to c.x.optLong("id"), "lv" to 1, "kv" to 1, "tv" to -1)) ?: continue
            val t = j.optJSONObject("lrc")?.optString("lyric").orEmpty()
            if (looksSynced(t)) {
                val lines = fromRows(parseLRC(t), r.durationMs)
                val tl = j.optJSONObject("tlyric")?.optString("lyric").orEmpty().let { if (it.isNotEmpty()) parseLRC(it) else emptyList() }
                if (tl.isNotEmpty()) { val m = tl.associate { it.s to it.text }; lines.forEach { it.tr = m[it.s].orEmpty() } }
                return result(lines, "NetEase", true)
            }
        }
        return null
    }

    private fun fromLrclib(r: Req): Result? {
        val title = cleanTitle(r.title).ifEmpty { r.title }; val artist = primaryArtist(r.artist).ifEmpty { r.artist }
        if (title.isEmpty() || artist.isEmpty()) return null
        val secs = if (r.durationMs > 0) (r.durationMs / 1000.0).roundToInt().toString() else ""
        fun pick(j: JSONObject?): Result? {
            if (j == null || j.optBoolean("instrumental")) return null
            val sy = j.optString("syncedLyrics").takeIf { !j.isNull("syncedLyrics") }.orEmpty()
            if (sy.isNotEmpty()) return result(fromRows(parseLRC(sy), r.durationMs), "LRCLIB", true)
            val pl = j.optString("plainLyrics").takeIf { !j.isNull("plainLyrics") }.orEmpty()
            if (pl.isNotEmpty()) return result(fromPlain(pl), "LRCLIB", false)
            return null
        }
        var got = pick(Net.json("https://lrclib.net/api/get?" + Net.q("track_name" to title, "artist_name" to artist, "album_name" to r.album, "duration" to secs)))
        if (got != null && got.synced) return got
        val list = Net.jsonArray("https://lrclib.net/api/search?" + Net.q("track_name" to title, "artist_name" to artist))
        if (list != null) {
            for (c in rankBy(arr(list).map { Ranked(it, it.optString("trackName"), it.optString("artistName"), (it.optDouble("duration", 0.0) * 1000).toLong()) }, r).take(4)) {
                val p = pick(c.x)
                if (p != null && (p.synced || got == null)) { got = p; if (p.synced) break }
            }
        }
        return got
    }

    private fun fromBetter(r: Req): Result? {
        val j = Net.json("https://lyrics-api.boidu.dev/getLyrics?" + Net.q("s" to cleanTitle(r.title).ifEmpty { r.title }, "a" to primaryArtist(r.artist).ifEmpty { r.artist },
            "d" to if (r.durationMs > 0) (r.durationMs / 1000.0).roundToInt() else ""), 9000) ?: return null
        val ttml = j.optString("ttml").ifEmpty { j.optJSONObject("data")?.optString("ttml").orEmpty() }
        if (ttml.isEmpty()) return null
        val (lines, writers) = parseTTML(ttml)
        return result(lines, "BetterLyrics", lines.any { it.s >= 0 }, writers)
    }

    private fun fromKugou(r: Req): Result? {
        val kw = (primaryArtist(r.artist) + " - " + cleanTitle(r.title).ifEmpty { r.title }).trim()
        val s = Net.json("https://mobileservice.kugou.com/api/v3/search/song?" + Net.q("format" to "json", "keyword" to kw, "page" to 1, "pagesize" to 8, "showtype" to 1))
        val list = arr(s?.optJSONObject("data")?.optJSONArray("info"))
        for (c in rankBy(list.map { Ranked(it, it.optString("songname"), it.optString("singername"), it.optLong("duration") * 1000) }, r).take(3)) {
            val dur = c.x.optLong("duration")
            val a = Net.json("https://lyrics.kugou.com/search?" + Net.q("ver" to 1, "man" to "yes", "client" to "pc", "keyword" to kw,
                "duration" to if (dur > 0) dur * 1000 else "", "hash" to c.x.optString("hash")))
            val cand = a?.optJSONArray("candidates")?.optJSONObject(0) ?: continue
            val d = Net.json("https://lyrics.kugou.com/download?" + Net.q("ver" to 1, "client" to "pc", "id" to cand.optString("id"),
                "accesskey" to cand.optString("accesskey"), "fmt" to "lrc", "charset" to "utf8"))
            val content = d?.optString("content").orEmpty()
            if (content.isEmpty()) continue
            val text = try { String(Base64.decode(content, Base64.DEFAULT), Charsets.UTF_8).removePrefix("﻿") } catch (e: Exception) { continue }
            if (looksSynced(text)) return result(fromRows(parseLRC(text), r.durationMs), "Kugou", true)
        }
        return null
    }

    private fun fromOvh(r: Req): Result? {
        val j = Net.json("https://api.lyrics.ovh/v1/" + Net.enc(primaryArtist(r.artist)) + "/" + Net.enc(cleanTitle(r.title).ifEmpty { r.title }), 9000) ?: return null
        val l = j.optString("lyrics")
        return if (l.isNotEmpty()) result(fromPlain(l.replace(Regex("^Paroles de la chanson[^\\n]*\\n", RegexOption.IGNORE_CASE), "")), "lyrics.ovh", false) else null
    }

    // ---------------------------------------------------------------- translation and romanization

    private var mxmAnon = ""
    private const val MXM = "https://apic-desktop.musixmatch.com/ws/1.1/"

    private fun musixmatch(lines: List<Line>, r: Req, target: String): List<String>? {
        var token = Prefs.str("mxm").trim()
        if (token.isEmpty()) {
            if (mxmAnon.isEmpty()) {
                val j = Net.json(MXM + "token.get?" + Net.q("format" to "json", "app_id" to "web-desktop-app-v1.0", "user_language" to "en", "t" to System.currentTimeMillis()))
                val t = j?.optJSONObject("message")?.optJSONObject("body")?.optString("user_token").orEmpty()
                if (t.isNotEmpty() && t != "UpgradeOnlyUpgradeOnlyUpgradeOnlyUpgradeOnly") mxmAnon = t
            }
            token = mxmAnon
        }
        if (token.isEmpty()) return null
        val m = Net.json(MXM + "matcher.track.get?" + Net.q("format" to "json", "app_id" to "web-desktop-app-v1.0", "usertoken" to token,
            "q_track" to r.title, "q_artist" to r.artist, "q_album" to r.album))
        val id = m?.optJSONObject("message")?.optJSONObject("body")?.optJSONObject("track")?.optLong("track_id") ?: 0
        if (id == 0L) return null
        val j = Net.json(MXM + "crowd.track.translations.get?" + Net.q("format" to "json", "app_id" to "web-desktop-app-v1.0", "usertoken" to token,
            "track_id" to id, "selected_language" to target))
        val map = HashMap<String, String>()
        for (x in arr(j?.optJSONObject("message")?.optJSONObject("body")?.optJSONArray("translations_list"))) {
            val t = x.optJSONObject("translation") ?: continue
            val ml = t.optString("matched_line"); val de = t.optString("description")
            if (ml.isNotEmpty() && de.isNotEmpty()) map.putIfAbsent(alnum(ml), de.trim())
        }
        if (map.isEmpty()) return null
        val out = lines.map { map[alnum(it.body)].orEmpty() }
        return if (out.count { it.isNotEmpty() } * 2 >= lines.size) out else null
    }

    /** Translations by Google: the main row of each line, and its background voice (by line index). */
    class Tr(val main: List<String>, val bg: Map<Int, String>, val same: Boolean = false)

    /**
     * Google, with what context it can take: the whole song in one request (stanzas kept together when it must be
     * split), a sentence running over two or three lines translated as one and shared back over them, a repeated
     * line (a chorus) translated once and used everywhere it comes, and the background voices with their lines.
     */
    private fun google(lines: List<Line>, target: String): Tr? {
        fun ask(text: String): List<String>? {
            val j = Net.any("https://translate.googleapis.com/translate_a/single?" + Net.q("client" to "gtx", "sl" to "auto", "tl" to target, "dt" to "t", "q" to text), 9000) as? JSONArray
            val segs = j?.optJSONArray(0) ?: return null
            val sb = StringBuilder()
            for (i in 0 until segs.length()) sb.append(segs.optJSONArray(i)?.optString(0).orEmpty())
            return sb.toString().replace(Regex("\\n+$"), "").split("\n").map { it.trim() }
        }
        // the segments: a group of lines that make one sentence, or one line; and each background voice
        class Seg(val text: String, val idx: List<Int>, val bg: Boolean)
        val segs = ArrayList<Seg>()
        val END = Regex("[.!?;:。！？…»”\")\\]]\\s*$")
        var i = 0
        while (i < lines.size) {
            val body = lines[i].body.replace("\n", " ").trim()
            if (body.isEmpty()) { i++; continue }
            val group = arrayListOf(i)
            var j = i
            // a line with no end mark followed by one starting in lower case continues the sentence (at most 3 lines)
            while (group.size < 3 && j + 1 < lines.size && !END.containsMatchIn(lines[j].body) && !lines[j].duet && !lines[j + 1].duet) {
                val next = lines[j + 1].body.trim()
                if (next.isEmpty() || !next[0].isLowerCase()) break
                j++; group.add(j)
            }
            segs.add(Seg(group.joinToString(" ") { lines[it].body.replace("\n", " ").trim() }, group, false))
            i = j + 1
        }
        for ((k, l) in lines.withIndex()) { val b = l.bg?.text?.trim().orEmpty(); if (b.isNotEmpty()) segs.add(Seg(b, listOf(k), true)) }
        if (segs.isEmpty()) return null
        // each different text once (a chorus is asked for once and used each time it comes)
        val uniq = segs.map { it.text }.distinct()
        val got = HashMap<String, String>()
        var batch = ArrayList<String>(); var len = 0
        fun flush() {
            if (batch.isEmpty()) return
            val r = ask(batch.joinToString("\n"))
            if (r != null && r.size == batch.size) batch.forEachIndexed { k, t -> got[t] = r[k] }
            else for (t in batch) ask(t)?.joinToString(" ")?.trim()?.takeIf { it.isNotEmpty() }?.let { got[t] = it }
            batch = ArrayList(); len = 0
        }
        for (t in uniq) { if (len + t.length > 4500) flush(); batch.add(t); len += t.length + 1 }
        flush()
        if (got.isEmpty()) return null
        // already in the language asked for: nothing to translate (and nothing for the AI to do)
        if (got.all { (k, v) -> alnum(k) == alnum(v) }) return Tr(emptyList(), emptyMap(), same = true)
        val main = MutableList(lines.size) { "" }
        val bg = HashMap<Int, String>()
        for (sg in segs) {
            val t = got[sg.text] ?: continue
            if (alnum(t) == alnum(sg.text)) continue
            if (sg.bg) { bg[sg.idx[0]] = t; continue }
            if (sg.idx.size == 1) { main[sg.idx[0]] = t; continue }
            // a sentence over several lines: its words shared back in proportion to each line's length
            val words = t.split(Regex("\\s+")).filter { it.isNotEmpty() }
            val lens = sg.idx.map { lines[it].body.length.toDouble().coerceAtLeast(1.0) }
            val total = lens.sum()
            var at = 0; var acc = 0.0
            for ((n, li) in sg.idx.withIndex()) {
                acc += lens[n]
                val end = if (n == sg.idx.lastIndex) words.size else maxOf(at + 1, minOf(words.size - (sg.idx.size - n - 1), Math.round(words.size * acc / total).toInt()))
                main[li] = words.subList(minOf(at, words.size), minOf(end, words.size)).joinToString(" ")
                at = end
            }
        }
        return Tr(main, bg)
    }

    /** Apple's own English translation of these lines (the AI's guide), when the words came from Apple. */
    private fun appleEnglish(res: Result): Tr? {
        if (res.applePath.isEmpty()) return null
        val j = try { Api.get(res.applePath, linkedMapOf<String, Any?>("extend" to "ttmlLocalizations", "l[lyrics]" to appleTag("en")), 30 * 60_000L).await() } catch (e: Throwable) { null }
        val attrs = Res.data(j).firstOrNull()?.a ?: return null
        val ttml = attrs.optString("ttml").ifEmpty { (attrs.opt("ttmlLocalizations") as? String).orEmpty() }
        if (ttml.isEmpty()) return null
        val (en, _) = parseTTML(ttml, "en", localizationDocs(attrs))
        if (en.size != res.lines.size || en.none { it.tr.isNotEmpty() }) return null
        val bg = HashMap<Int, String>()
        en.forEachIndexed { k, l -> l.bg?.tr?.takeIf { it.isNotEmpty() }?.let { bg[k] = it } }
        return Tr(en.map { it.tr }, bg)
    }

    // --- on-device romanization: kana, hangul and cyrillic as the page did; Chinese characters with the system's ICU
    private val KMAP: Map<Char, String> by lazy {
        val h = "あいうえおかきくけこさしすせそたちつてとなにぬねのはひふへほまみむめもやゆよらりるれろわをがぎぐげござじずぜぞだぢづでどばびぶべぼぱぴぷぺぽ"
        val hk = ("a i u e o ka ki ku ke ko sa shi su se so ta chi tsu te to na ni nu ne no ha hi fu he ho ma mi mu me mo ya yu yo ra ri ru re ro wa o " +
            "ga gi gu ge go za ji zu ze zo da ji zu de do ba bi bu be bo pa pi pu pe po").split(" ")
        h.mapIndexed { i, c -> c to hk[i] }.toMap()
    }
    private val SMALL = mapOf('ゃ' to "ya", 'ゅ' to "yu", 'ょ' to "yo")

    private fun romajiKana(text: String): String {
        val t = text.map { c -> if (c.code in 0x30a1..0x30f6) (c.code - 0x60).toChar() else c }
        val out = StringBuilder(); var dbl = false
        var i = 0
        while (i < t.size) {
            val c = t[i]
            when {
                c == 'っ' -> { dbl = true; i++; continue }
                c == 'ん' -> { out.append('n'); i++; continue }
                c == 'ー' -> { i++; continue }
            }
            var syl = KMAP[c]
            if (syl == null) { out.append(c); dbl = false; i++; continue }
            val nx = t.getOrNull(i + 1)
            if (nx != null && SMALL.containsKey(nx)) {
                val y = SMALL[nx]!!
                syl = if (Regex("^(sh|ch|j)").containsMatchIn(syl)) syl.removeSuffix("i") + y.substring(1) else syl.removeSuffix("i") + y
                i++
            }
            if (dbl) { out.append(if (syl[0] == 'c') 't' else syl[0]); dbl = false }
            out.append(syl)
            i++
        }
        return out.toString()
    }

    private val HI = listOf("g", "kk", "n", "d", "tt", "r", "m", "b", "pp", "s", "ss", "", "j", "jj", "ch", "k", "t", "p", "h")
    private val HM = listOf("a", "ae", "ya", "yae", "eo", "e", "yeo", "ye", "o", "wa", "wae", "oe", "yo", "u", "wo", "we", "wi", "yu", "eu", "ui", "i")
    private val HF = listOf("", "k", "k", "k", "n", "n", "n", "t", "l", "k", "m", "l", "l", "l", "p", "l", "m", "p", "p", "t", "t", "ng", "t", "t", "k", "t", "p", "t")
    private fun romajiHangul(text: String) = Regex("[가-힣]").replace(text) { m -> val n = m.value[0].code - 0xac00; HI[n / 588] + HM[(n % 588) / 28] + HF[n % 28] }
    private val CYR = mapOf('а' to "a", 'б' to "b", 'в' to "v", 'г' to "g", 'д' to "d", 'е' to "e", 'ё' to "yo", 'ж' to "zh", 'з' to "z", 'и' to "i", 'й' to "y",
        'к' to "k", 'л' to "l", 'м' to "m", 'н' to "n", 'о' to "o", 'п' to "p", 'р' to "r", 'с' to "s", 'т' to "t", 'у' to "u", 'ф' to "f", 'х' to "kh",
        'ц' to "ts", 'ч' to "ch", 'ш' to "sh", 'щ' to "shch", 'ъ' to "", 'ы' to "y", 'ь' to "", 'э' to "e", 'ю' to "yu", 'я' to "ya", 'і' to "i",
        'ї' to "yi", 'є' to "ye", 'ґ' to "g")
    private fun romajiCyr(text: String) = Regex("[Ѐ-ӿ]").replace(text) { m ->
        val c = m.value[0]; val l = CYR[c.lowercaseChar()] ?: return@replace m.value
        if (c == c.lowercaseChar()) l else l.replaceFirstChar { it.uppercase() }
    }
    private val han by lazy { try { android.icu.text.Transliterator.getInstance("Han-Latin; Latin-ASCII") } catch (e: Throwable) { null } }
    private fun romajiHan(text: String): String {
        if (!Regex("[㐀-鿿]").containsMatchIn(text)) return text
        val tr = han ?: return text
        return try { tr.transliterate(text) } catch (e: Throwable) { text }
    }
    private fun needsRoman(text: String) = Regex("[぀-ヿ가-힣Ѐ-ӿ㐀-鿿]").containsMatchIn(text)

    fun romanizeText(text: String): String {
        if (!needsRoman(text)) return ""
        val r = romajiCyr(romajiHangul(romajiHan(romajiKana(text)))).replace(Regex("\\s+"), " ").trim()
        return if (r.isNotEmpty() && r != text.trim()) r else ""
    }

    /**
     * The extra rows the setting asks for (translation / romanization); Apple's own come with its lyrics. [notify]
     * is called each time rows arrive: Musixmatch's or Google's first, then (when asked for) the AI's in their place.
     */
    private fun extras(res: Result, r: Req, notify: () -> Unit) {
        val mode = Prefs.str("extra")
        val lines = res.lines
        val wantTr = mode == "translation" || mode == "both"; val wantRm = mode == "romanization" || mode == "both"
        lines.forEach { if (!wantTr) { it.tr = ""; it.bg?.tr = "" }; if (!wantRm) { it.rm = ""; it.bg?.rm = "" } }
        if (!wantTr) res.trSource = ""
        var changed = false
        if (wantRm && lines.none { it.rm.isNotEmpty() }) lines.forEach { l -> val x = romanizeText(l.body); if (x.isNotEmpty()) { l.rm = x; changed = true } }
        if (wantRm) lines.forEach { l -> l.bg?.let { b -> if (b.rm.isEmpty()) romanizeText(b.text).takeIf { it.isNotEmpty() }?.let { b.rm = it; changed = true } } }
        if (changed) notify()
        if (!wantTr || lines.any { it.tr.isNotEmpty() }) return
        val target = Prefs.str("trlang").split("-")[0]
        val human = try { musixmatch(lines, r, target) } catch (e: Exception) { null }
        if (human != null) {
            lines.forEachIndexed { i, l -> if (human[i].isNotEmpty()) l.tr = human[i] }
            res.trSource = "Musixmatch"; notify(); return
        }
        val g = try { google(lines, target) } catch (e: Exception) { null }
        if (g?.same == true) return
        if (g != null) {
            lines.forEachIndexed { i, l -> if (g.main[i].isNotEmpty()) l.tr = g.main[i]; g.bg[i]?.let { l.bg?.tr = it } }
            res.trSource = "Google"; notify()
        }
        if (!Prefs.bool("aiTr")) return
        res.aiState = "…"; notify()
        val ai = try { AiTranslate.translate(res, r, Prefs.str("trlang").ifEmpty { "es" }) { appleEnglish(res) } } catch (e: Throwable) { Timeline.add("traducción IA: " + e); null }
        if (ai == null) { res.aiState = AiTranslate.lastWhy.ifEmpty { "sin respuesta" }; notify(); return }
        lines.forEachIndexed { i, l -> if (ai.main[i].isNotEmpty()) l.tr = ai.main[i]; l.bg?.let { b -> b.tr = ai.bg[i].orEmpty().ifEmpty { b.tr } } }
        res.trSource = "IA · " + ai.provider
        res.aiState = ""
        notify()
    }

    /** Ahead of time: the next song's AI translation, so it is ready when it starts (nothing shown). */
    fun prepare(np: Res) {
        if (!Prefs.bool("aiTr")) return
        val extra = Prefs.str("extra")
        if (extra != "translation" && extra != "both") return
        load(np, null)
    }

    // ---------------------------------------------------------------- the public API

    private val pool = Executors.newCachedThreadPool(Async.lowFactory("amtv-lyrics", 4))
    private val cache = object : LinkedHashMap<String, Task<Result?>>(16, .75f, false) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, Task<Result?>>?) = size > 12
    }

    fun forget() = synchronized(cache) { cache.clear() }

    private fun <T> within(ms: Long, fn: () -> T?): T? {
        val f = pool.submit(Callable { fn() })
        return try { f.get(ms, TimeUnit.MILLISECONDS) } catch (e: Exception) { f.cancel(true); null }
    }

    /**
     * The lyrics of [np]: { lines, source, synced } or null. Each source on its own (errors and slow answers move on);
     * [onExtras] gets the result again when translation / romanization rows arrive later.
     */
    fun load(np: Res, onExtras: ((Result) -> Unit)? = null): Task<Result?> {
        val r = request(np)
        if (r.title.isEmpty()) return Task.of(null)
        val key = listOf(r.id, r.title, r.artist, r.album, Prefs.bool("explicit"), Prefs.str("extra"), Prefs.str("trlang"), Prefs.bool("aiTr"), Prefs.str("aiStyle")).joinToString("\u0000")
        val t = synchronized(cache) {
            cache[key] ?: Task.run {
                val extra = Prefs.str("extra")
                val wantTr = extra == "translation" || extra == "both"; val wantRm = extra == "romanization" || extra == "both"
                var plain: Result? = null
                val sources: List<Pair<String, () -> Result?>> = listOf(
                    "Apple" to { fromApple(r, wantTr, wantRm) }, "QQ" to { fromQq(r) }, "NetEase" to { fromNetease(r) }, "LRCLIB" to { fromLrclib(r) },
                    "BetterLyrics" to { fromBetter(r) }, "Kugou" to { fromKugou(r) }, "lyrics.ovh" to { fromOvh(r) },
                )
                for ((name, fn) in sources) {
                    val got = within(if (name == "Apple") 18000 else 9000) { try { fn() } catch (e: Throwable) { null } }
                    if (got == null || got.lines.isEmpty()) continue
                    Timeline.add("letra: $name " + if (got.synced) "sincronizada" else "sin tiempos")
                    if (got.synced) return@run got
                    if (plain == null) plain = got
                }
                plain
            }.also { cache[key] = it }
        }
        t.then { res ->
            if (res == null) return@then
            if (!res.extrasDone) {
                res.extrasDone = true
                Task.run { extras(res, r) { Async.main { onExtras?.invoke(res) } } }
            } else onExtras?.invoke(res)
        }
        return t
    }
}

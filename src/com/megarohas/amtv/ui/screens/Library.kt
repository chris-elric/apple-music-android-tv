package com.megarohas.amtv.ui.screens

import android.graphics.Color
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.megarohas.amtv.data.Api
import com.megarohas.amtv.data.Prefs
import com.megarohas.amtv.data.Res
import com.megarohas.amtv.data.Task
import com.megarohas.amtv.data.t
import com.megarohas.amtv.ui.Actions
import com.megarohas.amtv.ui.Busy
import com.megarohas.amtv.ui.Chip
import com.megarohas.amtv.ui.Common
import com.megarohas.amtv.ui.FRow
import com.megarohas.amtv.ui.FindBtn
import com.megarohas.amtv.ui.FlowRow
import com.megarohas.amtv.ui.Keyboard
import com.megarohas.amtv.ui.Screen
import com.megarohas.amtv.ui.Shelves
import com.megarohas.amtv.ui.SongRow
import com.megarohas.amtv.ui.Theme
import com.megarohas.amtv.ui.Tv
import com.megarohas.amtv.ui.fold
import com.megarohas.amtv.ui.label
import com.megarohas.amtv.ui.round
import com.megarohas.amtv.ui.scaleOn
import com.megarohas.amtv.ui.songColumns
import com.megarohas.amtv.ui.swapBody
import org.json.JSONArray
import org.json.JSONObject

/** The Library and Search tabs (tv_screens.js S.library, S.search). */
object Library {
    private fun dp(v: Int) = Theme.dp(v)

    private class Section(val id: String, val label: String, val path: String, val params: Map<String, Any?>)

    private val LIB get() = listOf(
        Section("recent", t("Недавно добавленные"), "/v1/me/library/recently-added", linkedMapOf("limit" to 25)),
        Section("playlists", t("Плейлисты"), "/v1/me/library/playlists", linkedMapOf("limit" to 100, "include" to "catalog")),
        Section("albums", t("Альбомы"), "/v1/me/library/albums", linkedMapOf("limit" to 100)),
        Section("artists", t("Артисты"), "/v1/me/library/artists", linkedMapOf("limit" to 100, "include" to "catalog")),
        Section("songs", t("Песни"), "/v1/me/library/songs", linkedMapOf("limit" to 100)),
    )

    /** A row of section chips (+ Find), the chosen section below: a grid of five, or songs in two columns. */
    fun library(s: Screen) {
        val secs = LIB
        val body = LinearLayout(Tv.act).apply { orientation = LinearLayout.VERTICAL; clipChildren = false }
        val chips = FlowRow(Tv.act)
        var section: String? = null
        var all: List<Res> = emptyList()
        var query = ""
        lateinit var find: FindBtn

        fun matches(x: Res): Boolean {
            if (query.isEmpty()) return true
            return fold(listOf(x.title, x.s("artistName"), x.s("curatorName"), x.s("albumName")).filter { it.isNotEmpty() }.joinToString(" ")).contains(query)
        }

        fun show() {
            val items = all.filter(::matches)
            val views: List<View?> = when {
                all.isEmpty() -> listOf(Common.msg(t("Пусто")))
                items.isEmpty() -> listOf(Common.msg(t("Ничего не найдено")))
                section == "songs" -> listOf(songColumns(items) { i -> Actions.playSongs(items, i) })
                else -> Shelves.grid(items, 6, 130)
            }
            swapBody(body, views, find)
            SongRow.markNow(s)
        }

        val chipViews = secs.map { sec -> Chip(Tv.act, sec.label, sec.id) }
        fun pick(i: Int) {
            val sec = secs[i]
            section = sec.id
            chipViews.forEachIndexed { k, c -> c.chosen = k == i }
            swapBody(body, Common.skeleton(1, 6), chipViews[i])
            Busy.on(chipViews[i], true)
            Task.run {
                val r = Api.get(sec.path, sec.params, 60_000L).await()
                var items = Res.data(r).filter { !it.isVideo && !it.isUploadedVideo }
                if (sec.id == "artists") items = withArtistArt(items)
                items
            }.always { Busy.on(chipViews[i], false) }.then { items ->
                if (section != sec.id || s.closed) return@then
                all = items
                show()
                Tv.ready(s)
            }.catch { e ->
                if (section == sec.id && !s.closed) swapBody(body, listOf(Common.msg(t("Не удалось загрузить: ") + Res.plain(e.toString()), true)), chipViews[i])
            }
        }
        chipViews.forEachIndexed { i, c -> c.onOk = { pick(i) }; chips.addView(c) }
        find = FindBtn(Tv.act) { q -> query = q; if (all.isNotEmpty() || section != null) show() }
        chips.addView(find)
        s.setContent(listOf(chips, body))
        pick(0)
        Tv.ready(s)
    }

    /** Library artists come without pictures; the catalogue has them (20 a request). */
    private fun withArtistArt(items: List<Res>): List<Res> {
        val ids = items.mapNotNull { it.rel("catalog").firstOrNull()?.id }
        val art = HashMap<String, JSONObject?>()
        for (chunk in ids.chunked(20)) {
            try {
                val r = Api.get("/v1/catalog/{sf}/artists", linkedMapOf("ids" to chunk.joinToString(","))).await()
                for (a in Res.data(r)) art[a.id] = a.a.optJSONObject("artwork")
            } catch (e: Throwable) { break }
        }
        return items.map { x ->
            val c = x.rel("catalog").firstOrNull() ?: return@map x
            val attrs = JSONObject(c.a.toString())
            (art[c.id] ?: c.a.optJSONObject("artwork"))?.let { attrs.put("artwork", it) }
            c.copyWith(attrs)
        }
    }

    // ---------------------------------------------------------------- search

    private object History {
        private fun read(): MutableList<String> = try {
            val a = JSONArray(Prefs.raw().getString("search", "[]") ?: "[]")
            (0 until a.length()).map { a.optString(it) }.filter { it.isNotEmpty() }.toMutableList()
        } catch (e: Exception) { mutableListOf() }

        private fun write(l: List<String>) = Prefs.raw().edit().putString("search", JSONArray(l).toString()).apply()

        fun get(): List<String> = read()
        fun add(term: String) = write((listOf(term) + read().filter { !it.equals(term, ignoreCase = true) }).take(12))
        fun del(term: String) = write(read().filter { it != term })
    }

    /**
     * The search box: as wide as the page, a pill of glass with a magnifier; a button until OK (a field focused on its
     * own would pop the keyboard on every visit), then a field. Focused: white.
     */
    private class SearchBox : FRow(Tv.act) {
        val hint = label(t("Артисты, альбомы, песни…"), 16f, 500, Theme.white(.72f))
        val edit = Keyboard.field(Tv.act, t("Артисты, альбомы, песни…"), 16f, Theme.TEXT).apply { typeface = Theme.medium }
        var editing = false
        private val inner = FrameLayout(Tv.act)
        private val glass = com.megarohas.amtv.ui.icon("search", 19f, Theme.white(.9f))
        private val bg = com.megarohas.amtv.ui.regularGlass(this, 999f)
        private val shade = com.megarohas.amtv.ui.shaded(this, bg, 999f, null, com.megarohas.amtv.ui.ShadowSpec.css(8f, 24f, .35f))

        init {
            contentDescription = t("Поиск")
            hint.ellipsize = TextUtils.TruncateAt.END
            val row = LinearLayout(Tv.act).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16), 0, dp(20), 0) }
            row.addView(glass, LinearLayout.LayoutParams(dp(19), dp(19)).apply { marginEnd = dp(11) })
            row.addView(inner, LinearLayout.LayoutParams(0, -2, 1f))
            inner.addView(hint, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_VERTICAL))
            addView(row, FrameLayout.LayoutParams(-1, dp(42)))
            paint()
        }

        fun begin() {
            if (!editing) {
                editing = true
                inner.removeAllViews()
                inner.addView(edit, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_VERTICAL))
                paint()
            }
            Keyboard.open(edit)
        }

        fun stop() {
            if (!editing) return
            editing = false
            Keyboard.close(edit)
            if (edit.text.isEmpty()) { inner.removeAllViews(); inner.addView(hint, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_VERTICAL)) }
            paint()
        }

        /** Show [term] in the field (a recent search picked), without typing. */
        fun showTerm(term: String) {
            if (edit.parent == null) { inner.removeAllViews(); inner.addView(edit, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_VERTICAL)) }
            edit.setText(term)
        }

        private fun paint() {
            com.megarohas.amtv.ui.btnLook(bg, focused, false)
            val fg = if (focused) Color.BLACK else Theme.TEXT
            edit.setTextColor(fg)
            edit.setHintTextColor(if (focused) Theme.black(.5f) else Theme.white(.6f))
            hint.setTextColor(if (focused) Theme.black(.6f) else Theme.white(.72f))
            com.megarohas.amtv.ui.setIconColor(glass, fg)
        }

        override fun focusChanged(on: Boolean) {
            scaleOn(this, on, 1.01f, 180)
            shade.set(on)
            elevation = if (on) Theme.dp(8f) else 0f
            paint()
        }
    }

    /** The best answer to a search: its picture, name and kind on one large panel. Focus: white. */
    private class TopCard(val x: Res) : FRow(Tv.act) {
        private val round = x.type.contains("artists")
        private val bg = round(Theme.white(.10f), 22f)
        private val shade = com.megarohas.amtv.ui.shaded(this, bg, Theme.dp(22f), null, com.megarohas.amtv.ui.ShadowSpec.css(14f, 36f, .4f))
        private val name = label(x.title, 19f, 700, Theme.TEXT, 2).apply { ellipsize = TextUtils.TruncateAt.END }
        private val kind = label(listOf(when {
            round -> t("Артист"); x.type.contains("albums") -> t("Альбом"); x.type.contains("playlists") -> t("Плейлист"); x.isStation -> t("Станция"); x.isVideo -> t("Клип"); else -> t("Песня")
        }, x.s("artistName").ifEmpty { x.s("curatorName") }).filter { it.isNotEmpty() }.joinToString(" · "), 13.5f, 500, Theme.white(.70f), 2)

        init {
            val row = LinearLayout(Tv.act).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16), 0, dp(18), 0) }
            row.addView(com.megarohas.amtv.ui.ArtView(Tv.act, 14f, round).apply { set(this@TopCard.x.artwork, 220, 220) }, LinearLayout.LayoutParams(dp(110), dp(110)).apply { marginEnd = dp(18) })
            val tx = LinearLayout(Tv.act).apply { orientation = LinearLayout.VERTICAL }
            tx.addView(name); tx.addView(kind, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
            row.addView(tx, LinearLayout.LayoutParams(0, -2, 1f))
            addView(row, FrameLayout.LayoutParams(-1, dp(142)))
            onOk = { if (x.isSong) Actions.play(x) else Actions.activate(x) }
            onHold = { Actions.itemMenu(x) }
            tint = Res.color(x.artwork)
        }

        override fun focusChanged(on: Boolean) {
            scaleOn(this, on, 1.03f, 180)
            bg.setColor(if (on) Theme.FOCUS_ROW else Theme.white(.10f)); shade.set(on)
            name.setTextColor(if (on) Color.BLACK else Theme.TEXT); kind.setTextColor(if (on) Theme.black(.6f) else Theme.white(.70f))
            elevation = if (on) Theme.dp(8f) else 0f
        }
    }

    /** A genre to look through: its name on a colour of its own. */
    private class GenreTile(name: String, i: Int) : com.megarohas.amtv.ui.FItem(Tv.act) {
        private val shade: com.megarohas.amtv.ui.Shade
        init {
            val hue = (i * 47f + 340f) % 360f
            val bg = com.megarohas.amtv.ui.Rounded().apply {
                orientation = android.graphics.drawable.GradientDrawable.Orientation.TL_BR; cornerRadius = Theme.dp(16f)
                colors = intArrayOf(Color.HSVToColor(floatArrayOf(hue, .62f, .74f)), Color.HSVToColor(floatArrayOf((hue + 24f) % 360f, .70f, .46f)))
            }
            shade = com.megarohas.amtv.ui.shaded(this, bg, Theme.dp(16f), com.megarohas.amtv.ui.ShadowSpec.css(4f, 14f, .22f), com.megarohas.amtv.ui.ShadowSpec.css(16f, 38f, .5f))
            addView(label(name, 14.5f, 700, Color.WHITE, 2).apply { setPadding(dp(14), 0, dp(12), dp(11)); ellipsize = TextUtils.TruncateAt.END }, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
            layoutParams = LinearLayout.LayoutParams(dp(160), dp(76))
        }
        override fun focusChanged(on: Boolean) { scaleOn(this, on, 1.1f, 260); shade.set(on, 260); elevation = if (on) Theme.dp(8f) else 0f }
    }

    /** One genre: what is most played in it. */
    private fun genre(s: Screen) {
        val id = s.params["id"] as String; val name = s.params["name"] as String
        Common.load(s, {
            val r = Api.get("/v1/catalog/{sf}/charts", linkedMapOf("types" to "songs,albums,playlists,music-videos", "genre" to id, "limit" to 20)).await().optJSONObject("results") ?: JSONObject()
            listOf("songs", "albums", "playlists", "music-videos").associateWith { k -> Res.data(r.optJSONArray(k)?.optJSONObject(0)).filter { !it.isUploadedVideo } }
        }) { d ->
            listOf(Common.h1(name), Shelves.songs(t("Топ песен"), d["songs"]!!), Common.shelf(t("Топ альбомов"), d["albums"]!!), Common.shelf(t("Топ плейлистов"), d["playlists"]!!),
                Common.shelf(t("Клипы"), d["music-videos"]!!, 220, 124)).let { l -> if (l.drop(1).all { it == null }) listOf(l[0], Common.msg(t("Здесь пока пусто"))) else l }
        }
    }

    /** Developer bench: a search as if typed. */
    internal var debugSearch: (String) -> Unit = {}

    private val KINDS = listOf("artists" to "Артисты", "songs" to "Песни", "albums" to "Альбомы", "playlists" to "Плейлисты", "music-videos" to "Клипы", "stations" to "Станции")

    fun search(s: Screen) {
        s.page.setPadding(0, dp(12), 0, dp(100))
        val box = SearchBox()
        val boxRow = FrameLayout(Tv.act).apply { setPadding(dp(Theme.SIDE), 0, dp(Theme.SIDE), dp(8)); clipChildren = false }
        boxRow.addView(box, FrameLayout.LayoutParams(-1, -2))
        val kinds = FlowRow(Tv.act).apply { visibility = View.GONE }
        val body = LinearLayout(Tv.act).apply { orientation = LinearLayout.VERTICAL; clipChildren = false }
        var seq = 0                                       // only the latest search's answer is shown
        var found: Map<String, List<Res>> = emptyMap()
        var order: List<String> = emptyList()
        var asked = ""
        var kind = ""                                     // "" = everything
        lateinit var run: (String) -> Unit
        fun h(title: String, top: Int = 10) = Common.h2(title).apply { setPadding(dp(Theme.SIDE), dp(top), dp(Theme.SIDE), dp(10)) }

        // genres, under the recent searches (asked for once; without them the page is just shorter)
        var genres: List<Pair<String, String>> = emptyList()
        fun recents() {
            kinds.visibility = View.GONE
            val list = History.get()
            val views = ArrayList<View?>()
            if (list.isNotEmpty()) {
                views.add(h(t("Недавние")).apply { setPadding(paddingLeft, paddingTop, paddingRight, dp(4)) })
                val chips = FlowRow(Tv.act)
                for (term in list) chips.addView(Chip(Tv.act, term).apply {
                    onOk = { box.showTerm(term); run(term) }
                    onHold = { History.del(term); recents(); Tv.toast(t("Удалено из истории")) }
                })
                views.add(chips)
            }
            if (genres.isNotEmpty()) {
                views.add(h(t("Жанры"), if (list.isEmpty()) 10 else 18))
                genres.take(20).chunked(5).forEachIndexed { r, line ->
                    views.add(com.megarohas.amtv.ui.RowLayout(Tv.act).apply {
                        clipChildren = false; setPadding(dp(Theme.SIDE), 0, dp(Theme.SIDE), dp(18))
                        line.forEachIndexed { k, (id, name) -> addView(GenreTile(name, r * 5 + k).apply { onOk = { Tv.open("genre", mapOf("id" to id, "name" to name)) } }.also { if (k > 0) (it.layoutParams as LinearLayout.LayoutParams).marginStart = dp(20) }) }
                    })
                }
            }
            views.add(Common.msg(t("Удерживайте OK на чём угодно — появится меню.")).apply { setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Theme.dp(13f)); setPadding(dp(Theme.SIDE), dp(14), dp(Theme.SIDE), dp(24)) })
            swapBody(body, views, box)
        }
        Api.get("/v1/catalog/{sf}/genres", linkedMapOf("limit" to 30), 6 * 60 * 60_000L, true).then { r ->
            genres = Res.data(r).filter { it.id != "34" && it.s("name").isNotEmpty() }.map { it.id to it.s("name") }
            if (!s.closed && asked.isEmpty() && genres.isNotEmpty()) recents()
        }

        /** The answer most likely meant: the one named like the search, else the first of the kind Apple puts first. */
        fun best(): Res? {
            val q = fold(asked)
            for (exact in listOf(true, false)) for (k in listOf("artists", "albums", "playlists", "songs"))
                found[k]?.take(3)?.firstOrNull { x -> fold(x.title).let { if (exact) it == q else q.length > 2 && it.startsWith(q) } }?.let { return it }
            return (order + KINDS.map { it.first }).firstNotNullOfOrNull { k -> found[k]?.firstOrNull() }
        }

        /** The best answer beside the first songs: two blocks, stepped over as one with ↑ and ↓. */
        fun head(top: Res, songs: List<Res>): View {
            val card = TopCard(top)
            val row = LinearLayout(Tv.act).apply { clipChildren = false; setPadding(dp(Theme.SIDE), 0, dp(Theme.SIDE - 14), dp(20)) }
            val left = LinearLayout(Tv.act).apply { orientation = LinearLayout.VERTICAL; clipChildren = false }
            left.addView(Common.h2(t("Лучший результат")).apply { setPadding(0, dp(8), 0, dp(10)) })
            left.addView(card, LinearLayout.LayoutParams(-1, -2))
            row.addView(left, LinearLayout.LayoutParams(if (songs.isEmpty()) dp(430) else dp(330), -2))
            if (songs.isNotEmpty()) {
                val right = LinearLayout(Tv.act).apply { orientation = LinearLayout.VERTICAL; clipChildren = false }
                right.addView(Common.h2(t("Песни")).apply { setPadding(dp(14), dp(8), 0, dp(6)) })
                val rows = songs.take(3).mapIndexed { i, x -> SongRow(Tv.act, x, i, art = true, compact = true).apply { onOk = { Actions.playSongs(songs, i) }; onHold = { Actions.itemMenu(x) }; ruled = i < 2 } }
                for (r in rows) right.addView(r, LinearLayout.LayoutParams(-1, -2))
                row.addView(right, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(16) })
                var last = rows[0]
                card.onKey = { k -> when (k) { "right" -> { Tv.focus(last); true }; "down" -> { Tv.moveFrom(rows.last(), 1); true }; else -> false } }
                rows.forEachIndexed { i, r ->
                    r.onFocusIn = { last = r }
                    r.onKey = { k -> if (k == "left") { Tv.focus(card); true } else if (k == "up" && i == 0) { Tv.moveFrom(card, -1); true } else false }
                }
            }
            return row
        }

        fun show() {
            val songs = found["songs"].orEmpty()
            val views: List<View?> = when {
                found.values.all { it.isEmpty() } -> listOf(Common.msg(t("Ничего не нашлось")))
                kind == "songs" -> listOf(songColumns(songs) { i -> Actions.playSongs(songs, i) })
                kind == "music-videos" -> found[kind]!!.chunked(4).map { l -> com.megarohas.amtv.ui.RowLayout(Tv.act).apply {
                    clipChildren = false; setPadding(dp(Theme.SIDE), dp(12), dp(Theme.SIDE), dp(16))
                    l.forEachIndexed { i, x -> addView(Common.card(x, 205, 115), LinearLayout.LayoutParams(-2, -2).apply { if (i > 0) marginStart = dp(20) }) } } }
                kind.isNotEmpty() -> Shelves.grid(found[kind]!!, 6, 130)
                else -> listOf(
                    best()?.let { head(it, songs) },
                    Common.shelf(t("Артисты"), found["artists"].orEmpty(), 110, round = true, centred = true),
                    Common.shelf(t("Альбомы"), found["albums"].orEmpty()),
                    Common.shelf(t("Плейлисты"), found["playlists"].orEmpty()),
                    Common.shelf(t("Клипы"), found["music-videos"].orEmpty(), 220, 124),
                    Common.shelf(t("Станции"), found["stations"].orEmpty()),
                )
            }
            swapBody(body, views, box)
            SongRow.markNow(s)
        }
        fun chips() {
            kinds.removeAllViews()
            val has = KINDS.filter { found[it.first].orEmpty().isNotEmpty() }
            kinds.visibility = if (has.size > 1) View.VISIBLE else View.GONE
            if (kind.isNotEmpty() && has.none { it.first == kind }) kind = ""
            for ((k, name) in listOf("" to "Всё") + has) kinds.addView(Chip(Tv.act, t(name)).apply {
                chosen = k == kind
                onOk = { kind = k; for (i in 0 until kinds.childCount) (kinds.getChildAt(i) as Chip).let { it.chosen = it === this }; show() }
            })
        }

        run = { term ->
            val my = ++seq
            asked = if (term.length < 2) "" else term
            if (term.length < 2) recents()
            else Api.get("/v1/catalog/{sf}/search", linkedMapOf("term" to term, "types" to "artists,songs,music-videos,albums,playlists,stations", "limit" to 15))
                .then { r ->
                    if (my != seq || s.closed) return@then
                    val res = r.optJSONObject("results") ?: JSONObject()
                    found = KINDS.associate { (k, _) -> k to Res.data(res.optJSONObject(k)).filter { !it.isUploadedVideo } }
                    order = r.optJSONObject("meta")?.optJSONObject("results")?.optJSONArray("order")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
                    chips()
                    show()
                }
                .catch { e ->
                    if (my == seq && !s.closed) { kinds.visibility = View.GONE; swapBody(body, listOf(Common.msg(t("Поиск не удался: ") + Res.plain(e.toString()), true)), box) }
                }
        }

        debugSearch = { term -> box.showTerm(term); run(term) }
        box.onOk = { box.begin() }
        box.onKey = { k ->
            when {
                k == "back" && box.editing -> { box.stop(); true }
                k == "up" || k == "down" -> { box.stop(); false }
                else -> false
            }
        }
        Keyboard.watch(box.edit, 400, { term -> run(term.trim()) }) { typed ->
            val term = typed.trim()
            if (term.length >= 2) { History.add(term); run(term) }
            box.stop()
        }
        s.setContent(listOf(boxRow, kinds, body))
        recents()
        Tv.ready(s)
    }

    fun register() {
        Tv.builders["library"] = ::library
        Tv.builders["search"] = ::search
        Tv.builders["genre"] = ::genre
    }
}

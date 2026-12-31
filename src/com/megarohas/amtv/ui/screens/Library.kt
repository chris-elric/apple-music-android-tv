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
     * The search box (`.sbox`): a button until OK (a field focused on its own would pop the keyboard on every visit),
     * then a field. 480×42, radius 14; focused: scale 1.03, warm white, black.
     */
    private class SearchBox : FRow(Tv.act) {
        val hint = label(t("Поиск — нажмите OK, чтобы ввести"), 15f, 400, Theme.white(.65f))
        val edit = Keyboard.field(Tv.act, t("Артисты, альбомы, песни…"), 15f, Theme.TEXT)
        var editing = false
        private val inner = FrameLayout(Tv.act).apply { setPadding(dp(18), 0, dp(18), 0) }

        init {
            hint.ellipsize = TextUtils.TruncateAt.END
            inner.addView(hint, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_VERTICAL))
            addView(inner, FrameLayout.LayoutParams(dp(480), dp(42)))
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
            background = com.megarohas.amtv.ui.gl(this, if (focused) Theme.rgba(255, 250, 242, .96f) else Theme.white(.16f), 14f, sat = 1f, blur = 20f)
            outlineProvider = null
            val fg = if (focused) Color.BLACK else Theme.TEXT
            edit.setTextColor(fg)
            edit.setHintTextColor(if (focused) Theme.black(.45f) else Theme.white(.45f))
            hint.setTextColor(if (focused) Theme.black(.6f) else Theme.white(.65f))
        }

        override fun focusChanged(on: Boolean) {
            scaleOn(this, on, 1.03f)
            elevation = if (on) Theme.dp(8f) else 0f
            paint()
        }
    }

    /** Developer bench: a search as if typed. */
    internal var debugSearch: (String) -> Unit = {}

    fun search(s: Screen) {
        val box = SearchBox()
        val boxRow = FrameLayout(Tv.act).apply { setPadding(dp(Theme.SIDE), 0, dp(Theme.SIDE), dp(6)); clipChildren = false }
        boxRow.addView(box, FrameLayout.LayoutParams(-2, -2))
        val body = LinearLayout(Tv.act).apply { orientation = LinearLayout.VERTICAL; clipChildren = false }
        var seq = 0                                       // only the latest search's answer is shown
        lateinit var run: (String) -> Unit

        fun recents() {
            val list = History.get()
            val views = ArrayList<View?>()
            if (list.isNotEmpty()) {
                views.add(Common.h2(t("Недавние")).apply { setPadding(dp(Theme.SIDE), dp(10), dp(Theme.SIDE), dp(2)) })
                val chips = FlowRow(Tv.act)
                for (term in list) chips.addView(Chip(Tv.act, term).apply {
                    onOk = { box.showTerm(term); run(term) }
                    onHold = { History.del(term); recents(); Tv.toast(t("Удалено из истории")) }
                })
                views.add(chips)
            }
            views.add(Common.msg(t("Удерживайте OK на чём угодно — появится меню.")).apply { setPadding(dp(Theme.SIDE), dp(24), dp(Theme.SIDE), dp(24)) })
            swapBody(body, views, box)
        }

        run = { term ->
            val my = ++seq
            if (term.length < 2) recents()
            else Api.get("/v1/catalog/{sf}/search", linkedMapOf("term" to term, "types" to "artists,songs,music-videos,albums,playlists,stations", "limit" to 15))
                .then { r ->
                    if (my != seq || s.closed) return@then
                    val res = r.optJSONObject("results") ?: JSONObject()
                    fun of(k: String) = Res.data(res.optJSONObject(k)).filter { !it.isUploadedVideo }
                    val songs = of("songs")
                    val views = listOfNotNull(
                        Common.shelf(t("Артисты"), of("artists"), 110, round = true, centred = true),
                        if (songs.isNotEmpty()) Common.h2(t("Песни")).apply { setPadding(dp(Theme.SIDE), dp(8), dp(Theme.SIDE), dp(2)) } else null,
                        if (songs.isNotEmpty()) songColumns(songs.take(10)) { i -> Actions.playSongs(songs, i) } else null,
                        Common.shelf(t("Клипы"), of("music-videos"), 220, 124),
                        Common.shelf(t("Альбомы"), of("albums")),
                        Common.shelf(t("Плейлисты"), of("playlists")),
                        Common.shelf(t("Станции"), of("stations")),
                    )
                    swapBody(body, views.ifEmpty { listOf(Common.msg(t("Ничего не нашлось"))) }, box)
                    SongRow.markNow(s)
                }
                .catch { e ->
                    if (my == seq && !s.closed) swapBody(body, listOf(Common.msg(t("Поиск не удался: ") + Res.plain(e.toString()), true)), box)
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
        s.setContent(listOf(Common.h1(t("Поиск")), boxRow, body))
        recents()
        Tv.ready(s)
    }

    fun register() {
        Tv.builders["library"] = ::library
        Tv.builders["search"] = ::search
    }
}

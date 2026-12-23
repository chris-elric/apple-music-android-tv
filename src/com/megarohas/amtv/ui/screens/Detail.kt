package com.megarohas.amtv.ui.screens

import android.text.TextUtils
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.megarohas.amtv.data.Api
import com.megarohas.amtv.data.Async
import com.megarohas.amtv.data.Res
import com.megarohas.amtv.data.t
import com.megarohas.amtv.ui.Actions
import com.megarohas.amtv.ui.ArtView
import com.megarohas.amtv.ui.Common
import com.megarohas.amtv.ui.FindBtn
import com.megarohas.amtv.ui.filterRows
import com.megarohas.amtv.ui.FItem
import com.megarohas.amtv.ui.IcoBtn
import com.megarohas.amtv.ui.Playback
import com.megarohas.amtv.ui.RowLayout
import com.megarohas.amtv.ui.Screen
import com.megarohas.amtv.ui.SheetView
import com.megarohas.amtv.ui.SongRow
import com.megarohas.amtv.ui.Theme
import com.megarohas.amtv.ui.Tv
import com.megarohas.amtv.ui.label
import org.json.JSONObject

/** Album and playlist pages (tv_screens.js detailFrame, actions, S.album, S.playlist). */
object Detail {
    private fun dp(v: Int) = Theme.dp(v)

    /** The side panel: cover, name, by-line, meta, notes (four lines); "Описание" opens all of the notes. */
    class Side(s: Screen, x: Res, by: String?) {
        val cover = ArtView(Tv.act, 18f)
        val name = label(x.title, 24f, 700, Theme.TEXT, 2).apply { letterSpacing = -0.4f / 24f; Theme.lineHeight(this, 1.22f) }
        val byView = label(by ?: "", 15f, 400, Theme.white(.78f))
        val meta = label("", 13f, 400, Theme.white(.6f))
        val notes: TextView = label("", 12f, 400, Theme.white(.62f), 4).apply { Theme.lineHeight(this, 1.45f); ellipsize = TextUtils.TruncateAt.END }
        var sheet: (() -> Unit)? = null

        init {
            s.tint = Res.color(x.artwork)
            val col = LinearLayout(Tv.act).apply { orientation = LinearLayout.VERTICAL; clipChildren = false }
            cover.set(x.artwork, 460, 460)
            val coverBox = FrameLayout(Tv.act).apply { clipChildren = false }
            // `.side .cover`: 0 18px 46px rgba(0,0,0,.45)
            val coverShade = com.megarohas.amtv.ui.ShadeView(Tv.act)
            coverShade.shade = com.megarohas.amtv.ui.Shade(coverShade, Theme.dp(18f), com.megarohas.amtv.ui.ShadowSpec.css(18f, 46f, .45f), null)
            coverBox.addView(coverShade, FrameLayout.LayoutParams(-1, -1))
            coverBox.addView(cover, FrameLayout.LayoutParams(-1, -1))
            col.addView(coverBox, LinearLayout.LayoutParams(dp(286), dp(286)))
            // Animated thumbnails: the album's / playlist's motion cover over the still
            com.megarohas.amtv.ui.Motion.find(x, false).then { url ->
                if (url == null || s.closed) return@then
                val mv = com.megarohas.amtv.ui.MotionView(Tv.act, Theme.dp(18f))
                coverBox.addView(mv, FrameLayout.LayoutParams(-1, -1))
                mv.colourOnce { hex -> if (!s.closed) { s.tint = hex; if (Tv.active() === s) Tv.tint(hex) } }
                mv.play(url, "album")
                s.off.add { mv.stop() }
            }
            col.addView(name, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) })
            if (!by.isNullOrEmpty()) col.addView(byView, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
            col.addView(meta, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
            col.addView(notes, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
            s.el.addView(col, 0, FrameLayout.LayoutParams(dp(300), -2).apply { leftMargin = dp(56); topMargin = dp(22) })
            (s.page.layoutParams as FrameLayout.LayoutParams).leftMargin = dp(430)
            // the page's own left edge cuts what slides out of a shelf (the web page's column had overflow hidden):
            // a card scrolled past it no longer lands on the cover
            // (13 dp of room on the left: the focused card grows and has its ring; a card slid one place on is gone)
            s.page.clipBounds = android.graphics.Rect(-dp(13), -1_000_000, 1_000_000, 1_000_000)
            // and the shelves on it start where the songs do: no 48 dp margin of their own (it stayed empty, or showed
            // the card slid past, beside the list)
            s.page.setOnHierarchyChangeListener(object : android.view.ViewGroup.OnHierarchyChangeListener {
                override fun onChildViewAdded(parent: View?, child: View?) {
                    if (child !is com.megarohas.amtv.ui.ShelfRow) return
                    child.track.setPadding(0, child.track.paddingTop, 0, child.track.paddingBottom)
                    (child.getChildAt(0) as? TextView)?.let { h -> (h.layoutParams as? LinearLayout.LayoutParams)?.let { it.leftMargin = 0; it.rightMargin = 0; h.layoutParams = it } }
                }
                override fun onChildViewRemoved(parent: View?, child: View?) {}
            })
            s.page.setPadding(0, s.page.paddingTop, dp(48), s.page.paddingBottom)
            setNotes(x, x.a)
        }

        fun setNotes(x: Res, a: JSONObject) {
            val short = Res.plain(Res.notes(a))
            val full = Res.plain(Res.fullNotes(a))
            notes.text = short.ifEmpty { full }
            notes.visibility = if (notes.text.isEmpty()) View.GONE else View.VISIBLE
            sheet = if (full.isNotEmpty()) ({ SheetView.open(x.title, a.optString("artistName").ifEmpty { a.optString("curatorName") }, full, a.optJSONObject("artwork")) }) else null
        }
    }

    /** The buttons over a list: Play, Shuffle, Artist (when known), Find (over [list]), Description (when there is one), More. */
    fun actions(x: Res, artist: Res?, side: Side?, list: LinearLayout? = null, onFind: ((String) -> Unit)? = null): RowLayout {
        val row = RowLayout(Tv.act).apply {
            clipChildren = false
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(10))
            minimumHeight = dp(48 + 18)
        }
        // as tall as the button itself (42, 48 focused): a fixed 48 made the round ones oval
        fun add(v: FItem) = row.addView(v, LinearLayout.LayoutParams(-2, -2).apply { if (row.childCount > 0) marginStart = dp(8) })
        add(IcoBtn(Tv.act, "play", t("Слушать"), primary = true).apply { onOk = { Actions.play(x) } })
        add(IcoBtn(Tv.act, "shuffle", t("Перемешать")).apply { onOk = { Actions.play(x, shuffle = true) } })
        if (artist != null) add(IcoBtn(Tv.act, "person", t("Артист")).apply { onOk = { Tv.open("artist", mapOf("item" to artist)) } })
        if (list != null) add(FindBtn(Tv.act) { q -> filterRows(list, q); onFind?.invoke(q) })
        side?.sheet?.let { sh -> add(IcoBtn(Tv.act, "info", t("Описание")).apply { onOk = sh; tag = "info" }) }
        add(IcoBtn(Tv.act, "more", t("Ещё")).apply { onOk = { Actions.itemMenu(x) } })
        return row
    }

    private fun list(rows: List<View>): LinearLayout = LinearLayout(Tv.act).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(6), 0, dp(6))
        for (r in rows) addView(r, LinearLayout.LayoutParams(-1, -2))
    }

    private class AlbumData(
        val album: Res?, val tracks: List<Res>, val videos: List<Res>, val views: Map<String, List<Res>>,
        val libAlbum: Res? = null, val libTracks: List<Res> = emptyList(),
    )

    fun album(s: Screen) {
        val x0 = s.params["item"] as Res
        val side = Side(s, x0, x0.s("artistName"))
        Common.load(s, {
            var x = x0
            var data: AlbumData? = null
            if (x.id.startsWith("l.")) {
                val lib = Res.data(Api.get("/v1/me/library/albums/" + x.id, linkedMapOf("include" to "catalog,tracks")).await()).first()
                val c = lib.rel("catalog").firstOrNull()
                if (c != null) x = c else data = AlbumData(null, emptyList(), emptyList(), emptyMap(), lib, lib.rel("tracks"))
            }
            data ?: run {
                val al = Api.get("/v1/catalog/{sf}/albums/" + x.id, linkedMapOf("include" to "artists"))
                val tr = Api.get("/v1/catalog/{sf}/albums/" + x.id + "/tracks", linkedMapOf("limit" to 100, "extend" to "popularity"))
                val more = Api.get("/v1/catalog/{sf}/albums/" + x.id, linkedMapOf("views" to "related-videos,more-by-artist,appears-on,you-might-also-like,other-versions"))
                val album = Res.data(al.await()).first()
                val all = Res.data(tr.await())
                val mv = try { Res.data(more.await()).firstOrNull() } catch (e: Throwable) { null }
                val keys = listOf("related-videos", "more-by-artist", "appears-on", "you-might-also-like", "other-versions")
                AlbumData(album, all.filter { it.type == "songs" }, all.filter { it.isVideo }, keys.associateWith { mv?.view(it) ?: emptyList() })
            }
        }) { d ->
            val lib = d.libAlbum
            if (lib != null) {
                val rows = d.libTracks.mapIndexed { i, t -> SongRow(Tv.act, t, i, num = true, subLine = false).apply { onOk = { Actions.playSongs(d.libTracks, i) }; onHold = { Actions.itemMenu(t) } } }
                val l = list(rows)
                return@load listOf(actions(lib, null, side, l), l)
            }
            val album = d.album!!
            val a = album.a
            side.cover.set(a.optJSONObject("artwork"), 460, 460)
            side.meta.text = listOfNotNull(a.optString("releaseDate").take(4).ifEmpty { null }, a.optJSONArray("genreNames")?.optString(0)?.ifEmpty { null },
                d.tracks.size.toString() + t(" песен")).joinToString(" · ")
            side.setNotes(album, a)
            val artist = album.rel("artists").firstOrNull()
            if (artist != null) side.byView.text = a.optString("artistName")
            // Popular dots: the top quarter of this album by Apple's popularity, at most 5, above the median.
            val pops = d.tracks.mapNotNull { if (it.a.has("popularity")) it.a.optDouble("popularity") else null }.sortedDescending()
            val cut = if (pops.size >= 4) maxOf(pops[minOf(4, pops.size / 4)], pops[pops.size / 2] + 1e-9) else Double.MAX_VALUE
            val rows = d.tracks.mapIndexed { i, t ->
                SongRow(Tv.act, t, i, num = true, subLine = t.s("artistName") != a.optString("artistName"), pop = t.a.optDouble("popularity", -1.0) >= cut)
                    .apply { onOk = { Actions.playSongs(d.tracks, i) }; onHold = { Actions.itemMenu(t) } }
            }
            val listEl = list(rows)
            val btns = actions(album, artist, side, listEl)
            if (Res.fullNotes(a).isEmpty()) askNotes(s, side, album, btns)
            val vids = LinkedHashMap<String, Res>()
            for (v in d.videos + (d.views["related-videos"] ?: emptyList())) vids.putIfAbsent(v.id, v)
            SongRow.markNow(s)
            listOf(
                btns, listEl,
                Common.shelf(t("Клипы"), vids.values.toList(), 220, 124),
                Common.shelf(t("Ещё от ") + a.optString("artistName"), d.views["more-by-artist"] ?: emptyList()),
                Common.shelf(t("Другие версии"), d.views["other-versions"] ?: emptyList()),
                Common.shelf(t("Входит в"), d.views["appears-on"] ?: emptyList()),
                Common.shelf(t("Вам может понравиться"), d.views["you-might-also-like"] ?: emptyList()),
            )
        }
    }

    /** Some answers come without the notes: asked again for them, then in the US store (English) as a last resort. */
    private fun askNotes(s: Screen, side: Side, album: Res, btns: RowLayout) {
        com.megarohas.amtv.data.Task.run {
            for ((sf, params) in listOf<Pair<String?, Map<String, Any?>>>(null to linkedMapOf("extend" to "editorialNotes"), "us" to linkedMapOf())) {
                val r = try { Api.get("/v1/catalog/" + (sf ?: "{sf}") + "/albums/" + album.id, params, 60 * 60_000L).await() } catch (e: Throwable) { null }
                val na = Res.data(r).firstOrNull()?.a
                if (na != null && Res.fullNotes(na).isNotEmpty()) return@run na
            }
            null
        }.then { na ->
            if (na == null || s.closed) return@then
            val merged = JSONObject(album.a.toString())
            na.opt("editorialNotes")?.let { merged.put("editorialNotes", it) }
            na.opt("description")?.let { merged.put("description", it) }
            side.setNotes(album, merged)
            val sh = side.sheet ?: return@then
            if ((0 until btns.childCount).none { btns.getChildAt(it).tag == "info" }) {
                val b = IcoBtn(Tv.act, "info", t("Описание")).apply { onOk = sh; tag = "info" }
                btns.addView(b, btns.childCount - 1, LinearLayout.LayoutParams(-2, dp(48)).apply { marginStart = dp(8) })
            }
        }
    }

    private class PlaylistData(val pl: Res, val tracks: MutableList<Res>, var next: String?, val lib: Boolean)

    fun playlist(s: Screen) {
        val x = s.params["item"] as Res
        val side = Side(s, x, x.s("curatorName").ifEmpty { x.rel("catalog").firstOrNull()?.s("curatorName") ?: "" })
        Common.load(s, {
            val lib = x.id.startsWith("p.")
            val base = if (lib) "/v1/me/library/playlists/" + x.id else "/v1/catalog/{sf}/playlists/" + x.id
            val pl = Res.data(Api.get(base, emptyMap()).await()).first()
            // The first 500 songs at once; a longer playlist goes on loading page by page afterwards.
            val params: Map<String, Any?> = if (lib) mapOf("limit" to 100, "include" to "catalog") else mapOf("limit" to 100)
            val tracks = ArrayList<Res>()
            var next: String? = "$base/tracks"
            var guard = 0
            while (next != null && guard++ < 5) {
                val r = Api.get(next, if (next.contains("offset")) emptyMap() else params).await()
                tracks.addAll(Res.data(r).filter { !it.isUploadedVideo })
                next = r.optString("next").takeIf { it.isNotEmpty() }
            }
            PlaylistData(pl, tracks, next, lib)
        }) { d ->
            val a = d.pl.a
            fun count() { side.meta.text = d.tracks.size.toString() + t(" песен") + if (d.next != null) "…" else "" }
            count()
            side.setNotes(d.pl, a)
            val listEl = list(emptyList())
            fun row(t: Res, i: Int) = SongRow(Tv.act, t, i, art = true, album = true).apply { onOk = { Actions.playSongs(d.tracks, i) }; onHold = { Actions.itemMenu(t) } }
            // the first rows at once; the rest a few per frame afterwards (never while a screen moves), so a playlist of
            // hundreds opens as fast as a short one
            var query = ""
            var built = 0
            var growing = false
            fun grow() {
                if (growing) return
                growing = true
                fun step() {
                    if (s.closed) { growing = false; return }
                    if (Tv.moving) { Async.later(120) { step() }; return }
                    val upto = minOf(d.tracks.size, built + if (built == 0) 40 else 24)
                    val at = (0 until listEl.childCount).firstOrNull { listEl.getChildAt(it).tag == "nofind" } ?: listEl.childCount
                    for (i in built until upto) listEl.addView(row(d.tracks[i], i), at + (i - built), LinearLayout.LayoutParams(-1, -2))
                    val first = built == 0
                    built = upto
                    if (!first) { SongRow.markNow(s); if (query.isNotEmpty()) filterRows(listEl, query) }
                    if (built < d.tracks.size) listEl.postOnAnimation { step() } else growing = false
                }
                step()
            }
            grow()
            SongRow.markNow(s)
            if (d.next != null) more(s, d, ::grow, ::count)
            listOf(actions(d.pl, null, side, listEl) { q -> query = q }, listEl)
        }
    }

    /** The rest of a long playlist, a page every 60 ms (its rows are made by [grow]); stops when the screen closes. */
    private fun more(s: Screen, d: PlaylistData, grow: () -> Unit, count: () -> Unit) {
        var guard = 0
        fun step() {
            val n = d.next
            if (n == null || s.closed || guard++ >= 200) { d.next = null; count(); return }
            Api.get(n, emptyMap()).then { r ->
                d.tracks.addAll(Res.data(r).filter { !it.isUploadedVideo })   // the same list: the queue sees every song
                d.next = r.optString("next").takeIf { it.isNotEmpty() }
                count()
                grow()
                Async.later(60) { step() }
            }.catch { d.next = null; count() }
        }
        step()
    }

    fun register() {
        Tv.builders["album"] = ::album
        Tv.builders["playlist"] = ::playlist
    }
}

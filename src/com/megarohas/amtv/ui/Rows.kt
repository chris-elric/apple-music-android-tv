package com.megarohas.amtv.ui

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.megarohas.amtv.data.Res
import com.megarohas.amtv.data.t

private fun dp(v: Int) = Theme.dp(v)

/** A glass song tile (`.gt`): 300×66, art 52, title + artist; focus: warm white, scale 1.04. */
class SongTile(c: Context, x: Res) : FItem(c) {
    private val title = label(x.title, 14f, 600, Theme.TEXT)
    private val sub = label(x.s("artistName"), 12f, 400, Theme.white(.62f))

    init {
        val row = LinearLayout(c).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(7), dp(7), dp(14), dp(7)) }
        row.addView(ArtView(c, 10f).apply { set(x.artwork, 112, 112) }, LinearLayout.LayoutParams(dp(52), dp(52)).apply { marginEnd = dp(12) })
        val tx = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        tx.addView(titleLine(title, x))
        tx.addView(sub, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2) })
        row.addView(tx, LinearLayout.LayoutParams(0, -2, 1f))
        addView(row, FrameLayout.LayoutParams(dp(300), dp(66)))
        shaded(this, gl(this, Theme.white(.14f), 16f, sat = 1f, blur = 22f), Theme.dp(16f), null, ShadowSpec.css(10f, 26f, .35f))
        tint = Res.color(x.artwork)
        songId = x.id; songCatalogId = x.catalogId
    }

    override fun focusChanged(on: Boolean) {
        scaleOn(this, on, 1.04f)
        shaded(this, gl(this, if (on) Theme.FOCUS_ROW else Theme.white(.14f), 16f, sat = 1f, blur = 22f), Theme.dp(16f), null, ShadowSpec.css(10f, 26f, .35f)).set(on)
        title.setTextColor(if (on) Color.BLACK else Theme.TEXT)
        sub.setTextColor(if (on) Theme.black(.55f) else Theme.white(.62f))
        elevation = if (on) Theme.dp(10f) else 0f
    }
}

/** A title with the explicit mark after it when the song is explicit. */
fun titleLine(tv: android.widget.TextView, x: Res, sizeDp: Float = 10f): View {
    if (x.s("contentRating") != "explicit") return tv
    val l = LinearLayout(tv.context).apply { gravity = Gravity.CENTER_VERTICAL }
    l.addView(tv, LinearLayout.LayoutParams(-2, -2, 1f).apply { width = 0; weight = 0f })
    (tv.layoutParams as LinearLayout.LayoutParams).width = -2
    l.addView(icon("explicit", sizeDp, Theme.white(.6f)), LinearLayout.LayoutParams(Theme.dp(sizeDp).toInt(), Theme.dp(sizeDp).toInt()).apply { leftMargin = Theme.dp(5) })
    return l
}

object Shelves {
    /** A shelf of songs (tv_screens.js songShelf): up to 30 in three rows; OK plays them all from the chosen one. */
    fun songs(title: String?, list0: List<Res>): View? {
        val list = list0.filter { it.hasAttrs }
        if (list.isEmpty()) return null
        val section = LinearLayout(Tv.act).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; setPadding(0, 0, 0, dp(18)) }
        if (!title.isNullOrEmpty()) section.addView(Common.h2(title), LinearLayout.LayoutParams(-1, -2).apply { leftMargin = dp(48); rightMargin = dp(48); bottomMargin = dp(2) })
        val rows = arrayOf(ArrayList<View>(), ArrayList(), ArrayList())
        list.take(30).forEachIndexed { i, x ->
            val tile = SongTile(Tv.act, x)
            tile.onOk = { Actions.playSongs(list, i) }
            tile.onHold = { Actions.itemMenu(x) }
            rows[i % 3].add(tile)
        }
        rows.filter { it.isNotEmpty() }.forEachIndexed { i, r ->
            val track = Track(Tv.act)
            for (t in r) track.addItem(t, LinearLayout.LayoutParams(-2, -2))
            val row = TrackRow(Tv.act, track, i == 0)
            row.setPadding(0, dp(5), 0, dp(5))
            row.addView(track, FrameLayout.LayoutParams(-2, -2))
            section.addView(row, LinearLayout.LayoutParams(-1, -2))
        }
        return section
    }

    /** A wide editorial card (`.spot`): a label block over a 16:9 picture with an optional blurb. */
    fun spotCard(el: Res): FItem? {
        val ct = el.rel("contents").firstOrNull() ?: return null
        val ca = ct.a
        val ea = org.json.JSONObject()
        ca.optJSONObject("editorialArtwork")?.let { o -> o.keys().forEach { ea.put(it, o.get(it)) } }
        el.a.optJSONObject("editorialArtwork")?.let { o -> o.keys().forEach { ea.put(it, o.get(it)) } }
        val wide = ea.optJSONObject("subscriptionHero") ?: ea.optJSONObject("superHeroWide") ?: ea.optJSONObject("storeFlowcase")
            ?: ea.optJSONObject("staticDetailSquare") ?: ca.optJSONObject("artwork") ?: el.a.optJSONObject("artwork")
        val notes = ca.optJSONObject("editorialNotes")
        val card = SpotCard(Tv.act)
        card.badge.text = el.s("designBadge").ifEmpty { if (ct.isStation) t("Радио") else "" }
        card.title.text = ct.title
        card.sub.text = ct.s("artistName").ifEmpty { ct.s("curatorName").ifEmpty { notes?.optString("tagline").orEmpty() } }
        card.art.set(wide, 600, 338)
        val blurb = Res.plain(el.s("designTag").ifEmpty { notes?.optString("short").orEmpty() })
        if (blurb.isNotEmpty()) card.setBlurb(blurb)
        card.tint = Res.color(wide)
        card.onOk = { Actions.activate(ct) }
        card.onHold = { Actions.itemMenu(ct) }
        return card
    }

    fun spots(title: String?, els: List<Res>): View? {
        val cards = els.mapNotNull { spotCard(it) }
        if (cards.isEmpty()) return null
        return Common.shelfOf(title, cards)
    }

    /** The "Ещё" card that opens the room (`.card.more`). */
    fun moreCard(item: Res): FItem {
        val c = CardItem(Tv.act, 130, 130, false)
        c.art.setImageDrawable(null)
        c.art.setBackgroundColor(Theme.white(.1f))
        (c.art.parent as FrameLayout).addView(icon("chevron", 30f, Theme.white(.6f)), FrameLayout.LayoutParams(dp(30), dp(30), Gravity.CENTER))
        c.t1.text = t("Ещё")
        c.t2.visibility = View.GONE
        c.onOk = { Tv.open("room", mapOf("item" to item)) }
        return c
    }

    /** An editorial grouping/room's children → shelves (spotlights, songs, videos, cards + "Ещё"). */
    fun editorial(children: List<Res>): List<View> {
        val out = ArrayList<View?>()
        for (k in children) {
            val title = k.s("name").ifEmpty { k.s("title") }
            val kids = k.rel("children")
            val contents = k.rel("contents").filter { !it.isUploadedVideo }
            if (kids.isNotEmpty() && kids[0].rel("contents").isNotEmpty()) { out.add(spots(title, kids)); continue }
            if (contents.isEmpty()) continue
            if (contents.all { it.type == "songs" }) { out.add(songs(title, contents)); continue }
            if (contents.all { it.isVideo }) { out.add(Common.shelf(title, contents, 220, 124)); continue }
            val more = if (k.type == "editorial-elements" && contents.size >= 10) moreCard(k) else null
            out.add(Common.shelf(title, contents, 130, more = more))
        }
        return out.filterNotNull()
    }

    /** Cards in rows of [n], every row a focus row (`.grid`). */
    fun grid(items: List<Res>, n: Int, w: Int): List<View> = items.chunked(n).map { chunk ->
        RowLayout(Tv.act).apply {
            clipChildren = false
            setPadding(dp(48), dp(10), dp(48), dp(6))
            chunk.forEachIndexed { i, x -> addView(Common.card(x, w), LinearLayout.LayoutParams(-2, -2).apply { if (i > 0) marginStart = dp(18) }) }
        }
    }
}

/** `.spot` */
class SpotCard(c: Context) : FItem(c) {
    val badge = label("", 10f, 700, Theme.white(.6f)).apply { letterSpacing = 1.1f / 10f; isAllCaps = true }
    val title = label("", 15f, 700, Theme.TEXT)
    val sub = label("", 12f, 400, Theme.white(.6f))
    val art = ArtView(c, 16f)
    private val artBox = FrameLayout(c).apply { clipChildren = false }
    private val ring = View(c)
    /** `.spot .art`: 0 8 22 .3 at rest, 0 14 32 .5 focused. */
    private val shadeView = ShadeView(c)
    private val shade = Shade(shadeView, Theme.dp(16f), ShadowSpec.css(8f, 22f, .3f), ShadowSpec.css(14f, 32f, .5f))

    init {
        clipChildren = false
        val col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; clipChildren = false }
        shadeView.shade = shade
        artBox.addView(shadeView, FrameLayout.LayoutParams(-1, -1))
        val lb = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        lb.addView(badge); lb.addView(title, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(3) }); lb.addView(sub, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2) })
        col.addView(lb, LinearLayout.LayoutParams(dp(300), dp(58)))
        artBox.addView(art, FrameLayout.LayoutParams(-1, -1))
        ring.background = round(0, 16f, Theme.white(.9f), 3f); ring.alpha = 0f
        artBox.addView(ring, FrameLayout.LayoutParams(-1, -1))
        col.addView(artBox, LinearLayout.LayoutParams(dp(300), Math.round(dp(300) / 1.78f)).apply { topMargin = dp(8) })
        addView(col, FrameLayout.LayoutParams(dp(300), -2))
        pivotX = Theme.dp(150f); pivotY = Theme.dp(58f + 8f + 300f / 1.78f / 2f)
    }

    fun setBlurb(text: String) {
        val b = label(text, 10.5f, 400, Color.WHITE, 2)
        b.setLineSpacing(0f, 1.35f)
        val rr = Theme.dp(16f)
        b.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0, Theme.black(.8f))).apply {
            cornerRadii = floatArrayOf(0f, 0f, 0f, 0f, rr, rr, rr, rr)       // the art's own bottom corners
        }
        b.setPadding(dp(10), dp(26), dp(10), dp(8))
        artBox.addView(b, artBox.indexOfChild(ring), FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
    }

    override val spinnerHost get() = artBox
    override fun loadingChanged(on: Boolean) { art.alpha = if (on) .45f else 1f }

    override fun focusChanged(on: Boolean) {
        scaleOn(this, on, 1.05f)
        ring.animate().alpha(if (on) 1f else 0f).setDuration(150).start()
        shade.set(on)
    }
}

/**
 * A song row (`.item`): popularity dot, number, art, title (+ explicit) with "artist — album" under it, duration.
 * Focus: warm white, black text. The playing song is marked with a dot and bold title.
 */
class SongRow(c: Context, val item: Res, i: Int, num: Boolean = false, art: Boolean = false, subLine: Boolean = true,
              album: Boolean = false, pop: Boolean? = null, private val ownRow: Boolean = true) : FRow(c) {
    override val isRow: Boolean get() = ownRow
    private val title = label(item.title, 14f, 400, Theme.TEXT)
    private val sub = label(listOfNotNull(item.s("artistName").ifEmpty { null }, if (album) item.s("albumName").ifEmpty { null } else null).joinToString(" — "), 11.5f, 400, Theme.white(.6f))
    private val n = label((item.a.optInt("trackNumber", 0).takeIf { it > 0 } ?: (i + 1)).toString(), 13f, 400, Theme.white(.5f))
    private val d = label(item.a.optLong("durationInMillis", 0).let { if (it > 0) Res.dur(it) else "" }, 12f, 400, Theme.white(.6f))
    private val dot = View(c)
    private val popDot = View(c)
    private var now = false

    init {
        val row = LinearLayout(c).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(14), dp(9), dp(14), dp(9)) }
        if (pop != null) {
            popDot.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Theme.white(.6f)) }
            popDot.visibility = if (pop) View.VISIBLE else View.INVISIBLE
            row.addView(popDot, LinearLayout.LayoutParams(dp(6), dp(6)).apply { marginEnd = dp(6) })
        }
        if (num) { n.gravity = Gravity.END; row.addView(n, LinearLayout.LayoutParams(dp(24), -2).apply { marginEnd = dp(14) }) }
        if (art) row.addView(ArtView(c, 8f).apply { set(this@SongRow.item.artwork, 80, 80) }, LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(14) })
        val tx = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        val tl = LinearLayout(c).apply { gravity = Gravity.CENTER_VERTICAL }
        dot.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Theme.TEXT) }
        dot.visibility = View.GONE
        tl.addView(dot, LinearLayout.LayoutParams(dp(7), dp(7)).apply { marginEnd = dp(8) })
        tl.addView(titleLine(title, item), LinearLayout.LayoutParams(0, -2, 1f))
        tx.addView(tl)
        if (subLine && sub.text.isNotEmpty()) tx.addView(sub, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2) })
        row.addView(tx, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(14) })
        row.addView(d)
        addView(row, FrameLayout.LayoutParams(-1, -2))
        background = round(0, 14f)
        songId = item.id; songCatalogId = item.catalogId
    }

    fun markNow(on: Boolean) {
        now = on
        dot.visibility = if (on) View.VISIBLE else View.GONE
        title.typeface = if (on) Theme.bold else Theme.regular
    }

    override fun focusChanged(on: Boolean) {
        shaded(this, round(if (on) Theme.FOCUS_ROW else 0, 14f), Theme.dp(14f), null, ShadowSpec.css(8f, 22f, .25f)).set(on)
        elevation = if (on) Theme.dp(8f) else 0f
        val fg = if (on) Color.BLACK else Theme.TEXT
        val dim = if (on) Theme.black(.55f) else Theme.white(.6f)
        title.setTextColor(fg)
        (dot.background as GradientDrawable).setColor(fg)
        sub.setTextColor(dim); d.setTextColor(dim); n.setTextColor(if (on) Theme.black(.55f) else Theme.white(.5f))
        (popDot.background as? GradientDrawable)?.setColor(if (on) Theme.black(.55f) else Theme.white(.6f))
    }

    companion object {
        private val marked = java.util.WeakHashMap<Screen, Boolean>()

        /** Mark the playing track in every list of a screen (by id and catalogue id), now and on every change. */
        fun markNow(s: Screen) {
            val upd = {
                val np = Playback.item
                val id = np?.id
                val cid = np?.catalogId
                fun walk(v: View) {
                    if (v is SongRow) v.markNow(id != null && (v.songId == id || v.songId == cid || v.songCatalogId == id))
                    if (v is android.view.ViewGroup) for (k in 0 until v.childCount) walk(v.getChildAt(k))
                }
                walk(s.page)
            }
            if (marked.put(s, true) == null) s.off.add(Playback.on(Playback.Ev.ITEM, upd))
            upd()
        }
    }
}

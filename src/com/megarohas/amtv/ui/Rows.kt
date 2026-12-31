package com.megarohas.amtv.ui

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.megarohas.amtv.data.Res
import com.megarohas.amtv.data.t

private fun dp(v: Int) = Theme.dp(v)

/** A song tile: 285×55, art 42, title + artist on a light panel (content: no glass); focus: white, scale 1.04. */
class SongTile(c: Context, x: Res) : FItem(c) {
    private val bg = round(Theme.white(.10f), 15f)
    private val shade = shaded(this, bg, Theme.dp(15f), null, ShadowSpec.css(10f, 26f, .35f))
    private val title = label(x.title, 14.5f, 600, Theme.TEXT)
    private val sub = label(x.s("artistName"), 12f, 500, Theme.white(.70f))

    init {
        val row = LinearLayout(c).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(Theme.dp(6.5f).toInt(), 0, dp(14), 0) }
        row.addView(ArtView(c, 9f).apply { set(x.artwork, 90, 90) }, LinearLayout.LayoutParams(dp(42), dp(42)).apply { marginEnd = dp(12) })
        val tx = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        tx.addView(titleLine(title, x))
        tx.addView(sub, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(1) })
        row.addView(tx, LinearLayout.LayoutParams(0, -2, 1f))
        addView(row, FrameLayout.LayoutParams(dp(285), dp(55)))
        tint = Res.color(x.artwork)
        songId = x.id; songCatalogId = x.catalogId
    }

    override fun focusChanged(on: Boolean) {
        scaleOn(this, on, 1.04f, 180)
        bg.setColor(if (on) Theme.FOCUS_ROW else Theme.white(.10f)); shade.set(on)
        title.setTextColor(if (on) Color.BLACK else Theme.TEXT)
        sub.setTextColor(if (on) Theme.black(.6f) else Theme.white(.70f))
        markExplicit(this, on)
        elevation = if (on) Theme.dp(10f) else 0f
    }
}

/** The explicit mark inside [v] in the colour of its panel's text. */
private fun markExplicit(v: View, on: Boolean) { v.findViewWithTag<android.widget.ImageView>("explicit")?.let { setIconColor(it, if (on) Theme.black(.55f) else Theme.white(.6f)) } }

/** A title with the explicit mark after it when the song is explicit. */
fun titleLine(tv: android.widget.TextView, x: Res, sizeDp: Float = 11f, mark: View? = null): View {
    val explicit = x.s("contentRating") == "explicit"
    if (!explicit && mark == null) return tv
    val l = LinearLayout(tv.context).apply { gravity = Gravity.CENTER_VERTICAL }
    l.addView(tv, LinearLayout.LayoutParams(-2, -2, 1f).apply { width = 0; weight = 0f })
    (tv.layoutParams as LinearLayout.LayoutParams).width = -2
    if (mark != null) l.addView(mark, LinearLayout.LayoutParams(Theme.dp(sizeDp).toInt(), Theme.dp(sizeDp).toInt()).apply { leftMargin = Theme.dp(6) })
    if (explicit) l.addView(icon("explicit", sizeDp, Theme.white(.6f)).apply { tag = "explicit" }, LinearLayout.LayoutParams(Theme.dp(sizeDp).toInt(), Theme.dp(sizeDp).toInt()).apply { leftMargin = Theme.dp(5) })
    return l
}

object Shelves {
    /** A shelf of songs (tv_screens.js songShelf): up to 30 in three rows; OK plays them all from the chosen one. */
    fun songs(title: String?, list0: List<Res>): View? {
        val list = list0.filter { it.hasAttrs }
        if (list.isEmpty()) return null
        val section = LinearLayout(Tv.act).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; setPadding(0, 0, 0, dp(28)) }
        if (!title.isNullOrEmpty()) section.addView(Common.h2(title), LinearLayout.LayoutParams(-1, -2).apply { leftMargin = dp(Theme.SIDE); rightMargin = dp(Theme.SIDE); bottomMargin = dp(11) })
        val rows = arrayOf(ArrayList<View>(), ArrayList(), ArrayList())
        list.take(30).forEachIndexed { i, x ->
            val tile = SongTile(Tv.act, x)
            tile.onOk = { Actions.playSongs(list, i) }
            tile.onHold = { Actions.itemMenu(x) }
            rows[i % 3].add(tile)
        }
        rows.filter { it.isNotEmpty() }.forEachIndexed { i, r ->
            val track = Track(Tv.act, gapDp = 12)
            for (t in r) track.addItem(t, LinearLayout.LayoutParams(-2, -2))
            val row = TrackRow(Tv.act, track, i == 0)
            row.setPadding(0, dp(3), 0, dp(3))
            row.addView(track, FrameLayout.LayoutParams(-2, -2))
            section.addView(row, LinearLayout.LayoutParams(-1, -2))
        }
        return section
    }

    /** Songs in [rows] sliding rows with no side margin (they stand beside another block); the rows, top to bottom. */
    fun songRows(list: List<Res>, rows: Int): List<TrackRow> {
        val lines = List(rows) { ArrayList<View>() }
        list.take(24).forEachIndexed { i, x -> lines[i % rows].add(SongTile(Tv.act, x).apply { onOk = { Actions.playSongs(list, i) }; onHold = { Actions.itemMenu(x) } }) }
        return lines.filter { it.isNotEmpty() }.map { l ->
            val track = Track(Tv.act, padDp = 0, gapDp = 12)
            for (t in l) track.addItem(t, LinearLayout.LayoutParams(-2, -2))
            TrackRow(Tv.act, track, false).apply { setPadding(0, dp(3), 0, dp(3)); addView(track, FrameLayout.LayoutParams(-2, -2)) }
        }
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
            setPadding(dp(Theme.SIDE), dp(12), dp(Theme.SIDE), dp(16))
            chunk.forEachIndexed { i, x -> addView(Common.card(x, w), LinearLayout.LayoutParams(-2, -2).apply { if (i > 0) marginStart = dp(20) }) }
        }
    }
}

/** `.spot` */
class SpotCard(c: Context) : FItem(c) {
    val badge = label("", 12f, 600, Theme.white(.70f))
    val title = label("", 15f, 700, Theme.TEXT)
    val sub = label("", 12.5f, 500, Theme.white(.70f))
    val art = ArtView(c, 16f)
    private val artBox = FrameLayout(c).apply { clipChildren = false }
    /** `.spot .art`: 0 8 22 .3 at rest, 0 14 32 .5 focused (drawn by the art's box). */
    private val shade = shaded(artBox, null, Theme.dp(16f), ShadowSpec.css(8f, 22f, .3f), ShadowSpec.css(20f, 44f, .5f))
    private val lift = Lift(artBox, art, shade, 1.06f)
    private val lb = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }

    init {
        clipChildren = false
        val col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; clipChildren = false }
        lb.addView(badge); lb.addView(title, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(3) }); lb.addView(sub, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2) })
        col.addView(lb, LinearLayout.LayoutParams(dp(300), dp(60)))
        artBox.addView(art, FrameLayout.LayoutParams(-1, -1))
        col.addView(artBox, LinearLayout.LayoutParams(dp(300), Math.round(dp(300) / 1.78f)).apply { topMargin = dp(8) })
        addView(col, FrameLayout.LayoutParams(dp(300), -2))
    }

    fun setBlurb(text: String) {
        val b = label(text, 12f, 500, Color.WHITE, 2)
        Theme.lineHeight(b, 1.35f)
        val rr = Theme.dp(16f)
        b.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0, Theme.black(.8f))).apply {
            cornerRadii = floatArrayOf(0f, 0f, 0f, 0f, rr, rr, rr, rr)       // the art's own bottom corners
        }
        b.setPadding(dp(10), dp(26), dp(10), dp(8))
        artBox.addView(b, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
    }

    override val spinnerHost get() = artBox
    override fun loadingChanged(on: Boolean) { art.alpha = if (on) .45f else 1f }

    override fun focusChanged(on: Boolean) {
        lift.set(on)
        lb.animate().translationY(if (on) -Theme.dp(6f) else 0f).setDuration(if (on) 300 else 220).start()
        elevation = if (on) Theme.dp(8f) else 0f
    }
}

/**
 * A song row (`.item`): number, art, title (+ explicit, and a star when it is one of the album's popular ones) with
 * "artist · album" under it, duration; a hairline between rows. Focus: white, black text. The playing song has moving
 * bars in place of its number and a bold title.
 */
class SongRow(c: Context, val item: Res, i: Int, private val num: Boolean = false, art: Boolean = false, subLine: Boolean = true,
              album: Boolean = false, pop: Boolean? = null, private val ownRow: Boolean = true, keepSub: Boolean = false, compact: Boolean = false) : FRow(c) {
    override val isRow: Boolean get() = ownRow
    private val title = label(item.title, 15f, 500, Theme.TEXT)
    private val sub = label(listOfNotNull(item.s("artistName").ifEmpty { null }, if (album) item.s("albumName").ifEmpty { null } else null).joinToString(" · "), 12f, 500, Theme.white(.68f))
    private val n = label((item.a.optInt("trackNumber", 0).takeIf { it > 0 } ?: (i + 1)).toString(), 13.5f, 500, Theme.white(.55f))
    private val d = label(item.a.optLong("durationInMillis", 0).let { if (it > 0) Res.dur(it) else "" }, 12.5f, 500, Theme.white(.62f)).apply { fontFeatureSettings = "tnum" }
    private val eq = EqBars(c)
    private val star = if (pop == true) icon("favorite", 10f, Theme.white(.75f)) else null
    /** Where the hairline under the row starts (under the title). */
    private val textAt = dp(14) + (if (num) dp(24 + 14) else 0) + (if (art) dp((if (compact) 38 else 44) + 14) else 0)
    private val line = Paint().apply { color = Theme.white(.13f) }
    /** The hairline (not under the last of a list). */
    var ruled = true
    private var now = false
    private var bg: GradientDrawable? = null
    private var shade: Shade? = null

    init {
        val row = LinearLayout(c).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(14), 0, dp(14), 0) }
        setWillNotDraw(false)
        if (num) {
            n.gravity = Gravity.END
            val nb = FrameLayout(c)
            nb.addView(n, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_VERTICAL))
            nb.addView(eq, FrameLayout.LayoutParams(dp(12), dp(11), Gravity.END or Gravity.CENTER_VERTICAL))
            row.addView(nb, LinearLayout.LayoutParams(dp(24), -2).apply { marginEnd = dp(14) })
        }
        if (art) row.addView(ArtView(c, 8f).apply { set(this@SongRow.item.artwork, 80, 80) }, LinearLayout.LayoutParams(dp(if (compact) 38 else 44), dp(if (compact) 38 else 44)).apply { marginEnd = dp(14) })
        val tx = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        val tl = LinearLayout(c).apply { gravity = Gravity.CENTER_VERTICAL }
        eq.visibility = View.GONE
        if (!num) tl.addView(eq, LinearLayout.LayoutParams(dp(12), dp(11)).apply { marginEnd = dp(8) })
        tl.addView(titleLine(title, item, mark = star), LinearLayout.LayoutParams(0, -2, 1f))
        tx.addView(tl)
        // (keepSub: every row as tall as the others, even with nothing under the title — a list of equal rows)
        if (subLine && (sub.text.isNotEmpty() || keepSub)) { if (sub.text.isEmpty()) sub.text = " "; tx.addView(sub, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2) }) }
        row.addView(tx, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(14) })
        row.addView(d)
        addView(row, FrameLayout.LayoutParams(-1, dp(if (compact) 48 else if (art || (subLine && sub.text.isNotBlank())) 60 else 42)))
        songId = item.id; songCatalogId = item.catalogId
    }

    fun markNow(on: Boolean) {
        now = on
        eq.visibility = if (on) View.VISIBLE else View.GONE
        if (num) n.visibility = if (on) View.INVISIBLE else View.VISIBLE
        title.typeface = if (on) Theme.bold else Theme.medium
    }

    override fun onDraw(cv: android.graphics.Canvas) {
        super.onDraw(cv)
        if (ruled && !focused) cv.drawRect(textAt.toFloat(), height - 1f, (width - dp(14)).toFloat(), height.toFloat(), line)
    }

    override fun focusChanged(on: Boolean) {
        if (bg == null) { bg = round(0, 14f); shade = shaded(this, bg, Theme.dp(14f), null, ShadowSpec.css(8f, 22f, .25f)) }
        bg!!.setColor(if (on) Theme.FOCUS_ROW else 0); shade!!.set(on)
        elevation = if (on) Theme.dp(8f) else 0f
        val fg = if (on) Color.BLACK else Theme.TEXT
        val dim = if (on) Theme.black(.6f) else Theme.white(.66f)
        title.setTextColor(fg)
        eq.color = fg
        sub.setTextColor(dim); d.setTextColor(dim); n.setTextColor(if (on) Theme.black(.55f) else Theme.white(.5f))
        markExplicit(this, on)
        star?.let { setIconColor(it, if (on) Theme.black(.7f) else Theme.white(.75f)) }
        invalidate()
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

/** Three bars that move while the music plays (eight steps a second; still a minute after the last key). */
class EqBars(c: Context) : View(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    var color: Int
        get() = p.color
        set(v) { p.color = v; invalidate() }

    override fun onDraw(cv: android.graphics.Canvas) {
        val live = Playback.state == 2 && android.os.SystemClock.uptimeMillis() - Tv.lastKey < 60_000
        val t = android.os.SystemClock.uptimeMillis() / 1000.0
        val bw = width * .2f; val gap = (width - 3 * bw) / 2f
        for (i in 0..2) {
            val f = if (live) (.6 + .2 * Math.sin(2 * Math.PI * HZ[i] * t + i * 2.1) + .2 * Math.sin(2 * Math.PI * HZ[2 - i] * 1.3 * t + i)).toFloat().coerceIn(.18f, 1f) else Eq.REST[i]
            val x = i * (bw + gap)
            cv.drawRoundRect(x, height * (1 - f), x + bw, height.toFloat(), bw / 2, bw / 2, p)
        }
        if (live && isShown) postInvalidateDelayed(125)
    }

    private companion object { val HZ = doubleArrayOf(1.31, .97, 1.73) }
}

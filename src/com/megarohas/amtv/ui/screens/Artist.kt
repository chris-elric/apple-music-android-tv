package com.megarohas.amtv.ui.screens

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import com.megarohas.amtv.data.Api
import com.megarohas.amtv.data.Async
import com.megarohas.amtv.data.Images
import com.megarohas.amtv.data.Prefs
import com.megarohas.amtv.data.Res
import com.megarohas.amtv.data.Session
import com.megarohas.amtv.data.Task
import com.megarohas.amtv.data.t
import com.megarohas.amtv.media.Logos
import com.megarohas.amtv.media.NativeCache
import com.megarohas.amtv.ui.Actions
import com.megarohas.amtv.ui.Btn
import com.megarohas.amtv.ui.Common
import com.megarohas.amtv.ui.FRow
import com.megarohas.amtv.ui.FocusTree
import com.megarohas.amtv.ui.Playback
import com.megarohas.amtv.ui.RowLayout
import com.megarohas.amtv.ui.Screen
import com.megarohas.amtv.ui.SheetView
import com.megarohas.amtv.ui.Shelves
import com.megarohas.amtv.ui.Theme
import com.megarohas.amtv.ui.Timeline
import com.megarohas.amtv.ui.Tv
import com.megarohas.amtv.ui.label
import com.megarohas.amtv.ui.round
import com.megarohas.amtv.ui.scaleOn
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The artist page (tv_screens.js S.artist): a full-screen hero (photo melting into the page, the name or the artist's
 * own logo), the bio, Popular / Shuffle, and the discography in shelves. The motion portrait comes with stage 4.
 */
object Artist {
    private fun dp(v: Int) = Theme.dp(v)

    private class Data(
        val x: Res, val a: JSONObject, val top: List<Res>, val videos: List<Res>, val latest: List<Res>, val full: List<Res>,
        val singles: List<Res>, val comps: List<Res>, val playlists: List<Res>, val similar: List<Res>,
        val path: String, val r: Res,
    )

    private const val VIEWS = "top-songs,top-music-videos,latest-release,full-albums,singles,featured-playlists,similar-artists"

    private fun fetch(x0: Res): Data {
        var x = x0
        if (x.id.startsWith("r.")) {
            val lib = Res.data(Api.get("/v1/me/library/artists/" + x.id, linkedMapOf("include" to "catalog")).await()).first()
            x = lib.rel("catalog").firstOrNull() ?: x
        }
        val path = "/v1/catalog/{sf}/artists/" + x.id
        // music.apple.com's own extras (hero, keyColor…) where logos can sit; a store that refuses one: the earlier set
        val r = try {
            Res.data(Api.get(path, linkedMapOf("views" to VIEWS, "extend" to "artistBio,bornOrFormed,origin,editorialArtwork,editorialVideo," +
                "extendedAssetUrls,hasBiographyContent,hero,keyColor,plainEditorialNotes")).await()).first()
        } catch (e: Throwable) {
            Res.data(Api.get(path, linkedMapOf("views" to VIEWS, "extend" to "editorialArtwork,editorialVideo,artistBio,bornOrFormed,origin")).await()).first()
        }
        // First what the artist's own answer holds (a handful of each): the page shows at once with it; the whole
        // discography and every video follow (rest()) and take their rows' places once they are in.
        val newest = compareByDescending<Res> { it.s("releaseDate") }
        val vid = LinkedHashMap<String, Res>()
        for (v in r.view("top-music-videos")) vid.putIfAbsent(v.id, v)
        val albums = r.view("full-albums")
        val full = albums.filter { !single(it) && !it.a.optBoolean("isCompilation") }.sortedWith(newest)
        val comps = albums.filter { !single(it) && it.a.optBoolean("isCompilation") }.sortedWith(newest)
        return Data(x, r.a, r.view("top-songs"), vid.values.filter { !it.isUploadedVideo }, r.view("latest-release"), full,
            r.view("singles"), comps, r.view("featured-playlists"), r.view("similar-artists"), path, r)
    }

    private fun single(al: Res) = al.a.optBoolean("isSingle") || Regex("- (single|ep)$", RegexOption.IGNORE_CASE).containsMatchIn(al.s("name"))

    /** Every page of [p]: the first, then the next three at once (most discographies end there), then on, page by page. */
    private fun every(p: String, params: Map<String, Any?>, limit: Int): List<Res> {
        val got = ArrayList<Res>()
        val first = try { Api.get(p, LinkedHashMap(params).apply { put("limit", limit) }).await() } catch (e: Throwable) { return got }
        got.addAll(Res.data(first))
        if (first.optString("next").isEmpty()) return got
        var offset = limit
        var guard = 0
        while (guard++ < 3) {
            val batch = (0 until 3).map { k -> Api.get(p, LinkedHashMap(params).apply { put("limit", limit); put("offset", offset + k * limit) }) }
            var full = true
            for (t in batch) {
                val d = try { Res.data(t.await()) } catch (e: Throwable) { emptyList() }
                got.addAll(d)
                if (d.size < limit) full = false
            }
            if (!full) break
            offset += 3 * limit
        }
        return got
    }

    private class Rest(val videos: List<Res>, val full: List<Res>, val singles: List<Res>, val comps: List<Res>)

    /** The whole discography and every video (albums and videos at once), sorted like the first rows. */
    private fun rest(d: Data): Rest {
        val vidsT = Task.run { every("${d.path}/music-videos", emptyMap(), 25) }
        val all = every("${d.path}/albums", emptyMap(), 100)
        val allVideos = try { vidsT.await() } catch (e: Throwable) { emptyList() }
        val newest = compareByDescending<Res> { it.s("releaseDate") }
        val vid = LinkedHashMap<String, Res>()
        for (v in d.r.view("top-music-videos")) vid.putIfAbsent(v.id, v)            // the top ones first
        for (v in allVideos.sortedWith(newest)) vid.putIfAbsent(v.id, v)
        val byId = LinkedHashMap<String, Res>()
        for (al in d.r.view("full-albums") + all) byId.putIfAbsent(al.id, al)
        val albums = byId.values.toList()
        val full = albums.filter { !single(it) && !it.a.optBoolean("isCompilation") }.sortedWith(newest)
        val singles = albums.filter(::single).sortedWith(newest)
        val comps = albums.filter { !single(it) && it.a.optBoolean("isCompilation") }.sortedWith(newest)
        return Rest(vid.values.filter { !it.isUploadedVideo }, full, singles.ifEmpty { d.r.view("singles") }, comps)
    }

    fun artist(s: Screen) {
        val x0 = s.params["item"] as Res
        s.full = true
        s.ghostNav = true
        s.page.setPadding(0, 0, 0, dp(100))                     // `.artist .page { padding-top: 0 }`: the photo from the top
        s.page.clipChildren = false                              // the photo and its scrim run on under the first rows
        s.stay = Theme.screenH.toFloat()                         // what is in view on arrival is reached without sliding
        Common.load(s, { fetch(x0) }) { d ->
            val a = d.a
            val name = a.optString("name").ifEmpty { x0.title }
            a.optJSONObject("artwork")?.let { art -> Res.color(art)?.let { s.tint = it; Tv.tint(it) } }
            val facts = listOfNotNull(a.optJSONArray("genreNames")?.optString(0)?.ifEmpty { null }, a.optString("origin").ifEmpty { null }).joinToString(" · ")
            val factsFull = listOfNotNull(facts.ifEmpty { null }, a.optString("bornOrFormed").ifEmpty { null }).joinToString(" · ")
            val ea = a.optJSONObject("editorialArtwork") ?: JSONObject()
            val heroArt = ea.optJSONObject("superHeroWide") ?: ea.optJSONObject("storeFlowcase") ?: ea.optJSONObject("bannerUber") ?: a.optJSONObject("artwork")
            val hero = Hero(Tv.act, name, facts)
            hero.image.load(heroArt)
            val apiLogo = findLogo(a, 0)
            Timeline.add("artista $name: logotipo en la API " + (apiLogo?.let { "sí (${it.first})" } ?: "no") +
                ", video " + (a.optJSONObject("editorialVideo")?.let { "sí (" + it.keys().asSequence().joinToString(",") + ")" } ?: "no viene en la respuesta"))
            if (Prefs.bool("artistLogo")) logo(s, d.x.id, name, apiLogo?.second, hero)
            // Animated thumbnails: the artist's motion portrait (from the API, else the public page)
            if (Prefs.bool("motionUi")) {
                com.megarohas.amtv.ui.Motion.find(Res(org.json.JSONObject().put("id", d.x.id).put("type", "artists").put("attributes", a)), true).map { u ->
                    u ?: com.megarohas.amtv.ui.Motion.motionFromHtml(page("https://music.apple.com/" + Session.storefront + "/artist/" + d.x.id))
                }.then { url ->
                    Timeline.add("artista $name: " + if (url != null) "video encontrado, arranca" else "sin video animado")
                    if (url == null || s.closed) return@then
                    val mv = com.megarohas.amtv.ui.MotionView(Tv.act, 0f, .3f)
                    hero.media.addView(mv, FrameLayout.LayoutParams(-1, -1))
                    mv.colourOnce { hex -> if (!s.closed) { s.tint = hex; if (Tv.active() === s) Tv.tint(hex) } }
                    mv.play(url, "artist")
                    s.off.add { mv.stop() }
                }
            }

            val bio = Res.plain(a.optString("artistBio").ifEmpty { Res.fullNotes(a) }).trim()
            val views = ArrayList<View?>()
            views.add(hero)
            val openBio = { SheetView.open(name, factsFull, bio, a.optJSONObject("artwork")) }
            val acts = RowLayout(Tv.act).apply { clipChildren = false; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(Theme.SIDE), 0, dp(Theme.SIDE), dp(22)) }
            fun act(b: Btn, run: () -> Unit) { b.onOk = run; acts.addView(b, LinearLayout.LayoutParams(-2, -2).apply { if (acts.childCount > 0) marginStart = dp(11) }) }
            if (d.top.isNotEmpty()) {
                act(Btn(Tv.act, "play", t("Слушать"), true)) { Playback.shuffle = 0; Actions.playSongs(d.top, 0) }
                act(Btn(Tv.act, "shuffle", t("Перемешать"), false)) { Playback.shuffle = 1; Actions.playSongs(d.top.shuffled(), 0) }
            }
            if (d.x.id.matches(Regex("\\d+"))) {
                var liked = false
                val fav = Btn(Tv.act, "favorite0", "", false).apply { contentDescription = t("Избранное") }
                act(fav) {
                    val on = !liked
                    Actions.setFavorite(d.x.id, on, "artists").then { liked = on; fav.setLabel("", if (on) "favorite" else "favorite0"); Tv.toast(if (on) t("Добавлено в избранное") else t("Убрано из избранного")) }
                        .catch { e -> Tv.toast(t("Не получилось: ") + Res.plain(e.toString())) }
                }
                Actions.isFavorite(d.x.id, "artists").then { on -> liked = on; if (on) fav.setLabel("", "favorite") }
            }
            act(Btn(Tv.act, "more", "", false).apply { contentDescription = t("Ещё") }) {
                Tv.menu(name, listOfNotNull(
                    Tv.MenuItem(t("Создать станцию")) { Actions.play(Res(JSONObject().put("type", "stations").put("id", "ra." + d.x.id))) },
                    if (bio.isNotEmpty()) Tv.MenuItem(t("Об артисте")) { openBio() } else null,
                ))
            }
            views.add(acts)
            val latest = d.latest.firstOrNull()
            if (latest != null && d.top.isNotEmpty()) views.add(first(latest, d.top)) else {
                views.add(Common.shelf(t("Последний релиз"), d.latest, 160))
                views.add(Shelves.songs(t("Популярные песни"), d.top))
            }
            // the discography's rows sit in holders: once the whole of it is in, each takes its holder's place
            fun holder(v: View?) = FrameLayout(Tv.act).apply { clipChildren = false; clipToPadding = false; if (v != null) addView(v, FrameLayout.LayoutParams(-1, -2)) }
            val hVid = holder(Common.shelf(t("Клипы"), d.videos, 220, 124))
            views.add(hVid)
            val hFull = holder(Common.shelf(t("Альбомы"), d.full))
            val hSing = holder(Common.shelf(t("Синглы и EP"), d.singles))
            val hComp = holder(Common.shelf(t("Сборники"), d.comps))
            views.add(hFull); views.add(hSing); views.add(hComp)
            val t0 = android.os.SystemClock.uptimeMillis()
            Task.run { rest(d) }.then { all ->
                if (s.closed) return@then
                // a row being looked at is changed once focus has left it (its cards would move under the cursor)
                fun swap(h: FrameLayout, make: () -> View?, tries: Int = 0) {
                    if (s.closed) return
                    if (Tv.cur != null && FocusTree.contains(h, Tv.cur as? View) && tries < 120) { h.postDelayed({ swap(h, make, tries + 1) }, 500); return }
                    val v = make()
                    h.removeAllViews()
                    if (v != null) h.addView(v, FrameLayout.LayoutParams(-1, -2))
                }
                if (all.videos.size > d.videos.size) swap(hVid, { Common.shelf(t("Клипы"), all.videos, 220, 124) })
                if (all.full.size > d.full.size) swap(hFull, { Common.shelf(t("Альбомы"), all.full) })
                if (all.singles.size > d.singles.size) swap(hSing, { Common.shelf(t("Синглы и EP"), all.singles) })
                if (all.comps.size > d.comps.size) swap(hComp, { Common.shelf(t("Сборники"), all.comps) })
                Timeline.add("artista $name: discografía completa en ${android.os.SystemClock.uptimeMillis() - t0} ms (${all.full.size} álbumes, ${all.singles.size} sencillos, ${all.videos.size} videos)")
            }
            views.add(Common.shelf(t("Плейлисты"), d.playlists))
            views.add(Common.shelf(t("Похожие артисты"), d.similar, 110, round = true, centred = true))
            if (bio.isNotEmpty()) {
                views.add(Common.h2(t("Об артисте")).apply { setPadding(dp(Theme.SIDE), 0, dp(Theme.SIDE), dp(12)) })
                views.add(FrameLayout(Tv.act).apply { clipChildren = false; setPadding(dp(Theme.SIDE), 0, dp(Theme.SIDE), 0); addView(Panel(bio).apply { onOk = openBio }, FrameLayout.LayoutParams(-1, -2)) })
            }
            views
        }
    }

    /** The newest release beside the most played songs: two blocks, stepped over as one with ↑ and ↓. */
    private fun first(latest: Res, top: List<Res>): View {
        val row = LinearLayout(Tv.act).apply { clipChildren = false; setPadding(dp(Theme.SIDE), 0, 0, dp(28)) }
        val left = LinearLayout(Tv.act).apply { orientation = LinearLayout.VERTICAL; clipChildren = false }
        val card = LatestCard(latest)
        left.addView(Common.h2(t("Последний релиз")), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(11) })
        left.addView(card, LinearLayout.LayoutParams(-1, dp(116)).apply { topMargin = dp(3) })
        row.addView(left, LinearLayout.LayoutParams(dp(260), -2))
        val right = LinearLayout(Tv.act).apply { orientation = LinearLayout.VERTICAL; clipChildren = false }
        right.addView(Common.h2(t("Популярные песни")), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(11) })
        val rows = Shelves.songRows(top, 2)
        for (r in rows) right.addView(r, LinearLayout.LayoutParams(-1, -2))
        // a song slid past the block's own left edge is gone, not over the release
        right.clipBounds = android.graphics.Rect(-dp(10), -100_000, 100_000, 100_000)
        row.addView(right, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(30) })
        // (from their tracks: nothing here is on screen yet)
        fun tiles(k: Int) = (0 until rows[k].track.childCount).map { rows[k].track.getChildAt(it) as com.megarohas.amtv.ui.FItem }
        var last = tiles(0).first()
        card.onKey = { k -> when (k) { "right" -> { Tv.focus(last); true }; "down" -> { Tv.moveFrom(rows.last(), 1); true }; else -> false } }
        for (i in rows.indices) for ((j, x) in tiles(i).withIndex()) {
            x.onFocusIn = { last = x }
            x.onKey = { k -> if (k == "left" && j == 0) { Tv.focus(card); true } else if (k == "up" && i == 0) { Tv.moveFrom(card, -1); true } else false }
        }
        return row
    }

    /** The newest release: cover, name, kind and year, how many songs, on a light panel. Focus: white. */
    private class LatestCard(x: Res) : FRow(Tv.act) {
        private val bg = round(Theme.white(.12f), 18f)
        private val shade = com.megarohas.amtv.ui.shaded(this, bg, Theme.dp(18f), null, com.megarohas.amtv.ui.ShadowSpec.css(12f, 32f, .4f))
        private val name = label(x.title, 16.5f, 700, Theme.TEXT, 2).apply { ellipsize = TextUtils.TruncateAt.END }
        private val sub = label(listOf(when { single(x) && x.title.endsWith("EP", true) -> "EP"; single(x) -> t("Сингл"); else -> t("Альбом") }, x.s("releaseDate").take(4)).filter { it.isNotEmpty() }.joinToString(" · "), 12.5f, 500, Theme.white(.72f))
        private val n = x.a.optInt("trackCount").let { c -> label(if (c > 1) c.toString() + t(" песен") else "", 12.5f, 500, Theme.white(.72f)) }
        init {
            val row = LinearLayout(Tv.act).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12), 0, dp(14), 0) }
            row.addView(com.megarohas.amtv.ui.ArtView(Tv.act, 12f).apply { set(x.artwork, 184, 184) }, LinearLayout.LayoutParams(dp(92), dp(92)).apply { marginEnd = dp(14) })
            val tx = LinearLayout(Tv.act).apply { orientation = LinearLayout.VERTICAL }
            tx.addView(name); tx.addView(sub, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
            if (n.text.isNotEmpty()) tx.addView(n, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2) })
            row.addView(tx, LinearLayout.LayoutParams(0, -2, 1f))
            addView(row, FrameLayout.LayoutParams(-1, -1))
            tint = Res.color(x.artwork)
            onOk = { Actions.activate(x) }
            onHold = { Actions.itemMenu(x) }
        }
        override fun focusChanged(on: Boolean) {
            scaleOn(this, on, 1.04f, 180)
            bg.setColor(if (on) Theme.FOCUS_ROW else Theme.white(.12f)); shade.set(on)
            name.setTextColor(if (on) Color.BLACK else Theme.TEXT)
            for (v in arrayOf(sub, n)) v.setTextColor(if (on) Theme.black(.6f) else Theme.white(.72f))
            elevation = if (on) Theme.dp(8f) else 0f
        }
    }

    /** A few lines of the biography on a light panel; OK opens it whole. */
    private class Panel(text: String) : FRow(Tv.act) {
        private val bg = round(Theme.white(.10f), 18f)
        private val shade = com.megarohas.amtv.ui.shaded(this, bg, Theme.dp(18f), null, com.megarohas.amtv.ui.ShadowSpec.css(12f, 32f, .4f))
        private val tv = label(text.replace(Regex("\\s+"), " "), 14f, 500, Theme.white(.86f), 4).apply { Theme.lineHeight(this, 1.45f); ellipsize = TextUtils.TruncateAt.END; setPadding(dp(20), dp(16), dp(20), dp(16)) }
        init { addView(tv, FrameLayout.LayoutParams(-1, -2)) }
        override fun focusChanged(on: Boolean) {
            scaleOn(this, on, 1.015f, 180)
            bg.setColor(if (on) Theme.FOCUS_ROW else Theme.white(.10f)); shade.set(on)
            tv.setTextColor(if (on) Color.BLACK else Theme.white(.86f))
        }
    }

    // ---------------------------------------------------------------- the hero

    /**
     * The photo fills the screen and melts into the page from the middle down (its box here is [TALL] tall: the first
     * rows stand on the photo's lower part); a scrim at the lower left keeps the name readable; the name (58, heavy) or
     * the artist's own logo (≤ 56% wide, ≤ 120 tall) and the facts line sit at the box's bottom left.
     */
    private const val TALL = 306
    private class Hero(c: Context, name: String, facts: String) : FrameLayout(c) {
        val image = HeroImage(c)
        /** The photo (and the motion portrait over it), melting into the page. */
        val media: FrameLayout = object : FrameLayout(c), com.megarohas.amtv.ui.GlassMask {
            private val mask = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
            override fun glassMask(c: Canvas, w: Int, h: Int) { c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), mask) }
            init { setLayerType(LAYER_TYPE_HARDWARE, null) }
            override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
                // whole to 42%, .72 at 58%, .3 at 72%, .06 at 86%, gone at 98%, with eased points between them so the
                // photo melts into the page without visible steps
                val key = floatArrayOf(0f, .42f, .58f, .72f, .86f, .98f)
                val av = floatArrayOf(1f, 1f, .72f, .30f, .06f, 0f)
                val ps = ArrayList<Float>(); val cs = ArrayList<Int>()
                for (k in 0 until key.size - 1) {
                    val steps = if (k == 0) 1 else 8
                    for (j in 0 until steps) {
                        val f = j / steps.toFloat()
                        val e = f * f * (3 - 2 * f)
                        ps.add(key[k] + (key[k + 1] - key[k]) * f)
                        cs.add(Color.argb((255 * (av[k] + (av[k + 1] - av[k]) * e)).roundToInt(), 0, 0, 0))
                    }
                }
                ps.add(.98f); cs.add(Color.TRANSPARENT); ps.add(1f); cs.add(Color.TRANSPARENT)
                mask.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), cs.toIntArray(), ps.toFloatArray(), Shader.TileMode.CLAMP)
            }
            override fun dispatchDraw(cv: Canvas) {
                super.dispatchDraw(cv)
                cv.drawRect(0f, 0f, width.toFloat(), height.toFloat(), mask)
            }
        }
        val nameBox = FrameLayout(c)
        val nameView = label(name, 58f, 700, Color.WHITE, 2).apply {
            letterSpacing = -1f / 58f
            Theme.lineHeight(this, 1.04f)
            ellipsize = TextUtils.TruncateAt.END
            setShadowLayer(Theme.dp(18f), 0f, Theme.dp(2f), Theme.black(.45f))
        }

        init {
            clipChildren = false
            media.addView(image, LayoutParams(-1, -1))
            addView(media, LayoutParams(-1, Theme.screenH))
            val scrim = Scrim(c)
            addView(scrim, LayoutParams(-1, Theme.screenH))
            // the photo and its darkening are what the buttons' glass shows (the scene), not a second drawing of all
            com.megarohas.amtv.ui.Glass.scene(media); com.megarohas.amtv.ui.Glass.scene(scrim)
            val tx = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
            nameBox.addView(nameView, LayoutParams(-1, -2, Gravity.BOTTOM or Gravity.START))
            tx.addView(nameBox, LinearLayout.LayoutParams(-1, -2))
            if (facts.isNotEmpty()) tx.addView(label(facts, 14.5f, 500, Theme.white(.92f)).apply {
                setShadowLayer(Theme.dp(10f), 0f, Theme.dp(1f), Theme.black(.4f))
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
            // the name (or logo) and the facts line up with the bio, its pill and the buttons under them (48)
            addView(tx, LayoutParams(-1, -2, Gravity.BOTTOM).apply { leftMargin = dp(Theme.SIDE); rightMargin = dp(Theme.SIDE); bottomMargin = dp(16) })
            layoutParams = LinearLayout.LayoutParams(-1, dp(TALL))
        }

        override fun onMeasure(w: Int, h: Int) = super.onMeasure(w, MeasureSpec.makeMeasureSpec(dp(TALL), MeasureSpec.EXACTLY))

        /** The artist's lettering instead of the name: fades in over .5 s. */
        fun showLogo(b: Bitmap) {
            val iv = ImageView(context).apply {
                setImageBitmap(b)
                adjustViewBounds = true
                scaleType = ImageView.ScaleType.FIT_START
                maxWidth = (resources.displayMetrics.widthPixels * .56f).roundToInt()
                maxHeight = dp(120)
                alpha = 0f
                contentDescription = nameView.text
            }
            nameBox.addView(iv, LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START))
            iv.animate().alpha(1f).setDuration(500).start()
            nameView.animate().alpha(0f).setDuration(300).withEndAction { nameView.visibility = View.GONE }.start()
        }
    }

    /** The photo: cover-cropped around a point, masked to fade into the page, entering with a slow settle. */
    private class HeroImage(c: Context) : View(c) {
        private var bmp: Bitmap? = null
        private var focusY = .3f
        private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        private val mask = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
        private val m = Matrix()
        private var scaleIn = 1f

        fun load(art: JSONObject?) {
            val url0 = art?.optString("url").orEmpty()
            if (url0.isEmpty()) return
            val sw = resources.displayMetrics.widthPixels
            val W = min(2400, sw)
            val aw = art!!.optInt("width"); val ah = art.optInt("height")
            val ratio = if (aw > 0 && ah > 0) aw.toFloat() / ah else 1f
            val wide = ratio > 1.3f
            val w = min(W, if (aw > 0) aw else W)
            val h = if (wide) (w / ratio).roundToInt() else w
            focusY = if (wide) .3f else .22f
            val url = url0.replace("{w}", w.toString()).replace("{h}", h.toString()).replace("{c}", if (wide) "sr" else "bb").replace("{f}", "jpg")
            Images.load(url).then { b -> set(b) }
        }

        private fun set(b: Bitmap) {
            bmp = b
            alpha = 0f
            animate().alpha(1f).setDuration(700).start()
            android.animation.ValueAnimator.ofFloat(1.06f, 1f).apply {
                duration = 2400
                interpolator = DecelerateInterpolator(1.6f)
                addUpdateListener { scaleIn = it.animatedValue as Float; invalidate() }
                start()
            }
        }

        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
            mask.shader = LinearGradient(0f, 0f, 0f, h.toFloat(),
                intArrayOf(Color.BLACK, Color.BLACK, Color.argb(128, 0, 0, 0), Color.argb(31, 0, 0, 0), Color.TRANSPARENT, Color.TRANSPARENT),
                floatArrayOf(0f, .46f, .70f, .86f, .96f, 1f), Shader.TileMode.CLAMP)
        }

        override fun onDraw(cv: Canvas) {
            val b = bmp ?: return
            val W = width.toFloat(); val H = height.toFloat()
            if (W <= 0 || H <= 0) return
            val sc = max(W / b.width, H / b.height) * scaleIn
            val dw = b.width * sc; val dh = b.height * sc
            m.reset()
            m.postScale(sc, sc)
            m.postTranslate((W - dw) / 2f, (H - dh) * focusY)
            cv.drawBitmap(b, m, paint)
        }
    }

    /** The shade behind the name, the buttons and the first rows: an ellipse from the lower left, over the photo only. */
    private class Scrim(c: Context) : View(c) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
        private val box = RectF()
        init { setWillNotDraw(false) }
        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
            box.set(0f, 0f, w.toFloat(), h.toFloat())
            val cx = w * .06f; val cy = h * .62f
            val rx = max(1f, w * .68f); val ry = max(1f, h * .62f)
            // an ellipse: a circle of radius rx, squashed vertically about its centre; eased stops (no rings)
            val n = 12
            val cols = IntArray(n + 1) { i -> val f = i / n.toFloat(); val e = (1 - f) * (1 - f) * (3 - 2 * (1 - f)); Theme.black(.46f * e) }
            val pos = FloatArray(n + 1) { it / n.toFloat() }
            p.shader = RadialGradient(cx, cy, rx, cols, pos, Shader.TileMode.CLAMP).apply {
                setLocalMatrix(android.graphics.Matrix().apply { setScale(1f, ry / rx, cx, cy) })
            }
        }
        override fun onDraw(cv: Canvas) = cv.drawRect(box, p)
    }

    // ---------------------------------------------------------------- the logo

    /** An artwork under a logo-named key (logo / wordmark / nameart / typography), at any depth ≤ 5: (key, art). */
    private fun findLogo(o: Any?, depth: Int): Pair<String, JSONObject>? {
        if (depth > 5) return null
        val kv: List<Pair<String, Any?>> = when (o) {
            is JSONObject -> o.keys().asSequence().map { it to o.opt(it) }.toList()
            is JSONArray -> (0 until o.length()).map { it.toString() to o.opt(it) }
            else -> return null
        }
        val re = Regex("logo|wordmark|nameart|typography", RegexOption.IGNORE_CASE)
        for ((k, v) in kv) if (re.containsMatchIn(k) && v is JSONObject && v.optString("url").isNotEmpty()) return k to v
        for ((_, v) in kv) if (v is JSONObject || v is JSONArray) findLogo(v, depth + 1)?.let { return it }
        return null
    }

    /** Apple's template up to 2400 wide (height by ratio, else 0.4×), with the crop code and format given. */
    private fun logoUrl(art: JSONObject, c: String, f: String): String? {
        val u = art.optString("url")
        if (u.isEmpty()) return null
        val aw = art.optInt("width"); val ah = art.optInt("height")
        val w = min(if (aw > 0) aw else 2400, 2400)
        val h = if (aw > 0 && ah > 0) (w.toFloat() * ah / aw).roundToInt() else (w * .4f).roundToInt()
        return u.replace("{w}", w.toString()).replace("{h}", h.toString()).replace("{c}", c).replace("{f}", f)
    }

    /** The public artist page's header data (artistLogo / *Logo* objects): the first mzstatic url with its size. */
    private fun logoFromPage(html0: String): JSONObject? {
        if (html0.isEmpty()) return null
        var html = html0
        if (!html.contains("\"artistLogo") && html.contains("&quot;artistLogo")) html = html.replace("&quot;", "\"")
        val re = Regex("\"(?:artistLogo|musicContentColorLogoTrimmed|[A-Za-z]*[Ll]ogo[A-Za-z]*)\"\\s*:\\s*\\{")
        for (m in re.findAll(html)) {
            val chunk = html.substring(m.range.first, min(html.length, m.range.first + 1500))
            val u = Regex("\"url\"\\s*:\\s*\"([^\"]+)\"").find(chunk) ?: continue
            val url = u.groupValues[1].replace(Regex("\\\\u002F", RegexOption.IGNORE_CASE), "/").replace("\\/", "/")
            if (!Regex("^https://[a-z0-9.-]*mzstatic\\.com/").containsMatchIn(url)) continue
            val w = Regex("\"width\"\\s*:\\s*(\\d+)").find(chunk)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            val h = Regex("\"height\"\\s*:\\s*(\\d+)").find(chunk)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            return JSONObject().put("url", url).put("width", w).put("height", h)
        }
        return null
    }

    /** What the page said, per artist: a logo for 3 days, "none" for 1 day. Unknown → null; none → empty object. */
    private fun memo(id: String): JSONObject? {
        val raw = Prefs.raw().getString("logo3.$id", null) ?: return null
        return try {
            val v = JSONObject(raw)
            val u = v.optJSONObject("u")
            if (System.currentTimeMillis() - v.optLong("t") > (if (u != null) 3 else 1) * 86_400_000L) null else (u ?: JSONObject())
        } catch (e: Exception) { null }
    }

    private fun remember(id: String, art: JSONObject?) {
        Prefs.raw().edit().putString("logo3.$id", JSONObject().put("u", art ?: JSONObject.NULL).put("t", System.currentTimeMillis()).toString()).apply()
    }

    private fun page(url: String): String {
        var c: HttpURLConnection? = null
        return try {
            c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 5000
            c.readTimeout = 8000
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 12; Smart TV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Safari/537.36")
            if (c.responseCode >= 400) "" else c.inputStream.use { String(NativeCache.readCapped(it, 12L shl 20)) }
        } catch (e: Exception) { "" } finally { c?.disconnect() }
    }

    /** Settings → Artist logo: from the API, else remembered, else the public page; cleaned by Logos; shown instead of the name. */
    private fun logo(s: Screen, id: String, name: String, apiArt: JSONObject?, hero: Hero) {
        val logos = Logos.shared ?: return
        Task.run {
            var art = apiArt
            var from = "API"
            if (art == null) {
                val known = memo(id)
                if (known != null) { art = known.takeIf { it.has("url") }; from = "memoria" }
                else {
                    val html = page("https://music.apple.com/" + Session.storefront + "/artist/" + id)
                    Timeline.add("artista $name: página pública " + if (html.isNotEmpty()) "${html.length / 1024} KB" else "sin respuesta")
                    art = logoFromPage(html)
                    from = "página pública"
                    if (html.isNotEmpty()) remember(id, art)
                }
            }
            Pair(art, from)
        }.then { (art, from) ->
            if (art == null) { Timeline.add("artista $name: sin logotipo ($from)"); return@then }
            val tries = triesFor(art)
            logos.request(art.optString("url"), tries) { r ->
                val src = r.optString("src").takeIf { !r.isNull("src") && it.isNotEmpty() }
                Timeline.add("artista $name: logotipo de $from " + if (src != null) "mostrado (${r.optString("note")})" else "no mostrado: ${r.optString("note")}")
                if (src == null) return@request
                val f = logos.file(src)
                val bmp = try {
                    if (f != null) BitmapFactory.decodeFile(f.path)
                    else NativeCache.get(src, 16L shl 20).let { BitmapFactory.decodeByteArray(it, 0, it.size) }
                } catch (e: Exception) { null } ?: return@request
                Async.main { if (!s.closed) hero.showLogo(bmp) }
            }
        }
    }

    /** Developer bench: the public page's logo through the same steps, and the page's motion portrait. */
    internal fun debugLogo(id: String, store: String, done: (String) -> Unit) {
        val logos = Logos.shared ?: return done("sin Logos")
        Task.run { page("https://music.apple.com/$store/artist/$id") }.then { html ->
            val art = logoFromPage(html)
            val motion = com.megarohas.amtv.ui.Motion.motionFromHtml(html)
            val head = "página ${html.length / 1024} KB · logotipo " + (art?.optString("url")?.takeLast(60) ?: "no") + " · video " + (motion?.takeLast(50) ?: "no")
            if (art == null) { done(head); return@then }
            logos.request(art.optString("url"), triesFor(art)) { r ->
                val src = r.optString("src").takeIf { !r.isNull("src") && it.isNotEmpty() }
                val bmp = src?.let { sr -> try { logos.file(sr)?.let { BitmapFactory.decodeFile(it.path) } ?: NativeCache.get(sr, 16L shl 20).let { BitmapFactory.decodeByteArray(it, 0, it.size) } } catch (e: Exception) { null } }
                done(head + " → " + (if (src != null) "mostrado" else "NO mostrado") + " · imagen " + (bmp?.let { "${it.width}x${it.height}" } ?: "ninguna") + " · " + r.optString("note"))
            }
        }
    }

    /** Developer bench: an artist's motion portrait from the public page. */
    internal fun debugMotion(id: String, store: String, kind: String = "artist"): Task<String?> =
        Task.run { com.megarohas.amtv.ui.Motion.motionFromHtml(page("https://music.apple.com/$store/$kind/$id")) }

    private fun triesFor(art: JSONObject): JSONArray {
            val tries = JSONArray()
            fun add(label: String, url: String?) {
                if (url == null) return
                for (i in 0 until tries.length()) if (tries.getJSONObject(i).optString("url") == url) return
                tries.put(JSONObject().put("label", label).put("url", url))
            }
            val base = logoUrl(art, "bb", "png")
            val seg = Regex("^(.*/)(\\d+)x(\\d+)[^/]*$").find(base ?: "")
            if (seg != null) {
                val (dir, w, h) = seg.destructured
                add("png", "$dir${w}x$h.png"); add("bb.png", "$dir${w}x${h}bb.png"); add("bb.webp", "$dir${w}x${h}bb.webp")
            } else add("png", base)
            Regex("^https://is\\d-ssl\\.mzstatic\\.com/image/thumb/(.+)/[^/]+$", RegexOption.IGNORE_CASE).find(art.optString("url"))?.let {
                add("original-us", "https://a5.mzstatic.com/us/r1000/0/" + it.groupValues[1])
                add("original", "https://a1.mzstatic.com/r1000/0/" + it.groupValues[1])
            }
            return tries
    }

    fun register() {
        Tv.builders["artist"] = ::artist
    }
}

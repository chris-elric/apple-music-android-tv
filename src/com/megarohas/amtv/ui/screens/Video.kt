package com.megarohas.amtv.ui.screens

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import com.megarohas.amtv.data.Task
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.megarohas.amtv.data.Async
import com.megarohas.amtv.data.Images
import com.megarohas.amtv.data.Prefs
import com.megarohas.amtv.data.Res
import com.megarohas.amtv.data.Session
import com.megarohas.amtv.data.t
import com.megarohas.amtv.ui.BusySpinner
import com.megarohas.amtv.ui.Btn
import com.megarohas.amtv.ui.FRow
import com.megarohas.amtv.ui.Overlays
import com.megarohas.amtv.ui.Playback
import com.megarohas.amtv.ui.RowLayout
import com.megarohas.amtv.ui.Screen
import com.megarohas.amtv.ui.Theme
import com.megarohas.amtv.ui.Tv
import com.megarohas.amtv.ui.label
import com.megarohas.amtv.ui.round
import org.json.JSONObject
import kotlin.math.roundToInt

/**
 * Music videos (tv_player.js nativeVideo + videoShell): the built-in Media3 player draws on the surface under the
 * interface; this screen is the frame around it — bars around the picture (black, grey, white or the blurred cover),
 * the poster and a spinner until the first frame, subtitles in the chosen style, and controls that fade after 5 s.
 * Opened from the Now Playing switch, closing it brings the song back where it was.
 */
object Video {
    private fun dp(v: Int) = Theme.dp(v)

    /** The video screen open now: the player's events go to it. */
    var current: ((JSONObject) -> Unit)? = null
        private set

    // ---------------------------------------------------------------- subtitle style (shared with Settings)

    object SubStyle {
        class St(var font: String = "sf", var size: Int = 30, var weight: Int = 500, var color: String = "#FFFFFF",
                 var bg: String = "rgba(0,0,0,0.55)", var edge: String = "shadow", var pos: String = "bottom")

        val FONTS = listOf("sf" to "SF Pro Display", "sans" to "Roboto", "condensed" to "Узкий", "serif" to "С засечками", "mono" to "Моноширинный",
            "casual" to "Непринуждённый", "cursive" to "Рукописный", "custom" to "Свой шрифт")
        val SIZES = listOf(22, 26, 30, 34, 40, 48)
        val COLORS = listOf("Белый" to "#FFFFFF", "Жёлтый" to "#FFE600", "Голубой" to "#7FE7FF", "Мятный" to "#8CF5C0", "Розовый" to "#FF8FA3")
        val BGS = listOf("Нет" to "transparent", "Лёгкий" to "rgba(0,0,0,0.35)", "Средний" to "rgba(0,0,0,0.55)", "Плотный" to "rgba(0,0,0,0.8)", "Стекло" to "glass")
        val EDGES = listOf("Тень" to "shadow", "Контур" to "outline", "Приподнятый" to "raised", "Нет" to "none")
        private val listeners = ArrayList<() -> Unit>()

        fun get(): St {
            val st = St()
            try {
                val o = JSONObject(Prefs.raw().getString("substyle", "{}") ?: "{}")
                st.font = o.optString("font", st.font); st.size = o.optInt("size", st.size); st.weight = o.optInt("weight", st.weight)
                st.color = o.optString("color", st.color); st.bg = o.optString("bg", st.bg); st.edge = o.optString("edge", st.edge); st.pos = o.optString("pos", st.pos)
            } catch (e: Exception) {}
            if (FONTS.none { it.first == st.font }) st.font = "sf"
            return st
        }

        fun set(edit: (St) -> Unit) {
            val st = get(); edit(st)
            Prefs.raw().edit().putString("substyle", JSONObject().put("font", st.font).put("size", st.size).put("weight", st.weight).put("color", st.color)
                .put("bg", st.bg).put("edge", st.edge).put("pos", st.pos).toString()).apply()
            listeners.toList().forEach { it() }
        }

        fun reset() { Prefs.raw().edit().remove("substyle").apply(); listeners.toList().forEach { it() } }
        fun listen(fn: () -> Unit): () -> Unit { listeners.add(fn); return { listeners.remove(fn) } }

        private fun fontName(st: St) = if (st.font == "custom") Prefs.str("subfont").ifEmpty { t("Свой шрифт") } else t(FONTS.first { it.first == st.font }.second)
        fun summary(st: St = get()): String =
            fontName(st) + " · " + st.size + " px · " + t((EDGES.firstOrNull { it.second == st.edge } ?: EDGES[0]).first) + " · " + if (st.pos == "top") t("Сверху") else t("Снизу")

        private fun typeface(st: St): Typeface {
            val style = if (st.weight >= 700) Typeface.BOLD else Typeface.NORMAL
            return when (st.font) {
                "sf" -> Theme.weight(st.weight)
                "sans" -> Typeface.create("sans-serif", style)
                "condensed" -> Typeface.create("sans-serif-condensed", style)
                "serif" -> Typeface.create(Typeface.SERIF, style)
                "mono" -> Typeface.create(Typeface.MONOSPACE, style)
                "casual" -> Typeface.create("casual", style)
                "cursive" -> Typeface.create("cursive", style)
                else -> Prefs.str("subfont").trim().let { if (it.isEmpty()) Theme.weight(st.weight) else Typeface.create(it, style) }
            }
        }

        private fun color(css: String): Int {
            if (css == "transparent") return 0
            Regex("rgba\\((\\d+),(\\d+),(\\d+),([\\d.]+)\\)").find(css.replace(" ", ""))?.let { m ->
                val (r, g, b, a) = m.destructured
                return Color.argb((a.toFloat() * 255).roundToInt(), r.toInt(), g.toInt(), b.toInt())
            }
            return try { Color.parseColor(css) } catch (e: Exception) { Color.WHITE }
        }

        /** Styles a subtitle line. */
        fun apply(tv: SubText, st: St = get()) {
            tv.typeface = typeface(st)
            tv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Theme.dp(st.size.toFloat()))
            tv.setTextColor(color(st.color))
            val glass = st.bg == "glass"
            tv.background = if (st.bg == "transparent") null else round(if (glass) Theme.rgba(40, 40, 46, .45f) else color(st.bg), 10f)
            tv.edge = st.edge
            when (st.edge) {
                "shadow" -> tv.setShadowLayer(Theme.dp(10f), 0f, Theme.dp(2f), Theme.black(.9f))
                "raised" -> tv.setShadowLayer(0.01f, Theme.dp(2f), Theme.dp(2f), Theme.black(.8f))
                else -> tv.setShadowLayer(0f, 0f, 0f, 0)
            }
        }

        /** The style menu: each choice applies at once (a sample line shows it) and comes back to this menu. */
        fun menu() {
            val st = get()
            val L = mapOf("font" to t("Шрифт"), "size" to t("Размер"), "weight" to t("Начертание"), "color" to t("Цвет текста"),
                "bg" to t("Фон"), "edge" to t("Края"), "pos" to t("Положение"))
            fun pick(title: String, opts: List<Pair<String, Any>>, cur: Any, set: (St, Any) -> Unit) =
                Tv.menu(title, opts.map { (lb, v) -> Tv.MenuItem(lb, cur == v) { SubStyle.set { s -> set(s, v) }; menu() } })
            preview(true)
            Tv.menu(t("Стиль субтитров"), listOf(
                Tv.MenuItem(L["font"] + ": " + fontName(st)) {
                    pick(L["font"]!!, FONTS.map { (id, n) -> (if (id == "custom") t(n) + (Prefs.str("subfont").let { if (it.isNotEmpty()) ": $it" else " — " + t("задаётся в Настройках") }) else t(n)) to id },
                        st.font) { s, v -> s.font = v as String }
                },
                Tv.MenuItem(L["size"] + ": " + st.size + " px") { pick(L["size"]!!, SIZES.map { "$it px" to it }, st.size) { s, v -> s.size = v as Int } },
                Tv.MenuItem(L["weight"] + ": " + if (st.weight >= 700) t("Жирный") else if (st.weight >= 500) t("Средний") else t("Обычный")) {
                    pick(L["weight"]!!, listOf(t("Обычный") to 400, t("Средний") to 500, t("Жирный") to 700), st.weight) { s, v -> s.weight = v as Int }
                },
                Tv.MenuItem(L["color"] + ": " + t((COLORS.firstOrNull { it.second == st.color } ?: (st.color to "")).first)) {
                    pick(L["color"]!!, COLORS.map { t(it.first) to it.second }, st.color) { s, v -> s.color = v as String }
                },
                Tv.MenuItem(L["bg"] + ": " + t((BGS.firstOrNull { it.second == st.bg } ?: ("Средний" to "")).first)) {
                    pick(L["bg"]!!, BGS.map { t(it.first) to it.second }, st.bg) { s, v -> s.bg = v as String }
                },
                Tv.MenuItem(L["edge"] + ": " + t((EDGES.firstOrNull { it.second == st.edge } ?: EDGES[0]).first)) {
                    pick(L["edge"]!!, EDGES.map { t(it.first) to it.second }, st.edge) { s, v -> s.edge = v as String }
                },
                Tv.MenuItem(L["pos"] + ": " + if (st.pos == "top") t("Сверху") else t("Снизу")) {
                    pick(L["pos"]!!, listOf(t("Снизу") to "bottom", t("Сверху") to "top"), st.pos) { s, v -> s.pos = v as String }
                },
                Tv.MenuItem(t("Сбросить стиль")) { reset(); menu() },
            ))
        }

        private var prev: FrameLayout? = null
        private var prevTimer: Runnable? = null

        /** A sample line over everything while the style menu is open. */
        private fun preview(on: Boolean) {
            val p = prev ?: FrameLayout(Tv.act).also { box ->
                val tx = SubText(Tv.act).apply { text = t("Так будут выглядеть субтитры"); setPadding(dp(18), dp(6), dp(18), dp(6)) }
                box.addView(tx, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM))
                Tv.root.addView(box, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { bottomMargin = dp(96) })
                Overlays.views.add(box)
                listen { (box.getChildAt(0) as SubText).let { apply(it) }; place(box) }
                prev = box
            }
            apply(p.getChildAt(0) as SubText)
            place(p)
            p.visibility = if (on) View.VISIBLE else View.GONE
            p.bringToFront()
            Async.cancel(prevTimer)
            if (on) {
                fun check() { prevTimer = Async.later(300) { if (!Tv.menuOpen()) p.visibility = View.GONE else check() } }
                check()
            }
        }

        private fun place(box: FrameLayout) {
            val top = get().pos == "top"
            box.layoutParams = FrameLayout.LayoutParams(-1, -2, if (top) Gravity.TOP else Gravity.BOTTOM).apply { if (top) topMargin = dp(64) else bottomMargin = dp(96) }
        }
    }

    /** A subtitle line that can draw an outline under its letters. */
    class SubText(c: Context) : TextView(c) {
        var edge = "shadow"
        init { gravity = Gravity.CENTER; Theme.lineHeight(this, 1.32f) }
        override fun setTextSize(unit: Int, size: Float) { super.setTextSize(unit, size); Theme.lineHeight(this, 1.32f) }
        override fun onDraw(canvas: Canvas) {
            if (edge != "outline") { super.onDraw(canvas); return }
            val col = currentTextColor
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = Theme.dp(4f)
            paint.strokeJoin = Paint.Join.ROUND
            setTextColor(Color.BLACK)
            super.onDraw(canvas)
            paint.style = Paint.Style.FILL
            setTextColor(col)
            super.onDraw(canvas)
        }
    }

    // ---------------------------------------------------------------- around the picture

    /**
     * The page's `.vbart` (inset −80 px, cover-cropped, blur(48px) brightness(.58) saturate(1.25)) made once, at a
     * third of the screen: the art (1280 wide) cover-cropped to the screen plus 80 CSS px each side, a real gaussian
     * of [blurCss], then the tone; stretched back to the screen it stays smooth (the old 24 px copy showed blocks).
     */
    private fun blurredBars(src: Bitmap, blurCss: Float, bright: Float, sat: Float): Bitmap {
        val k = 3
        val sw = Theme.screenW; val sh = Theme.screenH
        val bw = maxOf(2, sw / k); val bh = maxOf(2, sh / k)
        val ext = Theme.dp(80f) / k
        val big = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        val cv = Canvas(big)
        val tw = bw + 2 * ext; val th = bh + 2 * ext
        val sc = maxOf(tw / src.width, th / src.height)
        val w = src.width * sc; val h = src.height * sc
        cv.drawBitmap(src, null, RectF((bw - w) / 2, (bh - h) / 2, (bw + w) / 2, (bh + h) / 2), Paint(Paint.FILTER_BITMAP_FLAG))
        val blurred = com.megarohas.amtv.ui.Glass.gaussian(big, Theme.dp(blurCss) / k)
        val out = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        val cm = android.graphics.ColorMatrix().apply { setSaturation(sat) }
        cm.postConcat(android.graphics.ColorMatrix().apply { setScale(bright, bright, bright, 1f) })
        Canvas(out).drawBitmap(blurred, 0f, 0f, Paint().apply { colorFilter = android.graphics.ColorMatrixColorFilter(cm) })
        return out
    }

    /** The area around the picture: a colour, or the cover blurred. [rect] is the picture (null: none yet). */
    private class Bars(c: Context) : View(c) {
        var mode = "black"
        var rect: RectF? = null
        var art: Bitmap? = null
        private val p = Paint(Paint.FILTER_BITMAP_FLAG)
        private val full = RectF()
        override fun onDraw(cv: Canvas) {
            val r = rect ?: return
            if (r.left <= 0 && r.top <= 0 && r.right >= width && r.bottom >= height) return
            cv.save()
            cv.clipOutRect(r)
            val a = art
            if (mode == "blur" && a != null) {
                // already the screen's shape, blurred and toned (see [blurredBars])
                full.set(0f, 0f, width.toFloat(), height.toFloat())
                cv.drawBitmap(a, null, full, p)
            } else cv.drawColor(when (mode) { "gray" -> 0xFF26262A.toInt(); "white" -> 0xFFF2F2F4.toInt(); else -> Color.BLACK })
            cv.restore()
        }
    }

    // ---------------------------------------------------------------- the screen

    fun build(s: Screen) {
        val item = s.params["item"] as Res
        @Suppress("UNCHECKED_CAST") val resume = s.params["resume"] as? Playback.Snapshot
        s.full = true
        s.ghostNav = true
        s.page.setPadding(0, 0, 0, 0)
        s.fixed = true
        val c = Tv.act
        val a = item.a
        com.megarohas.amtv.ui.Glass.videoTint = Res.color(a.optJSONObject("artwork"))?.let { Theme.parse(it) } ?: 0
        Playback.stop()
        if (resume != null) s.off.add { Async.later(450) { Playback.restore(resume) } }

        // under the controls: bars, poster, spinner, subtitles
        val bars = Bars(c).apply { mode = Prefs.str("videoBars").ifEmpty { "black" }; visibility = View.INVISIBLE }
        s.el.addView(bars, 0, FrameLayout.LayoutParams(-1, -1))
        if (bars.mode == "blur") Images.load(Res.art(a.optJSONObject("artwork"), 1280, 720)).then { b ->
            Task.run { blurredBars(b, 48f, .58f, 1.25f) }.then { bb -> bars.art = bb; bars.invalidate() }
        }
        val poster = ImageView(c).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        s.el.addView(poster, 1, FrameLayout.LayoutParams(-1, -1))
        Images.load(Res.art(a.optJSONObject("artwork"), 1280, 720)).then { b ->
            // the glass over the video: its picture can't be read (protected), so the live glass blurs the video's
            // artwork instead, with its usual layers on top (a small copy: blurred this much, nothing is lost)
            if (!s.closed) try { com.megarohas.amtv.ui.Glass.underlay = Bitmap.createScaledBitmap(b, 192, 108, true) } catch (e: Exception) {}
            // the poster blurred and dimmed, like the page's blur(40px) brightness(.55)
            Task.run { blurredBars(b, 40f, .55f, 1f) }.then { bb -> poster.scaleType = ImageView.ScaleType.FIT_XY; poster.setImageBitmap(bb) }
        }
        val loader = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        val spin = BusySpinner(c, 44, false).apply { background = null; show(true) }
        val loadText = label(t("Загрузка видео…"), 15f, 400, Theme.white(.85f), 4).apply { gravity = Gravity.CENTER; Theme.lineHeight(this, 1.5f); maxWidth = (Theme.screenW * .8f).toInt() }
        loader.addView(spin, LinearLayout.LayoutParams(dp(44), dp(44)))
        loader.addView(loadText, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(18) })
        s.el.addView(loader, 2, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        val sub = SubText(c).apply { setPadding(dp(18), dp(6), dp(18), dp(6)); visibility = View.GONE }
        val subBox = FrameLayout(c)
        subBox.addView(sub, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM))
        s.el.addView(subBox, 3, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { leftMargin = (Theme.screenW * .08f).roundToInt(); rightMargin = leftMargin; bottomMargin = dp(96) })
        var idle = false
        fun placeSub() {
            val top = SubStyle.get().pos == "top"
            subBox.layoutParams = FrameLayout.LayoutParams(-1, -2, if (top) Gravity.TOP else Gravity.BOTTOM).apply {
                leftMargin = (Theme.screenW * .08f).roundToInt(); rightMargin = leftMargin
                if (top) topMargin = dp(64) else bottomMargin = dp(if (idle) 56 else 96)
            }
        }
        SubStyle.apply(sub); placeSub()
        s.off.add(SubStyle.listen { SubStyle.apply(sub); placeSub() })

        // the controls (OSD): title and artist at the top, buttons and progress at the bottom, over a shade
        val osd = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(56), dp(36), dp(56), dp(42))
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Theme.black(.72f), 0, 0, Theme.black(.85f)))
        }
        val top = LinearLayout(c)
        val tt = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        tt.addView(label(item.title, 28f, 700, Color.WHITE).apply { ellipsize = TextUtils.TruncateAt.END })
        tt.addView(label(item.s("artistName"), 16f, 400, Theme.white(.72f)), LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(4) })
        top.addView(tt, LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(label(t("Встроенный").uppercase(), 11f, 600, Theme.white(.7f)).apply {
            letterSpacing = .08f; setPadding(dp(11), dp(5), dp(11), dp(5)); background = round(Theme.white(.12f), 999f)
        }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(24) })
        osd.addView(top, LinearLayout.LayoutParams(-1, 0, 1f))

        val player = Playback.player
        var curQuality = -1
        var curSub = -1
        var qualities = listOf<Int>()
        var subTracks = listOf<Pair<Int, String>>()
        val SCALES = listOf("fit" to "Оригинал", "zoom" to "Увеличить (обрезать)", "stretch" to "Растянуть")
        fun scaleName(m: String) = t((SCALES.firstOrNull { it.first == m } ?: SCALES[0]).second)

        val bPlay = Btn(c, "pause", t("Пауза"), true).apply { onOk = { player.toggle() } }
        val bQual = Btn(c, null, t("Качество"), false)
        bQual.onOk = {
            Tv.menu(t("Качество видео"), (listOf(-1) + qualities).map { q ->
                // above 432p the TV's own Widevine level (L1) is used: Apple's L3 licence allows only low resolutions
                Tv.MenuItem(if (q < 0) t("Авто") else "${q}p" + if (q <= 432) " · Widevine L3" else "", curQuality == q) {
                    curQuality = q
                    player.setVideoQuality(q)
                    Tv.toast(t("Качество видео") + ": " + if (q < 0) t("Авто") else "${q}p")
                }
            })
        }
        val bScale = Btn(c, null, scaleName(Prefs.str("videoScale").ifEmpty { "fit" }), false)
        bScale.onOk = {
            Tv.menu(t("Формат кадра"), SCALES.map { (m, lb) ->
                Tv.MenuItem(t(lb), Prefs.str("videoScale").ifEmpty { "fit" } == m) {
                    Prefs.set("videoScale", m); player.setVideoScale(m); bScale.setLabel(scaleName(m))
                    Tv.toast(t("Формат кадра") + ": " + scaleName(m))
                }
            })
        }
        player.setVideoScale(Prefs.str("videoScale").ifEmpty { "fit" })
        val bSub = Btn(c, null, t("Субтитры"), false)
        bSub.onOk = {
            val items = ArrayList<Tv.MenuItem>()
            items.add(Tv.MenuItem(t("Выключены"), curSub == -1) { curSub = -1; player.setSubtitleTrack(-1); sub.text = ""; sub.visibility = View.GONE })
            for ((i, lb) in subTracks) items.add(Tv.MenuItem(lb, curSub == i) { curSub = i; player.setSubtitleTrack(i) })
            if (subTracks.isEmpty()) items.add(Tv.MenuItem(t("У этого видео нет субтитров")) {})
            items.add(Tv.MenuItem(t("Стиль субтитров…")) { SubStyle.menu() })
            Tv.menu(t("Субтитры"), items)
        }
        val ctrls = RowLayout(c).apply { gravity = Gravity.CENTER_VERTICAL; clipChildren = false }
        for (b in listOf(bPlay, bQual, bScale, bSub)) ctrls.addView(b, LinearLayout.LayoutParams(-2, -2).apply { if (ctrls.childCount > 0) marginStart = dp(14) })
        osd.addView(ctrls, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) })

        val fill = View(c).apply { setBackgroundColor(Color.WHITE); pivotX = 0f; scaleX = 0f }
        val bar = FrameLayout(c).apply { background = round(Theme.white(.28f), 999f); clipToOutline = true }
        bar.addView(fill, FrameLayout.LayoutParams(-1, -1))
        val tCur = label("0:00", 13f, 400, Theme.white(.75f))
        val tTot = label(a.optLong("durationInMillis").let { if (it > 0) Res.dur(it) else "0:00" }, 13f, 400, Theme.white(.75f))
        val prog = FRow(c)
        val pc = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(6), 0, dp(6)) }
        pc.addView(bar, LinearLayout.LayoutParams(-1, dp(6)))
        val tm = LinearLayout(c)
        tm.addView(tCur, LinearLayout.LayoutParams(0, -2, 1f)); tm.addView(tTot.apply { gravity = Gravity.END }, LinearLayout.LayoutParams(0, -2, 1f))
        pc.addView(tm, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        prog.addView(pc, FrameLayout.LayoutParams(-1, -2))
        prog.onOk = { player.toggle() }
        prog.onKey = { k -> if (k == "left" || k == "right") { player.seekDeltaSec(if (k == "right") 10 else -10); true } else false }
        prog.onFocusIn = { bar.layoutParams = (bar.layoutParams as LinearLayout.LayoutParams).also { it.height = dp(8) } }
        prog.onBlur = { bar.layoutParams = (bar.layoutParams as LinearLayout.LayoutParams).also { it.height = dp(6) } }
        osd.addView(prog, LinearLayout.LayoutParams(-1, -2))
        s.page.addView(osd, LinearLayout.LayoutParams(-1, Theme.screenH))

        // idle: the controls fade after 5 s; the first key only brings them back
        var idleT: Runnable? = null
        fun wake() {
            idle = false
            osd.animate().alpha(1f).setDuration(350).start()
            placeSub()
            Async.cancel(idleT)
            idleT = Async.later(5000) { idle = true; osd.animate().alpha(0f).setDuration(350).start(); placeSub() }
        }
        s.onKey = key@{ k ->
            if (k == "back") return@key false
            if (idle) { wake(); return@key k == "ok" || k == "hold" }
            wake()
            false
        }

        // the player's events
        var shown = false
        fun reveal() { shown = true; poster.animate().alpha(0f).setDuration(300).start(); loader.animate().alpha(0f).setDuration(300).start(); bars.visibility = View.VISIBLE }
        fun say(text: String, spinning: Boolean) {
            poster.animate().cancel(); poster.alpha = 1f
            loader.animate().cancel(); loader.alpha = 1f
            spin.visibility = if (spinning) View.VISIBLE else View.GONE
            loadText.text = text
        }
        current = { ev ->
            when (ev.optString("type")) {
                "firstframe" -> reveal()
                "vrect" -> {
                    val W = ev.optDouble("W", 1.0); val H = ev.optDouble("H", 1.0)
                    val sx = bars.width / W; val sy = bars.height / H
                    bars.rect = RectF((ev.optDouble("x") * sx).toFloat(), (ev.optDouble("y") * sy).toFloat(),
                        ((ev.optDouble("x") + ev.optDouble("w")) * sx).toFloat(), ((ev.optDouble("y") + ev.optDouble("h")) * sy).toFloat())
                    bars.invalidate()
                }
                "retry" -> {
                    shown = false
                    // why the last way failed, under the spinner (one line): a photo of it says what went wrong
                    val why = ev.optString("reason").removePrefix("ERROR_CODE_")
                    say(t("Пробую другой способ…") + " (" + ev.optInt("step") + "/" + ev.optInt("of") + ")" + if (why.isNotEmpty()) "\n$why" else "", true)
                }
                "tracks" -> {
                    val h = ev.optJSONArray("heights"); qualities = if (h == null) emptyList() else (0 until h.length()).map { h.optInt(it) }
                    val ss = ev.optJSONArray("subtitles")
                    subTracks = if (ss == null) emptyList() else (0 until ss.length()).map { ss.getJSONObject(it).let { o -> o.optInt("index") to o.optString("label") } }
                }
                "progress" -> {
                    val pos = ev.optLong("pos"); val dur = ev.optLong("dur")
                    fill.scaleX = if (dur > 0) minOf(1f, pos.toFloat() / dur) else 0f
                    tCur.text = Res.dur(pos)
                    if (dur > 0) tTot.text = Res.dur(dur)
                }
                "state" -> {
                    val on = ev.optBoolean("playing")
                    bPlay.setLabel(if (on) t("Пауза") else t("Смотреть"), if (on) "pause" else "play")
                    if (on && !shown) Async.later(1500) { if (!shown && !s.closed) reveal() }
                }
                "cue" -> { val tx = ev.optString("text"); sub.text = tx; sub.visibility = if (tx.isEmpty()) View.GONE else View.VISIBLE }
                "error" -> {
                    // e.g. "ERROR_CODE_DRM_LICENSE_ACQUISITION_FAILED ← …": the code alone on screen
                    val code = ev.optString("message").split(" ← ")[0].split(":")[0].removePrefix("ERROR_CODE_")
                    // the player's last steps under it, so a photo of the screen shows what failed
                    val steps = try { player.getDiagDump().split("\n").filter { it.contains("VIDEO") || it.contains("ERROR") || it.contains("FALLBACK") || it.contains("DRM") }.takeLast(4) } catch (e: Exception) { emptyList() }
                    say(t("Не получилось включить") + " · " + code + (if (steps.isNotEmpty()) "\n\n" + steps.joinToString("\n") else ""), false)
                    loadText.maxLines = 10
                    wake()
                }
            }
        }
        val me = current
        // when the video closes, the animated covers start again (once the player has let go of the decoder)
        s.onDrop = { if (current === me) current = null; player.stop(); com.megarohas.amtv.ui.Glass.underlay = null; Async.later(700) { com.megarohas.amtv.ui.MotionView.resumeAll() } }

        // animated covers pause first and their decoders are given back before the video asks for one
        com.megarohas.amtv.ui.MotionView.suspendAll()
        Async.later(350) {
            if (!s.closed) player.playVideo(JSONObject().put("id", item.id).put("storefront", Session.storefront).put("devToken", Session.dev).put("userToken", Session.user).toString())
        }
        s.focusEl = bPlay
        wake()
        Tv.ready(s)
    }

    fun register() { Tv.builders["video"] = ::build }
}

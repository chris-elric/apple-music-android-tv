package com.megarohas.amtv.ui

import android.animation.ValueAnimator
import android.app.Activity
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * A test bench for the glass (developer builds, started with `--ez glasslab true`): a fixed picture, a box that
 * keeps moving under the glass, and the same glass surfaces as the interface — the tab bar, a button, the player's
 * panel over big text — so a screenshot can be set beside the page's own CSS drawing of the same scene.
 */
object GlassLab {
    fun show(a: Activity) {
        val dp = { v: Float -> Theme.dp(v) }
        val lab = FrameLayout(a)
        val scene = ImageView(a).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setImageBitmap(a.assets.open("lab/scene.jpg").use { BitmapFactory.decodeStream(it) })
        }
        lab.addView(scene, FrameLayout.LayoutParams(-1, -1))
        // big words under the player's panel: how readable they stay says how strong the blur is
        val words = TextView(a).apply { Theme.text(this, 48f, 700, Color.WHITE); text = "but i hope you never finish that beer"; maxWidth = dp(560f).toInt() }
        lab.addView(words, FrameLayout.LayoutParams(dp(560f).toInt(), -2, Gravity.BOTTOM or Gravity.END).apply { rightMargin = dp(60f).toInt(); bottomMargin = dp(70f).toInt() })
        // lyrics in Japanese with their romanization, as the lyrics pane sets them (bold 48 / 24)
        val jp = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        jp.addView(TextView(a).apply { Theme.text(this, 44f, 700, Color.WHITE); text = "踊り子 夜の街で君を探してる" })
        jp.addView(TextView(a).apply { Theme.text(this, 22f, 700, Theme.white(.8f)); text = "odoriko yoru no machi de kimi wo sagashiteru" })
        jp.addView(TextView(a).apply { Theme.text(this, 22f, 700, Theme.white(.8f)); text = "밤의 거리에서 너를 찾고 있어 · 我在夜晚的街道上寻找你" })
        lab.addView(jp, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER).apply { topMargin = dp(40f).toInt() })
        // something moving under the tab bar (a video's place)
        val mover = View(a).apply { background = GradientDrawable().apply { setColor(0xFFE0203C.toInt()); cornerRadius = dp(20f) } }
        lab.addView(mover, FrameLayout.LayoutParams(dp(120f).toInt(), dp(90f).toInt()).apply { topMargin = dp(4f).toInt() })
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 6000; repeatCount = ValueAnimator.INFINITE; interpolator = LinearInterpolator()
            addUpdateListener { mover.translationX = (it.animatedValue as Float) * (Theme.screenW - dp(120f)) }
            start()
        }
        // the tab bar: `.pill` blur(28px) saturate(1.6), white .16, 0 6px 24px rgba(0,0,0,.18)
        val pill = LinearLayout(a).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(7f).toInt(), dp(5f).toInt(), dp(7f).toInt(), dp(5f).toInt()) }
        for (w in listOf("Inicio", "Explorar", "Radio", "Biblioteca", "Buscar")) pill.addView(TextView(a).apply {
            Theme.text(this, 13f, 500, Theme.white(.78f)); text = w; setPadding(dp(16f).toInt(), dp(8f).toInt(), dp(16f).toInt(), dp(8f).toInt())
        })
        shaded(pill, gl(pill, Theme.white(.16f), 999f, sat = 1.6f, blur = 28f), 999f, ShadowSpec.css(6f, 24f, .18f), null)
        lab.addView(pill, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(12f).toInt() })
        // a button: `.btn` blur(20px), white .2
        val btn = TextView(a).apply { Theme.text(this, 14f, 600, Theme.TEXT); text = "Aleatorio"; setPadding(dp(22f).toInt(), dp(10f).toInt(), dp(22f).toInt(), dp(10f).toInt()) }
        btn.background = gl(btn, Theme.white(.2f), 999f, sat = 1f, blur = 20f)
        lab.addView(btn, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_VERTICAL).apply { leftMargin = dp(60f).toInt() })
        // the player's panel: blur(40u) saturate(1.7), rgba(tint,.3), white .17→.07, border .2, highlight .3
        val foot = FrameLayout(a)
        shaded(foot, GlassDrawable(foot, 1.7f, Color.argb(77, 120, 140, 150), dp(27f), Theme.white(.3f)).apply {
            orientation = GradientDrawable.Orientation.TOP_BOTTOM; colors = intArrayOf(Theme.white(.17f), Theme.white(.07f))
            cornerRadius = dp(36f); setStroke(1, Theme.white(.2f))
        }, dp(36f), ShadowSpec.css(17f, 53f, .36f), null)
        lab.addView(foot, FrameLayout.LayoutParams(dp(600f).toInt(), dp(150f).toInt(), Gravity.BOTTOM or Gravity.END).apply { rightMargin = dp(40f).toInt(); bottomMargin = dp(40f).toInt() })
        // probes: the recorded picture and its blurred copy drawn small at the bottom left (are they there at all?)
        fun probe(which: Int) = object : View(a) {
            init { Glass.register(this) }                  // left out of the recording (it shows the recording)
            override fun onDraw(c: android.graphics.Canvas) {
                val n = when (which) { 0 -> Gpu.content; 1 -> Gpu.light; else -> Gpu.heavy } ?: return
                if (c !is android.graphics.RecordingCanvas) return
                c.save(); c.scale(width / n.width.toFloat(), height / n.height.toFloat()); c.drawRenderNode(n); c.restore()
                postInvalidateDelayed(200)
            }
        }
        for (k in 0..2) lab.addView(probe(k), FrameLayout.LayoutParams(dp(150f).toInt(), dp(84f).toInt(), Gravity.BOTTOM).apply { leftMargin = dp(10f + k * 160f).toInt(); bottomMargin = dp(10f).toInt() })
        Gpu.perfLog = true
        // a long list (a 500-song playlist) scrolling under the tab bar
        val listBox = Viewport(a)
        val list = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        for (i in 0 until 500) list.addView(TextView(a).apply { Theme.text(this, 15f, 600, Color.WHITE); text = "Song $i · Artist"; setPadding(dp(10f).toInt(), dp(8f).toInt(), 0, dp(8f).toInt())
            background = round(Theme.white(.08f), 10f) }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(4f).toInt() })
        listBox.addView(list, FrameLayout.LayoutParams(-1, -2))
        lab.addView(listBox, FrameLayout.LayoutParams(dp(260f).toInt(), -1, Gravity.END))
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 20000; repeatCount = ValueAnimator.INFINITE; interpolator = LinearInterpolator()
            addUpdateListener { list.translationY = -(it.animatedValue as Float) * dp(18000f) }
            start()
        }
        // the main thread's time per frame
        if (android.os.Build.VERSION.SDK_INT >= 24) {
            var n = 0; var sum = 0L; var mx = 0L; var at = 0L
            a.window.addOnFrameMetricsAvailableListener({ _, fm, _ ->
                val ui = fm.getMetric(android.view.FrameMetrics.INPUT_HANDLING_DURATION) + fm.getMetric(android.view.FrameMetrics.ANIMATION_DURATION) +
                    fm.getMetric(android.view.FrameMetrics.LAYOUT_MEASURE_DURATION) + fm.getMetric(android.view.FrameMetrics.DRAW_DURATION) +
                    fm.getMetric(android.view.FrameMetrics.SYNC_DURATION)
                n++; sum += ui; mx = maxOf(mx, ui)
                val now = android.os.SystemClock.uptimeMillis()
                if (now - at > 3000) { android.util.Log.i("amtv.glass", "ui thread avg %.2f ms max %.2f ms n=%d".format(sum / 1e6 / maxOf(1, n), mx / 1e6, n)); n = 0; sum = 0; mx = 0; at = now }
            }, android.os.Handler(android.os.Looper.getMainLooper()))
        }
        Tv.root.addView(lab, FrameLayout.LayoutParams(-1, -1))
        // screens of real pieces (cards, song tiles, buttons, a shelf) swapped every 1.2 s, one item focused:
        // what the interface does when moving between tabs
        val holder = Viewport(a)
        lab.addView(holder, FrameLayout.LayoutParams(-1, dp(360f).toInt(), Gravity.CENTER_VERTICAL).apply { leftMargin = dp(300f).toInt() })
        var n = 0
        fun fake(i: Int, type: String) = com.megarohas.amtv.data.Res(org.json.JSONObject().put("id", "$i").put("type", type)
            .put("attributes", org.json.JSONObject().put("name", "Item $i").put("artistName", "Artist").put("durationInMillis", 200000)
                .put("artwork", org.json.JSONObject().put("url", "").put("bgColor", listOf("ff3366", "33aaff", "ffcc00", "44dd88")[i % 4]))))
        val clip = java.io.File(a.cacheDir, "lab-clip.mp4").also { f -> if (!f.isFile) a.assets.open("lab/clip.mp4").use { i -> f.outputStream().use { o -> i.copyTo(o) } } }
        var mv: MotionView? = null
        fun screen() {
            n++
            val tb = System.nanoTime()
            holder.post { android.util.Log.i("amtv.glass", "screen build %.1f ms".format((System.nanoTime() - tb) / 1e6)) }
            // a moving cover under the tab bar, replaced with each screen (as an artist page's portrait is)
            mv?.let { it.stop(); lab.removeView(it) }
            mv = MotionView(a, dp(20f)).also { m ->
                lab.addView(m, lab.indexOfChild(pill), FrameLayout.LayoutParams(dp(420f).toInt(), dp(236f).toInt(), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(20f).toInt() })
                m.play(clip.path, "artist")
            }
            holder.removeAllViews()
            val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
            val row = RowLayout(a).apply { clipChildren = false }
            row.addView(Btn(a, "play", "Play $n", true)); row.addView(IcoBtn(a, "shuffle", "Shuffle"))
            col.addView(row)
            val tiles = (0 until 4).map { SongTile(a, fake(it + n, "songs")) }
            Common.shelfOf("Tiles", tiles)?.let { col.addView(it) }
            val cards = (0 until 6).map { Common.card(fake(it + n, "albums")) }
            Common.shelfOf("Cards", cards)?.let { col.addView(it) }
            holder.addView(col, FrameLayout.LayoutParams(-1, -2))
            (if (n % 2 == 0) cards[n % 6] else tiles[n % 4]).setFocused(true)
            col.translationY = -dp((n % 3) * 30f)
            holder.postDelayed({ screen() }, 1200)
        }
        holder.postDelayed({ screen() }, 800)
        // what each piece costs to make (20 of each), and to measure and lay out
        holder.postDelayed({
            fun time(name: String, f: () -> Unit) { val t = System.nanoTime(); f(); android.util.Log.i("amtv.glass", "make 20 $name: %.1f ms".format((System.nanoTime() - t) / 1e6)) }
            val made = ArrayList<View>()
            time("Btn") { repeat(20) { made.add(Btn(a, "play", "Play", true)) } }
            time("IcoBtn") { repeat(20) { made.add(IcoBtn(a, "shuffle", "Shuffle")) } }
            time("SongTile") { repeat(20) { made.add(SongTile(a, fake(it, "songs"))) } }
            time("card") { repeat(20) { made.add(Common.card(fake(it, "albums"))) } }
            time("label") { repeat(20) { made.add(label("Hello", 14f, 600, Color.WHITE)) } }
            time("icon") { repeat(20) { made.add(icon("play", 16f, Color.WHITE)) } }
            val box = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
            for (v in made) box.addView(v)
            time("measure all") { box.measure(View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)) }
            val vp = Viewport(a); val pg = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
            repeat(6) { pg.addView(Common.shelfOf("Shelf", (0 until 12).map { i -> Common.card(fake(i, "albums")) })) }
            vp.addView(pg, FrameLayout.LayoutParams(-1, -2))
            time("measure 6 shelves in a Viewport") { vp.measure(View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1016, View.MeasureSpec.EXACTLY)) }
            time("again") { vp.forceLayout(); pg.forceLayout(); vp.measure(View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1016, View.MeasureSpec.EXACTLY)) }
        }, 3000)
        // whatever the app puts on top later (splash, sign-in) goes under the bench
        for (ms in listOf(500L, 1500L, 3000L, 5000L)) lab.postDelayed({ lab.bringToFront(); lab.elevation = 1000f }, ms)
    }
}

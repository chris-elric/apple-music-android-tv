package com.megarohas.amtv.ui

import android.animation.ValueAnimator
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.megarohas.amtv.data.Prefs
import com.megarohas.amtv.data.Res
import com.megarohas.amtv.data.t
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The next song's notice (Settings → Show the next song; tv_core.js): in the last min(15 s, 25% of the song) while
 * more than 0.8 s are left, when a song plays (not on the video screen, not on Repeat One). In the player it is a
 * small card of clear glass beside the title, as tall as title and artist; anywhere else a card at the bottom right,
 * on darker glass so its text reads over any page. Gone when the song changes.
 */
object NextUp {
    private fun dp(v: Int) = Theme.dp(v)

    private var card: LinearLayout? = null
    private lateinit var art: ArtView
    private lateinit var title: android.widget.TextView
    private lateinit var sub: android.widget.TextView
    private val bars = ArrayList<View>()
    private var shownFor = ""
    private var showing = false
    private var eq: ValueAnimator? = null
    /** The card made is the player's small one. */
    private var small = false
    /** The player shown: told how wide the notice beside its title is (0: gone). */
    var slot: ((Int) -> Unit)? = null

    /** Listens to playback from now on (MainActivity). */
    fun init() {
        Playback.on(Playback.Ev.TIME) { check() }
        Playback.on(Playback.Ev.STATE) { check() }
        Playback.on(Playback.Ev.ITEM) { hide() }
        Playback.on(Playback.Ev.QUEUE) { if (showing && nextItem()?.id != shownFor) hide() }
    }

    private fun nextItem(): Res? {
        val items = Playback.items
        if (items.isEmpty()) return null
        val n = Playback.position + 1
        return items.getOrNull(n) ?: if (Playback.repeat == 2) items.firstOrNull() else null
    }

    private fun check() {
        val dur = Playback.duration
        val left = dur - Playback.time
        val want = Prefs.bool("nextUp") && Playback.state == 2 && dur > 0 && left > 0.8 && left <= min(15.0, dur * .25) &&
            Playback.repeat != 1 && Tv.tab != null && Tv.active()?.name != "video" && Tv.visible
        val nx = if (want) nextItem() else null
        if (nx == null) { if (showing) hide(); return }
        if (!showing || shownFor != nx.id || small != inPlayer()) show(nx)
    }

    private fun inPlayer() = Tv.active()?.name == "now"

    /** Developer bench: the notice for [x], whatever is playing. */
    internal fun debugShow(x: Res?) { if (x == null) hide() else show(x) }

    private fun line(px: Float, weight: Int, color: Int) = label("", px / Theme.density, weight, color)

    /** The player's: a cover, "Up Next" and the title, 100 u tall beside the player's own title (112–204 u). */
    private fun buildSmall(): LinearLayout {
        val c = Tv.act; val u = Theme.u
        fun px(v: Float) = (v * u).roundToInt()
        val v = LinearLayout(c).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(px(12f), px(12f), px(20f), px(12f)); elevation = Theme.dp(20f); alpha = 0f; visibility = View.GONE }
        art = ArtView(c, 18f * u / Theme.density)
        v.addView(art, LinearLayout.LayoutParams(px(76f), px(76f)))
        val tx = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        tx.addView(line(23f * u, 500, Theme.white(.82f)).apply { text = t("Далее") })
        title = line(25f * u, 600, Color.WHITE).apply { maxWidth = px(230f) }
        tx.addView(title, LinearLayout.LayoutParams(-2, -2).apply { topMargin = px(3f) })
        sub = line(23f * u, 400, 0)                              // (the artist has no room here)
        v.addView(tx, LinearLayout.LayoutParams(-2, -2).apply { marginStart = px(14f) })
        bars.clear()
        Tv.root.addView(v, FrameLayout.LayoutParams(-2, px(100f), Gravity.TOP or Gravity.END).apply { rightMargin = px(56f); topMargin = px(104f) })
        return v
    }

    private fun card(): LinearLayout {
        val want = inPlayer()
        card?.let { if (small == want) return it; Tv.root.removeView(it); Overlays.views.remove(it); eq?.cancel(); showing = false }
        small = want
        return (if (want) buildSmall() else build()).also { Overlays.views.add(it); card = it }
    }

    private fun build(): LinearLayout {
        val c = Tv.act
        val v = LinearLayout(c).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(14), dp(18), dp(14))
            elevation = Theme.dp(20f)
            alpha = 0f
            visibility = View.GONE
        }
        art = ArtView(c, 12f)
        v.addView(art, LinearLayout.LayoutParams(dp(64), dp(64)))
        val tx = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        val head = LinearLayout(c).apply { gravity = Gravity.CENTER_VERTICAL }
        val eqBox = LinearLayout(c).apply { gravity = Gravity.BOTTOM }
        bars.clear()
        for (i in 0 until 3) {
            val b = View(c).apply { background = round(Color.WHITE, 1f); pivotY = Theme.dp(10f) }
            bars.add(b)
            eqBox.addView(b, LinearLayout.LayoutParams(Theme.dp(2.5f).roundToInt(), dp(10)).apply { if (i > 0) marginStart = Theme.dp(2f).roundToInt() })
        }
        head.addView(eqBox, LinearLayout.LayoutParams(-2, dp(10)).apply { marginEnd = dp(7) })
        head.addView(label(t("Далее"), 12f, 500, Theme.white(.82f)))
        tx.addView(head)
        title = label("", 16f, 700, Color.WHITE).apply { ellipsize = TextUtils.TruncateAt.END }
        sub = label("", 12.5f, 500, Theme.white(.78f)).apply { ellipsize = TextUtils.TruncateAt.END }
        tx.addView(title, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
        tx.addView(sub, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2) })
        v.addView(tx, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(14) })
        Tv.root.addView(v, FrameLayout.LayoutParams(dp(380), -2, Gravity.BOTTOM or Gravity.END).apply { rightMargin = dp(40); bottomMargin = dp(30) })
        return v
    }

    private fun glass(v: View): GlassDrawable {
        val r = v.radius()
        val g = if (small) GlassDrawable(v, 1.5f, Theme.black(.2f), 17f * Theme.u).apply { sharp = true }
            // a steady dark tint: this one lies over covers and text of any brightness
            else GlassDrawable(v, 1.5f, Theme.rgba(18, 18, 22, .6f), Theme.dp(20f))
        return g.apply { floating = true; setColor(0); cornerRadius = r; rim = 2f * Theme.u; lensBand = 22f * Theme.u; lensPush = 40f * Theme.u }
    }
    private fun View.radius() = if (small) 30f * Theme.u else Theme.dp(22f)

    private fun show(x: Res) {
        val v = card()
        shownFor = x.id
        art.set(x.artwork, 128, 128)
        title.text = x.title
        sub.text = listOf(x.s("artistName"), x.s("albumName")).filter { it.isNotEmpty() }.joinToString(" · ")
        shaded(v, glass(v), v.radius(), if (small) ShadowSpec(14f * Theme.u, 52f * Theme.u, .26f) else ShadowSpec.css(16f, 48f, .36f), null)
        if (small) {
            val free = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            v.measure(free, free)
            slot?.invoke(v.measuredWidth)
        }
        if (!showing) {
            showing = true
            v.visibility = View.VISIBLE
            v.bringToFront()
            v.translationX = Theme.dp(28f); v.scaleX = .97f; v.scaleY = .97f
            v.animate().alpha(1f).setDuration(400).start()
            v.animate().translationX(0f).scaleX(1f).scaleY(1f).setDuration(550).setInterpolator(PathInterpolator(.2f, .9f, .25f, 1.15f)).start()
            if (!small) startEq()
        }
    }

    private fun hide() {
        val v = card ?: return
        if (!showing) return
        showing = false
        shownFor = ""
        eq?.cancel()
        if (small) slot?.invoke(0)
        v.animate().alpha(0f).translationX(Theme.dp(28f)).setDuration(300).withEndAction { if (!showing) v.visibility = View.GONE }.start()
    }

    /** Three bars 3↔10 px, 1.1 s, offset by −.35 / −.7 s. */
    private fun startEq() {
        eq?.cancel()
        eq = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1100
            repeatCount = ValueAnimator.INFINITE
            var tick = 0
            addUpdateListener { a ->
                // small bars: 20 steps a second look the same and leave the other frames undrawn
                if (tick++ % 3 != 0) return@addUpdateListener
                val f = a.animatedFraction
                bars.forEachIndexed { i, b ->
                    val ph = (f + i * .35f / 1.1f * 1f) * 2 * Math.PI
                    b.scaleY = (0.3f + 0.7f * (0.5f + 0.5f * sin(ph).toFloat()))
                }
            }
            start()
        }
    }
}

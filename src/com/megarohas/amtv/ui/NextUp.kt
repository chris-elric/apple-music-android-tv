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
 * The next-up card (Settings → Show the next song; tv_core.js): bottom right, in the last min(15 s, 25% of the song)
 * while more than 0.8 s are left, when a song plays (not on the video screen, not on Repeat One). Cover, "Далее" with a
 * small moving equalizer, title, "artist · album" on glass tinted by the next cover. Gone when the song changes.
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
        if (!showing || shownFor != nx.id) show(nx)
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
        head.addView(label(t("Далее").uppercase(), 10.5f, 700, Theme.white(.78f)).apply { letterSpacing = .12f })
        tx.addView(head)
        title = label("", 16f, 700, Color.WHITE).apply { ellipsize = TextUtils.TruncateAt.END }
        sub = label("", 12.5f, 400, Theme.white(.66f)).apply { ellipsize = TextUtils.TruncateAt.END }
        tx.addView(title, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
        tx.addView(sub, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2) })
        v.addView(tx, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(14) })
        Tv.root.addView(v, FrameLayout.LayoutParams(dp(380), -2, Gravity.BOTTOM or Gravity.END).apply { rightMargin = dp(40); bottomMargin = dp(40) })
        Overlays.views.add(v)
        card = v
        return v
    }

    // frosted glass (blur 36, saturate 1.7) tinted by the next cover
    private fun glass(v: View, color: String?): GlassDrawable {
        val cc = Theme.parse(color, 0xFF28282E.toInt())
        return GlassDrawable(v, 1.7f, Theme.rgba(30, 30, 36, .35f), Theme.dp(36f), Theme.white(.08f)).apply { floating = true;
            orientation = GradientDrawable.Orientation.TL_BR
            colors = intArrayOf(Color.argb(97, Color.red(cc), Color.green(cc), Color.blue(cc)), Theme.rgba(40, 40, 46, .55f), Theme.rgba(40, 40, 46, .55f))
            cornerRadius = Theme.dp(22f); setStroke(1, Theme.white(.14f))
        }
    }

    private fun show(x: Res) {
        val v = card ?: build()
        shownFor = x.id
        art.set(x.artwork, 128, 128)
        title.text = x.title
        sub.text = listOf(x.s("artistName"), x.s("albumName")).filter { it.isNotEmpty() }.joinToString(" · ")
        shaded(v, glass(v, Res.color(x.artwork)), Theme.dp(22f), ShadowSpec.css(20f, 56f, .42f), null)
        if (!showing) {
            showing = true
            v.visibility = View.VISIBLE
            v.bringToFront()
            v.translationX = Theme.dp(28f); v.scaleX = .97f; v.scaleY = .97f
            v.animate().alpha(1f).setDuration(400).withLayer().start()
            v.animate().translationX(0f).scaleX(1f).scaleY(1f).setDuration(550).setInterpolator(PathInterpolator(.2f, .9f, .25f, 1.15f)).start()
            startEq()
        }
    }

    private fun hide() {
        val v = card ?: return
        if (!showing) return
        showing = false
        shownFor = ""
        eq?.cancel()
        v.animate().alpha(0f).translationX(Theme.dp(28f)).setDuration(300).withLayer().withEndAction { if (!showing) v.visibility = View.GONE }.start()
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

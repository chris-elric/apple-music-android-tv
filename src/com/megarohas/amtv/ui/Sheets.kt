package com.megarohas.amtv.ui

import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.megarohas.amtv.data.Async
import org.json.JSONObject

/** The notice card at the top (T.notice): optional icon block, a title, a line under it; leaves by itself. */
object Notice {
    private var view: LinearLayout? = null
    private var timer: Runnable? = null

    fun show(icon: View?, title: String, sub: String?, ms: Long = 5200) {
        val root = Tv.root
        val v = view ?: LinearLayout(Tv.act).apply {
            gravity = Gravity.CENTER_VERTICAL
            // `.notice`: blur(34px) saturate(1.7), 0 18px 50px rgba(0,0,0,.35); at most 64% of the screen wide
            shaded(this, gl(this, Theme.rgba(44, 44, 50, .62f), 20f, Theme.white(.12f), 1f, sat = 1.7f, blur = 34f).apply { floating = true }, Theme.dp(20f), ShadowSpec.css(18f, 50f, .35f), null)
            setPadding(Theme.dp(16), Theme.dp(14), Theme.dp(22), Theme.dp(14))
            elevation = Theme.dp(18f)
            root.addView(this, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = Theme.dp(28) })
            Overlays.views.add(this)
            view = this
        }
        v.removeAllViews()
        if (icon != null) {
            val ib = LinearLayout(Tv.act).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, 0, Theme.dp(16), 0) }
            ib.addView(icon)
            v.addView(ib)
            v.addView(View(Tv.act).apply { setBackgroundColor(Theme.white(.14f)) }, LinearLayout.LayoutParams(1, -1).apply { marginEnd = Theme.dp(16) })
        }
        val tx = LinearLayout(Tv.act).apply { orientation = LinearLayout.VERTICAL }
        // the words wrap (the page let them run to as many lines as the 64% box needed)
        tx.addView(label(title, 16f, 600, Theme.TEXT, 3))
        if (!sub.isNullOrEmpty()) tx.addView(label(sub, 13f, 400, Theme.white(.66f), 4), LinearLayout.LayoutParams(-2, -2).apply { topMargin = Theme.dp(3) })
        v.addView(tx, LinearLayout.LayoutParams(0, -2, 1f))
        // max-width: 64%: the box shrinks to its content, never wider than that
        val maxW = (Theme.screenW * .64f).toInt()
        v.measure(View.MeasureSpec.makeMeasureSpec(maxW, View.MeasureSpec.AT_MOST), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        var natural = v.paddingLeft + v.paddingRight
        for (i in 0 until v.childCount) {
            val ch = v.getChildAt(i)
            val lp = ch.layoutParams as LinearLayout.LayoutParams
            natural += lp.leftMargin + lp.rightMargin + if (ch === tx) {
                ch.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)); ch.measuredWidth
            } else ch.measuredWidth
        }
        (v.layoutParams as FrameLayout.LayoutParams).width = minOf(maxW, natural)
        v.layoutParams = v.layoutParams
        v.bringToFront()
        v.alpha = 0f; v.translationY = -Theme.dp(16f); v.scaleX = .98f; v.scaleY = .98f
        v.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f).setDuration(450).withLayer().setInterpolator(PathInterpolator(.2f, .9f, .25f, 1.15f)).start()
        Async.cancel(timer)
        timer = Async.later(ms) { v.animate().alpha(0f).translationY(-Theme.dp(16f)).setDuration(350).withLayer().start() }
    }

    /** "Dolby Atmos" struck through → AAC chip (the fallback notice's icon). */
    fun atmosToAac(): View {
        val row = LinearLayout(Tv.act).apply { gravity = Gravity.CENTER_VERTICAL }
        // `.ni .from`: the Dolby Atmos wordmark (15 px tall), at .55, struck through at −8°
        val logoH = Theme.dp(15)
        val from = object : android.widget.ImageView(Tv.act) {
            private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = Theme.dp(1.5f); color = Color.WHITE }
            override fun onDraw(canvas: android.graphics.Canvas) {
                super.onDraw(canvas)
                canvas.save()
                canvas.rotate(-8f, width / 2f, height / 2f)
                canvas.drawLine(-Theme.dp(3f), height / 2f, width + Theme.dp(3f), height / 2f, p)
                canvas.restore()
            }
        }
        from.setImageDrawable(AtmosLogo(Color.WHITE))
        from.alpha = .55f
        row.addView(from, LinearLayout.LayoutParams((logoH * AtmosLogo.RATIO).toInt(), logoH))
        row.addView(label("→", 15f, 400, Theme.white(.6f)), LinearLayout.LayoutParams(-2, -2).apply { marginStart = Theme.dp(10); marginEnd = Theme.dp(10) })
        val chip = label("AAC", 12f, 700, 0xFF1C1C1E.toInt())
        chip.letterSpacing = .06f
        chip.background = round(Theme.white(.92f), 8f)
        chip.setPadding(Theme.dp(9), Theme.dp(4), Theme.dp(9), Theme.dp(4))
        row.addView(chip)
        return row
    }
}

/** Small helpers that have no AndroidX equivalent here. */
object androidx_compat {
    /** Text with a thin line across it, rotated −8° (the "from" format of the fallback notice). */
    open class StrikeText(c: android.content.Context) : TextView(c) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = Theme.dp(1.5f) }
        override fun onDraw(canvas: android.graphics.Canvas) {
            super.onDraw(canvas)
            p.color = currentTextColor
            canvas.save()
            canvas.rotate(-8f, width / 2f, height / 2f)
            canvas.drawLine(-Theme.dp(3f), height / 2f, width + Theme.dp(3f), height / 2f, p)
            canvas.restore()
        }
    }
}

/**
 * The sheet for long text (an album's notes, credits): glass panel, header with the art, a scrolling body that
 * fades at its edges; ↑/↓ scroll 70 % of its height, ←/→ swallowed, OK and Back close.
 */
class SheetView(title: String, sub: String?, art: JSONObject?, body: View) : FRow(Tv.act) {
    private val scroll = Viewport(Tv.act)
    private var y = 0f

    init {
        val col = LinearLayout(Tv.act).apply { orientation = LinearLayout.VERTICAL }
        // `.sheet`: blur(40px) saturate(1.6), 0 30px 80px rgba(0,0,0,.5)
        shaded(this, gl(this, Theme.rgba(46, 46, 52, .74f), 26f, Theme.white(.12f), 1f, sat = 1.6f, blur = 40f).apply { floating = true }, Theme.dp(26f), ShadowSpec.css(30f, 80f, .5f), null)
        elevation = Theme.dp(30f)
        post { (parent as? android.view.ViewGroup)?.clipChildren = false }
        col.setPadding(Theme.dp(26), Theme.dp(22), Theme.dp(26), Theme.dp(8))
        val hd = LinearLayout(Tv.act).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, 0, 0, Theme.dp(14)) }
        if (art != null) hd.addView(ArtView(Tv.act, 10f).apply { set(art, 160, 160) }, LinearLayout.LayoutParams(Theme.dp(56), Theme.dp(56)).apply { marginEnd = Theme.dp(14) })
        val tx = LinearLayout(Tv.act).apply { orientation = LinearLayout.VERTICAL }
        tx.addView(label(title, 19f, 700, Theme.TEXT).apply { letterSpacing = -0.3f / 19f })
        if (!sub.isNullOrEmpty()) tx.addView(label(sub, 13f, 400, Theme.white(.6f)), LinearLayout.LayoutParams(-2, -2).apply { topMargin = Theme.dp(2) })
        hd.addView(tx, LinearLayout.LayoutParams(0, -2, 1f))
        col.addView(hd)
        col.addView(View(Tv.act).apply { setBackgroundColor(Theme.white(.1f)) }, LinearLayout.LayoutParams(-1, 1))
        scroll.clipChildren = true
        scroll.setPadding(Theme.dp(2), Theme.dp(14), Theme.dp(2), Theme.dp(6))
        scroll.addView(body, FrameLayout.LayoutParams(-1, -2))
        col.addView(ClipBox(scroll, Theme.dp(440 - 22 - 8 - 56 - 30 - 4)), LinearLayout.LayoutParams(-1, -2))
        col.addView(View(Tv.act), LinearLayout.LayoutParams(-1, Theme.dp(4)))
        addView(col, FrameLayout.LayoutParams(-1, -2))
        onOk = { Tv.closeMenu() }
        onKey = { k ->
            when (k) {
                "down", "up" -> {
                    // the box shows (its height − padding) of the text: the text's bottom can come up to its bottom
                    val shown = ((scroll.parent as View).height - scroll.paddingTop - scroll.paddingBottom).coerceAtLeast(1)
                    val maxY = (body.height - shown).coerceAtLeast(0).toFloat()
                    y = (y + (if (k == "down") 1 else -1) * shown * 0.7f).coerceIn(0f, maxY)
                    body.animate().translationY(-y).setDuration(300).start()
                    true
                }
                "left", "right" -> true
                else -> false
            }
        }
    }

    /** A box of at most [maxH] px. */
    private class ClipBox(child: View, maxH: Int) : Viewport(Tv.act, maxH) {
        init { addView(child, LayoutParams(-1, -2)); clipChildren = true }
    }

    companion object {
        /** Paragraphs of plain text (split on blank lines / new lines). */
        fun paragraphs(text: String): View {
            val col = LinearLayout(Tv.act).apply { orientation = LinearLayout.VERTICAL }
            for (p in text.split(Regex("\n{2,}|\n")).map { it.trim() }.filter { it.isNotEmpty() }) {
                col.addView(TextView(Tv.act).apply {
                    Theme.text(this, 15f, 400, Theme.white(.86f))
                    Theme.lineHeight(this, 1.6f)
                    this.text = p
                }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = Theme.dp(12) })
            }
            return col
        }

        fun open(title: String, sub: String?, text: String, art: JSONObject?) = Tv.sheet(SheetView(title, sub, art, paragraphs(text)))
    }
}

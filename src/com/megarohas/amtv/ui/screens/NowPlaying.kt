package com.megarohas.amtv.ui.screens

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ComposeShader
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.SystemClock
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.megarohas.amtv.Core
import com.megarohas.amtv.data.Api
import com.megarohas.amtv.data.Async
import com.megarohas.amtv.data.Images
import com.megarohas.amtv.data.Res
import com.megarohas.amtv.data.Task
import com.megarohas.amtv.data.t
import com.megarohas.amtv.ui.Actions
import com.megarohas.amtv.ui.AtmosLogo
import com.megarohas.amtv.ui.FItem
import com.megarohas.amtv.ui.FRow
import com.megarohas.amtv.ui.IconDrawable
import com.megarohas.amtv.ui.LyricsPane
import com.megarohas.amtv.ui.MotionView
import com.megarohas.amtv.ui.Viewport
import com.megarohas.amtv.ui.Icons
import com.megarohas.amtv.ui.Playback
import com.megarohas.amtv.ui.RowLayout
import com.megarohas.amtv.ui.Screen
import com.megarohas.amtv.ui.SheetView
import com.megarohas.amtv.ui.Theme
import com.megarohas.amtv.ui.Tv
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Now Playing, full layout (tv_player.js build, "Airplay Speaker" look): the cover fills the left of the screen and
 * dissolves into a blurred colour field made from the same cover, which drifts slowly; title, the right-hand column
 * (Up next until lyrics arrive in stage 4) and the controls on the right. The controls live on a glass panel that
 * appears on the first key and fades away after a few seconds. Sizes in 1080p pixels (u).
 */
object NowPlaying {
    private const val CHROME_MS = 5000L
    private const val PANE = 0.62f
    private val PANE_FADE = arrayOf(floatArrayOf(.28f, 1f), floatArrayOf(.32f, .98f), floatArrayOf(.36f, .91f), floatArrayOf(.40f, .78f), floatArrayOf(.44f, .58f),
        floatArrayOf(.48f, .34f), floatArrayOf(.52f, .14f), floatArrayOf(.56f, .03f), floatArrayOf(.60f, 0f))

    /**
     * PANE_FADE as a smooth curve: 64 stops through the page's points (a monotone cubic between them, not straight
     * pieces), so the cover melts into the field with no visible bend. Straight pieces between nine points made a
     * crease where the curve turned, and on a dark cover over a lighter field it read as a vertical line.
     */
    private fun fadeStops(): Pair<FloatArray, IntArray> {
        val xs = floatArrayOf(0f) + PANE_FADE.map { it[0] }.toFloatArray()
        val ys = floatArrayOf(1f) + PANE_FADE.map { it[1] }.toFloatArray()
        val n = xs.size
        // Fritsch–Carlson slopes (no overshoot)
        val d = FloatArray(n - 1) { (ys[it + 1] - ys[it]) / (xs[it + 1] - xs[it]) }
        val m = FloatArray(n) { i -> if (i == 0) d[0] else if (i == n - 1) d[n - 2] else if (d[i - 1] * d[i] <= 0f) 0f else (d[i - 1] + d[i]) / 2f }
        for (i in 0 until n - 1) {
            if (d[i] == 0f) { m[i] = 0f; m[i + 1] = 0f; continue }
            val a = m[i] / d[i]; val b = m[i + 1] / d[i]
            val s = a * a + b * b
            if (s > 9f) { val t = 3f / kotlin.math.sqrt(s); m[i] = t * a * d[i]; m[i + 1] = t * b * d[i] }
        }
        fun at(x: Float): Float {
            if (x <= xs[0]) return ys[0]
            if (x >= xs[n - 1]) return ys[n - 1]
            var k = 0
            while (k < n - 2 && x > xs[k + 1]) k++
            val h = xs[k + 1] - xs[k]; val t = (x - xs[k]) / h
            val t2 = t * t; val t3 = t2 * t
            return ((2 * t3 - 3 * t2 + 1) * ys[k] + (t3 - 2 * t2 + t) * h * m[k] + (-2 * t3 + 3 * t2) * ys[k + 1] + (t3 - t2) * h * m[k + 1]).coerceIn(0f, 1f)
        }
        val count = 64
        val stops = FloatArray(count) { xs[n - 1] * it / (count - 1) }
        val colors = IntArray(count) { Color.argb((at(stops[it]) * 255).roundToInt(), 0, 0, 0) }
        return stops to colors
    }

    /** Opened because something started playing: controls hidden at once, focus on Play. */
    var calmNext = false

    private val u get() = Theme.u
    private fun u(v: Float) = v * Theme.u
    private fun ui(v: Float) = (v * Theme.u).roundToInt()

    private fun text(size: Float, weight: Int, color: Int): TextView = TextView(Tv.act).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_PX, u(size))
        typeface = Theme.weight(weight)
        setTextColor(color)
        includeFontPadding = false
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.END
    }

    // ---------------------------------------------------------------- the colour field

    /**
     * The field: the soft cover stretched over the screen, its pose drifting (40 s period), cross-fading 1.65 s —
     * with the shade over it (darker at the top and bottom) and, in the full layout, the cover's faint tint towards
     * the lyrics, all three worked out in one pass. As views of their own each was another whole screen of pixels
     * blended every frame (and the picture before stayed painted under the new one for good).
     */
    class Field(c: Context, private val std: Boolean = true) : View(c) {
        private var cur: Bitmap? = null
        private var prev: Bitmap? = null
        private var k = 1f
        private var anim: ValueAnimator? = null
        // dithered: these gradients are so faint that undithered they fell into bands
        private val p = Paint(Paint.FILTER_BITMAP_FLAG).apply { isDither = true }
        var tx = 0f; var ty = 0f; var rot = 0f; var sc = 1.08f

        /** A picture with the shade and the tint on it; made again when it, the size or the tint changes. */
        private inner class Layer(val b: Bitmap) {
            private val pic = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            val shader: Shader = over(over(pic, shade), side)
            private val m = Matrix()
            fun place(w: Float, h: Float) {
                m.setScale(w / b.width, h / b.height)
                m.postScale(sc, sc, w / 2, h / 2)
                m.postRotate(rot, w / 2, h / 2)
                m.postTranslate(w * tx, h * ty)
                pic.setLocalMatrix(m)
            }
        }
        private fun over(under: Shader, top: Shader?): Shader = if (top == null) under else ComposeShader(under, top, PorterDuff.Mode.SRC_OVER)
        private var shade: Shader? = null
        private var side: Shader? = null
        private var curL: Layer? = null
        private var prevL: Layer? = null
        private var hidden = ""

        /** The cover's colour, faint towards the lyrics (full layout). */
        var tint = intArrayOf(22, 24, 44)
            set(v) { field = v; relight() }
        /** Developer bench: without the shade or the tint. */
        fun hide(layer: String) { hidden += layer; relight() }

        private fun relight() {
            val w = width.toFloat(); val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            shade = if ("shade" in hidden) null
                else if (std) LinearGradient(0f, 0f, 0f, h, intArrayOf(Theme.black(.12f), 0, Theme.black(.05f), Theme.black(.2f)), floatArrayOf(0f, .3f, .7f, 1f), Shader.TileMode.CLAMP)
                else LinearGradient(0f, 0f, 0f, h, intArrayOf(Theme.black(.16f), 0, 0, Theme.black(.2f)), floatArrayOf(0f, .22f, .78f, 1f), Shader.TileMode.CLAMP)
            side = if (std || "side" in hidden) null
                else LinearGradient(0f, 0f, w, 0f, intArrayOf(0, 0, Color.argb(31, tint[0], tint[1], tint[2])), floatArrayOf(0f, .4f, 1f), Shader.TileMode.CLAMP)
            curL = null; prevL = null
            invalidate()
        }

        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) = relight()

        fun set(b: Bitmap?) {
            prev = cur; prevL = curL
            cur = b; curL = null
            anim?.cancel()
            k = 0f
            anim = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 1650
                addUpdateListener { v ->
                    k = 1 - (1 - v.animatedFraction).pow(3)
                    if (v.animatedFraction >= 1f && cur != null) { k = 1f; prev = null; prevL = null }
                    invalidate()
                }
                start()
            }
        }

        fun clear() { anim?.cancel(); cur = null; prev = null; curL = null; prevL = null; invalidate() }
        /** At once, no cross-fade (the loading field). */
        fun setNow(b: Bitmap) { anim?.cancel(); prev = null; prevL = null; cur = b; curL = null; k = 1f; invalidate() }

        /** Held still (centred, 1.08). */
        var held = false

        fun pose(a: Float) {
            if (held) { tx = 0f; ty = 0f; rot = 0f; sc = 1.08f; invalidate(); return }
            tx = 1.3f * cos(a * 0.87f) / 100f
            ty = 1.5f * sin(a * 0.69f) / 100f
            rot = 0.08f * sin(a * 0.57f)
            sc = 1.08f + 0.018f * sin(a * 0.71f)
            invalidate()
        }

        override fun onDraw(cv: Canvas) {
            val w = width.toFloat(); val h = height.toFloat()
            val under = prev
            val top = cur
            val a = (k * 255).roundToInt()
            fun put(l: Layer, alpha: Int) { l.place(w, h); p.shader = l.shader; p.alpha = alpha; cv.drawRect(0f, 0f, w, h, p) }
            if (under != null) put(prevL ?: Layer(under).also { prevL = it }, 255)
            else if (top == null || a < 255) {
                cv.drawColor(0xFF1B1C21.toInt())
                p.alpha = 255
                for (g in arrayOf(shade, side)) if (g != null) { p.shader = g; cv.drawRect(0f, 0f, w, h, p) }
            }
            if (top != null && a > 0) put(curL ?: Layer(top).also { curL = it }, a)
        }
    }

    /** The soft cover of the field (Rust: encore-core field.rs), from a 192 px wide copy of the cover. */
    private fun soft(img: Bitmap, classic: Boolean, url: String = ""): Bitmap? = try { softOrNull(img, classic, url) } catch (e: Throwable) {
        com.megarohas.amtv.ui.Timeline.add("reproductor: fondo de color no calculado: ${e.javaClass.simpleName} ${e.message ?: ""}".take(140)); null
    }
    private fun softOrNull(img: Bitmap, classic: Boolean, url: String): Bitmap? {
        fun why(m: String): Bitmap? { com.megarohas.amtv.ui.Timeline.add("reproductor: fondo de color no calculado: $m"); return null }
        if (!Core.loaded) return why("núcleo nativo no cargado")
        val w = 192
        val h = (img.height * w / max(1, img.width).toFloat()).roundToInt().coerceIn(48, 384)
        // a software copy: a hardware bitmap can be neither scaled on the CPU nor read in place. When the copy can't be
        // had (some boxes refuse it), the cover's file is read again, small, in software — without a field the screen
        // kept the plain loading grey beside the cover, its tint falling into bands
        var src: Bitmap? = if (img.config == Bitmap.Config.HARDWARE) img.copy(Bitmap.Config.ARGB_8888, false) else img
        if (src == null && url.isNotEmpty()) src = try {
            val bytes = com.megarohas.amtv.media.NativeCache.get(url, 16L shl 20)
            android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, android.graphics.BitmapFactory.Options().apply { inSampleSize = 4; inPreferredConfig = Bitmap.Config.ARGB_8888 })
        } catch (e: Throwable) { null }
        if (src == null) return why("la portada no se pudo copiar para leerla")
        val small = Bitmap.createScaledBitmap(src, w, h, true)
        if (src !== img && src !== small) src.recycle()
        val seed = (Math.random() * Int.MAX_VALUE).toInt()
        val buf = java.nio.ByteBuffer.allocate(w * h * 4)
        small.copyPixelsToBuffer(buf)
        if (small !== img) small.recycle()
        val out = Core.softField(buf.array(), w, h, classic, seed) ?: return why("el cálculo nativo no devolvió nada")
        val b = Bitmap.createBitmap(576, 324, Bitmap.Config.ARGB_8888)
        b.copyPixelsFromBuffer(java.nio.ByteBuffer.wrap(out))
        return b
    }

    /** The cover for the left pane: cropped to fill, its right side faded across the screen (PANE_FADE). */
    private fun pane(img: Bitmap): Bitmap {
        val W = min(1280, (Theme.screenW * PANE).roundToInt())
        val H = min(1080, Theme.screenH)
        val b = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val sc = max(W / img.width.toFloat(), H / img.height.toFloat())
        val sw = W / sc; val sh = H / sc
        val src = Rect(((img.width - sw) / 2).roundToInt(), ((img.height - sh) / 2).roundToInt(), ((img.width + sw) / 2).roundToInt(), ((img.height + sh) / 2).roundToInt())
        c.drawBitmap(img, src, Rect(0, 0, W, H), Paint(Paint.FILTER_BITMAP_FLAG))
        val (stops, colors) = fadeStops()
        val g = Paint().apply {
            isDither = true
            shader = LinearGradient(0f, 0f, W / PANE, 0f, colors, stops, Shader.TileMode.CLAMP)
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        }
        c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), g)
        return b
    }

    private var plain: Bitmap? = null
    private fun plainField(): Bitmap? = plain ?: run {
        val g = Bitmap.createBitmap(192, 108, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF1B1C21.toInt()) }
        soft(g, false).also { plain = it; g.recycle() }
    }

    /** Developer bench: hides one of Now Playing's layers ("side", "shade") to see what each adds. */
    internal var debugHide: (String) -> Unit = {}
    /** Developer bench: an animated cover to use instead of looking one up (no account there), and the layers' state. */
    internal var debugMotion: String? = null
    internal var debugState: () -> String = { "" }

    /** Developer bench: the full layout's field and faded cover pane as drawn, for a given cover. */
    internal fun debugCompose(img: Bitmap): Bitmap {
        val W = Theme.screenW; val H = Theme.screenH
        val out = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(Color.BLACK)
        val fp = Paint(Paint.FILTER_BITMAP_FLAG)
        soft(img, false)?.let { f -> val ew = W * .04f; val eh = H * .04f; c.drawBitmap(f, null, RectF(-ew, -eh, W + ew, H + eh), fp) }
        c.drawBitmap(pane(img), null, Rect(0, 0, (W * PANE).roundToInt(), H), fp)
        return out
    }

    /** Classic: the cover as a square, centre-cropped, at most 1100 px (27.5% of the width). */
    private fun square(img: Bitmap): Bitmap {
        val side = min(1100, (Theme.screenW * .275f).roundToInt())
        val m = min(img.width, img.height)
        val src = Rect((img.width - m) / 2, (img.height - m) / 2, (img.width + m) / 2, (img.height + m) / 2)
        val b = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        Canvas(b).drawBitmap(img, src, Rect(0, 0, side, side), Paint(Paint.FILTER_BITMAP_FLAG))
        return b
    }

    // ---------------------------------------------------------------- pieces

    /** A round control (`.tb`): 84 u (big 108, small 70); "on" lighter; focus white, dark glyph, scale 1.14. */
    class Tb(c: Context, iconName: String, val size: String, private val std: Boolean = false) : FItem(c) {
        private val px = ui(if (std) (if (size == "big") 84f else 68f) else if (size == "big") 108f else if (size == "sm") 70f else 84f)
        private val ip = ui(if (std) (if (size == "big") 44f else 34f) else if (size == "big") 56f else if (size == "sm") 34f else 42f)
        private val iv = ImageView(c)
        private val base = if (std) (if (size == "big") 0xFF17131F.toInt() else Theme.white(.92f)) else if (size == "sm") Theme.white(.72f) else Theme.white(.92f)
        var on = false
            set(v) { field = v; paint() }

        init {
            setIcon(iconName)
            addView(iv, FrameLayout.LayoutParams(ip, ip, Gravity.CENTER))
            layoutParams = LinearLayout.LayoutParams(px, px)
            paint()
        }

        /** A new glyph (pause ↔ play) in the colour the button has now (dark on the white focused disc). */
        fun setIcon(name: String) { iv.setImageDrawable(Icons.drawable(name, ip, base)); if (isAttachedToWindow || focused) paint() }

        private fun paint() {
            if (std) {
                // the classic layout: flat discs, the big one white
                val bg = when { focused -> Theme.white(.98f); size == "big" -> Theme.white(.96f); on -> Theme.white(.34f); else -> Theme.white(.16f) }
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(bg) }
                outlineProvider = null
                (iv.drawable as? IconDrawable)?.color = if (focused || size == "big") 0xFF17131F.toInt() else if (on) Color.WHITE else base
                iv.invalidate()
                return
            }
            val bg = when { focused -> Theme.white(.95f); on -> Theme.white(.27f); else -> Theme.white(.13f) }
            // focused: 0 14u 36u rgba(0,0,0,.4)
            com.megarohas.amtv.ui.shaded(this, GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(bg); if (!focused) setStroke(1, if (on) Theme.white(.32f) else Theme.white(.14f)) },
                -1f, null, com.megarohas.amtv.ui.ShadowSpec(u(14f), u(36f), .4f)).set(focused, 180)
            (iv.drawable as? IconDrawable)?.color = if (focused) 0xFF0B0C10.toInt() else if (on) Color.WHITE else base
            iv.invalidate()
        }

        override fun focusChanged(on: Boolean) {
            animate().scaleX(if (on) 1.14f else 1f).scaleY(if (on) 1.14f else 1f).setDuration(180).start()
            elevation = if (on) u(14f) else 0f
            paint()
        }
    }

    /** Lays its children out with the space between them shared out (justify-content: space-between). */
    class Spread(c: Context) : RowLayout(c) {
        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            val n = childCount
            if (n == 0) return
            val total = (0 until n).sumOf { getChildAt(it).measuredWidth }
            val gap = if (n > 1) ((r - l) - total) / (n - 1f) else 0f
            var x = 0f
            for (i in 0 until n) {
                val v = getChildAt(i)
                val top = ((b - t) - v.measuredHeight) / 2
                v.layout(x.roundToInt(), top, x.roundToInt() + v.measuredWidth, top + v.measuredHeight)
                x += v.measuredWidth + gap
            }
        }
    }

    /** A column whose top and bottom fade out (the lyrics side's mask). */
    class Masked(c: Context) : Viewport(c), com.megarohas.amtv.ui.GlassMask {
        private val p = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
        override fun glassMask(c: Canvas, w: Int, h: Int) { c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p) }
        init { setLayerType(LAYER_TYPE_HARDWARE, null) }
        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
            p.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), intArrayOf(0, Color.argb(128, 0, 0, 0), Color.BLACK, Color.BLACK, 0),
                floatArrayOf(0f, .06f, .17f, .88f, 1f), Shader.TileMode.CLAMP)
        }
        override fun dispatchDraw(canvas: Canvas) {
            super.dispatchDraw(canvas)
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), p)
        }
    }

    /**
     * The "Обложка | Видео" switch (`.npsw`): a glass pill with a white knob under the side shown; OK slides the knob
     * to Video (.32 s, overshoot) and the video opens. Focus: scale 1.08 and a white ring.
     */
    class Switch(c: Context) : FRow(c) {
        private val a = seg(c, "songs", t("Обложка"))
        private val b = seg(c, "video", t("Видео"))
        private val row = LinearLayout(c)
        private var vid = false
        /** The knob's left edge from the row's (0: Cover, half the row: Video), drawn under the words. */
        private var knobX = 0f
        private val knobP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Theme.white(.95f) }
        private var knobAnim: android.animation.ValueAnimator? = null
        private lateinit var glassBg: com.megarohas.amtv.ui.GlassDrawable
        private lateinit var shade: com.megarohas.amtv.ui.Shade
        private val knobBox = Rect()
        private val knobShadow = com.megarohas.amtv.ui.ShadowSpec(u(4f), u(14f), .25f)

        private fun seg(c: Context, ic: String, word: String): LinearLayout = LinearLayout(c).apply {
            gravity = Gravity.CENTER
            setPadding(ui(26f), ui(11f), ui(26f), ui(11f))
            val iv = ImageView(c).apply { setImageDrawable(Icons.drawable(ic, ui(26f), Theme.white(.78f))) }
            addView(iv, LinearLayout.LayoutParams(ui(26f), ui(26f)).apply { marginEnd = ui(10f) })
            addView(text(24f, 650, Theme.white(.78f)).apply { text = word })
        }

        init {
            setWillNotDraw(false)
            setPadding(ui(6f), ui(6f), ui(6f), ui(6f))
            // blur(30u) saturate(1.6); 0 14u 40u rgba(0,0,0,.28) (focused 0 16u 44u .36); inset 0 1px 0 rgba(255,255,255,.22)
            glassBg = com.megarohas.amtv.ui.GlassDrawable(this, 1.6f, 0, u(30f), Theme.white(.22f)).apply { floating = true;
                orientation = GradientDrawable.Orientation.TOP_BOTTOM; colors = intArrayOf(Theme.white(.16f), Theme.white(.07f))
                cornerRadius = 999f; setStroke(1, Theme.white(.18f))
            }
            shade = com.megarohas.amtv.ui.shaded(this, glassBg, 999f, com.megarohas.amtv.ui.ShadowSpec(u(14f), u(40f), .28f), com.megarohas.amtv.ui.ShadowSpec(u(16f), u(44f), .36f))
            clipChildren = false
            elevation = u(14f)
            // both halves as wide as the wider of the two (a word is never cut), at least 150
            val free = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            a.measure(free, free); b.measure(free, free)
            val half = maxOf(ui(150f), a.measuredWidth, b.measuredWidth)
            row.addView(a, LinearLayout.LayoutParams(half, -2))
            row.addView(b, LinearLayout.LayoutParams(half, -2))
            addView(row, FrameLayout.LayoutParams(-2, -2))
            paintSegs()
        }

        /** Both halves stretched so the pill is exactly [w] wide (classic layout: as wide as the cover above). */
        fun fillTo(w: Int) {
            val half = (w - paddingLeft - paddingRight) / 2
            if (half <= 0) return
            for (seg in listOf(a, b)) (seg.layoutParams as LinearLayout.LayoutParams).width = half
            row.requestLayout()
        }

        private val knobF = RectF()
        override fun dispatchDraw(cv: Canvas) {
            val half = row.width / 2f
            if (half > 0) {
                val x = paddingLeft + (if (knobAnim?.isRunning == true) knobX else if (vid) half else 0f)
                val h = row.height.toFloat()
                knobBox.set(x.roundToInt(), paddingTop, (x + half).roundToInt(), (paddingTop + h).roundToInt())
                com.megarohas.amtv.ui.Shadows.draw(cv, knobBox, h / 2, knobShadow, 1f)   // the knob's 0 4u 14u .25
                knobF.set(x, paddingTop.toFloat(), x + half, paddingTop + h)
                cv.drawRoundRect(knobF, h / 2, h / 2, knobP)
            }
            super.dispatchDraw(cv)
        }

        private fun paintSegs() {
            for ((seg, on) in listOf(a to !vid, b to vid)) {
                val col = if (on) 0xFF17131F.toInt() else Theme.white(.78f)
                ((seg.getChildAt(0) as ImageView).drawable as? IconDrawable)?.color = col
                (seg.getChildAt(1) as TextView).setTextColor(col)
                seg.getChildAt(0).invalidate()
            }
        }

        fun setVideo(on: Boolean, animate: Boolean) {
            val half = row.width / 2f
            val from = if (vid) half else 0f
            vid = on
            knobAnim?.cancel()
            if (animate && half > 0) {
                knobAnim = android.animation.ValueAnimator.ofFloat(from, if (on) half else 0f).apply {
                    duration = 320
                    interpolator = android.view.animation.PathInterpolator(.3f, .9f, .3f, 1.1f)
                    addUpdateListener { knobX = it.animatedValue as Float; invalidate() }
                    start()
                }
            }
            paintSegs()
            invalidate()
        }

        /** The cover's tint under the switch's glass (rgba(--tint, .28)). */
        fun tint(rgb: IntArray) { glassBg.under = Color.argb(71, rgb[0], rgb[1], rgb[2]); invalidate() }

        override fun focusChanged(on: Boolean) {
            animate().scaleX(if (on) 1.08f else 1f).scaleY(if (on) 1.08f else 1f).setDuration(180).start()
            glassBg.setStroke(if (on) ui(3f) else 1, if (on) Theme.white(.55f) else Theme.white(.18f))
            shade.set(on, 180)
        }
    }

    private fun vnorm(t: String?): String = java.text.Normalizer.normalize((t ?: "").lowercase(), java.text.Normalizer.Form.NFD)
        .replace(Regex("[\\u0300-\\u036f]"), "")
        .replace(Regex("\\s*[(\\[].*?[)\\]]"), " ").replace(Regex("\\s+[-–—]\\s+.*$"), "").replace(Regex("\\s+-$"), "")
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

    /** The song's music video: the one Apple links, else a real match from searching music videos (official first). */
    private fun findVideo(id: String, np: Res): Res? {
        val linked = try { Res.data(Api.get("/v1/catalog/{sf}/songs/$id/music-videos", emptyMap(), 30 * 60_000L).await()) } catch (e: Throwable) { emptyList() }
        var vids = linked.filter { it.isVideo }
        val song = try { Res.data(Api.get("/v1/catalog/{sf}/songs/$id", linkedMapOf("include" to "albums,artists"), 30 * 60_000L).await()).firstOrNull() } catch (e: Throwable) { null }
        val title = song?.s("name")?.ifEmpty { null } ?: np.title
        val artist = song?.s("artistName")?.ifEmpty { null } ?: np.s("artistName")
        if (vids.isEmpty()) vids = searchVideos(title, artist)
        return pickVideo(vids, title)
    }

    private fun searchVideos(title: String, artist: String): List<Res> {
        val tt = vnorm(title); val ar = vnorm(artist)
        if (tt.isEmpty() || ar.isEmpty()) return emptyList()
        // every artist on the song ("A & B", "A, B y C", "A feat. B"): the video may be credited to any of them
        val artists = ar.split(Regex(" (?:feat|ft|featuring|with|con|and|y|e|x) | & |, ")).map { it.trim() }.filter { it.length > 1 }
        val raw = artist.split(Regex("\\s+(?:feat\\.?|ft\\.?|featuring|with|con)\\s+|\\s*&\\s*|\\s*,\\s*", RegexOption.IGNORE_CASE))[0].ifEmpty { artist }
        fun titlesOf(name: String) = (listOf(vnorm(name)) + name.split(Regex("\\s+[-–—]\\s+")).map { vnorm("$it -") }).filter { it.isNotEmpty() }
        fun sameArtist(xr: String) = artists.any { xr.contains(it) } || ar.contains(xr)
        val found = LinkedHashMap<String, Res>()
        for (term in listOf("$title $raw", title)) {
            try {
                val r = Api.get("/v1/catalog/{sf}/search", linkedMapOf("term" to term.take(120), "types" to "music-videos", "limit" to 25), 30 * 60_000L).await()
                for (x in Res.data(r.optJSONObject("results")?.optJSONObject("music-videos"))) {
                    if (titlesOf(x.s("name")).contains(tt) && sameArtist(vnorm(x.s("artistName")))) found[x.id] = x
                }
            } catch (e: Throwable) {}
            if (found.isNotEmpty()) break
        }
        return found.values.toList()
    }

    /** Official first; lyric videos, visualizers, live versions only when nothing else; ties: the song's own title. */
    private fun pickVideo(list: List<Res>, songName: String): Res? {
        val name = songName.lowercase().replace(Regex("\\s*[(\\[].*$"), "").trim()
        val KIND = listOf(
            Regex("lyric|letra|paroles|liedtext|歌詞|가사|歌词", RegexOption.IGNORE_CASE) to 40,
            Regex("visuali[sz]er|visualizador|audio(?! ?visual)|sped up|slowed|8d", RegexOption.IGNORE_CASE) to 30,
            Regex("\\blive\\b|en vivo|ao vivo|en directo|session|acoustic|acústic|performance|behind|making of|teaser|trailer", RegexOption.IGNORE_CASE) to 20,
            Regex("vertical", RegexOption.IGNORE_CASE) to 10,
        )
        fun score(x: Res): Int {
            val t = x.s("name")
            var sc = KIND.filter { it.first.containsMatchIn(t) }.sumOf { it.second }
            if (Regex("official (music )?video|video oficial|videoclip oficial", RegexOption.IGNORE_CASE).containsMatchIn(t)) sc -= 5
            if (name.isNotEmpty() && t.lowercase().replace(Regex("\\s*[(\\[].*$"), "").trim() != name) sc += 3
            return sc
        }
        return list.filter { it.isVideo }.withIndex().sortedWith(compareBy({ score(it.value) }, { it.index })).firstOrNull()?.value
    }

    // ---------------------------------------------------------------- the screen

    fun build(s: Screen) {
        s.full = true
        s.ghostNav = true
        s.page.setPadding(0, 0, 0, 0)
        s.fixed = true
        val W = Theme.screenW.toFloat()
        val c = Tv.act

        // The layout: full (the cover owns the left of the screen) or classic (Apple TV's lyrics screen: a rounded
        // cover on the left with title and artist under it, the controls bottom right without glass).
        val std = !com.megarohas.amtv.data.Prefs.bool("full")
        val H = Theme.screenH.toFloat()
        val cs = (W * .275f).roundToInt(); val cl = (W * .095f).roundToInt(); val ct = (H * .205f).roundToInt()

        // layers, bottom to top: field, cover panes (classic: the cover box), scrim, page
        val field = Field(c, std)                               // with the shade and the side tint in it
        s.opaque = true
        s.el.addView(field, 0, FrameLayout.LayoutParams(-1, -1))
        fun rounded(v: View) {
            v.clipToOutline = true
            v.outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(view: View, o: android.graphics.Outline) { o.setRoundRect(0, 0, view.width, view.height, u(16f)) }
            }
        }
        val paneA = ImageView(c).apply { scaleType = if (std) ImageView.ScaleType.CENTER_CROP else ImageView.ScaleType.FIT_XY; alpha = 0f }
        val paneB = ImageView(c).apply { scaleType = if (std) ImageView.ScaleType.CENTER_CROP else ImageView.ScaleType.FIT_XY; alpha = 0f }
        val coverBox = FrameLayout(c)
        if (std) {
            rounded(paneA); rounded(paneB)
            coverBox.addView(paneA, FrameLayout.LayoutParams(-1, -1))
            coverBox.addView(paneB, FrameLayout.LayoutParams(-1, -1))
            // the shadow under the cover (0 30 90 u black 50%) and a hairline
            coverBox.background = GradientDrawable().apply { cornerRadius = u(16f); setColor(0xFF1B1C21.toInt()); setStroke(1, Theme.white(.06f)) }
            coverBox.outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(view: View, o: android.graphics.Outline) { o.setRoundRect(0, 0, view.width, view.height, u(16f)) }
            }
            coverBox.elevation = u(30f)
            s.el.addView(coverBox, 1, FrameLayout.LayoutParams(cs, cs).apply { leftMargin = cl; topMargin = ct })
        } else {
            s.el.addView(paneA, 1, FrameLayout.LayoutParams((W * PANE).roundToInt(), -1))
            s.el.addView(paneB, 2, FrameLayout.LayoutParams((W * PANE).roundToInt(), -1))
        }
        var tintRgb = intArrayOf(22, 24, 44)
        var accRgb = intArrayOf(255, 255, 255)
        debugHide = { n -> field.hide(n) }
        // classic: a darker band at the bottom while the controls show
        val scrimB = View(c).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0, Theme.black(.4f)))
            visibility = if (std) View.VISIBLE else View.GONE
        }
        s.el.addView(scrimB, if (std) 2 else 3, FrameLayout.LayoutParams(-1, (H * .36f).roundToInt(), Gravity.BOTTOM))

        // head: title, artist, Dolby Atmos
        val ti = text(if (std) 36f else 39f, 700, Color.WHITE).apply { setShadowLayer(u(14f), 0f, 2f, Theme.black(.35f)); letterSpacing = -0.01f; Theme.lineBox(this, u(if (std) 44f else 46f), 2f, u(6f)) }
        val ar = text(if (std) 30f else 26f, 500, if (std) Theme.white(.66f) else Theme.white(.82f))
        Theme.lineBox(ar, u(if (std) 38f else 34f), 1f, 3f)           // `.ar`: line-height 34u (38u classic), padding 1px 0 3px
        val atmos = ImageView(c).apply { setImageDrawable(AtmosLogo(Theme.white(.78f))); visibility = View.GONE }
        val head = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; setLayerType(View.LAYER_TYPE_HARDWARE, null) }
        if (std) { ti.gravity = Gravity.CENTER_HORIZONTAL; ar.gravity = Gravity.CENTER_HORIZONTAL }
        head.addView(ti, LinearLayout.LayoutParams(-1, -2))
        val sub = LinearLayout(c).apply { gravity = if (std) Gravity.CENTER else Gravity.CENTER_VERTICAL }
        sub.addView(ar, LinearLayout.LayoutParams(-2, -2, 0f))
        // `.ar { flex: 0 1 auto; min-width: 0 }`: a long artist name gives way (ellipsis) so the logo stays beside it
        val headW = if (std) cs.toFloat() else W - W * .585f - u(70f)
        val arRoom = (headW - u(26f) * AtmosLogo.RATIO - u(if (std) 16f else 20f)).roundToInt()
        ar.maxWidth = headW.roundToInt()
        sub.addView(atmos, LinearLayout.LayoutParams((u(26f) * AtmosLogo.RATIO).roundToInt(), ui(26f)).apply { marginStart = ui(if (std) 16f else 20f) })
        head.addView(sub, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui(2f) })

        // the right-hand column: Up next (lyrics come in stage 4)
        val right = Masked(c)
        val col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; setPadding(ui(70f), 0, ui(40f), 0) }
        // (Up next sits on the page itself, beside the lyrics' column: placed by what is around it, not faded by
        // the lyrics' soft edges)

        // controls
        val bFav = Tb(c, "favorite", "sm", std)
        val bShuffle = Tb(c, "shuffle", "sm", std)
        val bPrev = Tb(c, "prev", "", std)
        val bPlay = Tb(c, "pause", "big", std)
        val bNext = Tb(c, "next", "", std)
        val bRepeat = Tb(c, "repeat", "sm", std)
        val bLyr = Tb(c, "lyrics", "sm", std)
        val bQueue = Tb(c, "queue", "sm", std)
        val bMore = Tb(c, "more", "sm", std)
        val tr: RowLayout = if (std) RowLayout(c).apply { gravity = Gravity.END or Gravity.CENTER_VERTICAL } else Spread(c)
        val tr2 = RowLayout(c).apply { gravity = Gravity.END or Gravity.CENTER_VERTICAL }
        fun put(row: RowLayout, b: Tb) {
            val lp = b.layoutParams as LinearLayout.LayoutParams
            if (std && row.childCount > 0) lp.marginStart = ui(28f)
            row.addView(b, lp)
        }
        if (std) {
            for (b in listOf(bFav, bShuffle, bPrev, bPlay, bNext, bRepeat)) put(tr, b)
            for (b in listOf(bLyr, bQueue, bMore)) put(tr2, b)
        } else for (b in listOf(bFav, bShuffle, bPrev, bPlay, bNext, bRepeat, bLyr, bMore)) put(tr, b)
        val fill = View(c).apply { background = GradientDrawable().apply { setColor(Theme.white(.96f)); cornerRadius = 999f }; pivotX = 0f; scaleX = 0f }
        val bar = FrameLayout(c).apply { background = com.megarohas.amtv.ui.Rounded().apply { setColor(if (std) Theme.white(.22f) else Theme.white(.28f)); cornerRadius = 999f }; clipToOutline = true }
        bar.addView(fill, FrameLayout.LayoutParams(-1, -1))
        val tSize = if (std) 26f else 22f
        val tColor = if (std) Theme.white(.66f) else Theme.white(.72f)
        val tNow = text(tSize, 500, tColor).apply { fontFeatureSettings = "tnum"; text = "0:00" }
        val tDur = text(tSize, 500, tColor).apply { fontFeatureSettings = "tnum"; text = "0:00"; gravity = Gravity.END }
        val pr = FRow(c)
        val prCol = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; setPadding(0, ui(10f), 0, ui(10f)) }
        val barH = max(3, ui(if (std) 9f else 7f))
        val barHf = max(3, ui(if (std) 14f else 13f))
        prCol.addView(bar, LinearLayout.LayoutParams(-1, barH))
        val tm = LinearLayout(c)
        tm.addView(tNow, LinearLayout.LayoutParams(0, -2, 1f)); tm.addView(tDur, LinearLayout.LayoutParams(0, -2, 1f))
        prCol.addView(tm, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui(10f) })
        pr.addView(prCol, FrameLayout.LayoutParams(-1, -2))
        val foot = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            if (!std) { setPadding(ui(40f), ui(34f), ui(40f), ui(26f)); elevation = u(26f) }
        }
        // the "Cover | Video" switch, when the song has a music video
        val sw = Switch(c)
        sw.visibility = View.INVISIBLE
        fun footBg() {
            if (std) {
                // the fill runs from the accent colour to white
                fill.background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(
                    Color.argb(250, accRgb[0], accRgb[1], accRgb[2]), Theme.white(.96f))).apply { cornerRadius = 999f }
                return
            }
            // frosted glass: what is behind (cover, field, lyrics) blurred, the cover's tint, a light gradient
            // `.foot`: blur(40u) saturate(1.7) under rgba(tint,.3) and a white .17→.07 gradient, 1 px white .2 border,
            // 0 26u 80u rgba(0,0,0,.36) and inset 0 1px 0 rgba(255,255,255,.3)
            com.megarohas.amtv.ui.shaded(foot, com.megarohas.amtv.ui.GlassDrawable(foot, 1.7f, Color.argb(77, tintRgb[0], tintRgb[1], tintRgb[2]), u(40f), Theme.white(.3f)).apply { floating = true;
                orientation = GradientDrawable.Orientation.TOP_BOTTOM; colors = intArrayOf(Theme.white(.17f), Theme.white(.07f))
                cornerRadius = u(54f); setStroke(1, Theme.white(.2f))
            }, u(54f), com.megarohas.amtv.ui.ShadowSpec(u(26f), u(80f), .36f), null)
            sw.tint(tintRgb)
        }
        footBg()
        if (std) {
            foot.addView(tr, LinearLayout.LayoutParams(-1, ui(84f)))
            foot.addView(pr, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui(14f) })
            foot.addView(tr2, LinearLayout.LayoutParams(-1, ui(68f)).apply { topMargin = ui(10f) })
        } else {
            foot.addView(tr, LinearLayout.LayoutParams(-1, ui(108f)))
            foot.addView(pr, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui(26f) })
        }

        val clock = text(30f, 500, Theme.white(.8f)).apply { setLayerType(View.LAYER_TYPE_HARDWARE, null) }
        if (std) clock.visibility = View.GONE
        val empty = text(36f, 400, Theme.white(.5f)).apply { text = t("Сейчас ничего не играет"); gravity = Gravity.CENTER }

        val page = FrameLayout(c)
        if (std) {
            page.addView(head, FrameLayout.LayoutParams(cs, -2).apply { leftMargin = cl; topMargin = ct + cs + ui(30f) })
            page.addView(right, FrameLayout.LayoutParams((W - (W * .437f - u(70f)) - (W * .045f - u(40f))).roundToInt(), (H * (1 - .30f - .03f)).roundToInt()).apply {
                leftMargin = (W * .437f - u(70f)).roundToInt(); topMargin = (H * .30f).roundToInt()
            })
            page.addView(col, FrameLayout.LayoutParams((right.layoutParams as FrameLayout.LayoutParams).width, -2).apply { leftMargin = (right.layoutParams as FrameLayout.LayoutParams).leftMargin })
            page.addView(sw, FrameLayout.LayoutParams(cs, -2).apply { leftMargin = cl; topMargin = ct - ui(96f) })
            sw.fillTo(cs)
            page.addView(foot, FrameLayout.LayoutParams((W - cl - W * .045f).roundToInt(), -2, Gravity.BOTTOM).apply {
                leftMargin = cl; bottomMargin = ui(44f)
            })
        } else {
            page.addView(head, FrameLayout.LayoutParams((W - W * .585f - u(70f)).roundToInt(), -2).apply { leftMargin = (W * .585f).roundToInt(); topMargin = ui(112f) })
            page.addView(right, FrameLayout.LayoutParams((W - (W * .585f - u(70f)) - (W * .039f - u(40f))).roundToInt(), -1).apply {
                leftMargin = (W * .585f - u(70f)).roundToInt(); topMargin = ui(228f)
            })
            page.addView(col, FrameLayout.LayoutParams((right.layoutParams as FrameLayout.LayoutParams).width, -2).apply { leftMargin = (right.layoutParams as FrameLayout.LayoutParams).leftMargin })
            page.addView(sw, FrameLayout.LayoutParams(-2, -2).apply { leftMargin = (W * .585f).roundToInt(); topMargin = ui(34f) })
            page.addView(foot, FrameLayout.LayoutParams((W - (W * .585f - u(40f)) - (W * .039f - u(40f))).roundToInt(), -2, Gravity.BOTTOM).apply {
                leftMargin = (W * .585f - u(40f)).roundToInt(); bottomMargin = ui(48f)
            })
            page.addView(clock, FrameLayout.LayoutParams(-2, -2, Gravity.END).apply { rightMargin = ui(56f); topMargin = ui(48f) })
        }
        page.addView(empty, FrameLayout.LayoutParams(-1, -1))
        s.page.addView(page, LinearLayout.LayoutParams(-1, Theme.screenH))

        // ---- state
        val P = Playback
        var itemKey = ""
        var favId = ""
        var idle = false
        var video: Res? = null
        var idleTimer: Runnable? = null
        var hasAtmos = false
        var fileWords = false

        fun sync() {
            bShuffle.on = P.shuffle == 1
            bRepeat.on = P.repeat != 0
            bPlay.setIcon(if (P.state == 2) "pause" else "play")
            empty.visibility = if (P.item == null) View.VISIBLE else View.GONE
            head.visibility = if (P.item == null) View.INVISIBLE else View.VISIBLE
            // the song itself has Atmos (its traits, or the best-matching catalogue edit), and the player has not
            // gone over to AAC for it
            atmos.visibility = if (P.item != null && hasAtmos && !P.noAtmos) View.VISIBLE else View.GONE
            ar.maxWidth = if (atmos.visibility == View.VISIBLE) arRoom else headW.roundToInt()
        }

        // ---- playback clock: anchored to the player, interpolated between its updates; never steps back by a correction
        var anchorPos = 0.0; var anchorWall = 0L; var shownPos = -1.0
        var scrubTo: Double? = null; var scrubTimer: Runnable? = null; var seekingTo: Double? = null; var seekUntil = 0L
        fun pos() = anchorPos + if (P.state == 2) (SystemClock.uptimeMillis() - anchorWall).toDouble() else 0.0
        fun anchor(ms: Double? = null) { anchorPos = ms ?: P.time * 1000; anchorWall = SystemClock.uptimeMillis() }
        fun shown(): Double {
            val p = pos()
            if (seekingTo == null && shownPos >= 0 && p < shownPos && shownPos - p < 1500) return shownPos
            shownPos = p
            return p
        }
        var lastFill = -1f
        fun paintProgress() {
            if (scrubTo != null || idle) return
            val dur = P.duration * 1000
            val at = shown()
            val f = if (dur > 0) min(1.0, at / dur).toFloat() else 0f
            if (abs(f - lastFill) * 320 >= 0.25f) { lastFill = f; fill.scaleX = f }
            val now = Res.dur(at.toLong())
            if (tNow.text != now) tNow.text = now
            val left = if (dur > 0) "-" + Res.dur(max(0.0, dur - at).toLong()) else ""
            if (tDur.text != left) tDur.text = left
        }
        anchor()

        // ---- lyrics (switched on by default; the button swaps them with Up next)
        val rightTop = if (std) H * .30f else u(228f)
        // the clock the progress bar shows: it never steps back between the player's reports (pos() can, by a few
        // tenths of a second each time it is corrected, and a word half filled went dim and lit again: the flicker)
        val lyr = LyricsPane(c, std, { shown() }, { P.state == 2 }, { H * (if (std) .47f else .38f) - rightTop })
        right.addView(lyr, FrameLayout.LayoutParams(-1, -2))
        var showLyr = com.megarohas.amtv.data.Prefs.raw().getString("lyricsPane", "1") != "0"
        var lyrSeq = 0

        pr.onKey = key@{ k ->
            if (k != "left" && k != "right") return@key false
            val dur = P.duration
            if (dur <= 0) return@key true
            val from = scrubTo ?: seekingTo ?: (pos() / 1000)
            val to = (from + if (k == "right") 5 else -5).coerceIn(0.0, dur - 1)
            scrubTo = to
            fill.animate().scaleX((to / dur).toFloat()).setDuration(250).start()
            tNow.text = Res.dur((to * 1000).toLong())
            tDur.text = "-" + Res.dur(((dur - to) * 1000).toLong())
            Async.cancel(scrubTimer)
            scrubTimer = Async.later(600) {
                val tt = scrubTo ?: return@later
                scrubTo = null
                seekingTo = tt; seekUntil = SystemClock.uptimeMillis() + 6000
                anchor(tt * 1000); shownPos = -1.0
                P.seekTo(tt)
                lastFill = -1f; paintProgress()
                lyr.resync()
            }
            true
        }
        pr.onOk = { P.toggle() }
        pr.onFocusIn = { bar.layoutParams = (bar.layoutParams as LinearLayout.LayoutParams).also { it.height = barHf } }
        pr.onBlur = { bar.layoutParams = (bar.layoutParams as LinearLayout.LayoutParams).also { it.height = barH } }

        // ---- idle chrome: the controls fade after a while; the first key only brings them back
        // (while they slide and fade, the glass under them keeps the picture it has: under its blur nothing is seen to
        // stop, and the frames that move are spared the work)
        fun goIdle() {
            idle = true
            com.megarohas.amtv.ui.Gpu.still(900)
            foot.animate().alpha(0f).translationY(u(26f)).setDuration(900).withEndAction { if (idle) foot.visibility = View.INVISIBLE }.start()
            clock.animate().alpha(0f).setDuration(900).start()
            scrimB.animate().alpha(0f).setDuration(900).start()
            if (sw.visibility == View.VISIBLE) sw.animate().alpha(0f).setDuration(900).withEndAction { if (idle) sw.visibility = View.INVISIBLE }.start()
            if (FocusPath.inside(s.el)) Tv.focus(bPlay)
        }
        fun wake() {
            if (idle) com.megarohas.amtv.ui.Gpu.still(450)
            idle = false
            foot.visibility = View.VISIBLE
            foot.animate().alpha(1f).translationY(0f).setDuration(450).setInterpolator(android.view.animation.PathInterpolator(.2f, .8f, .2f, 1f)).start()
            clock.animate().alpha(1f).setDuration(450).start()
            scrimB.animate().alpha(1f).setDuration(450).start()
            if (video != null) { sw.visibility = View.VISIBLE; sw.animate().alpha(1f).setDuration(450).start() }
            lastFill = -1f; paintProgress()
            Async.cancel(idleTimer)
            idleTimer = Async.later(if (Tv.cur === pr) 15000 else CHROME_MS) { goIdle() }
        }
        s.onKey = key@{ k ->
            if (k == "back") return@key false
            if (idle) {
                if (k == "left" || k == "right") {                  // controls hidden: arrows switch tracks
                    if (k == "right") P.next() else P.prev()
                    return@key true
                }
                wake()
                return@key k == "ok" || k == "hold"                // OK only shows them; up/down also move on
            }
            wake()
            false
        }

        // ---- buttons
        bShuffle.onOk = { P.shuffle = if (P.shuffle == 1) 0 else 1; sync(); Tv.toast(if (P.shuffle == 1) t("Перемешивание включено") else t("Перемешивание выключено")) }
        bPrev.onOk = { P.prev() }
        bPlay.onOk = { P.toggle() }
        bNext.onOk = { P.next() }
        bRepeat.onOk = {
            P.repeat = (P.repeat + 1) % 3; sync()
            Tv.toast(listOf(t("Повтор выключен"), t("Повтор песни"), t("Повтор всего"))[P.repeat])
        }
        bFav.onOk = fav@{
            if (favId.isEmpty()) return@fav
            val on = !bFav.on
            Actions.setFavorite(favId, on).then {
                bFav.on = on
                Tv.toast(if (on) t("Добавлено в избранное") else t("Убрано из избранного"))
            }.catch { e -> Tv.toast(t("Не получилось: ") + Res.plain(e.toString())) }
        }
        var reload: () -> Unit = {}
        fun setLyr(on: Boolean) {
            showLyr = on
            com.megarohas.amtv.data.Prefs.raw().edit().putString("lyricsPane", if (on) "1" else "0").apply()
            bLyr.on = on; bQueue.on = !on
            reload()
        }
        bLyr.on = showLyr
        bQueue.on = !showLyr
        bLyr.onOk = { if (std) setLyr(true) else setLyr(!showLyr) }
        bQueue.onOk = { setLyr(false) }

        // ---- the catalogue's view of the song playing (for "•••")
        var songInfo: Triple<Res?, Res?, List<Res>>? = null
        sw.onOk = ok@{
            val v = video ?: return@ok
            val snap = P.snapshot()
            sw.setVideo(true, true)
            Async.later(300) {
                Tv.open("video", mapOf("item" to v, "resume" to snap))
                Async.later(900) { Tv.toast(t("«Назад» — вернуться к песне")) }
                Async.later(600) { sw.setVideo(false, false) }
            }
        }
        bMore.onOk = more@{
            val np = P.item ?: return@more
            val items = ArrayList<Tv.MenuItem>()
            if (favId.isNotEmpty()) items.add(Tv.MenuItem(t("Создать станцию")) { Actions.play(Res(org.json.JSONObject().put("type", "stations").put("id", "ra.$favId"))) })
            songInfo?.second?.let { al -> items.add(Tv.MenuItem(t("Перейти к альбому")) { Tv.open("album", mapOf("item" to al)) }) }
            val arts = songInfo?.third ?: emptyList()
            if (arts.isNotEmpty()) items.add(Tv.MenuItem(t("Перейти к артисту")) {
                if (arts.size == 1) Tv.open("artist", mapOf("item" to arts[0]))
                else Tv.menu(t("Артист"), arts.map { x -> Tv.MenuItem(x.s("name")) { Tv.open("artist", mapOf("item" to x)) } })
            })
            items.add(Tv.MenuItem(t("Показать авторов")) { credits(np, songInfo) })
            Tv.menu(np.title, items)
        }

        /**
         * Only the songs that fit whole: under the title and above the controls (they used to run on under the panel),
         * or, in the classic layout, centred beside the cover. Measured once laid out; the rest are taken off.
         */
        fun placeUpNext(card: LinearLayout) {
            if (col.visibility != View.VISIBLE || col.childCount < 2 || card.childCount == 0) { col.alpha = 1f; return }
            val at = IntArray(2)
            fun top(v: View): Float { v.getLocationInWindow(at); return at[1] - v.translationY }
            val base = top(col)                                        // the column's own top on screen
            val headerH = col.getChildAt(0).height + ui(24f)
            val pad = card.paddingTop + card.paddingBottom
            val items = (0 until card.childCount).map { card.getChildAt(it).height }
            val footTop = top(foot)
            fun blk(n: Int) = headerH + pad + items.take(n).sum()
            var n: Int
            val y: Float
            if (std) {
                val centre = top(coverBox) + coverBox.height / 2f
                val lo = top(head) - u(30f)                             // never down to the title under the cover
                n = minOf(4, items.size)
                while (n > 1 && (centre - blk(n) / 2f < u(40f) || centre + blk(n) / 2f > minOf(lo, footTop - u(30f)))) n--
                y = (centre - blk(n) / 2f).coerceAtLeast(u(40f))
            } else {
                y = top(head) + head.height + u(44f)
                n = items.size
                while (n > 1 && y + blk(n) > footTop - u(36f)) n--
            }
            while (card.childCount > n) card.removeViewAt(card.childCount - 1)
            col.translationY = y - base
            col.animate().alpha(1f).setDuration(220).start()
        }

        fun upNext() {
            lyr.clear()
            col.visibility = View.VISIBLE
            col.removeAllViews()
            val next = P.items.drop(P.position + 1).take(6)
            if (next.isEmpty()) return
            col.addView(text(24f, 700, Theme.white(.54f)).apply { text = t("Далее").uppercase(); letterSpacing = .09f },
                LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ui(24f) })
            // the songs on a glass card, like the controls' panel (the cover's tint under a light frost)
            val card = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; setPadding(ui(36f), ui(18f), ui(36f), ui(18f)) }
            com.megarohas.amtv.ui.shaded(card, com.megarohas.amtv.ui.GlassDrawable(card, 1.7f, Color.argb(77, tintRgb[0], tintRgb[1], tintRgb[2]), u(40f), Theme.white(.3f)).apply { floating = true;
                orientation = GradientDrawable.Orientation.TOP_BOTTOM; colors = intArrayOf(Theme.white(.17f), Theme.white(.07f))
                cornerRadius = u(40f); setStroke(1, Theme.white(.2f))
            }, u(40f), com.megarohas.amtv.ui.ShadowSpec(u(26f), u(80f), .3f), null)
            for (it in next) {
                val qi = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; setPadding(0, ui(14f), 0, ui(14f)) }
                qi.addView(text(36f, 700, Theme.white(.92f)).apply { text = it.title; Theme.lineBox(this, u(36f) * 1.25f) })
                qi.addView(text(26f, 500, Theme.white(.58f)).apply { text = it.s("artistName") }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 2 })
                card.addView(qi)
            }
            col.addView(card, LinearLayout.LayoutParams(-1, -2).apply { marginStart = -ui(36f) })
            col.alpha = 0f
            col.post { placeUpNext(card) }
        }


        // ---- the cover and the colour field; then the exact edition's sharpest still and its animated cover
        var front = paneA
        var artFor = ""
        var motionView: MotionView? = null
        // the animated cover's box: faded to the right exactly like the still panes (no copy of the field over it)
        val motionPane = object : FrameLayout(c), com.megarohas.amtv.ui.GlassMask {
            private val mask = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN); isDither = true }
            override fun glassMask(c: Canvas, w: Int, h: Int) { c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), mask) }
            init { setLayerType(LAYER_TYPE_HARDWARE, null) }
            override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
                val (stops, colors) = fadeStops()
                mask.shader = LinearGradient(0f, 0f, w / PANE, 0f, colors, stops, Shader.TileMode.CLAMP)
            }
            override fun dispatchDraw(cv: Canvas) {
                super.dispatchDraw(cv)
                cv.drawRect(0f, 0f, width.toFloat(), height.toFloat(), mask)
            }
        }
        val ring = com.megarohas.amtv.ui.BusySpinner(c, 84, false).apply { background = null; visibility = View.GONE }
        debugState = {
            val mv = motionView
            "panes A=${paneA.alpha} B=${paneB.alpha} (z ${s.el.indexOfChild(paneA)},${s.el.indexOfChild(paneB)}) · video alpha=${mv?.alpha} visible=${mv?.isShown} z ${s.el.indexOfChild(motionPane)} · esperando=${ring.isShown}"
        }
        if (!std) {
            // under the page (lyrics, buttons): nothing of the cover may ever cover the text
            s.el.addView(motionPane, s.el.indexOfChild(scrimB), FrameLayout.LayoutParams((W * PANE).roundToInt(), -1))
            s.el.addView(ring, s.el.indexOfChild(scrimB), FrameLayout.LayoutParams(ui(84f), ui(84f)).apply { leftMargin = (W * .31f - u(42f)).roundToInt(); topMargin = (H * .5f - u(42f)).roundToInt() })
        }
        var waiting = false
        var waitTimer: Runnable? = null
        var lastSoft: Bitmap? = null
        var curArtUrl = ""
        var motionFor = ""
        fun front() {
            if (std) return
            motionPane.bringToFront(); ring.bringToFront(); scrimB.bringToFront(); s.page.bringToFront()
        }
        fun showImg(img: Bitmap, ambient: Boolean = true) {
            val back = if (front === paneA) paneB else paneA
            val old = front
            val u = curArtUrl
            Task.run { Pair(if (std) square(img) else pane(img), if (ambient) soft(img, std, u) else null) }.then { (pb, sf) ->
                back.setImageBitmap(pb)
                back.bringToFront()
                front()
                back.animate().alpha(1f).setDuration(900).start()
                Async.later(1000) { if (front !== old) old.alpha = 0f }
                front = back
                if (sf != null) { lastSoft = sf; field.set(sf) }
            }
        }
        fun setWaiting(on: Boolean) {
            waiting = on
            ring.visibility = if (on) View.VISIBLE else View.GONE
            ring.show(on)
            if (!on) Async.cancel(waitTimer)
        }
        fun dropVideo() {
            motionView?.let { it.stop(); (it.parent as? android.view.ViewGroup)?.removeView(it) }
            motionView = null
        }
        /** No animated cover (or it failed): the still, and the field made from it. */
        fun fallbackStill(key: String) {
            if (itemKey != key) return
            val wasWaiting = waiting
            setWaiting(false)
            if (!wasWaiting && (paneA.alpha > 0f || paneB.alpha > 0f)) return
            val url = curArtUrl
            Images.load(url).then { img -> if (itemKey == key && curArtUrl == url) showImg(img, lastSoft == null || wasWaiting) }
        }
        fun hqStill(np: Res, key: String) {
            com.megarohas.amtv.ui.Motion.still(np).then { urls ->
                fun next(i: Int) {
                    val u = urls.getOrNull(i) ?: return
                    if (itemKey != key) return
                    Images.load(u).then { img -> if (itemKey == key && !waiting) showImg(img, false) }.catch { next(i + 1) }
                }
                next(0)
            }
        }
        fun startMotion(np: Res, key: String) {
            if (!com.megarohas.amtv.data.Prefs.bool("anim") || motionView != null) { if (motionView == null) fallbackStill(key); return }
            (debugMotion?.let { Task.of<String?>(it) } ?: com.megarohas.amtv.ui.Motion.motion(np)).then { url ->
                if (url == null) { com.megarohas.amtv.ui.Timeline.add("portada (reproductor): esta canción no tiene"); fallbackStill(key); return@then }
                if (itemKey != key || motionView != null || s.closed) return@then
                motionFor = url
                val mv = MotionView(c, if (std) u(16f) else 0f).apply { fadeMs = 900 }
                motionView = mv
                if (std) coverBox.addView(mv, FrameLayout.LayoutParams(-1, -1))
                else { motionPane.addView(mv, FrameLayout.LayoutParams(-1, -1)); front() }
                mv.onFail = { if (motionView === mv) { dropVideo(); fallbackStill(key) } }
                mv.onPlaying = playing@{
                    if (motionView !== mv || itemKey != key || std) return@playing
                    // the still under the video goes once the video is in: left there (shown while the screen was
                    // hidden), its own faded edge and the video's, cropped differently, showed through each other as a ghost
                    for (p in arrayOf(paneA, paneB)) if (p.alpha > 0f) p.animate().alpha(0f).setStartDelay(950).setDuration(250).start()
                    // nothing was drawn while the cover was looked for: the field is made once, from a frame of the video
                    fun withField(sf: Bitmap) {
                        lastSoft = sf; field.set(sf)
                        setWaiting(false)
                    }
                    val have = lastSoft
                    if (!waiting && have != null) { withField(have); return@playing }
                    // a frame a moment after the first one is on the texture; else the still's colours
                    Async.later(250) {
                        if (motionView !== mv || itemKey != key) return@later
                        val fr = mv.frame(384)
                        Task.run { fr?.let { soft(it, false) } }.then { sf ->
                            if (motionView !== mv || itemKey != key) return@then
                            if (sf != null) withField(sf)
                            else Images.load(curArtUrl).map { soft(it, false) }.then { s2 -> if (s2 != null && motionView === mv) withField(s2) }
                        }
                    }
                }
                mv.play(url, "player")
            }.catch { e -> com.megarohas.amtv.ui.Timeline.add("portada (reproductor): error ${e.message ?: ""}".take(100)); fallbackStill(key) }
        }
        fun paintArtwork(x: Res) {
            val art = x.artwork
            val raw = Theme.parse(Res.color(art), 0xFF1C1C1E.toInt())
            val rgb = intArrayOf(Color.red(raw), Color.green(raw), Color.blue(raw))
            val mx = rgb.max() / 255f
            tintRgb = if (mx >= .52f) rgb else IntArray(3) { min(255, (rgb[it] * (.52f / max(mx, .1f))).roundToInt()) }
            accRgb = IntArray(3) { (tintRgb[it] + (255 - tintRgb[it]) * .6f).roundToInt() }
            lyr.acc = accRgb
            field.tint = tintRgb; footBg()
            val url = Res.art(art, 1080, 1080)
            if (url.isEmpty() || url == artFor) return
            artFor = url
            curArtUrl = url
            dropVideo()
            motionFor = ""
            lastSoft = null
            val key = itemKey
            if (!std && com.megarohas.amtv.data.Prefs.bool("anim")) {
                // full screen with animated covers on: while the cover is looked for, only dark grey and a ring
                // the loading grey as a field of its own (with its grain): flat, the tint over it fell into bands
                plainField()?.let { field.setNow(it) } ?: field.clear()
                paneA.animate().cancel(); paneB.animate().cancel(); paneA.alpha = 0f; paneB.alpha = 0f
                setWaiting(true)
                Async.cancel(waitTimer)
                waitTimer = Async.later(25000) { fallbackStill(key) }
                Async.later(400) { if (itemKey == key) startMotion(x, key) }
                return
            }
            setWaiting(false)
            Async.later(400) { if (itemKey == key) { hqStill(x, key); startMotion(x, key) } }
            Images.load(url).then { b -> if (artFor == url) showImg(b) }
        }

        fun loadLyrics() {
            val mine = ++lyrSeq
            lyr.clear()
            val np = P.item ?: return
            if (!showLyr) { upNext(); return }
            col.visibility = View.GONE
            fileWords = false
            com.megarohas.amtv.data.Lyrics.load(np) { res -> if (mine == lyrSeq) lyr.refresh(res.lines, res.trSource, res.aiState) }.then { res ->
                // the next song's AI translation, a while after this one's words are up (ready when it starts)
                Async.later(20_000) { if (mine == lyrSeq) P.items.getOrNull(P.position + 1)?.let { com.megarohas.amtv.data.Lyrics.prepare(it) } }
                if (mine != lyrSeq || !showLyr || s.closed || fileWords) return@then
                if (res != null && res.lines.isNotEmpty()) {
                    col.visibility = View.GONE
                    lyr.show(res, res.writers, np.s("composerName"))
                } else upNext()
            }.catch { if (mine == lyrSeq) upNext() }
        }

        reload = { loadLyrics() }

        // An upload's own words (the lyrics written into its file): they win over anything found on the web for
        // it; for any other song they only fill in when nothing else was found.
        fun fileLyrics() {
            val fl = P.fileLyrics ?: return
            val np = P.item ?: return
            if (fl.first != np.id || !showLyr || s.closed) return
            val upload = np.id.startsWith("i.") && np.catalogId.isEmpty()
            if (!upload && lyr.shownFor != null) return
            val res = com.megarohas.amtv.data.Lyrics.fromFile(fl.second, np.a.optLong("durationInMillis", (P.duration * 1000).toLong())) ?: return
            fileWords = true
            col.visibility = View.GONE
            lyr.show(res, emptyList(), np.s("composerName"))
        }
        P.onFileLyrics = { fileLyrics() }
        s.off.add { if (P.onFileLyrics != null) P.onFileLyrics = null }

        fun onItem() {
            val x = P.item
            sync()
            if (x == null) return
            val key = x.id
            if (key == itemKey) return
            itemKey = key
            val traits = x.a.optJSONArray("audioTraits")
            hasAtmos = traits != null && (0 until traits.length()).any { traits.optString(it) == "atmos" || traits.optString(it) == "spatial" }
            if (!hasAtmos) Task.run { com.megarohas.amtv.data.Lyrics.candidates(com.megarohas.amtv.data.Lyrics.request(x)).firstOrNull()?.atmos == true }
                .then { v -> if (itemKey == key && v) { hasAtmos = true; sync() } }
            sync()
            ti.text = x.title
            ar.text = x.s("artistName")
            anchor(0.0); shownPos = -1.0
            paintArtwork(x)
            loadLyrics()
            favId = x.catalogId
            bFav.on = false
            if (favId.isNotEmpty()) Actions.isFavorite(favId).then { on -> if (itemKey == key) bFav.on = on }
            songInfo = null
            val id = favId
            video = null
            sw.visibility = View.INVISIBLE
            sw.setVideo(false, false)
            if (id.isNotEmpty()) {
                Api.get("/v1/catalog/{sf}/songs/$id", linkedMapOf("include" to "albums,artists"), 30 * 60_000L).then { r ->
                    val d = Res.data(r).firstOrNull()
                    if (itemKey == key) songInfo = Triple(d, d?.rel("albums")?.firstOrNull(), d?.rel("artists") ?: emptyList())
                }
                Task.run { findVideo(id, x) }.then { v -> if (itemKey == key && v != null) { video = v; sw.visibility = if (idle) View.INVISIBLE else View.VISIBLE } }
            }
        }

        s.off.add(P.on(Playback.Ev.ITEM) { onItem() })
        s.off.add(P.on(Playback.Ev.QUEUE) { if (col.visibility == View.VISIBLE) upNext() })
        s.off.add(P.on(Playback.Ev.STATE) { anchor(); sync(); lyr.tick() })
        s.off.add(P.on(Playback.Ev.TIME) {
            val t0 = P.time * 1000
            val sk = seekingTo
            if (sk != null) {
                if (abs(t0 - sk * 1000) < 1500 || SystemClock.uptimeMillis() > seekUntil) { seekingTo = null; anchor(); lyr.resync() }
            } else {
                val off = abs(pos() - t0)
                anchor()
                if (off > 1000) { shownPos = -1.0; lyr.resync() }
            }
        })

        // ---- clock, drift (burn-in care) and the field's pose, ten steps a second
        var clockTimer: Runnable? = null
        fun clockTick() {
            val d = java.util.Calendar.getInstance()
            clock.text = d.get(java.util.Calendar.HOUR_OF_DAY).toString() + ":" + d.get(java.util.Calendar.MINUTE).toString().padStart(2, '0')
            Async.cancel(clockTimer)
            clockTimer = Async.later((60 - d.get(java.util.Calendar.SECOND)) * 1000L + 50) { clockTick() }
        }
        val floatFrom = SystemClock.uptimeMillis() - (Math.random() * 3600e3).toLong()
        var driftTimer: Runnable? = null
        var glassTick = 0
        // What lies behind the glass on this screen, drawn into the glass picture (screen coordinates).
        val loc = IntArray(2)
        val mvDst = RectF()
        fun drawAt(cv: Canvas, v: View, layer: Boolean = false) {
            if (v.visibility != View.VISIBLE || v.alpha <= 0f || v.width == 0) return
            v.getLocationInWindow(loc)
            cv.save()
            cv.translate(loc[0].toFloat(), loc[1].toFloat())
            if (layer || v.alpha < 1f) cv.saveLayerAlpha(0f, 0f, v.width.toFloat(), v.height.toFloat(), (v.alpha * 255).roundToInt())
            v.draw(cv)
            cv.restore()
        }
        val backdrop: (Canvas) -> Unit = { cv ->
            drawAt(cv, field)
            if (std) { drawAt(cv, paneA); drawAt(cv, paneB) }        // (a TextureView can't be drawn here)
            else {
                for (i in 0 until s.el.childCount) { val v = s.el.getChildAt(i); if (v === paneA || v === paneB) drawAt(cv, v) }
                motionView?.let { mv -> mv.frameShared(320)?.let { fr -> mv.getLocationInWindow(loc); mvDst.set(loc[0].toFloat(), loc[1].toFloat(), loc[0] + mv.width.toFloat(), loc[1] + mv.height.toFloat()); cv.drawBitmap(fr, null, mvDst, null) } }
            }
            drawAt(cv, right, true)                                // the lyrics behind the panel
        }

        val drifting = if (std) arrayOf<View>(head, right, coverBox) else arrayOf<View>(head, right, clock)
        fun driftStep() {
            Async.cancel(driftTimer)
            if (s.closed || s.el.visibility != View.VISIBLE) return
            val tt = (SystemClock.uptimeMillis() - floatFrom) / 1000.0
            val x = (12 * sin(2 * PI * tt / 97)).toFloat() * Theme.density
            val y = (8 * sin(2 * PI * tt / 131 + 1.3)).toFloat() * Theme.density
            // every tick, in fractions of a pixel: moved only by whole steps the text visibly hopped
            for (v in drifting) { v.translationX = x; v.translationY = y }
            field.pose((2 * PI * tt / 40).toFloat())
            paintProgress()
            // the panel's and switch's glass shows what is behind them (a new picture ~3 times a second)
            if (!idle && ++glassTick % 3 == 0) com.megarohas.amtv.ui.Glass.refresh()
            driftTimer = Async.later(100) { driftStep() }
        }

        s.onShow = {
            com.megarohas.amtv.ui.Glass.extra = backdrop
            com.megarohas.amtv.ui.Glass.refresh()
            clockTick()
            driftStep()
            lyr.tick()
            if (motionFor.isNotEmpty() && motionView == null) { val k = itemKey; val np = P.item; Async.later(300) { if (itemKey == k && np != null && !s.closed) startMotion(np, k) } }
            if (calmNext) {
                calmNext = false
                Async.cancel(idleTimer)
                idle = true
                foot.animate().cancel(); foot.alpha = 0f; foot.translationY = u(26f); foot.visibility = View.INVISIBLE
                clock.alpha = 0f
                scrimB.alpha = 0f
                sw.alpha = 0f; sw.visibility = View.INVISIBLE
                Tv.focus(bPlay)
            } else wake()
            if (!FocusPath.inside(s.el)) { if (Tv.inNav()) s.focusEl = bPlay else Tv.focus(bPlay) }
        }
        s.onHide = {
            if (com.megarohas.amtv.ui.Glass.extra === backdrop) { com.megarohas.amtv.ui.Glass.extra = null; com.megarohas.amtv.ui.Glass.refresh() }
            Async.cancel(driftTimer); lyr.stop()
            if (motionView != null) { dropVideo(); if (!waiting) { val k = itemKey; fallbackStill(k) } }
        }
        s.onDrop = { if (com.megarohas.amtv.ui.Glass.extra === backdrop) com.megarohas.amtv.ui.Glass.extra = null; dropVideo(); lyr.stop(); Async.cancel(idleTimer); Async.cancel(clockTimer); Async.cancel(driftTimer); Async.cancel(scrubTimer) }
        onItem()
        s.focusEl = bPlay
        Tv.ready(s)
    }

    /** Credits: Apple's own list where the catalogue has it; otherwise what is known about the song. */
    private fun credits(np: Res, info: Triple<Res?, Res?, List<Res>>?) {
        val id = np.catalogId
        val sa = info?.first?.a ?: np.a
        val al = info?.second?.a ?: org.json.JSONObject()
        Task.run {
            val secs = ArrayList<Pair<String, List<Pair<String, String>>>>()
            if (id.isNotEmpty()) try {
                val j = Api.send("GET", "/v1/catalog/{sf}/songs/$id/credits").await()
                for (cr in Res.data(j)) {
                    val people = ArrayList<Pair<String, String>>()
                    val rels = cr.o.optJSONObject("relationships")
                    rels?.keys()?.forEach { k ->
                        for (p in Res.list(rels.optJSONObject(k)?.optJSONArray("data"))) {
                            val roles = p.a.optJSONArray("roleNames") ?: p.a.optJSONArray("roles")
                            people.add(p.s("name").ifEmpty { p.s("title") } to (0 until (roles?.length() ?: 0)).joinToString(", ") { roles!!.optString(it) })
                        }
                    }
                    if (people.isNotEmpty()) secs.add(cr.s("title").ifEmpty { cr.s("name") } to people)
                }
            } catch (e: Throwable) { android.util.Log.i("amtv.ui", "credits $e") }
            if (secs.isEmpty()) {
                secs.add(t("Исполнение") to listOf((sa.optString("artistName").ifEmpty { np.s("artistName") }) to t("Исполнитель")))
                val writers = sa.optString("composerName").split(Regex("\\s*(?:,|&)\\s*")).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
                if (writers.isNotEmpty()) secs.add(t("Авторы песни") to writers.map { it to "" })
                val genres = (0 until (sa.optJSONArray("genreNames")?.length() ?: 0)).map { sa.optJSONArray("genreNames")!!.optString(it) }.filter { it != "Music" && it != "Música" }
                secs.add(t("О записи") to listOf(
                    sa.optString("albumName").ifEmpty { al.optString("name") } to t("Альбом"), al.optString("recordLabel") to t("Лейбл"),
                    (sa.optString("releaseDate").ifEmpty { al.optString("releaseDate") }).take(4) to t("Год"), genres.joinToString(", ") to t("Жанр"),
                    sa.optString("isrc") to "ISRC", al.optString("copyright") to "",
                ).filter { it.first.isNotEmpty() })
            }
            secs.filter { it.second.isNotEmpty() }
        }.then { secs ->
            if (secs.isEmpty()) { Tv.toast(t("Нет сведений об авторах")); return@then }
            val body = LinearLayout(Tv.act).apply { orientation = LinearLayout.VERTICAL }
            secs.forEachIndexed { i, (name, rows) ->
                body.addView(TextView(Tv.act).apply { Theme.text(this, 11f, 700, Theme.white(.5f)); letterSpacing = .12f; isAllCaps = true; text = name },
                    LinearLayout.LayoutParams(-1, -2).apply { topMargin = Theme.dp(if (i == 0) 2 else 18); bottomMargin = Theme.dp(6) })
                rows.forEachIndexed { k, (n, r) ->
                    val rr = LinearLayout(Tv.act).apply { orientation = LinearLayout.VERTICAL; setPadding(0, Theme.dp(8), 0, Theme.dp(8)) }
                    rr.addView(TextView(Tv.act).apply { Theme.text(this, 15f, 600, Theme.white(.94f)); text = n })
                    if (r.isNotEmpty()) rr.addView(TextView(Tv.act).apply { Theme.text(this, 12.5f, 400, Theme.white(.58f)); text = r }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = Theme.dp(2) })
                    body.addView(rr)
                    if (k < rows.size - 1) body.addView(View(Tv.act).apply { setBackgroundColor(Theme.white(.07f)) }, LinearLayout.LayoutParams(-1, 1))
                }
            }
            Tv.sheet(SheetView(t("Авторы песни"), np.title + " · " + np.s("artistName"), np.artwork, body))
        }
    }

    fun register() { Tv.builders["now"] = ::build }
}

/** Whether focus is inside a view. */
internal object FocusPath {
    fun inside(v: View): Boolean {
        var p: View? = Tv.cur
        while (p != null) { if (p === v) return true; p = p.parent as? View }
        return false
    }
}

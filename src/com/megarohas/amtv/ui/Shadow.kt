package com.megarohas.amtv.ui

import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.util.LruCache
import android.view.View
import java.util.WeakHashMap
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** A CSS `box-shadow: 0 <dy> <blur> rgba(0,0,0,<alpha>)`, sizes in px of the screen. */
class ShadowSpec(val dy: Float, val blur: Float, val alpha: Float) {
    companion object {
        /** The same in CSS px (dp). */
        fun css(dy: Float, blur: Float, alpha: Float) = ShadowSpec(Theme.dp(dy), Theme.dp(blur), alpha)
    }
}

/**
 * Soft shadows drawn the way the page drew them (a gaussian of the element's own shape, offset down), not Android's
 * elevation shadows: those came out square on the TV and far tighter than the page's. Each shape is blurred once
 * into a small alpha bitmap and reused; focus cross-fades the resting shadow into the focused one.
 */
object Shadows {
    private val cache = object : LruCache<String, Bitmap>(12 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val maskP = Paint(Paint.ANTI_ALIAS_FLAG)

    /** Padding around the shape that the blur needs (3 sigma; sigma = blur / 2). */
    fun pad(blur: Float) = ceil(blur * 1.5f).toInt() + 1

    /** The blurred shape [w]×[h] (corner [radius]; < 0: an oval) as an ALPHA_8 bitmap with [pad] around it. */
    fun bitmap(w: Int, h: Int, radius: Float, blur: Float): Bitmap? {
        if (w <= 0 || h <= 0) return null
        val p = pad(blur)
        val r = if (radius < 0) -1f else min(radius, min(w, h) / 2f)
        val key = "$w:$h:${(r * 2).roundToInt()}:${(blur * 2).roundToInt()}"
        cache.get(key)?.let { return it }
        val t0 = System.nanoTime()
        return try {
            val b = Bitmap.createBitmap(w + 2 * p, h + 2 * p, Bitmap.Config.ALPHA_8)
            val cv = Canvas(b)
            val sigma = blur / 2f
            maskP.maskFilter = if (sigma > .6f) BlurMaskFilter(max(.1f, (sigma - .5f) / .57735f), BlurMaskFilter.Blur.NORMAL) else null
            maskP.color = 0xFF000000.toInt()
            val rf = RectF(p.toFloat(), p.toFloat(), (p + w).toFloat(), (p + h).toFloat())
            if (r < 0) cv.drawOval(rf, maskP) else cv.drawRoundRect(rf, r, r, maskP)
            cache.put(key, b)
            if (Gpu.perfLog) android.util.Log.i("amtv.glass", "shadow ${w}x$h blur ${blur.toInt()}: %.1f ms".format((System.nanoTime() - t0) / 1e6))
            b
        } catch (e: Throwable) { null }
    }

    private val drawP = Paint(Paint.FILTER_BITMAP_FLAG)
    private val freed = java.util.Collections.newSetFromMap(WeakHashMap<View, Boolean>())

    /**
     * Lets [v]'s shadow reach outside its box: every parent up to the scrolling area stops cutting its children
     * to their boxes, and a fade (alpha) is applied per drawing instead of through a layer the size of the box —
     * both squared the shadows off (the tab bar hiding, the album cover, the Cover|Video switch).
     */
    fun free(v: View) {
        v.forceHasOverlappingRendering(false)
        if (!freed.add(v)) return
        fun up() {
            var p = v.parent
            while (p is android.view.ViewGroup) {
                if (p is Viewport) break
                p.clipChildren = false; p.clipToPadding = false
                // a parent fading (a row arriving, the queue appearing) is drawn through a layer of its own box
                // unless told its children don't overlap: that layer cut the shadow off square (the polygons)
                p.forceHasOverlappingRendering(false)
                p = p.parent
            }
        }
        if (v.isAttachedToWindow) up()
        v.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(x: View) = up()
            override fun onViewDetachedFromWindow(x: View) {}
        })
    }

    private val srcR = Rect()
    private val dstR = RectF()

    /**
     * Draws [s] for a shape at [box] with [alpha] multiplied in. A rounded box is drawn from a small template cut
     * in nine (corners as they are, edges stretched): a pill whose width animates (a button's label opening) used
     * to blur a new bitmap on the main thread for every frame of the animation.
     */
    fun draw(cv: Canvas, box: Rect, radius: Float, s: ShadowSpec, alpha: Float) {
        val a = (s.alpha * alpha * 255).roundToInt()
        if (a <= 0) return
        val w = box.width(); val h = box.height()
        if (w <= 0 || h <= 0) return
        val p = pad(s.blur)
        drawP.color = 0xFF000000.toInt()
        drawP.alpha = a
        val left = (box.left - p).toFloat(); val top = (box.top - p).toFloat() + s.dy
        if (radius < 0) {                                       // an oval: its own exact picture
            val b = bitmap(w, h, radius, s.blur) ?: return
            cv.drawBitmap(b, left, top, drawP); return
        }
        // how far in from an edge the shadow stops changing: the corner plus three sigma of blur
        val r = min(radius, min(w, h) / 2f)
        val e = ceil(r + s.blur * 1.5f).toInt() + 1
        val tw = if (w > 2 * e + 2) 2 * e + 2 else w
        val th = if (h > 2 * e + 2) 2 * e + 2 else h
        val b = bitmap(tw, th, r, s.blur) ?: return
        if (tw == w && th == h) { cv.drawBitmap(b, left, top, drawP); return }
        val bw = b.width; val bh = b.height
        val xs = if (tw == w) intArrayOf(0, bw) else intArrayOf(0, p + e, bw - p - e, bw)
        val ys = if (th == h) intArrayOf(0, bh) else intArrayOf(0, p + e, bh - p - e, bh)
        val dw = (w + 2 * p).toFloat(); val dh = (h + 2 * p).toFloat()
        val dxs = if (tw == w) floatArrayOf(0f, dw) else floatArrayOf(0f, (p + e).toFloat(), dw - p - e, dw)
        val dys = if (th == h) floatArrayOf(0f, dh) else floatArrayOf(0f, (p + e).toFloat(), dh - p - e, dh)
        for (i in 0 until xs.size - 1) for (j in 0 until ys.size - 1) {
            srcR.set(xs[i], ys[j], xs[i + 1], ys[j + 1])
            dstR.set(left + dxs[i], top + dys[j], left + dxs[i + 1], top + dys[j + 1])
            cv.drawBitmap(b, srcR, dstR, drawP)
        }
    }
}

/**
 * The shadow of one element: [rest] when not focused, [focus] when it is (either may be null), its shape a rounded
 * box of [radius] px (a pill's "999" is clamped; < 0: an oval). [set] eases between them (.15 s, like the page).
 */
class Shade(private val host: View, var radius: Float, var rest: ShadowSpec?, var focus: ShadowSpec?) {
    var level = 0f
        private set
    private var anim: ValueAnimator? = null

    fun set(on: Boolean, ms: Long = 150) {
        val to = if (on) 1f else 0f
        anim?.cancel()
        if (level == to) return
        if (ms <= 0 || !host.isAttachedToWindow) { level = to; host.invalidate(); return }
        anim = ValueAnimator.ofFloat(level, to).apply {
            duration = ms
            addUpdateListener { level = it.animatedValue as Float; host.invalidate() }
            start()
        }
    }

    fun draw(cv: Canvas, box: Rect) {
        rest?.let { Shadows.draw(cv, box, radius, it, 1f - level) }
        focus?.let { Shadows.draw(cv, box, radius, it, level) }
    }

    companion object {
        private val all = WeakHashMap<View, Shade>()

        /** The shade of [v], made on first use with these values (later calls keep the first ones). */
        fun of(v: View, radius: Float, rest: ShadowSpec?, focus: ShadowSpec?): Shade =
            all.getOrPut(v) { Shade(v, radius, rest, focus) }
    }
}

/**
 * A background that is [inner] with its [shade] drawn under it (outside its bounds: the parents must not clip, as
 * the focus engine arranges for the focused element). The outline is the inner one's, but empty-shadowed.
 */
class ShadeDrawable(val shade: Shade, val inner: Drawable?) : Drawable(), Drawable.Callback {
    init { inner?.callback = this }

    override fun draw(c: Canvas) {
        shade.draw(c, bounds)
        inner?.draw(c)
    }

    override fun onBoundsChange(b: Rect) { inner?.bounds = b }
    override fun onStateChange(state: IntArray): Boolean = inner?.setState(state) ?: false
    override fun isStateful() = inner?.isStateful ?: false
    override fun setAlpha(alpha: Int) { inner?.alpha = alpha }
    override fun setColorFilter(cf: ColorFilter?) { inner?.colorFilter = cf }
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
    override fun getOutline(o: Outline) { inner?.getOutline(o); o.alpha = 0f }
    override fun invalidateDrawable(who: Drawable) { invalidateSelf() }
    override fun scheduleDrawable(who: Drawable, what: Runnable, `when`: Long) { scheduleSelf(what, `when`) }
    override fun unscheduleDrawable(who: Drawable, what: Runnable) { unscheduleSelf(what) }
}

/**
 * Gives [v] the background [inner] with its soft shadow under it, and drops Android's own elevation shadow (the
 * elevation itself still lifts the focused element above its neighbours).
 */
fun shaded(v: View, inner: Drawable?, radius: Float, rest: ShadowSpec?, focus: ShadowSpec?): Shade {
    val s = Shade.of(v, radius, rest, focus)
    v.outlineProvider = null
    v.background = ShadeDrawable(s, inner)
    Shadows.free(v)
    return s
}

/** A view that only draws a [Shade] under a sibling's box (cards: the artwork clips itself to its shape). */
class ShadeView(c: android.content.Context) : View(c) {
    var shade: Shade? = null
        set(v) { field = v; Shadows.free(this) }
    private val box = Rect()
    init { outlineProvider = null }
    override fun onDraw(cv: Canvas) {
        val s = shade ?: return
        box.set(0, 0, width, height)
        s.draw(cv, box)
    }
}

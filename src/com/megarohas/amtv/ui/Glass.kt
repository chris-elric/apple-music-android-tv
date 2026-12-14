package com.megarohas.amtv.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.ViewTreeObserver
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Frosted glass, as the previous app had it (`backdrop-filter: blur(…) saturate(…)` in its page): what is really
 * behind each glass surface — the colour backdrop, covers, photos, rows, the lyrics — blurred and saturated, under
 * the surface's own translucent fill, border and top highlight.
 *
 * How: the whole interface is drawn small (¼ of the screen) with every glass surface left out (a surface never
 * shows itself), then blurred off the main thread at two strengths (the page used 18–40 px; light ≈ 20, heavy ≈ 38)
 * and each surface draws its own part of it. The picture is redone after the screen draws something new (at most
 * five times a second); a picture identical to the last one changes nothing.
 */
object Glass {
    private const val S = 4
    private const val MIN_GAP = 200L
    /** The two strengths, in CSS px: a surface takes the one nearest its own blur. */
    const val LIGHT_CSS = 20f
    const val HEAVY_CSS = 38f

    @Volatile var light: Bitmap? = null
        private set
    @Volatile var heavy: Bitmap? = null
        private set
    /** True while the interface is being drawn for the picture: glass surfaces draw nothing then. */
    var capturing = false
        private set
    private val hosts = Collections.newSetFromMap(WeakHashMap<View, Boolean>())
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "glass").apply { priority = Thread.MIN_PRIORITY + 1 } }

    /** Kept for screens that set it (not needed any more: the real views are drawn). */
    var extra: ((Canvas) -> Unit)? = null

    private var raw: Bitmap? = null
    private var rawCv: Canvas? = null
    private var lastPx: IntArray? = null
    private var busy = false
    private var again = false
    private var pending = false
    private var lastAt = 0L
    /** Draw passes caused by this object itself (showing a new picture), which must not ask for another. */
    private var ownFrames = 0
    private var attachedTo: View? = null

    fun register(v: View) {
        hosts.add(v)
        attach()
    }

    private fun attach() {
        if (!Tv.built) return
        val r = Tv.root
        if (attachedTo === r) return
        attachedTo = r
        r.viewTreeObserver.addOnDrawListener(ViewTreeObserver.OnDrawListener {
            if (ownFrames > 0) ownFrames-- else refresh()
        })
    }

    /** Something changed on screen: a new picture soon. */
    fun refresh() {
        if (pending) return
        pending = true
        val wait = max(16L, MIN_GAP - (SystemClock.uptimeMillis() - lastAt))
        main.postDelayed({ pending = false; capture() }, wait)
    }

    private fun capture() {
        if (!Tv.built) return
        if (busy) { again = true; return }
        val root = Tv.root
        if (root.width <= 0 || root.height <= 0 || !root.isAttachedToWindow) return
        lastAt = SystemClock.uptimeMillis()
        val w = max(2, root.width / S); val h = max(2, root.height / S)
        var b = raw
        if (b == null || b.width != w || b.height != h) {
            b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); raw = b; rawCv = Canvas(b)
        }
        val cv = rawCv!!
        cv.drawColor(Theme.BASE)
        val hidden = ArrayList<Pair<View, Float>>()
        // glass surfaces never show themselves; moving covers (TextureView) can't be drawn this way at all
        for (v in hosts.toList() + MotionView.all()) if (v.isAttachedToWindow && v.alpha > 0f) { hidden.add(v to v.alpha); v.alpha = 0f }
        capturing = true
        cv.save()
        cv.scale(1f / S, 1f / S)
        try { root.draw(cv) } catch (e: Throwable) {}
        cv.restore()
        capturing = false
        for ((v, a) in hidden) v.alpha = a
        if (hidden.isNotEmpty()) ownFrames = 1
        val px = IntArray(w * h)
        b.getPixels(px, 0, w, 0, 0, w, h)
        val prev = lastPx
        if (prev != null && prev.contentEquals(px) && light != null) return
        lastPx = px
        busy = true
        val dens = Theme.density
        worker.execute {
            val l = blurred(px, w, h, LIGHT_CSS * dens / S)
            val hv = blurred(px, w, h, HEAVY_CSS * dens / S)
            main.post {
                busy = false
                light = l; heavy = hv
                ownFrames = 1
                for (v in hosts.toList()) if (v.isAttachedToWindow) v.invalidate()
                if (again) { again = false; refresh() }
            }
        }
    }

    /** [src] blurred by a gaussian of [sigma] px (its own size; call off the main thread for big ones). */
    fun gaussian(src: Bitmap, sigma: Float): Bitmap {
        val w = src.width; val h = src.height
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)
        return blurred(px, w, h, sigma)
    }

    /** A gaussian of [sigma] px, as three box passes each way. */
    private fun blurred(src: IntArray, w: Int, h: Int, sigma: Float): Bitmap {
        val r = max(1, ((sqrt(4f * sigma * sigma + 1f) - 1f) / 2f).roundToInt())
        val a = src.copyOf(); val t = IntArray(w * h)
        repeat(3) { box(a, t, w, h, r, true); box(t, a, w, h, r, false) }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(a, 0, w, 0, 0, w, h)
        return out
    }

    private fun box(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int, horizontal: Boolean) {
        val n = if (horizontal) w else h
        val lines = if (horizontal) h else w
        val div = 2 * r + 1
        for (l in 0 until lines) {
            var a = 0; var rr = 0; var g = 0; var bb = 0
            fun at(i: Int): Int { val k = min(n - 1, max(0, i)); return if (horizontal) src[l * w + k] else src[k * w + l] }
            for (i in -r..r) { val c = at(i); a += c ushr 24; rr += (c shr 16) and 255; g += (c shr 8) and 255; bb += c and 255 }
            for (i in 0 until n) {
                val idx = if (horizontal) l * w + i else i * w + l
                dst[idx] = ((a / div) shl 24) or ((rr / div) shl 16) or ((g / div) shl 8) or (bb / div)
                val out = at(i - r); val inn = at(i + r + 1)
                a += (inn ushr 24) - (out ushr 24)
                rr += ((inn shr 16) and 255) - ((out shr 16) and 255)
                g += ((inn shr 8) and 255) - ((out shr 8) and 255)
                bb += (inn and 255) - (out and 255)
            }
        }
    }

    private val loc = IntArray(2)

    /** The part of the picture behind [host] (drawn [wPx]×[hPx], scaled about its pivot), in picture px. */
    internal fun srcFor(snap: Bitmap, host: View, out: RectF, wPx: Int, hPx: Int): Boolean {
        host.getLocationInWindow(loc)
        val sx = host.scaleX; val sy = host.scaleY
        val x0 = loc[0].toFloat(); val y0 = loc[1].toFloat()
        out.set(x0 / S, y0 / S, min(snap.width.toFloat(), (x0 + wPx * sx) / S), min(snap.height.toFloat(), (y0 + hPx * sy) / S))
        return out.width() > 0 && out.height() > 0
    }
}

/**
 * A glass surface: the blurred picture of what is behind ([blurPx]: the page's blur radius, in screen px; [sat]:
 * its saturate()), then [under] (a tint), then its own fill and stroke (set like any GradientDrawable), then the
 * 1 px top highlight ([highlight], the page's `inset 0 1px 0`). Rounded like it.
 */
class GlassDrawable(
    private val host: View,
    private val sat: Float = 1.6f,
    var under: Int = 0,
    private val blurPx: Float = Theme.dp(28f),
    var highlight: Int = 0,
) : Rounded() {
    private val p = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply {
        if (sat != 1f) colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(sat) })
    }
    private val underP = Paint(Paint.ANTI_ALIAS_FLAG)
    private val hiP = Paint(Paint.ANTI_ALIAS_FLAG)
    private val clip = Path()
    private val hi = Path()
    private val src = RectF()
    private val srcI = Rect()
    private val dst = RectF()

    init { Glass.register(host) }

    override fun draw(c: Canvas) {
        if (Glass.capturing) return
        val b = bounds
        val r = min(cornerRadius, min(b.width(), b.height()) / 2f)
        val heavy = blurPx >= Theme.dp((Glass.LIGHT_CSS + Glass.HEAVY_CSS) / 2f)
        val snap = (if (heavy) Glass.heavy else Glass.light) ?: Glass.light
        dst.set(b)
        clip.reset()
        clip.addRoundRect(dst, r, r, Path.Direction.CW)
        c.save()
        c.clipPath(clip)
        if (snap != null && Glass.srcFor(snap, host, src, b.width(), b.height())) {
            srcI.set(src.left.toInt(), src.top.toInt(), kotlin.math.ceil(src.right).toInt(), kotlin.math.ceil(src.bottom).toInt())
            c.drawBitmap(snap, srcI, dst, p)
        }
        if (under != 0) { underP.color = under; c.drawRect(dst, underP) }
        c.restore()
        super.draw(c)
        if (highlight != 0) {
            // inset 0 1px 0: the box minus itself moved down 1 px — a thin crescent along the top edge
            hi.reset()
            val moved = Path().apply { addRoundRect(RectF(dst.left, dst.top + 1.5f, dst.right, dst.bottom + 1.5f), r, r, Path.Direction.CW) }
            hi.op(clip, moved, Path.Op.DIFFERENCE)
            hiP.color = highlight
            c.drawPath(hi, hiP)
        }
    }
}

/** A glass background for [v] with [fill], corner [radiusPx], optional [stroke]; [blurDp] the page's blur. */
fun glass(v: View, fill: Int, radiusPx: Float, stroke: Int = 0, sat: Float = 1.6f, strokePx: Int = 1, blurDp: Float = 28f, highlight: Int = 0): GlassDrawable =
    GlassDrawable(v, sat, 0, Theme.dp(blurDp), highlight).apply { setColor(fill); cornerRadius = radiusPx; if (stroke != 0) setStroke(strokePx, stroke) }

/** [glass] with CSS sizes (the same arguments as [round]). */
fun gl(v: View, color: Int, radiusDp: Float, stroke: Int = 0, strokeDp: Float = 0f, sat: Float = 1.6f, blur: Float = 28f, highlight: Int = 0): GlassDrawable =
    glass(v, color, Theme.dp(radiusDp), stroke, sat, if (stroke != 0) max(1, Math.round(Theme.dp(strokeDp))) else 1, blur, highlight)

package com.megarohas.amtv.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.view.View
import com.megarohas.amtv.data.Async
import java.util.Collections
import java.util.WeakHashMap
import kotlin.math.max
import kotlin.math.min

/**
 * Frosted glass (the page's `backdrop-filter: blur(…) saturate(…)`): what lies behind the interface — the colour
 * backdrop and, on Now Playing, its colour field, cover and lyrics — is drawn small, blurred once, and every glass
 * surface (tab bar, buttons, chips, menus, sheets, the player's panel and switch) shows its own part of it under
 * its translucent fill. The picture is redone when the backdrop changes (a few times a second at most), not per frame.
 */
object Glass {
    private const val S = 8                                    // the picture is 1/8 of the screen
    @Volatile var snap: Bitmap? = null
        private set
    private val hosts = Collections.newSetFromMap(WeakHashMap<View, Boolean>())

    /** The screen shown can draw its own backdrop layers (Now Playing); null for the others. */
    var extra: ((Canvas) -> Unit)? = null
    private var pending: Runnable? = null
    private var lastAt = 0L

    fun register(v: View) { hosts.add(v) }

    /** The backdrop changed: a new picture soon (at most ~8 a second). */
    fun refresh() {
        if (pending != null) return
        val wait = max(0L, 120 - (android.os.SystemClock.uptimeMillis() - lastAt))
        pending = Async.later(wait) { pending = null; build() }
    }

    private fun build() {
        lastAt = android.os.SystemClock.uptimeMillis()
        if (!Tv.built) return
        val w = max(2, Theme.screenW / S); val h = max(2, Theme.screenH / S)
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val cv = Canvas(b)
        cv.drawColor(Theme.BASE)
        cv.save()
        cv.scale(1f / S, 1f / S)
        try {
            Tv.drawBackdrop(cv)
            extra?.invoke(cv)
        } catch (e: Exception) {}
        cv.restore()
        blur(b, 4)
        snap = b
        for (v in hosts.toList()) v.invalidate()
    }

    /** Three box passes each way ≈ a gaussian (radius [r] at 1/8 ≈ the page's 20–40 css px). */
    private fun blur(b: Bitmap, r: Int) {
        val w = b.width; val h = b.height
        val px = IntArray(w * h); val tmp = IntArray(w * h)
        b.getPixels(px, 0, w, 0, 0, w, h)
        repeat(3) {
            box(px, tmp, w, h, r, true)
            box(tmp, px, w, h, r, false)
        }
        b.setPixels(px, 0, w, 0, 0, w, h)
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

    internal fun srcFor(host: View, out: Rect, wPx: Int, hPx: Int): Boolean {
        val b = snap ?: return false
        val loc = IntArray(2)
        host.getLocationInWindow(loc)
        val sx = host.scaleX; val sy = host.scaleY
        // the host may be scaled around its pivot: the drawn box covers its scaled size
        val x0 = loc[0].toFloat(); val y0 = loc[1].toFloat()
        out.set((x0 / S).toInt(), (y0 / S).toInt(), ((x0 + wPx * sx) / S).toInt().coerceAtMost(b.width), ((y0 + hPx * sy) / S).toInt().coerceAtMost(b.height))
        return out.width() > 0 && out.height() > 0
    }
}

/**
 * A glass surface: the blurred backdrop (saturated by [sat]) under [under] (a tint) and its own fill and stroke
 * (set like any GradientDrawable). Rounded like it, with a matching shadow outline.
 */
class GlassDrawable(private val host: View, private val sat: Float = 1.6f, var under: Int = 0) : Rounded() {
    private val p = Paint(Paint.FILTER_BITMAP_FLAG).apply {
        colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(sat) })
    }
    private val underP = Paint(Paint.ANTI_ALIAS_FLAG)
    private val clip = Path()
    private val src = Rect()
    private val dst = RectF()

    init { Glass.register(host) }

    override fun draw(c: Canvas) {
        val b = bounds
        val r = min(cornerRadius, min(b.width(), b.height()) / 2f)
        val snap = Glass.snap
        if (snap != null && Glass.srcFor(host, src, b.width(), b.height())) {
            clip.reset()
            dst.set(b)
            clip.addRoundRect(dst, r, r, Path.Direction.CW)
            c.save()
            c.clipPath(clip)
            c.drawBitmap(snap, src, dst, p)
            if (under != 0) { underP.color = under; c.drawRect(dst, underP) }
            c.restore()
        }
        super.draw(c)
    }
}

/** A glass background for [v] with [fill] (translucent white usually), corner [radiusPx], optional 1 px [stroke]. */
fun glass(v: View, fill: Int, radiusPx: Float, stroke: Int = 0, sat: Float = 1.6f, strokePx: Int = 1): GlassDrawable =
    GlassDrawable(v, sat).apply { setColor(fill); cornerRadius = radiusPx; if (stroke != 0) setStroke(strokePx, stroke) }

/** [glass] with CSS sizes (the same arguments as [round]). */
fun gl(v: View, color: Int, radiusDp: Float, stroke: Int = 0, strokeDp: Float = 0f, sat: Float = 1.6f): GlassDrawable =
    glass(v, color, Theme.dp(radiusDp), stroke, sat, if (stroke != 0) max(1, Math.round(Theme.dp(strokeDp))) else 1)

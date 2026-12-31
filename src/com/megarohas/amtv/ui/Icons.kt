package com.megarohas.amtv.ui

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** The interface's own glyph set (tv_core.js OWN), drawn from the same 24×24 SVG paths. */
object Icons {
    private val PATHS = mapOf(
        "play" to "M8 5v14l11-7z",
        "pause" to "M6 5h4v14H6zm8 0h4v14h-4z",
        "next" to "M16 6h2v12h-2zM6 18l8.5-6L6 6z",
        "prev" to "M6 6h2v12H6zm3.5 6 8.5 6V6z",
        "shuffle" to "M10.6 9.2 5.4 4 4 5.4l5.2 5.2zM14.5 4l2 2L4 18.6 5.4 20 17.9 7.5l2.1 2.1V4zm.3 9.4-1.4 1.4 3.1 3.1L14.5 20H20v-5.5l-2.1 2.1z",
        "repeat" to "M7 7h10v3l4-4-4-4v3H5v6h2zm10 10H7v-3l-4 4 4 4v-3h12v-6h-2z",
        "repeat1" to "M7 7h10v3l4-4-4-4v3H5v6h2zm10 10H7v-3l-4 4 4 4v-3h12v-6h-2zm-4-2V9h-1.2L9.6 10.1v1.3h1.7V15z",
        "favorite0" to "M22 9.2l-7.2-.6L12 2 9.2 8.6 2 9.2 7.5 14l-1.6 7L12 17.3 18.2 21l-1.6-7zM12 15.4l-3.8 2.3 1-4.3-3.3-2.9 4.4-.4L12 6.1l1.7 4 4.4.4-3.3 2.9 1 4.3z",
        "favorite" to "M12 17.3 18.2 21l-1.6-7L22 9.2l-7.2-.6L12 2 9.2 8.6 2 9.2 7.5 14l-1.6 7z",
        "queue" to "M4 6h2v2H4zm4 0h12v2H8zM4 11h2v2H4zm4 0h12v2H8zM4 16h2v2H4zm4 0h12v2H8z",
        "lyrics" to "M4 4h16a1 1 0 0 1 1 1v11a1 1 0 0 1-1 1H8l-4 4V5a1 1 0 0 1 1-1zm3 4v2h10V8zm0 4v2h7v-2z",
        "more" to "M6 10.5a1.5 1.5 0 1 1 0 3 1.5 1.5 0 0 1 0-3zm6 0a1.5 1.5 0 1 1 0 3 1.5 1.5 0 0 1 0-3zm6 0a1.5 1.5 0 1 1 0 3 1.5 1.5 0 0 1 0-3z",
        "plus" to "M11 5h2v6h6v2h-6v6h-2v-6H5v-2h6z",
        "info" to "M12 2a10 10 0 1 0 0 20 10 10 0 0 0 0-20zm-1 8h2v7h-2zm0-3h2v2h-2z",
        "person" to "M12 12.2a4.1 4.1 0 1 0 0-8.2 4.1 4.1 0 0 0 0 8.2zm0 1.9c-4.6 0-8 2.3-8 5.2V20h16v-.7c0-2.9-3.4-5.2-8-5.2z",
        "video" to "M3 6.5A1.5 1.5 0 0 1 4.5 5h10A1.5 1.5 0 0 1 16 6.5v2.2l5-3.2v13l-5-3.2v2.2a1.5 1.5 0 0 1-1.5 1.5h-10A1.5 1.5 0 0 1 3 17.5z",
        "search" to "M15.5 14h-.8l-.3-.3A6.5 6.5 0 1 0 9.5 16a6.5 6.5 0 0 0 4.2-1.6l.3.3v.8l5 5 1.5-1.5zm-6 0a4.5 4.5 0 1 1 0-9 4.5 4.5 0 0 1 0 9z",
        "home" to "M10 20v-6h4v6h5v-8h3L12 3 2 12h3v8z",
        "new" to "M4 4h7v7H4zm9 0h7v7h-7zM4 13h7v7H4zm9 0h7v7h-7z",
        "radio" to "M12 10a2 2 0 1 0 0 4 2 2 0 0 0 0-4zM6.3 6.3l1.5 1.5a6 6 0 0 0 0 8.4l-1.5 1.5a8 8 0 0 1 0-11.4zm11.4 0a8 8 0 0 1 0 11.4l-1.5-1.5a6 6 0 0 0 0-8.4z",
        "albums" to "M6 2h12v2H6zM4 5h16v2H4zm-1 3h18v14H3z",
        "playlists" to "M3 6h12v2H3zm0 5h12v2H3zm0 5h8v2H3zm14-5v8l5-4z",
        "recent" to "M12 2a10 10 0 1 0 0 20 10 10 0 0 0 0-20zm1 10.4 3.5 2.1-.8 1.3L11 13V7h2z",
        "songs" to "M12 3v10.6A4 4 0 1 0 14 17V7h4V3z",
        "artists" to "M12 14a3 3 0 0 0 3-3V5a3 3 0 0 0-6 0v6a3 3 0 0 0 3 3zm5-3a5 5 0 0 1-10 0H5a7 7 0 0 0 6 6.9V21h2v-3.1a7 7 0 0 0 6-6.9z",
        "explicit" to "M4 3h16a1 1 0 0 1 1 1v16a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1zm5 4v10h6v-2h-4v-2h4v-2h-4V9h4V7z",
        "chevron" to "m9 6 6 6-6 6-1.4-1.4 4.6-4.6-4.6-4.6z",
        "settings" to "M10.25 3.51L10.48 2.61Q10.67 1.89 11.42 1.82A10.2 10.2 0 0 1 12.58 1.82Q13.33 1.89 13.52 2.61L13.75 3.51Q13.94 4.24 14.65 4.45A8 8 0 0 1 15.46 4.79Q16.12 5.14 16.77 4.76L17.56 4.29Q18.21 3.91 18.79 4.39A10.2 10.2 0 0 1 19.61 5.21Q20.09 5.79 19.71 6.44L19.24 7.23Q18.86 7.88 19.21 8.54A8 8 0 0 1 19.55 9.35Q19.76 10.06 20.49 10.25L21.39 10.48Q22.11 10.67 22.18 11.42A10.2 10.2 0 0 1 22.18 12.58Q22.11 13.33 21.39 13.52L20.49 13.75Q19.76 13.94 19.55 14.65A8 8 0 0 1 19.21 15.46Q18.86 16.12 19.24 16.77L19.71 17.56Q20.09 18.21 19.61 18.79A10.2 10.2 0 0 1 18.79 19.61Q18.21 20.09 17.56 19.71L16.77 19.24Q16.12 18.86 15.46 19.21A8 8 0 0 1 14.65 19.55Q13.94 19.76 13.75 20.49L13.52 21.39Q13.33 22.11 12.58 22.18A10.2 10.2 0 0 1 11.42 22.18Q10.67 22.11 10.48 21.39L10.25 20.49Q10.06 19.76 9.35 19.55A8 8 0 0 1 8.54 19.21Q7.88 18.86 7.23 19.24L6.44 19.71Q5.79 20.09 5.21 19.61A10.2 10.2 0 0 1 4.39 18.79Q3.91 18.21 4.29 17.56L4.76 16.77Q5.14 16.12 4.79 15.46A8 8 0 0 1 4.45 14.65Q4.24 13.94 3.51 13.75L2.61 13.52Q1.89 13.33 1.82 12.58A10.2 10.2 0 0 1 1.82 11.42Q1.89 10.67 2.61 10.48L3.51 10.25Q4.24 10.06 4.45 9.35A8 8 0 0 1 4.79 8.54Q5.14 7.88 4.76 7.23L4.29 6.44Q3.91 5.79 4.39 5.21A10.2 10.2 0 0 1 5.21 4.39Q5.79 3.91 6.44 4.29L7.23 4.76Q7.88 5.14 8.54 4.79A8 8 0 0 1 9.35 4.45Q10.06 4.24 10.25 3.51ZM12 8.4a3.6 3.6 0 1 0 0 7.2a3.6 3.6 0 1 0 0 -7.2Z",
    )

    private val cache = HashMap<String, Path>()

    fun path(name: String): Path? = PATHS[name]?.let { d -> cache.getOrPut(name) { Svg.parse(d).apply { fillType = Path.FillType.EVEN_ODD } } }

    /** A drawable of glyph [name], [sizePx] square, in [color]; mirrored when [flip]. */
    fun drawable(name: String, sizePx: Int, color: Int, flip: Boolean = false): Drawable = IconDrawable(path(name), sizePx, color, flip)
}

/** A glyph drawable: the 24×24 path scaled to its bounds, tinted by its paint (setTint keeps working). */
class IconDrawable(private val src: Path?, private val size: Int, color: Int, private val flip: Boolean) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; style = Paint.Style.FILL }
    private val scaled = Path()
    private val m = Matrix()

    var color: Int
        get() = paint.color
        set(v) { paint.color = v; invalidateSelf() }

    override fun draw(canvas: Canvas) {
        val p = src ?: return
        val b = bounds
        val s = minOf(b.width(), b.height()) / 24f
        m.reset()
        m.setScale(if (flip) -s else s, s)
        m.postTranslate(if (flip) b.left + 24 * s else b.left.toFloat(), b.top.toFloat())
        p.transform(m, scaled)
        canvas.drawPath(scaled, paint)
    }

    override fun getIntrinsicWidth() = size
    override fun getIntrinsicHeight() = size
    override fun setAlpha(alpha: Int) { paint.alpha = alpha; invalidateSelf() }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter; invalidateSelf() }
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/** SVG path data → android.graphics.Path (M L H V C S Q T A Z, absolute and relative). */
object Svg {
    fun parse(d: String): Path {
        val p = Path()
        val tok = Regex("[MmLlHhVvCcSsQqTtAaZz]|-?(?:\\d+\\.?\\d*|\\.\\d+)(?:[eE][-+]?\\d+)?").findAll(d).map { it.value }.toList()
        var i = 0
        var cmd = 'M'
        var x = 0f; var y = 0f; var sx = 0f; var sy = 0f
        var cx = 0f; var cy = 0f            // last control point (for S / T)
        var lastCmd = ' '
        fun num(): Float = tok[i++].toFloat()
        while (i < tok.size) {
            val t = tok[i]
            if (t[0].isLetter()) { cmd = t[0]; i++ } else if (cmd == 'M') cmd = 'L' else if (cmd == 'm') cmd = 'l'
            val rel = cmd.isLowerCase()
            val ox = if (rel) x else 0f
            val oy = if (rel) y else 0f
            when (cmd.uppercaseChar()) {
                'M' -> { x = ox + num(); y = oy + num(); p.moveTo(x, y); sx = x; sy = y }
                'L' -> { x = ox + num(); y = oy + num(); p.lineTo(x, y) }
                'H' -> { x = ox + num(); p.lineTo(x, y) }
                'V' -> { y = oy + num(); p.lineTo(x, y) }
                'C' -> {
                    val x1 = ox + num(); val y1 = oy + num(); cx = ox + num(); cy = oy + num()
                    x = ox + num(); y = oy + num(); p.cubicTo(x1, y1, cx, cy, x, y)
                }
                'S' -> {
                    val (x1, y1) = if (lastCmd.uppercaseChar() in "CS") Pair(2 * x - cx, 2 * y - cy) else Pair(x, y)
                    cx = ox + num(); cy = oy + num(); x = ox + num(); y = oy + num(); p.cubicTo(x1, y1, cx, cy, x, y)
                }
                'Q' -> { cx = ox + num(); cy = oy + num(); x = ox + num(); y = oy + num(); p.quadTo(cx, cy, x, y) }
                'T' -> {
                    if (lastCmd.uppercaseChar() in "QT") { cx = 2 * x - cx; cy = 2 * y - cy } else { cx = x; cy = y }
                    x = ox + num(); y = oy + num(); p.quadTo(cx, cy, x, y)
                }
                'A' -> {
                    val rx = num(); val ry = num(); val rot = num()
                    val large = num() != 0f; val sweep = num() != 0f
                    val nx = ox + num(); val ny = oy + num()
                    arc(p, x, y, nx, ny, rx, ry, rot, large, sweep)
                    x = nx; y = ny
                }
                'Z' -> { p.close(); x = sx; y = sy }
            }
            lastCmd = cmd
        }
        return p
    }

    /** SVG elliptical arc (endpoint form) as cubic Béziers (SVG 1.1 F.6.5). */
    private fun arc(p: Path, x0: Float, y0: Float, x1: Float, y1: Float, rxIn: Float, ryIn: Float, rotDeg: Float, large: Boolean, sweep: Boolean) {
        if (x0 == x1 && y0 == y1) return
        var rx = abs(rxIn.toDouble()); var ry = abs(ryIn.toDouble())
        if (rx == 0.0 || ry == 0.0) { p.lineTo(x1, y1); return }
        val phi = Math.toRadians(rotDeg.toDouble())
        val cp = cos(phi); val sp = sin(phi)
        val dx = (x0 - x1) / 2.0; val dy = (y0 - y1) / 2.0
        val x1p = cp * dx + sp * dy; val y1p = -sp * dx + cp * dy
        val lam = x1p * x1p / (rx * rx) + y1p * y1p / (ry * ry)
        if (lam > 1) { rx *= sqrt(lam); ry *= sqrt(lam) }
        val num = rx * rx * ry * ry - rx * rx * y1p * y1p - ry * ry * x1p * x1p
        val den = rx * rx * y1p * y1p + ry * ry * x1p * x1p
        var co = sqrt(maxOf(0.0, num / den))
        if (large == sweep) co = -co
        val cxp = co * rx * y1p / ry; val cyp = -co * ry * x1p / rx
        val cx = cp * cxp - sp * cyp + (x0 + x1) / 2.0
        val cy = sp * cxp + cp * cyp + (y0 + y1) / 2.0
        fun ang(ux: Double, uy: Double, vx: Double, vy: Double): Double = atan2(ux * vy - uy * vx, ux * vx + uy * vy)
        val th1 = ang(1.0, 0.0, (x1p - cxp) / rx, (y1p - cyp) / ry)
        var dth = ang((x1p - cxp) / rx, (y1p - cyp) / ry, (-x1p - cxp) / rx, (-y1p - cyp) / ry)
        if (!sweep && dth > 0) dth -= 2 * PI else if (sweep && dth < 0) dth += 2 * PI
        val segs = ceil(abs(dth) / (PI / 2)).toInt().coerceAtLeast(1)
        val d = dth / segs
        val t = 4.0 / 3.0 * tan(d / 4)
        var a = th1
        for (s in 0 until segs) {
            val c1 = cos(a); val s1 = sin(a); val c2 = cos(a + d); val s2 = sin(a + d)
            fun px(ex: Double, ey: Double) = (cp * rx * ex - sp * ry * ey + cx).toFloat()
            fun py(ex: Double, ey: Double) = (sp * rx * ex + cp * ry * ey + cy).toFloat()
            p.cubicTo(
                px(c1 - t * s1, s1 + t * c1), py(c1 - t * s1, s1 + t * c1),
                px(c2 + t * s2, s2 - t * c2), py(c2 + t * s2, s2 - t * c2),
                px(c2, s2), py(c2, s2),
            )
            a += d
        }
    }
}

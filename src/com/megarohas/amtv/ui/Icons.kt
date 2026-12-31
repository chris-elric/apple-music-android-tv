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

/** The interface's own glyph set, from 24×24 SVG paths. */
object Icons {
    /**
     * Each glyph is one or more parts: "f" a filled shape, "s<w>" a line w units thick with round ends, "g<w>" a filled
     * shape with its corners rounded by a line w thick. Drawn for this app: one weight throughout.
     */
    private val PATHS = mapOf(
        "play" to "g1.4 M8 5.5v13l10.5-6.5z",
        "pause" to "s4 M8.3 6v12M15.7 6v12",
        "next" to "g1.4 M5.5 7v10l7-5zM13 7v10l7-5z",
        "prev" to "g1.4 M18.5 7v10l-7-5zM11 7v10l-7-5z",
        "shuffle" to "s1.9 M3.5 7.5h2.6c4.6 0 5.2 9 9.8 9h4M3.5 16.5h2.6c1.5 0 2.6-1 3.5-2.4M12.4 9.9c.9-1.4 2-2.4 3.5-2.4h4M17.6 5l2.7 2.5-2.7 2.5M17.6 14l2.7 2.5-2.7 2.5",
        "repeat" to "s1.9 M4 11.5V10a3 3 0 0 1 3-3h12M16.6 4.4L19.3 7l-2.7 2.6M20 12.5V14a3 3 0 0 1-3 3H5M7.4 14.4L4.7 17l2.7 2.6",
        "repeat1" to "s1.9 M4 11.5V10a3 3 0 0 1 3-3h12M16.6 4.4L19.3 7l-2.7 2.6M20 12.5V14a3 3 0 0 1-3 3H5M7.4 14.4L4.7 17l2.7 2.6|s1.7 M10.9 10.7L12.3 9.900V14.100",
        "favorite0" to "s1.8 M12 3.6l2.5 5.2 5.7.8-4.1 4 1 5.7-5.1-2.7-5.1 2.7 1-5.7-4.1-4 5.7-.8z",
        "favorite" to "g1.4 M12 3.6l2.5 5.2 5.7.8-4.1 4 1 5.7-5.1-2.7-5.1 2.7 1-5.7-4.1-4 5.7-.8z",
        "queue" to "s1.9 M4.500 6.500h.01M4.500 12h.01M4.500 17.500h.01M8.500 6.500h11M8.500 12h11M8.500 17.500h11",
        "lyrics" to "f M6.500 3.800h11a3.700 3.700 0 0 1 3.700 3.700v6.500a3.700 3.700 0 0 1-3.700 3.700h-6.100l-4 3.300c-.500.400-1.200 0-1.200-.600v-2.700a3.700 3.700 0 0 1-3.400-3.700V7.500a3.700 3.700 0 0 1 3.700-3.700zM8 8.300a.95.95 0 0 0 0 1.900h8a.95.95 0 0 0 0-1.900zM8 11.700a.95.95 0 0 0 0 1.900h5a.95.95 0 0 0 0-1.900z",
        "more" to "s3.4 M5.500 12h.01M12 12h.01M18.500 12h.01",
        "plus" to "s1.9 M12 5.500v13M5.500 12h13",
        "info" to "s1.9 M12 4a8 8 0 1 1 0 16 8 8 0 0 1 0-16zM12 11.200v5|s2.2 M12 8h.01",
        "person" to "f M7.9 8.1a4.1 4.1 0 1 0 8.2 0a4.1 4.1 0 1 0 -8.2 0zM4.300 19.300c.3-3.900 3.500-5.700 7.700-5.700s7.400 1.800 7.700 5.700c0 .5-.3.800-.8.800H5.100c-.5 0-.8-.3-.8-.800z",
        "video" to "f M5.4 6h7.3999999999999995a2.6 2.6 0 0 1 2.6 2.6v6.8a2.6 2.6 0 0 1 -2.6 2.6h-7.3999999999999995a2.6 2.6 0 0 1 -2.6 -2.6v-6.8a2.6 2.6 0 0 1 2.6 -2.6z|g1.4 M17.300 11l3.300-2.300v6.600L17.300 13z",
        "search" to "s1.9 M10.700 4.500a6.200 6.200 0 1 1 0 12.400 6.200 6.200 0 0 1 0-12.400zM15.300 15.300l4.400 4.400",
        "home" to "g1.6 M4.600 11.300L12 5l7.400 6.300M6.400 11v7a1 1 0 0 0 1 1h2.700v-4.200h3.800V19h2.700a1 1 0 0 0 1-1v-7L12 6.200z",
        "new" to "f M6.3 4.3h3a2 2 0 0 1 2 2v3a2 2 0 0 1 -2 2h-3a2 2 0 0 1 -2 -2v-3a2 2 0 0 1 2 -2zM6.3 12.7h3a2 2 0 0 1 2 2v3a2 2 0 0 1 -2 2h-3a2 2 0 0 1 -2 -2v-3a2 2 0 0 1 2 -2zM14.7 4.3h3a2 2 0 0 1 2 2v3a2 2 0 0 1 -2 2h-3a2 2 0 0 1 -2 -2v-3a2 2 0 0 1 2 -2zM14.7 12.7h3a2 2 0 0 1 2 2v3a2 2 0 0 1 -2 2h-3a2 2 0 0 1 -2 -2v-3a2 2 0 0 1 2 -2z",
        "radio" to "s4 M12 12h.01|s1.9 M8.500 15.500a5 5 0 0 1 0-7M15.500 8.500a5 5 0 0 1 0 7M5.700 18.300a9 9 0 0 1 0-12.600M18.300 5.700a9 9 0 0 1 0 12.600",
        "albums" to "f M6.6 9.2h10.8a2.6 2.6 0 0 1 2.6 2.6v5.3999999999999995a2.6 2.6 0 0 1 -2.6 2.6h-10.8a2.6 2.6 0 0 1 -2.6 -2.6v-5.3999999999999995a2.6 2.6 0 0 1 2.6 -2.6z|s1.9 M6.500 6.500h11M8.500 3.900h7",
        "playlists" to "s1.9 M4.500 6.500h11M4.500 11.200h7.500M4.500 15.900h5M17.300 17.300V9.500l3-.900|f M12.7 17.3a2.7 2.7 0 1 0 5.4 0a2.7 2.7 0 1 0 -5.4 0z",
        "recent" to "s1.9 M12 4a8 8 0 1 1 0 16 8 8 0 0 1 0-16zM12 7.500V12l3 2",
        "songs" to "s1.9 M10.300 17V6.300l8-1.800V15|f M5.2 17a2.8 2.8 0 1 0 5.6 0a2.8 2.8 0 1 0 -5.6 0zM13.2 15a2.8 2.8 0 1 0 5.6 0a2.8 2.8 0 1 0 -5.6 0z",
        "settings" to "s1.9 M4 7.500h9M17.500 7.500H20M4 16.500h2.500M11 16.500h9|s1.9 M15.300 5.300a2.200 2.200 0 1 1 0 4.400 2.200 2.200 0 0 1 0-4.400zM8.800 14.300a2.200 2.200 0 1 1 0 4.400 2.200 2.200 0 0 1 0-4.400z",
        "chevron" to "s2.2 M9.500 6l6 6-6 6",
        "check" to "s2.2 M5.500 12.500l4.300 4.300 8.700-9.300",
        "station" to "s4 M12 12h.01|s1.9 M8.500 15.500a5 5 0 0 1 0-7M15.500 8.500a5 5 0 0 1 0 7M5.700 18.300a9 9 0 0 1 0-12.600M18.300 5.700a9 9 0 0 1 0 12.600",
        "playnext" to "s1.9 M4.500 6.500h15M12.500 12h7M12.500 17.500h7|g1.4 M5 10.700v7.600l5.200-3.800z",
        "artists" to "f M7.9 8.1a4.1 4.1 0 1 0 8.2 0a4.1 4.1 0 1 0 -8.2 0zM4.300 19.300c.3-3.900 3.500-5.700 7.700-5.700s7.400 1.800 7.700 5.700c0 .5-.3.800-.8.800H5.100c-.5 0-.8-.3-.8-.800z",
        "explicit" to "f M4 3h16a1 1 0 0 1 1 1v16a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1zm5 4v10h6v-2h-4v-2h4v-2h-4V9h4V7z",
    )

    private val cache = HashMap<String, Path>()

    fun path(name: String): Path? = PATHS[name]?.let { d -> cache.getOrPut(name) { made(d) } }

    /** The parts joined into one outline (worked out 20 times larger, where the round ends come out round). */
    private fun made(spec: String): Path {
        val big = Matrix().apply { setScale(20f, 20f) }
        val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
        val out = Path()
        for (part in spec.split('|')) {
            val kind = part[0]; val cut = part.indexOf(' ')
            val shape = Svg.parse(part.substring(cut + 1)).apply { fillType = Path.FillType.EVEN_ODD; transform(big) }
            if (kind != 's') out.op(shape, Path.Op.UNION)
            if (kind != 'f') {
                val line = Path()
                pen.strokeWidth = part.substring(1, cut).toFloat() * 20f
                pen.getFillPath(shape, line)
                out.op(line, Path.Op.UNION)
            }
        }
        out.transform(Matrix().apply { setScale(.05f, .05f) })
        return out
    }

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

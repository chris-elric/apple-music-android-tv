package com.megarohas.amtv.ui

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.util.TypedValue
import android.widget.TextView

/**
 * Units, type and colours of the TV interface, the same numbers as its CSS (res/raw/tv_core.js and friends).
 * Sizes are the CSS's pixels of a 1280-wide page (Theme.dp turns them into screen pixels). Now Playing measures in
 * "1080p pixels" (u = screen height / 1080) like tv_player.js.
 */
object Theme {
    var density = 2f
        private set
    var screenW = 1920
        private set
    var screenH = 1080
        private set

    /** One pixel of a 1080p screen (Now Playing's --u). */
    val u: Float get() = screenH / 1080f

    lateinit var regular: Typeface
        private set
    lateinit var medium: Typeface
        private set
    lateinit var bold: Typeface
        private set

    fun init(c: Context) {
        val m = c.resources.displayMetrics
        screenW = m.widthPixels
        // The interface was drawn in a 1280-CSS-pixel-wide page: one of its pixels is 1/1280 of the screen's width,
        // whatever density the box reports (this TCL/Amlogic box says 2.0, i.e. 960 dp: a third too big).
        density = m.widthPixels / 1280f
        screenH = m.heightPixels
        // SF Pro Display: light → Regular, 500 → Medium, 600 and up → Bold (as the CSS maps the weights).
        fun font(name: String, fallback: Int) = try {
            Typeface.createFromAsset(c.assets, "fonts/SF-Pro-Display-$name.otf")
        } catch (e: Exception) {
            Typeface.create("sans-serif", fallback)
        }
        regular = font("Regular", Typeface.NORMAL)
        medium = font("Medium", Typeface.NORMAL)
        bold = font("Bold", Typeface.BOLD)
    }

    fun dp(v: Float): Float = v * density
    fun dp(v: Int): Int = Math.round(v * density)

    /** Typeface for a CSS font-weight. */
    fun weight(w: Int): Typeface = when {
        w >= 600 -> bold
        w >= 500 -> medium
        else -> regular
    }

    fun rgba(r: Int, g: Int, b: Int, a: Float): Int = Color.argb(Math.round(a * 255), r, g, b)
    fun white(a: Float): Int = rgba(255, 255, 255, a)
    fun black(a: Float): Int = rgba(0, 0, 0, a)

    const val TEXT = 0xFFF2F2F5.toInt()
    const val BASE = 0xFF0C0C0E.toInt()
    const val FOCUS_ROW = 0xF5FFFAF2.toInt()        // rgba(255,250,242,.96)

    /** Text set the way the CSS does: px size, weight, colour, one line with an ellipsis unless asked otherwise. */
    fun text(tv: TextView, sizeCss: Float, weight: Int, color: Int, tracking: Float = -0.003f) {
        tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, dp(sizeCss))
        tv.typeface = weight(weight)
        tv.setTextColor(color)
        tv.letterSpacing = tracking
        tv.includeFontPadding = false
    }

    /** "#rrggbb" of Apple's artwork colour, or [fallback]. */
    fun parse(hex: String?, fallback: Int = 0xFF1C1C1E.toInt()): Int {
        val h = hex?.removePrefix("#") ?: return fallback
        if (!h.matches(Regex("[0-9a-fA-F]{6}"))) return fallback
        return 0xFF000000.toInt() or h.toInt(16)
    }
}

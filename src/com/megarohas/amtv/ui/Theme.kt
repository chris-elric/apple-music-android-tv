package com.megarohas.amtv.ui

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.util.TypedValue
import android.widget.TextView

/**
 * Units, type and colours of the TV interface, the same numbers as its CSS (res/raw/tv_core.js and friends).
 * A CSS pixel in the WebView is one density-independent pixel, so every size here is in dp. Now Playing measures in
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
        density = m.density                                   // a CSS pixel of the page was one dp
        screenH = m.heightPixels
        // SF Pro Display: light → Regular, 500 → Medium, 600 and up → Bold (as the CSS maps the weights).
        fun font(name: String, fallback: Int) = try {
            Typeface.createFromAsset(c.assets, "fonts/SF-Pro-Display-$name.otf")
        } catch (e: Exception) {
            Typeface.create("sans-serif", fallback)
        }
        /*
         * Android 10+: SF Pro first, then the system's own fonts for what it lacks (Japanese, Korean, Chinese…),
         * asked for at a weight just under 600: the CJK fonts come in one weight, and asked for at 700 Android
         * thickened them artificially (smeared lyrics); the page said `font-synthesis: none` for the same reason.
         */
        fun withFallback(name: String, weight: Int, ask: Int): Typeface? = if (android.os.Build.VERSION.SDK_INT < 29) null else try {
            val f = android.graphics.fonts.Font.Builder(c.assets, "fonts/SF-Pro-Display-$name.otf").setWeight(weight).build()
            // Japanese: Apple's own SF Pro JP at the same weight (what Apple Music shows lyrics in); then the system
            val jp = try {
                android.graphics.fonts.FontFamily.Builder(android.graphics.fonts.Font.Builder(c.assets, "fonts/SF-Pro-JP-$name.otf").setWeight(weight).build()).build()
            } catch (e: Throwable) { null }
            Typeface.CustomFallbackBuilder(android.graphics.fonts.FontFamily.Builder(f).build())
                .apply { if (jp != null) addCustomFallback(jp) }
                .setSystemFallback("sans-serif")
                .setStyle(android.graphics.fonts.FontStyle(ask, android.graphics.fonts.FontStyle.FONT_SLANT_UPRIGHT))
                .build()
        } catch (e: Throwable) { null }
        regular = withFallback("Regular", 400, 400) ?: font("Regular", Typeface.NORMAL)
        medium = withFallback("Medium", 500, 500) ?: font("Medium", Typeface.NORMAL)
        bold = withFallback("Bold", 700, 590) ?: font("Bold", Typeface.BOLD)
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

    /**
     * CSS `line-height: <mult>`: lines [mult] × the font size apart. Android's own multiplier scales the font's
     * line height instead (SF Pro's is 1.19× its size), which spread every wrapped text a fifth of a line further
     * than the page. Set after the size and typeface (and again if the size changes).
     */
    fun lineHeight(tv: TextView, mult: Float) {
        val px = Math.round(tv.textSize * mult)
        if (android.os.Build.VERSION.SDK_INT >= 28) tv.setLineHeight(px)
        else { val fm = tv.paint.fontMetricsInt; tv.setLineSpacing((px - (fm.descent - fm.ascent)).toFloat(), 1f) }
    }

    /** A single line whose CSS box is [boxPx] tall (its line-height), plus the CSS padding [top]/[bottom]. */
    fun lineBox(tv: TextView, boxPx: Float, top: Float = 0f, bottom: Float = 0f) {
        val fm = tv.paint.fontMetrics
        val half = maxOf(0f, (boxPx - (fm.descent - fm.ascent)) / 2f)
        tv.setPadding(tv.paddingLeft, Math.round(top + half), tv.paddingRight, Math.round(bottom + half))
    }

    /** Text set the way the CSS does: px size, weight, colour, one line with an ellipsis unless asked otherwise. */
    fun text(tv: TextView, sizeCss: Float, weight: Int, color: Int, tracking: Float = -0.003f) {
        tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, dp(sizeCss))
        tv.typeface = weight(weight)
        tv.setTextColor(color)
        tv.letterSpacing = tracking
        tv.includeFontPadding = false
        smooth(tv)
    }

    /** Letters placed at fractions of a pixel: rounded to whole ones, some spaces between words all but closed. */
    fun smooth(tv: TextView) { tv.paintFlags = tv.paintFlags or android.graphics.Paint.SUBPIXEL_TEXT_FLAG }

    /** "#rrggbb" of Apple's artwork colour, or [fallback]. */
    fun parse(hex: String?, fallback: Int = 0xFF1C1C1E.toInt()): Int {
        val h = hex?.removePrefix("#") ?: return fallback
        if (!h.matches(Regex("[0-9a-fA-F]{6}"))) return fallback
        return 0xFF000000.toInt() or h.toInt(16)
    }
}

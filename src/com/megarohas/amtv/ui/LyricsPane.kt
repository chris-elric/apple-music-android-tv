package com.megarohas.amtv.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import android.os.SystemClock
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ReplacementSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.animation.LinearInterpolator
import android.view.animation.PathInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import com.megarohas.amtv.data.Async
import com.megarohas.amtv.data.Lyrics
import com.megarohas.amtv.data.Prefs
import com.megarohas.amtv.data.t
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The lyrics column of Now Playing (tv_player.js showLyrics / tick): big bold lines, the one being sung lit and
 * scaled up, its words filled as they are sung (a soft wipe across each word), translation / romanization under it,
 * backing vocals smaller, duet lines on the right, instrumental pauses as three dots that light one by one; lines far
 * from the sung one go soft. The column glides so the sung line sits at 38% of the screen (classic: 47%).
 * Untimed lyrics glide up slowly over the song.
 */
class LyricsPane(
    c: Context,
    private val std: Boolean,
    /** The song's clock in ms (interpolated by Now Playing). */
    private val pos: () -> Double,
    private val playing: () -> Boolean,
    /** Where the sung line goes, in this column's coordinates. */
    private val anchorY: () -> Float,
) : LinearLayout(c) {
    companion object {
        private const val LEAD_MS = 200                       // lyrics a touch early read as in sync
        private const val GAP_INTRO = 2500; private const val GAP_MID = 4000; private const val GAP_LEAD = 350
    }

    private fun u(v: Float) = v * Theme.u
    private fun ui(v: Float) = (v * Theme.u).roundToInt()

    /** Paper (the lyrics white) and, in the classic layout, the accent colour of the cover. */
    private val paper = intArrayOf(242, 242, 245)
    var acc = intArrayOf(255, 255, 255)
    private fun paper(a: Float) = Color.argb((a * 255).roundToInt(), paper[0], paper[1], paper[2])
    private fun accent(a: Float) = Color.argb((a * 255).roundToInt(), acc[0], acc[1], acc[2])

    private var lines: List<Lyrics.Line> = emptyList()
    private var plainOnly = false
    private val views = ArrayList<LineView>()
    private var active = -1
    private var timer: Runnable? = null
    private var scrollAnim: ValueAnimator? = null
    var shownFor: List<Lyrics.Line>? = null
        private set

    init {
        orientation = VERTICAL
        clipChildren = false
        setPadding(ui(70f), 0, ui(40f), 0)
    }

    /**
     * CSS `line-height: <mult>`: baselines [mult] × the font size apart. Android's multiplier scales the font's own
     * line height instead (SF Pro's is 1.19× its size), which put the lines of one verse a fifth of a line further
     * apart than the page did, as if a new verse had started.
     */
    private fun exactLine(tv: TextView, size: Float, mult: Float) {
        val px = (size * mult).roundToInt()
        if (Build.VERSION.SDK_INT >= 28) tv.setLineHeight(px)
        else { val fm = tv.paint.fontMetricsInt; tv.setLineSpacing((px - (fm.descent - fm.ascent)).toFloat(), 1f) }
    }

    private fun now(): Int = (pos() + LEAD_MS + Prefs.int("delay")).roundToInt()

    // ---------------------------------------------------------------- building

    /** Pauses where nobody sings (the intro, an instrumental break) become lines of their own: three dots. */
    private fun withGaps(list: List<Lyrics.Line>): List<Lyrics.Line> {
        val out = ArrayList<Lyrics.Line>()
        var prevEnd = 0; var prevDuet = false
        list.forEachIndexed { i, l ->
            if (l.s >= 0) {
                val room = l.s - prevEnd
                if (room >= (if (i == 0) GAP_INTRO else GAP_MID)) {
                    out.add(Lyrics.Line(prevEnd + if (i == 0) 0 else 250, l.s - GAP_LEAD, duet = if (i == 0) l.duet else prevDuet, gap = true))
                }
                prevEnd = maxOf(prevEnd, if (l.e >= 0) l.e else l.s, l.bg?.e ?: 0)
                prevDuet = l.duet
            }
            out.add(l)
        }
        return out
    }

    fun show(res: Lyrics.Result, writers: List<String>, composer: String) {
        stop()
        shownFor = res.lines
        val src = res.lines
        plainOnly = src.none { it.s >= 0 }
        lines = if (plainOnly) src else withGaps(src)
        active = -1
        removeAllViews(); views.clear()
        for (l in lines) {
            val v = LineView(l)
            views.add(v)
            addView(v, LayoutParams(-1, -2).apply { bottomMargin = ui(if (std) 60f else 76f) })
        }
        // who wrote it and where the words came from, small and quiet after the last line
        val w = writers.ifEmpty { composer.split(Regex("\\s*(?:,|&| y | and | e | et | und )\\s*")).map { it.trim() }.filter { it.isNotEmpty() } }.distinct()
        val cred = LinearLayout(context).apply { orientation = VERTICAL }
        fun credLine(s: String) = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_PX, u(26f)); typeface = Theme.weight(600)
            setTextColor(if (std) accent(.55f) else paper(.5f)); includeFontPadding = false; exactLine(this, u(26f), 1.45f); text = s
        }
        // `.lcred`: line-height 1.45; `div + div { margin-top: .35em }`
        if (w.isNotEmpty()) cred.addView(credLine(t("Авторы: ") + w.joinToString(", ")))
        if (res.source.isNotEmpty()) cred.addView(credLine(t("Текст: ") + res.source),
            LayoutParams(-1, -2).apply { if (cred.childCount > 0) topMargin = (u(26f) * .35f).roundToInt() })
        // where the translation came from (Apple, Musixmatch, Google, or the AI and which one)
        trCred = credLine("").also { tv ->
            trShown = res.trSource
            trLabel(tv, res.trSource, res.aiState)
            cred.addView(tv, LayoutParams(-1, -2).apply { topMargin = (u(26f) * .35f).roundToInt() })
        }
        if (cred.childCount > 0) addView(cred, LayoutParams(-1, -2).apply { topMargin = ui(30f); bottomMargin = ui(200f) })
        translationY = 0f
        post {
            if (plainOnly) { plainScroll(); return@post }
            soften(0)
            scrollTo(0, false)
            tick()
        }
    }

    /** Translation / romanization arrived after the lines: put them under each line, nothing restarts. */
    private var trCred: TextView? = null
    private var trShown = ""

    /** "Translation: Google · AI translating…" — the source, and the AI's state while it has none yet. */
    private fun trLabel(tv: TextView, src: String, ai: String) {
        val parts = ArrayList<String>()
        if (src.isNotEmpty()) parts.add(t("Перевод") + ": " + src)
        if (ai == "…") parts.add(t("ИИ переводит…")) else if (ai.isNotEmpty()) parts.add(t("ИИ недоступен") + " (" + ai + ")")
        tv.text = parts.joinToString(" · ")
        tv.visibility = if (parts.isEmpty()) GONE else VISIBLE
    }

    fun refresh(list: List<Lyrics.Line>, trSource: String = trShown, aiState: String = "") {
        if (list !== shownFor) return
        // a better translation replacing the first one (the AI's over Google's) fades in
        val swap = trShown.isNotEmpty() && trSource != trShown
        for (v in views) {
            v.fillExtras()
            if (swap) v.fadeExtras()
        }
        trShown = trSource
        trCred?.let { trLabel(it, trSource, aiState) }
        if (!plainOnly) post { scrollTo(if (active >= 0) active else max(0, lines.indexOfFirst { it.s > pos() }), false) }
    }

    fun clear() {
        stop()
        shownFor = null
        lines = emptyList(); views.clear(); removeAllViews()
        translationY = 0f
    }

    fun stop() {
        Async.cancel(timer)
        scrollAnim?.cancel()
        for (v in views) v.frames(false)
    }

    // ---------------------------------------------------------------- moving

    private fun scrollTo(i: Int, animate: Boolean = true) {
        val el = views.getOrNull(i) ?: return
        val to = -(el.top - anchorY())
        scrollAnim?.cancel()
        if (!animate) { translationY = to; return }
        scrollAnim = ValueAnimator.ofFloat(translationY, to).apply {
            duration = 450
            interpolator = PathInterpolator(.2f, .72f, .2f, 1f)
            addUpdateListener { translationY = it.animatedValue as Float }
            start()
        }
    }

    /** Lyrics without timing: one slow linear glide that ends with the song. */
    fun plainScroll() {
        if (!plainOnly || views.isEmpty()) return
        scrollAnim?.cancel()
        val dur = Playback.duration * 1000
        val first = views[0].top.toFloat()
        val range = max(0f, height - first - Theme.screenH * .3f)
        val p = if (dur > 0) (pos() / dur).coerceIn(0.0, 1.0).toFloat() else 0f
        fun at(f: Float) = -(first - anchorY() + range * f)
        translationY = at(p)
        if (playing() && dur > 0 && p < 1) {
            scrollAnim = ValueAnimator.ofFloat(p, 1f).apply {
                duration = max(100L, (dur - pos()).toLong())
                interpolator = LinearInterpolator()
                addUpdateListener { translationY = at(it.animatedValue as Float) }
                start()
            }
        }
    }

    /** Lines far from the one being sung go soft (set when the line changes, never per frame). */
    private fun soften(c: Int) {
        views.forEachIndexed { i, v ->
            val d = abs(i - c)
            v.setSoft(if (d > 6) 0 else if (d >= 4) 4 else if (d >= 3) 3 else if (d >= 2) 2 else if (d >= 1) 1 else 0)
        }
    }

    /** Light the line due now, then sleep until a line starts or ends. Words are drawn from the clock each frame. */
    fun tick() {
        Async.cancel(timer)
        if (lines.isEmpty() || !isAttachedToWindow) return
        if (plainOnly) { plainScroll(); return }
        val t = now()
        var passed = -1
        for (i in lines.indices) { if (lines[i].s in 0..t) passed = i else if (lines[i].s > t) break }
        val L = lines.getOrNull(passed)
        val cur = if (L != null && t <= max(L.e, L.bg?.e ?: 0) + 250) passed else -1
        if (cur != active) {
            if (active >= 0) views.getOrNull(active)?.setActive(false)
            active = cur
            views.forEachIndexed { i, v -> v.past = i < passed && i != active }
            if (active >= 0) views[active].setActive(true)
            if (passed >= 0) { soften(if (active >= 0) active else passed); scrollTo(if (active >= 0) active else passed) }
        }
        for (v in views) v.frames(v.isActive && playing())
        var next = Int.MAX_VALUE
        if (L != null && active >= 0) next = min(next, max(L.e, L.bg?.e ?: 0) + 251)
        lines.firstOrNull { it.s > t }?.let { next = min(next, it.s) }
        if (playing() && next < Int.MAX_VALUE) timer = Async.later(max(20L, (next - t).toLong())) { tick() }
    }

    /** The clock jumped (a seek): everything worked out again. */
    fun resync() { active = -1; for (v in views) v.setActive(false); tick() }

    // ---------------------------------------------------------------- one line

    private val baseSize get() = u(if (std) 68f else 72f)

    /** A word: drawn by itself so the part already sung can be filled as the clock moves across it. */
    private inner class WordSpan(val w: Lyrics.Word, val bg: Boolean) : ReplacementSpan() {
        private val shaderPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        // The soft edge of the fill: one gradient, made again only when the colours change, slid and stretched under
        // the word by its matrix (a new gradient 30 times a second made garbage that ended in collector pauses).
        private var edgeShader: LinearGradient? = null
        private var edgeLit = 0; private var edgeDim = 0
        private val edgeM = android.graphics.Matrix()
        private var wdSize = -1f; private var wdCached = 0f
        override fun getSize(p: Paint, text: CharSequence, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int {
            if (fm != null) p.getFontMetricsInt(fm)
            wdSize = p.textSize; wdCached = p.measureText(text, start, end)
            return wdCached.roundToInt()
        }

        override fun draw(cv: Canvas, text: CharSequence, start: Int, end: Int, x: Float, top: Int, y: Int, bottom: Int, p: Paint) {
            val lv = owner ?: return
            val t = now()
            val on = lv.isActive
            val dim = lv.dimColor(bg)
            val lit = lv.litColor(bg)
            val wd = if (p.textSize == wdSize) wdCached else p.measureText(text, start, end).also { wdSize = p.textSize; wdCached = it }
            when {
                !on || t < w.s -> { p.color = dim; cv.drawText(text, start, end, x, y.toFloat(), p) }
                t >= w.e -> { p.color = lit; cv.drawText(text, start, end, x, y.toFloat(), p) }
                else -> {
                    // the fill moving across the word
                    val f = ((t - w.s).toFloat() / max(1, w.e - w.s)).coerceIn(0f, 1f)
                    val edge = x + wd * (-0.1f + 1.2f * f)
                    shaderPaint.set(p)
                    // opaque paint: the TextView's own (dim, translucent) text colour would otherwise multiply into
                    // the gradient, and the lit part shone at half strength until the word ended and jumped to full
                    shaderPaint.color = Color.BLACK
                    // the page's gradient (45%→55% of a background 220% wide): a soft edge 22% of the word
                    var sh = edgeShader
                    if (sh == null || edgeLit != lit || edgeDim != dim) {
                        sh = LinearGradient(-.5f, 0f, .5f, 0f, lit, dim, Shader.TileMode.CLAMP)
                        edgeShader = sh; edgeLit = lit; edgeDim = dim
                    }
                    edgeM.setScale(maxOf(1e-3f, wd * .22f), 1f)
                    edgeM.postTranslate(edge, 0f)
                    sh.setLocalMatrix(edgeM)
                    shaderPaint.shader = sh
                    cv.drawText(text, start, end, x, y.toFloat(), shaderPaint)
                }
            }
        }
        var owner: LineView? = null
    }

    private inner class LineView(val l: Lyrics.Line) : LinearLayout(context) {
        var isActive = false
            private set
        var past = false
        private val main = TextView(context)
        private val extras = ArrayList<View>()
        private var spans = ArrayList<WordSpan>()
        private var gapView: GapView? = null
        private var looping = false
        private val lineTimed = l.words.isEmpty()

        init {
            orientation = VERTICAL
            clipChildren = false
            pivotX = 0f
            if (l.duet) gravity = Gravity.END
            if (l.gap) {
                val g = GapView(l)
                gapView = g
                addView(g, LayoutParams(-1, (baseSize * .5f).roundToInt()))
            } else {
                style(main, if (l.back) u(54f) else baseSize)
                main.gravity = if (l.duet) Gravity.END else Gravity.START
                if (l.words.isNotEmpty() && l.words.all { it.s >= 0 }) main.text = words(l.words, false)
                else main.text = l.body
                addView(main, LayoutParams(-1, -2))
                alignCjk(main)
                fillExtras()
            }
            paint()
            post { pivotX = if (l.duet) width.toFloat() else 0f; pivotY = height / 2f }
        }

        private fun style(tv: TextView, size: Float) {
            tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
            tv.typeface = Theme.weight(700)
            tv.letterSpacing = -.012f
            tv.includeFontPadding = false
            exactLine(tv, size, 1.17f)
        }

        private fun words(ws: List<Lyrics.Word>, bg: Boolean): CharSequence {
            val sb = SpannableStringBuilder()
            ws.forEachIndexed { i, w ->
                val st = sb.length
                sb.append(w.t)
                val span = WordSpan(w, bg).also { it.owner = this; spans.add(it) }
                sb.setSpan(span, st, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                if (i < ws.size - 1) sb.append(' ')
            }
            return sb
        }

        fun fadeExtras() {
            for (e in extras) if (e.tag != "bg") { val a = e.alpha; e.alpha = 0f; e.animate().alpha(a).setDuration(380).start() }
        }

        fun fillExtras() {
            if (l.gap) return
            for (e in extras) removeView(e)
            extras.clear()
            spans.removeAll { it.bg }
            // `.xl`: half the line's size, line-height 1.2, margin-top .26em (.2em the romanization `.xr`, .12em
            // for a second one right under the first)
            fun xl(text: String, size: Float, top: Float): TextView = TextView(context).apply {
                style(this, size); this.text = text; gravity = main.gravity
                letterSpacing = 0f; exactLine(this, size, 1.2f)
            }.also { v -> extras.add(v); addView(v, LayoutParams(-1, -2).apply { topMargin = (size * top).roundToInt() }) }
            val s = main.textSize
            if (l.rm.isNotEmpty()) xl(l.rm, s * .5f, .2f).alpha = .85f
            if (l.tr.isNotEmpty()) xl(l.tr, s * .5f, if (l.rm.isNotEmpty()) .12f else .26f)
            val b = l.bg
            if (b != null && b.text.isNotEmpty()) {
                val bt = TextView(context).apply { style(this, s * .6f); gravity = main.gravity }
                bt.text = if (b.words.isNotEmpty() && b.words.all { it.s >= 0 }) words(b.words, true) else b.text
                bt.tag = "bg"
                extras.add(bt); addView(bt, LayoutParams(-1, -2).apply { topMargin = (s * .6f * .12f).roundToInt() })
                if (b.rm.isNotEmpty()) xl(b.rm, s * .6f * .78f, .18f).alpha = .85f
                if (b.tr.isNotEmpty()) xl(b.tr, s * .6f * .78f, .18f)
            }
            paint()
        }

        /**
         * A line that starts with a Japanese, Chinese or Korean character: such glyphs sit further in from the left
         * of their box than Latin ones, so the line looked indented against its romanization and translation. The
         * line is moved left by the difference (measured on the glyph itself).
         */
        private fun alignCjk(tv: TextView) {
            if (l.duet) return
            val txt = tv.text?.toString().orEmpty().trimStart()
            if (txt.isEmpty() || txt.codePointAt(0) < 0x2E80) return
            val b = android.graphics.Rect()
            val n = Character.charCount(txt.codePointAt(0))
            tv.paint.getTextBounds(txt, 0, n, b)
            val latin = tv.textSize * .036f                      // SF Pro's own left bearing, what the other lines show
            val off = b.left - latin
            if (off > 1f) tv.translationX = -off
        }

        fun dimColor(bg: Boolean): Int = when {
            bg -> if (std) accent(if (isActive) .42f else .35f) else paper(if (isActive) .42f else .35f)
            std -> accent(if (isActive) .62f else .5f)
            else -> paper(if (isActive) .5f else .42f)
        }
        fun litColor(bg: Boolean): Int = paper(if (bg) .9f else .98f)

        fun paint() {
            if (l.gap) { gapView?.invalidate(); return }
            val plain = l.s < 0
            main.setTextColor(when {
                plain -> if (std) accent(.6f) else paper(.6f)
                isActive && lineTimed -> paper(.98f)
                else -> dimColor(false)
            })
            for (e in extras) if (e is TextView && e.text !is Spanned) e.setTextColor(
                if (e.tag == "bg") dimColor(true)
                else if (std) (if (isActive) paper(.85f) else accent(.62f)) else paper(if (isActive) .8f else .5f))
            val sc = if (plain) .92f else if (isActive) 1f else .934f
            animate().scaleX(sc).scaleY(sc).setDuration(300).start()
            main.invalidate(); for (e in extras) e.invalidate()
        }

        fun setActive(on: Boolean) {
            if (isActive == on) return
            isActive = on
            gapView?.active = on
            paint()
        }

        private var soft = -1
        fun setSoft(level: Int) {
            if (soft == level) return
            soft = level
            if (Build.VERSION.SDK_INT >= 31) {
                val r = u(when (level) { 1 -> 3.2f; 2 -> 5f; 3 -> 7f; 4 -> 9f; else -> 0f })
                setRenderEffect(if (r > 0) RenderEffect.createBlurEffect(r, r, Shader.TileMode.DECAL) else null)
            } else alpha = when (level) { 1 -> .85f; 2 -> .7f; 3 -> .58f; 4 -> .48f; else -> 1f }
        }

        /** While the line is sung its words are redrawn from the clock, once per screen refresh (a 33 ms timer fell
         *  between the 60 Hz frames and the fill moved in uneven steps). */
        private val frame = object : Runnable {
            private var odd = false
            override fun run() {
                if (!looping) return
                // on a box that can't keep up, every other refresh: an even 30 a second instead of an uneven rate
                odd = !odd
                if (!odd || Perf.lateRatio < .34f) { main.invalidate(); for (e in extras) e.invalidate(); gapView?.invalidate() }
                postOnAnimation(this)
            }
        }
        fun frames(on: Boolean) {
            if (on == looping) { if (!on) { main.invalidate(); gapView?.invalidate() }; return }
            looping = on
            removeCallbacks(frame)
            if (on) post(frame) else { main.invalidate(); for (e in extras) e.invalidate(); gapView?.invalidate() }
        }
    }

    /** An instrumental pause: three dots lighting one by one over the pause, the group breathing (1.8 s). */
    private inner class GapView(val l: Lyrics.Line) : View(context) {
        var active = false
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(cv: Canvas) {
            val d = u(if (std) 68f else 72f) * .3f
            val gap = u(if (std) 68f else 72f) * .24f
            val total = 3 * d + 2 * gap
            val x0 = if (l.duet) width - total else 0f
            val cy = height / 2f
            val dur = max(300, l.e - l.s)
            val done = (now() - l.s).toFloat()
            val breath = if (active) 1f + .06f * (1 + sin(SystemClock.uptimeMillis() / 1800.0 * Math.PI).toFloat()) else 1f
            cv.save()
            cv.scale(breath, breath, if (l.duet) width.toFloat() else 0f, cy)
            for (k in 0 until 3) {
                val f = if (active) ((done - k * dur / 3f) / (dur / 3f)).coerceIn(0f, 1f) else 0f
                p.color = paper(.98f)
                p.alpha = ((.28f + .72f * f) * 255).roundToInt()
                val r = d / 2 * (.88f + .12f * f)
                cv.drawCircle(x0 + d / 2 + k * (d + gap), cy, r, p)
            }
            cv.restore()
        }
    }
}

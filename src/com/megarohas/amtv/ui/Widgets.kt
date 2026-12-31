package com.megarohas.amtv.ui

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.megarohas.amtv.data.Async
import com.megarohas.amtv.data.Images
import com.megarohas.amtv.data.Res
import com.megarohas.amtv.data.t
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

private fun ctx() = Tv.act
private fun dp(v: Int) = Theme.dp(v)
private fun dpf(v: Float) = Theme.dp(v)

/**
 * A rounded rectangle whose outline (what the focus shadow follows) has the same corners as the drawing: a pill's
 * "999" radius, wider than half its height, gave Android's shadow a square outline.
 */
open class Rounded : GradientDrawable() {
    override fun getOutline(o: Outline) {
        val b = bounds
        val r = minOf(cornerRadius, b.height() / 2f, b.width() / 2f)
        o.setRoundRect(b, r)
        o.alpha = 1f
    }
}

/** Rounded background with a colour (and an optional stroke). */
fun round(color: Int, radiusDp: Float, stroke: Int = 0, strokeDp: Float = 0f): GradientDrawable = Rounded().apply {
    setColor(color); cornerRadius = dpf(radiusDp)
    if (stroke != 0) setStroke(dpf(strokeDp).roundToInt(), stroke)
}

fun label(text: CharSequence, size: Float, weight: Int, color: Int, lines: Int = 1): TextView = TextView(ctx()).apply {
    Theme.text(this, size, weight, color)
    this.text = text
    if (lines == 1) { isSingleLine = true; ellipsize = TextUtils.TruncateAt.END } else { maxLines = lines; ellipsize = TextUtils.TruncateAt.END }
}

/** A glyph view of [sizeDp]. */
fun icon(name: String, sizeDp: Float, color: Int, flip: Boolean = false): ImageView = ImageView(ctx()).apply {
    val px = dpf(sizeDp).roundToInt()
    setImageDrawable(Icons.drawable(name, px, color, flip))
    layoutParams = LinearLayout.LayoutParams(px, px)
}

fun setIconColor(v: ImageView, color: Int) { (v.drawable as? IconDrawable)?.color = color }

/**
 * A picture from Apple's artwork template: placeholder colour (the art's own bgColor) until it loads; rounded
 * corners or a circle; cropped to fill. Pictures load only once they come near the screen ([ArtLoader]), at the size
 * shown, and are let go when their screen is hidden. A focus ring can be drawn over it ([ring]).
 */
class ArtView(c: Context, private val radiusDp: Float, private val circle: Boolean = false) : ImageView(c) {
    var url = ""
        private set
    /** Waiting for [ArtLoader] to find it near the screen. */
    internal var wanted = false
    /** How lit it is (0–1): focused, a soft light from the top left and a bright top edge, as on a tilted card. */
    var shine = 0f
        set(v) { if (field != v) { field = v; invalidate() } }
    private var glow: Paint? = null
    private var edge: Paint? = null
    private var litW = 0; private var litH = 0

    init {
        scaleType = ScaleType.CENTER_CROP
        clipToOutline = true
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                if (circle) outline.setOval(0, 0, view.width, view.height)
                else outline.setRoundRect(0, 0, view.width, view.height, dpf(radiusDp))
            }
        }
        setBackgroundColor(Theme.white(.1f))
        // placeholder colour and picture fade together, without an offscreen layer per picture
        forceHasOverlappingRendering(false)
    }

    override fun onDraw(canvas: android.graphics.Canvas) {
        super.onDraw(canvas)
        if (shine <= 0f || width == 0) return
        if (glow == null || litW != width || litH != height) {
            litW = width; litH = height
            val w = width.toFloat(); val h = height.toFloat()
            glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = android.graphics.RadialGradient(0f, 0f, 1f, intArrayOf(Theme.white(.30f), Theme.white(.13f), Theme.white(.03f), 0), floatArrayOf(0f, .42f, .78f, 1f), android.graphics.Shader.TileMode.CLAMP)
                    .apply { setLocalMatrix(android.graphics.Matrix().apply { setScale(w * .8f, h * .55f); postTranslate(w * .32f, h * .08f) }) }
            }
            edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE; strokeWidth = dpf(2f)
                shader = android.graphics.LinearGradient(0f, 0f, 0f, h * .3f, Theme.white(.55f), 0, android.graphics.Shader.TileMode.CLAMP)
            }
        }
        glow!!.alpha = (shine * 255).toInt(); edge!!.alpha = (shine * 255).toInt()
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), glow!!)
        if (circle) canvas.drawOval(0f, 0f, width.toFloat(), height.toFloat(), edge!!)
        else canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), dpf(radiusDp), dpf(radiusDp), edge!!)
    }

    fun set(art: org.json.JSONObject?, wPx: Int, hPx: Int, crop: String? = null) {
        Res.color(art)?.let { setBackgroundColor(Theme.parse(it)) }
        // callers ask for twice the CSS size; on a TV that is more than the screen shows: ask for what it shows
        val k = minOf(1f, Theme.density / 2f)
        load(Res.art(art, kotlin.math.ceil(wPx * k).toInt(), kotlin.math.ceil(hPx * k).toInt(), crop))
    }

    fun load(u: String) {
        url = u
        if (u.isEmpty()) { wanted = false; setImageDrawable(null); setBackgroundColor(Theme.white(.12f)); return }
        Images.cachedArt(u)?.let { wanted = false; setImageBitmap(it); return }
        setImageDrawable(null)
        wanted = true
        if (isAttachedToWindow) ArtLoader.want(this)
    }

    /** Let the picture go (its screen is hidden); it comes back from the cache once seen again. */
    fun release() {
        ArtLoader.holding.remove(this)
        if (url.isEmpty() || drawable == null) return
        setImageDrawable(null)
        wanted = true
        if (isAttachedToWindow) ArtLoader.want(this)
    }

    internal fun show(b: Bitmap, fade: Boolean) {
        setImageBitmap(b)
        ArtLoader.holding.add(this)
        if (fade) { alpha = 0f; animate().alpha(1f).setDuration(220).start() } else { animate().cancel(); alpha = 1f }
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); if (wanted) ArtLoader.want(this) }
    override fun onDetachedFromWindow() { super.onDetachedFromWindow(); ArtLoader.forget(this); ArtLoader.holding.remove(this) }
}

/**
 * Starts the downloads and decodes of pictures that are near the screen (one screen around it), nearest first, a few
 * times a second at most; pictures that arrive during a screen transition are put in when it ends, so a fade never
 * forces the moving screen to be drawn again.
 */
object ArtLoader {
    private val waiting = LinkedHashSet<ArtView>()
    private val arrived = ArrayList<Pair<ArtView, Bitmap>>()
    /** Pictures put in by the loader: the ones that end up far off (three screens away) are let go, so the memory
     *  cache can drop them; they come back from it, or the disk, when seen again. */
    internal val holding = LinkedHashSet<ArtView>()
    private var lastSweep = 0L
    private var flushQueued = false
    private var hooked: View? = null
    private var lastScan = 0L
    private var scanQueued = false
    private val loc = IntArray(2)
    /** Pictures that failed: not asked again before their time (each failure waits longer, up to a minute). */
    private val failed = HashMap<String, Pair<Long, Int>>()
    @Volatile var failures = 0
    @Volatile var lastError = ""
    @Volatile var loading = 0
    /** True while a screen transition runs (Tv). */
    var hold = false
        set(v) { field = v; if (!v) flush() }

    fun want(v: ArtView) {
        waiting.add(v)
        hook()
        queueScan()
    }

    fun forget(v: ArtView) { waiting.remove(v) }

    private fun hook() {
        if (!Tv.built) return
        val r = Tv.root
        if (hooked === r) return
        hooked = r
        // something moved (a shelf slid, the page scrolled): look again, at most every 90 ms
        r.viewTreeObserver.addOnPreDrawListener {
            if (waiting.isNotEmpty() && SystemClock.uptimeMillis() - lastScan > 90) queueScan()
            true
        }
    }

    private fun queueScan() {
        if (scanQueued || !Tv.built) return
        scanQueued = true
        Tv.root.postOnAnimation { scanQueued = false; scan() }
    }

    /** Now (before a screen is shown): what is cached goes in at once, the rest starts loading. */
    fun scan() {
        lastScan = SystemClock.uptimeMillis()
        if (lastScan - lastSweep > 1500 && !hold) { lastSweep = lastScan; sweep() }
        if (waiting.isEmpty()) return
        val W = Theme.screenW.toFloat(); val H = Theme.screenH.toFloat()
        val near = ArrayList<Pair<ArtView, Float>>()
        val it = waiting.iterator()
        while (it.hasNext()) {
            val v = it.next()
            if (!v.wanted || !v.isAttachedToWindow) { it.remove(); continue }
            if (!v.isShown) continue
            v.getLocationInWindow(loc)
            val x = loc[0] + v.width / 2f; val y = loc[1] + v.height / 2f
            if (x < -W * .6f || x > W * 1.6f || y < -H * .6f || y > H * 1.6f) continue
            val cached = Images.cachedArt(v.url)
            if (cached != null) { it.remove(); v.wanted = false; v.show(cached, false); continue }
            // a picture that failed waits its turn (asking again every scan hammered the server, which then
            // refused every picture: the coloured squares after a while)
            val f = failed[v.url]
            if (f != null && f.first > SystemClock.uptimeMillis()) continue
            val dx = (x - W / 2) / W; val dy = (y - H / 2) / H
            near.add(v to (dx * dx + dy * dy))
        }
        near.sortBy { it.second }
        for ((v, _) in near) {
            waiting.remove(v); v.wanted = false
            val u = v.url
            loading++
            Images.loadArt(u).then { b ->
                loading--
                failed.remove(u)
                if (v.url != u) return@then
                // put in together at the start of the next frame, not one message at a time between frames
                arrived.add(v to b)
                if (!hold) queueFlush()
            }.catch { e ->
                loading--
                failures++
                lastError = (e.message ?: e.javaClass.simpleName).take(60)
                val n = (failed[u]?.second ?: 0) + 1
                failed[u] = Pair(SystemClock.uptimeMillis() + minOf(60_000L, 2_000L shl minOf(n, 5)), n)
                if (failed.size > 2000) failed.clear()
                if (v.url == u) { v.wanted = true; if (v.isAttachedToWindow) waiting.add(v) }
            }
        }
    }

    private fun onScreen(v: View): Boolean {
        v.getLocationInWindow(loc)
        return loc[0] + v.width > 0 && loc[0] < Theme.screenW && loc[1] + v.height > 0 && loc[1] < Theme.screenH
    }

    private fun queueFlush() {
        if (flushQueued || !Tv.built) return
        flushQueued = true
        Tv.root.postOnAnimation { flushQueued = false; if (!hold) flush() }
    }

    private fun sweep() {
        if (holding.size < 60) return
        val W = Theme.screenW.toFloat(); val H = Theme.screenH.toFloat()
        val far = ArrayList<ArtView>()
        for (v in holding) {
            if (!v.isAttachedToWindow || !v.isShown) continue
            v.getLocationInWindow(loc)
            val x = loc[0] + v.width / 2f; val y = loc[1] + v.height / 2f
            if (x < -W * 2f || x > W * 3f || y < -H * 2f || y > H * 3f) far.add(v)
        }
        for (v in far) v.release()
    }

    private fun flush() {
        if (arrived.isEmpty()) return
        val list = ArrayList(arrived); arrived.clear()
        for ((v, b) in list) if (v.isAttachedToWindow) v.show(b, v.isShown && onScreen(v))
    }

    /** Every picture under [root] let go (a hidden screen). */
    fun release(root: View) {
        if (root is ArtView) { root.release(); return }
        if (root is MotionView) { root.hold(true); return }
        if (root is ViewGroup) for (i in 0 until root.childCount) release(root.getChildAt(i))
    }

    /** The videos under [root] go on (its screen is shown again). */
    fun wake(root: View) {
        if (root is MotionView) { root.hold(false); return }
        if (root is ViewGroup) for (i in 0 until root.childCount) wake(root.getChildAt(i))
    }
}

/** The Apple-style activity spinner: eight spokes stepping round (.9 s per turn, 8 steps). */
class BusySpinner(c: Context, private val sizeDp: Int, private val box: Boolean) : View(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private var step = 0
    private var running = false
    private val tick = object : Runnable { override fun run() { step = (step + 1) % 8; invalidate(); if (running) postDelayed(this, 112) } }

    init {
        alpha = 0f
        background = if (box) round(Theme.rgba(50, 50, 56, .8f), 16f) else GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Theme.black(.55f)) }
    }

    fun show(on: Boolean) {
        animate().alpha(if (on) 1f else 0f).setDuration(150).start()
        if (on && !running) { running = true; post(tick) } else if (!on) { running = false; removeCallbacks(tick) }
    }

    private val spoke = RectF()
    override fun onDraw(canvas: Canvas) {
        val s = width / sizeDp.toFloat()
        val cx = width / 2f; val cy = height / 2f
        val sw = 3f; val sh = if (box) 9f else 7f; val r = if (box) 18f else 12f
        for (k in 0 until 8) {
            p.alpha = ((1 - ((k - step + 8) % 8) * 0.11f) * 255).roundToInt()
            canvas.save()
            canvas.rotate(k * 45f, cx, cy)
            val top = cy - r * s
            spoke.set(cx - sw * s / 2, top, cx + sw * s / 2, top + sh * s)
            canvas.drawRoundRect(spoke, sw * s / 2, sw * s / 2, p)
            canvas.restore()
        }
    }
}

/** The mini spinner on a pressed card / row / button (counted; cleared after 25 s). */
object Busy {
    private class St(var n: Int, var spin: BusySpinner?, var show: Runnable?, var guard: Runnable?)
    private val state = java.util.WeakHashMap<FItem, St>()

    fun on(el: FItem, on: Boolean) {
        val st = state.getOrPut(el) { St(0, null, null, null) }
        if (on) {
            st.n++
            if (st.n > 1) return
            st.show = Async.later(120) {
                el.loadingChanged(true)
                val host = el.spinnerHost
                val small = el !is CardItem
                val sz = if (small) 28 else 40
                val sp = BusySpinner(el.context, sz, false)
                host.addView(sp, FrameLayout.LayoutParams(dp(sz), dp(sz), Gravity.CENTER))
                sp.show(true)
                st.spin = sp
            }
            st.guard = Async.later(25000) { clear(el, st) }
        } else if (st.n > 0 && --st.n == 0) clear(el, st)
    }

    private fun clear(el: FItem, st: St) {
        st.n = 0
        Async.cancel(st.show); Async.cancel(st.guard)
        el.loadingChanged(false)
        st.spin?.let { (it.parent as? ViewGroup)?.removeView(it) }
        st.spin = null
    }
}

/** Grows a view's scale on focus (.15 s). */
fun scaleOn(v: View, on: Boolean, to: Float, ms: Long = 150) {
    v.animate().scaleX(if (on) to else 1f).scaleY(if (on) to else 1f).setDuration(ms).start()
}

// ---------------------------------------------------------------- cards and shelves

/**
 * How a picture takes focus: it rises off the page (larger, a deeper shadow), leans towards where focus came from,
 * sways a little and comes to rest, lit from the top left. No ring. The caption is moved, not scaled, so its letters
 * stay sharp. A TV that can't keep up only gets the rise.
 */
class Lift(private val box: View, private val art: ArtView, private val shade: Shade, private val scale: Float) {
    private var k = 0f
    private var anim: ValueAnimator? = null
    private val ease = android.view.animation.PathInterpolator(.2f, .8f, .2f, 1f)

    init { box.cameraDistance = 1400f * Theme.density }

    fun set(on: Boolean) {
        anim?.cancel()
        shade.set(on, if (on) 380 else 260)
        val from = k; val to = if (on) 1f else 0f
        val rx0 = box.rotationX; val ry0 = box.rotationY
        if (!box.isAttachedToWindow) { put(to, 0f, 0f); return }
        val calm = !on || (Perf.lateRatio > .34f && !always) || !ValueAnimator.areAnimatorsEnabled()
        val dirX = Tv.dirX; val dirY = Tv.dirY
        val total = if (!on) 260L else if (calm) 380L else 2400L
        anim = ValueAnimator.ofFloat(0f, total / 1000f).apply {
            duration = total
            interpolator = null
            addUpdateListener { a ->
                val s = a.animatedValue as Float
                val g = ease.getInterpolation(min(1f, s / (if (on) .38f else .26f)))
                val kk = from + (to - from) * g
                if (calm) put(kk, rx0 * (1 - g), ry0 * (1 - g))
                else {
                    // the lean in the way it came, let go as a spring; then a slow sway dying out by the end
                    val lean = min(1f, s / .07f) * Math.exp(-s * 5.5).toFloat()
                    val out = 1f - s / (total / 1000f)
                    val sway = min(1f, s / .5f) * out * out
                    put(kk, -dirY * 9f * lean + 2.4f * sway * sin(s * 2.6f + 1.2f), -dirX * 11f * lean + 3f * sway * sin(s * 2.9f))
                }
            }
            start()
        }
    }

    companion object { /** Developer bench: the full movement however slow the machine. */ internal var always = false }

    private fun put(v: Float, rx: Float, ry: Float) {
        k = v
        val sc = 1f + (scale - 1f) * v
        box.scaleX = sc; box.scaleY = sc
        box.rotationX = rx; box.rotationY = ry
        art.shine = v
    }
}

/** `.card`: artwork (rounded or round), a title and a caption under it. */
class CardItem(c: Context, val w: Int, val h: Int, round: Boolean) : FItem(c) {
    val art = ArtView(c, 14f, round)
    private val artBox = FrameLayout(c).apply { clipChildren = false }
    /** `.card .art` box-shadow: 0 6 18 .28 at rest, 0 14 30 .5 focused — drawn by the art's box itself. */
    private val shade = shaded(artBox, null, if (round) -1f else dpf(14f), ShadowSpec.css(6f, 18f, .28f), ShadowSpec.css(20f, 44f, .5f))
    private val lift = Lift(artBox, art, shade, 1.12f)
    val col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false }
    val t1 = label("", 13f, 600, Theme.white(.94f))
    val t2 = label("", 12f, 500, Theme.white(.70f))
    /** Made only for a card that has a badge. */
    val badges: FrameLayout by lazy { FrameLayout(c).also { artBox.addView(it, FrameLayout.LayoutParams(-1, -1)) } }

    init {
        clipChildren = false
        artBox.addView(art, FrameLayout.LayoutParams(-1, -1))
        col.addView(artBox, LinearLayout.LayoutParams(dp(w), dp(h)))
        col.addView(t1, LinearLayout.LayoutParams(dp(w), -2).apply { topMargin = dp(8) })
        col.addView(t2, LinearLayout.LayoutParams(dp(w), -2).apply { topMargin = dp(2) })
        addView(col, FrameLayout.LayoutParams(dp(w), -2))
    }

    override val spinnerHost: ViewGroup get() = (art.parent as ViewGroup)
    override fun loadingChanged(on: Boolean) { art.alpha = if (on) .45f else 1f }

    override fun focusChanged(on: Boolean) {
        lift.set(on)
        // the caption makes room for the larger picture
        for (v in arrayOf(t1, t2)) v.animate().translationY(if (on) dpf(h * .06f + 1f) else 0f).setDuration(if (on) 300 else 220).start()
        t1.setTextColor(if (on) Color.WHITE else Theme.white(.94f))
        t2.setTextColor(Theme.white(if (on) .92f else .70f))
        elevation = if (on) dpf(8f) else 0f
    }

    /** Titles centred under the picture (search results' artists). */
    fun centre() {
        t1.gravity = Gravity.CENTER_HORIZONTAL; t2.gravity = Gravity.CENTER_HORIZONTAL
    }

    fun badge(text: String) {
        val b = label(text, 11f, 700, Color.WHITE)
        b.background = round(Theme.black(.55f), 6f)
        b.setPadding(dp(6), dp(2), dp(6), dp(2))
        badges.addView(b, FrameLayout.LayoutParams(-2, -2).apply { leftMargin = dp(6); topMargin = dp(6) })
    }
}

object Common {
    /** T.card */
    fun card(x: Res, w0: Int? = null, h0: Int? = null, round: Boolean = false, wide: Boolean = false, sub: String? = null): CardItem {
        val isVid = x.isVideo
        val w = w0 ?: if (isVid) 220 else 130
        val h = h0 ?: if (isVid) 124 else w
        val ea = x.a.optJSONObject("editorialArtwork")
        val artwork = (if (wide) ea?.optJSONObject("superHeroWide") ?: ea?.optJSONObject("subscriptionHero") else null) ?: x.artwork
        val caption = sub ?: x.s("artistName").ifEmpty { x.s("curatorName").ifEmpty { if (x.isStation) t("Станция") else "" } }
        val card = CardItem(Tv.act, w, h, round || x.type.contains("artists"))
        cardsMade++
        card.art.set(artwork, w * 2, h * 2)                // twice the CSS size, as the page asked for
        card.t1.text = x.title
        card.t2.text = caption
        card.t2.visibility = if (caption.isEmpty()) View.GONE else View.VISIBLE
        if (x.isStation && x.a.optBoolean("isLive")) card.badge("LIVE")
        if (isVid) card.badge("VIDEO")
        card.tint = Res.color(artwork)
        card.onOk = { Actions.activate(x) }
        card.onHold = { Actions.itemMenu(x) }
        card.onFocusIn = { Actions.dwell(x, card) }
        return card
    }

    /** T.shelf: optional heading + a sliding track of cards; null when there is nothing. */
    fun shelf(title: String?, items: List<Res>, w: Int? = null, h: Int? = null, round: Boolean = false, more: FItem? = null, subs: List<String>? = null, centred: Boolean = false): View? {
        if (lazyShelves && items.size > LAZY_FROM && more == null && !centred) return lazyShelf(title, items, w, h, round, subs)
        val cards = items.mapIndexed { i, x -> card(x, w, h, round, sub = subs?.getOrNull(i)).also { if (centred) it.centre() } }
        if (cards.isEmpty()) return null
        return shelfOf(title, cards + listOfNotNull(more))
    }

    /** Cards made so far (developer bench: how many a page costs). */
    @Volatile var cardsMade = 0
    /** Long shelves build only the cards near the screen (developer bench can turn it off to compare). */
    var lazyShelves = true
    private const val LAZY_FROM = 24

    /**
     * A long shelf (an artist's 150 singles, 100 videos): every card has its place from the start — an empty box as
     * wide as a card — but only those near the one shown are made, a dozen and a half; moving along it makes the
     * next ones before they are reached and lets far ones go. Building hundreds of cards at once made the page slow
     * to open, and every slide and every glass picture went through all of them, seen or not.
     */
    private fun lazyShelf(title: String?, items: List<Res>, w: Int?, h: Int?, round: Boolean, subs: List<String>?): ShelfRow {
        val track = Track(Tv.act)
        val cw = dp(w ?: if (items.first().isVideo) 220 else 130)
        val slots = items.map { FrameLayout(Tv.act).apply { clipChildren = false; clipToPadding = false } }
        for (sl in slots) track.addItem(sl, LinearLayout.LayoutParams(cw, -2))
        val row = shelfOfTrack(title, track)
        val made = arrayOfNulls<CardItem>(items.size)
        lateinit var around: (Int) -> Unit
        fun make(i: Int) {
            if (made[i] != null) return
            val c = card(items[i], w, h, round, sub = subs?.getOrNull(i))
            val f = c.onFocusIn
            c.onFocusIn = { f?.invoke(); around(i) }
            made[i] = c
            slots[i].addView(c, FrameLayout.LayoutParams(-2, -2))
        }
        around = { i ->
            for (j in max(0, i - 8)..min(items.size - 1, i + 14)) make(j)
            for (j in items.indices) {
                val c = made[j] ?: continue
                if (j in (i - 30)..(i + 40) || row.mem === c || Tv.cur === c) continue
                ArtLoader.release(c); slots[j].removeView(c); made[j] = null
            }
        }
        around(0)
        return row
    }

    fun shelfOf(title: String?, items: List<View>): ShelfRow {
        val track = Track(Tv.act)
        for (c in items) track.addItem(c, LinearLayout.LayoutParams(-2, -2))
        return shelfOfTrack(title, track)
    }

    private fun shelfOfTrack(title: String?, track: Track): ShelfRow {
        val row = ShelfRow(Tv.act, track)
        if (!title.isNullOrEmpty()) row.addView(h2(title), LinearLayout.LayoutParams(-1, -2).apply { leftMargin = dp(Theme.SIDE); rightMargin = dp(Theme.SIDE); bottomMargin = dp(2) })
        val vp = FrameLayout(Tv.act).apply { clipChildren = false; setPadding(0, dp(14), 0, dp(14)) }
        vp.addView(track, FrameLayout.LayoutParams(-2, -2))
        row.addView(vp, LinearLayout.LayoutParams(-1, -2))
        row.setPadding(0, 0, 0, dp(20))
        return row
    }

    fun h1(text: String) = label(text, 26f, 700, Theme.TEXT).apply { letterSpacing = -0.4f / 26f; setPadding(dp(Theme.SIDE), dp(2), dp(Theme.SIDE), dp(16)) }
    fun h2(text: String) = label(text, 20f, 700, Color.WHITE).apply { letterSpacing = -0.2f / 20f }

    /** `.msg` (error: red). */
    fun msg(text: String, err: Boolean = false) = label(text, 16f, 400, if (err) 0xFFFF6B5E.toInt() else Theme.white(.6f), 6).apply {
        setPadding(dp(Theme.SIDE), dp(60), dp(Theme.SIDE), dp(60))
    }

    /** Two rows of six grey tiles while a screen loads. */
    fun skeleton(rows: Int = 2, n: Int = 6): List<View> = (0 until rows).map {
        LinearLayout(Tv.act).apply {
            setPadding(dp(Theme.SIDE), dp(12), dp(Theme.SIDE), dp(12))
            for (i in 0 until n) addView(View(Tv.act).apply { background = round(Theme.white(.08f), 14f) },
                LinearLayout.LayoutParams(dp(130), dp(130)).apply { if (i > 0) marginStart = dp(20) })
        }
    }

    /**
     * Load, render, and handle errors the same way everywhere (tv_screens.js load): skeleton first; [fetch] runs in
     * the background (its API calls may block); [render] makes the views on the main thread; nothing focusable →
     * "Здесь пока пусто"; a failure → the error and Retry.
     */
    fun <D> load(s: Screen, fetch: () -> D, render: (D) -> List<View?>) {
        s.setContent(skeleton())
        fun run() {
            com.megarohas.amtv.data.Task.run(fetch).then { d ->
                if (s.closed) return@then
                try {
                    s.setContent(render(d).filterNotNull())
                    if (!FocusTree.holdsItem(s.page)) s.page.addView(msg(t("Здесь пока пусто")))
                    Tv.ready(s)
                } catch (e: Throwable) {
                    fail(s, e) { s.setContent(skeleton()); run() }
                }
            }.catch { e -> if (!s.closed) fail(s, e) { s.setContent(skeleton()); run() } }
        }
        run()
    }

    fun fail(s: Screen, e: Throwable?, retry: (() -> Unit)?) {
        android.util.Log.w("amtv.ui", "fail ${s.name}", e)
        val views = mutableListOf<View>(msg(t("Не удалось загрузить. ") + Res.plain(e?.toString()), true))
        if (retry != null) {
            val row = RowLayout(Tv.act).apply { setPadding(dp(Theme.SIDE), 0, dp(Theme.SIDE), 0) }
            row.addView(Btn(Tv.act, null, t("Повторить"), false).apply { onOk = retry }, LinearLayout.LayoutParams(-2, -2))
            views.add(row)
        }
        s.setContent(views)
        Tv.ready(s)
    }

    /** The glyph of a menu's action, by its words (null: options, qualities, languages…). */
    private fun menuIcon(label: String): String? = MENU_ICONS.firstOrNull { t(it.first) == label }?.second
    private val MENU_ICONS = listOf("Слушать" to "play", "Перемешать" to "shuffle", "Сыграть следующим" to "playnext", "В конец очереди" to "queue",
        "Добавить в медиатеку" to "plus", "Станция по песне" to "radio", "Создать станцию" to "radio", "Перейти к альбому" to "albums", "Перейти к артисту" to "person",
        "Показать авторов" to "info", "Описание" to "info", "Об артисте" to "info", "Найти в списке" to "search")

    /** The menu box (`.menu`): optional header, items (current one ticked). */
    fun menuBox(title: String?, items: List<Tv.MenuItem>, pick: (Tv.MenuItem) -> Unit): View {
        val box = LinearLayout(Tv.act).apply {
            orientation = LinearLayout.VERTICAL
            shaded(this, regularGlass(this, dpf(26f), true, .82f), dpf(26f), ShadowSpec.css(16f, 48f, .4f), null)
            setPadding(dp(10), dp(10), dp(10), dp(10))
        }
        if (!title.isNullOrEmpty()) {
            val hd = label(title, 13f, 500, Theme.white(.68f))
            hd.setPadding(dp(12), dp(10), dp(12), dp(10))
            box.addView(hd)
            box.addView(View(Tv.act).apply { setBackgroundColor(Theme.white(.14f)) }, LinearLayout.LayoutParams(-1, 1).apply { bottomMargin = dp(6) })
        }
        val list = LinearLayout(Tv.act).apply { orientation = LinearLayout.VERTICAL }
        val icons = items.map { menuIcon(it.label) }
        val indent = icons.any { it != null }
        for ((k, it) in items.withIndex()) list.addView(MenuRow(Tv.act, it.label, it.on, icons[k], indent).apply { onOk = { pick(it) } }, LinearLayout.LayoutParams(-1, -2))
        val sc = ClipScroll(Tv.act, dp(440 - 80))
        sc.addView(list, FrameLayout.LayoutParams(-1, -2))
        box.addView(sc, LinearLayout.LayoutParams(-1, -2))
        return box
    }
}

/** A vertical box that clips to [maxH] and scrolls so the focused child stays in view (menus). */
class ClipScroll(c: Context, maxH: Int) : Viewport(c, maxH) {
    init { clipChildren = true }
    fun reveal(v: View) {
        val ch = getChildAt(0) ?: return
        val top = FocusTree.topIn(v, ch)
        var y = -ch.translationY
        if (top < y) y = top else if (top + v.height > y + height) y = top + v.height - height
        ch.animate().translationY(-y).setDuration(150).start()
    }
}

/** A menu item (`.mi`): 15 px, rounded; focused white; the current option ticked. */
class MenuRow(c: Context, text: String, val on: Boolean, iconName: String? = null, indent: Boolean = false) : FRow(c) {
    private val tv = label(text, 15f, 500, Theme.TEXT)
    private val ic = iconName?.let { icon(it, 18f, Theme.TEXT) }
    private val tick = TickView(c)

    init {
        val l = LinearLayout(c).apply { gravity = Gravity.CENTER_VERTICAL }
        if (indent) l.addView(ic ?: View(c), LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(13) })
        l.addView(tv, LinearLayout.LayoutParams(0, -2, 1f))
        if (on) l.addView(tick, LinearLayout.LayoutParams(dp(18), dp(18)))
        l.setPadding(dp(14), dp(12), dp(14), dp(12))
        addView(l, FrameLayout.LayoutParams(-1, -2))
        background = round(0, 16f)
    }

    override fun focusChanged(on: Boolean) {
        (background as GradientDrawable).setColor(if (on) Theme.white(.97f) else 0)
        tv.setTextColor(if (on) Color.BLACK else Theme.TEXT)
        ic?.let { setIconColor(it, if (on) Color.BLACK else Theme.TEXT) }
        tick.color = if (on) Color.BLACK else Color.WHITE
        if (on) (parent?.parent as? ClipScroll)?.reveal(this)
    }
}

/** The check mark of a ticked option (6×12 rotated corner, 2 px). */
class TickView(c: Context) : View(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dpf(2f); color = Color.WHITE; strokeCap = Paint.Cap.SQUARE }
    var color: Int
        get() = p.color
        set(v) { p.color = v; invalidate() }
    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f; val cy = height / 2f
        canvas.save(); canvas.rotate(45f, cx, cy)
        canvas.drawLine(cx + dpf(3f), cy - dpf(6f), cx + dpf(3f), cy + dpf(6f), p)
        canvas.drawLine(cx - dpf(3f), cy + dpf(6f), cx + dpf(3f), cy + dpf(6f), p)
        canvas.restore()
    }
}

// ---------------------------------------------------------------- buttons

/** A button's face: white when it is the main one or focused, else the regular glass with its lit edge. */
internal fun btnLook(bg: GlassDrawable, on: Boolean, primary: Boolean) {
    val white = on || primary
    bg.solid = white
    bg.rim = if (white) 0f else dpf(1f)
    // (Glass.clear thins the fills of glass; a white button is not glass)
    if (white) bg.setSolid(if (on) Color.WHITE else Theme.white(.94f)) else bg.setColor(0)
}

/** Under a focused button. */
val BTN_FOCUS_SHADOW get() = ShadowSpec.css(8f, 22f, .4f)

/** `.btn` (white "red" variant for the main action): icon + word, pill; focus white, scale 1.08. */
open class Btn(c: Context, iconName: String?, text: String, val primary: Boolean, compact: Boolean = false) : FRow(c) {
    /** Buttons sit side by side in a row of their own (`.btns.row`). */
    override val isRow: Boolean get() = false
    protected val box = LinearLayout(c).apply { gravity = Gravity.CENTER_VERTICAL }
    protected val ic = iconName?.let { icon(it, 16f, if (primary) Color.BLACK else Theme.TEXT) }
    protected val tv = label(text, 14f, 600, if (primary) Color.BLACK else Theme.TEXT)
    private val bg = regularGlass(this, 999f).also { btnLook(it, false, primary) }
    private val shade = shaded(this, bg, 999f, null, BTN_FOCUS_SHADOW)

    init {
        // (no words: a round button with its glyph; compact: 38 tall, for a narrow column)
        val h = if (compact) 38 else 40
        ic?.let { box.addView(it); (it.layoutParams as LinearLayout.LayoutParams).marginEnd = if (text.isEmpty()) 0 else dp(if (compact) 6 else 8) }
        if (text.isNotEmpty()) box.addView(tv)
        if (text.isEmpty()) box.gravity = Gravity.CENTER else box.setPadding(dp(if (compact) 14 else 20), 0, dp(if (compact) 15 else 21), 0)
        addView(box, FrameLayout.LayoutParams(if (text.isEmpty()) dp(h) else -2, dp(h)))
    }

    /** A new word (and icon) in place: Pause ↔ Play. */
    fun setLabel(text: String, iconName: String? = null) {
        tv.text = text
        if (iconName != null) ic?.let { v ->
            val col = (v.drawable as? IconDrawable)?.color ?: Theme.TEXT
            v.setImageDrawable(Icons.drawable(iconName, v.layoutParams.width, col))
        }
    }

    override fun focusChanged(on: Boolean) {
        scaleOn(this, on, 1.07f, 180)
        btnLook(bg, on, primary); shade.set(on)
        val fg = if (on || primary) Color.BLACK else Theme.TEXT
        tv.setTextColor(fg)
        ic?.let { setIconColor(it, fg) }
        elevation = if (on) dpf(8f) else 0f
    }
}

/**
 * The buttons over a list (`.btns.acts`): Play keeps its word; the others are round icons whose label opens to its
 * own width when focused (.26 s), growing in the row (no scale), so neighbours move along with it.
 */
open class IcoBtn(c: Context, iconName: String, text: String, val primary: Boolean = false) : FItem(c) {
    protected val box = LinearLayout(c).apply { gravity = Gravity.CENTER_VERTICAL }
    /** The widest the label opens (the Find button's query: 160). */
    var maxLabel = Int.MAX_VALUE
    /** The label stays open without focus (a Find button holding a query). */
    var pinned = false
    private val ic = icon(iconName, 16f, if (primary) Color.BLACK else Theme.TEXT)
    val tv = label(text, 14f, 600, if (primary) Color.BLACK else Theme.TEXT)
    private var anim: ValueAnimator? = null
    private val bg = regularGlass(this, 999f).also { btnLook(it, false, primary) }
    private val shade = shaded(this, bg, 999f, null, BTN_FOCUS_SHADOW)

    init {
        box.addView(ic)
        box.addView(tv, LinearLayout.LayoutParams(if (primary) -2 else 0, -2).apply { marginStart = if (primary) dp(8) else 0 })
        if (!primary) tv.alpha = 0f
        box.setPadding(if (primary) dp(16) else dp(9), 0, if (primary) dp(16) else dp(9), 0)
        addView(box, FrameLayout.LayoutParams(-2, dp(34), Gravity.CENTER_VERTICAL))
    }

    fun setText(s: String) { tv.text = s; if (!primary) open(focused || pinned, false) }

    protected fun open(on: Boolean, animate: Boolean = true) {
        val lp = tv.layoutParams as LinearLayout.LayoutParams
        val target = if (on) minOf(maxLabel, Math.ceil(tv.paint.measureText(tv.text.toString()).toDouble()).toInt()) else 0
        val fromW = if (lp.width < 0) tv.width else lp.width
        val fromM = lp.marginStart
        val toM = if (on) dp(8) else 0
        val hFrom = box.layoutParams.height
        val hTo = if (on) dp(38) else dp(34)
        val padFrom = box.paddingLeft
        val padL = if (on) dp(14) else dp(9)
        val padR = if (on) dp(17) else dp(9)
        val padRFrom = box.paddingRight
        anim?.cancel()
        val step = { f: Float ->
            lp.width = (fromW + (target - fromW) * f).roundToInt()
            lp.marginStart = (fromM + (toM - fromM) * f).roundToInt()
            tv.layoutParams = lp
            box.layoutParams = (box.layoutParams as FrameLayout.LayoutParams).also { it.height = (hFrom + (hTo - hFrom) * f).roundToInt() }
            box.setPadding((padFrom + (padL - padFrom) * f).roundToInt(), 0, (padRFrom + (padR - padRFrom) * f).roundToInt(), 0)
        }
        if (!animate) { step(1f); tv.alpha = if (on) 1f else 0f; return }
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 260
            interpolator = android.view.animation.PathInterpolator(.3f, .7f, .3f, 1f)
            addUpdateListener { step(it.animatedValue as Float) }
            start()
        }
        tv.animate().alpha(if (on) 1f else 0f).setDuration(200).start()
    }

    override fun focusChanged(on: Boolean) {
        if (primary) {
            val lpB = box.layoutParams as FrameLayout.LayoutParams
            ValueAnimator.ofInt(lpB.height, if (on) dp(38) else dp(34)).apply {
                duration = 260
                addUpdateListener { lpB.height = it.animatedValue as Int; box.layoutParams = lpB }
                start()
            }
            box.setPadding(if (on) dp(18) else dp(16), 0, if (on) dp(22) else dp(16), 0)
        } else open(on || pinned)
        btnLook(bg, on, primary); shade.set(on)
        val fg = if (on || primary) Color.BLACK else Theme.TEXT
        tv.setTextColor(fg)
        setIconColor(ic, fg)
        elevation = if (on) dpf(8f) else 0f
    }
}

/** The Now tab's equalizer bars and their life (tv_core.js eqStep). */
object Eq {
    val REST = floatArrayOf(.55f, 1f, .73f)
    private val HZ = arrayOf(floatArrayOf(1.31f, .47f), floatArrayOf(.97f, 1.61f), floatArrayOf(1.73f, .59f))
    var bars: List<View> = emptyList()
    var isPlaying: () -> Boolean = { false }
    private var timer: Runnable? = null
    private var live = false

    fun set(i: Int, v: Float) { bars.getOrNull(i)?.scaleY = v }

    fun step() {
        Async.cancel(timer)
        val on = isPlaying() && Tv.visible && Tv.navLive() && android.os.SystemClock.uptimeMillis() - Tv.lastKey < 60000
        if (on) {
            val t = android.os.SystemClock.uptimeMillis() / 1000.0
            for (i in 0..2) set(i, (.6 + .2 * sin(2 * Math.PI * HZ[i][0] * t + i * 2.1) + .2 * sin(2 * Math.PI * HZ[i][1] * t + i)).toFloat())
            timer = Async.later(125) { step() }
        } else if (live) for (i in 0..2) set(i, REST[i])
        live = on
    }
}

/** The tab bar: a glass pill of tabs, centred at the top; fades away on screens that ask for it (ghost). */
@SuppressLint("ViewConstructor")
class NavBar(c: Context) : FrameLayout(c) {
    private val pill = RowLayout(c).apply { gravity = Gravity.CENTER_VERTICAL }
    private val tabs = LinkedHashMap<String, TabItem>()
    private var ghost = false
    private var focusIn = false

    init {
        // 34 tall, 23 from the top (68 and 46 px of a 1080p TV)
        shaded(pill, regularGlass(pill, 999f, true), 999f, ShadowSpec.css(7f, 26f, .24f), null)
        clipChildren = false
        forceHasOverlappingRendering(false)            // its fade (hiding) must not cut the pill's shadow square
        pill.setPadding(dp(4), dp(4), dp(4), dp(4))
        addView(pill, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        val list = listOf(
            Triple("now", t("Сейчас играет"), null), Triple("home", t("Главная"), "home"), Triple("browse", t("Обзор"), "new"),
            Triple("radio", t("Радио"), "radio"), Triple("library", t("Медиатека"), "albums"), Triple("search", t("Поиск"), "search"),
            Triple("settings", "", "settings"),
        )
        for ((id, text, ic) in list) {
            val tab = TabItem(c, id, text, ic)
            tabs[id] = tab
            pill.addView(tab, LinearLayout.LayoutParams(-2, -2).apply { if (pill.childCount > 0) marginStart = dp(4) })
        }
        tabs["settings"]?.contentDescription = t("Настройки")
        showNow(false)
    }

    fun items(): List<FItem> = tabs.values.filter { it.visibility == View.VISIBLE }
    fun visibleIds(): List<String> = tabs.filter { it.value.visibility == View.VISIBLE }.keys.toList()
    fun tabEl(id: String): FItem? = tabs[id]
    fun select(id: String) { for ((k, v) in tabs) v.sel(k == id) }
    fun showNow(on: Boolean) { tabs["now"]?.visibility = if (on) View.VISIBLE else View.GONE }
    fun nowShown() = tabs["now"]?.visibility == View.VISIBLE
    fun playing(on: Boolean) = tabs["now"]?.playing(on)
    fun isGhost() = ghost

    fun hasFocus(on: Boolean) {
        if (on == focusIn) return
        focusIn = on
        for (t in tabs.values) t.navFocus(on)
        applyGhost(true)
    }

    fun ghost(on: Boolean) {
        val was = ghost
        ghost = on
        applyGhost(!(on && !was))
    }

    private fun applyGhost(animate: Boolean) {
        val a = if (ghost && !focusIn) 0f else 1f
        if (animate) animate().alpha(a).setDuration(400).start() else { animate().cancel(); alpha = a }
    }
}

@SuppressLint("ViewConstructor")
class TabItem(c: Context, val id: String, text: String, iconName: String?) : FItem(c) {
    private val box = LinearLayout(c).apply { gravity = Gravity.CENTER_VERTICAL }
    private val ic = iconName?.let { icon(it, 16f, Theme.white(.92f)) }
    private val tv = if (text.isNotEmpty()) label(text, 13f, 500, Theme.white(.92f)) else null
    private var sel = false
    private var navFocused = false
    private val eqBars = ArrayList<View>()
    private var playingNow = false
    private val bg = round(0, 999f)
    private val shade = shaded(this, bg, 999f, null, ShadowSpec.css(6f, 18f, .3f))

    init {
        ic?.let { box.addView(it) }
        if (id == "now") {
            val eq = LinearLayout(c).apply { gravity = Gravity.BOTTOM }
            for (i in 0..2) {
                val b = View(c).apply { background = round(Theme.white(.55f), 1f); pivotY = dpf(11f) }
                eq.addView(b, LinearLayout.LayoutParams(dp(2), dp(11)).apply { if (i > 0) marginStart = dp(2) })
                b.scaleY = Eq.REST[i]
                eqBars.add(b)
            }
            box.addView(eq, LinearLayout.LayoutParams(-2, dp(11)))
            Eq.bars = eqBars
        }
        tv?.let {
            // as wide as its bold self, so turning bold moves nothing
            it.minWidth = Math.ceil(android.text.Layout.getDesiredWidth(text, android.text.TextPaint(it.paint).apply { typeface = Theme.bold }).toDouble()).toInt()
            it.gravity = Gravity.CENTER
            box.addView(it, LinearLayout.LayoutParams(-2, -2).apply { if (box.childCount > 0) marginStart = dp(6) })
        }
        box.setPadding(dp(14), 0, dp(14), 0)
        addView(box, FrameLayout.LayoutParams(-2, dp(26)))
        onOk = { if (id == "settings") Tv.devTap(); Tv.tab(id) }
        var timer: Runnable? = null
        onFocusIn = {
            Async.cancel(timer)
            timer = Async.later(500) { if (Tv.cur === this && id != Tv.tab) Tv.tab(id) }
        }
    }

    fun sel(on: Boolean) { sel = on; paint() }
    fun navFocus(on: Boolean) { navFocused = on; paint() }
    fun playing(on: Boolean) { playingNow = on; paintBars() }

    /** The bars in the tab's own colour (white, black on the white pill), dim when stopped. */
    private fun paintBars() {
        val fg = currentFg()
        val c = if (playingNow) fg else if (fg == Color.BLACK) Theme.black(.45f) else Theme.white(.55f)
        for (b in eqBars) (b.background as? GradientDrawable)?.setColor(c) ?: run { b.background = round(c, 1f) }
    }

    private fun currentFg(): Int = when {
        focused -> Color.BLACK
        sel && !navFocused -> Color.BLACK
        sel -> Color.WHITE
        else -> Theme.white(.92f)
    }

    private fun paint() {
        val bg = when {
            focused -> Color.WHITE
            sel && navFocused -> Theme.white(.26f)
            sel -> Theme.white(.97f)
            else -> 0
        }
        this.bg.setColor(bg); shade.set(focused)
        val fg = currentFg()
        paintBars()
        tv?.setTextColor(fg)
        tv?.typeface = if (sel || focused) Theme.bold else Theme.medium
        ic?.let { setIconColor(it, fg) }
    }

    override fun focusChanged(on: Boolean) {
        scaleOn(this, on, 1.08f)
        elevation = if (on) dpf(6f) else 0f
        paint()
    }
}

/** Notices and cards drawn over everything (Now Playing's next-up card, Atmos fallback notice). */
object Overlays {
    val views = ArrayList<View>()
    fun front() { for (v in views) v.bringToFront() }
}

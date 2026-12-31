package com.megarohas.amtv.ui

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.megarohas.amtv.data.Async
import com.megarohas.amtv.data.Prefs
import com.megarohas.amtv.data.t
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** A screen: its own layer, the page that slides inside it, what to do when it shows, hides or goes. */
class Screen(val name: String, val params: Map<String, Any?>, c: Activity) {
    val el: FrameLayout = Viewport(c)
    val page = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false }
    var tint: String? = null
    var focusEl: FItem? = null
    var ghostNav = false
    /** It paints the whole screen by itself, nothing under it shows (Now Playing). */
    var opaque = false
    var full = false
        set(v) { field = v; (el.layoutParams as? FrameLayout.LayoutParams)?.let { it.topMargin = if (v) 0 else Theme.dp(64); el.layoutParams = it } }
    /** What ends above this (px from the page's top) is seen without sliding: focus on it keeps the page at its top. */
    var stay = 0f
    /** A screen laid out to the screen's size (Now Playing, video): it never slides up or down. */
    var fixed = false
    var onShow: (() -> Unit)? = null
    var onHide: (() -> Unit)? = null
    var onDrop: (() -> Unit)? = null
    var onKey: ((String) -> Boolean)? = null
    val off = ArrayList<() -> Unit>()
    var closed = false
    internal var readyEarly = false
    internal var shown = false
    internal var reveal: (() -> Unit)? = null
    internal var revealT: Runnable? = null
    internal var from: FItem? = null
    internal var pageY = 0f
    private val yGlide = Glide { page.translationY = it; Tv.pageMoved(this) }
    /** Rows the last transition moved (put back at rest before the next one). */
    internal val moved = ArrayList<View>()
    /** Taken down to save memory (deep in a stack); made again when Back reaches it. */
    internal var parked = false

    init {
        el.clipChildren = true                                // `.screen { overflow: hidden }`: the page runs on under it
        page.setPadding(0, Theme.dp(18), 0, Theme.dp(100))
        el.addView(page, FrameLayout.LayoutParams(-1, -2))
    }

    fun slideY(y: Float, animate: Boolean = true) {
        if (y == pageY) return
        pageY = y
        if (!animate) { yGlide.jump(-y); return }
        if (yGlide.value != page.translationY) yGlide.jump(page.translationY)
        yGlide.to(-y)
    }

    /** T.scrollTop */
    fun scrollTop() { pageY = 0f; yGlide.jump(0f) }

    /** Replaces the page's content. */
    fun setContent(views: List<View>) {
        page.removeAllViews()
        for (v in views) page.addView(v, LinearLayout.LayoutParams(-1, -2))
    }
}

/**
 * The TV interface's shell (tv_core.js): backdrop, tab bar, screens with their stacks, the focus engine, Back,
 * toasts, notices, menus and the busy spinner. One per activity.
 */
@SuppressLint("ViewConstructor")
object Tv {
    lateinit var act: Activity
        private set
    lateinit var root: FrameLayout
        private set
    /** The shell is built (Glass may draw the backdrop). */
    val built: Boolean get() = this::tintView.isInitialized

    /** The colour backdrop, for the glass picture. */
    fun drawBackdrop(cv: Canvas) { if (tintView.visibility == View.VISIBLE && tintView.width > 0) tintView.paint(cv) }

    /**
     * Before each frame: a screen at rest that paints every pixel itself (Now Playing's field) hides the backdrop
     * whole, so the backdrop isn't painted under it. Any transition, and any other screen, brings it back at once.
     */
    fun checkCovered() {
        val s = shownScreen
        tintView.covered = s != null && s.opaque && !moving && s.el.visibility == View.VISIBLE && s.el.alpha == 1f && s.el.matrix.isIdentity &&
            s.el.left == 0 && s.el.top == 0 && s.el.width == root.width && s.el.height == root.height && stage.alpha == 1f && stage.matrix.isIdentity
    }

    /** The colour backdrop drew differently: the glass scene and the top fade follow. */
    fun backdropChanged() { backdropGen++; if (::topFade.isInitialized) topFade.invalidate() }

    /**
     * The band under the tab bar where a scrolled page disappears (the web page's scroller faded out there): the
     * backdrop itself drawn over the content, solid behind the bar and fading out below it. Shown once the page is
     * scrolled, so nothing at the top of a page is covered.
     */
    private lateinit var topFade: TopFade

    fun pageMoved(s: Screen) { if (s === shownScreen) fadeFor(s) }

    private fun fadeFor(s: Screen) {
        if (!::topFade.isInitialized) return
        // (none on an artist's page: its rows run right up to the edge, as asked)
        val a = if (s.name == "now" || s.name == "video" || s.name == "artist") 0f else (-s.page.translationY / Theme.dp(40f)).coerceIn(0f, 1f)
        topFade.alpha = a
        topFade.visibility = if (a > 0f) View.VISIBLE else View.INVISIBLE
    }
    private lateinit var tintView: TintView
    private lateinit var nav: NavBar
    lateinit var stage: FrameLayout
        private set
    private lateinit var toastView: TextView
    lateinit var layer: FrameLayout
        private set
    private lateinit var busyView: BusySpinner
    val builders = HashMap<String, (Screen) -> Unit>()

    var cur: FItem? = null
        private set
    var visible = true
    private val stacks = HashMap<String, MutableList<Screen>>()
    var tab: String? = null
        private set
    private var prevTab = "home"
    private var shownScreen: Screen? = null
    fun currentTab(): String = tab ?: ""
    fun shownName(): String = shownScreen?.name ?: ""
    private var pendingOpen: Screen? = null
    private var bootFocus = true
    var lastKey = SystemClock.uptimeMillis()
        private set
    /** Which way the last key pointed (a card leans the way focus came). */
    var dirX = 0
        private set
    var dirY = 0
        private set
    /** Lifted once the first real screen has drawn (MainActivity). */
    var onFirstScreen: (() -> Unit)? = null
    var splashUp = true

    fun init(a: Activity): FrameLayout {
        act = a
        root = FrameLayout(a)
        root.setBackgroundColor(Theme.BASE)
        root.clipChildren = false          // the tab bar's soft shadow reaches below the bar's own 64 dp
        tintView = TintView(a)
        nav = NavBar(a)
        stage = FrameLayout(a)
        toastView = TextView(a)
        layer = FrameLayout(a)
        busyView = BusySpinner(a, 64, true)
        root.addView(tintView, FrameLayout.LayoutParams(-1, -1))
        root.addView(stage, FrameLayout.LayoutParams(-1, -1))
        topFade = TopFade(act).apply { visibility = View.INVISIBLE }
        root.addView(topFade, FrameLayout.LayoutParams(-1, Theme.dp(92)))
        root.addView(nav, FrameLayout.LayoutParams(-1, Theme.dp(80)))
        // toast (bottom 36, centred)
        Theme.text(toastView, 15f, 500, Theme.TEXT)
        shaded(toastView, regularGlass(toastView, 999f, true, .72f), 999f, ShadowSpec.css(10f, 34f, .3f), null)
        toastView.setPadding(Theme.dp(22), Theme.dp(12), Theme.dp(22), Theme.dp(12))
        toastView.maxWidth = (Theme.screenW * 0.7f).toInt()
        toastView.alpha = 0f
        root.addView(toastView, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = Theme.dp(36) })
        layer.setBackgroundColor(Theme.black(.6f))
        layer.visibility = View.GONE
        root.addView(layer, FrameLayout.LayoutParams(-1, -1))
        root.addView(busyView, FrameLayout.LayoutParams(Theme.dp(64), Theme.dp(64), Gravity.CENTER))
        tint("#2c3048")
        return root
    }

    // ---------------------------------------------------------------- backdrop

    fun tint(color: String?) = tintView.set(color)
    /** Off for the video screen: the shell turns see-through so the video surface under it shows (as the page did). */
    val backdropShown: Boolean get() = !built || tintView.visibility == View.VISIBLE
    fun backdropVisible(on: Boolean) {
        val was = tintView.visibility == View.VISIBLE
        tintView.visibility = if (on) View.VISIBLE else View.INVISIBLE
        if (was != on) Gpu.settle()
        root.setBackgroundColor(if (on) Theme.BASE else Color.TRANSPARENT)
    }

    // ---------------------------------------------------------------- focus

    fun inNav(v: View? = cur): Boolean = v != null && FocusTree.contains(nav, v)
    fun active(): Screen? = tab?.let { stacks[it]?.lastOrNull() }
    fun menuOpen() = layer.visibility == View.VISIBLE

    fun focus(el: FItem?) {
        if (el == null) return
        val old = cur
        if (old != null && old !== el) { old.setFocused(false); old.onBlur?.invoke() }
        cur = el
        unclip(el)
        el.setFocused(true)
        nav.hasFocus(inNav(el))
        val row = FocusTree.rowOf(el)
        if (row is Row) { row.mem = el; ensureX(row, el) }
        val s = active()
        if (s != null && FocusTree.contains(s.el, el)) { s.focusEl = el; ensureY(s, row ?: el) }
        el.tint?.let { tint(it) }
        unfocus?.let { u -> if (unfocusEl !== el) { unfocus = null; unfocusEl = null; try { u() } catch (ignored: Exception) {} } }
        el.onFocusIn?.invoke()
        if (reader && el !== old) say(el)
        Eq.step()
    }

    /**
     * A screen reader is on (MainActivity). Focus here is the interface's own, not Android's, so the reader never hears
     * of it: what is focused is told to it, by its name for controls that are only a glyph, else by the words on it.
     */
    var reader = false
    fun say(el: FItem) {
        if (!reader) return
        val name = el.contentDescription?.toString()?.ifEmpty { null } ?: textOf(el).replace(Regex("\\s+"), " ").trim()
        val words = listOfNotNull(name.ifEmpty { null }, el.spokenState()).joinToString(", ")
        if (words.isNotEmpty()) el.announceForAccessibility(words)
    }

    /**
     * A focused item grows (scale, a taller label): the boxes it sits in must not cut it, as the page's overflow did
     * not. Boxes that clip on purpose (a screen, a menu, a sheet, the lyrics) are left as they are.
     */
    private fun unclip(el: View) {
        var p = el.parent
        while (p is ViewGroup && p !== root) {
            if (p !is Viewport) { p.clipChildren = false; p.clipToPadding = false }
            if (p is Viewport && p.clips) break
            p = p.parent
        }
    }

    /** Called once focus leaves [el] (an animated thumbnail stops). */
    var unfocus: (() -> Unit)? = null
    var unfocusEl: FItem? = null

    /** Shelves slide sideways: the focused card stays inside with the next one peeking (the page's side margin, peek 70). */
    private fun ensureX(row: View, el: FItem) {
        val tr = (row as Row).track ?: return
        if (!FocusTree.contains(tr, el)) return
        val run = {
            val vp = tr.parent as View
            val W = vp.width.toFloat()
            val pad = tr.paddingLeft.toFloat()                      // 48 dp, none on album / playlist pages
            val peek = Theme.dp(if (row is TrackRow) 40f else 70f)
            val last = tr.getChildAt(tr.childCount - 1)
            val mx = max(0f, last.right + pad - W)
            val left = FocusTree.leftIn(el, tr)
            var x = tr.pos
            if (left - x < pad) x = left - pad
            else if (left + el.width - x > W - pad - peek) x = left + el.width - (W - pad - peek)
            tr.slideTo(x.coerceIn(0f, mx))
            // the rows of one block of songs slide together: their columns stay in line
            if (row is TrackRow) (row.parent as? ViewGroup)?.let { g -> for (i in 0 until g.childCount) (g.getChildAt(i) as? TrackRow)?.takeIf { it !== row }?.track?.let { o ->
                val end = o.getChildAt(o.childCount - 1)?.let { it.right + o.paddingRight - W } ?: 0f
                o.slideTo(tr.pos.coerceIn(0f, max(0f, end)))
            } }
        }
        if (tr.width == 0) tr.post(run) else run()
    }

    /** Pages slide up: shelves snap to the top, lists just stay in view; the first row brings back the very top. */
    private fun ensureY(s: Screen, target: View) {
        // (what stands beside the page — an album's cover and buttons — doesn't move it)
        if (s.fixed || !FocusTree.contains(s.page, target)) return
        val run = run@{
            val page = s.page
            val H = s.el.height.toFloat()
            if (H <= 0f) return@run
            val top = FocusTree.topIn(target, page)
            val hgt = target.height.toFloat()
            var y = s.pageY
            val snapRow = target is Row && target.snap
            val parent = target.parent as? View
            if (snapRow && target !is ShelfRow && parent != null && parent !== page && target is TrackRow) {
                y = FocusTree.topIn(parent, page) - Theme.dp(28f)          // a titled block: its heading stays in view
            } else if (snapRow) y = top - Theme.dp(28f)
            else if (top - y < Theme.dp(70f)) y = top - Theme.dp(70f)
            else if (top + hgt - y > H - Theme.dp(70f)) y = top + hgt - H + Theme.dp(70f)
            val f0 = FocusTree.firstItem(page)
            if (f0 != null && (target === f0 || FocusTree.contains(target, f0)) && top + hgt <= H - Theme.dp(20f)) y = 0f
            if (s.stay > 0f && top + hgt <= s.stay) y = 0f
            y = max(0f, min(y, page.height - H))
            s.slideY(y)
        }
        if (s.page.height == 0) s.page.post { run() } else run()
    }

    private fun pickIn(row: View, from: View?): FItem? {
        val r = row as Row
        val m = r.mem
        // (between the rows of one block of songs: straight up or down, not back to the row's last one)
        val sameBlock = row is TrackRow && FocusTree.rowOf(from).let { it is TrackRow && it.parent === row.parent }
        if (r.isShelf && !sameBlock && m != null && FocusTree.visible(m) && FocusTree.contains(row, m)) return m
        val list = FocusTree.focusables(row)
        if (list.size <= 1) return list.firstOrNull()
        val fx = from?.let { FocusTree.centreX(it) } ?: 0f
        var best: FItem? = null
        var bd = Float.MAX_VALUE
        val loc = IntArray(2)
        for (e in list) {
            e.getLocationOnScreen(loc)
            if (loc[0] + e.width < 0 || loc[0] > Theme.screenW) continue
            val d = kotlin.math.abs(loc[0] + e.width / 2f - fx)
            if (d < bd) { bd = d; best = e }
        }
        return best ?: list[0]
    }

    fun first(s: Screen): FItem? = FocusTree.rows(s.el).firstOrNull()?.let { pickIn(it, null) }

    /** Up or down from [row] (as if focus were on it): blocks standing side by side are stepped over as one. */
    fun moveFrom(row: View, dir: Int) { focus(rowFrom(row, dir) ?: return) }
    private fun rowFrom(row: View, dir: Int): FItem? {
        val rows = FocusTree.rows(active()?.el ?: return null)
        var j = rows.indexOf(row) + dir
        while (j in rows.indices) { pickIn(rows[j], cur)?.let { return it }; j += dir }
        return if (dir < 0) nav.tabEl(tab ?: "home") else null
    }

    private fun moveV(dir: Int) {
        val s = active()
        if (inNav()) {
            if (dir > 0 && s != null) focus(s.focusEl?.takeIf { FocusTree.visible(it) } ?: first(s))
            return
        }
        val scope: View = if (menuOpen()) layer else s?.el ?: return
        val rows = FocusTree.rows(scope)
        val i = rows.indexOf(FocusTree.rowOf(cur))
        var j = i + dir
        while (j >= 0 && j < rows.size) {
            val t = pickIn(rows[j], cur)
            if (t != null) { focus(t); return }
            j += dir
        }
        if (dir < 0 && scope !== layer) focusNav()
    }

    private fun moveH(dir: Int) {
        val row = FocusTree.rowOf(cur) ?: return
        val list = if (inNav()) nav.items() else FocusTree.focusables(row)
        val i = list.indexOf(cur)
        val t = list.getOrNull(i + dir)
        if (t != null) { focus(t); return }
        // Past either end of a row: the neighbouring top tab, straight into its content (rows of 2 or more).
        if (inNav() || list.size < 2 || menuOpen()) return
        val ids = nav.visibleIds()
        val k = ids.indexOf(tab) + dir
        if (k >= 0 && k < ids.size) tab(ids[k], true)
    }

    fun focusNav() { nav.tabEl(tab ?: "home")?.let { focus(it) } }

    // ---------------------------------------------------------------- tabs, screens, back

    private fun make(name: String, params: Map<String, Any?>): Screen {
        val s = Screen(name, params, act)
        s.el.visibility = View.GONE
        stage.addView(s.el, FrameLayout.LayoutParams(-1, -1).apply { topMargin = Theme.dp(64) })
        try {
            builders[name]?.invoke(s) ?: Common.fail(s, IllegalStateException("no screen $name"), null)
        } catch (e: Exception) {
            Common.fail(s, e, null)
        }
        return s
    }

    /**
     * How a screen arrives. A tab: the old one fades away and the new one's rows rise into place one after another
     * (a cascade). A page opened from a card: the one behind dims and eases back a hair, the new one's top (an
     * artist's photo, an album's head) settles from a slight zoom and its rows rise in cascade. Back: the page
     * leaves fading and sinking a little, the one behind comes back whole. Now Playing settles from a slight zoom,
     * a video fades; a rebuild just appears. Only the rows in view move, each as one picture (a layer), and nothing
     * else is redone while they move.
     */
    enum class Tr { NONE, TAB_LEFT, TAB_RIGHT, PUSH, POP, NOW, FADE }
    private val TAB_ORDER = listOf("now", "home", "browse", "radio", "library", "search", "settings")
    /** Arrivals decelerate long and soft; departures leave on the standard curve. */
    private val ease = android.view.animation.PathInterpolator(.05f, .7f, .1f, 1f)
    private val easeOut = android.view.animation.PathInterpolator(.4f, 0f, .6f, 1f)

    /** True while a screen transition runs: the glass keeps its last picture and arriving pictures wait. */
    var moving = false
        private set
    private var movingEnd: Runnable? = null
    /** Changes whenever the colour backdrop draws differently (the glass scene follows it). */
    var backdropGen = 0

    private fun startMoving(ms: Long) {
        moving = true
        ArtLoader.hold = true
        Async.cancel(movingEnd)
        movingEnd = Async.later(ms + 40) { moving = false; ArtLoader.hold = false; Gpu.settle(); ArtLoader.scan() }
    }

    private fun rest(v: View) { v.animate().cancel(); v.animate().startDelay = 0; v.alpha = 1f; v.translationX = 0f; v.translationY = 0f; v.scaleX = 1f; v.scaleY = 1f }

    private fun restRows(s: Screen) { for (v in s.moved) rest(v); s.moved.clear() }

    /** The page's rows now in view rise into place one after another; the time it takes, or -1 if none. */
    private fun cascade(s: Screen, riseDp: Float, heroFirst: Boolean, delay0: Long, step: Long): Long {
        val H = s.el.height.toFloat().takeIf { it > 0f } ?: Theme.screenH.toFloat()
        val ty = s.page.translationY
        val d = Theme.dp(1f)
        var k = 0; var end = -1L
        for (i in 0 until s.page.childCount) {
            val v = s.page.getChildAt(i)
            if (v.visibility != View.VISIBLE || v.height == 0) continue
            val top = v.top + ty; val bottom = v.bottom + ty
            if (bottom < 0 || top > H) continue
            v.animate().cancel()
            v.alpha = 0f
            val hero = heroFirst && k == 0 && v.height > H * .35f
            if (hero) { v.scaleX = 1.02f; v.scaleY = 1.02f } else v.translationY = riseDp * d
            val delay = delay0 + k * step
            val ms = if (hero) 560L else 520L
            // no layer: a layer the row's size cut its cards' shadows square while it faded in (the polygons); the
            // fade goes on each drawing instead (forceHasOverlappingRendering, set by Shadows.free)
            v.forceHasOverlappingRendering(false)
            v.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f).setStartDelay(delay).setDuration(ms).setInterpolator(ease).start()
            s.moved.add(v)
            end = max(end, delay + ms)
            if (++k >= 7) break
        }
        return end
    }

    private fun animateIn(s: Screen, tr: Tr): Long {
        val v = s.el
        rest(v)
        val a = v.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f).setInterpolator(ease)
        when (tr) {
            Tr.TAB_LEFT, Tr.TAB_RIGHT, Tr.PUSH -> {
                val c = if (tr == Tr.PUSH) cascade(s, 16f, true, 90, 50) else cascade(s, 14f, false, 120, 45)
                if (c >= 0) { a.cancel(); return c }
                v.alpha = 0f; a.setStartDelay(100).setDuration(420).withLayer().start(); return 520
            }
            Tr.POP -> { v.alpha = 0f; v.scaleX = .992f; v.scaleY = .992f; a.setStartDelay(100).setDuration(460).withLayer().start(); return 560 }
            Tr.NOW -> { v.alpha = 0f; v.scaleX = 1.015f; v.scaleY = 1.015f; a.setStartDelay(70).setDuration(460).withLayer().start(); return 530 }
            Tr.FADE -> { v.alpha = 0f; a.setStartDelay(0).setDuration(420).withLayer().start(); return 420 }
            Tr.NONE -> { a.cancel(); return 0 }
        }
    }

    private fun animateOut(v: View, tr: Tr): Long {
        v.animate().cancel()
        val d = Theme.dp(1f)
        val a = v.animate().alpha(0f).setInterpolator(easeOut).setStartDelay(0)
        val ms = when (tr) {
            Tr.TAB_LEFT, Tr.TAB_RIGHT -> 200L
            Tr.PUSH -> { a.scaleX(.992f).scaleY(.992f); 260L }
            Tr.POP -> { a.translationY(6f * d); 240L }
            Tr.NOW -> { a.scaleX(.99f).scaleY(.99f); 220L }
            Tr.FADE -> 300L
            Tr.NONE -> 0L
        }
        if (ms > 0) a.setDuration(ms).withLayer().start() else { a.cancel(); v.alpha = 0f }
        return ms
    }

    private var fadeT: Runnable? = null
    private fun show(s: Screen, focusIt: Boolean, tr: Tr = Tr.FADE) {
        val prev = shownScreen?.takeIf { it !== s && it.el.parent != null && it.el.visibility == View.VISIBLE }
        prev?.onHide?.invoke()
        shownScreen = s
        com.megarohas.amtv.CrashLog.where = (tab ?: "") + "/" + s.name
        Async.cancel(fadeT)
        for (i in 0 until stage.childCount) {
            val v = stage.getChildAt(i)
            if (v !== s.el && v !== prev?.el) { rest(v); v.visibility = View.GONE }
        }
        restRows(s)
        s.el.visibility = View.VISIBLE
        rest(s.el)
        backdropVisible(s.name != "video")
        fadeFor(s)
        tint(s.tint ?: s.focusEl?.tint ?: "#2c3048")
        if (prev != null && tr != Tr.NONE) {
            // Back: the page leaving stays on top while it goes; otherwise the new one comes in over the old
            if (tr == Tr.POP) prev.el.bringToFront() else s.el.bringToFront()
            restRows(prev)
            val outMs = animateOut(prev.el, tr)
            startMoving(max(outMs, 600))
            // the arrival starts once the new screen is laid out (just before it first draws), so building it never
            // eats into the animation
            s.el.alpha = 0f
            val p = prev
            var started = false
            fun begin() {
                if (started || shownScreen !== s) return
                started = true
                val inMs = animateIn(s, tr)
                startMoving(max(inMs, outMs))
                fadeT = Async.later(max(inMs, outMs) + 30) {
                    if (shownScreen !== p) { p.el.visibility = View.GONE; rest(p.el); ArtLoader.release(p.el) }
                }
            }
            s.el.viewTreeObserver.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
                override fun onPreDraw(): Boolean {
                    s.el.viewTreeObserver.removeOnPreDrawListener(this)
                    begin()
                    return true
                }
            })
            Async.later(80) { begin() }
        } else if (prev != null) {
            prev.el.visibility = View.GONE
            ArtLoader.release(prev.el)
        }
        ArtLoader.scan()                               // what is cached is in before the first frame
        ArtLoader.wake(s.el)
        nav.bringToFront(); toastView.bringToFront(); layer.bringToFront(); busyView.bringToFront()
        Overlays.front()
        nav.ghost(s.ghostNav)
        if (focusIt) focus(s.focusEl?.takeIf { FocusTree.visible(it) } ?: first(s) ?: nav.tabEl(tab ?: "home"))
        s.onShow?.invoke()
        Eq.step()
    }

    /** A builder finished rendering: take focus if this screen is up and focus is nowhere useful. */
    fun ready(s: Screen) {
        if (s === pendingOpen) { s.reveal?.invoke(); return }
        if (active() !== s) { s.readyEarly = true; return }
        val c = cur
        val wake = bootFocus && inNav(c)
        if (wake || c == null || !c.isAttachedToWindow || !FocusTree.visible(c) || (!inNav(c) && !FocusTree.contains(s.el, c))) {
            bootFocus = false
            splashDone()
            s.page.post { first(s)?.let { focus(it) } }
        }
    }

    fun tab(id: String, focusContent: Boolean = false) {
        cancelOpen()
        val t0 = tab
        if (id == "now") nav.showNow(true)
        if (id != tab) {
            val t = tab
            if (t != null && t != "now" && t != "settings") prevTab = t
            tab = id
            if (stacks[id] == null) stacks[id] = mutableListOf(make(id, emptyMap()))
            nav.select(id)
        }
        val tr = when {
            t0 == null || t0 == id -> Tr.FADE
            id == "now" || t0 == "now" -> Tr.NOW
            TAB_ORDER.indexOf(id) > TAB_ORDER.indexOf(t0) -> Tr.TAB_RIGHT
            else -> Tr.TAB_LEFT
        }
        show(active()!!, focusContent || !inNav(), tr)
    }

    fun rebuildTab(id: String) {
        val st = stacks[id] ?: return
        val here = tab == id
        if (here) tab = null
        for (s in st) drop(s)
        stacks.remove(id)
        if (here) tab(id, true)
    }

    /** Every tab but Now Playing built again (another storefront). */
    fun rebuildAll() {
        for (k in stacks.keys.toList()) {
            if (k == "now") continue
            stacks[k]?.forEach { drop(it) }
            stacks.remove(k)
        }
        if (tab != "now") { tab = null; tab("home", true) }
    }

    private fun cancelOpen(): Boolean {
        val p = pendingOpen ?: return false
        pendingOpen = null
        Async.cancel(p.revealT)
        p.from?.let { busy(false, it) }
        drop(p)
        return true
    }

    /** A detail page waits behind the pressed card (spinner on it) until it has its data; 8 s at most. */
    fun open(name: String, params: Map<String, Any?>): Screen {
        cancelOpen()
        val from = cur
        val home = tab
        val s = make(name, params)
        val reveal = {
            if (pendingOpen === s) { pendingOpen = null; Async.cancel(s.revealT); from?.let { busy(false, it) } }
            if (tab == home && !s.shown && !s.closed) {
                s.shown = true
                val st = stacks[tab!!]!!
                st.add(s)
                // a deep stack keeps its first screen and the last three; the ones between are made again on Back
                if (st.size > 4) st[st.size - 4].let { o -> if (!o.parked && o.name != "video") { drop(o); o.parked = true } }
                show(s, true, if (name == "video") Tr.FADE else Tr.PUSH)
            }
        }
        if (s.readyEarly) { reveal(); return s }
        pendingOpen = s
        s.reveal = reveal
        s.from = from
        from?.let { busy(true, it) }
        s.revealT = Async.later(8000) { reveal() }
        return s
    }

    private fun drop(s: Screen) {
        if (s.closed) return                                   // (a music video can be closed by two ways at once)
        s.closed = true
        stage.removeView(s.el)
        for (o in s.off) try { o() } catch (ignored: Exception) {}
        s.onDrop?.invoke()
    }

    fun back(): Boolean {
        if (menuOpen()) { closeMenu(); return true }
        if (cancelOpen()) return true
        if (cur?.onKey?.invoke("back") == true) return true
        val st = tab?.let { stacks[it] }
        if (st != null && st.size > 1) {
            val old = st.removeAt(st.size - 1)
            val under = st.last()
            if (under.parked) st[st.size - 1] = make(under.name, under.params).also { it.shown = true }
            show(active()!!, true, if (old.name == "video") Tr.FADE else Tr.POP)
            Async.later(360) { drop(old) }
            return true
        }
        if (inNav() && tab == "home") return false
        if (tab == "now") { tab(prevTab, true); return true }
        if (tab != "home") { tab("home", true); return true }
        if (!inNav()) { focusNav(); return true }
        return false
    }

    /** __tv.key: up, down, left, right, ok, hold, back → true when handled. */
    fun key(k: String): Boolean {
        lastKey = SystemClock.uptimeMillis()
        dirX = if (k == "right") 1 else if (k == "left") -1 else 0
        dirY = if (k == "down") 1 else if (k == "up") -1 else 0
        Eq.step()
        if (!visible) return false
        try {
            val s = active()
            if (s?.onKey?.invoke(k) == true) return true
            if (k != "back" && cur?.onKey?.invoke(k) == true) return true
            when (k) {
                "up" -> moveV(-1)
                "down" -> moveV(1)
                "left" -> moveH(-1)
                "right" -> moveH(1)
                "ok" -> cur?.onOk?.invoke()
                "hold" -> (cur?.onHold ?: cur?.onOk)?.invoke()
                "back" -> return back()
                else -> return false
            }
            return true
        } catch (e: Exception) {
            android.util.Log.w("amtv.ui", "key $k", e)
        }
        return false
    }

    fun splashDone() {
        if (!splashUp) return
        splashUp = false
        root.post { root.postOnAnimation { root.postDelayed({ onFirstScreen?.invoke() }, 50) } }
    }

    // ---------------------------------------------------------------- toast, menus, busy

    private var toastT: Runnable? = null
    fun toast(text: String) {
        toastView.text = text
        toastView.animate().cancel()
        if (toastView.alpha < 1f) { toastView.translationY = Theme.dp(20f); toastView.animate().alpha(1f).translationY(0f).setDuration(200).start() }
        Async.cancel(toastT)
        toastT = Async.later(2600) { toastView.animate().alpha(0f).translationY(Theme.dp(20f)).setDuration(200).start() }
    }

    private var menuReturn: FItem? = null
    private var menuOpenedAt = 0L

    class MenuItem(val label: String, val on: Boolean = false, val run: () -> Unit)

    /** A held OK opens these; its own release must not pick the first item. The current option is ticked and focused. */
    fun menu(title: String?, items: List<MenuItem>) {
        menuReturn = cur
        menuOpenedAt = SystemClock.uptimeMillis()
        val box = Common.menuBox(title, items) { it ->
            if (SystemClock.uptimeMillis() - menuOpenedAt < 600) return@menuBox
            closeMenu()
            it.run()
        }
        layer.removeAllViews()
        layer.addView(box, FrameLayout.LayoutParams(Theme.dp(360), -2, Gravity.CENTER))
        layer.visibility = View.VISIBLE
        layer.post { focus(FocusTree.focusables(layer).let { l -> l.firstOrNull { (it as? MenuRow)?.on == true } ?: l.firstOrNull() }) }
    }

    /** A glass sheet for long text or credits: ↑/↓ scroll, OK/Back close. */
    fun sheet(content: View) {
        menuReturn = cur
        layer.removeAllViews()
        layer.addView(content, FrameLayout.LayoutParams(Theme.dp(620), -2, Gravity.CENTER))
        layer.visibility = View.VISIBLE
        layer.post { focus(FocusTree.firstItem(layer)) }
    }

    fun closeMenu() {
        layer.visibility = View.GONE
        layer.removeAllViews()
        val r = menuReturn
        if (r != null && r.isAttachedToWindow) focus(r) else active()?.let { s -> focus(first(s) ?: nav.tabEl(tab ?: "home")) }
    }

    private var busyN = 0
    private var busyShow: Runnable? = null
    private var busyGuard: Runnable? = null

    /** The activity spinner while something we asked for is on its way (only past 120 ms): on [el], or mid-screen. */
    fun busy(on: Boolean, el: FItem? = null) {
        if (el != null && !inNav(el)) { Busy.on(el, on); return }
        busyN = max(0, busyN + if (on) 1 else -1)
        Async.cancel(busyShow); Async.cancel(busyGuard)
        if (busyN > 0) {
            busyShow = Async.later(120) { busyView.show(true) }
            busyGuard = Async.later(25000) { busyN = 0; busyView.show(false) }
        } else busyView.show(false)
    }

    // ---------------------------------------------------------------- Now tab and developer taps

    fun nowTabShown(on: Boolean) = nav.showNow(on)
    fun nowTabPlaying(on: Boolean) = nav.playing(on)
    fun navLive(): Boolean = nav.visibility == View.VISIBLE && nav.nowShown() && (!nav.isGhost() || inNav())

    private var devTaps = 0
    private var devTapAt = 0L
    internal fun devTap() {
        val now = SystemClock.uptimeMillis()
        devTaps = if (now - devTapAt < 1500) devTaps + 1 else 1
        devTapAt = now
        val on = Prefs.bool("devMenu")
        if (devTaps >= 7) {
            devTaps = 0
            Prefs.set("devMenu", !on)
            toast(if (on) t("Параметры разработчика скрыты") else t("Параметры разработчика включены"))
            rebuildTab("settings")
        } else if (devTaps >= 3) {
            toast((if (on) t("Скрыть параметры разработчика: ещё ") else t("Параметры разработчика: ещё ")) + (7 - devTaps))
        }
    }

    /** Hide everything (sign-in in the page) / show again. */
    fun setShown(on: Boolean) {
        visible = on
        root.visibility = if (on) View.VISIBLE else View.GONE
    }

    fun start() { if (tab == null) tab("home", true) }

    // ---------------------------------------------------------------- sign-in

    private var signinScreen: Screen? = null

    /** Not signed in: the sign-in screen alone, no tabs. */
    fun signin() {
        visible = true
        root.visibility = View.VISIBLE
        val have = signinScreen
        if (have != null) { have.el.visibility = View.VISIBLE; first(have)?.let { focus(it) }; return }
        val s = Screen("signin", emptyMap(), act)
        stage.addView(s.el, FrameLayout.LayoutParams(-1, -1))
        for (i in 0 until stage.childCount) stage.getChildAt(i).let { if (it !== s.el) it.visibility = View.GONE }
        nav.visibility = View.GONE
        signinScreen = s
        builders["signin"]?.invoke(s)
        s.page.post { first(s)?.let { focus(it) } }
        splashDone()
    }

    /** Signed in: the sign-in screen goes and the tabs come (built again for this account). */
    fun signedIn() {
        val s = signinScreen ?: run { start(); return }
        signinScreen = null
        drop(s)
        nav.visibility = View.VISIBLE
        for (k in stacks.keys.toList()) { stacks[k]?.forEach { drop(it) }; stacks.remove(k) }
        tab = null
        tab("home", true)
    }

    /** Developer bench: the sign-in page over the interface. */
    internal fun debugSignin() = signin()

    val signingIn: Boolean get() = signinScreen != null
}

/** The backdrop: two layers cross-fading (.7 s) to the focused item's artwork colour, kept readable. */
class TintView(c: Activity) : View(c) {
    private val layers = arrayOf(Layer(), Layer())
    private var i = 0
    private var key = ""
    private var anim: ValueAnimator? = null

    private inner class Layer {
        var color = intArrayOf(44, 48, 72)
        var alpha = 0f
        val p1 = Paint(); val p2 = Paint()
        var w = 0; var h = 0
        fun shade(w: Int, h: Int) {
            this.w = w; this.h = h
            val c = color
            fun mix(k: Float) = Color.rgb((c[0] * k).roundToInt(), (c[1] * k).roundToInt(), (c[2] * k).roundToInt())
            p2.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), mix(.55f), mix(.2f), Shader.TileMode.CLAMP)
            // radial 130% × 80% at 30% −10%: an ellipse, drawn as a circle scaled vertically
            val rx = w * 1.3f
            p1.shader = RadialGradient(0f, 0f, rx, intArrayOf(mix(.9f), mix(.9f) and 0x00FFFFFF), floatArrayOf(0f, .7f), Shader.TileMode.CLAMP)
        }
        fun draw(cv: Canvas) {
            if (alpha <= 0f) return
            val a = (alpha * 255).roundToInt()
            p2.alpha = a; p1.alpha = a
            cv.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p2)
            cv.save()
            cv.translate(w * .3f, -h * .1f)
            cv.scale(1f, (h * .8f) / (w * 1.3f))
            cv.drawCircle(0f, 0f, w * 1.3f, p1)
            cv.restore()
        }
    }

    fun set(color: String?) {
        val m = Regex("^#?([0-9a-fA-F]{6})$").find(color ?: "")
        val n = m?.groupValues?.get(1)?.toInt(16)
        var c = if (n != null) intArrayOf(n shr 16 and 255, n shr 8 and 255, n and 255) else intArrayOf(44, 48, 72)
        val k = c.joinToString(",")
        if (k == key) return
        key = k
        val mx = c.max(); val mn = c.min()
        val l = (0.3f * c[0] + 0.59f * c[1] + 0.11f * c[2]) / 255f
        c = when {
            mx - mn < 24 -> IntArray(3) { (c[it] * 0.5f + 20).roundToInt() }
            l > 0.55f -> IntArray(3) { (c[it] * (0.55f / l)).roundToInt() }
            l < 0.18f -> IntArray(3) { min(255, (c[it] * 1.8f + 22).roundToInt()) }
            else -> c
        }
        i = i xor 1
        val top = layers[i]; val old = layers[i xor 1]
        top.color = c
        if (width > 0) top.shade(width, height)
        val from = top.alpha; val oldFrom = old.alpha
        anim?.cancel()
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 700
            addUpdateListener { v -> val f = v.animatedFraction; top.alpha = from + (1 - from) * f; old.alpha = oldFrom * (1 - f); Tv.backdropChanged(); invalidate(); Glass.refresh() }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: android.animation.Animator) { Tv.backdropChanged(); invalidate(); Glass.refresh() }
            })
            start()
        }
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { for (l in layers) l.shade(w, h); Tv.backdropChanged() }

    /** Wholly under an opaque screen: nothing is painted (the glass scene still gets it, see [paint]). */
    var covered = false
        set(v) { if (field != v) { field = v; invalidate() } }

    override fun onDraw(canvas: Canvas) { if (!covered) paint(canvas) }

    fun paint(canvas: Canvas) {
        canvas.drawColor(Theme.BASE)
        layers[i xor 1].draw(canvas)
        layers[i].draw(canvas)
    }
}


/** See Tv.topFade: the backdrop, solid under the tab bar and fading out below it, drawn once into a layer. */
class TopFade(c: android.content.Context) : View(c) {
    private val mask = android.graphics.Paint().apply { xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN) }
    init { setLayerType(LAYER_TYPE_HARDWARE, null) }
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        mask.shader = android.graphics.LinearGradient(0f, 0f, 0f, h.toFloat(), intArrayOf(android.graphics.Color.BLACK, android.graphics.Color.BLACK, 0), floatArrayOf(0f, .55f, 1f), android.graphics.Shader.TileMode.CLAMP)
    }
    override fun onDraw(c: Canvas) {
        c.save(); c.clipRect(0, 0, width, height)
        Tv.drawBackdrop(c)
        c.restore()
        c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), mask)
    }
}

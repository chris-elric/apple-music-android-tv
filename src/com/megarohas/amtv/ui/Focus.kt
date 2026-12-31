package com.megarohas.amtv.ui

import android.animation.ValueAnimator
import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout

/**
 * Something the remote can land on (the JS interface's `.f`): OK, a held OK, its own keys, what happens when focus
 * arrives or leaves, and the artwork colour it tints the backdrop with.
 */
open class FItem(c: Context) : FrameLayout(c) {
    var onOk: (() -> Unit)? = null
    var onHold: (() -> Unit)? = null
    var onFocusIn: (() -> Unit)? = null
    var onBlur: (() -> Unit)? = null
    /** Keys this item handles itself (true = handled); Back is offered too. */
    var onKey: ((String) -> Boolean)? = null
    var tint: String? = null
    /** Tracks this item stands for (lists mark the one playing). */
    var songId: String = ""
    var songCatalogId: String = ""

    /** What a screen reader adds after the item's name (on, off). */
    open fun spokenState(): String? = null

    var focused = false
        private set

    fun setFocused(on: Boolean) {
        if (on == focused) return
        focused = on
        focusChanged(on)
    }

    /** How the item looks focused / not (scale, colours). */
    open fun focusChanged(on: Boolean) {}

    /** The busy spinner sits on this view (a card's artwork) — the item itself unless said. */
    open val spinnerHost: ViewGroup get() = this
    open fun loadingChanged(on: Boolean) { alpha = if (on) 0.4f else 1f }
}

/** A row of the focus engine (`.row`): up/down moves between rows; left/right within one. */
interface Row {
    /** Its remembered item (shelves come back to it). */
    var mem: FItem?
    /** A shelf: comes back to its remembered card; its cards slide on [track]. */
    val isShelf: Boolean get() = false
    /** The horizontally sliding strip (shelves), else null. */
    val track: Track? get() = null
    /** Rows that land 12 dp from the top when they get focus (data-snap). */
    val snap: Boolean get() = isShelf
    /** False for an item that is a row on its own elsewhere but sits inside another row here (two columns). */
    val isRow: Boolean get() = true
}

/** A plain row container (horizontal or vertical layout of items). */
open class RowLayout(c: Context, horizontal: Boolean = true) : LinearLayout(c), Row {
    override var mem: FItem? = null
    var snapRow = false
    override val snap: Boolean get() = snapRow
    init { orientation = if (horizontal) HORIZONTAL else VERTICAL }
}

/** A single focusable that is its own row (`.row.f`). */
open class FRow(c: Context) : FItem(c), Row {
    override var mem: FItem? = null
}

/** The strip of a shelf: cards side by side, slid with translationX (.22 s ease-out) so the focused one shows. */
class Track(c: Context, val padDp: Int = Theme.SIDE, val gapDp: Int = 20) : LinearLayout(c) {
    var pos = 0f
        private set

    init {
        orientation = HORIZONTAL
        clipChildren = false
        clipToPadding = false
        setPadding(Theme.dp(padDp), 0, Theme.dp(padDp), 0)
    }

    // as wide as its cards: the viewport shows a part of it and it slides (a page's overflow, not a squeeze)
    override fun onMeasure(wSpec: Int, hSpec: Int) = super.onMeasure(MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED), hSpec)

    fun addItem(v: View, lp: LayoutParams) {
        if (childCount > 0) lp.marginStart = Theme.dp(gapDp)
        addView(v, lp)
    }

    private val glide = Glide { translationX = it }

    fun slideTo(nx: Float, animate: Boolean = true) {
        if (nx == pos) return
        pos = nx
        if (!animate) { glide.jump(-nx); return }
        if (glide.value != translationX) glide.jump(translationX)
        glide.to(-nx)
    }
}

/** A shelf (`.shelf.row`): optional heading, then a viewport clipping its [Track]. */
open class ShelfRow(c: Context, override val track: Track) : LinearLayout(c), Row {
    override var mem: FItem? = null
    override val isShelf = true
    init { orientation = VERTICAL; clipChildren = false; clipToPadding = false }
}

/** One row of a multi-row shelf (song tiles): slides like a shelf; only the first one snaps. */
class TrackRow(c: Context, override val track: Track, private val snapIt: Boolean) : FrameLayout(c), Row {
    override var mem: FItem? = null
    override val isShelf = true
    override val snap: Boolean get() = snapIt
    init { clipChildren = false; clipToPadding = false }
}

internal object FocusTree {
    fun visible(v: View?): Boolean {
        var p: View? = v ?: return false
        while (p != null) {
            if (p.visibility != View.VISIBLE) return false
            p = p.parent as? View
        }
        return v.isAttachedToWindow
    }

    /** Every visible item in [scope] (scope included), in document order. One walk, nothing made but the list: a
     *  hidden branch is skipped as a whole, so what is reached is visible once [scope] itself is (this ran on every
     *  key press and, through [rows], looked at the whole page once per row). */
    fun focusables(scope: View): List<FItem> {
        val out = ArrayList<FItem>()
        if (visible(scope)) collect(scope, out)
        return out
    }

    private fun collect(v: View, out: ArrayList<FItem>) {
        if (v.visibility != View.VISIBLE) return
        if (v is FItem) out.add(v)
        if (v is ViewGroup) for (i in 0 until v.childCount) collect(v.getChildAt(i), out)
    }

    /** The first visible item in [scope], or null: stops at the first one. */
    fun firstItem(scope: View): FItem? = if (visible(scope)) first(scope) else null

    private fun first(v: View): FItem? {
        if (v.visibility != View.VISIBLE) return null
        if (v is FItem) return v
        if (v is ViewGroup) for (i in 0 until v.childCount) { val f = first(v.getChildAt(i)); if (f != null) return f }
        return null
    }

    /** Whether [v] holds any item, shown or not (a screen still on its way in is hidden). */
    fun holdsItem(v: View): Boolean = v is FItem || (v is ViewGroup && (0 until v.childCount).any { holdsItem(v.getChildAt(it)) })

    /** Every visible row in [scope] that is an item or holds one, in document order. */
    fun rows(scope: View): List<View> {
        val out = ArrayList<View>()
        if (visible(scope)) collectRows(scope, out)
        return out
    }

    private fun collectRows(v: View, out: ArrayList<View>) {
        if (v.visibility != View.VISIBLE) return
        if (v is Row && v.isRow && (v is FItem || first(v) != null)) out.add(v)
        if (v is ViewGroup) for (i in 0 until v.childCount) collectRows(v.getChildAt(i), out)
    }

    fun rowOf(v: View?): View? {
        var p: View? = v
        while (p != null) {
            if (p is Row && p.isRow) return p
            p = p.parent as? View
        }
        return null
    }

    fun contains(parent: View, v: View?): Boolean {
        var p: View? = v
        while (p != null) {
            if (p === parent) return true
            p = p.parent as? View
        }
        return false
    }

    /** Top of [v] inside [ancestor] (sum of tops and translations of the parents in between, untranslated page). */
    fun topIn(v: View, ancestor: View): Float {
        var y = 0f
        var p: View? = v
        while (p != null && p !== ancestor) {
            y += p.top
            p = p.parent as? View
        }
        return y
    }

    fun leftIn(v: View, ancestor: View): Float {
        var x = 0f
        var p: View? = v
        while (p != null && p !== ancestor) {
            x += p.left
            p = p.parent as? View
        }
        return x
    }

    /** Horizontal centre on screen. */
    fun centreX(v: View): Float {
        val loc = IntArray(2)
        v.getLocationOnScreen(loc)
        return loc[0] + v.width * v.scaleX / 2f
    }
}

/**
 * A box whose children keep their natural height however tall (a page, a menu, a sheet, the lyrics): Android's
 * FrameLayout would hand a wrap-content child at most the box's own height, and a LinearLayout given that squeezes
 * whatever comes after to nothing — the web page's overflow simply ran on. Children asking for the box's full height
 * (match_parent) get exactly it; the box itself is as tall as its parent allows, or [maxH], or its content.
 */
open class Viewport(c: Context, var maxH: Int = Int.MAX_VALUE) : android.widget.FrameLayout(c) {
    /**
     * Whether it cuts what runs past its edges (`overflow: hidden`). Done with its outline, not clipChildren:
     * clipChildren cuts every child to the child's own box, which squared off the soft shadows drawn around
     * covers, cards and buttons inside it.
     */
    var clips = true
        private set

    init {
        outlineProvider = android.view.ViewOutlineProvider.BOUNDS
        clipChildren = true
    }

    override fun setClipChildren(clip: Boolean) {
        clips = clip
        super.setClipChildren(false)
        clipToOutline = clip
    }
    override fun onMeasure(wSpec: Int, hSpec: Int) {
        val wMode = MeasureSpec.getMode(wSpec); val wSize = MeasureSpec.getSize(wSpec)
        val innerW = (wSize - paddingLeft - paddingRight).coerceAtLeast(0)
        fun cw(lp: LayoutParams): Int = when {
            lp.width >= 0 -> MeasureSpec.makeMeasureSpec(lp.width, MeasureSpec.EXACTLY)
            wMode == MeasureSpec.UNSPECIFIED -> MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
            lp.width == LayoutParams.MATCH_PARENT -> MeasureSpec.makeMeasureSpec((innerW - lp.leftMargin - lp.rightMargin).coerceAtLeast(0), MeasureSpec.EXACTLY)
            else -> MeasureSpec.makeMeasureSpec((innerW - lp.leftMargin - lp.rightMargin).coerceAtLeast(0), MeasureSpec.AT_MOST)
        }
        var content = 0
        var maxW = 0
        for (i in 0 until childCount) {
            val v = getChildAt(i)
            if (v.visibility == GONE) continue
            val lp = v.layoutParams as LayoutParams
            if (lp.height == LayoutParams.MATCH_PARENT && MeasureSpec.getMode(hSpec) == MeasureSpec.EXACTLY) continue
            val ch = if (lp.height >= 0) MeasureSpec.makeMeasureSpec(lp.height, MeasureSpec.EXACTLY) else MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
            v.measure(cw(lp), ch)
            content = maxOf(content, v.measuredHeight + lp.topMargin + lp.bottomMargin)
            maxW = maxOf(maxW, v.measuredWidth + lp.leftMargin + lp.rightMargin)
        }
        val want = content + paddingTop + paddingBottom
        val hMode = MeasureSpec.getMode(hSpec); val hSize = MeasureSpec.getSize(hSpec)
        val H = when (hMode) {
            MeasureSpec.EXACTLY -> hSize
            MeasureSpec.AT_MOST -> minOf(want, hSize, maxH)
            else -> minOf(want, maxH)
        }
        val W = if (wMode == MeasureSpec.UNSPECIFIED) maxW + paddingLeft + paddingRight else wSize
        for (i in 0 until childCount) {
            val v = getChildAt(i)
            if (v.visibility == GONE) continue
            val lp = v.layoutParams as LayoutParams
            if (lp.height != LayoutParams.MATCH_PARENT || MeasureSpec.getMode(hSpec) != MeasureSpec.EXACTLY) continue
            v.measure(cw(lp), MeasureSpec.makeMeasureSpec((H - paddingTop - paddingBottom - lp.topMargin - lp.bottomMargin).coerceAtLeast(0), MeasureSpec.EXACTLY))
        }
        setMeasuredDimension(W, H)
    }
}


/**
 * A slide that can be redirected mid-way without stopping: a critically damped spring stepped once per screen
 * refresh. A new target keeps the speed it already has (a held arrow used to cancel the ease-out and start it again
 * from rest on every repeat, so shelves and pages moved in jerks); it settles like the old .22-.25 s ease-out.
 */
class Glide(private val apply: (Float) -> Unit) : android.view.Choreographer.FrameCallback {
    var value = 0f
        private set
    private var vel = 0f
    private var target = 0f
    private var last = 0L
    private var running = false

    fun jump(v: Float) { stop(); value = v; target = v; vel = 0f; apply(v) }

    fun to(t: Float) {
        target = t
        if (!running) { running = true; last = 0L; android.view.Choreographer.getInstance().postFrameCallback(this) }
    }

    fun stop() { if (running) { android.view.Choreographer.getInstance().removeFrameCallback(this); running = false } }

    override fun doFrame(ns: Long) {
        val dt = if (last == 0L) 1 / 60f else ((ns - last) / 1e9f).coerceIn(.001f, .05f)
        last = ns
        var left = dt
        while (left > 0f) {                                   // small steps: steady whatever the frame time
            val h = minOf(left, 1 / 240f)
            vel += (K * (target - value) - 2 * W * vel) * h
            value += vel * h
            left -= h
        }
        if (kotlin.math.abs(target - value) < .5f && kotlin.math.abs(vel) < 20f) { value = target; vel = 0f; running = false; apply(value); return }
        apply(value)
        android.view.Choreographer.getInstance().postFrameCallback(this)
    }

    private companion object { const val W = 24f; const val K = W * W }
}

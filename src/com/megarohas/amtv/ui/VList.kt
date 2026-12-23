package com.megarohas.amtv.ui

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver

/**
 * A long list of equal rows that only holds the rows near the screen (about a screen above and two below, plus the
 * focused one): the rest exist as data. Rows come and go as the page slides, without the page being laid out again,
 * so a playlist of 1 300 songs costs what a list of 40 does (it used to hold every row: each frame measured all of
 * them, and they were being made for a minute after the page opened). [make] builds the row for item [i].
 *
 * Search ([filter]) works on the data: rows of the items left are shown in order; none left → [empty].
 */
class VList(c: Context, private val make: (Int) -> View, private val textOf: (Int) -> String, private val empty: () -> View) : ViewGroup(c) {
    private var total = 0
    private var map: IntArray? = null                       // the items shown when searching
    private var query = ""
    private val live = java.util.TreeMap<Int, View>()        // position in the shown list → its row
    private var rowH = 0
    private var emptyView: View? = null
    private val padT = Theme.dp(6); private val padB = Theme.dp(6)
    private val loc = IntArray(2)
    private var lastFirst = -1; private var lastLast = -1

    private val pre = ViewTreeObserver.OnPreDrawListener { update(); true }

    init { clipChildren = false; clipToPadding = false }

    val shown: Int get() = map?.size ?: total
    private fun itemAt(pos: Int): Int = map?.get(pos) ?: pos

    /** The list has [n] items now (a long playlist goes on loading). */
    fun setCount(n: Int) {
        if (n == total) return
        total = n
        if (query.isNotEmpty()) refilter() else map = null
        rebuild()
    }

    /** Only the items whose text holds [q] (already folded); "" shows all. */
    fun filter(q: String) {
        if (q == query) return
        query = q
        refilter()
        rebuild()
    }

    private fun refilter() {
        if (query.isEmpty()) { map = null; return }
        val out = ArrayList<Int>()
        for (i in 0 until total) if (fold(textOf(i)).contains(query)) out.add(i)
        map = out.toIntArray()
    }

    private fun rebuild() {
        for (v in live.values) removeViewInLayout(v)
        live.clear()
        lastFirst = -1; lastLast = -1
        emptyView?.let { removeViewInLayout(it) }; emptyView = null
        if (shown == 0 && query.isNotEmpty()) { val e = empty(); emptyView = e; addViewInLayout(e, -1, LayoutParams(-1, -2), true) }
        requestLayout()
        invalidate()
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); viewTreeObserver.addOnPreDrawListener(pre) }
    override fun onDetachedFromWindow() { viewTreeObserver.removeOnPreDrawListener(pre); super.onDetachedFromWindow() }

    private fun measureRowH(w: Int) {
        if (rowH > 0 || total == 0) return
        val p = make(itemAt(0))
        p.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        rowH = maxOf(1, p.measuredHeight)
    }

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        val w = MeasureSpec.getSize(wSpec)
        measureRowH(w)
        val ev = emptyView
        var h = padT + padB + shown * rowH
        if (ev != null) { ev.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)); h += ev.measuredHeight }
        for (v in live.values) v.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(rowH, MeasureSpec.EXACTLY))
        setMeasuredDimension(w, h)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for ((pos, v) in live) v.layout(0, padT + pos * rowH, r - l, padT + (pos + 1) * rowH)
        emptyView?.let { it.layout(0, padT, r - l, padT + it.measuredHeight) }
        lastFirst = -1
        update()
    }

    /** The rows near the screen are there, the others are gone. Cheap when nothing changed. */
    fun update() {
        if (rowH <= 0 || width <= 0 || !isShown) return
        val n = shown
        getLocationInWindow(loc)
        val H = Theme.screenH
        val y0 = loc[1] + padT
        var first = Math.floorDiv(-y0 - H, rowH)
        var last = Math.floorDiv(2 * H - y0, rowH)
        first = first.coerceIn(0, maxOf(0, n - 1)); last = last.coerceIn(-1, n - 1)
        // the focused row stays, wherever it is (focus never lands on a row that is not there)
        val cur = Tv.cur
        val curPos = live.entries.firstOrNull { it.value === cur || (cur != null && FocusTree.contains(it.value, cur)) }?.key
        if (first == lastFirst && last == lastLast) return
        lastFirst = first; lastLast = last
        var changed = false
        val it = live.entries.iterator()
        while (it.hasNext()) {
            val e = it.next()
            if ((e.key < first || e.key > last) && e.key != curPos) { removeViewInLayout(e.value); it.remove(); changed = true }
        }
        if (n > 0 && last >= first) for (pos in first..last) {
            if (live.containsKey(pos)) continue
            val v = make(itemAt(pos))
            val index = live.headMap(pos).size
            addViewInLayout(v, index, LayoutParams(-1, rowH), true)
            v.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(rowH, MeasureSpec.EXACTLY))
            v.layout(0, padT + pos * rowH, width, padT + (pos + 1) * rowH)
            live[pos] = v
            changed = true
        }
        if (changed) invalidate()
    }

}

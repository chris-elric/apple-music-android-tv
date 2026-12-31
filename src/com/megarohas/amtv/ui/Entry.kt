package com.megarohas.amtv.ui

import android.content.Context
import android.graphics.Color
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.megarohas.amtv.data.Async
import com.megarohas.amtv.data.Res
import com.megarohas.amtv.data.t
import java.text.Normalizer
import kotlin.math.max

private fun dp(v: Int) = Theme.dp(v)

/** Accents and case ignored (tv_screens.js fold). */
fun fold(s: CharSequence?): String =
    Normalizer.normalize(s?.toString() ?: "", Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase().trim()

/**
 * The TV keyboard. A field being typed in is a real EditText with Android focus: MainActivity gives it every key
 * but ↑ ↓ and Back, which still go to the interface (the item then stops editing, as the page's fields did).
 */
object Keyboard {
    var field: EditText? = null
        private set

    private val imm get() = Tv.act.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager

    fun field(c: Context, hint: String, sizeDp: Float, color: Int = Color.BLACK): EditText = EditText(c).apply {
        background = null
        setPadding(0, 0, 0, 0)
        setSingleLine()
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN
        this.hint = hint
        setHintTextColor(Color.argb(115, Color.red(color), Color.green(color), Color.blue(color)))
        setTextColor(color)
        setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Theme.dp(sizeDp))
        typeface = Theme.regular
        isFocusable = false
        isFocusableInTouchMode = false
    }

    fun open(e: EditText) {
        field = e
        e.isFocusable = true
        e.isFocusableInTouchMode = true
        e.post {
            e.requestFocus()
            e.setSelection(e.text.length)
            imm.showSoftInput(e, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    fun close(e: EditText) {
        if (field === e) field = null
        imm.hideSoftInputFromWindow(e.windowToken, 0)
        e.clearFocus()
        e.isFocusable = false
        e.isFocusableInTouchMode = false
    }

    /** [fn] with the text [ms] after typing stops; Enter (the keyboard's search key) calls [enter]. */
    fun watch(e: EditText, ms: Long, fn: (String) -> Unit, enter: (String) -> Unit) {
        var timer: Runnable? = null
        e.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (field !== e) return                    // set by the app, not typed
                Async.cancel(timer)
                timer = Async.later(ms) { fn(e.text.toString()) }
            }
        })
        e.setOnEditorActionListener { _, _, _ -> Async.cancel(timer); enter(e.text.toString()); true }
    }
}

/**
 * "Найти" over a list (tv_screens.js findButton): a round button; OK turns it into a field and brings the keyboard;
 * the text (accents and case ignored) filters 250 ms after typing, Enter filters and leaves; Back, ↑ and ↓ leave the
 * field keeping the text. With a query the button shows it (up to 160) instead of "Найти". While typing the row's
 * other buttons step aside and the field grows to 300.
 */
class FindBtn(c: Context, private val onQuery: (String) -> Unit) : IcoBtn(c, "search", t("Найти")) {
    private val edit = Keyboard.field(c, t("Найти в списке"), 14f)
    var editing = false
        private set
    private val aside = ArrayList<View>()

    init {
        maxLabel = dp(160)
        tv.ellipsize = TextUtils.TruncateAt.END
        tv.maxLines = 1
        onOk = { start() }
        onKey = { k ->
            when {
                k == "back" && editing -> { stop(); true }
                k == "up" || k == "down" -> { stop(); false }
                else -> false
            }
        }
        Keyboard.watch(edit, 250, { onQuery(fold(it)) }) { onQuery(fold(it)); stop() }
    }

    /** Straight into typing (chosen in the ••• menu). */
    fun start() {
        if (!editing) {
            editing = true
            (parent as? ViewGroup)?.let { row ->
                for (i in 0 until row.childCount) {
                    val v = row.getChildAt(i)
                    if (v !== this && v.visibility == View.VISIBLE) { aside.add(v); v.visibility = View.GONE }
                }
            }
            tv.visibility = View.GONE
            box.addView(edit, LinearLayout.LayoutParams(dp(300 - 64), -2).apply { marginStart = dp(8) })
        }
        Keyboard.open(edit)
    }

    private fun stop() {
        if (!editing) return
        editing = false
        Keyboard.close(edit)
        box.removeView(edit)
        tv.visibility = View.VISIBLE
        for (v in aside) v.visibility = View.VISIBLE
        aside.clear()
        val q = edit.text.toString().trim()
        pinned = q.isNotEmpty()
        setText(q.ifEmpty { t("Найти") })
    }
}

/** Hide the rows of a song list that do not match [q] (by their whole text); a line says so when none does. */
fun filterRows(list: ViewGroup, q: String) {
    if (list is VList) { list.filter(q); return }
    var shown = 0
    var none: View? = null
    for (i in 0 until list.childCount) {
        val r = list.getChildAt(i)
        if (r.tag == "nofind") { none = r; continue }
        val ok = q.isEmpty() || fold(textOf(r)).contains(q)
        r.visibility = if (ok) View.VISIBLE else View.GONE
        if (ok) shown++
    }
    if (shown == 0 && none == null) list.addView(Common.msg(t("Ничего не найдено")).apply { tag = "nofind"; setPadding(dp(14), dp(30), dp(14), dp(30)) })
    else if (shown > 0 && none != null) list.removeView(none)
}

/** Every text inside [v] (the page's textContent). */
fun textOf(v: View): String {
    val sb = StringBuilder()
    fun walk(x: View) {
        if (x !== v && x.visibility != View.VISIBLE) return      // (the item itself may be filtered out for now)
        if (x is android.widget.TextView) sb.append(x.text).append(' ')
        if (x is ViewGroup) for (i in 0 until x.childCount) walk(x.getChildAt(i))
    }
    walk(v)
    return sb.toString()
}

/** `.chip`: pill, optional icon; selected brighter and semibold; focus white with black text, scale 1.06. */
class Chip(c: Context, text: String, iconName: String? = null) : FItem(c) {
    private val ic = iconName?.let { icon(it, 15f, Theme.TEXT) }
    val tv = label(text, 13f, 500, Theme.TEXT)
    var chosen = false
        set(v) { field = v; paint() }
    private val bg = round(0, 999f)
    private val shade = shaded(this, bg, 999f, null, ShadowSpec.css(6f, 18f, .3f))

    init {
        val l = LinearLayout(c).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16), 0, dp(16), 0) }
        ic?.let { l.addView(it, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(7) }) }
        l.addView(tv)
        addView(l, FrameLayout.LayoutParams(-2, dp(32)))
        paint()
    }

    /** The chosen one is white, unless focus is on its row: then only the focused one is. */
    internal fun paint() {
        val inRow = (parent as? ViewGroup)?.let { g -> (0 until g.childCount).any { (g.getChildAt(it) as? FItem)?.focused == true } } == true
        val white = focused || (chosen && !inRow)
        bg.setColor(if (focused) Color.WHITE else if (white) Theme.white(.97f) else if (chosen) Theme.white(.30f) else Theme.white(.12f))
        shade.set(focused)
        val fg = if (white) Color.BLACK else Theme.TEXT
        tv.setTextColor(fg)
        tv.typeface = if (chosen) Theme.bold else Theme.medium
        ic?.let { setIconColor(it, fg) }
    }

    override fun focusChanged(on: Boolean) {
        scaleOn(this, on, 1.06f)
        elevation = if (on) Theme.dp(6f) else 0f
        paint()
        (parent as? ViewGroup)?.let { g -> for (i in 0 until g.childCount) (g.getChildAt(i) as? Chip)?.takeIf { it !== this }?.paint() }
    }
}

/** `.chips.row`: items side by side, wrapping onto more lines (gap 10, the page's side padding); one focus row. */
class FlowRow(c: Context, private val gapDp: Int = 10) : ViewGroup(c), Row {
    override var mem: FItem? = null

    init {
        clipChildren = false
        clipToPadding = false
        setPadding(dp(Theme.SIDE), dp(6), dp(Theme.SIDE), dp(6))
    }

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        val maxW = MeasureSpec.getSize(wSpec) - paddingLeft - paddingRight
        val gap = dp(gapDp)
        var x = 0; var y = 0; var line = 0
        for (i in 0 until childCount) {
            val ch = getChildAt(i)
            if (ch.visibility == View.GONE) continue
            ch.measure(MeasureSpec.makeMeasureSpec(maxW, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            if (x > 0 && x + ch.measuredWidth > maxW) { x = 0; y += line + gap; line = 0 }
            x += ch.measuredWidth + gap
            line = max(line, ch.measuredHeight)
        }
        setMeasuredDimension(MeasureSpec.getSize(wSpec), y + line + paddingTop + paddingBottom)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val maxW = r - l - paddingLeft - paddingRight
        val gap = dp(gapDp)
        var x = 0; var y = 0; var line = 0
        // each line's items are centred vertically on the line
        val lines = ArrayList<MutableList<View>>()
        var cur = ArrayList<View>()
        for (i in 0 until childCount) {
            val ch = getChildAt(i)
            if (ch.visibility == View.GONE) continue
            if (x > 0 && x + ch.measuredWidth > maxW) { lines.add(cur); cur = ArrayList(); x = 0 }
            cur.add(ch)
            x += ch.measuredWidth + gap
        }
        if (cur.isNotEmpty()) lines.add(cur)
        for (ln in lines) {
            line = ln.maxOf { it.measuredHeight }
            x = 0
            for (ch in ln) {
                val top = paddingTop + y + (line - ch.measuredHeight) / 2
                ch.layout(paddingLeft + x, top, paddingLeft + x + ch.measuredWidth, top + ch.measuredHeight)
                x += ch.measuredWidth + gap
            }
            y += line + gap
        }
    }
}

/** Song rows two to a line (`.cols2.row`): one column wastes a TV's width. OK → [play] (index). */
fun twoColumns(songs: List<Res>, play: (Int) -> Unit): List<View> = songs.chunked(2).mapIndexed { k, pair ->
    RowLayout(Tv.act).apply {
        clipChildren = false
        pair.forEachIndexed { j, x ->
            val i = k * 2 + j
            val r = SongRow(Tv.act, x, i, art = true, ownRow = false).apply { onOk = { play(i) }; onHold = { Actions.itemMenu(x) } }
            addView(r, LinearLayout.LayoutParams(0, -2, 1f).apply { if (j > 0) marginStart = dp(12) })
        }
        if (pair.size == 1) addView(View(Tv.act), LinearLayout.LayoutParams(0, 1, 1f).apply { marginStart = dp(12) })
    }
}

/** A list of two-column song rows (side padding 36). */
fun songColumns(songs: List<Res>, play: (Int) -> Unit): LinearLayout = LinearLayout(Tv.act).apply {
    orientation = LinearLayout.VERTICAL
    clipChildren = false
    setPadding(dp(Theme.SIDE - 14), dp(6), dp(Theme.SIDE - 14), dp(6))
    for (r in twoColumns(songs, play)) addView(r, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(2) })
}

/**
 * Replace what a part of a screen shows ([body]) keeping focus sensible: if the focused item goes away, focus moves
 * to the first item of [body] or, when there is none, to [fallback].
 */
fun swapBody(body: ViewGroup, views: List<View?>, fallback: FItem?) {
    val had = Tv.cur?.let { FocusTree.contains(body, it) } == true
    body.removeAllViews()
    for (v in views) if (v != null) body.addView(v, LinearLayout.LayoutParams(-1, -2))
    if (had) body.post { Tv.focus(FocusTree.firstItem(body) ?: fallback) }
}

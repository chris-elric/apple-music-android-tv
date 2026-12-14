package com.megarohas.amtv

import android.animation.Animator
import android.animation.Keyframe
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.app.Activity
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.util.ArrayDeque
import kotlin.math.max

/**
 * The start screen: app-coloured tile with a breathing glow and three loading dots (alpha/scale animations only),
 * and a line under it saying what is going on underneath. Lines queue up: each stays at least a second and
 * cross-fades into the next; at most three wait their turn, so the text never lags far behind.
 */
internal class Splash(
    private val a: Activity,
    private val root: FrameLayout,
    private val res: (name: String, type: String) -> Int,
    private val onHidden: () -> Unit,
) {
    private var view: View? = null
    private var statusView: TextView? = null
    private val anims = ArrayList<Animator>()
    private val queue = ArrayDeque<String>()
    private var since = 0L
    private var fading = false
    private val pump = Runnable { pump() }
    private val timeout = Runnable { hide() }

    /** Which showing of the splash a "ready" lifts. */
    var gen = 0
        private set

    val isUp: Boolean get() = view != null

    /** The splash with what is going on underneath; also comes back for "play this" until it plays. */
    fun show(status: String) {
        gen++
        root.removeCallbacks(timeout)
        root.postDelayed(timeout, 30000)              // never stuck behind it
        if (view == null) {
            view = make().also { root.addView(it, FrameLayout.LayoutParams(-1, -1)) }
        }
        status(status)
    }

    fun status(text: String?) {
        val t = statusView ?: return
        if (text == null) return
        val last = queue.peekLast() ?: t.text.toString()
        if (text == last) return
        while (queue.size >= 3) queue.pollFirst()      // a burst: the oldest waiting line goes
        queue.add(text)
        pump()
    }

    private fun pump() {
        val t = statusView ?: return
        if (fading || queue.isEmpty()) return
        val wait = since + 1000 - SystemClock.uptimeMillis()
        if (t.text.isNotEmpty() && wait > 0) {
            root.removeCallbacks(pump)
            root.postDelayed(pump, wait)
            return
        }
        val next = queue.poll()
        fading = true
        t.animate().cancel()
        t.animate().alpha(0f).setDuration(if (t.text.isNotEmpty()) 180 else 0).withEndAction {
            t.text = next
            since = SystemClock.uptimeMillis()
            t.animate().alpha(1f).setDuration(280).withEndAction { fading = false; pump() }
        }
    }

    fun hide() {
        val v = view ?: return
        // Let the line on screen finish its second (the rest of the queue is skipped), so the last words don't
        // blink away together with the splash.
        var wait = if (statusView?.text?.isNotEmpty() == true) since + 1000 - SystemClock.uptimeMillis() else 0L
        if (fading) wait = max(wait, 300L)
        if (wait > 0) {
            queue.clear()
            root.removeCallbacks(timeout)
            root.postDelayed({ hide() }, wait)
            return
        }
        view = null
        statusView = null
        queue.clear()
        fading = false
        root.removeCallbacks(pump)
        root.removeCallbacks(timeout)
        onHidden()
        v.animate().alpha(0f).setDuration(300).withEndAction {
            for (an in anims) an.cancel()
            anims.clear()
            (v.parent as? ViewGroup)?.removeView(v)
        }
    }

    private fun loop(an: ObjectAnimator, ms: Long, delay: Long) {
        an.duration = ms
        an.startDelay = delay
        an.repeatCount = ValueAnimator.INFINITE
        an.repeatMode = ValueAnimator.REVERSE
        an.interpolator = AccelerateDecelerateInterpolator()
        an.start()
        anims.add(an)
    }

    private fun make(): View {
        val dp = a.resources.displayMetrics.density
        val f = FrameLayout(a)
        f.setBackgroundColor(Color.BLACK)

        // Liquid colour behind everything (the icon's Aurora palette): soft blobs that drift slowly.
        val blobs = arrayOf(                                 // colour, size dp, x dp, y dp, drift dp, period ms
            longArrayOf(0x99FF9A6B, 520, -210, -120, 46, 5200),
            longArrayOf(0x993D7BFF, 600, 230, 140, 54, 6100),
            longArrayOf(0x88FF5CC8, 440, 190, -170, 40, 4700),
            longArrayOf(0x77C42BD9, 560, -170, 170, 48, 5600),
        )
        val blobViews = ArrayList<View>()
        for (b in blobs) {
            val color = b[0].toInt()
            val size = b[1].toFloat()
            val bx = b[2].toFloat()
            val by = b[3].toFloat()
            val drift = b[4].toFloat()
            val g = GradientDrawable()
            g.gradientType = GradientDrawable.RADIAL_GRADIENT
            g.colors = intArrayOf(color, color and 0x33FFFFFF, 0x00000000)
            g.gradientRadius = size / 2f * dp
            val v = View(a)
            v.background = g
            v.translationX = bx * dp
            v.translationY = by * dp
            v.alpha = 0f
            f.addView(v, FrameLayout.LayoutParams((size * dp).toInt(), (size * dp).toInt(), Gravity.CENTER))
            blobViews.add(v)
            loop(
                ObjectAnimator.ofPropertyValuesHolder(
                    v,
                    PropertyValuesHolder.ofFloat(View.TRANSLATION_X, (bx - drift) * dp, (bx + drift) * dp),
                    PropertyValuesHolder.ofFloat(View.TRANSLATION_Y, (by + drift * 0.6f) * dp, (by - drift * 0.6f) * dp),
                    PropertyValuesHolder.ofFloat(View.SCALE_X, 0.94f, 1.08f),
                    PropertyValuesHolder.ofFloat(View.SCALE_Y, 0.94f, 1.08f),
                ),
                b[5], 0,
            )
        }

        val col = LinearLayout(a)
        col.orientation = LinearLayout.VERTICAL
        col.gravity = Gravity.CENTER_HORIZONTAL
        f.addView(col, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        f.clipChildren = false                              // the breathing tile may grow past its box
        col.clipChildren = false
        col.clipToPadding = false

        // The glass tile, with a band of light that sweeps across it now and then.
        val tileBox = FrameLayout(a)
        tileBox.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, 30 * dp)
            }
        }
        tileBox.clipToOutline = true
        tileBox.elevation = 18 * dp
        val tile = ImageView(a)
        val tileRes = res("splash_tile", "drawable")
        if (tileRes != 0) tile.setImageResource(tileRes)
        else tile.setImageDrawable(
            LayerDrawable(arrayOf<Drawable>(a.getDrawable(res("ic_launcher_bg", "drawable"))!!, a.getDrawable(res("ic_launcher_fg", "drawable"))!!)),
        )
        tile.scaleType = ImageView.ScaleType.CENTER_CROP
        tileBox.addView(tile, FrameLayout.LayoutParams(-1, -1))
        val shine = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0x00FFFFFF, 0x8CFFFFFF.toInt(), 0x00FFFFFF))
        val sweep = View(a)
        sweep.background = shine
        sweep.rotation = 20f
        sweep.translationX = -150 * dp
        tileBox.addView(sweep, FrameLayout.LayoutParams((46 * dp).toInt(), (230 * dp).toInt(), Gravity.CENTER))
        col.addView(tileBox, LinearLayout.LayoutParams((128 * dp).toInt(), (128 * dp).toInt()))
        val sw = ObjectAnimator.ofPropertyValuesHolder(
            sweep,
            PropertyValuesHolder.ofKeyframe(
                View.TRANSLATION_X,
                Keyframe.ofFloat(0f, -150 * dp), Keyframe.ofFloat(0.34f, 150 * dp), Keyframe.ofFloat(1f, 150 * dp),
            ),
        )
        sw.duration = 2800
        sw.startDelay = 380
        sw.repeatCount = ValueAnimator.INFINITE
        sw.repeatMode = ValueAnimator.RESTART
        sw.interpolator = AccelerateDecelerateInterpolator()
        sw.start()
        anims.add(sw)

        // A wordmark if the build has one (res/drawable/wordmark.xml), else the app's name.
        val mark = res("wordmark", "drawable")
        val titleView: View
        if (mark != 0) {
            val title = ImageView(a)
            title.setImageResource(mark)
            titleView = title
            col.addView(title, LinearLayout.LayoutParams((150 * dp).toInt(), (36 * dp).toInt()).apply { topMargin = (24 * dp).toInt() })
        } else {
            val title = TextView(a)
            title.text = a.applicationInfo.loadLabel(a.packageManager)
            title.setTextColor(Color.WHITE)
            title.textSize = 28f
            title.typeface = Typeface.create("sans-serif", Typeface.BOLD)
            titleView = title
            col.addView(title, LinearLayout.LayoutParams(-2, -2).apply { topMargin = (20 * dp).toInt() })
        }

        val dots = LinearLayout(a)
        col.addView(dots, LinearLayout.LayoutParams(-2, -2).apply { topMargin = (28 * dp).toInt() })
        for (i in 0 until 3) {
            val c = GradientDrawable()
            c.shape = GradientDrawable.OVAL
            c.setColor(if (i == 1) 0xFFC42BD9.toInt() else 0xFFFF5CC8.toInt())
            val d = View(a)
            d.background = c
            d.alpha = 0.25f
            dots.addView(d, LinearLayout.LayoutParams((9 * dp).toInt(), (9 * dp).toInt()).apply {
                leftMargin = (6 * dp).toInt(); rightMargin = (6 * dp).toInt()
            })
            loop(ObjectAnimator.ofFloat(d, View.ALPHA, 0.25f, 1f), 520, i * 170L)
        }
        val st = TextView(a)
        st.setTextColor(0xFF8A8A8E.toInt())
        st.textSize = 14f
        st.gravity = Gravity.CENTER
        st.alpha = 0f
        col.addView(st, LinearLayout.LayoutParams((420 * dp).toInt(), -2).apply { topMargin = (18 * dp).toInt() })
        statusView = st

        // Entrance: the colour fades in, the tile rises into place, then the name and the dots come up.
        val dec = DecelerateInterpolator(1.6f)
        for (v in blobViews) v.animate().alpha(1f).setDuration(1100).setInterpolator(dec).start()
        tileBox.alpha = 0f
        tileBox.scaleX = 0.86f
        tileBox.scaleY = 0.86f
        tileBox.translationY = 18 * dp
        tileBox.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f).setDuration(700).setInterpolator(dec)
            .withEndAction {
                if (!f.isAttachedToWindow) return@withEndAction       // the splash already left: no endless breath
                loop(
                    ObjectAnimator.ofPropertyValuesHolder(
                        tileBox, PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 1.03f), PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 1.03f),
                    ),
                    1700, 0,
                )
            }
            .start()
        for (v in arrayOf(titleView, dots)) {
            v.alpha = 0f
            v.translationY = 10 * dp
            v.animate().alpha(1f).translationY(0f).setStartDelay(420).setDuration(520).setInterpolator(dec).start()
        }
        return f
    }
}

package com.megarohas.amtv

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.os.SystemClock
import android.view.Choreographer
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.webkit.WebView
import kotlin.math.max
import kotlin.math.min

/**
 * Mouse pointer for the remote. Arrows move it: a press nudges, a hold glides and speeds up.
 * OK taps the page under it. Pushing past a screen edge scrolls the page instead.
 * Lives in its own window above the activity: moving it then never redraws the WebView.
 * Moves are sent as mouse hover (so hover-only controls show up), taps as a finger touch
 * (Chromium turns that into a click and brings up the keyboard on text fields).
 */
internal class Cursor(c: Context, private val target: () -> WebView?, private val onTap: () -> Unit) :
    View(c), Choreographer.FrameCallback {

    private val density = c.resources.displayMetrics.density
    private val nudge = 16 * density
    private val minSpeed = 250 * density
    private val maxSpeed = 1300 * density
    private val accel = 1500 * density
    private val wheelPx = ViewConfiguration.get(c).scaledVerticalScrollFactor
    private val arrow = Path()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG)
    private val hide = Runnable { animate().alpha(0f).duration = 400 }

    // Every hover restyles the page, and a page frame costs ~30 ms on this box: at most 10 a second.
    private val hover = Runnable { hoverNow() }
    private var hoveredAt = 0L
    private var hoverQueued = false

    private var x = -1f
    private var y = -1f
    private var hx = 0                  // direction being held, -1/0/1
    private var hy = 0
    private var heldSince = 0L
    private var lastFrame = 0L
    private var tappedAt = 0L
    private var framing = false
    private var okDown = false

    init {
        val s = 1.4f * density
        arrow.moveTo(0f, 0f)
        arrow.lineTo(0f, 17 * s)
        arrow.lineTo(4.5f * s, 13 * s)
        arrow.lineTo(7.5f * s, 20 * s)
        arrow.lineTo(10.5f * s, 18.8f * s)
        arrow.lineTo(7.6f * s, 12 * s)
        arrow.lineTo(13 * s, 12 * s)
        arrow.close()
        fill.color = Color.WHITE
        edge.color = Color.BLACK
        edge.style = Paint.Style.STROKE
        edge.strokeWidth = 1.5f * density
        edge.strokeJoin = Paint.Join.ROUND
        ring.color = Color.WHITE
        ring.style = Paint.Style.STROKE
        ring.strokeWidth = 3 * density
    }

    fun onKey(e: KeyEvent): Boolean {
        val k = e.keyCode
        val down = e.action == KeyEvent.ACTION_DOWN
        show()
        if (isOk(k)) {
            // Tap on release, and only for a press that started here: the OK that launched
            // the app from the launcher must not click whatever sits in the middle.
            if (down) okDown = true
            else if (okDown) { okDown = false; tap() }
            return true
        }
        val dx = if (k == KeyEvent.KEYCODE_DPAD_LEFT) -1 else if (k == KeyEvent.KEYCODE_DPAD_RIGHT) 1 else 0
        val dy = if (k == KeyEvent.KEYCODE_DPAD_UP) -1 else if (k == KeyEvent.KEYCODE_DPAD_DOWN) 1 else 0
        if (down) {
            if (e.repeatCount == 0) {
                hx = dx
                hy = dy
                heldSince = e.eventTime
                move(dx * nudge, dy * nudge, true)
                if (!framing) {
                    framing = true
                    lastFrame = 0
                    Choreographer.getInstance().postFrameCallback(this)
                }
            }
        } else if (dx == hx && dy == hy) {
            hx = 0
            hy = 0
        }
        return true
    }

    fun show() {
        removeCallbacks(hide)
        animate().cancel()
        alpha = 1f
        postDelayed(hide, HIDE_AFTER_MS)
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (hx == 0 && hy == 0) { framing = false; return }
        val now = frameTimeNanos / 1_000_000          // uptimeMillis timebase, same as key events
        val dt = if (lastFrame == 0L) 0f else min(50L, now - lastFrame) / 1000f
        lastFrame = now
        val held = now - heldSince
        if (held > GLIDE_AFTER_MS) {
            val speed = min(maxSpeed, minSpeed + accel * (held - GLIDE_AFTER_MS) / 1000f)
            move(hx * speed * dt, hy * speed * dt, false)
        }
        Choreographer.getInstance().postFrameCallback(this)
    }

    private fun move(dx: Float, dy: Float, nudged: Boolean) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w == 0f) return
        val nx = x + dx
        val ny = y + dy
        x = max(0f, min(w - 1, nx))
        y = max(0f, min(h - 1, ny))
        val ox = nx - x
        val oy = ny - y
        val v = target()
        if (v != null) {
            if (ox != 0f || oy != 0f) {
                // Past the edge: scroll. Aim at the middle of the column/row the pointer is in,
                // not at the edge itself, where a fixed header or sidebar wouldn't scroll.
                val k = if (nudged) 6f else 1.5f
                if (oy != 0f) wheel(v, x, h / 2, 0f, -oy * k / wheelPx)
                if (ox != 0f) wheel(v, w / 2, y, ox * k / wheelPx, 0f)
            }
            hoverLater()
        }
        invalidate()
    }

    private fun hoverLater() {
        if (hoverQueued) return
        val wait = hoveredAt + HOVER_EVERY_MS - SystemClock.uptimeMillis()
        if (wait <= 0) { hoverNow(); return }
        hoverQueued = true
        postDelayed(hover, wait)
    }

    private fun hoverNow() {
        hoverQueued = false
        hoveredAt = SystemClock.uptimeMillis()
        target()?.let { send(it, mouse(MotionEvent.ACTION_HOVER_MOVE, x, y, 0f, 0f), false) }
    }

    private fun wheel(v: WebView, px: Float, py: Float, hscroll: Float, vscroll: Float) {
        send(v, mouse(MotionEvent.ACTION_SCROLL, px, py, hscroll, vscroll), false)
    }

    private fun tap() {
        val v = target() ?: return
        val t = SystemClock.uptimeMillis()
        send(v, finger(t, t, MotionEvent.ACTION_DOWN), true)
        postDelayed({ send(v, finger(t, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP), true) }, 40)
        tappedAt = t
        postInvalidateOnAnimation()
        onTap()
    }

    private fun mouse(action: Int, px: Float, py: Float, hscroll: Float, vscroll: Float): MotionEvent {
        val t = SystemClock.uptimeMillis()
        val pp = arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_MOUSE })
        val pc = arrayOf(MotionEvent.PointerCoords().apply {
            x = px
            y = py
            setAxisValue(MotionEvent.AXIS_HSCROLL, hscroll)
            setAxisValue(MotionEvent.AXIS_VSCROLL, vscroll)
        })
        return MotionEvent.obtain(t, t, action, 1, pp, pc, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_MOUSE, 0)
    }

    private fun finger(downTime: Long, time: Long, action: Int): MotionEvent {
        val pp = arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_FINGER })
        val cx = x
        val cy = y
        val pc = arrayOf(MotionEvent.PointerCoords().apply { x = cx; y = cy; pressure = 1f; size = 1f })
        return MotionEvent.obtain(downTime, time, action, 1, pp, pc, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        if (x < 0) { x = w / 2f; y = h / 2f }
        x = min(x, w - 1f)
        y = min(y, h - 1f)
    }

    override fun onDraw(canvas: Canvas) {
        val since = SystemClock.uptimeMillis() - tappedAt
        if (since < PULSE_MS) {
            val f = since / PULSE_MS.toFloat()
            ring.alpha = (255 * (1 - f)).toInt()
            canvas.drawCircle(x, y, (8 + 22 * f) * density, ring)
            postInvalidateOnAnimation()
        }
        canvas.save()
        canvas.translate(x, y)
        canvas.drawPath(arrow, fill)
        canvas.drawPath(arrow, edge)
        canvas.restore()
    }

    companion object {
        private const val GLIDE_AFTER_MS = 180L
        private const val HIDE_AFTER_MS = 4000L
        private const val PULSE_MS = 250L
        private const val HOVER_EVERY_MS = 100L

        private fun isOk(k: Int) = k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER ||
            k == KeyEvent.KEYCODE_NUMPAD_ENTER || k == KeyEvent.KEYCODE_BUTTON_A

        fun handles(key: Int): Boolean = when (key) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> true
            else -> isOk(key)
        }

        private fun send(v: WebView, e: MotionEvent, touch: Boolean) {
            if (touch) v.dispatchTouchEvent(e) else v.dispatchGenericMotionEvent(e)
            e.recycle()
        }
    }
}

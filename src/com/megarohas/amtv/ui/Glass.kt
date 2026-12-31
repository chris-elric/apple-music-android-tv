package com.megarohas.amtv.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.ViewTreeObserver
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Frosted glass, as the previous app had it (`backdrop-filter: blur(…) saturate(…)` in its page): what is really
 * behind each glass surface — the colour backdrop, covers, photos, rows, the lyrics — blurred and saturated, under
 * the surface's own translucent fill, border and top highlight.
 *
 * How: the whole interface is drawn small (¼ of the screen) with every glass surface left out (a surface never
 * shows itself), then blurred off the main thread at two strengths (the page used 18–40 px; light ≈ 20, heavy ≈ 38)
 * and each surface draws its own part of it. The picture is redone after the screen draws something new (at most
 * five times a second); a picture identical to the last one changes nothing.
 */
object Glass {
    private const val S = 4
    private const val MIN_GAP = 200L
    /** The two strengths, in CSS px: a surface takes the one nearest its own blur. */
    const val LIGHT_CSS = 20f
    const val HEAVY_CSS = 38f
    /** The clear glass over a cover (the player's controls): what is behind stays recognisable. */
    const val CLEAR_CSS = 8.5f
    /** How much of each glass fill and tint is kept (1 = as designed; lower = more see-through). */
    var clear = .8f                                             // a little more see-through than designed, as asked
        set(v) { field = v; eachHost { h -> (h.background as? GlassDrawable)?.reclear(); h.invalidate() } }
    fun clearer(c: Int): Int { if (clear >= 1f) return c; val a = ((c ushr 24) * clear).roundToInt().coerceIn(0, 255); return (c and 0xFFFFFF) or (a shl 24) }
    /** The page's blur(N px) as it is (checked on an emulator against Chrome drawing the same CSS). */
    const val STRENGTH = 1f

    @Volatile var light: Bitmap? = null
        private set
    @Volatile var heavy: Bitmap? = null
        private set
    /** True while the interface is being drawn for the picture: glass surfaces draw nothing then. */
    var capturing = false
        private set
    private val hosts = WeakList<View>()
    /** Surfaces over the content (tab bar, player controls, menus): they show the live picture. */
    val floats = WeakList<View>()
    /** Big photos behind buttons (an artist's hero): part of the scene the other surfaces show. */
    val scenes = WeakList<View>()
    fun allHosts(): List<View> = hosts.all()
    inline fun eachHost(f: (View) -> Unit) = hostList.each(f)
    @PublishedApi internal val hostList get() = hosts
    fun scene(v: View) { scenes.add(v); if (Gpu.ok) v.invalidate() }

    /**
     * What the glass shows where a protected video plays: its frames can't be read (a secure surface), so its own
     * picture (the video's artwork) stands in for it under the tab bar and the controls.
     */
    var underlay: Bitmap? = null
        set(v) { field = v; underlayGen++; if (Tv.built) Tv.root.invalidate() }
    var underlayGen = 0
        private set
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "glass").apply { priority = Thread.MIN_PRIORITY + 1 } }

    /** The playing music video's colour (from its artwork): what the glass over it is tinted with. */
    var videoTint = 0

    /** Kept for screens that set it (not needed any more: the real views are drawn). */
    var extra: ((Canvas) -> Unit)? = null

    private var raw: Bitmap? = null
    private var rawCv: Canvas? = null
    private var lastPx: IntArray? = null
    private var busy = false
    private var again = false
    private var pending = false
    private var lastAt = 0L
    /** Draw passes caused by this object itself (showing a new picture), which must not ask for another. */
    private var ownFrames = 0
    private var attachedTo: View? = null

    fun register(v: View) {
        hosts.add(v)
        attach()
    }

    private fun attach() {
        if (!Tv.built) return
        val r = Tv.root
        if (attachedTo === r) return
        attachedTo = r
        if (Gpu.ok) {
            // Android 12+: the live picture (below); nothing to capture on the main thread
            r.viewTreeObserver.addOnPreDrawListener { Gpu.frame(r, emptyList()); true }
            return
        }
        r.viewTreeObserver.addOnDrawListener(ViewTreeObserver.OnDrawListener {
            if (ownFrames > 0) ownFrames-- else refresh()
        })
    }

    /** Something changed on screen: a new picture soon (the live picture of Android 12+ needs no asking). */
    fun refresh() {
        if (Gpu.ok || pending) return
        pending = true
        val wait = max(16L, MIN_GAP - (SystemClock.uptimeMillis() - lastAt))
        main.postDelayed({ pending = false; capture() }, wait)
    }

    private fun capture() {
        if (!Tv.built) return
        if (busy) { again = true; return }
        val root = Tv.root
        if (root.width <= 0 || root.height <= 0 || !root.isAttachedToWindow) return
        lastAt = SystemClock.uptimeMillis()
        val w = max(2, root.width / S); val h = max(2, root.height / S)
        var b = raw
        if (b == null || b.width != w || b.height != h) {
            b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); raw = b; rawCv = Canvas(b)
        }
        val cv = rawCv!!
        cv.drawColor(Theme.BASE)
        val hidden = ArrayList<Pair<View, Float>>()
        // glass surfaces never show themselves; moving covers (TextureView) can't be drawn this way at all
        for (v in hosts.all() + MotionView.all()) if (v.isAttachedToWindow && v.alpha > 0f) { hidden.add(v to v.alpha); v.alpha = 0f }
        capturing = true
        cv.save()
        cv.scale(1f / S, 1f / S)
        try { root.draw(cv) } catch (e: Throwable) {}
        cv.restore()
        capturing = false
        for ((v, a) in hidden) v.alpha = a
        if (hidden.isNotEmpty()) ownFrames = 1
        val px = IntArray(w * h)
        b.getPixels(px, 0, w, 0, 0, w, h)
        val prev = lastPx
        if (prev != null && prev.contentEquals(px) && light != null) return
        lastPx = px
        busy = true
        val dens = Theme.density
        worker.execute {
            val l = blurred(px, w, h, LIGHT_CSS * STRENGTH * dens / S)
            val hv = blurred(px, w, h, HEAVY_CSS * STRENGTH * dens / S)
            main.post {
                busy = false
                light = l; heavy = hv
                ownFrames = 1
                for (v in hosts.all()) if (v.isAttachedToWindow) v.invalidate()
                if (again) { again = false; refresh() }
            }
        }
    }

    /** [src] blurred by a gaussian of [sigma] px (its own size; call off the main thread for big ones). */
    fun gaussian(src: Bitmap, sigma: Float): Bitmap {
        val w = src.width; val h = src.height
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)
        return blurred(px, w, h, sigma)
    }

    /** A gaussian of [sigma] px, as three box passes each way. */
    private fun blurred(src: IntArray, w: Int, h: Int, sigma: Float): Bitmap {
        val r = max(1, ((sqrt(4f * sigma * sigma + 1f) - 1f) / 2f).roundToInt())
        val a = src.copyOf(); val t = IntArray(w * h)
        repeat(3) { box(a, t, w, h, r, true); box(t, a, w, h, r, false) }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(a, 0, w, 0, 0, w, h)
        return out
    }

    private fun box(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int, horizontal: Boolean) {
        val n = if (horizontal) w else h
        val lines = if (horizontal) h else w
        val div = 2 * r + 1
        for (l in 0 until lines) {
            var a = 0; var rr = 0; var g = 0; var bb = 0
            fun at(i: Int): Int { val k = min(n - 1, max(0, i)); return if (horizontal) src[l * w + k] else src[k * w + l] }
            for (i in -r..r) { val c = at(i); a += c ushr 24; rr += (c shr 16) and 255; g += (c shr 8) and 255; bb += c and 255 }
            for (i in 0 until n) {
                val idx = if (horizontal) l * w + i else i * w + l
                dst[idx] = ((a / div) shl 24) or ((rr / div) shl 16) or ((g / div) shl 8) or (bb / div)
                val out = at(i - r); val inn = at(i + r + 1)
                a += (inn ushr 24) - (out ushr 24)
                rr += ((inn shr 16) and 255) - ((out shr 16) and 255)
                g += ((inn shr 8) and 255) - ((out shr 8) and 255)
                bb += (inn and 255) - (out and 255)
            }
        }
    }

    private val loc = IntArray(2)

    /** The part of the picture behind [host] (drawn [wPx]×[hPx], scaled about its pivot), in picture px. */
    internal fun srcFor(snap: Bitmap, host: View, out: RectF, wPx: Int, hPx: Int): Boolean {
        host.getLocationInWindow(loc)
        val sx = host.scaleX; val sy = host.scaleY
        val x0 = loc[0].toFloat(); val y0 = loc[1].toFloat()
        out.set(x0 / S, y0 / S, min(snap.width.toFloat(), (x0 + wPx * sx) / S), min(snap.height.toFloat(), (y0 + hPx * sy) / S))
        return out.width() > 0 && out.height() > 0
    }
}

/**
 * The live glass of Android 12+, the way the page's backdrop-filter worked: every frame, the interface minus the
 * glass surfaces is recorded into a RenderNode (half size) — by reference, so a moving cover, an artist's motion
 * portrait or the colour field keep moving inside it without being redrawn — and two nodes show it blurred on the
 * GPU (light ≈ 20 CSS px, heavy ≈ 38). Each surface draws the blurred node through its own shape, placed where it
 * sits on screen. Nothing is drawn on the main thread's CPU and nothing waits: what is behind the glass is what
 * is on screen in the same frame.
 *
 * The glass surfaces (and everything inside them) are left out of the recording: a surface that showed itself
 * would make a loop.
 */
internal object Gpu {
    /** Off after a crash in drawing (CrashLog): the glass falls back to the picture taken on the CPU. */
    @Volatile var enabled = true
    val ok: Boolean get() = enabled && android.os.Build.VERSION.SDK_INT >= 31
    /** True while a picture is being recorded: a surface reached then draws no picture of that kind (never a loop). */
    var recording = false
        private set
    var recordingScene = false
        private set
    const val K = 6f                                            // the picture at a sixth: blurred this much, no loss
    private const val MIN_GAP = 50L                             // the live picture at most 20 times a second
    private var lastRec = 0L
    private var trailing = false
    private val vis = Rect()

    /**
     * Two pictures. The scene — the colour backdrop and the big photos registered as scene (an artist's hero) — is
     * what lies behind buttons, tiles and chips: it is recorded again only when it changes, and those surfaces never
     * make anything else be drawn twice. The live picture — everything on screen but the floating surfaces — is
     * only for what floats over the content (the tab bar, the player's controls, menus, sheets), and only the area
     * around them is recorded.
     */
    var content: android.graphics.RenderNode? = null
        private set
    var light: android.graphics.RenderNode? = null
        private set
    var lightSat: android.graphics.RenderNode? = null
        private set
    var heavy: android.graphics.RenderNode? = null
        private set
    var clear: android.graphics.RenderNode? = null
        private set
    private var scene: android.graphics.RenderNode? = null
    var sceneLight: android.graphics.RenderNode? = null
        private set
    var sceneLightSat: android.graphics.RenderNode? = null
        private set
    var sceneHeavy: android.graphics.RenderNode? = null
        private set
    private var w = 0; private var h = 0
    private val inside = HashSet<View>()
    /** The floating surfaces and videos on shown screens when the live picture was last taken. */
    private val recorded = HashSet<View>()
    private var liveFull = false
    private val zOrder = Comparator<View> { a, b -> a.z.compareTo(b.z) }
    private var logged = 0
    /** Surfaces drawn without their picture (drawn again right after), failed recordings: for the statistics. */
    var missed = 0
    @Volatile var liveCount = 0
    /** For the statistics: how long ago the live picture was taken, and whether a video surface lies under it. */
    /** Test bench: the live picture taken again now / the blur nodes made again. */
    fun debugForce() { lastRec = 0; stillUntil = 0; if (Tv.built) Tv.root.invalidate() }
    fun debugRebuild() { w = 0; h = 0; light = null; if (Tv.built) Tv.root.invalidate() }
    fun liveAge(): Long = if (lastRec == 0L) -1 else android.os.SystemClock.uptimeMillis() - lastRec
    var failed = 0
    var lastError = ""
    var drawLog = 0
    private var sceneSig = 0L
    private var sceneShape = 0L
    private var lastScene = 0L
    private var sceneLive = false
    private val sm = android.graphics.Matrix()
    private val mv = FloatArray(9)

    /** A blurred copy of [src], saturated on the GPU too ([sat] 1: as it is) — no layer per surface. */
    private fun blurNode(name: String, css: Float, sat: Float, src: android.graphics.RenderNode): android.graphics.RenderNode {
        val n = android.graphics.RenderNode(name)
        val sigma = css * Theme.density * Glass.STRENGTH / K
        val r = max(.5f, (sigma - .5f) / .57735f)
        var fx = android.graphics.RenderEffect.createBlurEffect(r, r, android.graphics.Shader.TileMode.CLAMP)
        if (sat != 1f) fx = android.graphics.RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(sat) }), fx)
        n.setRenderEffect(fx)
        n.setPosition(0, 0, w, h)
        val rc = n.beginRecording(); rc.drawRenderNode(src); n.endRecording()
        blurSrc[n] = src
        return n
    }

    private val blurSrc = java.util.IdentityHashMap<android.graphics.RenderNode, android.graphics.RenderNode>()

    /**
     * A picture nothing on screen draws for a while (all the glass was plain over a music video) has its drawing
     * thrown away by the system's renderer; drawn again later it shows nothing — the glass looked switched off after
     * every video, and now and then out of nowhere. Every frame: any of them that lost its drawing records it again.
     */
    private fun keepDrawings() {
        for (n in arrayOf(light, lightSat, heavy, clear, sceneLight, sceneLightSat, sceneHeavy)) {
            if (n == null || n.hasDisplayList()) continue
            val src = blurSrc[n] ?: continue
            val rc = n.beginRecording(); rc.drawRenderNode(src); n.endRecording()
            lostDrawings++
        }
        if (Refraction.on) Glass.floats.each { v -> if (glassOf(v)?.lensLost == true && v.isAttachedToWindow) v.invalidate() }
        if (content?.hasDisplayList() == false && liveFull) { liveFull = false; lostDrawings++ }
        if (scene?.hasDisplayList() == false) { sceneSig = -1; lostDrawings++ }
    }
    @Volatile var lostDrawings = 0

    internal fun glassOf(v: View): GlassDrawable? { val bg = v.background; return ((bg as? ShadeDrawable)?.inner ?: bg) as? GlassDrawable }

    private var perfN = 0; private var perfSum = 0L; private var perfMax = 0L; private var perfAt = 0L
    /** Developer builds: how long the picture takes on the main thread (the bench logs it every 3 s). */
    var perfLog = false

    fun frame(root: View, hosts: List<View>) {
        val t0 = System.nanoTime()
        try { frame0(root) } finally {
            Perf.glassNs += System.nanoTime() - t0; Perf.glassN++
            if (perfLog) {
                val d = System.nanoTime() - t0
                perfN++; perfSum += d; perfMax = max(perfMax, d)
                val now = android.os.SystemClock.uptimeMillis()
                if (now - perfAt > 3000) {
                    android.util.Log.i("amtv.glass", "frame avg %.2f ms max %.2f ms n=%d".format(perfSum / 1e6 / max(1, perfN), perfMax / 1e6, perfN))
                    perfN = 0; perfSum = 0; perfMax = 0; perfAt = now
                }
            }
        }
    }

    private fun nodes(root: View) {
        val cw = (root.width / K).toInt().coerceAtLeast(2); val ch = (root.height / K).toInt().coerceAtLeast(2)
        if (cw == w && ch == h && light != null) return
        w = cw; h = ch
        // Each picture is drawn once into a small texture of its own (a sixth of the screen), and the three blurs read
        // that texture: before, each blur played the whole recorded interface again — three times the work for the
        // GPU every time the picture changed.
        val c = content ?: android.graphics.RenderNode("glass").also { content = it; it.setUseCompositingLayer(true, null) }
        c.setPosition(0, 0, w, h)
        val sc = scene ?: android.graphics.RenderNode("glassScene").also { scene = it; it.setUseCompositingLayer(true, null) }
        sc.setPosition(0, 0, w, h)
        blurSrc.clear()
        light = blurNode("glassLight", Glass.LIGHT_CSS, 1f, c)
        lightSat = blurNode("glassLightSat", Glass.LIGHT_CSS, 1.6f, c)
        heavy = blurNode("glassHeavy", Glass.HEAVY_CSS, 1.65f, c)
        clear = blurNode("glassClear", Glass.CLEAR_CSS, 1.5f, c)
        sceneLight = blurNode("sceneLight", Glass.LIGHT_CSS, 1f, sc)
        sceneLightSat = blurNode("sceneLightSat", Glass.LIGHT_CSS, 1.6f, sc)
        sceneHeavy = blurNode("sceneHeavy", Glass.HEAVY_CSS, 1.65f, sc)
        sceneSig = -1
        Glass.eachHost { v -> if (v.isAttachedToWindow) v.invalidate() }   // their drawings point at the new nodes
    }

    private fun frame0(root: View) {
        if (root.width <= 0) return
        nodes(root)
        keepDrawings()
        Tv.checkCovered()
        // 1. the scene, again only when something in it changed (colour, a photo, where a photo is)
        val scenes = Glass.scenes.all().filter { it.isAttachedToWindow && it.isShown && it.alpha > 0f }
        sceneLive = scenes.isNotEmpty()
        // while a screen moves in, the backdrop's colour change waits (it would redraw every moving row each frame);
        // a photo arriving or moving does not
        val shape = sceneSignature(scenes)
        val sig = shape * 31 + Tv.backdropGen
        // (while a screen moves in, the colour follows at most every 90 ms: buttons and tiles take it with the backdrop)
        val now0 = android.os.SystemClock.uptimeMillis()
        if (shape != sceneShape || (sig != sceneSig && (!Tv.moving || now0 - lastScene > 90))) { sceneSig = sig; sceneShape = shape; lastScene = now0; recordScene(scenes) }
        // over a photo, a surface that moved (the page scrolled) shows its new part of it; over the colour backdrop
        // (a soft gradient) the part it already shows is right enough and nothing is redrawn while moving
        if (sceneLive && !Tv.moving) Glass.eachHost { v ->
            val g = glassOf(v)
            // only surfaces drawn since the screen came up (the others are on hidden screens)
            if (g != null && !g.floating && g.drawGen == showGen && v.isAttachedToWindow && g.movedSinceDrawn()) v.invalidate()
        }
        // 2. the live picture, for floating surfaces on screen
        // The picture holds whole groups by reference: their drawing is read when the screen is drawn, not when the
        // picture was taken. A floating surface (or a video) put into such a group after the picture was taken
        // would be drawn inside the picture it shows — a loop that overflowed the drawing thread (the RenderThread
        // crash in prepareTree). So a new one forces a new picture in this very frame, before anything is drawn,
        // and with no floating surface on screen the picture is emptied.
        val shown = HashSet<View>()
        Glass.floats.each { v -> if (v.isAttachedToWindow && v.isShown) shown.add(v) }
        for (m in MotionView.all()) if (m.isAttachedToWindow && m.isShown) shown.add(m)
        val fresh = shown.any { it !in recorded }
        // (a surface faded out whole — the tab bar over Now Playing — shows nothing: it asks for no picture)
        val live = Glass.floats.all().filter { it.isAttachedToWindow && it.isShown && !fadedOut(it) && it.getGlobalVisibleRect(vis) }
        liveCount = live.size
        if (live.isEmpty()) {
            if (liveFull || fresh) { content?.discardDisplayList(); liveFull = false; recorded.clear(); recorded.addAll(shown) }
            return
        }
        need.clear()
        // a picture is only taken when it is due, never because a surface moves: the last one is drawn where the
        // surface now is, and it reaches further than the surface (3 sigma), so a slide of a few px stays inside it
        var uncovered = false
        for (v in live) {
            val g = glassOf(v)
            gm.reset(); v.transformMatrixToGlobal(gm)
            val r = RectF(0f, 0f, v.width.toFloat(), v.height.toFloat()); gm.mapRect(r)
            val reach = 3f * (g?.blurCss ?: Glass.HEAVY_CSS) * Theme.density
            if (g?.movedSinceDrawn() == true) {
                v.invalidate()
                near.set(r); near.inset(-reach * .6f, -reach * .6f)
                if (!near.intersect(0f, 0f, root.width.toFloat(), root.height.toFloat()) || taken.none { it.contains(near) }) uncovered = true
            }
            r.inset(-reach, -reach); need.add(r)
        }
        val now = android.os.SystemClock.uptimeMillis()
        // while a screen moves in, a new picture at most every 120 ms (only the area around the bar: light work)
        val gap = if (Tv.moving) 120L else MIN_GAP
        val due = max(lastRec + gap, stillUntil)
        if (liveFull && !uncovered && !fresh && now < due) {
            // not yet: one more picture once the gap is over, so the last change is never left out
            if (!trailing) { trailing = true; root.postOnAnimationDelayed({ trailing = false; root.invalidate() }, due - now) }
            return
        }
        lastRec = now
        taken.clear(); for (r in need) taken.add(RectF(r))
        recorded.clear(); recorded.addAll(shown); liveFull = true
        // groups to walk into: those holding a floating surface (it is left out) or a moving cover. Every floating
        // surface on a shown screen counts, also one scrolled off or faded out: a group drawn whole would bring in
        // its drawing, which points at this very picture — a loop that overflowed the drawing thread's stack.
        inside.clear()
        Glass.floats.each { v -> if (v.isAttachedToWindow && v.isShown) { var p = v.parent; while (p is View) { inside.add(p); if (p === root) break; p = p.parent } } }
        // groups holding a video surface are gone into too, so the surface itself can be left out (below)
        for (m in MotionView.all()) if (m.isAttachedToWindow && m.isShown) {
            var p = m.parent
            while (p is View) { inside.add(p); if (p === root) break; p = p.parent }
        }
        val c = content!!
        val rc = c.beginRecording(w, h)
        try {
            rc.scale(1f / K, 1f / K)
            rc.drawColor(Theme.BASE)
            drawUnderlay(rc, root)
            // nothing outside what the surfaces can show is painted
            area.setEmpty(); for (r in need) area.union(r)
            rc.clipRect(area)
            recording = true
            depth = 0
            walk(root, rc, true)
        } catch (e: Throwable) {
            failed++; lastError = (e.javaClass.simpleName + ": " + (e.message ?: "")).take(70)
            if (logged++ < 5) android.util.Log.w("amtv.glass", "record failed", e)
        } finally {
            recording = false
            c.endRecording()
        }
    }

    /** What the last picture covers, a surface and its near surroundings, and all the surfaces' area together. */
    private val taken = ArrayList<RectF>()
    private val near = RectF()
    private val area = RectF()
    private var stillUntil = 0L

    /** The picture stands still for [ms] (the player's controls sliding in or out over it); 0 lets it go on. */
    fun still(ms: Long) { stillUntil = if (ms > 0) android.os.SystemClock.uptimeMillis() + ms else 0L }

    /** [v] or a parent of it at alpha 0. */
    private fun fadedOut(v: View): Boolean {
        var p: View? = v
        while (p != null) { if (p.alpha <= 0f) return true; p = p.parent as? View }
        return false
    }

    private val underP = Paint(Paint.FILTER_BITMAP_FLAG)
    private val underR = Rect()
    private fun drawUnderlay(rc: Canvas, root: View) {
        val u = Glass.underlay ?: return
        if (Tv.backdropShown) return
        underR.set(0, 0, root.width, root.height)
        rc.drawBitmap(u, null, underR, underP)
    }

    /** Cheap: where each scene view is, its fade, and what it shows (an image changing changes it). */
    private fun sceneSignature(scenes: List<View>): Long {
        var s = scenes.size.toLong() * 31 + Glass.underlayGen + (if (Tv.backdropShown) 1 else 0)
        for (v in scenes) {
            sm.reset(); v.transformMatrixToGlobal(sm); sm.getValues(mv)
            for (f in mv) s = s * 31 + f.toBits()
            s = s * 31 + v.alpha.toBits() + v.width * 7 + v.height
            s = s * 31 + contentId(v)
        }
        return s
    }

    private fun contentId(v: View, depth: Int = 0): Int {
        var id = System.identityHashCode((v as? android.widget.ImageView)?.drawable) + v.visibility + v.alpha.toBits() +
            ((v as? MotionView)?.let { it.glassColor + it.glassStamp * 131 } ?: 0)
        if (v is android.view.ViewGroup && depth < 3) for (i in 0 until v.childCount) id = id * 17 + contentId(v.getChildAt(i), depth + 1)
        return id
    }

    private fun recordScene(scenes: List<View>) {
        val sc = scene ?: return
        val rc = sc.beginRecording(w, h)
        wereInScene.clear(); wereInScene.addAll(sceneVideos); sceneVideos.clear()
        try {
            recordingScene = true
            rc.scale(1f / K, 1f / K)
            rc.drawColor(Theme.BASE)
            drawUnderlay(rc, Tv.root)
            Tv.drawBackdrop(rc)
            for (v in scenes) {
                val save = rc.save()
                sm.reset(); v.transformMatrixToGlobal(sm)
                rc.concat(sm)
                if (v.alpha < 1f) rc.saveLayerAlpha(0f, 0f, v.width.toFloat(), v.height.toFloat(), (v.alpha * 255).toInt())
                val mask = v as? GlassMask
                if (mask != null) rc.saveLayer(0f, 0f, v.width.toFloat(), v.height.toFloat(), null)
                drawTree(v, rc)
                mask?.glassMask(rc, v.width, v.height)
                rc.restoreToCount(save)
            }
        } catch (e: Throwable) {
            failed++; lastError = (e.javaClass.simpleName + ": " + (e.message ?: "")).take(70)
            if (logged++ < 5) android.util.Log.w("amtv.glass", "scene failed", e)
        } finally {
            recordingScene = false
            sc.endRecording()
        }
    }

    /** Counts screens shown: a surface drawn since the last one is on the screen up now. */
    var showGen = 0

    /** [v] and what it holds, drawn into a picture, except video surfaces and glass surfaces (see walk). */
    private fun drawTree(v: View, rc: Canvas) {
        if (v is MotionView) {
            // its node is shared with the live picture: whole from now on, and the live picture taken again
            if (recordingScene && sceneVideos.add(v) && v !in wereInScene) liveFull = false
            drawLive(v, rc, null); return
        }
        if (v is android.view.TextureView || glassOf(v) != null) return
        if (v !is android.view.ViewGroup || !holdsVideo(v)) { v.draw(rc); return }
        v.background?.draw(rc)
        for (i in 0 until v.childCount) {
            val k = v.getChildAt(i)
            if (k.visibility != View.VISIBLE || k.alpha <= 0f) continue
            val save = rc.save()
            rc.translate((k.left - v.scrollX).toFloat(), (k.top - v.scrollY).toFloat())
            if (!k.matrix.isIdentity) rc.concat(k.matrix)
            if (k.alpha < 1f) rc.saveLayerAlpha(0f, 0f, k.width.toFloat(), k.height.toFloat(), (k.alpha * 255).toInt())
            drawTree(k, rc)
            rc.restoreToCount(save)
        }
    }

    private val frameP = Paint(Paint.FILTER_BITMAP_FLAG)
    private val frameR = RectF()
    /**
     * Over a moving cover or artist video the glass shows the clip itself, live: a tiny copy of its frame taken off
     * the main thread (MotionView.wantGlass); before the first copy, the clip's own colour.
     * (Its fade is already applied by the walk around it.)
     */
    private val frameSrc = Rect()

    /**
     * A moving cover or artist video under glass: the video itself put in the picture (Android 12+: its texture
     * layer drawn by the GPU, the way BlurView blurs a TextureView) — the glass shows the very frame on screen, every
     * frame, with nothing copied. It goes through its own node first, at half size with a light blur, and only then
     * down to the picture's sixth: a moving picture shrunk six times at once shimmered as its pixels crossed the
     * grid. Without a texture layer yet, or before Android 12, the small copy as before.
     */
    private val vNodes = java.util.WeakHashMap<MotionView, android.graphics.RenderNode>()
    /** Videos in the scene picture now, and in the one before. */
    private val sceneVideos = HashSet<View>()
    private val wereInScene = HashSet<View>()
    private val crop = Rect()
    private val cropR = RectF()
    private val cropM = android.graphics.Matrix()

    /**
     * The part of [v] (placed on screen by [at]) that the floating surfaces can show, in its own pixels, on a fixed
     * grid (so the small copy never shimmers when the part changes); null: all of it. Copying the whole cover for a
     * panel that touches only its edge was wasted work.
     */
    private fun videoPart(v: View, at: android.graphics.Matrix): Rect? {
        if (v in sceneVideos || !at.invert(cropM)) return null
        crop.setEmpty()
        for (r in need) {
            cropM.mapRect(cropR, r)
            if (cropR.intersect(0f, 0f, v.width.toFloat(), v.height.toFloat()))
                crop.union(cropR.left.toInt(), cropR.top.toInt(), cropR.right.toInt() + 1, cropR.bottom.toInt() + 1)
        }
        if (crop.isEmpty) return null
        crop.set(crop.left / 24 * 24, crop.top / 24 * 24, min(v.width, (crop.right + 23) / 24 * 24), min(v.height, (crop.bottom + 23) / 24 * 24))
        return crop
    }

    private fun drawLive(v: MotionView, rc: Canvas, part: Rect?) {
        if (android.os.Build.VERSION.SDK_INT < 31 || !v.isAvailable || !v.liveOk || rc !is android.graphics.RecordingCanvas || v.width <= 0 || v.height <= 0) { drawFrame(v, rc); return }
        try {
            val n = vNodes.getOrPut(v) { android.graphics.RenderNode("glassVideo").apply { setRenderEffect(android.graphics.RenderEffect.createBlurEffect(2f, 2f, android.graphics.Shader.TileMode.CLAMP)) } }
            val x = part?.left ?: 0; val y = part?.top ?: 0
            val hw = max(1, (part?.width() ?: v.width) / 2); val hh = max(1, (part?.height() ?: v.height) / 2)
            n.setPosition(0, 0, hw, hh)
            val c2 = n.beginRecording(hw, hh)
            try { c2.scale(.5f, .5f); c2.translate(-x.toFloat(), -y.toFloat()); v.draw(c2) } finally { n.endRecording() }
            rc.save(); rc.translate(x.toFloat(), y.toFloat()); rc.scale(2f, 2f); rc.drawRenderNode(n); rc.restore()
            liveVideo++
        } catch (e: Throwable) {
            v.liveOk = false; lastError = ("video vivo: " + e.javaClass.simpleName).take(70)
            drawFrame(v, rc)
        }
    }
    @Volatile var liveVideo = 0
    /** A video under glass is going away: the pictures let go of it at once (before its layer is freed). */
    fun videoGone() {
        content?.discardDisplayList(); liveFull = false; lastRec = 0
        scene?.discardDisplayList(); sceneSig = -1
        for (n in vNodes.values) n.discardDisplayList()
    }
    private fun drawFrame(v: MotionView, rc: Canvas) {
        v.wantGlass()
        frameR.set(0f, 0f, v.width.toFloat(), v.height.toFloat())
        val b = v.glassCopy(frameSrc)
        if (b != null) { rc.drawBitmap(b, frameSrc, frameR, frameP); return }
        val col = v.glassColor
        if (col == 0) return
        frameP.color = col or 0xFF000000.toInt()
        rc.drawRect(frameR, frameP)
    }

    private fun holdsVideo(g: android.view.ViewGroup): Boolean {
        for (i in 0 until g.childCount) {
            val k = g.getChildAt(i)
            if (k is android.view.TextureView || glassOf(k) != null) return true
            if (k is android.view.ViewGroup && holdsVideo(k)) return true
        }
        return false
    }

    /** A transition ended: surfaces draw their part once more where they now are. */
    fun settle() {
        sceneSig = -1
        showGen++
        // every surface, the hidden ones too: a screen shown again draws what it last drew, and a surface last drawn
        // over the video (just the light whitening) kept showing that after the video closed — the glass "broken"
        Glass.eachHost { v -> if (v.isAttachedToWindow) v.invalidate() }
        if (Tv.built) Tv.root.invalidate()
    }

    /**
     * A plain group that reaches far beyond the part under the glass (a list of 500 songs, a page) is gone into,
     * so only the children near a surface are drawn; one that lies wholly in reach is drawn as a whole.
     */
    private fun walkInto(v: android.view.ViewGroup): Boolean =
        v.childCount > 1 && v !is GlassMask && v.layerType == View.LAYER_TYPE_NONE && need.none { it.contains(tr) }

    private val need = ArrayList<RectF>()
    private val gm = android.graphics.Matrix()
    private val stack = Array(64) { android.graphics.Matrix() }
    private var depth = 0
    private val tr = RectF()
    private val kidsPool = ArrayList<ArrayList<View>>()

    private fun walk(v: View, rc: android.graphics.RecordingCanvas, isRoot: Boolean = false) {
        if (!isRoot) {
            if (v.visibility != View.VISIBLE || v.alpha <= 0f) return
            if (glassOf(v)?.floating == true) return               // a floating surface never shows itself
        }
        // where it is on screen: its parent's place, its own position, transform and the parent's scroll
        if (depth >= stack.size - 1) return
        val m0 = stack[depth]; val m1 = stack[depth + 1]
        if (isRoot) m1.reset() else {
            m1.set(m0)
            m1.preTranslate(v.left.toFloat(), v.top.toFloat())
            if (!v.matrix.isIdentity) m1.preConcat(v.matrix)
            tr.set(0f, 0f, v.width.toFloat(), v.height.toFloat()); m1.mapRect(tr)
            if (need.none { RectF.intersects(it, tr) }) return      // nowhere near a floating surface
        }
        depth++
        val save = rc.save()
        if (!isRoot) {
            rc.translate(v.left.toFloat(), v.top.toFloat())
            val m = v.matrix
            if (!m.isIdentity) rc.concat(m)
            if (v.alpha < 1f) rc.saveLayerAlpha(0f, 0f, v.width.toFloat(), v.height.toFloat(), (v.alpha * 255).toInt())
        }
        if (v is MotionView) {
            drawLive(v, rc, videoPart(v, stack[depth]))          // the video itself (or, failing that, a small copy)
        } else if (v is android.view.TextureView) {
            // a video surface is never put in a picture: its frames live in a layer the video owns, and once that
            // layer is freed (the video ends, its page closes) a picture still pointing at it crashes the drawing
            // thread. What lies under it (the cover) shows through instead.
        } else if (v is android.view.ViewGroup && (isRoot || v in inside || walkInto(v))) {
            val mask = v as? GlassMask
            if (mask != null) rc.saveLayer(0f, 0f, v.width.toFloat(), v.height.toFloat(), null)
            v.background?.draw(rc)
            val inner = rc.save()
            if (v.clipChildren) rc.clipRect(0, 0, v.width, v.height)
            rc.translate(-v.scrollX.toFloat(), -v.scrollY.toFloat())
            stack[depth].preTranslate(-v.scrollX.toFloat(), -v.scrollY.toFloat())
            while (kidsPool.size <= depth) kidsPool.add(ArrayList())
            val kids = kidsPool[depth]; kids.clear()
            for (i in 0 until v.childCount) kids.add(v.getChildAt(i))
            kids.sortWith(zOrder)                                 // stable: same z keeps the drawing order
            for (k in ArrayList(kids)) walk(k, rc)
            rc.restoreToCount(inner)
            mask?.glassMask(rc, v.width, v.height)
        } else {
            if (v.layerType != View.LAYER_TYPE_NONE) rc.saveLayer(0f, 0f, v.width.toFloat(), v.height.toFloat(), null)
            v.draw(rc)
        }
        rc.restoreToCount(save)
        depth--
    }
}

/** A view that fades itself with a DST_IN mask: the glass picture applies the same fade when it walks into it. */
interface GlassMask { fun glassMask(c: Canvas, w: Int, h: Int) }

/**
 * A glass surface: the blurred picture of what is behind ([blurPx]: the page's blur radius, in screen px; [sat]:
 * its saturate()), then [under] (a tint), then its own fill and stroke (set like any GradientDrawable), then the
 * 1 px top highlight ([highlight], the page's `inset 0 1px 0`). Rounded like it.
 */
/** The light white a glass surface adds over a playing video. */
private val VIDEO_WASH = Theme.white(.07f)

class GlassDrawable(
    private val host: View,
    private val sat: Float = 1.6f,
    var under: Int = 0,
    private val blurPx: Float = Theme.dp(28f),
    var highlight: Int = 0,
) : Rounded() {
    private val p = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply {
        if (sat != 1f) colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(sat) })
    }
    private val underP = Paint(Paint.ANTI_ALIAS_FLAG)
    private val hiP = Paint(Paint.ANTI_ALIAS_FLAG)
    private val clip = Path()
    private val hi = Path()
    private val src = RectF()
    private val srcI = Rect()
    private val dst = RectF()

    private val satP = Paint().apply { if (sat != 1f) colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(sat) }) }
    private val toGlobal = android.graphics.Matrix()
    private val inv = android.graphics.Matrix()
    private val lastGlobal = android.graphics.Matrix()
    private var drawnOnce = false
    /** Over the content (tab bar, player controls, menus, sheets): shows the live picture, not just the scene. */
    var floating = false
        set(v) { field = v; if (v) Glass.floats.add(host) }
    /** The clear variant: a light blur, for a surface over a cover. */
    var sharp = false
    /** Black laid over what shows through (0–1): only as much as white text needs over a bright cover. */
    var dark = 0f
        set(v) { if (field != v) { field = v; host.invalidate() } }
    /** A 2 px edge lit from the top left and bottom right corners, instead of an even stroke. */
    var rim = 0f
    /** Covered whole by its own opaque fill (a white button): no picture is drawn under it. */
    var solid = false
    /** How far in from the edge the rim bends the picture, and by how much, in px (with the refraction on). */
    var lensBand = 0f
    var lensPush = 0f
    private var lens: Any? = null
    val lensLost: Boolean get() = android.os.Build.VERSION.SDK_INT >= 33 && (lens as? Lens)?.lost == true
    private val rimP = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val rimR = RectF()
    private var rimW = -1; private var rimH = -1
    /** Its blur in CSS px (how far around it the live picture must reach). */
    val blurCss: Float get() = blurPx / Theme.density
    /** [Gpu.showGen] when it last drew. */
    var drawGen = -1
    private var hiW = -1; private var hiH = -1; private var hiR = -1f
    private var lastHeal = 0L
    /** For the test bench: how it last drew (live picture, plain over a video, CPU copy) and when. */
    var lastWay = ""

    init { Glass.register(host) }

    /** The fill as given; drawn with [Glass.clear] applied (how see-through glass is). */
    private var rawFill = 0
    override fun setColor(argb: Int) { rawFill = argb; super.setColor(Glass.clearer(argb)) }
    /** An opaque fill, exactly as given. */
    fun setSolid(argb: Int) { rawFill = argb; super.setColor(argb) }
    /** [Glass.clear] changed: the fill again. */
    fun reclear() { super.setColor(if (solid) rawFill else Glass.clearer(rawFill)); invalidateSelf() }

    /** Has the surface moved on screen since it last drew (its part of the picture moved with it)? */
    fun movedSinceDrawn(): Boolean {
        if (!drawnOnce) return false
        toGlobal.reset(); host.transformMatrixToGlobal(toGlobal)    // it multiplies into the matrix given: reset first
        return toGlobal != lastGlobal
    }

    override fun draw(c: Canvas) {
        if (Glass.capturing) return
        val b = bounds
        val r = min(cornerRadius, min(b.width(), b.height()) / 2f)
        val heavy = blurPx >= Theme.dp((Glass.LIGHT_CSS + Glass.HEAVY_CSS) / 2f)
        dst.set(b)
        clip.reset()
        clip.addRoundRect(dst, r, r, Path.Direction.CW)
        c.save()
        c.clipPath(clip)
        drawGen = Gpu.showGen
        if (solid) { c.restore(); super.draw(c); return }
        // over a playing video the surface lets the video through, lightly whitened (the original's look: its
        // backdrop-filter could not reach the video plane either, so the bar simply lay over the moving picture)
        val overVideo = Tv.built && !Tv.backdropShown
        val plainVideo = overVideo && Glass.underlay == null
        val node = if (plainVideo || !Gpu.ok || c !is android.graphics.RecordingCanvas) null
            else if (floating) { if (Gpu.recording) null else (if (sharp) Gpu.clear else if (heavy) Gpu.heavy else if (sat != 1f) Gpu.lightSat else Gpu.light) ?: Gpu.light }
            else { if (Gpu.recordingScene) null else (if (heavy) Gpu.sceneHeavy else if (sat != 1f) Gpu.sceneLightSat else Gpu.sceneLight) ?: Gpu.sceneLight }
        // drawn while a picture was being taken (it can't show that picture then) or before the pictures exist: drawn
        // again next frame, so it never stays without its glass
        if (node == null && !plainVideo && Gpu.ok && c is android.graphics.RecordingCanvas) {
            Gpu.missed++
            val now = android.os.SystemClock.uptimeMillis()
            if (now - lastHeal > 250) { lastHeal = now; host.postInvalidateOnAnimation() }
        }
        lastWay = (if (node != null) "imagen" else if (plainVideo) "lavado" else "sin") + "@" + (android.os.SystemClock.uptimeMillis() % 100000) +
            (if (overVideo) " sobreVideo" else "") + (if (Gpu.recording) " grabando" else "")
        if (node != null) {
            // the live picture, placed where this surface is on screen (its own scale and every parent's move undone)
            toGlobal.reset(); host.transformMatrixToGlobal(toGlobal)    // it multiplies into the matrix given: reset first
            lastGlobal.set(toGlobal); drawnOnce = true
            if (toGlobal.invert(inv)) {

                val pic = { rc: android.graphics.RecordingCanvas ->
                    rc.save()
                    rc.concat(inv)
                    rc.scale(Gpu.K, Gpu.K)
                    rc.drawRenderNode(node)
                    rc.restore()
                }
                val rc = c as android.graphics.RecordingCanvas
                if (!bent(rc, b.width(), b.height(), r, pic)) pic(rc)
            }
        }
        val snap = if (node != null || plainVideo) null else (if (heavy) Glass.heavy else Glass.light) ?: Glass.light
        // over a music video: no blur at all (nothing is recorded or blurred), glass made of a colour — the video's
        // own (its artwork's), see-through — under a light whitening
        if (plainVideo) {
            val vt = Glass.videoTint
            if (vt != 0) { underP.color = (vt and 0xFFFFFF) or (0x38 shl 24); c.drawRect(dst, underP) }
            underP.color = VIDEO_WASH; c.drawRect(dst, underP)
        }
        if (snap != null && Glass.srcFor(snap, host, src, b.width(), b.height())) {
            srcI.set(src.left.toInt(), src.top.toInt(), kotlin.math.ceil(src.right).toInt(), kotlin.math.ceil(src.bottom).toInt())
            c.drawBitmap(snap, srcI, dst, p)
        }
        if (under != 0 && !plainVideo) { underP.color = Glass.clearer(under); c.drawRect(dst, underP) }
        if (dark > 0f && !plainVideo) { underP.color = Theme.black(dark); c.drawRect(dst, underP) }
        c.restore()
        super.draw(c)
        if (highlight != 0) {
            // inset 0 1px 0: the box minus itself moved down 1 px — a thin crescent along the top edge
            if (hiW != b.width() || hiH != b.height() || hiR != r) {
                // made again only when the size changes (a path difference is slow work for every frame)
                hiW = b.width(); hiH = b.height(); hiR = r
                hi.reset()
                val moved = Path().apply { addRoundRect(RectF(dst.left, dst.top + 1.5f, dst.right, dst.bottom + 1.5f), r, r, Path.Direction.CW) }
                hi.op(clip, moved, Path.Op.DIFFERENCE)
            }
            hiP.color = highlight
            c.drawPath(hi, hiP)
        }
        if (rim > 0f) {
            if (rimW != b.width() || rimH != b.height()) {
                rimW = b.width(); rimH = b.height()
                rimP.shader = android.graphics.LinearGradient(dst.left, dst.top, dst.right, dst.bottom,
                    intArrayOf(Theme.white(.58f), Theme.white(.12f), Theme.white(.10f), Theme.white(.48f)), floatArrayOf(0f, .3f, .7f, 1f), android.graphics.Shader.TileMode.CLAMP)
            }
            rimP.strokeWidth = rim
            rimR.set(dst); rimR.inset(rim / 2, rim / 2)
            c.drawRoundRect(rimR, r - rim / 2, r - rim / 2, rimP)
        }
    }

    /** The picture drawn through the lens; false when there is none (off, not Android 13, refused by the graphics). */
    private fun bent(c: android.graphics.RecordingCanvas, w: Int, h: Int, r: Float, picture: (android.graphics.RecordingCanvas) -> Unit): Boolean {
        if (android.os.Build.VERSION.SDK_INT < 33 || lensPush <= 0f || w <= 0 || h <= 0 || !Refraction.on) return false
        return try {
            val l = lens as? Lens ?: Lens().also { lens = it }
            l.draw(c, w, h, r, lensBand, lensPush, picture)
            true
        } catch (e: Throwable) {
            Refraction.error = (e.javaClass.simpleName + ": " + (e.message ?: "")).take(70)
            Timeline.add("cristal: refracción no disponible: " + Refraction.error)
            false
        }
    }
}

/** A glass background for [v] with [fill], corner [radiusPx], optional [stroke]; [blurDp] the page's blur. */
fun glass(v: View, fill: Int, radiusPx: Float, stroke: Int = 0, sat: Float = 1.6f, strokePx: Int = 1, blurDp: Float = 28f, highlight: Int = 0): GlassDrawable =
    GlassDrawable(v, sat, 0, Theme.dp(blurDp), highlight).apply { setColor(fill); cornerRadius = radiusPx; if (stroke != 0) setStroke(strokePx, stroke) }

/** [glass] with CSS sizes (the same arguments as [round]). */
fun gl(v: View, color: Int, radiusDp: Float, stroke: Int = 0, strokeDp: Float = 0f, sat: Float = 1.6f, blur: Float = 28f, highlight: Int = 0): GlassDrawable =
    glass(v, color, Theme.dp(radiusDp), stroke, sat, if (stroke != 0) max(1, Math.round(Theme.dp(strokeDp))) else 1, blur, highlight)

/**
 * The regular glass of bars, menus, notices and buttons: a steady dark tint so white text reads over anything behind
 * it, an edge lit from two corners; [floating] for what lies over the content (it shows the live picture).
 */
fun regularGlass(v: View, radiusPx: Float, floating: Boolean = false, dark: Float = .5f): GlassDrawable =
    GlassDrawable(v, 1.5f, Theme.rgba(18, 18, 22, dark), Theme.dp(20f)).apply {
        this.floating = floating; setColor(0); cornerRadius = radiusPx; rim = Theme.dp(1f)
        if (floating) { lensBand = Theme.dp(13f); lensPush = Theme.dp(10f) }
    }

package com.megarohas.amtv.ui

import android.app.Activity
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.View
import com.megarohas.amtv.data.Res
import com.megarohas.amtv.player.NativePlayer
import org.json.JSONObject
import java.io.File

/**
 * Developer builds only (CI, `--ez uilab true --ez videotest true`): a music video opened, played (a local clip),
 * left with Back and by switching tabs, with the window and the glass state recorded at each step; then animated
 * covers started and stopped one after another. Pictures and a log go to the app's external files (test/).
 */
object TestBench {
    private const val TAG = "amtv.test"
    private lateinit var dir: File
    private val main = Handler(Looper.getMainLooper())

    fun run(a: Activity, player: NativePlayer, surface: SurfaceView) {
        dir = File(a.getExternalFilesDir(null), "test").apply { deleteRecursively(); mkdirs() }
        val clip = File(a.cacheDir, "lab-clip.mp4").also { f -> if (!f.isFile) a.assets.open("lab/clip.mp4").use { i -> f.outputStream().use { o -> i.copyTo(o) } } }
        val video = Res(JSONObject().put("id", "test").put("type", "music-videos")
            .put("attributes", JSONObject().put("name", "Test video").put("artistName", "Bench")
                .put("artwork", JSONObject().put("url", "").put("bgColor", "3355aa"))))
        // a number for the glass: how much the colour changes from one pixel to the next inside the tab bar
        fun sharpness(b: Bitmap): String {
            val y = Theme.dp(24); var sum = 0L; var n = 0
            val x0 = b.width / 2 - Theme.dp(150); val x1 = b.width / 2 + Theme.dp(150)
            for (x in x0 until x1 - 1) { val c1 = b.getPixel(x, y); val c2 = b.getPixel(x + 1, y); sum += Math.abs(((c1 shr 16) and 255) - ((c2 shr 16) and 255)) + Math.abs((c1 and 255) - (c2 and 255)); n++ }
            return "nitidez bajo la barra = ${if (n > 0) sum / n else -1} (borrosa < 6, nítida > 20)"
        }
        fun state(tag: String) {
            val s = "$tag · fondo=${Tv.backdropShown} superficie=${if (surface.visibility == View.VISIBLE) "visible" else "oculta"} underlay=${Glass.underlay != null} " +
                "flotantes=${Gpu.liveCount} imagenHace=${Gpu.liveAge()} recuperadas=${Gpu.lostDrawings} sinImagen=${Gpu.missed} fallos=${Gpu.failed} ${Gpu.lastError} · portadas ${MotionView.census()} · tab=${Tv.currentTab()} pantalla=${Tv.shownName()}"
            val hosts = StringBuilder()
            Glass.floats.each { v -> val g = Gpu.glassOf(v); hosts.append(" [${v.javaClass.simpleName} a=${v.alpha} shown=${v.isShown} ${g?.lastWay}]") }
            val s2 = s + " · flotantes:" + hosts + " · ahora@" + (android.os.SystemClock.uptimeMillis() % 100000)
            Log.i(TAG, s2); File(dir, "log.txt").appendText(s2 + "\n")
        }
        fun snap(name: String) {
            state(name)
            val w = a.window.decorView
            val b = Bitmap.createBitmap(w.width, w.height, Bitmap.Config.ARGB_8888)
            PixelCopy.request(a.window, b, { r ->
                if (r == PixelCopy.SUCCESS) {
                    File(dir, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    val m = "$name · " + sharpness(b); Log.i(TAG, m); File(dir, "log.txt").appendText(m + "\n")
                }
                else Log.w(TAG, "snap $name failed $r")
            }, main)
        }
        // sharp stripes under the tab bar, on the home page: the glass must blur them (a broken glass shows them sharp)
        fun stripes(): View = object : View(a) {
            val p = android.graphics.Paint()
            override fun onDraw(c: android.graphics.Canvas) {
                var x = 0; var k = 0
                while (x < width) { p.color = if (k % 2 == 0) 0xFFFF3366.toInt() else 0xFF33DDFF.toInt(); c.drawRect(x.toFloat(), 0f, (x + 12).toFloat(), height.toFloat(), p); x += 12; k++ }
            }
        }
        main.postDelayed({
            val root = Tv.root as android.widget.FrameLayout
            // under the screens (the backdrop's level): seen through the tab bar on every page
            root.addView(stripes(), root.indexOfChild(Tv.stage), android.widget.FrameLayout.LayoutParams(-1, Theme.dp(60)))
        }, 6000)
        val steps = ArrayList<Pair<Long, () -> Unit>>()
        var t = 9000L
        fun at(dt: Long, f: () -> Unit) { t += dt; steps.add(t to f) }
        at(0) { snap("t1-home") }
        at(1000) { Tv.open("video", mapOf("item" to video)) }
        at(1500) { player.debugPlayVideo(clip.path) }
        at(5000) { snap("t2-video") }
        at(1000) { Tv.back() }
        at(6000) { snap("t3-after-back") }
        at(300) { Gpu.debugForce() }
        at(1500) { snap("t3b-forced") }
        at(300) { Gpu.debugRebuild() }
        at(1500) { snap("t3c-rebuilt") }
        at(1000) { Tv.open("video", mapOf("item" to video)) }
        at(1500) { player.debugPlayVideo(clip.path) }
        at(4000) { snap("t4-video-again") }
        at(1000) { Tv.tab("browse", true) }
        at(5000) { snap("t5-other-tab") }
        at(1000) { Tv.tab("home", true) }
        at(5000) { snap("t6-home-again") }
        // animated covers: one after another on the same spot (as thumbnails do when focus moves)
        at(1000) {
            var n = 0
            fun next() {
                if (n >= 6) { state("portadas-fin"); return }
                n++
                val host = Tv.root as android.widget.FrameLayout
                val mv = MotionView(a, Theme.dp(14f))
                host.addView(mv, android.widget.FrameLayout.LayoutParams(Theme.dp(320), Theme.dp(180)))
                var ok = false
                mv.onPlaying = { ok = true }
                mv.play(clip.path, "thumb")
                main.postDelayed({
                    state("portada $n: " + if (ok) "se movió" else "NO se movió")
                    mv.stop(); host.removeView(mv)
                    main.postDelayed({ next() }, 400)
                }, 3000)
            }
            next()
        }
        at(24000) { snap("t7-end") }
        for ((ms, f) in steps) main.postDelayed({ try { f() } catch (e: Throwable) { state("paso falló: $e") } }, ms)
    }
}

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
        fun state(tag: String) {
            val s = "$tag · fondo=${Tv.backdropShown} superficie=${if (surface.visibility == View.VISIBLE) "visible" else "oculta"} underlay=${Glass.underlay != null} " +
                "flotantes=${Gpu.liveCount} imagenHace=${Gpu.liveAge()} sinImagen=${Gpu.missed} fallos=${Gpu.failed} ${Gpu.lastError} · portadas ${MotionView.census()} · tab=${Tv.currentTab()} pantalla=${Tv.shownName()}"
            Log.i(TAG, s); File(dir, "log.txt").appendText(s + "\n")
        }
        fun snap(name: String) {
            state(name)
            val w = a.window.decorView
            val b = Bitmap.createBitmap(w.width, w.height, Bitmap.Config.ARGB_8888)
            PixelCopy.request(a.window, b, { r ->
                if (r == PixelCopy.SUCCESS) File(dir, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
                else Log.w(TAG, "snap $name failed $r")
            }, main)
        }
        val steps = ArrayList<Pair<Long, () -> Unit>>()
        var t = 9000L
        fun at(dt: Long, f: () -> Unit) { t += dt; steps.add(t to f) }
        at(0) { snap("t1-home") }
        at(1000) { Tv.open("video", mapOf("item" to video)) }
        at(1500) { player.debugPlayVideo(clip.path) }
        at(5000) { snap("t2-video") }
        at(1000) { Tv.back() }
        at(6000) { snap("t3-after-back") }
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

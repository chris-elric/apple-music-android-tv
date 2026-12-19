package com.megarohas.amtv.ui

import android.app.Activity
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.FrameMetrics

/**
 * How smooth the interface is, measured on the TV itself (statistics panel, "Interfaz"): per 2 s, the main
 * thread's time per frame (average / worst), the whole frame's time, frames over 33 ms, and the glass's part.
 */
object Perf {
    @Volatile var text = ""
        private set
    private var n = 0; private var ui = 0L; private var uiMax = 0L; private var tot = 0L; private var slow = 0; private var at = 0L
    var glassNs = 0L
    var glassN = 0

    fun install(a: Activity) {
        if (Build.VERSION.SDK_INT < 24) return
        a.window.addOnFrameMetricsAvailableListener({ _, fm, _ ->
            val u = fm.getMetric(FrameMetrics.INPUT_HANDLING_DURATION) + fm.getMetric(FrameMetrics.ANIMATION_DURATION) +
                fm.getMetric(FrameMetrics.LAYOUT_MEASURE_DURATION) + fm.getMetric(FrameMetrics.DRAW_DURATION) + fm.getMetric(FrameMetrics.SYNC_DURATION)
            val t = fm.getMetric(FrameMetrics.TOTAL_DURATION)
            n++; ui += u; uiMax = maxOf(uiMax, u); tot += t; if (t > 33_000_000) slow++
            val now = android.os.SystemClock.uptimeMillis()
            if (now - at >= 2000) {
                val g = if (glassN > 0) glassNs / 1e6 / glassN else 0.0
                text = String.format(java.util.Locale.US, "%d fps · hilo %.1f ms (máx %.0f) · cuadro %.1f ms · %d lentos · cristal %s %.1f ms",
                    (n * 1000L / maxOf(1L, now - at)), ui / 1e6 / maxOf(1, n), uiMax / 1e6, tot / 1e6 / maxOf(1, n), slow, if (Gpu.ok) "GPU" else "CPU", g)
                n = 0; ui = 0; uiMax = 0; tot = 0; slow = 0; at = now; glassNs = 0; glassN = 0
            }
        }, Handler(Looper.getMainLooper()))
    }
}

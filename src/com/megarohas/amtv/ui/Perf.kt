package com.megarohas.amtv.ui

import android.app.Activity
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.FrameMetrics

/**
 * How smooth the interface is, measured on the TV itself (statistics panel, "Interfaz" and "Cuadros"): every 3 s,
 * frames per second, the frame time at the median / 90th / 99th percentile, frames that missed their deadline, and
 * where the time went, stage by stage (input + animation, layout, drawing, bitmap uploads, the GPU commands, the
 * GPU itself), so a slow spot on the box can be pinned to its cause. Nothing is allocated per frame.
 */
object Perf {
    @Volatile var text = ""
        private set
    @Volatile var stages = ""
        private set
    private const val CAP = 512
    private val totals = LongArray(CAP)
    private val sorted = LongArray(CAP)
    private var n = 0; private var ui = 0L; private var uiMax = 0L; private var slow = 0; private var missed = 0; private var at = 0L
    private var sIn = 0L; private var sLay = 0L; private var sDraw = 0L; private var sSync = 0L; private var sCmd = 0L; private var sGpu = 0L
    /** The share of late frames in the last window: above a third, steady work halves its rate (an even 30 looks
     *  smoother than an uneven 40). */
    @Volatile var lateRatio = 0f
        private set
    var glassNs = 0L
    var glassN = 0

    fun install(a: Activity) {
        if (Build.VERSION.SDK_INT < 24) return
        a.window.addOnFrameMetricsAvailableListener({ _, fm, _ ->
            if (fm.getMetric(FrameMetrics.FIRST_DRAW_FRAME) == 1L) return@addOnFrameMetricsAvailableListener
            val inp = fm.getMetric(FrameMetrics.INPUT_HANDLING_DURATION) + fm.getMetric(FrameMetrics.ANIMATION_DURATION)
            val lay = fm.getMetric(FrameMetrics.LAYOUT_MEASURE_DURATION)
            val drw = fm.getMetric(FrameMetrics.DRAW_DURATION)
            val syn = fm.getMetric(FrameMetrics.SYNC_DURATION)
            val cmd = fm.getMetric(FrameMetrics.COMMAND_ISSUE_DURATION) + fm.getMetric(FrameMetrics.SWAP_BUFFERS_DURATION)
            val gpu = if (Build.VERSION.SDK_INT >= 31) fm.getMetric(FrameMetrics.GPU_DURATION) else 0L
            val t = fm.getMetric(FrameMetrics.TOTAL_DURATION)
            val u = inp + lay + drw + syn
            if (n < CAP) totals[n] = t
            n++; ui += u; uiMax = maxOf(uiMax, u); if (t > 33_000_000) slow++
            if (Build.VERSION.SDK_INT >= 31) { if (t > fm.getMetric(FrameMetrics.DEADLINE)) missed++ } else if (t > 16_700_000) missed++
            sIn += inp; sLay += lay; sDraw += drw; sSync += syn; sCmd += cmd; sGpu += gpu
            val now = android.os.SystemClock.uptimeMillis()
            if (now - at >= 3000) {
                val k = minOf(n, CAP)
                System.arraycopy(totals, 0, sorted, 0, k)
                java.util.Arrays.sort(sorted, 0, k)
                fun pct(p: Double) = if (k == 0) 0.0 else sorted[minOf(k - 1, (k * p).toInt())] / 1e6
                val g = if (glassN > 0) glassNs / 1e6 / glassN else 0.0
                val d = maxOf(1, n).toDouble() * 1e6
                text = String.format(java.util.Locale.US, "%d fps · cuadro p50 %.1f / p90 %.1f / p99 %.1f ms · %d tarde (%d%%) · %d lentos · hilo máx %.0f ms",
                    (n * 1000L / maxOf(1L, now - at)), pct(.5), pct(.9), pct(.99), missed, missed * 100 / maxOf(1, n), slow, uiMax / 1e6)
                stages = String.format(java.util.Locale.US, "entrada %.1f · medir %.1f · dibujar %.1f · subir %.1f · órdenes %.1f · GPU %.1f ms · cristal %s %.1f ms",
                    sIn / d, sLay / d, sDraw / d, sSync / d, sCmd / d, sGpu / d, if (Gpu.ok) "GPU" else "CPU", g)
                lateRatio = missed.toFloat() / maxOf(1, n)
                n = 0; ui = 0; uiMax = 0; slow = 0; missed = 0; at = now; glassNs = 0; glassN = 0
                sIn = 0; sLay = 0; sDraw = 0; sSync = 0; sCmd = 0; sGpu = 0
            }
        }, Handler(Looper.getMainLooper()))
    }
}

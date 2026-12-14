package com.megarohas.amtv

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import java.io.File

/**
 * What closed the app last time, told on the next start (the TV has no other way to show it): a Java exception's
 * stack is written as it happens; a crash in native code (drawing, the decoders) is read back from Android's own
 * record of how the process ended. A native crash also turns the GPU glass off (Prefs "gpuGlass"), so the app
 * keeps working while the cause is looked for.
 */
object CrashLog {
    private fun file(c: Context) = File(c.filesDir, "lastcrash.txt")

    fun install(c: Context) {
        val app = c.applicationContext
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                val sw = java.io.StringWriter()
                e.printStackTrace(java.io.PrintWriter(sw))
                val lines = sw.toString().lines()
                val ours = lines.filter { it.contains("com.megarohas") }.take(6)
                file(app).writeText("Java · ${t.name}\n" + lines.take(3).joinToString("\n") + "\n" + ours.joinToString("\n"))
            } catch (ignored: Throwable) {}
            prev?.uncaughtException(t, e)
        }
    }

    /** A new version installed since the glass was turned off: it is tried again. */
    fun glassBackOnUpdate(c: Context) {
        try {
            val off = c.getSharedPreferences("amtv.crash", Context.MODE_PRIVATE).getLong("glassOffAt", 0)
            val upd = c.packageManager.getPackageInfo(c.packageName, 0).lastUpdateTime
            if (off > 0 && upd > off) {
                com.megarohas.amtv.data.Prefs.set("gpuGlass", true)
                c.getSharedPreferences("amtv.crash", Context.MODE_PRIVATE).edit().remove("glassOffAt").apply()
            }
        } catch (ignored: Throwable) {}
    }

    /** The last crash not shown yet, or null. */
    fun take(c: Context): String? {
        val f = file(c)
        if (f.isFile) { val s = f.readText(); f.delete(); return s }
        if (Build.VERSION.SDK_INT < 30) return null
        return try {
            val am = c.getSystemService(ActivityManager::class.java)
            val last = am.getHistoricalProcessExitReasons(c.packageName, 0, 1).firstOrNull() ?: return null
            val sp = c.getSharedPreferences("amtv.crash", Context.MODE_PRIVATE)
            if (last.timestamp <= sp.getLong("seen", 0)) return null
            sp.edit().putLong("seen", last.timestamp).apply()
            if (last.reason != ApplicationExitInfo.REASON_CRASH_NATIVE && last.reason != ApplicationExitInfo.REASON_CRASH) return null
            if (last.reason == ApplicationExitInfo.REASON_CRASH_NATIVE) {
                com.megarohas.amtv.data.Prefs.set("gpuGlass", false)
                sp.edit().putLong("glassOffAt", System.currentTimeMillis()).apply()
                com.megarohas.amtv.ui.Gpu.enabled = false
            }
            (if (last.reason == ApplicationExitInfo.REASON_CRASH_NATIVE) "Nativo" else "Java") + " · " + (last.description ?: "")
        } catch (e: Throwable) { null }
    }
}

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

    /**
     * How the app ended last time, if not normally and not shown yet: a Java stack, a native crash, an ANR (where the
     * main thread was stuck), or Android closing it while on screen (memory, resources, a signal), with the memory it
     * was using at the end.
     */
    fun take(c: Context): String? {
        val f = file(c)
        val java = if (f.isFile) f.readText().also { f.delete() } else null
        if (Build.VERSION.SDK_INT < 30) return java
        return try {
            val am = c.getSystemService(ActivityManager::class.java)
            val last = am.getHistoricalProcessExitReasons(c.packageName, 0, 1).firstOrNull() ?: return java
            val sp = c.getSharedPreferences("amtv.crash", Context.MODE_PRIVATE)
            if (last.timestamp <= sp.getLong("seen", 0)) return java
            sp.edit().putLong("seen", last.timestamp).apply()
            val mem = "memoria al cerrar ${last.pss / 1024} MB (pss), ${last.rss / 1024} MB (rss)"
            if (java != null) return java + "\n" + mem
            val onScreen = last.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE
            val kind = when (last.reason) {
                ApplicationExitInfo.REASON_CRASH_NATIVE -> "Nativo"
                ApplicationExitInfo.REASON_CRASH -> "Java"
                ApplicationExitInfo.REASON_ANR -> "Congelada (ANR)"
                ApplicationExitInfo.REASON_LOW_MEMORY -> if (onScreen) "Sin memoria (Android la cerró)" else null
                ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> if (onScreen) "Uso excesivo de recursos" else null
                ApplicationExitInfo.REASON_SIGNALED -> if (onScreen) "Cerrada por señal ${last.status}" else null
                ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "Falló al iniciar"
                ApplicationExitInfo.REASON_DEPENDENCY_DIED -> if (onScreen) "Murió un proceso del que depende" else null
                else -> null
            } ?: return null
            if (last.reason == ApplicationExitInfo.REASON_CRASH_NATIVE) {
                com.megarohas.amtv.data.Prefs.set("gpuGlass", false)
                sp.edit().putLong("glassOffAt", System.currentTimeMillis()).apply()
                com.megarohas.amtv.ui.Gpu.enabled = false
            }
            val trace = when (last.reason) {
                ApplicationExitInfo.REASON_ANR -> anrStack(last)
                ApplicationExitInfo.REASON_CRASH_NATIVE -> nativeHint(last)
                else -> ""
            }
            "$kind · ${last.description ?: ""}\n$mem" + (if (trace.isNotEmpty()) "\n$trace" else "")
        } catch (e: Throwable) { java }
    }

    /** The main thread's frames from the ANR trace: ours first, else the top ones. */
    private fun anrStack(x: ApplicationExitInfo): String = try {
        val lines = x.traceInputStream?.bufferedReader()?.use { it.readLines() } ?: emptyList()
        val i = lines.indexOfFirst { it.startsWith("\"main\"") }
        if (i < 0) "" else {
            val main = lines.drop(i + 1).takeWhile { it.isNotBlank() }.filter { it.trimStart().startsWith("at ") || it.contains("- waiting") || it.contains("- locked") }
            val ours = main.filter { it.contains("com.megarohas") }
            (main.take(3) + ours.take(6)).distinct().joinToString("\n") { it.trim() }
        }
    } catch (e: Throwable) { "" }

    /** Readable names out of the native tombstone (library and function names). */
    private fun nativeHint(x: ApplicationExitInfo): String = try {
        val bytes = x.traceInputStream?.use { it.readBytes() } ?: ByteArray(0)
        val words = Regex("[A-Za-z0-9_./:<>~-]{6,}").findAll(String(bytes, Charsets.ISO_8859_1)).map { it.value }
            .filter { it.contains(".so") || it.contains("::") || it.startsWith("Java_") || it.contains("megarohas") || it.startsWith("SIG") }
            .distinct().take(10).toList()
        words.joinToString(" | ")
    } catch (e: Throwable) { "" }
}

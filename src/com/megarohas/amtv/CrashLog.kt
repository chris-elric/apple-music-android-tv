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

    // ------------------------------------------------------------ the black box
    // Every few seconds a line about the moment (screen, memory, glass) and whether the app is on screen. A box
    // that closes the app without telling Android why leaves no exit record, but this line says it was on screen.
    private fun beatFile(c: Context) = File(c.filesDir, "beat.txt")
    private val beatThread = java.util.concurrent.Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "beat").apply { priority = Thread.MIN_PRIORITY } }
    @Volatile private var onScreen = false
    @Volatile var where = ""
    private var beating: java.util.concurrent.ScheduledFuture<*>? = null

    /** The activity came to the front ([on]) or left it. */
    fun foreground(c: Context, on: Boolean) {
        onScreen = on
        val app = c.applicationContext
        beatThread.execute { beat(app) }
        if (on && beating == null) beating = beatThread.scheduleWithFixedDelay({ beat(app) }, 4, 4, java.util.concurrent.TimeUnit.SECONDS)
    }

    private fun beat(c: Context) {
        try {
            val rt = Runtime.getRuntime(); val mb = 1024 * 1024
            val pss = if (onScreen) android.os.Debug.getPss() / 1024 else -1
            val line = "${System.currentTimeMillis()}|${if (onScreen) 1 else 0}|$where|java ${(rt.totalMemory() - rt.freeMemory()) / mb}/${rt.maxMemory() / mb} MB · nativa ${android.os.Debug.getNativeHeapAllocatedSize() / mb} MB · total ${pss} MB|cristal ${if (com.megarohas.amtv.ui.Gpu.ok) "GPU" else "CPU"}"
            val f = beatFile(c); val tmp = File(c.filesDir, "beat.tmp")
            tmp.writeText(line); tmp.renameTo(f)
        } catch (ignored: Throwable) {}
    }

    private fun reasonName(r: Int): String = when (r) {
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "Nativo"
        ApplicationExitInfo.REASON_CRASH -> "Java"
        ApplicationExitInfo.REASON_ANR -> "Congelada (ANR)"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "Sin memoria (Android la cerró)"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "Uso excesivo de recursos"
        ApplicationExitInfo.REASON_SIGNALED -> "Cerrada por señal"
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "Falló al iniciar"
        ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "Murió un proceso del que depende"
        ApplicationExitInfo.REASON_USER_REQUESTED -> "Detenida por el sistema o el usuario"
        ApplicationExitInfo.REASON_USER_STOPPED -> "Detenida por el usuario"
        ApplicationExitInfo.REASON_EXIT_SELF -> "Salió sola"
        ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "Cambio de permisos"
        ApplicationExitInfo.REASON_OTHER -> "Otro motivo del sistema"
        else -> "Motivo $r"
    }

    /**
     * How the app ended last time, if not normally and not shown yet: a Java stack, a native crash, an ANR (where the
     * main thread was stuck), Android closing it, or — when Android recorded nothing — that it vanished while on
     * screen, with the last black-box line (memory at that moment).
     */
    fun take(c: Context): String? {
        val f = file(c)
        val stack = if (f.isFile) f.readText().also { f.delete() } else null
        val beat = try { beatFile(c).takeIf { it.isFile }?.readText()?.split("|") } catch (e: Throwable) { null }
        val wasOnScreen = beat?.getOrNull(1) == "1"
        val beatAt = beat?.getOrNull(0)?.toLongOrNull() ?: 0L
        val last = beat?.let { b -> "Último registro (" + java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date(beatAt)) + "): " + b.drop(2).joinToString(" · ") }
        if (stack != null) return stack + (last?.let { "\n$it" } ?: "")
        if (Build.VERSION.SDK_INT < 30) return if (wasOnScreen) "Se cerró sin aviso de Android\n$last" else null
        return try {
            val am = c.getSystemService(ActivityManager::class.java)
            val sp = c.getSharedPreferences("amtv.crash", Context.MODE_PRIVATE)
            val seen = sp.getLong("seen", 0)
            // the app's own process (a list: another of its processes may have ended last)
            val x = am.getHistoricalProcessExitReasons(c.packageName, 0, 8).firstOrNull { it.processName == c.packageName && it.timestamp > seen }
            if (x != null) sp.edit().putLong("seen", x.timestamp).apply()
            val crash = x != null && x.reason in intArrayOf(ApplicationExitInfo.REASON_CRASH_NATIVE, ApplicationExitInfo.REASON_CRASH,
                ApplicationExitInfo.REASON_ANR, ApplicationExitInfo.REASON_INITIALIZATION_FAILURE)
            if (!crash && !wasOnScreen) return null
            val trace = when (x?.reason) {
                ApplicationExitInfo.REASON_ANR -> anrStack(x)
                ApplicationExitInfo.REASON_CRASH_NATIVE -> nativeHint(x)
                else -> ""
            }
            // the glass is turned off only for a native crash in drawing (the memory collector crashing is not the
            // glass), and only one from this version (an old crash told after an update says nothing about it)
            val installed = try { c.packageManager.getPackageInfo(c.packageName, 0).lastUpdateTime } catch (e: Throwable) { 0L }
            val drawing = Regex("hwui|RenderThread|skia|Skia|libGLES|mali|vulkan|libEGL", RegexOption.IGNORE_CASE).containsMatchIn(trace)
            if (x != null && x.reason == ApplicationExitInfo.REASON_CRASH_NATIVE && drawing && x.timestamp > installed) {
                com.megarohas.amtv.data.Prefs.set("gpuGlass", false)
                sp.edit().putLong("glassOffAt", System.currentTimeMillis()).apply()
                com.megarohas.amtv.ui.Gpu.enabled = false
            }
            val head = if (x == null) "Se cerró sin aviso de Android (no dejó registro)"
                else reasonName(x.reason) + (if (x.status != 0) " (${x.status})" else "") + " · " + (x.description ?: "") +
                    "\nmemoria al cerrar ${x.pss / 1024} MB (pss), ${x.rss / 1024} MB (rss)"
            head + (if (trace.isNotEmpty()) "\n$trace" else "") + (last?.let { "\n$it" } ?: "")
        } catch (e: Throwable) { if (wasOnScreen) "Se cerró sin aviso de Android\n$last" else null }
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

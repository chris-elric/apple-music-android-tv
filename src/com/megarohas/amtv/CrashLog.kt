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
    /** The last report in full (the notice shows only its first lines): Settings → developers → last close. */
    private fun keepFull(c: Context, t: String) { try { File(c.filesDir, "lastcrash-full.txt").writeText(java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale.US).format(java.util.Date()) + "\n" + t) } catch (e: Throwable) {} }
    fun full(c: Context): String? = try { File(c.filesDir, "lastcrash-full.txt").takeIf { it.isFile }?.readText() } catch (e: Throwable) { null }

    fun take(c: Context): String? {
        val f = file(c)
        val stack = if (f.isFile) f.readText().also { f.delete() } else null
        val beat = try { beatFile(c).takeIf { it.isFile }?.readText()?.split("|") } catch (e: Throwable) { null }
        val wasOnScreen = beat?.getOrNull(1) == "1"
        val beatAt = beat?.getOrNull(0)?.toLongOrNull() ?: 0L
        val last = beat?.let { b -> "Último registro (" + java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date(beatAt)) + "): " + b.drop(2).joinToString(" · ") }
        if (stack != null) return (stack + (last?.let { "\n$it" } ?: "")).also { keepFull(c, it) }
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
            // (the glass is no longer turned off after a crash: the CPU glass is slow and late with its colours, and
            // the drawing crashes were the app's own, fixed where they happened)
            if (drawing && installed < 0) Unit
            val head = if (x == null) "Se cerró sin aviso de Android (no dejó registro)"
                else reasonName(x.reason) + (if (x.status != 0) " (${x.status})" else "") + " · " + (x.description ?: "") +
                    "\nmemoria al cerrar ${x.pss / 1024} MB (pss), ${x.rss / 1024} MB (rss)"
            (head + (if (trace.isNotEmpty()) "\n$trace" else "") + (last?.let { "\n$it" } ?: "")).also { keepFull(c, it) }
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

    /**
     * The crashing thread out of the native tombstone (a protobuf): its name, the signal and address, an abort
     * message if any, and its top frames as library!function. The thread listed first is often not the one that
     * crashed, so the one whose id is the tombstone's own tid is picked.
     */
    private fun nativeHint(x: ApplicationExitInfo): String = try {
        val bytes = x.traceInputStream?.use { it.readBytes() } ?: ByteArray(0)
        val top = Pb(bytes).fields()
        val tid = top.firstOrNull { it.n == 6 }?.v?.toInt() ?: -1
        val sig = top.firstOrNull { it.n == 10 }?.b?.let { Pb(it).fields() }
        val sigName = sig?.firstOrNull { it.n == 2 }?.s() ?: ""
        val codeName = sig?.firstOrNull { it.n == 4 }?.s() ?: ""
        val fault = sig?.firstOrNull { it.n == 9 }?.v
        val abort = top.firstOrNull { it.n == 14 }?.s().orEmpty()
        var thread: List<Pb.F>? = null
        for (e in top.filter { it.n == 16 }) {
            val entry = Pb(e.b ?: continue).fields()
            val key = entry.firstOrNull { it.n == 1 }?.v?.toInt()
            val value = entry.firstOrNull { it.n == 2 }?.b ?: continue
            if (key == tid || thread == null) thread = Pb(value).fields()
            if (key == tid) break
        }
        val name = thread?.firstOrNull { it.n == 2 }?.s().orEmpty()
        val frames = thread?.filter { it.n == 4 }?.mapNotNull { f ->
            val fr = Pb(f.b ?: return@mapNotNull null).fields()
            val file = fr.firstOrNull { it.n == 6 }?.s().orEmpty().substringAfterLast('/')
            val fn = fr.firstOrNull { it.n == 4 }?.s().orEmpty()
            val rel = fr.firstOrNull { it.n == 1 }?.v ?: 0L
            if (file.isEmpty() && fn.isEmpty()) null else file + "!" + (fn.ifEmpty { "+0x" + java.lang.Long.toHexString(rel) })
        }.orEmpty()
        buildString {
            append("hilo ").append(name.ifEmpty { "?" }).append(" · ").append(sigName).append(' ').append(codeName)
            if (fault != null) append(" en 0x").append(java.lang.Long.toHexString(fault))
            if (abort.isNotEmpty()) append(" · ").append(abort.take(120))
            for (f in frames.take(16)) append("\n").append(f)
        }
    } catch (e: Throwable) { "" }

    /** Just enough protobuf reading for a tombstone: each field's number and its number or bytes. */
    private class Pb(private val d: ByteArray) {
        class F(val n: Int, val v: Long?, val b: ByteArray?) { fun s() = b?.toString(Charsets.UTF_8) }
        private var i = 0
        private fun varint(): Long { var r = 0L; var sh = 0; while (i < d.size) { val c = d[i++].toInt(); r = r or ((c and 0x7f).toLong() shl sh); if (c and 0x80 == 0) break; sh += 7 }; return r }
        fun fields(): List<F> {
            val out = ArrayList<F>()
            while (i < d.size) {
                val k = varint(); val n = (k ushr 3).toInt()
                when ((k and 7).toInt()) {
                    0 -> out.add(F(n, varint(), null))
                    1 -> { i += 8 }
                    2 -> { val len = varint().toInt(); if (len < 0 || i + len > d.size) return out; out.add(F(n, null, d.copyOfRange(i, i + len))); i += len }
                    5 -> { i += 4 }
                    else -> return out
                }
            }
            return out
        }
    }
}

package com.megarohas.amtv.airplay

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import com.megarohas.amtv.data.Prefs
import com.megarohas.amtv.ui.Timeline
import org.json.JSONObject

/**
 * The AirPlay receiver as the app sees it: starts libairplay, announces it on the network with Android's own
 * mDNS (NsdManager — more dependable on a TV than a second responder of our own), holds the Wi-Fi multicast and
 * low-latency locks while on, and keeps what the sender says (track, cover, progress, volume) for the screens.
 *
 * Network announcements are made again when the Wi-Fi comes back from standby (the TV asleep made the iPhone lose
 * the receiver until the app was restarted, in other receivers).
 */
object AirPlay {
    @Volatile var running = false
        private set
    @Volatile var lastError = ""
        private set
    @Volatile var ports = ""
        private set

    /** What the sender is playing (null between sessions). */
    class Track(val title: String, val artist: String, val album: String, val durationMs: Long)
    @Volatile var track: Track? = null
        internal set
    @Volatile var art: ByteArray? = null
        private set
    @Volatile var connected = ""
        private set
    @Volatile var sessionRate = 0
        private set
    /** Last progress: (start, current, end) RTP and the frames played when it came. */
    @Volatile var progress: LongArray? = null
        private set
    @Volatile var volumeDb = 0f
        private set

    /** Called on the main thread on every change (the screens redraw from the fields above). */
    var onChange: ((String) -> Unit)? = null

    private val main = Handler(Looper.getMainLooper())
    private var nsd: NsdManager? = null
    private var regs = ArrayList<NsdManager.RegistrationListener>()
    private var multicast: WifiManager.MulticastLock? = null
    private var lowLatency: WifiManager.WifiLock? = null
    private var ctx: Context? = null

    /** Its own diagnostic log, so connection steps aren't pushed out of the shared 120-line timeline. */
    private val logLines = ArrayDeque<String>()
    private val logT0 = android.os.SystemClock.elapsedRealtime()
    private const val LOG_MAX = 600

    fun log(m: String) {
        val line = "+" + String.format(java.util.Locale.US, "%.1f", (android.os.SystemClock.elapsedRealtime() - logT0) / 1000.0) + " s  " + m
        synchronized(logLines) { logLines.addLast(line); while (logLines.size > LOG_MAX) logLines.removeFirst() }
        main.post { Timeline.add("airplay: $m") }
    }

    /** Newest first. */
    fun logs(): List<String> = synchronized(logLines) { logLines.reversed() }

    private val listener = object : AirPlayNative.Listener {
        override fun onEvent(kind: String, a: String, b: String, c: String, n1: Long, n2: Long, n3: Long) {
            when (kind) {
                "session" -> {
                    sessionRate = n1.toInt(); log("sesión de audio ${n1} Hz, $n2 canales")
                    main.post { try { if (com.megarohas.amtv.ui.Playback.external == null) com.megarohas.amtv.ui.Playback.pause() } catch (e: Throwable) {} }   // one sound at a time
                }
                "meta" -> { track = Track(a, b, c, n1); log("pista: $a — $b ($c)") }
                "progress" -> progress = longArrayOf(n1, n2, n3, c.toLongOrNull() ?: 0L)
                "volume" -> { volumeDb = n1 / 100f }
                "flush" -> {}
                "paused" -> paused = n1 == 1L
                "remote" -> log("control remoto disponible ($n1 órdenes)")
                "connected" -> { connected = a; log("conectado: $a"); wifiLowLatency(true) }
                "disconnected" -> {
                    log("desconectado: $a"); connected = ""; track = null; art = null; progress = null; sessionRate = 0; paused = false
                    wifiLowLatency(false)
                }
                "error" -> { lastError = a; log("error: $a") }
                "trace" -> { log((if (b == "red") "red: " else "red [$b] ") + (if (a == "ERROR" || a == "WARN") "$a: " else "") + c); return }
            }
            main.post { onChange?.invoke(kind) }
        }

        override fun onArt(bytes: ByteArray) { art = bytes; main.post { onChange?.invoke("art") } }
    }

    /** A stable 6-byte hardware address for this TV (the iPhone treats a new one as a new device). */
    private fun hwaddr(): ByteArray {
        var s = Prefs.str("airplayHw")
        if (s.length != 12) {
            val r = java.security.SecureRandom()
            val b = ByteArray(6).also { r.nextBytes(it) }
            b[0] = ((b[0].toInt() and 0xFE) or 0x02).toByte()             // locally administered, unicast
            s = b.joinToString("") { "%02X".format(it) }
            Prefs.set("airplayHw", s)
        }
        return ByteArray(6) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }

    fun name(): String = Prefs.str("airplayName").ifBlank { "encore" }
    /** The engine: 1 AirPlay 1 (lossless ALAC); with AirPlay 2 chosen, the engine picked under it —
     *  2 buffered (shairplay), 3 buffered without a clock (openairplay2), 4 realtime with NTP (shairplay, patched). */
    fun mode(): Int = if (Prefs.int("airplayMode") == 2) Prefs.int("airplayEngine").let { if (it in 2..6) it else 2 } else 1

    /** Realtime (stream type 96) engines: 4, 5, 6 = advertisement A, B, C. */
    fun realtime(m: Int = mode()) = m in 4..6

    fun engineName(m: Int = mode()): String = when (m) {
        2 -> "Búfer (shairplay)"
        3 -> "Búfer sin reloj (openairplay2)"
        4 -> "Tiempo real con NTP · A"
        5 -> "Tiempo real · B (con PTP)"
        6 -> "Tiempo real · C (sin redundancia)"
        else -> "AirPlay 1"
    }

    /** The service data of the running receiver (names, port, TXT records). */
    @Volatile var service: JSONObject? = null
        private set

    /** Paused by the sender (engine 3 says so; the others stop sending). */
    @Volatile var paused = false
        private set

    /** Started again with the settings as they are now (mode or name changed). */
    fun restart(c: Context) {
        if (running) { stop(); main.postDelayed({ start(c) }, 900) } else if (Prefs.bool("airplay")) start(c)
    }

    /** Lab only: no mDNS announcement and no PTP port probe (the emulator's network died with them). */
    @Volatile var quiet = false

    fun start(c: Context) {
        ctx = c.applicationContext
        if (onChange == null) AirPlaySource.install()
        if (running) return
        if (!AirPlayNative.loaded) { lastError = "libairplay no cargó"; log(lastError); return }
        Thread({
            ports = if (quiet) "sin probar (banco)" else try { AirPlayNative.probePorts() } catch (e: Throwable) { "?" }
            log("puertos PTP: $ports")
            val dir = java.io.File(c.filesDir, "airplay").path
            val r = try { AirPlayNative.start(name(), hwaddr(), 7000, mode(), dir, listener) } catch (e: Throwable) { "error: $e" }
            if (r.startsWith("error")) { lastError = r; log(r); return@Thread }
            running = true
            log("receptor en marcha · ${engineName()}")
            watchNetwork()
            val info = try { JSONObject(r) } catch (e: Throwable) { JSONObject() }
            service = info
            info.optString("pin").takeIf { it.isNotEmpty() }?.let { log("PIN para vincular el iPhone: $it (te lo pedirá la primera vez)") }
            main.post { if (quiet) log("sin anunciar (banco)") else announce(info) }
            if (!quiet) selfTest(info.optInt("port", 7000))
        }, "airplay-start").start()
    }

    fun stop() {
        if (!running) return
        running = false
        unannounce()
        Thread({ try { AirPlayNative.stop() } catch (e: Throwable) {}; log("receptor detenido") }, "airplay-stop").start()
        wifiLowLatency(false)
    }

    // --- mDNS through NsdManager -----------------------------------------------------------------------------

    private fun announce(info: JSONObject) {
        val c = ctx ?: return
        unannounce()
        val wifi = c.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        multicast = wifi?.createMulticastLock("encore-airplay")?.apply { setReferenceCounted(false); acquire() }
        val nm = c.getSystemService(Context.NSD_SERVICE) as NsdManager
        nsd = nm
        fun reg(name: String, type: String, txt: JSONObject) {
            val si = NsdServiceInfo().apply {
                serviceName = name; serviceType = type; port = info.optInt("port", 7000)
                for (k in txt.keys()) setAttribute(k, txt.optString(k))
            }
            val l = object : NsdManager.RegistrationListener {
                override fun onServiceRegistered(s: NsdServiceInfo) = log("anunciado ${s.serviceName} ($type)")
                override fun onRegistrationFailed(s: NsdServiceInfo, e: Int) { lastError = "anuncio $type falló ($e)"; log(lastError) }
                override fun onServiceUnregistered(s: NsdServiceInfo) {}
                override fun onUnregistrationFailed(s: NsdServiceInfo, e: Int) {}
            }
            regs.add(l)
            try { nm.registerService(si, NsdManager.PROTOCOL_DNS_SD, l) } catch (e: Throwable) { log("anuncio $type: $e") }
        }
        val raop = info.optJSONObject("raopTxt")
        if (raop != null && raop.length() > 0 && info.optString("raopName").isNotBlank()) reg(info.optString("raopName"), "_raop._tcp", raop)
        val ap = info.optJSONObject("airplayTxt")
        if (mode() != 1 && ap != null && ap.length() > 0) reg(info.optString("airplayName"), "_airplay._tcp", ap)
        lastInfo = info
        main.postDelayed({ lookOwn() }, 2500)
    }

    private var lastInfo: JSONObject? = null

    // --- Diagnostics: is the receiver reachable from the network, and what does the network see? -----------------

    /** The TV's own addresses, and the receiver asked from each one as a sender on the network would. */
    private fun selfTest(port: Int) {
        Thread({
            val addrs = try {
                java.net.NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }.flatMap { ni ->
                    ni.inetAddresses.toList().filter { !it.isLoopbackAddress }.map { ni.name to it }
                }
            } catch (e: Throwable) { emptyList() }
            log("direcciones: " + addrs.joinToString(" · ") { (n, a) -> "$n ${a.hostAddress?.substringBefore('%')}" }.ifBlank { "ninguna" })
            // every IPv4, and one public IPv6 (senders may use either)
            val tried = addrs.filter { it.second is java.net.Inet4Address } +
                addrs.filter { (_, a) -> a is java.net.Inet6Address && !a.isLinkLocalAddress }.take(1)
            for ((n, a) in tried) {
                val r = try {
                    java.net.Socket().use { so ->
                        so.connect(java.net.InetSocketAddress(a, port), 2000); so.soTimeout = 3000
                        so.getOutputStream().write("GET /info RTSP/1.0\r\nCSeq: 1\r\nUser-Agent: AirPlay/381.13\r\n\r\n".toByteArray())
                        val b = ByteArray(200); val k = so.getInputStream().read(b)
                        String(b, 0, maxOf(0, k)).lineSequence().firstOrNull()?.trim() ?: "sin respuesta"
                    }
                } catch (e: Throwable) { "falló: ${e.javaClass.simpleName} ${e.message ?: ""}" }
                log("prueba desde la red ($n ${a.hostAddress}:$port) → $r")
            }
        }, "airplay-selftest").start()
    }

    /** Looks for our own announcement the way an iPhone would, and reports what it carries. */
    private fun lookOwn() {
        val nm = nsd ?: return
        for (type in listOf("_raop._tcp", "_airplay._tcp")) {
            val dl = object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(t: String) {}
                override fun onDiscoveryStopped(t: String) {}
                override fun onStartDiscoveryFailed(t: String, e: Int) { log("búsqueda propia $type falló ($e)") }
                override fun onStopDiscoveryFailed(t: String, e: Int) {}
                override fun onServiceLost(s: NsdServiceInfo) {}
                override fun onServiceFound(s: NsdServiceInfo) {
                    if (!s.serviceName.contains(name())) { log("en la red ($type): ${s.serviceName}"); return }
                    try {
                        nm.resolveService(s, object : NsdManager.ResolveListener {
                            override fun onResolveFailed(x: NsdServiceInfo, e: Int) { log("visto en la red ($type) ${x.serviceName}, sin resolver ($e)") }
                            override fun onServiceResolved(x: NsdServiceInfo) {
                                val keys = x.attributes.keys.sorted()
                                val ft = x.attributes["features"] ?: x.attributes["ft"]
                                log("visto en la red ($type) ${x.serviceName} → ${x.host?.hostAddress}:${x.port} · TXT ${keys.size} claves" +
                                    (ft?.let { " · features=${String(it)}" } ?: "") + " · " + keys.joinToString(","))
                            }
                        })
                    } catch (e: Throwable) { log("resolver $type: $e") }
                }
            }
            try { nm.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, dl) } catch (e: Throwable) { log("búsqueda propia $type: $e") }
            main.postDelayed({ try { nm.stopServiceDiscovery(dl) } catch (e: Throwable) {} }, 8000)
        }
    }

    private fun unannounce() {
        val nm = nsd
        for (l in regs) try { nm?.unregisterService(l) } catch (e: Throwable) {}
        regs.clear()
        try { multicast?.release() } catch (e: Throwable) {}
        multicast = null
    }

    /** The network came back (standby, Wi-Fi reconnect): the announcement again, so senders find the TV. */
    fun networkBack() {
        val info = lastInfo ?: return
        if (running) main.post { announce(info) }
    }

    private var netCb: android.net.ConnectivityManager.NetworkCallback? = null
    private fun watchNetwork() {
        val c = ctx ?: return
        if (netCb != null) return
        val cm = c.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        val cb = object : android.net.ConnectivityManager.NetworkCallback() {
            var seen = false
            override fun onAvailable(network: android.net.Network) { if (seen) { log("red de vuelta: anuncio otra vez"); networkBack() }; seen = true }
        }
        netCb = cb
        try { cm.registerDefaultNetworkCallback(cb) } catch (e: Throwable) {}
    }

    private fun wifiLowLatency(on: Boolean) {
        val c = ctx ?: return
        try {
            if (on && lowLatency == null) {
                val wifi = c.getSystemService(Context.WIFI_SERVICE) as WifiManager
                val mode = if (android.os.Build.VERSION.SDK_INT >= 29) WifiManager.WIFI_MODE_FULL_LOW_LATENCY else WifiManager.WIFI_MODE_FULL_HIGH_PERF
                lowLatency = wifi.createWifiLock(mode, "encore-airplay-ll").apply { setReferenceCounted(false); acquire() }
            } else if (!on) { lowLatency?.release(); lowLatency = null }
        } catch (e: Throwable) {}
    }

    /** One line for the diagnostics. */
    fun status(): String {
        val k = try { if (running) AirPlayNative.clock() else null } catch (e: Throwable) { null }
        val clock = k?.let { " · cola ${it[3] * 1000 / maxOf(1, it[6])} ms · vacíos ${it[4]} · ajustes ${it[5]} · ${if (it[7] == 1L) "sonando" else "esperando"}" } ?: ""
        val pin = service?.optString("pin").orEmpty()
        return (if (running && pin.isNotEmpty()) "PIN para el iPhone: $pin · " else "") + (if (running) "encendido como \"${name()}\" · ${engineName()}" else "apagado") + (if (connected.isNotEmpty()) " · conectado $connected" else "") +
            clock + " · puertos PTP $ports" + (if (lastError.isNotEmpty()) " · último error: $lastError" else "")
    }
}

package com.megarohas.amtv.airplay

/**
 * libairplay.so (rust/airplay): the AirPlay receiver. Its events come to [Listener.onEvent] on the library's own
 * threads — kinds: session (n1 rate, n2 channels), meta (a title, b artist, c album, n1 duration ms), progress
 * (c frames played then, n1 start, n2 current, n3 end — RTP at 44.1 kHz), volume (n1 dB×100, n2 gain×1000),
 * flush, remote (n1 commands), connected / disconnected (a address), error (a message).
 */
object AirPlayNative {
    interface Listener {
        fun onEvent(kind: String, a: String, b: String, c: String, n1: Long, n2: Long, n3: Long)
        fun onArt(bytes: ByteArray)
    }

    /** Whether the library could be loaded (it is an optional part: without it there is no receiver). */
    val loaded: Boolean by lazy { try { System.loadLibrary("airplay"); true } catch (e: Throwable) { false } }

    /** [mode] 1 AirPlay 1, 2 AirPlay 2; [storeDir] where pairing keys are kept. */
    @JvmStatic external fun start(name: String, hwaddr: ByteArray, port: Int, mode: Int, storeDir: String, listener: Listener): String
    @JvmStatic external fun stop()
    /** 0 play, 1 pause, 2 next, 3 previous, 4 stop. */
    @JvmStatic external fun command(cmd: Int): Boolean
    /** [frames out, presented position, its time ns, queued, underruns, stuffed, rate, playing]. */
    @JvmStatic external fun clock(): LongArray
    @JvmStatic external fun probePorts(): String
}

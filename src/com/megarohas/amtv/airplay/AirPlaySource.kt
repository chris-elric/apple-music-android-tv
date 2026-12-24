package com.megarohas.amtv.airplay

import android.os.Handler
import android.os.Looper
import com.megarohas.amtv.data.Api
import com.megarohas.amtv.data.Images
import com.megarohas.amtv.data.Prefs
import com.megarohas.amtv.data.Res
import com.megarohas.amtv.data.Task
import com.megarohas.amtv.ui.Playback
import com.megarohas.amtv.ui.Timeline
import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer

/**
 * AirPlay as a source for the app's own screens: when a sender starts, Now Playing shows it as if the app were
 * playing it — the song is looked up in the Apple Music catalogue by title, artist, album and length, so the
 * lyrics (word by word), their translation, the sharp cover and the animated cover are the same as for the app's
 * own music. Not found (another app's sound, a podcast, a file of one's own): what AirPlay sends — its title and
 * cover — in the same design, without lyrics.
 *
 * The time shown (and the lyrics' clock) runs on the audio really leaving the TV: the sender's progress, moved on
 * by the frames the TV has played since, minus what is still queued, plus the latency the sender works with
 * (AirPlay 1: two seconds ahead) and the user's own adjustment ("Retraso del audio").
 */
object AirPlaySource : Playback.External {
    private val main = Handler(Looper.getMainLooper())
    private var key = ""
    private var lookupSeq = 0
    /** The catalogue's song found for [key] (kept while the same song plays: no flicker back to AirPlay's own). */
    private var matched: Res? = null
    private var artSig = 0
    private var searchedKey = ""
    private var base = -1.0          // seconds at the progress mark
    private var baseFrames = 0L      // frames played at the mark
    private var lastFrames = -1L
    private var stillSince = 0L

    /** The TV's own pause (engine 3 can't reach the sender, so it holds the output here). */
    private var held = false
    override fun play() { held = false; send(0) }
    override fun pause() { if (AirPlay.mode() == 3) held = true; send(1) }
    override fun next() { send(2) }
    override fun prev() { send(3) }

    private fun send(c: Int) {
        Thread({ val ok = try { AirPlayNative.command(c) } catch (e: Throwable) { false }
            if (!ok) AirPlay.log(if (AirPlay.mode() == 3) "orden $c: este motor no puede mandarle órdenes al iPhone" else "el iPhone no aceptó la orden $c (sin control remoto)") }, "airplay-cmd").start()
    }

    fun install() { AirPlay.onChange = { kind -> changed(kind) } }

    private fun changed(kind: String) {
        when (kind) {
            "session" -> { ensureStarted(); tick() }
            "meta", "art" -> { if (AirPlay.track != null) { ensureStarted(); resolve() } }
            "progress" -> mark()
            "flush" -> { Playback.externalTime(Playback.time, false) }
            "disconnected" -> { held = false; matched = null; artSig = 0; searchedKey = ""; main.removeCallbacks(ticker); key = ""; base = -1.0; Playback.externalEnd() }
        }
    }

    // --- The song ------------------------------------------------------------------------------------------------

    /** What AirPlay itself says, as an item the screens understand (its cover kept where the image cache looks). */
    private fun basic(): Res {
        val t = AirPlay.track
        val art = AirPlay.art
        val attrs = JSONObject()
            .put("name", t?.title?.ifBlank { null } ?: "AirPlay")
            .put("artistName", t?.artist ?: AirPlay.connected)
            .put("albumName", t?.album ?: "")
            .put("durationInMillis", t?.durationMs ?: 0)
        if (art != null) {
            val u = "airplay://cover/${art.size}-${art.contentHashCode()}"
            Images.put(u, art)
            attrs.put("artwork", JSONObject().put("url", u).put("width", 600).put("height", 600))
        }
        return Res(JSONObject().put("id", "airplay.${key.hashCode()}").put("type", "songs").put("attributes", attrs))
    }

    private fun ensureStarted() {
        if (Playback.external === this) return
        key = keyOf()
        Playback.externalStart(this, basic())
        main.removeCallbacks(ticker); main.post(ticker)
    }

    private fun keyOf(): String = AirPlay.track?.let { "${it.title}|${it.artist}|${it.album}" } ?: "?"

    private fun norm(s: String): String = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "").replace(Regex("\\(.*?\\)|\\[.*?]| - .*$"), "").replace(Regex("[^a-z0-9]+"), " ").trim()

    /** The catalogue's own song for what is playing (best match on title, artist, album and length). */
    private fun resolve() {
        val t = AirPlay.track ?: return
        val k = keyOf()
        val newSong = k != key
        val sig = AirPlay.art?.let { it.size * 31 + it.contentHashCode() } ?: 0
        // The phone repeats its metadata and cover on every pause, queue change or seek: the same song changes
        // nothing on screen (the cover reloaded at each of them before).
        if (!newSong && searchedKey == k && (matched != null || sig == artSig)) return
        artSig = sig
        key = k
        if (newSong) { matched = null; base = -1.0 }
        Playback.externalItem(basic())                  // at once: AirPlay's own title and cover
        if (searchedKey == k) return                    // only the cover arrived: no new search
        if (t.title.isBlank()) return
        searchedKey = k
        val seq = ++lookupSeq
        Task.run {
            val term = listOf(t.title, t.artist).filter { it.isNotBlank() }.joinToString(" ")
            val r = Api.get("/v1/catalog/${Api.sf()}/search", mapOf("term" to term, "types" to "songs", "limit" to 10)).await()
            val songs = r.optJSONObject("results")?.optJSONObject("songs")?.optJSONArray("data") ?: JSONArray()
            var best: Res? = null; var bestScore = -1
            for (i in 0 until songs.length()) {
                val s = Res(songs.getJSONObject(i))
                var sc = 0
                if (norm(s.s("name")) == norm(t.title)) sc += 4 else if (norm(s.s("name")).startsWith(norm(t.title))) sc += 2
                if (norm(s.s("artistName")).contains(norm(t.artist).take(12))) sc += 3
                if (t.album.isNotBlank() && norm(s.s("albumName")) == norm(t.album)) sc += 2
                val d = s.a.optLong("durationInMillis", 0)
                if (t.durationMs > 0 && d > 0 && kotlin.math.abs(d - t.durationMs) < 2500) sc += 3
                if (sc > bestScore) { bestScore = sc; best = s }
            }
            if (bestScore >= 6) best else null
        }.then { found ->
            if (seq != lookupSeq || Playback.external !== this) return@then
            if (found != null) { matched = found; Playback.externalItem(found); Timeline.add("airplay: encontrada en el catálogo: ${found.s("name")} — ${found.s("artistName")}") }
            else Timeline.add("airplay: no está en el catálogo, se muestra lo que manda el iPhone")
        }.catch { e -> Timeline.add("airplay: búsqueda en el catálogo falló: ${e.message ?: e.javaClass.simpleName}") }
    }

    // --- The clock -------------------------------------------------------------------------------------------------

    /** Seconds the sender sends ahead of the moment it reports: AirPlay 1 about two; AirPlay 2 realtime about half
     *  (its shorter latency); the buffered engines report what was really handed to the output, so none. */
    private fun senderLatency(): Double = when { AirPlay.mode() == 1 -> 2.0; AirPlay.realtime() -> 0.5; else -> 0.0 }

    private fun mark() {
        val p = AirPlay.progress ?: return
        val k = try { AirPlayNative.clock() } catch (e: Throwable) { return }
        val rate = maxOf(1L, k[6]).toDouble()
        val queued = k[3] / rate
        base = (p[1] - p[0]).toDouble() / 44100.0 + senderLatency() - queued
        baseFrames = k[0]
        val dur = (p[2] - p[0]).toDouble() / 44100.0
        if (dur > 1) Playback.externalTime(maxOf(0.0, base), true, dur)
    }

    private val ticker = object : Runnable {
        override fun run() {
            tick()
            if (Playback.external === this@AirPlaySource) main.postDelayed(this, 250)
        }
    }

    private fun tick() {
        val k = try { AirPlayNative.clock() } catch (e: Throwable) { return }
        val rate = maxOf(1L, k[6]).toDouble()
        val frames = k[0]
        val now = android.os.SystemClock.uptimeMillis()
        // playing: frames moving and the output not waiting to fill
        if (frames != lastFrames) stillSince = now
        lastFrames = frames
        val playing = k[7] == 1L && now - stillSince < 600 && !AirPlay.paused && !held
        val adjust = Prefs.int("airplayDelay") / 1000.0
        val sec = if (base >= 0) base + (frames - baseFrames) / rate - adjust else Playback.time
        Playback.externalTime(sec, playing)
    }
}

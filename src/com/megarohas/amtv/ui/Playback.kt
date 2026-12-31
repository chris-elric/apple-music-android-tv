package com.megarohas.amtv.ui

import com.megarohas.amtv.data.Api
import com.megarohas.amtv.data.Async
import com.megarohas.amtv.data.Prefs
import com.megarohas.amtv.data.Res
import com.megarohas.amtv.data.Session
import com.megarohas.amtv.data.Task
import com.megarohas.amtv.data.t
import com.megarohas.amtv.player.NativePlayer
import org.json.JSONObject

/**
 * The play queue on the built-in player (tv_core.js T.nat): items in the order they will play and the position of
 * the one playing. Shuffle shuffles the songs still to come once and keeps that order (so Previous/Next walk it);
 * turning it off goes back to the original order from the song playing. Play Next / Play Later insert here.
 * States as MusicKit's: 0 none, 1 loading, 2 playing, 3 paused.
 */
object Playback {
    enum class Ev { ITEM, QUEUE, STATE, TIME }
    /** The words inside the playing song's own file (an upload's lyrics tag): item id → text. */
    var fileLyrics: Pair<String, String>? = null
    var onFileLyrics: (() -> Unit)? = null

    lateinit var player: NativePlayer
    private val listeners = HashMap<Ev, MutableList<() -> Unit>>()

    var active = false
        private set
    var state = 0
        private set
    var time = 0.0
        private set
    var duration = 0.0
        private set
    var item: Res? = null
        private set
    var noAtmos = false
        private set
    var items: List<Res> = emptyList()
        private set
    var position = 0
        private set
    var repeat = 0                     // 0 off, 1 one, 2 all
    private var shuffleOn = 0
    private var orig: List<Res> = emptyList()
    private var seekAfter: Double? = null
    /** Something started playing (the interface goes to Now Playing). */
    var onPlay: ((Res) -> Unit)? = null

    fun on(ev: Ev, fn: () -> Unit): () -> Unit {
        listeners.getOrPut(ev) { ArrayList() }.add(fn)
        return { listeners[ev]?.remove(fn) }
    }

    // --- Another source of sound (AirPlay): the same screens, its own controls --------------------------------

    /** Controls of an outside source: play, pause, next, previous (AirPlay sends them to the iPhone). */
    interface External {
        fun play(); fun pause(); fun next(); fun prev()
    }
    /** The outside source playing now (AirPlay), else null. */
    var external: External? = null
        private set

    /** An outside source starts: what the app played stops, and the screens show [x] as playing. */
    fun externalStart(src: External, x: Res) {
        if (active && external == null) try { player.stop() } catch (e: Exception) {}
        external = src
        active = true
        station = null
        items = listOf(x); orig = items; position = 0; item = x
        state = 2; time = 0.0
        duration = x.a.optLong("durationInMillis", 0) / 1000.0
        emit(Ev.ITEM); emit(Ev.QUEUE); emit(Ev.STATE)
        onPlay?.invoke(x)
    }

    /** The outside source's song changed (or became better known, e.g. found in the catalogue). */
    fun externalItem(x: Res) {
        if (external == null) return
        val same = item?.id == x.id
        items = listOf(x); orig = items; position = 0; item = x
        val d = x.a.optLong("durationInMillis", 0) / 1000.0
        if (d > 0) duration = d
        if (!same) emit(Ev.ITEM)
        emit(Ev.QUEUE)
    }

    /** Where the outside source is (seconds), and whether it is playing. */
    fun externalTime(sec: Double, playing: Boolean, dur: Double = 0.0) {
        if (external == null) return
        time = maxOf(0.0, sec)
        if (dur > 0) duration = dur
        val st = if (playing) 2 else 3
        if (st != state) { state = st; emit(Ev.STATE) }
        emit(Ev.TIME)
    }

    /** The outside source ended: nothing plays. */
    fun externalEnd() {
        if (external == null) return
        external = null
        active = false
        state = 0
        emit(Ev.STATE)
    }

    /** Developer bench only: a song shown as playing, without sound. */
    internal fun debugItem(r: Res) { item = r; emit(Ev.ITEM) }
    internal fun debugQueue(l: List<Res>) { items = l; position = 0; repeat = 1; item = l.first(); emit(Ev.ITEM); emit(Ev.QUEUE) }
    private fun emit(ev: Ev) { listeners[ev]?.toList()?.forEach { try { it() } catch (e: Exception) { android.util.Log.w("amtv.ui", "listener", e) } } }

    var shuffle: Int
        get() = shuffleOn
        set(v0) {
            val v = if (v0 != 0) 1 else 0
            if (v == shuffleOn) return
            shuffleOn = v
            val list = items
            if (list.isEmpty()) return
            val cur = list.getOrNull(position)
            if (v == 1) {
                orig = list.toList()
                items = list.subList(0, position + 1) + list.drop(position + 1).shuffled()
            } else {
                val back = if (orig.isNotEmpty()) orig + list.filter { it !in orig } else list.toList()
                items = back
                position = maxOf(0, back.indexOf(cur))
            }
            emit(Ev.QUEUE)
        }

    /** The station playing (its songs come a few at a time from Apple), else null. */
    var station: Res? = null
        private set
    private var refilling = false
    private var stationSeq = 0

    /** A new queue starting with items[index]; with shuffle on, that song first and the rest shuffled. */
    fun playQueue(list0: List<Res>, index: Int, from: Res? = null) {
        if (external != null) { external?.pause(); external = null }   // the app's own music takes over from AirPlay
        val list = list0.filter { it.hasAttrs || it.id.isNotEmpty() }
        if (list.isEmpty()) return
        station = from
        stationSeq++
        refilling = false
        val i = index.coerceIn(0, list.size - 1)
        orig = list.toList()
        if (shuffleOn == 1) { items = listOf(list[i]) + list.filterIndexed { k, _ -> k != i }.shuffled(); position = 0 }
        else { items = list.toList(); position = i }
        start(position)
    }

    /** Plays items[i] (the queue itself stays as it is). */
    fun start(i: Int) {
        val x = items.getOrNull(i) ?: return
        Timeline.first("nat-ask", "canción (nativo): pedida")
        active = true
        noAtmos = false
        position = i
        item = x
        state = 1
        time = 0.0
        duration = x.a.optLong("durationInMillis", 0) / 1000.0
        val req = JSONObject()
            .put("id", x.id)
            .put("catalogId", x.catalogId)
            .put("purchasedId", x.a.optJSONObject("playParams")?.optString("purchasedId").orEmpty())
            .put("type", x.type)
            .put("storefront", Api.sf())
            .put("devToken", Session.dev)
            .put("userToken", Session.user)
            .put("dolbyAtmos", Prefs.bool("atmos"))
            .put("audioQuality", Prefs.str("audioQuality").ifEmpty { "aac_256" })
        player.playAudio(req.toString())
        emit(Ev.ITEM); emit(Ev.QUEUE); emit(Ev.STATE)
        onPlay?.invoke(x)
        if (station != null && position >= items.size - 3) refill()
    }

    /** A station's next songs (POST /v1/me/stations/next-tracks/<id>, as MusicKit asks for them). */
    fun stationTracks(id: String): List<Res> =
        Res.data(Api.request("POST", "/v1/me/stations/next-tracks/$id", mapOf("limit" to 10)))
            .filter { it.isSong || it.type == "songs" }

    /** More songs for the station playing, added at the end of the queue (then [then], e.g. play the next one). */
    private fun refill(then: (() -> Unit)? = null) {
        val st = station ?: return
        if (refilling) return
        refilling = true
        val seq = stationSeq
        Task.run { stationTracks(st.id) }.then { more ->
            if (seq != stationSeq) return@then
            refilling = false
            val known = items.map { it.id }.toHashSet()
            val add = more.filter { it.id !in known }
            if (add.isNotEmpty()) { items = items + add; orig = orig + add; emit(Ev.QUEUE) }
            then?.invoke()
        }.catch { e ->
            if (seq == stationSeq) refilling = false
            android.util.Log.w("amtv.ui", "station refill: $e")
        }
    }

    fun play() { external?.let { it.play(); return }; if (active) player.play() }
    fun pause() { external?.let { it.pause(); return }; if (active) player.pause() }
    fun toggle() { if (state == 2) pause() else play() }

    fun seekTo(sec: Double) {
        if (external != null) return                       // AirPlay can't be moved from the receiver
        time = maxOf(0.0, sec)
        player.seekToMs(Math.round(time * 1000))
        emit(Ev.TIME)
    }

    /** [ended]: the song finished by itself (Repeat One plays it again; Next pressed moves on regardless). */
    fun next(ended: Boolean = false) {
        external?.let { if (!ended) it.next(); return }
        if (items.isEmpty()) return
        var n = position + 1
        if (ended && repeat == 1) n = position
        else if (n >= items.size) {
            if (station != null) { refill { if (position + 1 < items.size) start(position + 1) }; return }
            if (repeat != 2) {
                if (ended) { state = 3; emit(Ev.STATE) }
                return
            }
            n = 0
            if (shuffleOn == 1) { items = items.shuffled(); emit(Ev.QUEUE) }
        }
        start(n)
    }

    fun prev() {
        external?.let { it.prev(); return }
        if (time > 8) { seekTo(0.0); return }
        if (position > 0) start(position - 1) else seekTo(0.0)
    }

    /** Play Next (later = false) or at the end of the queue. */
    fun insert(list: List<Res>, later: Boolean) {
        if (list.isEmpty()) return
        items = if (later) items + list else items.subList(0, minOf(items.size, position + 1)) + list + items.drop(position + 1)
        if (shuffleOn == 1 && orig.isNotEmpty()) {
            orig = if (later) orig + list else {
                val at = orig.indexOf(items[position])
                orig.subList(0, at + 1) + list + orig.drop(at + 1)
            }
        }
        emit(Ev.QUEUE)
    }

    fun stop() {
        if (!active) return
        active = false
        state = 0
        player.stop()
        emit(Ev.STATE)
    }

    /** Song → its music video → back: what was playing, to start again at the same song and second. */
    class Snapshot(val items: List<Res>, val pos: Int, val t: Double)

    fun snapshot(): Snapshot? = if (item == null) null else Snapshot(items.toList(), position, time)

    fun restore(s: Snapshot?) {
        if (s == null || s.items.getOrNull(s.pos) == null) return
        items = s.items
        seekAfter = if (s.t > 2) s.t else null
        start(s.pos)
    }

    /** The player's events (NativePlayer → MainActivity). */
    fun onEvent(ev: JSONObject) {
        if (!active || external != null) return
        when (ev.optString("type")) {
            "state" -> {
                val playing = ev.optBoolean("playing")
                state = if (playing) 2 else 3
                if (playing) Timeline.first("nat-play", "canción (nativo): suena")
                val sa = seekAfter
                if (playing && sa != null) { seekAfter = null; Async.later(150) { seekTo(sa) } }
                emit(Ev.STATE)
            }
            "progress" -> {
                time = ev.optLong("pos") / 1000.0
                val d = ev.optLong("dur")
                if (d > 0) duration = d / 1000.0
                emit(Ev.TIME)
            }
            "ended" -> next(true)
            "lyrics" -> if (item?.id == ev.optString("id")) { fileLyrics = ev.optString("id") to ev.optString("text"); onFileLyrics?.invoke() }
            "fallback" -> {
                noAtmos = true
                if (ev.has("pos")) time = ev.optLong("pos") / 1000.0
                emit(Ev.ITEM)
                Notice.show(
                    Notice.atmosToAac(),
                    t("Dolby Atmos недоступен для этой песни"),
                    if (ev.optString("reason") == "fairplay") t("Apple отдаёт Atmos этой песни только своим устройствам (FairPlay) — играем в AAC")
                    else t("Продолжаем в AAC с того же места"),
                )
            }
            "error" -> if (ev.optString("reason") == "nostream") { state = 3; emit(Ev.STATE); Tv.toast(t("Не получилось включить: ") + ev.optString("message")) }
            else if (item?.id?.startsWith("i.") == true) Tv.toast(t("Не получилось включить: ") + ev.optString("message").take(140))
            else if (state == 1) { /* the player tries its own fallbacks; the stats panel shows the error */ }
        }
    }
}

/** The start timeline (developer options): "+<s> s  <what>", the last 120 lines. */
object Timeline {
    private val t0 = android.os.SystemClock.elapsedRealtime()
    val list = ArrayList<String>()
    private val once = HashSet<String>()

    @Synchronized
    fun add(m: String) {
        list.add("+" + String.format(java.util.Locale.US, "%.1f", (android.os.SystemClock.elapsedRealtime() - t0) / 1000.0) + " s  " + m)
        while (list.size > 120) list.removeAt(0)
    }

    @Synchronized
    fun first(k: String, m: String) { if (once.add(k)) add(m) }
}

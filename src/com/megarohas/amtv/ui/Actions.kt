package com.megarohas.amtv.ui

import com.megarohas.amtv.data.Api
import com.megarohas.amtv.data.Async
import com.megarohas.amtv.data.Res
import com.megarohas.amtv.data.Task
import com.megarohas.amtv.data.t

/** What OK and a held OK do on anything (tv_core.js activate, play, itemMenu, playNext, favourites, library). */
object Actions {
    private val QUEUE_KEY = mapOf(
        "albums" to "album", "library-albums" to "album", "playlists" to "playlist", "library-playlists" to "playlist",
        "songs" to "song", "library-songs" to "song", "stations" to "station", "music-videos" to "musicVideo",
    )

    /** What OK on a card does, by resource type. */
    fun activate(x: Res) {
        val ty = x.type
        when {
            ty == "music-videos" || ty == "library-music-videos" -> Tv.open("video", mapOf("item" to x))
            x.isSong || x.isStation -> play(x)
            ty.contains("albums") -> Tv.open("album", mapOf("item" to x))
            ty.contains("playlists") -> Tv.open("playlist", mapOf("item" to x))
            ty.contains("artists") -> Tv.open("artist", mapOf("item" to x))
            Regex("rooms|groupings|multirooms|curators|editorial-elements").containsMatchIn(ty) -> Tv.open("room", mapOf("item" to x))
            else -> Tv.toast(t("Это пока не открывается: ") + ty)
        }
    }

    /** The songs of anything playable: a song is itself; an album or playlist, all its tracks (videos left out). */
    fun songsOf(x: Res): List<Res> {
        if (x.isSong) return listOf(x)
        val lib = x.isLibrary
        val kind = if (x.type.contains("albums")) "albums" else "playlists"
        var next: String? = (if (lib) "/v1/me/library/" else "/v1/catalog/{sf}/") + kind + "/" + x.id + "/tracks"
        val out = ArrayList<Res>()
        var guard = 0
        while (next != null && guard++ < 60) {
            val r = Api.get(next, if (next.contains("offset")) emptyMap() else mapOf("limit" to 100)).await()
            out.addAll(Res.data(r))
            next = r.optString("next").takeIf { it.isNotEmpty() }
        }
        return out.filter { !it.isVideo }
    }

    /** x: a resource to play; [startWith] a track index in an album/playlist; [shuffle] starts shuffled. */
    fun play(x: Res, startWith: Int? = null, shuffle: Boolean = false, el: FItem? = Tv.cur) {
        if (x.isVideo) { Tv.open("video", mapOf("item" to x)); return }
        if (QUEUE_KEY[x.type] == null) { Tv.toast(t("Не умею играть ") + x.type); return }
        if (x.isStation) { playStation(x, el); return }
        Tv.busy(true, el)
        Task.run { songsOf(x) }.then { songs ->
            Tv.busy(false, el)
            if (songs.isEmpty()) { Tv.toast(t("Не получилось включить")); return@then }
            Playback.shuffle = if (shuffle) 1 else 0
            val at = if (shuffle && startWith == null) (songs.indices).random() else (startWith ?: 0)
            Playback.playQueue(songs, at)
        }.catch { e ->
            Tv.busy(false, el)
            Tv.toast(t("Не получилось включить: ") + Res.plain(e.toString()))
        }
    }

    /**
     * A station: its first songs from Apple, then more as the queue runs low (Playback.refill). Live radio (Apple Music 1
     * and the like) is a broadcast stream, not songs: not playable here yet.
     */
    fun playStation(x: Res, el: FItem? = Tv.cur) {
        if (x.a.optBoolean("isLive")) { Tv.toast(t("Прямой эфир пока не поддерживается")); return }
        Tv.busy(true, el)
        Task.run { Playback.stationTracks(x.id) }.then { songs ->
            Tv.busy(false, el)
            if (songs.isEmpty()) { Tv.toast(t("Не получилось включить")); return@then }
            Playback.shuffle = 0
            if (Playback.repeat == 1) Playback.repeat = 0
            Playback.playQueue(songs, 0, x)
        }.catch { e ->
            Tv.busy(false, el)
            val live = (e as? com.megarohas.amtv.data.ApiError)?.status in listOf(400, 404, 422)
            Tv.toast(if (live) t("Прямой эфир пока не поддерживается") else t("Не получилось включить: ") + Res.plain(e.toString()))
        }
    }

    /** A list of songs from the chosen one (shelves, track lists). */
    fun playSongs(songs: List<Res>, i: Int) {
        val chosen = songs.getOrNull(i) ?: return
        if (chosen.isVideo) { Tv.open("video", mapOf("item" to chosen)); return }
        val list = songs.filter { !it.isVideo }                  // a playlist's music videos are not songs
        Playback.playQueue(list, maxOf(0, list.indexOf(chosen)))
    }

    fun playNext(x: Res, later: Boolean = false) {
        Task.run { songsOf(x) }.then { list ->
            if (Playback.active) Playback.insert(list, later) else Playback.playQueue(list, 0)
            Tv.toast(if (later) t("Добавлено в конец очереди") else t("Сыграет следующим"))
        }.catch { e -> Tv.toast(t("Не получилось: ") + Res.plain(e.toString())) }
    }

    /** A held OK on anything playable. */
    fun itemMenu(x: Res, extra: List<Tv.MenuItem> = emptyList()) {
        val items = ArrayList<Tv.MenuItem>()
        items.add(Tv.MenuItem(t("Слушать")) { play(x) })
        if (Regex("albums|playlists").containsMatchIn(x.type)) items.add(Tv.MenuItem(t("Перемешать")) { play(x, shuffle = true) })
        if (QUEUE_KEY[x.type] != null && x.type != "stations") {
            items.add(Tv.MenuItem(t("Сыграть следующим")) { playNext(x) })
            items.add(Tv.MenuItem(t("В конец очереди")) { playNext(x, true) })
        }
        if (x.type in setOf("songs", "albums", "playlists", "music-videos")) items.add(Tv.MenuItem(t("Добавить в медиатеку")) { addToLibrary(x) })
        if (x.type == "songs") items.add(Tv.MenuItem(t("Станция по песне")) { play(Res(org.json.JSONObject().put("type", "stations").put("id", "ra." + x.id))) })
        items.addAll(extra)
        Tv.menu(x.title, items)
    }

    fun addToLibrary(x: Res) {
        val el = Tv.cur
        Tv.busy(true, el)
        Api.send("POST", "/v1/me/library", mapOf("ids[" + x.type + "]" to x.id)).then {
            Api.forget("/v1/me/library")
            Tv.toast(t("Добавлено в медиатеку"))
        }.catch { e -> Tv.toast(t("Не получилось добавить: ") + Res.plain(e.toString())) }.always { Tv.busy(false, el) }
    }

    /** Favourites as Apple's site keeps them: personalRating 1. */
    fun isFavorite(id: String, type: String = "songs"): Task<Boolean> = Api.send("GET", "/v1/catalog/{sf}/$type", mapOf("ids" to id, "fields[$type]" to "personalRating,inFavorites", "extend" to if (type == "songs") null else "inFavorites"))
        .map { j -> j?.optJSONArray("data")?.optJSONObject(0)?.optJSONObject("attributes")?.let { it.optInt("personalRating") == 1 || it.optBoolean("inFavorites") } == true }

    fun setFavorite(id: String, on: Boolean, type: String = "songs"): Task<org.json.JSONObject?> = Api.send(if (on) "POST" else "DELETE", "/v1/me/favorites", mapOf("ids[$type]" to id))

    // ---- resting on a card: its page is fetched ahead (350 ms); animated thumbnails come in a later stage
    private var dwellT: Runnable? = null
    private var motionT: Runnable? = null

    /** Focus resting on a card: its first requests (350 ms); with Animated thumbnails, its motion cover (900 ms). */
    fun dwell(x: Res, el: FItem) {
        Async.cancel(dwellT)
        Async.cancel(motionT)
        dwellT = Async.later(350) { prefetch(x) }
        if (el !is CardItem || !com.megarohas.amtv.data.Prefs.bool("motionUi") || !Regex("albums|playlists").containsMatchIn(x.type)) return
        motionT = Async.later(900) {
            Motion.find(x, false).then { url ->
                if (url == null || Tv.cur !== el) return@then
                val host = el.art.parent as android.view.ViewGroup
                val mv = MotionView(el.context, Theme.dp(14f))
                host.addView(mv, host.indexOfChild(el.art) + 1, android.widget.FrameLayout.LayoutParams(el.art.width, el.art.height))
                mv.play(url, "thumb")
                Tv.unfocus = { mv.stop(); host.removeView(mv) }
                Tv.unfocusEl = el
            }
        }
    }

    /** The same first requests the album/playlist pages make (same keys → served from the cache). */
    fun prefetch(x: Res) {
        if (x.type == "albums" && x.id.matches(Regex("\\d+"))) {
            Api.get("/v1/catalog/{sf}/albums/" + x.id, mapOf("include" to "artists"))
            Api.get("/v1/catalog/{sf}/albums/" + x.id + "/tracks", mapOf("limit" to 100, "extend" to "popularity"))
        } else if (x.type == "playlists" || x.type == "library-playlists") {
            val lib = x.id.startsWith("p.")
            val base = if (lib) "/v1/me/library/playlists/" + x.id else "/v1/catalog/{sf}/playlists/" + x.id
            Api.get(base, emptyMap())
            Api.get("$base/tracks", if (lib) mapOf("limit" to 100, "include" to "catalog") else mapOf("limit" to 100))
        }
    }
}

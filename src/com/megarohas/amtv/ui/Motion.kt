package com.megarohas.amtv.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.SurfaceTexture
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewOutlineProvider
import com.megarohas.amtv.data.Api
import com.megarohas.amtv.data.Async
import com.megarohas.amtv.data.Lyrics
import com.megarohas.amtv.data.Net
import com.megarohas.amtv.data.Prefs
import com.megarohas.amtv.data.Res
import com.megarohas.amtv.data.Session
import com.megarohas.amtv.data.Task
import com.megarohas.amtv.media.MotionClips
import org.json.JSONObject
import java.text.Normalizer
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Animated covers and stills (tv_lyrics.js T.art2 / T.motionUi): the exact edition's album is found through the
 * catalogues of four stores, its motion cover read from the API (editorialVideo) or, if the API can't answer, its
 * web page; the clip is downloaded once into an MP4 on disk (MotionClips) at the size the place needs, and looped
 * muted by a light MediaPlayer on a TextureView. The sharpest still of the same edition replaces the cover.
 */
object Motion {
    // ---------------------------------------------------------------- the exact edition

    private fun fold(s: String) = Normalizer.normalize(s, Normalizer.Form.NFKD).lowercase().replace(Regex("\\p{M}+"), "")
    private fun alnum(s: String?) = fold(s ?: "").replace(Regex("[^\\p{L}\\p{N}]+"), "")
    private val EDITION = Regex("deluxe|expanded|edition|version|remaster|anniversary|bonus|special|collector|explicit|clean|complete|extended|platinum|super")
    private fun albumKey(v: String) = alnum(Regex("[(\\[][^)\\]]*[)\\]]").replace(fold(v)) { m -> if (EDITION.containsMatchIn(m.value)) "" else m.value }
        .replace(Regex("-\\s*(single|ep)\\s*$"), ""))
    private fun isSingle(v: String) = Regex("-\\s*(single|ep)\\s*$").containsMatchIn(fold(v).trim())
    private fun baseTitle(v: String) = alnum(v.replace(Regex("[(\\[]\\s*(?:feat\\.?|ft\\.?|featuring|with)\\b[^)\\]]*[)\\]]", RegexOption.IGNORE_CASE), ""))
    private val VNOISE = Regex("[\\[(][^\\])]*(?:feat|ft\\.?|remaster|version|edit|mix|live|acoustic|instrumental|karaoke)[^\\])]*[\\])]", RegexOption.IGNORE_CASE)
    private val VTRAIL = Regex("\\s*[-–—:]\\s*(?:\\d{4}\\s+)?(?:remaster(?:ed)?|version|edit|mix|live|acoustic|instrumental|karaoke|radio).*?$", RegexOption.IGNORE_CASE)
    private fun versionTag(t: String) = alnum((VNOISE.findAll(t).map { it.value } + VTRAIL.findAll(t).map { it.value }).joinToString(" "))
    private fun credits(artist: String, title: String): Set<String> {
        val feat = Regex("[(\\[]\\s*(?:feat\\.?|ft\\.?|featuring|with)\\s+([^)\\]]*)[)\\]]", RegexOption.IGNORE_CASE).findAll(title).joinToString(",") { it.groupValues[1] }
        return "$artist,$feat".split(Regex("\\s*(?:,|&|\\band\\b|\\bx\\b|\\bfeat\\.?\\b|\\bft\\.?\\b|\\bfeaturing\\b|\\bwith\\b|/)\\s*", RegexOption.IGNORE_CASE))
            .map { alnum(it) }.filter { it.isNotEmpty() }.toSet()
    }

    class Song(val name: String, val artist: String, val album: String, val durationMs: Long, val template: String, val width: Int, val height: Int, val albumId: String)

    private const val BAD = Int.MIN_VALUE
    private fun scoreSong(s: Song, r: Lyrics.Req): Int {
        val wt = baseTitle(r.title); val ct = baseTitle(s.name)
        if (wt.isEmpty() || ct.isEmpty()) return BAD
        var score = if (ct == wt) 100 else if (ct.contains(wt) || wt.contains(ct)) 40 else return BAD
        val wtag = versionTag(r.title); val ctag = versionTag(s.name)
        score += if (wtag == ctag) (if (wtag.isNotEmpty()) 60 else 0) else if (wtag.isNotEmpty() && ctag.isNotEmpty()) 0 else if (wtag.isNotEmpty()) -60 else -40
        val wc = credits(r.artist, r.title); val cc = credits(s.artist, s.name)
        if (wc.isEmpty() || wc.none { it in cc }) return BAD
        val eq = wc.size == cc.size && wc.all { it in cc }
        score += if (eq) 70 else if (wc.all { it in cc } || cc.all { it in wc }) 25 else 5
        if (r.durationMs > 0 && s.durationMs > 0) {
            val d = abs(r.durationMs - s.durationMs)
            score += if (d <= 1000) 90 else if (d <= 2500) 55 else if (d <= 6000) 15 else if (d > 15000) -60 else 0
        }
        if (r.album.isNotEmpty()) {
            val wk = albumKey(r.album); val ck = albumKey(s.album)
            score += if (alnum(s.album) == alnum(r.album)) 170 else if (ck == wk && wk.isNotEmpty()) 140 else if (wk.isNotEmpty() && (ck.contains(wk) || wk.contains(ck))) 40 else -25
            if (isSingle(r.album) != isSingle(s.album)) score -= 30
        }
        return score
    }

    private fun bestSong(songs: List<Song>, r: Lyrics.Req): Song? {
        val sc = songs.map { it to scoreSong(it, r) }.filter { it.second != BAD && it.second >= 200 }
        if (sc.isEmpty()) return null
        val top = sc.maxOf { it.second }
        return sc.filter { it.second >= top - 5 }.maxByOrNull { it.first.width }?.first
    }

    private fun albumIds(songs: List<Song>, r: Lyrics.Req): List<String> {
        val best = bestSong(songs, r) ?: return emptyList()
        val key = albumKey(best.album); val single = isSingle(best.album); val bs = scoreSong(best, r)
        return songs.filter { it.albumId.isNotEmpty() && albumKey(it.album) == key && isSingle(it.album) == single && scoreSong(it, r) >= bs - 70 }
            .sortedByDescending { scoreSong(it, r) }.map { it.albumId }.distinct()
    }

    private val songsCache = object : LinkedHashMap<String, List<Song>>(8, .75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, List<Song>>?) = size > 8
    }

    /** The song in four stores' catalogues (each edition with its cover template and album id). Background thread. */
    private fun storeSongs(r: Lyrics.Req): List<Song> {
        val k = r.artist + "\u0000" + r.title
        synchronized(songsCache) { songsCache[k]?.let { return it } }
        val term = (r.artist + " " + r.title).trim()
        val jobs = listOf("us", "mx", "gb", "jp").map { sf ->
            Task.run {
                val res = Api.get("/v1/catalog/$sf/search", linkedMapOf("term" to term, "types" to "songs", "limit" to 25)).await()
                Res.data(res.optJSONObject("results")?.optJSONObject("songs")).mapNotNull { d ->
                    val a = d.a; val art = a.optJSONObject("artwork") ?: return@mapNotNull null
                    val tpl = art.optString("url"); if (tpl.isEmpty()) return@mapNotNull null
                    Song(a.optString("name"), a.optString("artistName"), a.optString("albumName"), a.optLong("durationInMillis"), tpl,
                        art.optInt("width"), art.optInt("height"), Regex("/album/[^/?]+/(\\d+)").find(a.optString("url"))?.groupValues?.get(1).orEmpty())
                }
            }
        }
        val all = jobs.flatMap { try { it.await() } catch (e: Throwable) { emptyList() } }
        synchronized(songsCache) { songsCache[k] = all }
        return all
    }

    private fun edge(): Int {
        val mem = Runtime.getRuntime().maxMemory() / (1024 * 1024)
        return if (mem < 160) 1536 else if (mem >= 384) 3000 else 2048
    }
    private fun reqKey(r: Lyrics.Req) = listOf(r.title, r.artist, r.album, r.durationMs, Prefs.bool("explicit")).joinToString("\u0000").lowercase()

    private val stillCache = HashMap<String, Task<List<String>>>()
    private val motionCache = HashMap<String, Task<String?>>()

    /** Addresses of the exact edition's catalogue cover, sharpest first (never above the master, nor what decodes safely). */
    fun still(np: Res): Task<List<String>> {
        val r = Lyrics.request(np); val k = reqKey(r)
        synchronized(stillCache) {
            stillCache[k]?.let { return it }
            if (stillCache.size > 8) stillCache.clear()
            return Task.run {
                val best = if (r.title.isNotEmpty()) bestSong(storeSongs(r), r) else null
                if (best == null) emptyList() else {
                    val master = minOf(if (best.width > 0) best.width else 4000, if (best.height > 0) best.height else if (best.width > 0) best.width else 4000, 4000)
                    val top = min(master, edge())
                    listOf(top, 2048, 1400, 1000).filter { it <= max(top, 600) }.distinct()
                        .map { n -> best.template.replace("{w}", n.toString()).replace("{h}", n.toString()).replace("{f}", "jpg") }
                }
            }.also { stillCache[k] = it }
        }
    }

    // ---------------------------------------------------------------- motion covers

    private val FL = listOf("motionSquareVideo1x1", "motionDetailSquare", "motionTallVideo3x4", "motionDetailTall", "motionWideVideo21x9", "motionMediumVideo16x9")
    private val SQUARE = listOf("motionSquareVideo1x1", "motionDetailSquare", "motionTallVideo3x4", "motionDetailTall")
    private val WIDE = listOf("motionArtistWide16x9", "motionArtistFullscreen16x9", "motionArtistSingular16x9", "motionWideVideo21x9", "motionMediumVideo16x9", "motionArtistSquare1x1")
    private val MOTION_FLAVORS = listOf("motionDetailSquare", "motionSquareVideo1x1", "motionDetailTall", "motionTallVideo3x4", "motionWideVideo21x9",
        "motionMediumVideo16x9", "motionArtistWide16x9", "motionArtistSingular16x9")

    private fun pick(ev: JSONObject?, list: List<String>, anyKey: Boolean): String? {
        if (ev == null) return null
        fun of(k: String) = ev.optJSONObject(k)?.let { it.optString("video").ifEmpty { it.optString("url") } }?.takeIf { it.contains(".m3u8") }
        for (f in list) of(f)?.let { return it }
        if (anyKey) for (f in ev.keys()) of(f)?.let { return it }
        return null
    }

    private fun trusted(raw: String): String? {
        val u = raw.replace("\\u0026", "&").replace("\\/", "/").replace("&amp;", "&")
        return try {
            val x = java.net.URL(u)
            if (x.protocol == "https" && Regex("(^|\\.)(itunes\\.apple\\.com|mzstatic\\.com|apple\\.com)$", RegexOption.IGNORE_CASE).containsMatchIn(x.host)) u else null
        } catch (e: Exception) { null }
    }

    /** A flavor's balanced { … } objects in a page's serialized data. */
    private fun flavorObjects(html: String, flavor: String): List<String> {
        val out = ArrayList<String>()
        val needle = "\"$flavor\""
        var at = 0
        while (at < html.length) {
            val i = html.indexOf(needle, at)
            if (i < 0) break
            at = i + needle.length
            val colon = html.indexOf(':', at)
            if (colon < 0 || colon > at + 96) continue
            var st = colon + 1
            while (st < html.length && html[st].isWhitespace()) st++
            if (st >= html.length || html[st] != '{') continue
            var depth = 0; var str = false; var esc = false; var end = -1
            var j = st
            while (j < html.length && j < st + 60000) {
                val ch = html[j]
                if (str) { if (esc) esc = false else if (ch == '\\') esc = true else if (ch == '"') str = false }
                else if (ch == '"') str = true
                else if (ch == '{') depth++
                else if (ch == '}' && --depth == 0) { end = j; break }
                j++
            }
            if (end > 0) out.add(html.substring(st, end + 1))
        }
        return out
    }

    /** The motion cover in an album or artist page's data (any flavor, in order), else the page's ambient video. */
    fun motionFromHtml(html0: String): String? {
        var html = html0
        if (html.isEmpty()) return null
        if (!html.contains("\"motion") && html.contains("&quot;motion")) html = html.replace("&quot;", "\"")
        val re = Regex("\"video\"\\s*:\\s*(?:\"([^\"]+?\\.m3u8[^\"]*)\"|\\{[\\s\\S]{0,5000}?\"url\"\\s*:\\s*\"([^\"]+?\\.m3u8[^\"]*)\")|\"assetUrl\"\\s*:\\s*\"([^\"]+?\\.m3u8[^\"]*)\"", RegexOption.IGNORE_CASE)
        for (f in MOTION_FLAVORS) for (o in flavorObjects(html, f)) {
            val m = re.find(o) ?: continue
            trusted(m.groupValues[1].ifEmpty { m.groupValues[2] }.ifEmpty { m.groupValues[3] })?.let { return it }
        }
        val a = Regex("data-testid=\"video-artwork\"[\\s\\S]{0,3000}?<amp-ambient-video[^>]+src=\"([^\"]+?\\.m3u8[^\"]*)\"", RegexOption.IGNORE_CASE).find(html)
        return a?.let { trusted(it.groupValues[1]) }
    }

    /** Now Playing's animated cover (Settings → Animated covers): only from the exact edition's albums. */
    fun motion(np: Res): Task<String?> {
        if (!Prefs.bool("anim")) return Task.of(null)
        val r = Lyrics.request(np); val k = reqKey(r)
        synchronized(motionCache) {
            motionCache[k]?.let { return it }
            if (motionCache.size > 8) motionCache.clear()
            return Task.run run@{
                if (r.title.isEmpty()) return@run null
                val ids = albumIds(storeSongs(r), r)
                Timeline.add("portada animada: álbumes " + ids.ifEmpty { listOf("ninguno") }.joinToString(","))
                for (id in ids.take(2)) {
                    var answered = false
                    for (sf in linkedSetOf(Session.storefront, "us")) {
                        try {
                            val res = Api.get("/v1/catalog/$sf/albums/$id", linkedMapOf("extend" to "editorialVideo"), 30 * 60_000L).await()
                            answered = true
                            pick(Res.data(res).firstOrNull()?.a?.optJSONObject("editorialVideo"), FL, false)?.let { return@run it }
                        } catch (e: Throwable) {}
                    }
                    if (answered) continue
                    // the album's web page, only when the API could not answer at all (pages are megabytes)
                    for (sf in linkedSetOf(Session.storefront, "us")) {
                        val html = Net.text("https://music.apple.com/$sf/album/$id", 8000) ?: continue
                        motionFromHtml(html)?.let { return@run it }
                    }
                }
                null
            }.also { motionCache[k] = it }
        }
    }

    /** Animated thumbnails (Settings): an album's or playlist's square motion, an artist's wide portrait. */
    fun find(x: Res, wide: Boolean): Task<String?> {
        if (!Prefs.bool("motionUi") || x.id.isEmpty()) return Task.of(null)
        val list = if (wide) WIDE else SQUARE
        pick(x.a.optJSONObject("editorialVideo"), list, true)?.let { return Task.of(it) }
        val t = x.type
        val kind = if (t.contains("artists")) "artists" else if (t.contains("albums")) "albums" else if (t.contains("playlists")) "playlists" else ""
        if (kind.isEmpty() || (Regex("^[lpri]\\.").containsMatchIn(x.id) && kind != "playlists")) return Task.of(null)
        if (kind == "playlists" && !x.id.startsWith("pl.")) return Task.of(null)
        return Api.get("/v1/catalog/{sf}/$kind/${x.id}", linkedMapOf("extend" to "editorialVideo"), 30 * 60_000L)
            .map { r -> pick(Res.data(r).firstOrNull()?.a?.optJSONObject("editorialVideo"), list, true) }
    }

    // ---------------------------------------------------------------- the clip

    /** Settings → Animation quality per place: automatic (these heights) or forced. */
    private val QUALITY = mapOf("thumb" to ("motionQThumb" to 360), "album" to ("motionQAlbum" to 480), "player" to ("motionQPlayer" to 1080), "artist" to ("motionQArtist" to 720))

    /** The clip of [src] for [place] as a local file path (or the stream itself when it can't be kept as one file). */
    fun clip(src: String, place: String): Task<String?> {
        val q = QUALITY[place] ?: QUALITY.getValue("player")
        val v = Prefs.str(q.first)
        val forced = v.isNotEmpty() && v != "auto"
        val need = if (forced) v.toIntOrNull() ?: q.second else q.second
        val clips = MotionClips.shared ?: return Task.of(src)
        val t = Task.pending<String?>()
        clips.request(src, need, forced, 0) { r ->
            val f = r?.optString("url")?.takeIf { it.isNotEmpty() }?.let { clips.file(it) }
            val stream = r?.optString("stream").orEmpty()
            if (f == null) Timeline.add("portada ($place): " + (if (stream.isNotEmpty()) "se transmite a ${r?.optInt("size")}p (pedido ${need}p" + (if (forced) ", forzado" else "") + ")" else "se transmite sin escalón elegido") +
                " · " + (r?.optString("error")?.ifEmpty { null } ?: "sin respuesta"))
            if (f != null) Timeline.add("portada ($place): " + r.optInt("size") + "p (pedido ${need}p" + (if (forced) ", forzado" else "") + "), " + "%.1f".format(r.optDouble("mb")) + " MB " + if (r.optBoolean("cached")) "desde el disco" else "descargados")
            t.resolve(f?.path ?: stream.ifEmpty { null } ?: src)
        }
        return t
    }
}

/**
 * A muted, looping clip over a still (`.mot`): MediaPlayer on a TextureView, cropped to fill (focus point [focusY]),
 * fading in (.6 s) once it moves. [onFail] if it can't play; [onPlaying] at its first frame.
 */
class MotionView(c: Context, private val radiusPx: Float = 0f, private val focusY: Float = .5f) : TextureView(c), TextureView.SurfaceTextureListener {
    companion object {
        private val live = WeakList<MotionView>()

        /**
         * Every animated cover stops and lets go of its decoder (a music video is about to start: these boxes have
         * very few video decoders, and the protected one for Widevine must find one free).
         */
        fun stopAll() { for (v in live.all()) v.stop() }

        /**
         * Every animated cover lets go of its decoder for a while (a music video plays: these boxes have very few,
         * and the protected one must find one free) and starts again with [resumeAll]. Stopping them for good left
         * every cover, artist video and moving portrait still after a video had played.
         */
        fun suspendAll() { for (v in live.all()) v.suspend() }
        fun resumeAll() { for (v in live.all()) v.resume() }

        /** For the statistics: covers that exist, those holding a player (a video decoder each), paused, failed. */
        @Volatile var lastError = ""
        fun census(): String {
            var n = 0; var players = 0; var paused = 0; var susp = 0
            for (v in live.all()) { n++; if (v.xp != null) players++; if (v.held) paused++; if (v.suspended) susp++ }
            return "$n · con reproductor $players · en pausa $paused · por video $susp" + if (lastError.isNotEmpty()) " · último error $lastError" else ""
        }

        /** Every animated cover there is (the glass picture leaves them out). */
        fun all(): List<View> = live.all()
    }

    internal var xp: androidx.media3.exoplayer.ExoPlayer? = null
        private set
    internal var held = false
        private set
    private var path: String? = null
    private var surface: Surface? = null
    var onPlaying: (() -> Unit)? = null
    var onFail: (() -> Unit)? = null
    var fadeMs = 600L
    private var vw = 0; private var vh = 0
    private var stopped = false
    internal var suspended = false
        private set

    fun suspend() {
        if (stopped || suspended || path == null) return
        suspended = true
        Timeline.add("portada ($place): en pausa (video)")
        release()
        animate().cancel(); alpha = 0f                         // the still under it shows meanwhile
    }

    fun resume() {
        if (!suspended) return
        suspended = false
        Timeline.add("portada ($place): sigue" + if (!isAvailable) " (sin superficie aún)" else "")
        if (!stopped && isAvailable) start()
    }

    init {
        live.add(this)
        alpha = 0f
        isOpaque = false
        surfaceTextureListener = this
        if (radiusPx > 0) {
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, o: Outline) { o.setRoundRect(0, 0, view.width, view.height, radiusPx) }
            }
            clipToOutline = true
        }
    }

    /** Find the clip for [place] and play it. */
    private var place = ""
    fun play(src: String, place: String) {
        this.place = place
        Motion.clip(src, place).then { p ->
            if (p == null) Timeline.add("portada ($place): sin clip")
            if (!stopped && p != null) { path = p; if (isAvailable && !suspended) start() else Timeline.add("portada ($place): esperando superficie" + if (suspended) " (en pausa por un video)" else "") }
        }
    }

    /**
     * The clip plays on Media3 (ExoPlayer), muted and looping, with decoder fallback: when the box's hardware video
     * decoder can't be had (these boxes have very few, and the system's MediaPlayer then failed every cover with
     * "error 1/-1007" until the app was restarted), the next decoder is tried — the software one if need be — so a
     * cover still moves. Which decoder each cover got is in the covers' diagnostics.
     */
    private fun start() {
        val p = path ?: return
        val st = surfaceTexture ?: return
        if (held) return                                        // its screen is hidden: it starts when shown (hold)
        release()
        try {
            val s = Surface(st).also { surface = it }
            val rf = androidx.media3.exoplayer.DefaultRenderersFactory(context).setEnableDecoderFallback(true)
            // A cover starts as soon as a quarter second is in: the player's default waits for 2.5 s of the clip
            // first, so a streamed cover showed its first frame and stood still for seconds before moving.
            val lc = androidx.media3.exoplayer.DefaultLoadControl.Builder()
                .setBufferDurationsMs(2_000, 15_000, 250, 500)
                .setPrioritizeTimeOverSizeThresholds(true)
                .build()
            val x = androidx.media3.exoplayer.ExoPlayer.Builder(context, rf).setLoadControl(lc).build()
            x.trackSelectionParameters = x.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_AUDIO, true)
                .setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_TEXT, true).build()
            x.setVideoSurface(s)
            x.volume = 0f
            x.repeatMode = androidx.media3.common.Player.REPEAT_MODE_ONE
            x.addListener(object : androidx.media3.common.Player.Listener {
                override fun onVideoSizeChanged(v: androidx.media3.common.VideoSize) { if (v.width > 0) { vw = v.width; vh = v.height; fit() } }
                // also told again at every loop of the clip: only the first one of this player counts
                var told = false
                // shown once it really moves: shown at its first frame, a cover still loading stood frozen over the
                // still picture (which is the same picture) until enough of the clip was in
                override fun onIsPlayingChanged(playing: Boolean) {
                    if (xp !== x || told || !playing) return
                    told = true
                    animate().alpha(1f).setDuration(fadeMs).start(); onPlaying?.invoke()
                    Timeline.add("portada ($place): en movimiento (${android.os.SystemClock.uptimeMillis() - startedAt} ms)"); retries = 0
                    if (glassColor == 0) postDelayed({ if (xp != null) frame(32)?.let { b -> glassColor = Theme.parse(MotionTint.of(b)); b.recycle() } }, 1500)
                }
                // the loop: how long the picture stood still where the clip starts over (in the diagnostics)
                var loops = 0; var stallAt = 0L
                override fun onPositionDiscontinuity(o: androidx.media3.common.Player.PositionInfo, n: androidx.media3.common.Player.PositionInfo, reason: Int) {
                    if (reason == androidx.media3.common.Player.DISCONTINUITY_REASON_AUTO_TRANSITION) { loops++; loopPending = loops }
                }
                override fun onPlaybackStateChanged(st: Int) {
                    if (!told) return
                    if (st == androidx.media3.common.Player.STATE_BUFFERING) stallAt = android.os.SystemClock.uptimeMillis()
                    else if (st == androidx.media3.common.Player.STATE_READY && stallAt > 0) {
                        val ms = android.os.SystemClock.uptimeMillis() - stallAt; stallAt = 0
                        if (loops <= 3) Timeline.add("portada ($place): vuelta $loops, se detuvo $ms ms cargando")
                    }
                }
                override fun onPlayerError(e: androidx.media3.common.PlaybackException) {
                    if (xp !== x) return
                    lastError = e.errorCodeName.removePrefix("ERROR_CODE_")
                    Timeline.add("portada ($place): error ${lastError} · ${e.cause?.javaClass?.simpleName ?: ""} ${e.cause?.message ?: ""}".take(140))
                    fail()
                }
            })
            // the longest gap between two frames shown around each of the first loops
            lastFrameNs = 0L; loopPending = 0
            x.setVideoFrameMetadataListener { _, _, _, _ ->
                val now = System.nanoTime()
                val gap = if (lastFrameNs > 0) (now - lastFrameNs) / 1_000_000 else 0
                lastFrameNs = now
                val lp = loopPending
                if (lp > 0) { loopPending = 0; if (lp <= 4) Timeline.add("portada ($place): vuelta $lp, imagen quieta $gap ms") }
            }
            x.addAnalyticsListener(object : androidx.media3.exoplayer.analytics.AnalyticsListener {
                override fun onVideoDecoderInitialized(t: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, name: String, initializedTimestampMs: Long, initializationDurationMs: Long) {
                    Timeline.add("portada ($place): decodificador $name")
                }
            })
            val uri = if (p.startsWith("/")) android.net.Uri.fromFile(java.io.File(p)) else android.net.Uri.parse(p)
            x.setMediaItem(androidx.media3.common.MediaItem.fromUri(uri))
            // back on screen it starts from the clip's beginning: started part-way (a seek), the box's decoder drew
            // broken blocks over the picture that stayed through every loop until the player was made anew
            resumeAt = 0
            x.playWhenReady = true
            startedAt = android.os.SystemClock.uptimeMillis()
            x.prepare()
            xp = x
        } catch (e: Throwable) { lastError = e.javaClass.simpleName; Timeline.add("portada ($place): no arrancó: ${e.javaClass.simpleName} ${e.message ?: ""}".take(120)); fail() }
    }

    private var startedAt = 0L
    private var retries = 0
    /** A decoder that is still busy (a music video just let it go) is asked again twice, 1.5 s apart, before giving up. */
    private fun fail() {
        release()
        animate().cancel(); alpha = 0f                         // never its last (often black) frame meanwhile
        if (!stopped && retries < 2 && path != null) {
            retries++
            Timeline.add("portada ($place): otro intento ($retries)")
            postDelayed({ if (!stopped && !suspended && isAvailable) start() }, 1500)
            return
        }
        animate().alpha(0f).setDuration(200).start(); onFail?.invoke()
    }

    /** Cover-crop the picture to the view. */
    private fun fit() {
        if (vw <= 0 || vh <= 0 || width <= 0 || height <= 0) return
        val sc = max(width.toFloat() / vw, height.toFloat() / vh)
        val sx = vw * sc / width; val sy = vh * sc / height
        val m = Matrix()
        m.setScale(sx, sy)
        m.postTranslate((width - width * sx) / 2f, (height - height * sy) * focusY)
        setTransform(m)
    }

    /** A frame of the clip as a small bitmap (Now Playing makes its colour field from it). */
    fun frame(w: Int): Bitmap? = try { if (vw > 0 && vh > 0) getBitmap(w, max(2, w * vh / vw)) else null } catch (e: Exception) { null }

    /** The current frame copied into one bitmap kept for it (the glass asks a few times a second: a new bitmap each
     *  time was 1 MB of garbage a second). */
    private var reuse: Bitmap? = null
    fun frameShared(w: Int): Bitmap? = try {
        if (vw <= 0 || vh <= 0) null else {
            val h = max(2, w * vh / vw)
            var b = reuse
            if (b == null || b.width != w || b.height != h) { b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); reuse = b }
            getBitmap(b)
        }
    } catch (e: Exception) { null }

    fun stop() { stopped = true; release(); animate().cancel(); alpha = 0f; reuse = null; glassBmp = null; glassBufs[0] = null; glassBufs[1] = null }

    /**
     * Its screen hidden (another tab over a still open artist page): the player is let go entirely — a paused
     * player keeps its video decoder, and the box has too few for every other cover to start — and where it was is
     * kept; shown again, it starts over from there and fades in over the still.
     */
    fun hold(on: Boolean) {
        if (held == on) return
        held = on
        if (on) {
            val x = xp ?: return
            resumeAt = try { x.currentPosition } catch (e: Exception) { 0L }
            Timeline.add("portada ($place): suelta su decodificador (pantalla oculta)")
            release(); animate().cancel(); alpha = 0f
        } else if (!stopped && !suspended && path != null && isAvailable && xp == null) {
            Timeline.add("portada ($place): vuelve (pantalla a la vista)")
            // onto a fresh surface: the box's decoder, connected again to the one the last decoder drew into, drew
            // broken blocks over the picture that lasted every loop (a new cover — a new surface — never had them)
            try {
                val old = surfaceTexture
                setSurfaceTexture(SurfaceTexture(false))
                old?.release()
            } catch (e: Throwable) { Timeline.add("portada ($place): superficie nueva falló: ${e.javaClass.simpleName}") }
            start()
        }
    }
    private var resumeAt = 0L
    /** Whether the glass may draw this video itself (false once that failed here: then its small copies). */
    @Volatile var liveOk = true
    override fun onDetachedFromWindow() {
        // the glass pictures let go of this video before its layer is freed (just after this)
        Gpu.videoGone()
        super.onDetachedFromWindow()
    }
    @Volatile private var lastFrameNs = 0L
    @Volatile private var loopPending = 0

    /**
     * The video's own colour, as "#rrggbb", once it shows: the backdrop then follows the moving picture instead of
     * the photo it replaced. Taken from a small frame half a second in (the first frames are often a fade).
     */
    fun colourOnce(cb: (String) -> Unit) {
        val prev = onPlaying
        onPlaying = {
            prev?.invoke()
            postDelayed({ frame(48)?.let { b -> cb(MotionTint.of(b)); b.recycle() } }, 600)
        }
    }

    private var glassBmp: Bitmap? = null
    private var glassAt = 0L
    /** The clip's own colour, taken once from one small frame: what the glass shows over it (see Gpu.drawFrame). */
    var glassColor = 0
        private set
    /** Changes whenever a new copy of the frame is ready for the glass (the scene picture is taken again then). */
    var glassStamp = 0
        private set
    /**
     * The glass over this clip, live: a tiny copy of the frame (64 px wide) a dozen times a second while some glass
     * is over it, taken off the main thread (PixelCopy from the clip's surface: nothing waits for the GPU), in two
     * bitmaps used in turn. Under the glass's blur a frame this small looks like the video itself.
     */
    private val glassBufs = arrayOfNulls<Bitmap>(2)
    private var glassIdx = 0
    private var copying = false
    private var samplerOn = false
    private var glassWantedAt = 0L
    private var pixelFails = 0
    private val sampler = object : Runnable {
        override fun run() {
            if (stopped || xp == null || android.os.SystemClock.uptimeMillis() - glassWantedAt > 1500) { samplerOn = false; return }
            copyFrame()
            postDelayed(this, 80)
        }
    }

    /** A glass picture drew this clip: keep its copy coming for a while. */
    fun wantGlass() {
        glassWantedAt = android.os.SystemClock.uptimeMillis()
        if (!samplerOn && xp != null && !stopped) { samplerOn = true; post(sampler) }
    }

    private fun copyFrame() {
        if (copying || vw <= 0 || vh <= 0) return
        val w = 64; val h = max(2, w * vh / vw)
        val k = 1 - glassIdx
        val b = glassBufs[k]?.takeIf { it.width == w && it.height == h } ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { glassBufs[k] = it }
        val s = surface
        if (s != null && pixelFails < 3) {
            copying = true
            try {
                android.view.PixelCopy.request(s, b, { r ->
                    copying = false
                    if (r == android.view.PixelCopy.SUCCESS) { glassIdx = k; glassBmp = b; glassStamp++; pixelFails = 0 } else pixelFails++
                }, handler ?: run { copying = false; return })
                return
            } catch (e: Throwable) { copying = false; pixelFails = 3 }
        }
        // no PixelCopy here: the view's own copy, at most 4 a second (it makes the main thread wait for the GPU)
        val now = android.os.SystemClock.uptimeMillis()
        if (now - glassAt < 250) return
        try { getBitmap(b); glassAt = now; glassIdx = k; glassBmp = b; glassStamp++ } catch (e: Throwable) {}
    }

    /** The latest copy and the part of it this view shows (its crop), in the copy's pixels; null before the first. */
    fun glassCopy(out: android.graphics.Rect): Bitmap? {
        val b = glassBmp ?: return null
        if (vw <= 0 || vh <= 0 || width <= 0 || height <= 0) return null
        val sc = max(width.toFloat() / vw, height.toFloat() / vh)
        val sw = width / sc; val sh = height / sc
        val x0 = (vw - sw) / 2f; val y0 = (vh - sh) * focusY
        val kx = b.width.toFloat() / vw; val ky = b.height.toFloat() / vh
        out.set((x0 * kx).toInt(), (y0 * ky).toInt(), ((x0 + sw) * kx).toInt().coerceAtMost(b.width), ((y0 + sh) * ky).toInt().coerceAtMost(b.height))
        return b
    }

    private fun release() {
        try { xp?.release() } catch (e: Exception) {}
        xp = null
        surface?.release(); surface = null
    }

    override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) { if (!stopped && !suspended && path != null) start() }
    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) = fit()
    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean { release(); return true }
    override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) { super.onLayout(changed, l, t, r, b); fit() }
}


/** The colour a picture reads as: the average of its pixels, the vivid ones counting more than the grey ones. */
object MotionTint {
    fun of(b: Bitmap): String {
        val w = b.width; val h = b.height
        val px = IntArray(w * h)
        b.getPixels(px, 0, w, 0, 0, w, h)
        var r = 0.0; var g = 0.0; var bl = 0.0; var n = 0.0
        for (c in px) {
            val cr = (c shr 16) and 255; val cg = (c shr 8) and 255; val cb = c and 255
            val mx = maxOf(cr, cg, cb); val mn = minOf(cr, cg, cb)
            val wgt = 1.0 + 3.0 * (mx - mn) / 255.0
            r += cr * wgt; g += cg * wgt; bl += cb * wgt; n += wgt
        }
        if (n <= 0) return "#2c3048"
        return String.format("#%02x%02x%02x", (r / n).toInt(), (g / n).toInt(), (bl / n).toInt())
    }
}

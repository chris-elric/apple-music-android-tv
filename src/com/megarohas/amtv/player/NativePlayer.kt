package com.megarohas.amtv.player

import android.app.Activity
import android.content.Context
import android.media.MediaCodecList
import android.media.MediaDrm
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Base64
import android.util.Log
import android.view.Gravity
import android.view.SurfaceView
import android.view.View
import android.widget.FrameLayout
import com.megarohas.amtv.Core
import com.megarohas.amtv.hex
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.CueGroup
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.drm.DefaultDrmSessionManager
import androidx.media3.exoplayer.drm.ExoMediaDrm
import androidx.media3.exoplayer.drm.FrameworkMediaDrm
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Self-contained Media3 (ExoPlayer) engine running directly on Android TV.
 * Implements FocalSonic's Dolby Atmos (E-AC-3 JOC) pipeline natively in-process:
 *   1) Resolves extendedAssetUrls.enhancedHls when audioTraits includes "atmos"
 *   2) Extracts the per-track Widevine PSSH URI (Mode 1: AudioSessionKeyInfo / Mode 2: ec-3 #EXT-X-KEY)
 *   3) Rewrites fMP4 `tenc` box KIDs on the fly in AtmosPatchingDataSource (FixAtmosKeyId, in Rust)
 *   4) Acquires both Widevine licenses (default Atmos PSSH + per-track PSSH) on a shared L3 MultiSession CDM
 */
class NativePlayer(activity: Activity, surfaceView: SurfaceView, private val sink: EventSink) {

    interface EventSink {
        fun onEvent(jsObject: String)
        fun onVideoMode(active: Boolean)
    }

    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private val drmIo = Executors.newCachedThreadPool()      // extra-key license requests
    private val trackSelector = DefaultTrackSelector(activity)
    private val player: ExoPlayer

    private var videoActive = false
    private var audioActive = false
    private var atmosEnabled = false
    private var audioQuality = "aac_256"
    @Volatile private var verboseDiag = false
    private val diagRing = ArrayDeque<String>()
    private val diagTimeFmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    // Fallback context if an Atmos stream fails decryption/decoding on this device
    private var fallbackHlsUrl: String? = null
    private var fallbackKeyUri: String? = null
    private var lastAdamId = ""
    private var lastDevToken = ""
    private var lastUserToken = ""
    private var lastIsLibrary = false
    private var triedFallback = false

    // How the picture meets the screen: "fit" (whole picture, bars where the shapes differ), "zoom" (fills the
    // screen in the picture's own proportions, cropping the edges) or "stretch" (fills it, distorted).
    private val surface: SurfaceView = surfaceView
    private var videoScale = "fit"
    private var videoW = 0
    private var videoH = 0
    private var lastParentW = 0
    private var lastParentH = 0
    private var videoPar = 1f

    // Why the last song asked for Atmos got none: "fairplay" when Apple offers it only with FairPlay.
    @Volatile private var atmosMissReason: String? = null

    // Music videos: a ladder of ways to play, tried in order on an error or when no frame shows up.
    //  0) the device's own Widevine level (L1 where available) up to 1080p: HD keys, secure decoder (the surface
    //     is marked secure).
    //  1) Widevine L3 (SW_SECURE_CRYPTO), as on the web, up to 432p: Apple's L3 license refuses HD and even 576p
    //  2) L3 up to 360p
    //  3) the webPlayback ctrp asset with L3, when there is one
    // In the quality menu a height above 432p uses the L1 step, 432p or less the L3 one, from the same second.
    private class VideoTry(val url: String, val l3: Boolean, var maxH: Int)

    private val videoPlan = ArrayList<VideoTry>()
    private var videoStep = 0
    private var vId = ""
    private var vDevToken = ""
    private var vUserToken = ""
    private var vIsLibrary = false
    private var vPrimaryKeys: List<String>? = null
    private var videoForceL3 = false
    private var videoFirstFrame = false
    private var videoStepAt = 0L
    @Volatile private var lastVideoAltUrl: String? = null
    /** The last song's file when Apple gave no HLS stream for it (a song the user uploaded to their library). */
    @Volatile private var lastDirectAudio: String? = null
    @Volatile private var lastWebPlaybackError: String = ""
    @Volatile private var entryLyrics: String? = null

    // Playback statistics (Settings → Playback statistics): what is really playing, sent to the page.
    private var streamSource = ""
    private var audioDecoder = ""
    private var videoDecoder = ""
    private var audioOutput = ""
    private var bandwidthBps = 0L
    private var droppedFrames = 0
    private var statsTick = 0
    private var lastError = ""

    private val progressTick: Runnable = object : Runnable {
        override fun run() {
            if (!videoActive && !audioActive) return
            if (videoActive && !videoFirstFrame && videoStepAt > 0 && SystemClock.uptimeMillis() - videoStepAt > VIDEO_FIRST_FRAME_MS) {
                videoStepAt = 0
                val why = "sin imagen en ${VIDEO_FIRST_FRAME_MS / 1000}s (${stateName(player.playbackState)}" +
                    (if (player.videoFormat == null) ", sin pista de video" else "") + ")"
                diag("VIDEO_STALL", why)
                if (!nextVideoStep("NO_FIRST_FRAME")) emitError("NO_FIRST_FRAME: $why")
            }
            val pos = max(0L, player.currentPosition)
            val dur = max(0L, player.duration)
            sink.onEvent("{\"type\":\"progress\",\"pos\":$pos,\"dur\":$dur}")
            if ((statsTick++ and 1) == 0) emitStats()      // once a second
            main.postDelayed(this, 500)
        }
    }

    init {
        val rf = DefaultRenderersFactory(activity)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            .setEnableDecoderFallback(true)
        player = ExoPlayer.Builder(activity, rf)
            .setTrackSelector(trackSelector)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true,
            )
            .build()
        player.setVideoSurfaceView(surfaceView)
        // Keeps the CPU and Wi-Fi awake while music plays with the app in the background.
        player.setWakeMode(C.WAKE_MODE_NETWORK)
        // A full-screen surface stretches any picture to the screen's shape (a 4:3 video came out 16:9): the surface
        // is sized to the video instead, by the mode chosen in the player (fit, zoom, stretch).
        surfaceView.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            val p = v.parent as? View
            if (p != null && (p.width != lastParentW || p.height != lastParentH)) applyVideoScale()
        }
        player.addListener(object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width <= 0 || videoSize.height <= 0) return
                videoW = videoSize.width
                videoH = videoSize.height
                videoPar = if (videoSize.pixelWidthHeightRatio > 0) videoSize.pixelWidthHeightRatio else 1f
                applyVideoScale()
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                sink.onEvent("{\"type\":\"state\",\"playing\":$isPlaying}")
            }

            override fun onRenderedFirstFrame() {
                if (videoActive && !videoFirstFrame) {
                    videoFirstFrame = true
                    diag("VIDEO_OK", "primer cuadro (paso ${videoStep + 1}/${videoPlan.size})")
                    sink.onEvent("{\"type\":\"firstframe\"}")
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED && (audioActive || videoActive)) sink.onEvent("{\"type\":\"ended\"}")
            }

            override fun onTracksChanged(tracks: Tracks) {
                emitTracks(tracks)
                emitStats()
                if (audioActive) emitEmbeddedLyrics(tracks)
            }

            override fun onPlayerError(error: PlaybackException) {
                var root: Throwable = error
                while (root.cause != null) root = root.cause!!
                val posMs = max(0L, player.currentPosition)
                diag("ERROR", "${error.errorCodeName} @${posMs / 1000}s -> ${root.javaClass.simpleName}: ${root.message}")
                Log.w(TAG, "Playback error: ${error.errorCodeName} / ${error.message}", error)
                lastError = describe(error)
                if (videoActive && nextVideoStep(error.errorCodeName)) return
                emitError(lastError)
                val fb = fallbackHlsUrl
                if (audioActive && !triedFallback && fb != null) {
                    triedFallback = true
                    // Carry on from where the Atmos stream stopped, and let the page say why the sound changed.
                    val resumeAt = max(0L, player.currentPosition)
                    diag("FALLBACK", "Cambiando a webPlayback AAC (pos=${resumeAt / 1000}s)")
                    applyAudioTrackPrefs(false, "aac_256")
                    resetStats("webPlayback (${error.errorCodeName} → fallback)")
                    startHls(fb, fallbackKeyUri, null, null, lastAdamId, lastIsLibrary, lastDevToken, lastUserToken)
                    if (resumeAt > 0) player.seekTo(resumeAt)
                    sink.onEvent("{\"type\":\"fallback\",\"from\":\"atmos\",\"to\":\"aac\",\"pos\":$resumeAt}")
                }
            }

            override fun onCues(cueGroup: CueGroup) {
                val text = cueGroup.cues.mapNotNull { it.text }.joinToString("\n")
                try {
                    sink.onEvent(JSONObject().put("type", "cue").put("text", text).toString())
                } catch (ignored: Exception) {
                }
            }
        })
        player.addAnalyticsListener(object : AnalyticsListener {
            override fun onAudioDecoderInitialized(
                eventTime: AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long,
            ) { audioDecoder = decoderName; emitStats() }

            override fun onVideoDecoderInitialized(
                eventTime: AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long,
            ) { videoDecoder = decoderName; emitStats() }

            override fun onAudioTrackInitialized(eventTime: AnalyticsListener.EventTime, audioTrackConfig: AudioSink.AudioTrackConfig) {
                audioOutput = encodingName(audioTrackConfig.encoding) + (if (audioTrackConfig.offload) " offload" else "") +
                    (if (audioTrackConfig.tunneling) " tunneled" else "") + " · " + audioTrackConfig.sampleRate + " Hz"
                emitStats()
            }

            override fun onBandwidthEstimate(eventTime: AnalyticsListener.EventTime, totalLoadTimeMs: Int, totalBytesLoaded: Long, bitrateEstimate: Long) {
                bandwidthBps = bitrateEstimate
            }

            override fun onDroppedVideoFrames(eventTime: AnalyticsListener.EventTime, droppedFrames: Int, elapsedMs: Long) {
                this@NativePlayer.droppedFrames += droppedFrames
            }
        })
    }

    // ---- diagnostics

    fun setVerboseDiag(on: Boolean) {
        verboseDiag = on
        if (on) emitDiagSnapshot()
    }

    fun getDiagDump(): String = synchronized(diagRing) { diagRing.joinToString("\n") }

    private fun diag(tag: String, msg: String) {
        val line = synchronized(diagTimeFmt) { diagTimeFmt.format(Date()) } + " [$tag] $msg"
        Log.i(TAG, line)
        synchronized(diagRing) {
            diagRing.addLast(line)
            while (diagRing.size > 40) diagRing.removeFirst()
        }
        if (verboseDiag) emitDiagSnapshot()
    }

    private val diagLogger: DiagLogger = { tag, msg -> diag(tag, msg) }

    private fun emitDiagSnapshot() {
        try {
            val arr = JSONArray()
            synchronized(diagRing) { for (s in diagRing) arr.put(s) }
            sink.onEvent(JSONObject().put("type", "diag").put("lines", arr).toString())
        } catch (ignored: Exception) {
        }
    }

    // ---- picture size

    fun setVideoScale(mode: String?) {
        main.post {
            videoScale = if (mode == "zoom" || mode == "stretch") mode else "fit"
            applyVideoScale()
        }
    }

    private fun applyVideoScale() {
        val parent = surface.parent as? View ?: return
        val pw = parent.width
        val ph = parent.height
        if (pw <= 0 || ph <= 0) { parent.post { applyVideoScale() }; return }
        lastParentW = pw
        lastParentH = ph
        var w = pw
        var h = ph
        if (videoW > 0 && videoH > 0 && videoScale != "stretch") {
            val aspect = videoW * videoPar / videoH
            val wider = pw.toFloat() / ph > aspect             // the screen is wider than the picture
            if (if (videoScale == "zoom") !wider else wider) { h = ph; w = (ph * aspect).roundToInt() }
            else { w = pw; h = (pw / aspect).roundToInt() }
        }
        // Where the picture sits, for the page to paint the bars around it (colour or blurred cover).
        if (videoActive) {
            sink.onEvent("{\"type\":\"vrect\",\"x\":${(pw - w) / 2},\"y\":${(ph - h) / 2},\"w\":$w,\"h\":$h,\"W\":$pw,\"H\":$ph}")
        }
        val cur = surface.layoutParams
        if (cur != null && cur.width == w && cur.height == h) return
        surface.layoutParams = FrameLayout.LayoutParams(w, h, Gravity.CENTER)
        diag("VIDEO_SCALE", "$videoScale ${videoW}x$videoH" + (if (videoPar != 1f) " par=$videoPar" else "") + " -> ${w}x$h")
    }

    // ---- state

    fun isActive() = videoActive || audioActive
    fun isVideoActive() = videoActive
    fun isAudioActive() = audioActive
    fun isPlaying() = player.isPlaying

    fun updateAudioSettings(atmos: Boolean, quality: String?) {
        atmosEnabled = atmos
        audioQuality = quality ?: "aac_256"
        main.post { applyAudioTrackPrefs(atmosEnabled, audioQuality) }
    }

    private fun applyAudioTrackPrefs(atmos: Boolean, quality: String) {
        val b = trackSelector.buildUponParameters()
        when {
            atmos -> b.setPreferredAudioMimeTypes(
                MimeTypes.AUDIO_E_AC3_JOC, MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_AC3, MimeTypes.AUDIO_ALAC, MimeTypes.AUDIO_AAC,
            ).setMaxAudioBitrate(Int.MAX_VALUE)
            quality == "alac_lossless" -> b.setPreferredAudioMimeTypes(MimeTypes.AUDIO_ALAC, MimeTypes.AUDIO_AAC).setMaxAudioBitrate(2_500_000)
            quality == "alac_hires" || quality == "highest" ->
                b.setPreferredAudioMimeTypes(MimeTypes.AUDIO_ALAC, MimeTypes.AUDIO_AAC).setMaxAudioBitrate(Int.MAX_VALUE)
            quality == "aac_64" -> b.setPreferredAudioMimeTypes(MimeTypes.AUDIO_AAC).setMaxAudioBitrate(96_000)
            else -> b.setPreferredAudioMimeTypes(MimeTypes.AUDIO_AAC).setMaxAudioBitrate(320_000)
        }
        trackSelector.setParameters(b.build())
    }

    // ---- music videos

    fun playVideo(jsonPayload: String) {
        io.execute {
            try {
                val req = JSONObject(jsonPayload)
                val id = req.getString("id")
                val devToken = req.getString("devToken")
                val userToken = req.getString("userToken")
                val isLibrary = id.startsWith("i.")
                val hlsUrl = resolveWebPlayback(id, null, isLibrary, devToken, userToken, true, "highest")
                if (hlsUrl == null) {
                    Log.w(TAG, "No HLS URL for video $id")
                    main.post { emitError("webPlayback: no hls-playlist-url for video $id") }
                    return@execute
                }
                // Every key of the video (audio, each resolution tier, key rotation) before Widevine starts
                val videoKeys = Keys.collectWidevineKeyUris(hlsUrl, devToken, userToken)
                val alt = lastVideoAltUrl
                diag("VIDEO", "id=$id keys=${videoKeys.size} alt=${alt != null}")
                main.post {
                    videoPlan.clear()
                    videoPlan.add(VideoTry(hlsUrl, false, 1080))
                    videoPlan.add(VideoTry(hlsUrl, true, L3_MAX_HEIGHT))
                    videoPlan.add(VideoTry(hlsUrl, true, 360))
                    if (alt != null && alt != hlsUrl) videoPlan.add(VideoTry(alt, true, L3_MAX_HEIGHT))
                    videoStep = 0
                    vId = id; vIsLibrary = isLibrary; vDevToken = devToken; vUserToken = userToken
                    vPrimaryKeys = videoKeys
                    resetStats("webPlayback (hls-playlist-url)")
                    videoActive = true
                    audioActive = false
                    triedFallback = true
                    fallbackHlsUrl = null
                    fallbackKeyUri = null
                    sink.onVideoMode(true)
                    applyAudioTrackPrefs(atmosEnabled, audioQuality)
                    // Prefer Widevine-compatible H.264 (avc1); each step of the ladder sets its own height cap
                    trackSelector.setParameters(
                        trackSelector.buildUponParameters().setPreferredVideoMimeTypes(MimeTypes.VIDEO_H264, MimeTypes.VIDEO_H265).build(),
                    )
                    startVideoStep()
                }
            } catch (e: Exception) {
                Log.e(TAG, "playVideo failed", e)
                main.post { emitError("playVideo: ${e.javaClass.simpleName}: ${e.message}") }
            }
        }
    }

    /** Starts the current step of the video ladder (main thread). */
    private fun startVideoStep() {
        if (videoStep >= videoPlan.size) return
        val t = videoPlan[videoStep]
        videoForceL3 = t.l3
        videoFirstFrame = false
        videoStepAt = SystemClock.uptimeMillis()
        trackSelector.setParameters(
            trackSelector.buildUponParameters().clearOverridesOfType(C.TRACK_TYPE_VIDEO).setMaxVideoSize(Int.MAX_VALUE, t.maxH).build(),
        )
        diag("VIDEO_TRY", "${videoStep + 1}/${videoPlan.size} ${if (t.l3) "L3" else "nivel nativo"} <=${t.maxH}p" +
            (if (videoStep > 0 && t.url != videoPlan[0].url) " asset alterno" else ""))
        val primary = vPrimaryKeys
        if (primary != null && t.url == videoPlan[0].url) {
            startHls(t.url, primary.firstOrNull(), null, primary, vId, vIsLibrary, vDevToken, vUserToken)
            return
        }
        val step = videoStep
        io.execute {
            val keys = Keys.collectWidevineKeyUris(t.url, vDevToken, vUserToken)
            main.post {
                if (!videoActive || videoStep != step) return@post
                startHls(t.url, keys.firstOrNull(), null, keys, vId, vIsLibrary, vDevToken, vUserToken)
            }
        }
    }

    /** On a video error or no picture: the next way to play, if any is left. True when one was started. */
    private fun nextVideoStep(reason: String): Boolean {
        if (videoStep + 1 >= videoPlan.size) return false
        val resumeAt = max(0L, player.currentPosition)
        videoStep++
        diag("FALLBACK", "video: $reason -> paso ${videoStep + 1}/${videoPlan.size}")
        resetStats("webPlayback video ($reason → ${videoStep + 1}/${videoPlan.size})")
        sink.onEvent("{\"type\":\"retry\",\"step\":${videoStep + 1},\"of\":${videoPlan.size},\"reason\":${JSONObject.quote(reason)}}")
        startVideoStep()
        if (resumeAt > 1000) player.seekTo(resumeAt)
        return true
    }

    // ---- songs

    fun playAudio(jsonPayload: String) {
        io.execute {
            try {
                val req = JSONObject(jsonPayload)
                val id = req.getString("id")
                var catalogId = req.optString("catalogId", "")
                if (catalogId.isEmpty() && id.matches(Regex("\\d+"))) catalogId = id
                val sf = req.optString("storefront", "us")
                val devToken = req.getString("devToken")
                val userToken = req.getString("userToken")
                val atmos = req.optBoolean("dolbyAtmos", false)
                val quality = req.optString("audioQuality", "aac_256")
                val isLibrary = id.startsWith("i.") || req.optString("type") == "library-songs"
                atmosEnabled = atmos
                audioQuality = quality

                // 1) The standard Widevine HLS stream from webPlayback (also the safe fallback)
                lastWebPlaybackError = ""
                val standardUrl = resolveWebPlayback(id, catalogId, isLibrary, devToken, userToken, false, quality, req.optString("purchasedId"))
                val standardKeys = if (standardUrl != null) Keys.collectWidevineKeyUris(standardUrl, devToken, userToken) else emptyList()
                val standardKeyUri = standardKeys.firstOrNull()

                // 2) FocalSonic Atmos path: extendedAssetUrls.enhancedHls, its ec-3 variant + track KID
                var atmosCtx: AtmosContext? = null
                var primaryUrl = standardUrl
                var primaryKeyUri = standardKeyUri
                val licenseAdamId = catalogId.ifEmpty { id }
                diag("AUDIO", "id=$id cat=$catalogId atmos=$atmos q=$quality hwAtmos=${isAtmosSupported()}")
                atmosMissReason = null
                if (atmos && catalogId.isNotEmpty()) {
                    atmosCtx = resolveAtmosContext(sf, catalogId, devToken, userToken)
                    if (atmosCtx != null) {
                        diag("ATMOS_OK", "maps=${atmosCtx.mapUrlToKid.size} trackKid=${atmosCtx.trackKeyId.hex()}")
                        primaryUrl = atmosCtx.playlistUrl
                        primaryKeyUri = atmosCtx.trackKeyUri
                    } else {
                        diag("ATMOS_MISS", "Sin Atmos disponible para cat=$catalogId -> webPlayback")
                    }
                }
                if (primaryUrl == null) {
                    val direct = lastDirectAudio
                    if (direct != null) {
                        // an uploaded song: Apple serves the file itself, no HLS and no DRM
                        diag("AUDIO_FILE", "id=$id sin HLS: el archivo directo")
                        main.post {
                            resetStats("webPlayback (archivo subido)")
                            videoActive = false
                            audioActive = true
                            triedFallback = true
                            fallbackHlsUrl = null
                            lastAdamId = id
                            sink.onVideoMode(false)
                            startDirect(direct, devToken, userToken)
                            entryLyrics?.let { sink.onEvent(JSONObject().put("type", "lyrics").put("id", id).put("text", it).toString()) }
                        }
                        return@execute
                    }
                    Log.w(TAG, "No playable HLS stream for song $id")
                    diag("AUDIO_NONE", "id=$id lib=$isLibrary: webPlayback sin ningún stream")
                    sink.onEvent(JSONObject().put("type", "error").put("reason", "nostream").put("message", "webPlayback: " + lastWebPlaybackError.ifEmpty { "sin stream" }).toString())
                    return@execute
                }
                val fallback = if (standardUrl != null && standardUrl != primaryUrl) standardUrl else null
                val ctx = atmosCtx
                val licenseId = if (ctx != null) licenseAdamId else id
                val source = if (ctx != null) "enhancedHls (Atmos ec-3, KID patch)" else "webPlayback"
                val playUrl: String = primaryUrl
                val playKey = primaryKeyUri
                main.post {
                    resetStats(source)
                    videoActive = false
                    audioActive = true
                    triedFallback = false
                    fallbackHlsUrl = fallback
                    fallbackKeyUri = standardKeyUri
                    lastAdamId = id
                    lastIsLibrary = isLibrary
                    lastDevToken = devToken
                    lastUserToken = userToken
                    sink.onVideoMode(false)
                    applyAudioTrackPrefs(ctx != null, quality)
                    startHls(playUrl, playKey, ctx, if (ctx != null) null else standardKeys, licenseId, ctx != null || isLibrary, devToken, userToken)
                    if (ctx == null && atmosMissReason == "fairplay") {
                        sink.onEvent("{\"type\":\"fallback\",\"from\":\"atmos\",\"to\":\"aac\",\"reason\":\"fairplay\"}")
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "playAudio failed", e)
            }
        }
    }

    private fun startHls(
        hlsUrl: String,
        fallbackUri: String?,
        atmosCtx: AtmosContext?,
        knownKeyUris: List<String>?,
        adamId: String,
        isLibrary: Boolean,
        devToken: String,
        userToken: String,
    ) {
        val headers = mapOf(
            "Authorization" to "Bearer $devToken",
            "Media-User-Token" to userToken,
            "X-Apple-Music-User-Token" to userToken,
            "Origin" to "https://music.apple.com",
            "Referer" to "https://music.apple.com/",
        )
        val httpFactory = DefaultHttpDataSource.Factory().setDefaultRequestProperties(headers).setAllowCrossProtocolRedirects(true)
        // Apple's playlists say METHOD=ISO-23001-7 and give Widevine keys as bare key IDs: rewritten for Media3.
        // Music videos: hvc1/dvh1 variants are dropped from the master when avc1 ones exist.
        val playlistFactory: DataSource.Factory = PlaylistRewritingDataSource.Factory(httpFactory, videoActive, diagLogger, ConcurrentHashMap())
        val dsFactory: DataSource.Factory = if (atmosCtx != null) {
            AtmosPatchingDataSource.Factory(playlistFactory, atmosCtx.keyMap, atmosCtx.mapUrlToKid, diagLogger)
        } else playlistFactory

        val drmCallback = AppleWidevineCallback(hlsUrl, adamId, isLibrary, fallbackUri, atmosCtx, knownKeyUris, devToken, userToken, diagLogger)

        // Widevine L3 (SW_SECURE_CRYPTO) for audio/Atmos and, by default, video, as on the web, so the license
        // exchange matches Apple's; the video ladder can ask for the device's own level as a second try.
        // MultiKeyExoMediaDrm loads every key of the stream (Atmos: default + track) into each session.
        val forceL3 = !videoActive || videoForceL3
        val drmProvider = ExoMediaDrm.Provider { uuid ->
            val base = FrameworkMediaDrm.DEFAULT_PROVIDER.acquireExoMediaDrm(uuid)
            if (forceL3) {
                try { base.setPropertyString("securityLevel", "L3") } catch (ignored: Exception) {}
            } else {
                try { diag("DRM_LEVEL", "video securityLevel=" + base.getPropertyString("securityLevel")) } catch (ignored: Exception) {}
            }
            MultiKeyExoMediaDrm(base, drmCallback, drmIo, diagLogger)
        }
        // MultiSession + no keepalive timeout: sessions are not evicted while the stream plays.
        val drmManager = DefaultDrmSessionManager.Builder()
            .setUuidAndExoMediaDrmProvider(C.WIDEVINE_UUID, drmProvider)
            .setMultiSession(true)
            .setSessionKeepaliveMs(C.TIME_UNSET)
            .build(drmCallback)
        val hlsFactory = HlsMediaSource.Factory(dsFactory).setDrmSessionManagerProvider { drmManager }
        val item = MediaItem.Builder().setUri(Uri.parse(hlsUrl)).setMimeType(MimeTypes.APPLICATION_M3U8).build()
        player.setMediaSource(hlsFactory.createMediaSource(item))
        player.prepare()
        player.playWhenReady = true
        main.removeCallbacks(progressTick)
        main.post(progressTick)
    }

    /** A plain file (an uploaded song): no DRM, Media3 finds the container itself. */
    /** Developer builds' test bench: a plain local clip played as a music video (the video surface shown). */
    fun debugPlayVideo(path: String) {
        main.post {
            videoActive = true
            audioActive = false
            sink.onVideoMode(true)
            player.setMediaItem(MediaItem.fromUri(Uri.fromFile(java.io.File(path))))
            player.prepare()
            player.playWhenReady = true
        }
    }

    private fun startDirect(url: String, devToken: String, userToken: String) {
        // MusicKit plays an upload by giving its link straight to the media element: no tokens (a signed link,
        // which a CDN may refuse when another Authorization comes with it)
        val httpFactory = DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true)
            .setDefaultRequestProperties(mapOf("Origin" to "https://music.apple.com", "Referer" to "https://music.apple.com/"))
        val src = androidx.media3.exoplayer.source.ProgressiveMediaSource.Factory(httpFactory).createMediaSource(MediaItem.fromUri(Uri.parse(url)))
        player.setMediaSource(src)
        player.prepare()
        player.playWhenReady = true
        main.removeCallbacks(progressTick)
        main.post(progressTick)
    }

    // ---- transport

    fun toggle() { main.post { if (player.isPlaying) player.pause() else player.play() } }
    fun pause() { main.post { player.pause() } }
    fun play() { main.post { player.play() } }

    fun seekToMs(ms: Long) {
        main.post {
            var target = max(0L, ms)
            if (player.duration > 0) target = min(target, player.duration)
            player.seekTo(target)
        }
    }

    fun seekDeltaSec(deltaSec: Int) {
        main.post {
            var target = max(0L, player.currentPosition + deltaSec * 1000L)
            if (player.duration > 0) target = min(target, player.duration)
            player.seekTo(target)
        }
    }

    fun stop() {
        main.post {
            main.removeCallbacks(progressTick)
            player.stop()
            player.clearMediaItems()
            val wasVideo = videoActive
            videoActive = false
            videoStepAt = 0
            videoPlan.clear()
            audioActive = false
            fallbackHlsUrl = null
            fallbackKeyUri = null
            sink.onEvent("{\"type\":\"stats\",\"engine\":null}")
            if (wasVideo) sink.onVideoMode(false)
        }
    }

    fun release() {
        stop()
        io.shutdownNow()
        drmIo.shutdownNow()
        main.post { player.release() }
    }

    fun setVideoQuality(maxHeight: Int) {
        main.post {
            if (videoActive && videoPlan.isNotEmpty() && videoStep < videoPlan.size) {
                // Auto: the best the step in use allows (1080p on L1; L3's cap if L1 did not work here)
                val want = if (maxHeight <= 0) videoPlan[videoStep].maxH else maxHeight
                val needL1 = want > L3_MAX_HEIGHT
                val cur = videoPlan[videoStep]
                if (needL1 == cur.l3) {
                    var target = -1
                    for (i in videoPlan.indices) {
                        val t = videoPlan[i]
                        if (t.url == cur.url && t.l3 == !needL1 && (target < 0 || t.maxH > videoPlan[target].maxH)) target = i
                    }
                    if (target >= 0) {
                        val resumeAt = max(0L, player.currentPosition)
                        if (needL1) videoPlan[target].maxH = want
                        videoStep = target
                        diag("VIDEO_QUALITY", "${want}p -> ${if (needL1) "nivel nativo" else "L3"}")
                        resetStats("webPlayback video (${want}p)")
                        startVideoStep()
                        if (resumeAt > 1000) player.seekTo(resumeAt)
                        return@post
                    }
                }
                if (maxHeight > 0) cur.maxH = want                  // same level, new cap
            }
            // Auto: no fixed track, up to the current step's cap (L3 stays within what its license allows)
            val autoCap = if (videoActive && videoPlan.isNotEmpty() && videoStep < videoPlan.size) videoPlan[videoStep].maxH else Int.MAX_VALUE
            val b = trackSelector.buildUponParameters()
            if (maxHeight <= 0) {
                b.clearOverridesOfType(C.TRACK_TYPE_VIDEO).setMaxVideoSize(Int.MAX_VALUE, autoCap)
            } else {
                var matched = false
                loop@ for (g in player.currentTracks.groups) {
                    if (g.type != C.TRACK_TYPE_VIDEO) continue
                    for (i in 0 until g.length) {
                        if (g.getTrackFormat(i).height == maxHeight && g.isTrackSupported(i)) {
                            b.setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, i))
                            matched = true
                            break@loop
                        }
                    }
                }
                if (!matched) b.setMaxVideoSize(Int.MAX_VALUE, maxHeight)
            }
            trackSelector.setParameters(b.build())
        }
    }

    fun setSubtitleTrack(groupIndex: Int) {
        main.post {
            val b = trackSelector.buildUponParameters()
            if (groupIndex < 0) {
                b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            } else {
                val textGroups = player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
                if (groupIndex < textGroups.size) {
                    b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                        .setOverrideForType(TrackSelectionOverride(textGroups[groupIndex].mediaTrackGroup, 0))
                }
            }
            trackSelector.setParameters(b.build())
        }
    }

    // ---- statistics

    private fun resetStats(source: String) {
        streamSource = source
        lastError = ""
        audioDecoder = ""
        videoDecoder = ""
        audioOutput = ""
        bandwidthBps = 0
        droppedFrames = 0
    }

    /** Words written into the file itself (an uploaded song's lyrics tag: MP4 ©lyr, ID3 USLT), for Now Playing. */
    private fun emitEmbeddedLyrics(tracks: Tracks) {
        try {
            for (g in tracks.groups) for (i in 0 until g.length) {
                val md = g.getTrackFormat(i).metadata ?: continue
                for (k in 0 until md.length()) {
                    val e = md.get(k)
                    val text = when (e) {
                        is androidx.media3.extractor.metadata.id3.TextInformationFrame -> if (e.id == "USLT" || e.id.contains("lyr", true)) e.values.joinToString("\n") else null
                        is androidx.media3.extractor.metadata.id3.CommentFrame -> null
                        else -> if (e.javaClass.simpleName.contains("Lyric", true)) e.toString() else null
                    }
                    if (!text.isNullOrBlank()) {
                        diag("LYRICS_FILE", "letra en el archivo: ${text.length} caracteres")
                        sink.onEvent(JSONObject().put("type", "lyrics").put("id", lastAdamId).put("text", text).toString())
                        return
                    }
                }
            }
        } catch (ignored: Throwable) {
        }
    }

    private fun emitError(message: String) {
        try {
            sink.onEvent(JSONObject().put("type", "error").put("message", message).toString())
        } catch (ignored: Exception) {
        }
        emitStats()
    }

    // The format the track selector picked for a track type, even before (or without) its decoder starting.
    private fun selectedFormat(trackType: Int): Format? {
        for (g in player.currentTracks.groups) {
            if (g.type != trackType) continue
            for (i in 0 until g.length) if (g.isTrackSelected(i)) return g.getTrackFormat(i)
        }
        return null
    }

    // Runs on the main thread (player callbacks and the progress tick).
    private fun emitStats() {
        if (!videoActive && !audioActive) return
        try {
            val ev = JSONObject()
                .put("type", "stats")
                .put("engine", if (videoActive) "video" else "audio")
                .put("source", streamSource)
                .put("playing", player.isPlaying)
                .put("state", stateName(player.playbackState))
            if (lastError.isNotEmpty()) ev.put("error", lastError)
            val au = JSONObject()
            var af = player.audioFormat
            if (af == null) { af = selectedFormat(C.TRACK_TYPE_AUDIO); if (af != null) au.put("pending", true) }
            putFormat(au, af)
            if (audioDecoder.isNotEmpty()) au.put("decoder", audioDecoder)
            if (audioOutput.isNotEmpty()) au.put("output", audioOutput)
            ev.put("audio", au)
            if (videoActive) {
                val vi = JSONObject()
                var vf = player.videoFormat
                if (vf == null) { vf = selectedFormat(C.TRACK_TYPE_VIDEO); if (vf != null) vi.put("pending", true) }
                putFormat(vi, vf)
                if (videoDecoder.isNotEmpty()) vi.put("decoder", videoDecoder)
                vi.put("dropped", droppedFrames)
                ev.put("video", vi)
            }
            if (bandwidthBps > 0) ev.put("bandwidth", bandwidthBps)
            ev.put("buffered", max(0L, player.bufferedPosition - player.currentPosition))
            sink.onEvent(ev.toString())
        } catch (ignored: Exception) {
        }
    }

    private fun emitTracks(tracks: Tracks) {
        try {
            val heights = HashSet<Int>()
            val subs = JSONArray()
            var subIdx = 0
            for (g in tracks.groups) {
                if (g.type == C.TRACK_TYPE_VIDEO) {
                    for (i in 0 until g.length) {
                        val h = g.getTrackFormat(i).height
                        if (h > 0 && g.isTrackSupported(i)) heights.add(h)
                    }
                } else if (g.type == C.TRACK_TYPE_TEXT) {
                    val f = g.getTrackFormat(0)
                    val o = JSONObject().put("index", subIdx++)
                    o.put("label", f.label ?: f.language?.uppercase() ?: "Sub $subIdx")
                    subs.put(o)
                }
            }
            sink.onEvent(
                JSONObject().put("type", "tracks").put("heights", JSONArray(heights.sortedDescending())).put("subtitles", subs).toString(),
            )
        } catch (ignored: Exception) {
        }
    }

    // ---- FocalSonic Dolby Atmos resolution (sources.ts + hls-instance.ts + pssh.ts)

    private fun resolveAtmosContext(storefront: String, catalogId: String, devToken: String, userToken: String): AtmosContext? {
        try {
            val resp = JSONObject(AppleHttp.getText("$AMP_API_BASE$storefront/songs/$catalogId?extend=extendedAssetUrls", devToken, userToken))
            val data = resp.optJSONArray("data")
            if (data == null || data.length() == 0) return null
            val attrs = data.getJSONObject(0).optJSONObject("attributes") ?: return null
            val traits = attrs.optJSONArray("audioTraits")
            val hasAtmos = traits != null && (0 until traits.length()).any { traits.optString(it).equals("atmos", ignoreCase = true) }
            if (!hasAtmos) return null
            val ext = attrs.optJSONObject("extendedAssetUrls") ?: return null
            val enhancedMasterUrl = ext.optString("enhancedHls", "")
            if (!enhancedMasterUrl.contains(".m3u8")) return null
            val masterText = AppleHttp.getText(enhancedMasterUrl, devToken, userToken)
            if (masterText.isEmpty()) return null

            // The Atmos ec-3 variant playlists (audio-atmos-2768 first, like FocalSonic)
            val variants = Keys.findAtmosVariantUrls(enhancedMasterUrl, masterText)
            if (variants.isEmpty()) {
                diag("ATMOS_MISS", "No se encontro variante ec-3 en enhancedHls")
                return null
            }
            // Mode 2 (an ec-3 playlist's own Widevine #EXT-X-KEY, not the shared default Atmos key), on every Atmos
            // variant in turn; then Mode 1 (#EXT-X-SESSION-DATA "com.apple.hls.AudioSessionKeyInfo").
            var atmosVariantUrl = variants[0]
            var variantText: String? = null
            var firstText: String? = null
            var keySource: String? = null
            var trackKeyUri: String? = null
            val seen = StringBuilder()
            for (vi in 0 until min(variants.size, 6)) {
                val text = AppleHttp.getText(variants[vi], devToken, userToken)
                if (vi == 0) firstText = text
                val k = Keys.extractMode2KeyUri(text)
                if (seen.isNotEmpty()) seen.append(' ')
                seen.append(Keys.describeKeyLines(text))
                if (k != null) {
                    atmosVariantUrl = variants[vi]
                    variantText = text
                    trackKeyUri = k
                    keySource = "mode2-variant" + if (vi > 0) "#${vi + 1}" else ""
                    break
                }
            }
            if (trackKeyUri == null) {
                variantText = firstText
                trackKeyUri = Keys.extractMode1KeyUri(masterText)
                keySource = "mode1-session"
            }
            if (trackKeyUri == null || !trackKeyUri.contains("base64,")) {
                // Only FairPlay (com.apple.streamingkeydelivery) keys: Apple serves this track's Atmos to its own
                // devices only, and Android's Widevine can't open it. Not a bug: AAC, and the page says so.
                if (seen.indexOf("com.appl") >= 0) {
                    atmosMissReason = "fairplay"
                    diag("ATMOS_FP", "Atmos solo FairPlay en ${variants.size} variante(s) -> AAC; core=${com.megarohas.amtv.Core.loaded} keys=$seen")
                } else {
                    diag("ATMOS_MISS", "Sin llave Widevine trackKeyUri (mode2+mode1 null) keys=$seen")
                }
                return null
            }
            var pssh = Base64.decode(trackKeyUri.substring(trackKeyUri.indexOf("base64,") + 7).trim(), Base64.DEFAULT)
            // The KID from the PSSH itself (v0 with or without algorithm, v1, or a bare 16-byte KID), not byte 34
            val trackKeyId = Core.kid(pssh)
            if (trackKeyId == null) {
                diag("ATMOS_MISS", "No se pudo parsear KID del PSSH (${pssh.size}B)")
                return null
            }
            if (pssh.size == 16) pssh = Core.pssh(trackKeyId)    // bare KID: a real box for license requests
            diag("ATMOS_KEY", "src=$keySource kid=${trackKeyId.hex()} pssh=${pssh.size}B")

            // Each #EXT-X-MAP init segment URL -> the #EXT-X-KEY that precedes it
            val mapUrlToKid = HashMap<String, ByteArray>()
            if (variantText != null) {
                val variantBase = atmosVariantUrl.substring(0, atmosVariantUrl.lastIndexOf('/') + 1)
                var usingTrackKey = false
                var keyCount = 0
                for (rawLine in Keys.lines(variantText)) {
                    val line = rawLine.trim()
                    if (line.startsWith("#EXT-X-KEY:")) {
                        // Widevine PSSH or Apple's ISO-23001-7 bare 16-byte KID, KEYFORMAT or not
                        val kid = Keys.keyIdOfKeyLine(line)
                        if (kid != null) {
                            keyCount++
                            usingTrackKey = !kid.contentEquals(Keys.DEFAULT_ATMOS_KID)
                        }
                    } else if (line.startsWith("#EXT-X-MAP:") && line.contains("URI=\"")) {
                        val s = line.indexOf("URI=\"") + 5
                        val e = line.indexOf('"', s)
                        if (e > s) {
                            val mapUri = line.substring(s, e)
                            val fullMapUrl = if (mapUri.startsWith("http")) mapUri else variantBase + mapUri
                            val kidForMap = if (usingTrackKey) trackKeyId else Keys.DEFAULT_ATMOS_KID
                            // BYTERANGE: several init ranges in one .mp4 would collide, so key by URL@offset
                            val br = Keys.MAP_BYTERANGE.find(line)
                            if (br != null) {
                                val off = br.groups[2]?.value ?: "0"
                                mapUrlToKid["$fullMapUrl@$off"] = kidForMap
                                diag("MAP", "range@$off -> ${if (usingTrackKey) "TRACK" else "DEF"}")
                            } else {
                                mapUrlToKid[fullMapUrl] = kidForMap
                                diag("MAP", "$mapUri -> ${if (usingTrackKey) "TRACK" else "DEF"}")
                            }
                        }
                    }
                }
                diag("VARIANT", "wvKeys=$keyCount maps=${mapUrlToKid.size}")
            }
            return AtmosContext(atmosVariantUrl, trackKeyUri, pssh, trackKeyId, mapUrlToKid)
        } catch (e: Exception) {
            Log.w(TAG, "resolveAtmosContext failed: ${e.message}")
            return null
        }
    }

    // ---- standard webPlayback resolution

    private fun resolveWebPlayback(
        adamId: String, catalogId: String?, isLibrary: Boolean, devToken: String, userToken: String, isVideo: Boolean, quality: String,
        purchasedId: String = "",
    ): String? {
        val body = JSONObject()
        // as MusicKit's fetchMZPlayItem: a library item sends purchaseAdamId (playParams.purchasedId),
        // subscriptionAdamId (the catalogue id) and universalLibraryId; an upload has only the first and last
        when {
            isLibrary -> {
                if (purchasedId.isNotEmpty()) body.put("purchaseAdamId", purchasedId)
                if (!catalogId.isNullOrEmpty()) body.put("subscriptionAdamId", catalogId)
                body.put("universalLibraryId", adamId)
            }
            else -> body.put("salableAdamId", adamId)
        }
        val resp = AppleHttp.postJson(WEB_PLAYBACK_URL, body, devToken, userToken)
        val songList = resp.optJSONArray("songList")
        if (songList == null || songList.length() == 0) {
            // what Apple said instead (failureType / customerMessage), shown to the user for a library song
            lastWebPlaybackError = listOf(resp.optString("failureType"), resp.optString("customerMessage"), resp.optString("dialog").take(80))
                .filter { it.isNotEmpty() }.joinToString(" · ").ifEmpty { resp.toString().take(120) }
            diag("WEBPLAYBACK", "id=$adamId lib=$isLibrary sin songList: $lastWebPlaybackError")
            return null
        }
        val entry = songList.getJSONObject(0)

        if (isVideo) {
            lastVideoAltUrl = null
            val vAssets = entry.optJSONArray("assets")
            var ctrpUrl: String? = null
            val flavors = StringBuilder()
            if (vAssets != null) {
                for (i in 0 until vAssets.length()) {
                    val a = vAssets.getJSONObject(i)
                    val fl = a.optString("flavor", "")
                    val u = a.optString("URL", "")
                    if (flavors.isNotEmpty()) flavors.append(',')
                    flavors.append(fl)
                    if (u.contains(".m3u8") && fl.lowercase().contains("ctrp") && ctrpUrl == null) ctrpUrl = u
                }
            }
            val direct = entry.optString("hls-playlist-url", "")
            diag("VID_ASSETS", "flavors=[$flavors] ctrp=${ctrpUrl != null} hls=${direct.isNotEmpty()}")
            // hls-playlist-url is the video's own master (video + audio + subtitles); a "ctrp" asset is usually an
            // audio rendition, so it is kept only as the last resort of the ladder.
            lastVideoAltUrl = if (direct.isNotEmpty()) ctrpUrl else null
            if (direct.isNotEmpty()) return direct
            if (ctrpUrl != null) return ctrpUrl
        }

        val preferFlavor = if (quality == "aac_64") "32:ctrp64" else "28:ctrp256"
        var firstM3u8: String? = null
        val assets = entry.optJSONArray("assets")
        lastDirectAudio = null
        if (assets != null) {
            val seen = StringBuilder()
            for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                val u = a.optString("URL", "")
                if (seen.isNotEmpty()) seen.append(',')
                seen.append(a.optString("flavor", "?")).append(if (u.contains(".m3u8")) "/hls" else if (u.isNotEmpty()) "/file" else "/-")
                if (!u.contains(".m3u8")) { if (u.startsWith("http") && lastDirectAudio == null) lastDirectAudio = u; continue }
                if (firstM3u8 == null) firstM3u8 = u
                if (a.optString("flavor", "") == preferFlavor) return u
            }
        }
        if (lastDirectAudio == null && isLibrary && firstM3u8 == null) {
            // a cloud upload: MusicKit plays assets[0] as it is (or the entry's own URL)
            lastDirectAudio = assets?.optJSONObject(0)?.optString("URL")?.takeIf { it.startsWith("http") }
                ?: entry.optString("URL").takeIf { it.startsWith("http") }
        }
        if (isLibrary) {
            // a library song's own words, if Apple sends them with it (Get Info → Lyrics in Apple Music)
            entryLyrics = null
            val keys = entry.keys().asSequence().toList()
            diag("AUD_KEYS", keys.joinToString(","))
            for (k in keys) if (k.contains("lyric", true)) {
                val v = entry.opt(k)
                val txt = when (v) { is String -> v; is JSONObject -> v.optString("text").ifEmpty { v.optString("lyrics") }; else -> "" }
                if (txt.length > 20) { entryLyrics = txt; break }
            }
        }
        if (isLibrary) diag("AUD_ASSETS", "lib=$adamId assets=[" + (assets?.let { arr -> (0 until arr.length()).joinToString(",") { i -> arr.optJSONObject(i)?.optString("flavor", "?") ?: "?" } } ?: "") + "] hls=" + entry.has("hls-playlist-url") + " file=" + (lastDirectAudio != null))
        val fallback = if (entry.has("hls-playlist-url")) entry.optString("hls-playlist-url", "") else firstM3u8
        return if (!fallback.isNullOrEmpty()) fallback else null
    }

    companion object {
        private const val TAG = "amtv.player"
        private const val AMP_API_BASE = "https://amp-api.music.apple.com/v1/catalog/"
        private const val WEB_PLAYBACK_URL = "https://play.itunes.apple.com/WebObjects/MZPlay.woa/wa/webPlayback"
        private const val L3_MAX_HEIGHT = 432
        private const val VIDEO_FIRST_FRAME_MS = 25000L

        // Asked on every song; walking the codec list is slow on some boxes, so it is answered once.
        @Volatile private var atmosSupported: Boolean? = null

        @JvmStatic
        fun isAtmosSupported(): Boolean = atmosSupported ?: scanAtmos().also { atmosSupported = it }

        @Volatile private var warmed = false

        /** What the warm-up took, step by step (developer timeline). */
        @Volatile var warmReport = ""
            private set

        /**
         * The first song or video used to wait a long while (codec lists, the secure decoders, the FFmpeg library and
         * the Widevine module all opened on first use). Done once in the background shortly after start.
         */
        @JvmStatic
        fun warmUp(ctx: Context) {
            if (warmed) return
            warmed = true
            val t = Thread({
                val t0 = SystemClock.elapsedRealtime()
                val rep = StringBuilder()
                isAtmosSupported()
                val t1 = SystemClock.elapsedRealtime()
                rep.append("códecs ").append(t1 - t0).append(" ms")
                val mimes = arrayOf(MimeTypes.AUDIO_AAC, MimeTypes.AUDIO_E_AC3_JOC, MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_ALAC, MimeTypes.VIDEO_H264, MimeTypes.VIDEO_H265)
                for (m in mimes) for (secure in booleanArrayOf(false, true)) {
                    try { MediaCodecUtil.getDecoderInfos(m, secure, false) } catch (ignored: Throwable) {}
                }
                val t2 = SystemClock.elapsedRealtime()
                rep.append(", decodificadores ").append(t2 - t1).append(" ms")
                try {
                    Class.forName("androidx.media3.decoder.ffmpeg.FfmpegLibrary").getMethod("isAvailable").invoke(null)
                } catch (ignored: Throwable) {}
                val t3 = SystemClock.elapsedRealtime()
                rep.append(", FFmpeg ").append(t3 - t2).append(" ms")
                var drm: MediaDrm? = null
                try {
                    drm = MediaDrm(C.WIDEVINE_UUID)
                    val session = drm.openSession()
                    drm.closeSession(session)
                } catch (ignored: Throwable) {
                } finally {
                    try { drm?.release() } catch (ignored: Throwable) {}
                }
                val t4 = SystemClock.elapsedRealtime()
                rep.append(", Widevine ").append(t4 - t3).append(" ms")
                // The native core (Rust) loads here too, off the main thread.
                val t5 = SystemClock.elapsedRealtime()
                rep.append(", núcleo nativo ").append(if (Core.loaded) "${Core.version()} " else "no cargó ")
                    .append(SystemClock.elapsedRealtime() - t5).append(" ms")
                warmReport = rep.toString()
                Log.i("AMTV", "warm-up done in ${t4 - t0} ms: $warmReport")
            }, "amtv-warmup")
            t.priority = Thread.MIN_PRIORITY
            t.isDaemon = true
            t.start()
        }

        private fun scanAtmos(): Boolean = try {
            MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos.any { info ->
                !info.isEncoder && info.supportedTypes.any {
                    it.equals(MimeTypes.AUDIO_E_AC3_JOC, ignoreCase = true) || it.equals(MimeTypes.AUDIO_E_AC3, ignoreCase = true)
                }
            }
        } catch (ignored: Exception) {
            false
        }

        // The error and its causes, one line: e.g. "ERROR_CODE_DRM_LICENSE_ACQUISITION_FAILED: ... ← IOException: ...".
        private fun describe(error: PlaybackException): String {
            val sb = StringBuilder(error.errorCodeName)
            var t = error.cause
            var i = 0
            while (t != null && i < 4) {
                sb.append(" ← ").append(t.javaClass.simpleName)
                if (t.message != null) sb.append(": ").append(t.message)
                t = t.cause
                i++
            }
            return sb.toString()
        }

        private fun stateName(s: Int): String = when (s) {
            Player.STATE_IDLE -> "IDLE"
            Player.STATE_BUFFERING -> "BUFFERING"
            Player.STATE_READY -> "READY"
            Player.STATE_ENDED -> "ENDED"
            else -> s.toString()
        }

        private fun encodingName(e: Int): String = when (e) {
            C.ENCODING_PCM_16BIT -> "PCM 16-bit"
            C.ENCODING_PCM_24BIT -> "PCM 24-bit"
            C.ENCODING_PCM_32BIT -> "PCM 32-bit"
            C.ENCODING_PCM_FLOAT -> "PCM float"
            C.ENCODING_AC3 -> "Passthrough AC-3"
            C.ENCODING_E_AC3 -> "Passthrough E-AC-3"
            C.ENCODING_E_AC3_JOC -> "Passthrough E-AC-3 JOC (Atmos)"
            C.ENCODING_AC4 -> "Passthrough AC-4"
            C.ENCODING_DTS -> "Passthrough DTS"
            C.ENCODING_DOLBY_TRUEHD -> "Passthrough TrueHD"
            else -> "encoding $e"
        }

        private fun putFormat(o: JSONObject, f: Format?) {
            if (f == null) return
            f.sampleMimeType?.let { o.put("mime", it) }
            f.containerMimeType?.let { o.put("container", it) }
            f.codecs?.let { o.put("codecs", it) }
            if (f.bitrate != Format.NO_VALUE) o.put("bitrate", f.bitrate)
            if (f.averageBitrate != Format.NO_VALUE) o.put("avgBitrate", f.averageBitrate)
            if (f.peakBitrate != Format.NO_VALUE) o.put("peakBitrate", f.peakBitrate)
            if (f.sampleRate != Format.NO_VALUE) o.put("sampleRate", f.sampleRate)
            if (f.channelCount != Format.NO_VALUE) o.put("channels", f.channelCount)
            if (f.pcmEncoding != Format.NO_VALUE) o.put("pcm", f.pcmEncoding)
            if (f.width != Format.NO_VALUE) o.put("width", f.width)
            if (f.height != Format.NO_VALUE) o.put("height", f.height)
            if (f.frameRate != Format.NO_VALUE.toFloat()) o.put("fps", f.frameRate.toDouble())
            f.label?.let { o.put("label", it) }
            f.language?.let { o.put("lang", it) }
            o.put("drm", f.drmInitData != null)
            val ci = f.colorInfo
            if (ci != null) {
                val hdr = when (ci.colorTransfer) {
                    C.COLOR_TRANSFER_ST2084 -> "HDR10 (PQ)"
                    C.COLOR_TRANSFER_HLG -> "HLG"
                    else -> null
                }
                if (hdr != null) o.put("hdr", hdr)
            }
        }
    }
}

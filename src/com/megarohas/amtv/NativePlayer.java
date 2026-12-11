package com.megarohas.amtv;

import android.app.Activity;
import android.media.DeniedByServerException;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaCryptoException;
import android.media.MediaDrmException;
import android.media.NotProvisionedException;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.PersistableBundle;
import android.util.Base64;
import android.util.Log;
import android.view.Gravity;
import android.view.SurfaceView;
import android.view.View;
import android.widget.FrameLayout;

import androidx.annotation.Nullable;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.ColorInfo;
import androidx.media3.common.C;
import androidx.media3.common.DrmInitData;
import androidx.media3.common.Format;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.Tracks;
import androidx.media3.common.VideoSize;
import androidx.media3.common.text.Cue;
import androidx.media3.common.text.CueGroup;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DataSpec;
import androidx.media3.datasource.TransferListener;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.decoder.CryptoConfig;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.analytics.AnalyticsListener;
import androidx.media3.exoplayer.audio.AudioSink;
import androidx.media3.exoplayer.analytics.PlayerId;
import androidx.media3.exoplayer.drm.DefaultDrmSessionManager;
import androidx.media3.exoplayer.drm.ExoMediaDrm;
import androidx.media3.exoplayer.drm.FrameworkMediaDrm;
import androidx.media3.exoplayer.drm.MediaDrmCallback;
import androidx.media3.exoplayer.drm.MediaDrmCallbackException;
import androidx.media3.exoplayer.hls.HlsMediaSource;
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Self-contained Media3 (ExoPlayer) engine running directly on Android TV.
 * Implements FocalSonic's Dolby Atmos (E-AC-3 JOC) pipeline natively in-process:
 *   1) Resolves extendedAssetUrls.enhancedHls when audioTraits includes "atmos"
 *   2) Extracts the per-track Widevine PSSH URI (Mode 1: AudioSessionKeyInfo / Mode 2: ec-3 #EXT-X-KEY)
 *      and reads the 16-byte Key ID at byte offset 34
 *   3) Rewrites fMP4 `tenc` box KIDs on the fly in AtmosPatchingDataSource (FixAtmosKeyId)
 *   4) Acquires both Widevine licenses (default Atmos PSSH + per-track PSSH) on a shared L3 MultiSession CDM
 */
public class NativePlayer {
    private static final String TAG = "amtv.player";
    private static final String AMP_API_BASE = "https://amp-api.music.apple.com/v1/catalog/";
    private static final String WEB_PLAYBACK_URL = "https://play.itunes.apple.com/WebObjects/MZPlay.woa/wa/webPlayback";
    private static final String WIDEVINE_LICENSE_URL = "https://play.itunes.apple.com/WebObjects/MZPlay.woa/wa/acquireWebPlaybackLicense";
    private static final String WIDEVINE_KEYFORMAT = "urn:uuid:edef8ba9-79d6-4ace-a3c8-27dcd51d21ed";

    // Hardcoded default Dolby Atmos PSSH & 16-byte KID ("000000000000000073312f6531202020" / "\0...s1/e1   ")
    private static final String DEFAULT_ATMOS_PSSH_B64 =
            "AAAAOHBzc2gAAAAA7e+LqXnWSs6jyCfc1R0h7QAAABgSEAAAAAAAAAAAczEvZTEgICBI88aJmwY=";
    private static final String DEFAULT_ATMOS_KEY_URI =
            "data:text/plain;base64," + DEFAULT_ATMOS_PSSH_B64;
    private static final byte[] DEFAULT_ATMOS_PSSH_BYTES =
            Base64.decode(DEFAULT_ATMOS_PSSH_B64, Base64.DEFAULT);
    private static final byte[] DEFAULT_ATMOS_KID =
            Arrays.copyOfRange(DEFAULT_ATMOS_PSSH_BYTES, 34, 50);

    private static final Pattern WV_KEY_URI = Pattern.compile(
            "KEYFORMAT=\"urn:uuid:edef8ba9-79d6-4ace-a3c8-27dcd51d21ed\"[^\r\n]*?URI=\"(data:[^\"]+)\""
                    + "|URI=\"(data:[^\"]+)\"[^\r\n]*?KEYFORMAT=\"urn:uuid:edef8ba9-79d6-4ace-a3c8-27dcd51d21ed\"",
            Pattern.CASE_INSENSITIVE
    );
    // #EXT-X-MAP:...,BYTERANGE="<length>[@<offset>]"
    private static final Pattern MAP_BYTERANGE = Pattern.compile("BYTERANGE=\"(\\d+)(?:@(\\d+))?\"");
    private static final Pattern SESSION_KEY_INFO = Pattern.compile(
            "#EXT-X-SESSION-DATA:[^\r\n]*DATA-ID=\"com\\.apple\\.hls\\.AudioSessionKeyInfo\"[^\r\n]*VALUE=\"([^\"]+)\"",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern MEDIA_AUDIO_LINE = Pattern.compile(
            "#EXT-X-MEDIA:TYPE=AUDIO[^\r\n]*GROUP-ID=\"([^\"]+)\"[^\r\n]*URI=\"([^\"]+)\"",
            Pattern.CASE_INSENSITIVE
    );

    public interface EventSink {
        void onEvent(String jsObject);
        void onVideoMode(boolean active);
    }

    private final EventSink sink;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final ExecutorService drmIo = Executors.newCachedThreadPool();   // extra-key license requests
    private final DefaultTrackSelector trackSelector;
    private final ExoPlayer player;

    private boolean videoActive = false;
    private boolean audioActive = false;
    private boolean atmosEnabled = false;
    private String audioQuality = "aac_256";
    private volatile boolean verboseDiag = false;
    private final ArrayDeque<String> diagRing = new ArrayDeque<>();
    private final SimpleDateFormat diagTimeFmt = new SimpleDateFormat("HH:mm:ss.SSS", Locale.US);

    public void setVerboseDiag(boolean on) {
        this.verboseDiag = on;
        if (on) emitDiagSnapshot();
    }

    public String getDiagDump() {
        synchronized (diagRing) {
            StringBuilder sb = new StringBuilder();
            for (String s : diagRing) {
                if (sb.length() > 0) sb.append('\n');
                sb.append(s);
            }
            return sb.toString();
        }
    }

    private void diag(String tag, String msg) {
        String line = diagTimeFmt.format(new Date()) + " [" + tag + "] " + msg;
        Log.i(TAG, line);
        synchronized (diagRing) {
            diagRing.addLast(line);
            while (diagRing.size() > 40) diagRing.removeFirst();
        }
        if (verboseDiag) emitDiagSnapshot();
    }

    private void emitDiagSnapshot() {
        try {
            JSONArray arr = new JSONArray();
            synchronized (diagRing) {
                for (String s : diagRing) arr.put(s);
            }
            JSONObject ev = new JSONObject();
            ev.put("type", "diag");
            ev.put("lines", arr);
            sink.onEvent(ev.toString());
        } catch (Exception ignored) {}
    }

    // Fallback context if an Atmos stream fails decryption/decoding on this device
    private String fallbackHlsUrl = null;
    private String fallbackKeyUri = null;
    private String lastAdamId, lastDevToken, lastUserToken;
    private boolean lastIsLibrary = false;
    private boolean triedFallback = false;

    // How the picture meets the screen: "fit" (whole picture, bars where the shapes differ), "zoom" (fills the
    // screen in the picture's own proportions, cropping the edges) or "stretch" (fills it, distorted).
    private final SurfaceView surface;
    private String videoScale = "fit";
    private int videoW = 0, videoH = 0, lastParentW = 0, lastParentH = 0;
    private float videoPar = 1f;

    public void setVideoScale(String mode) {
        main.post(() -> {
            videoScale = "zoom".equals(mode) || "stretch".equals(mode) ? mode : "fit";
            applyVideoScale();
        });
    }

    private void applyVideoScale() {
        View parent = surface == null ? null : (View) surface.getParent();
        if (parent == null) return;
        int W = parent.getWidth(), H = parent.getHeight();
        if (W <= 0 || H <= 0) { parent.post(this::applyVideoScale); return; }
        lastParentW = W;
        lastParentH = H;
        int w = W, h = H;
        if (videoW > 0 && videoH > 0 && !"stretch".equals(videoScale)) {
            float aspect = videoW * videoPar / videoH, screen = (float) W / H;
            boolean wider = screen > aspect;                      // the screen is wider than the picture
            if ("zoom".equals(videoScale) ? !wider : wider) { h = H; w = Math.round(H * aspect); }
            else { w = W; h = Math.round(W / aspect); }
        }
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(w, h, Gravity.CENTER);
        // Where the picture sits, for the page to paint the bars around it (colour or blurred cover).
        if (videoActive) {
            sink.onEvent("{\"type\":\"vrect\",\"x\":" + ((W - w) / 2) + ",\"y\":" + ((H - h) / 2)
                    + ",\"w\":" + w + ",\"h\":" + h + ",\"W\":" + W + ",\"H\":" + H + "}");
        }
        ViewGroupLp cur = ViewGroupLp.of(surface);
        if (cur.w == w && cur.h == h) return;
        surface.setLayoutParams(lp);
        diag("VIDEO_SCALE", videoScale + " " + videoW + "x" + videoH + (videoPar != 1f ? " par=" + videoPar : "") + " -> " + w + "x" + h);
    }

    private static final class ViewGroupLp {
        final int w, h;
        ViewGroupLp(int w, int h) { this.w = w; this.h = h; }
        static ViewGroupLp of(View v) {
            android.view.ViewGroup.LayoutParams p = v.getLayoutParams();
            return p == null ? new ViewGroupLp(-9, -9) : new ViewGroupLp(p.width, p.height);
        }
    }
    // Why the last song asked for Atmos got none: "fairplay" when Apple offers it only with FairPlay.
    private volatile String atmosMissReason = null;

    // Music videos: a ladder of ways to play, tried in order on an error or when no frame shows up.
    //  0) the device's own Widevine level (L1 where available) up to 1080p: HD keys, secure decoder (the
    //     surface is marked secure). The grey screen seen earlier was the hidden site's page background
    //     painting over the surface, not the decoder.
    //  1) Widevine L3 (SW_SECURE_CRYPTO), as on the web, up to 432p: Apple's L3 license refuses HD and
    //     even 576p ("Key use prohibited as HDCP or resolution requirements not met")
    //  2) L3 up to 360p
    //  3) the webPlayback ctrp asset with L3, when there is one
    // In the quality menu a height above 432p uses the L1 step, 432p or less the L3 one, from the same second.
    private static final int L3_MAX_HEIGHT = 432;
    private static final class VideoTry {
        final String url; final boolean l3; int maxH;
        VideoTry(String url, boolean l3, int maxH) { this.url = url; this.l3 = l3; this.maxH = maxH; }
    }
    private final List<VideoTry> videoPlan = new ArrayList<>();
    private int videoStep = 0;
    private String vId, vDevToken, vUserToken;
    private boolean vIsLibrary;
    private List<String> vPrimaryKeys;
    private boolean videoForceL3 = false;
    private boolean videoFirstFrame = false;
    private long videoStepAt = 0;
    private volatile String lastVideoAltUrl = null;
    private static final long VIDEO_FIRST_FRAME_MS = 25000;

    // Playback statistics (Settings → Playback statistics): what is really playing, sent to the page.
    private String streamSource = "";                 // which Apple endpoint the stream came from
    private String audioDecoder = "", videoDecoder = "";
    private String audioOutput = "";                  // how the AudioTrack was opened: PCM or passthrough
    private long bandwidthBps = 0;
    private int droppedFrames = 0;
    private int statsTick = 0;
    private String lastError = "";

    private final Runnable progressTick = new Runnable() {
        @Override
        public void run() {
            if (!videoActive && !audioActive) return;
            if (videoActive && !videoFirstFrame && videoStepAt > 0
                    && android.os.SystemClock.uptimeMillis() - videoStepAt > VIDEO_FIRST_FRAME_MS) {
                videoStepAt = 0;
                String why = "sin imagen en " + (VIDEO_FIRST_FRAME_MS / 1000) + "s (" + stateName(player.getPlaybackState())
                        + (player.getVideoFormat() == null ? ", sin pista de video" : "") + ")";
                diag("VIDEO_STALL", why);
                if (!nextVideoStep("NO_FIRST_FRAME")) emitError("NO_FIRST_FRAME: " + why);
            }
            long pos = Math.max(0, player.getCurrentPosition());
            long dur = Math.max(0, player.getDuration());
            sink.onEvent("{\"type\":\"progress\",\"pos\":" + pos + ",\"dur\":" + dur + "}");
            if ((statsTick++ & 1) == 0) emitStats();      // once a second
            main.postDelayed(this, 500);
        }
    };

    public NativePlayer(Activity activity, SurfaceView surfaceView, EventSink sink) {
        this.sink = sink;
        this.trackSelector = new DefaultTrackSelector(activity);

        DefaultRenderersFactory rf = new DefaultRenderersFactory(activity)
                .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
                .setEnableDecoderFallback(true);

        this.player = new ExoPlayer.Builder(activity, rf)
                .setTrackSelector(trackSelector)
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(C.USAGE_MEDIA)
                        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                        .build(), true)
                .build();

        this.player.setVideoSurfaceView(surfaceView);
        this.surface = surfaceView;
        // A full-screen surface stretches any picture to the screen's shape (a 4:3 video came out 16:9): the
        // surface is sized to the video instead, by the mode chosen in the player (fit, zoom, stretch).
        surfaceView.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            View p = (View) v.getParent();
            if (p != null && (p.getWidth() != lastParentW || p.getHeight() != lastParentH)) applyVideoScale();
        });
        this.player.addListener(new Player.Listener() {
            @Override
            public void onVideoSizeChanged(VideoSize vs) {
                if (vs.width <= 0 || vs.height <= 0) return;
                videoW = vs.width;
                videoH = vs.height;
                videoPar = vs.pixelWidthHeightRatio > 0 ? vs.pixelWidthHeightRatio : 1f;
                applyVideoScale();
            }

            @Override
            public void onIsPlayingChanged(boolean isPlaying) {
                sink.onEvent("{\"type\":\"state\",\"playing\":" + isPlaying + "}");
            }

            @Override
            public void onRenderedFirstFrame() {
                if (videoActive && !videoFirstFrame) {
                    videoFirstFrame = true;
                    diag("VIDEO_OK", "primer cuadro (paso " + (videoStep + 1) + "/" + videoPlan.size() + ")");
                    sink.onEvent("{\"type\":\"firstframe\"}");
                }
            }

            @Override
            public void onPlaybackStateChanged(int state) {
                if (state == Player.STATE_ENDED && (audioActive || videoActive)) {
                    sink.onEvent("{\"type\":\"ended\"}");
                }
            }

            @Override
            public void onTracksChanged(Tracks tracks) {
                emitTracks(tracks);
                emitStats();
            }

            @Override
            public void onPlayerError(PlaybackException error) {
                Throwable root = error;
                while (root.getCause() != null) root = root.getCause();
                long posMs = Math.max(0, player.getCurrentPosition());
                diag("ERROR", error.getErrorCodeName() + " @" + (posMs / 1000) + "s -> "
                        + root.getClass().getSimpleName() + ": " + root.getMessage());
                Log.w(TAG, "Playback error: " + error.getErrorCodeName() + " / " + error.getMessage(), error);
                lastError = describe(error);
                if (videoActive && nextVideoStep(error.getErrorCodeName())) return;
                emitError(lastError);
                if (audioActive && !triedFallback && fallbackHlsUrl != null) {
                    triedFallback = true;
                    // Carry on from where the Atmos stream stopped, and let the page say why the sound changed.
                    long resumeAt = Math.max(0, player.getCurrentPosition());
                    diag("FALLBACK", "Cambiando a webPlayback AAC (pos=" + (resumeAt / 1000) + "s)");
                    applyAudioTrackPrefs(false, "aac_256");
                    resetStats("webPlayback (" + error.getErrorCodeName() + " → fallback)");
                    startHls(fallbackHlsUrl, fallbackKeyUri, null, null, lastAdamId, lastIsLibrary, lastDevToken, lastUserToken);
                    if (resumeAt > 0) player.seekTo(resumeAt);
                    sink.onEvent("{\"type\":\"fallback\",\"from\":\"atmos\",\"to\":\"aac\",\"pos\":" + resumeAt + "}");
                }
            }

            @Override
            public void onCues(CueGroup cueGroup) {
                StringBuilder sb = new StringBuilder();
                for (Cue c : cueGroup.cues) {
                    if (c.text != null) {
                        if (sb.length() > 0) sb.append('\n');
                        sb.append(c.text);
                    }
                }
                try {
                    JSONObject ev = new JSONObject();
                    ev.put("type", "cue");
                    ev.put("text", sb.toString());
                    sink.onEvent(ev.toString());
                } catch (Exception ignored) {}
            }
        });

        this.player.addAnalyticsListener(new AnalyticsListener() {
            @Override
            public void onAudioDecoderInitialized(EventTime t, String name, long initializedMs, long durationMs) {
                audioDecoder = name; emitStats();
            }

            @Override
            public void onVideoDecoderInitialized(EventTime t, String name, long initializedMs, long durationMs) {
                videoDecoder = name; emitStats();
            }

            @Override
            public void onAudioTrackInitialized(EventTime t, AudioSink.AudioTrackConfig c) {
                audioOutput = encodingName(c.encoding) + (c.offload ? " offload" : "") + (c.tunneling ? " tunneled" : "")
                        + " · " + c.sampleRate + " Hz";
                emitStats();
            }

            @Override
            public void onBandwidthEstimate(EventTime t, int loadMs, long bytes, long bitrateEstimate) {
                bandwidthBps = bitrateEstimate;
            }

            @Override
            public void onDroppedVideoFrames(EventTime t, int dropped, long elapsedMs) {
                droppedFrames += dropped;
            }
        });
    }

    public boolean isActive() { return videoActive || audioActive; }
    public boolean isVideoActive() { return videoActive; }
    public boolean isAudioActive() { return audioActive; }
    public boolean isPlaying() { return player.isPlaying(); }

    // Asked on every song; walking the codec list is slow on some boxes, so it is answered once.
    private static volatile Boolean atmosSupported = null;

    public static boolean isAtmosSupported() {
        Boolean known = atmosSupported;
        if (known != null) return known;
        boolean yes = scanAtmos();
        atmosSupported = yes;
        return yes;
    }

    private static volatile boolean warmed = false;
    /** What the warm-up took, step by step (developer timeline). */
    public static volatile String warmReport = "";

    /**
     * The first song or video used to wait a long while (codec lists, the secure decoders, the FFmpeg library and the
     * Widevine module all opened on first use). Done once in the background shortly after start, so they are ready.
     */
    public static void warmUp(final android.content.Context ctx) {
        if (warmed) return;
        warmed = true;
        Thread t = new Thread(() -> {
            long t0 = android.os.SystemClock.elapsedRealtime();
            StringBuilder rep = new StringBuilder();
            isAtmosSupported();
            long t1 = android.os.SystemClock.elapsedRealtime();
            rep.append("códecs ").append(t1 - t0).append(" ms");
            String[] mimes = { MimeTypes.AUDIO_AAC, MimeTypes.AUDIO_E_AC3_JOC, MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_ALAC, MimeTypes.VIDEO_H264, MimeTypes.VIDEO_H265 };
            for (String m : mimes) {
                for (boolean secure : new boolean[] { false, true }) {
                    try { androidx.media3.exoplayer.mediacodec.MediaCodecUtil.getDecoderInfos(m, secure, false); } catch (Throwable ignored) {}
                }
            }
            long t2 = android.os.SystemClock.elapsedRealtime();
            rep.append(", decodificadores ").append(t2 - t1).append(" ms");
            try {
                Class<?> ff = Class.forName("androidx.media3.decoder.ffmpeg.FfmpegLibrary");
                ff.getMethod("isAvailable").invoke(null);
            } catch (Throwable ignored) {}
            long t3 = android.os.SystemClock.elapsedRealtime();
            rep.append(", FFmpeg ").append(t3 - t2).append(" ms");
            android.media.MediaDrm drm = null;
            try {
                drm = new android.media.MediaDrm(C.WIDEVINE_UUID);
                byte[] session = drm.openSession();
                drm.closeSession(session);
            } catch (Throwable ignored) {
            } finally {
                if (drm != null) { try { drm.release(); } catch (Throwable ignored) {} }
            }
            long t4 = android.os.SystemClock.elapsedRealtime();
            rep.append(", Widevine ").append(t4 - t3).append(" ms");
            warmReport = rep.toString();
            android.util.Log.i("AMTV", "warm-up done in " + (t4 - t0) + " ms: " + warmReport);
        }, "amtv-warmup");
        t.setPriority(Thread.MIN_PRIORITY);
        t.setDaemon(true);
        t.start();
    }

    private static boolean scanAtmos() {
        try {
            MediaCodecList list = new MediaCodecList(MediaCodecList.ALL_CODECS);
            for (MediaCodecInfo info : list.getCodecInfos()) {
                if (info.isEncoder()) continue;
                for (String type : info.getSupportedTypes()) {
                    if (MimeTypes.AUDIO_E_AC3_JOC.equalsIgnoreCase(type)
                            || MimeTypes.AUDIO_E_AC3.equalsIgnoreCase(type)) {
                        return true;
                    }
                }
            }
        } catch (Exception ignored) {}
        return false;
    }

    public void updateAudioSettings(boolean atmos, String quality) {
        this.atmosEnabled = atmos;
        this.audioQuality = quality == null ? "aac_256" : quality;
        main.post(() -> applyAudioTrackPrefs(this.atmosEnabled, this.audioQuality));
    }

    private void applyAudioTrackPrefs(boolean atmos, String quality) {
        DefaultTrackSelector.Parameters.Builder b = trackSelector.buildUponParameters();
        if (atmos) {
            b.setPreferredAudioMimeTypes(
                    MimeTypes.AUDIO_E_AC3_JOC,
                    MimeTypes.AUDIO_E_AC3,
                    MimeTypes.AUDIO_AC3,
                    MimeTypes.AUDIO_ALAC,
                    MimeTypes.AUDIO_AAC
            );
            b.setMaxAudioBitrate(Integer.MAX_VALUE);
        } else if ("alac_lossless".equals(quality)) {
            b.setPreferredAudioMimeTypes(MimeTypes.AUDIO_ALAC, MimeTypes.AUDIO_AAC);
            b.setMaxAudioBitrate(2_500_000);
        } else if ("alac_hires".equals(quality) || "highest".equals(quality)) {
            b.setPreferredAudioMimeTypes(MimeTypes.AUDIO_ALAC, MimeTypes.AUDIO_AAC);
            b.setMaxAudioBitrate(Integer.MAX_VALUE);
        } else if ("aac_64".equals(quality)) {
            b.setPreferredAudioMimeTypes(MimeTypes.AUDIO_AAC);
            b.setMaxAudioBitrate(96_000);
        } else {
            b.setPreferredAudioMimeTypes(MimeTypes.AUDIO_AAC);
            b.setMaxAudioBitrate(320_000);
        }
        trackSelector.setParameters(b.build());
    }

    public void playVideo(String jsonPayload) {
        io.execute(() -> {
            try {
                JSONObject req = new JSONObject(jsonPayload);
                String id = req.getString("id");
                String devToken = req.getString("devToken");
                String userToken = req.getString("userToken");
                boolean isLibrary = id.startsWith("i.");

                String hlsUrl = resolveWebPlayback(id, null, isLibrary, devToken, userToken, true, "highest");
                if (hlsUrl == null) {
                    Log.w(TAG, "No HLS URL for video " + id);
                    main.post(() -> emitError("webPlayback: no hls-playlist-url for video " + id));
                    return;
                }
                // Every key of the video (audio, each resolution tier, key rotation) before Widevine starts
                List<String> videoKeys = collectWidevineKeyUris(hlsUrl, devToken, userToken);
                String alt = lastVideoAltUrl;
                diag("VIDEO", "id=" + id + " keys=" + videoKeys.size() + " alt=" + (alt != null));
                main.post(() -> {
                    videoPlan.clear();
                    videoPlan.add(new VideoTry(hlsUrl, false, 1080));
                    videoPlan.add(new VideoTry(hlsUrl, true, L3_MAX_HEIGHT));
                    videoPlan.add(new VideoTry(hlsUrl, true, 360));
                    if (alt != null && !alt.equals(hlsUrl)) videoPlan.add(new VideoTry(alt, true, L3_MAX_HEIGHT));
                    videoStep = 0;
                    vId = id; vIsLibrary = isLibrary; vDevToken = devToken; vUserToken = userToken;
                    vPrimaryKeys = videoKeys;
                    resetStats("webPlayback (hls-playlist-url)");
                    videoActive = true;
                    audioActive = false;
                    triedFallback = true;
                    fallbackHlsUrl = null;
                    fallbackKeyUri = null;
                    sink.onVideoMode(true);
                    applyAudioTrackPrefs(atmosEnabled, audioQuality);
                    // Prefer Widevine-compatible H.264 (avc1); each step of the ladder sets its own height cap
                    trackSelector.setParameters(trackSelector.buildUponParameters()
                            .setPreferredVideoMimeTypes(MimeTypes.VIDEO_H264, MimeTypes.VIDEO_H265)
                            .build());
                    startVideoStep();
                });
            } catch (Exception e) {
                Log.e(TAG, "playVideo failed", e);
                main.post(() -> emitError("playVideo: " + e.getClass().getSimpleName() + ": " + e.getMessage()));
            }
        });
    }

    /** Starts the current step of the video ladder (main thread). */
    private void startVideoStep() {
        if (videoStep >= videoPlan.size()) return;
        VideoTry t = videoPlan.get(videoStep);
        videoForceL3 = t.l3;
        videoFirstFrame = false;
        videoStepAt = android.os.SystemClock.uptimeMillis();
        trackSelector.setParameters(trackSelector.buildUponParameters()
                .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                .setMaxVideoSize(Integer.MAX_VALUE, t.maxH)
                .build());
        diag("VIDEO_TRY", (videoStep + 1) + "/" + videoPlan.size() + " " + (t.l3 ? "L3" : "nivel nativo") + " <=" + t.maxH + "p"
                + (videoStep > 0 && !t.url.equals(videoPlan.get(0).url) ? " asset alterno" : ""));
        if (vPrimaryKeys != null && t.url.equals(videoPlan.get(0).url)) {
            String keyUri = vPrimaryKeys.isEmpty() ? null : vPrimaryKeys.get(0);
            startHls(t.url, keyUri, null, vPrimaryKeys, vId, vIsLibrary, vDevToken, vUserToken);
            return;
        }
        final int step = videoStep;
        io.execute(() -> {
            List<String> keys = collectWidevineKeyUris(t.url, vDevToken, vUserToken);
            main.post(() -> {
                if (!videoActive || videoStep != step) return;
                startHls(t.url, keys.isEmpty() ? null : keys.get(0), null, keys, vId, vIsLibrary, vDevToken, vUserToken);
            });
        });
    }

    /** On a video error or no picture: the next way to play, if any is left. True when one was started. */
    private boolean nextVideoStep(String reason) {
        if (videoStep + 1 >= videoPlan.size()) return false;
        long resumeAt = Math.max(0, player.getCurrentPosition());
        videoStep++;
        diag("FALLBACK", "video: " + reason + " -> paso " + (videoStep + 1) + "/" + videoPlan.size());
        resetStats("webPlayback video (" + reason + " → " + (videoStep + 1) + "/" + videoPlan.size() + ")");
        sink.onEvent("{\"type\":\"retry\",\"step\":" + (videoStep + 1) + ",\"of\":" + videoPlan.size()
                + ",\"reason\":" + JSONObject.quote(reason) + "}");
        startVideoStep();
        if (resumeAt > 1000) player.seekTo(resumeAt);
        return true;
    }

    public void playAudio(String jsonPayload) {
        io.execute(() -> {
            try {
                JSONObject req = new JSONObject(jsonPayload);
                String id = req.getString("id");
                String catalogId = req.optString("catalogId", "");
                if (catalogId.isEmpty() && id.matches("\\d+")) catalogId = id;
                String sf = req.optString("storefront", "us");
                String devToken = req.getString("devToken");
                String userToken = req.getString("userToken");
                boolean atmos = req.optBoolean("dolbyAtmos", false);
                String quality = req.optString("audioQuality", "aac_256");
                boolean isLibrary = id.startsWith("i.") || "library-songs".equals(req.optString("type"));

                this.atmosEnabled = atmos;
                this.audioQuality = quality;

                // 1) Resolve standard Widevine HLS stream from webPlayback (also serves as safe fallback)
                String standardUrl = resolveWebPlayback(id, catalogId, isLibrary, devToken, userToken, false, quality);
                List<String> standardKeys = standardUrl != null
                        ? collectWidevineKeyUris(standardUrl, devToken, userToken)
                        : Collections.<String>emptyList();
                String standardKeyUri = standardKeys.isEmpty() ? null : standardKeys.get(0);

                // 2) FocalSonic Atmos path: query extendedAssetUrls.enhancedHls, extract ec-3 variant + track KID
                AtmosContext atmosCtx = null;
                String primaryUrl = standardUrl;
                String primaryKeyUri = standardKeyUri;
                String licenseAdamId = !catalogId.isEmpty() ? catalogId : id;

                diag("AUDIO", "id=" + id + " cat=" + catalogId + " atmos=" + atmos + " q=" + quality + " hwAtmos=" + isAtmosSupported());
                atmosMissReason = null;
                if (atmos && !catalogId.isEmpty()) {
                    atmosCtx = resolveAtmosContext(sf, catalogId, devToken, userToken);
                    if (atmosCtx != null) {
                        diag("ATMOS_OK", "maps=" + atmosCtx.mapUrlToKid.size() + " trackKid=" + bytesToHex(atmosCtx.trackKeyId));
                        primaryUrl = atmosCtx.playlistUrl;
                        primaryKeyUri = atmosCtx.trackKeyUri;
                    } else {
                        diag("ATMOS_MISS", "Sin Atmos disponible para cat=" + catalogId + " -> webPlayback");
                    }
                }

                if (primaryUrl == null) {
                    Log.w(TAG, "No playable HLS stream for song " + id);
                    return;
                }

                final String finalPrimary = primaryUrl;
                final String finalPrimaryKey = primaryKeyUri;
                final String finalFallback = (standardUrl != null && !standardUrl.equals(primaryUrl)) ? standardUrl : null;
                final AtmosContext finalAtmos = atmosCtx;
                final String finalFallbackKey = standardKeyUri;
                final String finalLicenseId = finalAtmos != null ? licenseAdamId : id;
                final boolean finalIsLibrary = finalAtmos != null || isLibrary;
                final String source = finalAtmos != null ? "enhancedHls (Atmos ec-3, KID patch)" : "webPlayback";
                main.post(() -> {
                    resetStats(source);
                    videoActive = false;
                    audioActive = true;
                    triedFallback = false;
                    fallbackHlsUrl = finalFallback;
                    fallbackKeyUri = finalFallbackKey;
                    lastAdamId = id;
                    lastIsLibrary = isLibrary;
                    lastDevToken = devToken;
                    lastUserToken = userToken;
                    sink.onVideoMode(false);
                    applyAudioTrackPrefs(finalAtmos != null, quality);
                    startHls(finalPrimary, finalPrimaryKey, finalAtmos, finalAtmos != null ? null : standardKeys,
                            finalLicenseId, finalIsLibrary, devToken, userToken);
                    if (finalAtmos == null && "fairplay".equals(atmosMissReason)) {
                        sink.onEvent("{\"type\":\"fallback\",\"from\":\"atmos\",\"to\":\"aac\",\"reason\":\"fairplay\"}");
                    }
                });
            } catch (Exception e) {
                Log.e(TAG, "playAudio failed", e);
            }
        });
    }

    private void startHls(
            String hlsUrl,
            String fallbackUri,
            @Nullable AtmosContext atmosCtx,
            @Nullable List<String> knownKeyUris,
            String adamId,
            boolean isLibrary,
            String devToken,
            String userToken) {

        Map<String, String> headers = new HashMap<>();
        headers.put("Authorization", "Bearer " + devToken);
        headers.put("Media-User-Token", userToken);
        headers.put("X-Apple-Music-User-Token", userToken);
        headers.put("Origin", "https://music.apple.com");
        headers.put("Referer", "https://music.apple.com/");

        DefaultHttpDataSource.Factory httpFactory = new DefaultHttpDataSource.Factory()
                .setDefaultRequestProperties(headers)
                .setAllowCrossProtocolRedirects(true);

        // Apple's playlists say METHOD=ISO-23001-7 and give Widevine keys as bare key IDs: rewritten for Media3.
        DiagLogger diagLog = this::diag;
        // Music videos: hvc1/dvh1 variants are dropped from the master when avc1 ones exist (see rewritePlaylist)
        DataSource.Factory playlistFactory = new PlaylistRewritingDataSource.Factory(httpFactory, videoActive, diagLog,
                new ConcurrentHashMap<>());
        DataSource.Factory dsFactory = atmosCtx != null
                ? new AtmosPatchingDataSource.Factory(playlistFactory, atmosCtx.keyMap, atmosCtx.mapUrlToKid, diagLog)
                : playlistFactory;

        AppleWidevineCallback drmCallback = new AppleWidevineCallback(
                hlsUrl, adamId, isLibrary, fallbackUri, atmosCtx, knownKeyUris, devToken, userToken, diagLog);

        // Widevine L3 (SW_SECURE_CRYPTO) for audio/Atmos and, by default, video, as on the web, so the license
        // exchange matches Apple's; the video ladder can ask for the device's own level as a second try.
        // MultiKeyExoMediaDrm loads every key of the stream (Atmos: default + track) into each session.
        final boolean forceL3 = !videoActive || videoForceL3;
        ExoMediaDrm.Provider drmProvider = uuid -> {
            ExoMediaDrm base = FrameworkMediaDrm.DEFAULT_PROVIDER.acquireExoMediaDrm(uuid);
            if (forceL3) {
                try { base.setPropertyString("securityLevel", "L3"); } catch (Exception ignored) {}
            } else {
                try { diag("DRM_LEVEL", "video securityLevel=" + base.getPropertyString("securityLevel")); } catch (Exception ignored) {}
            }
            return new MultiKeyExoMediaDrm(base, drmCallback, drmIo, diagLog);
        };

        // MultiSession + no keepalive timeout: sessions are not evicted while the stream plays.
        DefaultDrmSessionManager drmManager = new DefaultDrmSessionManager.Builder()
                .setUuidAndExoMediaDrmProvider(C.WIDEVINE_UUID, drmProvider)
                .setMultiSession(true)
                .setSessionKeepaliveMs(C.TIME_UNSET)
                .build(drmCallback);

        HlsMediaSource.Factory hlsFactory = new HlsMediaSource.Factory(dsFactory)
                .setDrmSessionManagerProvider(mediaItem -> drmManager);

        MediaItem item = new MediaItem.Builder()
                .setUri(Uri.parse(hlsUrl))
                .setMimeType(MimeTypes.APPLICATION_M3U8)
                .build();

        player.setMediaSource(hlsFactory.createMediaSource(item));
        player.prepare();
        player.setPlayWhenReady(true);

        main.removeCallbacks(progressTick);
        main.post(progressTick);
    }

    public void toggle() {
        main.post(() -> {
            if (player.isPlaying()) player.pause();
            else player.play();
        });
    }

    public void pause() { main.post(player::pause); }
    public void play()  { main.post(player::play); }

    public void seekToMs(long ms) {
        main.post(() -> {
            long target = Math.max(0, ms);
            if (player.getDuration() > 0) target = Math.min(target, player.getDuration());
            player.seekTo(target);
        });
    }

    public void seekDeltaSec(int deltaSec) {
        main.post(() -> {
            long target = Math.max(0, player.getCurrentPosition() + deltaSec * 1000L);
            if (player.getDuration() > 0) target = Math.min(target, player.getDuration());
            player.seekTo(target);
        });
    }

    public void stop() {
        main.post(() -> {
            main.removeCallbacks(progressTick);
            player.stop();
            player.clearMediaItems();
            boolean wasVideo = videoActive;
            videoActive = false;
            videoStepAt = 0;
            videoPlan.clear();
            audioActive = false;
            fallbackHlsUrl = null;
            fallbackKeyUri = null;
            sink.onEvent("{\"type\":\"stats\",\"engine\":null}");
            if (wasVideo) sink.onVideoMode(false);
        });
    }

    public void release() {
        stop();
        io.shutdownNow();
        drmIo.shutdownNow();
        main.post(player::release);
    }

    public void setVideoQuality(int maxHeight) {
        main.post(() -> {
            if (videoActive && !videoPlan.isEmpty() && videoStep < videoPlan.size()) {
                // Auto: the best the step in use allows (1080p on L1; L3's cap if L1 did not work here)
                int want = maxHeight <= 0 ? videoPlan.get(videoStep).maxH : maxHeight;
                boolean needL1 = want > L3_MAX_HEIGHT;
                VideoTry cur = videoPlan.get(videoStep);
                if (needL1 == cur.l3) {
                    int target = -1;
                    for (int i = 0; i < videoPlan.size(); i++) {
                        VideoTry t = videoPlan.get(i);
                        if (t.url.equals(cur.url) && t.l3 == !needL1 && (target < 0 || t.maxH > videoPlan.get(target).maxH)) target = i;
                    }
                    if (target >= 0) {
                        long resumeAt = Math.max(0, player.getCurrentPosition());
                        if (needL1) videoPlan.get(target).maxH = want;
                        videoStep = target;
                        diag("VIDEO_QUALITY", want + "p -> " + (needL1 ? "nivel nativo" : "L3"));
                        resetStats("webPlayback video (" + want + "p)");
                        startVideoStep();
                        if (resumeAt > 1000) player.seekTo(resumeAt);
                        return;
                    }
                }
                if (maxHeight > 0) cur.maxH = want;                // same level, new cap
            }
            // Auto: no fixed track, up to the current step's cap (L3 stays within what its license allows)
            int autoCap = videoActive && !videoPlan.isEmpty() && videoStep < videoPlan.size()
                    ? videoPlan.get(videoStep).maxH : Integer.MAX_VALUE;
            DefaultTrackSelector.Parameters.Builder b = trackSelector.buildUponParameters();
            if (maxHeight <= 0) {
                b.clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                 .setMaxVideoSize(Integer.MAX_VALUE, autoCap);
            } else {
                boolean matched = false;
                for (Tracks.Group g : player.getCurrentTracks().getGroups()) {
                    if (g.getType() != C.TRACK_TYPE_VIDEO) continue;
                    for (int i = 0; i < g.length; i++) {
                        if (g.getTrackFormat(i).height == maxHeight && g.isTrackSupported(i)) {
                            b.setOverrideForType(new TrackSelectionOverride(g.getMediaTrackGroup(), i));
                            matched = true;
                            break;
                        }
                    }
                    if (matched) break;
                }
                if (!matched) b.setMaxVideoSize(Integer.MAX_VALUE, maxHeight);
            }
            trackSelector.setParameters(b.build());
        });
    }

    public void setSubtitleTrack(int groupIndex) {
        main.post(() -> {
            DefaultTrackSelector.Parameters.Builder b = trackSelector.buildUponParameters();
            if (groupIndex < 0) {
                b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true);
            } else {
                List<Tracks.Group> textGroups = new ArrayList<>();
                for (Tracks.Group g : player.getCurrentTracks().getGroups()) {
                    if (g.getType() == C.TRACK_TYPE_TEXT) textGroups.add(g);
                }
                if (groupIndex < textGroups.size()) {
                    b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                     .setOverrideForType(new TrackSelectionOverride(textGroups.get(groupIndex).getMediaTrackGroup(), 0));
                }
            }
            trackSelector.setParameters(b.build());
        });
    }

    private void resetStats(String source) {
        streamSource = source;
        lastError = "";
        audioDecoder = videoDecoder = audioOutput = "";
        bandwidthBps = 0;
        droppedFrames = 0;
    }

    // The error and its causes, one line: e.g. "ERROR_CODE_DRM_LICENSE_ACQUISITION_FAILED: ... ← IOException: ...".
    private static String describe(PlaybackException error) {
        StringBuilder sb = new StringBuilder(error.getErrorCodeName());
        Throwable t = error.getCause();
        for (int i = 0; t != null && i < 4; i++, t = t.getCause()) {
            sb.append(" ← ").append(t.getClass().getSimpleName());
            if (t.getMessage() != null) sb.append(": ").append(t.getMessage());
        }
        return sb.toString();
    }

    private void emitError(String message) {
        try {
            JSONObject ev = new JSONObject();
            ev.put("type", "error");
            ev.put("message", message);
            sink.onEvent(ev.toString());
        } catch (Exception ignored) {}
        emitStats();
    }

    private static String stateName(int s) {
        switch (s) {
            case Player.STATE_IDLE: return "IDLE";
            case Player.STATE_BUFFERING: return "BUFFERING";
            case Player.STATE_READY: return "READY";
            case Player.STATE_ENDED: return "ENDED";
            default: return String.valueOf(s);
        }
    }

    // The format the track selector picked for a track type, even before (or without) its decoder starting.
    private Format selectedFormat(int trackType) {
        for (Tracks.Group g : player.getCurrentTracks().getGroups()) {
            if (g.getType() != trackType) continue;
            for (int i = 0; i < g.length; i++) if (g.isTrackSelected(i)) return g.getTrackFormat(i);
        }
        return null;
    }

    private static String encodingName(int e) {
        switch (e) {
            case C.ENCODING_PCM_16BIT: return "PCM 16-bit";
            case C.ENCODING_PCM_24BIT: return "PCM 24-bit";
            case C.ENCODING_PCM_32BIT: return "PCM 32-bit";
            case C.ENCODING_PCM_FLOAT: return "PCM float";
            case C.ENCODING_AC3: return "Passthrough AC-3";
            case C.ENCODING_E_AC3: return "Passthrough E-AC-3";
            case C.ENCODING_E_AC3_JOC: return "Passthrough E-AC-3 JOC (Atmos)";
            case C.ENCODING_AC4: return "Passthrough AC-4";
            case C.ENCODING_DTS: return "Passthrough DTS";
            case C.ENCODING_DOLBY_TRUEHD: return "Passthrough TrueHD";
            default: return "encoding " + e;
        }
    }

    private static void putFormat(JSONObject o, Format f) throws Exception {
        if (f == null) return;
        if (f.sampleMimeType != null) o.put("mime", f.sampleMimeType);
        if (f.containerMimeType != null) o.put("container", f.containerMimeType);
        if (f.codecs != null) o.put("codecs", f.codecs);
        if (f.bitrate != Format.NO_VALUE) o.put("bitrate", f.bitrate);
        if (f.averageBitrate != Format.NO_VALUE) o.put("avgBitrate", f.averageBitrate);
        if (f.peakBitrate != Format.NO_VALUE) o.put("peakBitrate", f.peakBitrate);
        if (f.sampleRate != Format.NO_VALUE) o.put("sampleRate", f.sampleRate);
        if (f.channelCount != Format.NO_VALUE) o.put("channels", f.channelCount);
        if (f.pcmEncoding != Format.NO_VALUE) o.put("pcm", f.pcmEncoding);
        if (f.width != Format.NO_VALUE) o.put("width", f.width);
        if (f.height != Format.NO_VALUE) o.put("height", f.height);
        if (f.frameRate != Format.NO_VALUE) o.put("fps", f.frameRate);
        if (f.label != null) o.put("label", f.label);
        if (f.language != null) o.put("lang", f.language);
        o.put("drm", f.drmInitData != null);
        ColorInfo ci = f.colorInfo;
        if (ci != null) {
            String hdr = ci.colorTransfer == C.COLOR_TRANSFER_ST2084 ? "HDR10 (PQ)"
                    : ci.colorTransfer == C.COLOR_TRANSFER_HLG ? "HLG" : null;
            if (hdr != null) o.put("hdr", hdr);
        }
    }

    // Runs on the main thread (player callbacks and the progress tick).
    private void emitStats() {
        if (!videoActive && !audioActive) return;
        try {
            JSONObject ev = new JSONObject();
            ev.put("type", "stats");
            ev.put("engine", videoActive ? "video" : "audio");
            ev.put("source", streamSource);
            ev.put("playing", player.isPlaying());
            ev.put("state", stateName(player.getPlaybackState()));
            if (!lastError.isEmpty()) ev.put("error", lastError);
            JSONObject au = new JSONObject();
            Format af = player.getAudioFormat();
            if (af == null) { af = selectedFormat(C.TRACK_TYPE_AUDIO); if (af != null) au.put("pending", true); }
            putFormat(au, af);
            if (!audioDecoder.isEmpty()) au.put("decoder", audioDecoder);
            if (!audioOutput.isEmpty()) au.put("output", audioOutput);
            ev.put("audio", au);
            if (videoActive) {
                JSONObject vi = new JSONObject();
                Format vf = player.getVideoFormat();
                if (vf == null) { vf = selectedFormat(C.TRACK_TYPE_VIDEO); if (vf != null) vi.put("pending", true); }
                putFormat(vi, vf);
                if (!videoDecoder.isEmpty()) vi.put("decoder", videoDecoder);
                vi.put("dropped", droppedFrames);
                ev.put("video", vi);
            }
            if (bandwidthBps > 0) ev.put("bandwidth", bandwidthBps);
            ev.put("buffered", Math.max(0, player.getBufferedPosition() - player.getCurrentPosition()));
            sink.onEvent(ev.toString());
        } catch (Exception ignored) {}
    }

    private void emitTracks(Tracks tracks) {
        try {
            Set<Integer> hSet = new HashSet<>();
            JSONArray subs = new JSONArray();
            int subIdx = 0;
            for (Tracks.Group g : tracks.getGroups()) {
                if (g.getType() == C.TRACK_TYPE_VIDEO) {
                    for (int i = 0; i < g.length; i++) {
                        int h = g.getTrackFormat(i).height;
                        if (h > 0 && g.isTrackSupported(i)) hSet.add(h);
                    }
                } else if (g.getType() == C.TRACK_TYPE_TEXT) {
                    Format f = g.getTrackFormat(0);
                    JSONObject o = new JSONObject();
                    o.put("index", subIdx++);
                    o.put("label", f.label != null ? f.label : (f.language != null ? f.language.toUpperCase() : "Sub " + subIdx));
                    subs.put(o);
                }
            }
            List<Integer> sorted = new ArrayList<>(hSet);
            Collections.sort(sorted, Collections.reverseOrder());
            JSONObject ev = new JSONObject();
            ev.put("type", "tracks");
            ev.put("heights", new JSONArray(sorted));
            ev.put("subtitles", subs);
            sink.onEvent(ev.toString());
        } catch (Exception ignored) {}
    }

    // ---- FocalSonic Dolby Atmos resolution (sources.ts + hls-instance.ts + pssh.ts) ----

    private static final class AtmosContext {
        final String playlistUrl;
        final String trackKeyUri;
        final byte[] trackPsshBytes;
        final byte[] trackKeyId;
        final List<byte[]> keyMap;
        final Map<String, byte[]> mapUrlToKid;              // init segment URL -> KID of the #EXT-X-KEY above it

        AtmosContext(String playlistUrl, String trackKeyUri, byte[] trackPsshBytes, byte[] trackKeyId,
                     Map<String, byte[]> mapUrlToKid) {
            this.playlistUrl = playlistUrl;
            this.trackKeyUri = trackKeyUri;
            this.trackPsshBytes = trackPsshBytes;
            this.trackKeyId = trackKeyId;
            this.keyMap = Arrays.asList(DEFAULT_ATMOS_KID, trackKeyId);
            this.mapUrlToKid = mapUrlToKid;
        }
    }

    @Nullable
    private AtmosContext resolveAtmosContext(String storefront, String catalogId, String devToken, String userToken) {
        try {
            String url = AMP_API_BASE + storefront + "/songs/" + catalogId + "?extend=extendedAssetUrls";
            JSONObject resp = new JSONObject(getText(url, devToken, userToken));
            JSONArray data = resp.optJSONArray("data");
            if (data == null || data.length() == 0) return null;
            JSONObject attrs = data.getJSONObject(0).optJSONObject("attributes");
            if (attrs == null) return null;

            boolean hasAtmosTrait = false;
            JSONArray traits = attrs.optJSONArray("audioTraits");
            if (traits != null) {
                for (int i = 0; i < traits.length(); i++) {
                    if ("atmos".equalsIgnoreCase(traits.optString(i))) {
                        hasAtmosTrait = true;
                        break;
                    }
                }
            }
            if (!hasAtmosTrait) return null;

            JSONObject ext = attrs.optJSONObject("extendedAssetUrls");
            if (ext == null) return null;
            String enhancedMasterUrl = ext.optString("enhancedHls", "");
            if (!enhancedMasterUrl.contains(".m3u8")) return null;

            String masterText = getText(enhancedMasterUrl, devToken, userToken);
            if (masterText == null || masterText.isEmpty()) return null;

            // Pick Atmos ec-3 variant playlist (prefer audio-atmos-2768 like FocalSonic)
            List<String> variants = findAtmosVariantUrls(enhancedMasterUrl, masterText);
            if (variants.isEmpty()) {
                diag("ATMOS_MISS", "No se encontro variante ec-3 en enhancedHls");
                return null;
            }

            // Mode 2 (an ec-3 playlist's own Widevine #EXT-X-KEY, not the shared default Atmos key), on every
            // Atmos variant in turn; then Mode 1 (#EXT-X-SESSION-DATA "com.apple.hls.AudioSessionKeyInfo").
            String atmosVariantUrl = variants.get(0), variantText = null, firstText = null;
            String keySource = null, trackKeyUri = null;
            StringBuilder seen = new StringBuilder();
            for (int vi = 0; vi < variants.size() && vi < 6; vi++) {
                String text = getText(variants.get(vi), devToken, userToken);
                if (vi == 0) firstText = text;
                String k = extractMode2KeyUri(text);
                if (seen.length() > 0) seen.append(' ');
                seen.append(describeKeyLines(text));
                if (k != null) {
                    atmosVariantUrl = variants.get(vi);
                    variantText = text;
                    trackKeyUri = k;
                    keySource = "mode2-variant" + (vi > 0 ? "#" + (vi + 1) : "");
                    break;
                }
            }
            if (trackKeyUri == null) {
                variantText = firstText;
                trackKeyUri = extractMode1KeyUri(masterText);
                keySource = "mode1-session";
            }
            if (trackKeyUri == null || !trackKeyUri.contains("base64,")) {
                // Only FairPlay (com.apple.streamingkeydelivery) keys: Apple serves this track's Atmos to its
                // own devices only, and Android's Widevine can't open it. Not a bug: AAC, and the page says so.
                boolean fairPlayOnly = seen.indexOf("com.appl") >= 0;
                if (fairPlayOnly) {
                    atmosMissReason = "fairplay";
                    diag("ATMOS_FP", "Atmos solo FairPlay en " + variants.size() + " variante(s) -> AAC");
                } else {
                    diag("ATMOS_MISS", "Sin llave Widevine trackKeyUri (mode2+mode1 null) keys=" + seen);
                }
                return null;
            }

            String b64 = trackKeyUri.substring(trackKeyUri.indexOf("base64,") + 7).trim();
            byte[] psshBytes = Base64.decode(b64, Base64.DEFAULT);
            // The KID from the PSSH itself (v0 with or without algorithm, v1, or a bare 16-byte KID), not byte 34
            List<byte[]> parsedKids = extractKidsFromPssh(psshBytes);
            if (parsedKids.isEmpty()) {
                diag("ATMOS_MISS", "No se pudo parsear KID del PSSH (" + psshBytes.length + "B)");
                return null;
            }
            byte[] trackKeyId = parsedKids.get(0);
            if (psshBytes.length == 16) psshBytes = widevinePssh(trackKeyId);    // bare KID: a real box for license requests
            diag("ATMOS_KEY", "src=" + keySource + " kid=" + bytesToHex(trackKeyId) + " pssh=" + psshBytes.length + "B");

            // Map each #EXT-X-MAP init segment URL to the #EXT-X-KEY that precedes it
            Map<String, byte[]> mapUrlToKid = new HashMap<>();
            if (variantText != null) {
                String variantBase = atmosVariantUrl.substring(0, atmosVariantUrl.lastIndexOf('/') + 1);
                boolean usingTrackKey = false;
                int keyCount = 0;
                for (String rawLine : variantText.split("\r?\n")) {
                    String line = rawLine.trim();
                    if (line.startsWith("#EXT-X-KEY:")) {
                        // Widevine PSSH (KID at byte 34) or Apple's ISO-23001-7 bare 16-byte KID, KEYFORMAT or not
                        byte[] kid = keyIdOfKeyLine(line);
                        if (kid != null) {
                            keyCount++;
                            usingTrackKey = !Arrays.equals(kid, DEFAULT_ATMOS_KID);
                        }
                    } else if (line.startsWith("#EXT-X-MAP:") && line.contains("URI=\"")) {
                        int s = line.indexOf("URI=\"") + 5;
                        int e = line.indexOf('"', s);
                        if (e > s) {
                            String mapUri = line.substring(s, e);
                            String fullMapUrl = mapUri.startsWith("http") ? mapUri : variantBase + mapUri;
                            byte[] kidForMap = usingTrackKey ? trackKeyId : DEFAULT_ATMOS_KID;
                            // BYTERANGE: several init ranges in one .mp4 would collide, so key by URL@offset
                            Matcher br = MAP_BYTERANGE.matcher(line);
                            if (br.find()) {
                                String off = br.group(2) != null ? br.group(2) : "0";
                                mapUrlToKid.put(fullMapUrl + "@" + off, kidForMap);
                                diag("MAP", "range@" + off + " -> " + (usingTrackKey ? "TRACK" : "DEF"));
                            } else {
                                mapUrlToKid.put(fullMapUrl, kidForMap);
                                diag("MAP", mapUri + " -> " + (usingTrackKey ? "TRACK" : "DEF"));
                            }
                        }
                    }
                }
                diag("VARIANT", "wvKeys=" + keyCount + " maps=" + mapUrlToKid.size());
            }

            return new AtmosContext(atmosVariantUrl, trackKeyUri, psshBytes, trackKeyId, mapUrlToKid);
        } catch (Exception e) {
            Log.w(TAG, "resolveAtmosContext failed: " + e.getMessage());
            return null;
        }
    }

    @Nullable
    private static String extractMode1KeyUri(String masterText) {
        try {
            Matcher m = SESSION_KEY_INFO.matcher(masterText);
            if (!m.find()) return null;
            String jsonStr = new String(Base64.decode(m.group(1), Base64.DEFAULT), StandardCharsets.UTF_8);
            JSONObject obj = new JSONObject(jsonStr);
            String selected = null;
            Iterator<String> keys = obj.keys();
            while (keys.hasNext()) {
                String k = keys.next();
                if ("1".equals(k)) continue;
                JSONObject entry = obj.optJSONObject(k);
                if (entry == null) continue;
                JSONObject wv = entry.optJSONObject(WIDEVINE_KEYFORMAT);
                if (wv == null) {
                    Iterator<String> fk = entry.keys();
                    while (fk.hasNext() && wv == null) {
                        String name = fk.next();
                        String low = name.toLowerCase();
                        if (low.contains("edef8ba9") || low.contains("widevine")) wv = entry.optJSONObject(name);
                    }
                }
                if (wv != null) {
                    String uri = wv.optString("URI", "");
                    if (uri.startsWith("data:") && !uri.contains(DEFAULT_ATMOS_PSSH_B64)
                            && !isDefaultAtmosKey(keyIdOfKeyLine("URI=\"" + uri + "\""))) {
                        selected = uri;
                    }
                }
            }
            return selected;
        } catch (Exception e) {
            Log.w(TAG, "Mode 1 AudioSessionKeyInfo parse failed: " + e.getMessage());
        }
        return null;
    }

    @Nullable
    // A key line Widevine can use: KEYFORMAT Widevine, or Apple's ISO-23001-7 key with no KEYFORMAT at all
    // (a bare 16-byte key ID). FairPlay (skd://) and PlayReady lines are not.
    private static boolean widevineKeyLine(String line) {
        String l = line.toLowerCase();
        if (l.contains("method=none")) return false;
        int kf = l.indexOf("keyformat=\"");
        if (kf < 0) return l.contains("method=iso-23001-7") || l.contains("method=sample-aes-ctr");
        return l.startsWith("urn:uuid:edef8ba9-79d6-4ace-a3c8-27dcd51d21ed", kf + 11);
    }

    private static boolean isDefaultAtmosKey(@Nullable byte[] kid) {
        return kid != null && Arrays.equals(kid, DEFAULT_ATMOS_KID);
    }

    /**
     * Mode 2: the Atmos variant's own #EXT-X-KEY for the track (not the shared default Atmos key). Some tracks
     * give it with KEYFORMAT Widevine and a PSSH, others as METHOD=ISO-23001-7 with only a bare key ID and no
     * KEYFORMAT: songs of the same album fell back to AAC because only the first form was looked for.
     */
    private static String extractMode2KeyUri(String variantText) {
        if (variantText == null) return null;
        for (String raw : variantText.split("\\r?\\n")) {
            String line = raw.trim();
            if (!line.startsWith("#EXT-X-KEY:") || !widevineKeyLine(line)) continue;
            byte[] kid = keyIdOfKeyLine(line);
            if (kid == null || isDefaultAtmosKey(kid) || line.contains(DEFAULT_ATMOS_PSSH_B64)) continue;
            Matcher u = KEY_URI_ATTR.matcher(line);
            if (u.find()) return "data:" + u.group(1) + "," + u.group(2);
        }
        return null;
    }

    /** What key lines the variant has, for the log when no track key was found (no key data). */
    private static String describeKeyLines(@Nullable String text) {
        if (text == null) return "variant vacío";
        Map<String, Integer> kinds = new java.util.LinkedHashMap<>();
        Pattern method = Pattern.compile("METHOD=([^,]+)"), format = Pattern.compile("KEYFORMAT=\"([^\"]+)\"");
        for (String raw : text.split("\\r?\\n")) {
            String line = raw.trim();
            if (!line.startsWith("#EXT-X-KEY:") && !line.startsWith("#EXT-X-SESSION-KEY:")) continue;
            Matcher mm = method.matcher(line), kf = format.matcher(line);
            String k = (mm.find() ? mm.group(1) : "?") + "/"
                    + (kf.find() ? kf.group(1).replace("urn:uuid:", "").replaceAll("^(.{8}).*", "$1") : "-");
            if (isDefaultAtmosKey(keyIdOfKeyLine(line))) k += "(def)";
            Integer c = kinds.get(k);
            kinds.put(k, c == null ? 1 : c + 1);
        }
        return kinds.isEmpty() ? "sin #EXT-X-KEY" : kinds.toString();
    }

    @Nullable
    /** Every Atmos (ec-3) variant of the master: audio-atmos-2768 first, then the other Atmos groups, then
     *  ec-3 #EXT-X-STREAM-INF entries. Tracks differ in which of them carry a Widevine key. */
    private static List<String> findAtmosVariantUrls(String masterUrl, String masterText) {
        String base = masterUrl.substring(0, masterUrl.lastIndexOf('/') + 1);
        List<String> first = new ArrayList<>(), rest = new ArrayList<>();
        Matcher m = MEDIA_AUDIO_LINE.matcher(masterText);
        while (m.find()) {
            String groupId = m.group(1), uri = m.group(2);
            if (groupId == null || uri == null) continue;
            String resolved = uri.startsWith("http") ? uri : base + uri;
            String g = groupId.toLowerCase();
            if (g.equals("audio-atmos-2768")) { if (!first.contains(resolved)) first.add(resolved); }
            else if (g.contains("atmos") && !rest.contains(resolved)) rest.add(resolved);
        }
        String[] lines = masterText.split("\r?\n");
        for (int i = 0; i < lines.length - 1; i++) {
            String line = lines[i].trim();
            if (line.startsWith("#EXT-X-STREAM-INF:") && line.toLowerCase().contains("ec-3")) {
                String next = lines[i + 1].trim();
                if (!next.isEmpty() && !next.startsWith("#")) {
                    String u = next.startsWith("http") ? next : base + next;
                    if (!first.contains(u) && !rest.contains(u)) rest.add(u);
                }
            }
        }
        first.addAll(rest);
        return first;
    }

    // ---- Standard webPlayback resolution ----

    private String resolveWebPlayback(
            String adamId,
            @Nullable String catalogId,
            boolean isLibrary,
            String devToken,
            String userToken,
            boolean isVideo,
            String quality) throws Exception {
        JSONObject body = new JSONObject();
        if (isLibrary && catalogId != null && !catalogId.isEmpty()) {
            body.put("subscriptionAdamId", catalogId);
            body.put("universalLibraryId", adamId);
        } else if (isLibrary) {
            body.put("universalLibraryId", adamId);
        } else {
            body.put("salableAdamId", adamId);
        }

        JSONObject resp = postJson(WEB_PLAYBACK_URL, body, devToken, userToken);
        JSONArray songList = resp.optJSONArray("songList");
        if (songList == null || songList.length() == 0) return null;
        JSONObject entry = songList.getJSONObject(0);

        if (isVideo) {
            lastVideoAltUrl = null;
            JSONArray vAssets = entry.optJSONArray("assets");
            String ctrpUrl = null;
            StringBuilder flavors = new StringBuilder();
            if (vAssets != null) {
                for (int i = 0; i < vAssets.length(); i++) {
                    JSONObject a = vAssets.getJSONObject(i);
                    String fl = a.optString("flavor", "");
                    String u = a.optString("URL", "");
                    if (flavors.length() > 0) flavors.append(',');
                    flavors.append(fl);
                    if (u.contains(".m3u8") && fl.toLowerCase().contains("ctrp") && ctrpUrl == null) ctrpUrl = u;
                }
            }
            String direct = entry.optString("hls-playlist-url", "");
            diag("VID_ASSETS", "flavors=[" + flavors + "] ctrp=" + (ctrpUrl != null) + " hls=" + (!direct.isEmpty()));
            // hls-playlist-url is the video's own master (video + audio + subtitles); a "ctrp" asset is
            // usually an audio rendition, so it is kept only as the last resort of the ladder.
            lastVideoAltUrl = !direct.isEmpty() ? ctrpUrl : null;
            if (!direct.isEmpty()) return direct;
            if (ctrpUrl != null) return ctrpUrl;
        }

        String preferFlavor = "aac_64".equals(quality) ? "32:ctrp64" : "28:ctrp256";
        String firstM3u8 = null;
        JSONArray assets = entry.optJSONArray("assets");
        if (assets != null) {
            for (int i = 0; i < assets.length(); i++) {
                JSONObject a = assets.getJSONObject(i);
                String u = a.optString("URL", "");
                String flavor = a.optString("flavor", "");
                if (!u.contains(".m3u8")) continue;
                if (firstM3u8 == null) firstM3u8 = u;
                if (preferFlavor.equals(flavor)) return u;
            }
        }
        String fallback = entry.optString("hls-playlist-url", firstM3u8);
        return fallback != null && !fallback.isEmpty() ? fallback : null;
    }

    private static List<String> extractAllWidevineUris(String m3u8) {
        List<String> out = new ArrayList<>();
        if (m3u8 == null) return out;
        Matcher m = WV_KEY_URI.matcher(m3u8);
        while (m.find()) {
            String u = m.group(1) != null ? m.group(1) : m.group(2);
            if (!out.contains(u)) out.add(u);
        }
        // CENC keys without a KEYFORMAT (Apple's Widevine keys, see rewritePlaylist)
        Matcher k = KEY_LINE.matcher(m3u8);
        while (k.find()) {
            String line = k.group();
            if (!line.contains("METHOD=ISO-23001-7") || line.contains("KEYFORMAT=")) continue;
            Matcher u = KEY_URI_ATTR.matcher(line);
            if (u.find()) { String uri = "data:" + u.group(1) + "," + u.group(2); if (!out.contains(uri)) out.add(uri); }
        }
        return out;
    }

    // Every Widevine key URI in a master playlist and the media playlists it points to (variants, renditions).
    static List<String> collectWidevineKeyUris(String masterUrl, String devToken, String userToken) {
        List<String> out = new ArrayList<>();
        try {
            String master = getText(masterUrl, devToken, userToken);
            for (String u : extractAllWidevineUris(master)) if (!out.contains(u)) out.add(u);
            java.net.URI base = new java.net.URI(masterUrl);
            Set<String> seen = new HashSet<>();
            for (String rawLine : master.split("\r?\n")) {
                String line = rawLine.trim(), child = null;
                if (line.startsWith("#EXT-X-MEDIA:") || line.startsWith("#EXT-X-I-FRAME-STREAM-INF:")) {
                    int s = line.indexOf("URI=\"");
                    if (s >= 0) { s += 5; int e = line.indexOf('"', s); if (e > s) child = line.substring(s, e); }
                } else if (!line.isEmpty() && !line.startsWith("#")) {
                    child = line;
                }
                if (child == null) continue;
                String childUrl = base.resolve(child).toString();
                if (!seen.add(childUrl) || seen.size() > 60) continue;
                try {
                    for (String u : extractAllWidevineUris(getText(childUrl, devToken, userToken))) if (!out.contains(u)) out.add(u);
                } catch (Exception e) {
                    Log.w(TAG, "key scan: " + childUrl + ": " + e.getMessage());
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "key scan failed: " + e.getMessage());
        }
        Log.i(TAG, "key scan: " + out.size() + " Widevine key URI(s)");
        return out;
    }

    // Does this data: key URI's PSSH (its data, or one of its key IDs) appear in the license challenge?
    static boolean matches(byte[] challenge, String keyUri) {
        try {
            int comma = keyUri.indexOf("base64,");
            if (comma < 0 || challenge == null) return false;
            byte[] b = Base64.decode(keyUri.substring(comma + 7), Base64.DEFAULT);
            byte[] data = b;
            // A full 'pssh' box: [size]['pssh'][version+flags][systemId 16][v1: count + key IDs][dataSize][data]
            if (b.length >= 32 && b[4] == 'p' && b[5] == 's' && b[6] == 's' && b[7] == 'h') {
                int off = 28, version = b[8] & 0xff;
                if (version > 0) {
                    int n = ((b[off] & 0xff) << 24) | ((b[off + 1] & 0xff) << 16) | ((b[off + 2] & 0xff) << 8) | (b[off + 3] & 0xff);
                    for (int i = 0; i < n; i++) if (indexOf(challenge, b, off + 4 + 16 * i, 16) >= 0) return true;
                    off += 4 + 16 * n;
                }
                int size = ((b[off] & 0xff) << 24) | ((b[off + 1] & 0xff) << 16) | ((b[off + 2] & 0xff) << 8) | (b[off + 3] & 0xff);
                if (size <= 0 || off + 4 + size > b.length) return false;
                data = java.util.Arrays.copyOfRange(b, off + 4, off + 4 + size);
            }
            if (data.length >= 8 && indexOf(challenge, data, 0, data.length) >= 0) return true;
            // WidevinePsshData key_id fields (tag 0x12, length 16)
            for (int i = 0; i + 18 <= data.length; i++) {
                if (data[i] == 0x12 && data[i + 1] == 0x10 && indexOf(challenge, data, i + 2, 16) >= 0) return true;
            }
        } catch (Exception ignored) {}
        return false;
    }

    private static int indexOf(byte[] hay, byte[] needle, int from, int len) {
        outer:
        for (int i = 0; i + len <= hay.length; i++) {
            for (int j = 0; j < len; j++) if (hay[i + j] != needle[from + j]) continue outer;
            return i;
        }
        return -1;
    }

    // The key ID an #EXT-X-KEY line's data: URI carries: a bare 16-byte KID, or a Widevine PSSH (KID at 34).
    @Nullable
    private static byte[] keyIdOfKeyLine(String line) {
        Matcher u = KEY_URI_ATTR.matcher(line);
        if (!u.find() || !u.group(1).contains("base64")) return null;
        try {
            return kidOfPssh(Base64.decode(u.group(2), Base64.DEFAULT));
        } catch (Exception ignored) {}
        return null;
    }


    // ---- HTTP helpers ----

    private static String getText(String urlStr, String devToken, String userToken) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(urlStr).openConnection();
        try {
            c.setRequestMethod("GET");
            c.setConnectTimeout(8000);
            c.setReadTimeout(12000);
            c.setRequestProperty("Authorization", "Bearer " + devToken);
            c.setRequestProperty("Music-User-Token", userToken);
            c.setRequestProperty("Media-User-Token", userToken);
            c.setRequestProperty("X-Apple-Music-User-Token", userToken);
            c.setRequestProperty("Origin", "https://music.apple.com");
            c.setRequestProperty("Referer", "https://music.apple.com/");
            InputStream in = c.getResponseCode() >= 400 ? c.getErrorStream() : c.getInputStream();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
            return out.toString("UTF-8");
        } finally {
            c.disconnect();
        }
    }

    private static JSONObject postJson(String urlStr, JSONObject payload, String devToken, String userToken) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(urlStr).openConnection();
        try {
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setConnectTimeout(8000);
            c.setReadTimeout(12000);
            c.setRequestProperty("Content-Type", "application/json");
            c.setRequestProperty("Authorization", "Bearer " + devToken);
            c.setRequestProperty("Media-User-Token", userToken);
            c.setRequestProperty("X-Apple-Music-User-Token", userToken);
            c.setRequestProperty("Origin", "https://music.apple.com");
            c.setRequestProperty("Referer", "https://music.apple.com/");
            try (OutputStream os = c.getOutputStream()) {
                os.write(payload.toString().getBytes(StandardCharsets.UTF_8));
            }
            InputStream in = c.getResponseCode() >= 400 ? c.getErrorStream() : c.getInputStream();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
            return new JSONObject(out.toString("UTF-8"));
        } finally {
            c.disconnect();
        }
    }

    // ---- HLS playlist rewriting (Apple → Media3) ----

    private static final Pattern KEY_LINE = Pattern.compile("^#EXT-X-(?:SESSION-)?KEY:.*$", Pattern.MULTILINE);
    private static final Pattern KEY_URI_ATTR = Pattern.compile("URI=\"data:([^,\"]*),([^\"]+)\"");

    /**
     * Apple's HLS playlists are written for its own players:
     *  - METHOD=ISO-23001-7 (Common Encryption, by its standard's number), which Media3's parser rejects
     *    ("Couldn't match METHOD=..."): it becomes SAMPLE-AES-CTR, Media3's name for the same thing (the
     *    segments' own tenc/schm boxes still decide cenc or cbcs).
     *  - Widevine keys given as a bare 16-byte key ID (URI="data:;base64,<KID>") where Media3 wants a PSSH
     *    box: the box is built around it. The license request still sends Apple's original URI (the key URI
     *    matching in AppleWidevineCallback finds it by the key ID, which the challenge carries).
     */
    static String rewritePlaylist(String text) {
        return rewritePlaylist(text, false, null);
    }

    static String rewritePlaylist(String text, boolean filterVideoToAvc, @Nullable DiagLogger diagLog) {
        if (!text.startsWith("#EXTM3U")) return text;
        // Music-video master playlists: when avc1 (H.264) variants exist, hvc1/hev1/dvh1/dvhe variants are
        // dropped, because Apple's web Widevine license often leaves out the HEVC/HDR (c22) content keys.
        if (filterVideoToAvc && text.contains("#EXT-X-STREAM-INF:") && text.contains("avc1")) {
            String[] lines = text.split("\r?\n");
            StringBuilder filtered = new StringBuilder(text.length());
            int kept = 0, dropped = 0;
            for (int i = 0; i < lines.length; i++) {
                String line = lines[i];
                if (line.startsWith("#EXT-X-STREAM-INF:")) {
                    String lower = line.toLowerCase();
                    if (lower.contains("hvc1") || lower.contains("hev1") || lower.contains("dvh1") || lower.contains("dvhe")) {
                        dropped++;
                        if (i + 1 < lines.length && !lines[i + 1].startsWith("#")) i++;   // its URI line too
                        continue;
                    }
                    kept++;
                }
                filtered.append(line).append('\n');
            }
            if (dropped > 0) {
                text = filtered.toString();
                if (diagLog != null) diagLog.log("VID_M3U8", "Filtrado master: avc1=" + kept + " dropped_hevc=" + dropped);
            }
        }
        Matcher m = KEY_LINE.matcher(text);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String line = m.group();
            if (line.contains("METHOD=ISO-23001-7")) {
                line = line.replace("METHOD=ISO-23001-7", "METHOD=SAMPLE-AES-CTR");
                // A CENC key with no KEYFORMAT is Apple's Widevine key: say so, or Media3 drops it.
                if (!line.contains("KEYFORMAT=")) line += ",KEYFORMAT=\"" + WIDEVINE_KEYFORMAT + "\",KEYFORMATVERSIONS=\"1\"";
            }
            if (line.toLowerCase().contains(WIDEVINE_KEYFORMAT)) {
                Matcher u = KEY_URI_ATTR.matcher(line);
                if (u.find() && u.group(1).contains("base64")) {
                    try {
                        byte[] kid = Base64.decode(u.group(2), Base64.DEFAULT);
                        if (kid.length == 16) {
                            String pssh = Base64.encodeToString(widevinePssh(kid), Base64.NO_WRAP);
                            line = line.substring(0, u.start()) + "URI=\"data:text/plain;base64," + pssh + "\"" + line.substring(u.end());
                        }
                    } catch (Exception ignored) {}
                }
            }
            m.appendReplacement(sb, Matcher.quoteReplacement(line));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    // A version-0 Widevine 'pssh' box whose data is WidevinePsshData { algorithm: AESCTR, key_id: kid }.
    static byte[] widevinePssh(byte[] kid) {
        byte[] data = new byte[4 + kid.length];
        data[0] = 0x08; data[1] = 0x01; data[2] = 0x12; data[3] = (byte) kid.length;
        System.arraycopy(kid, 0, data, 4, kid.length);
        byte[] sys = {(byte) 0xed, (byte) 0xef, (byte) 0x8b, (byte) 0xa9, 0x79, (byte) 0xd6, 0x4a, (byte) 0xce,
                (byte) 0xa3, (byte) 0xc8, 0x27, (byte) 0xdc, (byte) 0xd5, 0x1d, 0x21, (byte) 0xed};
        int size = 32 + data.length;
        byte[] box = new byte[size];
        box[0] = (byte) (size >>> 24); box[1] = (byte) (size >>> 16); box[2] = (byte) (size >>> 8); box[3] = (byte) size;
        box[4] = 'p'; box[5] = 's'; box[6] = 's'; box[7] = 'h';
        System.arraycopy(sys, 0, box, 12, 16);
        box[28] = (byte) (data.length >>> 24); box[29] = (byte) (data.length >>> 16); box[30] = (byte) (data.length >>> 8); box[31] = (byte) data.length;
        System.arraycopy(data, 0, box, 32, data.length);
        return box;
    }

    private static final class PlaylistRewritingDataSource implements DataSource {
        static final class Factory implements DataSource.Factory {
            private final DataSource.Factory upstreamFactory;
            private final boolean filterVideoToAvc;
            @Nullable private final DiagLogger diagLog;
            private final ConcurrentHashMap<String, byte[]> initKids;
            Factory(DataSource.Factory upstreamFactory, boolean filterVideoToAvc, @Nullable DiagLogger diagLog,
                    ConcurrentHashMap<String, byte[]> initKids) {
                this.upstreamFactory = upstreamFactory;
                this.filterVideoToAvc = filterVideoToAvc;
                this.diagLog = diagLog;
                this.initKids = initKids;
            }
            @Override public DataSource createDataSource() {
                return new PlaylistRewritingDataSource(upstreamFactory.createDataSource(), filterVideoToAvc, diagLog, initKids);
            }
        }

        private final DataSource upstream;
        private final boolean filterVideoToAvc;
        @Nullable private final DiagLogger diagLog;
        // Init segment URL (or URL@offset for BYTERANGE) -> the key ID of the #EXT-X-KEY that precedes its
        // #EXT-X-MAP, shared by every source of one stream (playlists are always read before their segments).
        private final ConcurrentHashMap<String, byte[]> initKids;
        private byte[] buffer;
        private int readPos;
        private Uri uri;
        private Map<String, List<String>> headers = Collections.emptyMap();

        PlaylistRewritingDataSource(DataSource upstream, boolean filterVideoToAvc, @Nullable DiagLogger diagLog,
                                    ConcurrentHashMap<String, byte[]> initKids) {
            this.upstream = upstream;
            this.filterVideoToAvc = filterVideoToAvc;
            this.diagLog = diagLog;
            this.initKids = initKids;
        }

        private static String noQuery(String u) { int q = u.indexOf('?'); return q < 0 ? u : u.substring(0, q); }

        /** Each #EXT-X-MAP of a media playlist, with the key ID of the #EXT-X-KEY in force there. */
        private void recordInitKids(String text, String base) {
            byte[] cur = null, last = null;
            int n = 0;
            for (String raw : text.split("\r?\n")) {
                String line = raw.trim();
                if (line.startsWith("#EXT-X-KEY:")) {
                    if (line.contains("METHOD=NONE")) { cur = null; continue; }
                    byte[] k = keyIdOfKeyLine(line);
                    if (k != null) cur = k;
                } else if (line.startsWith("#EXT-X-MAP:") && cur != null) {
                    int a = line.indexOf("URI=\"");
                    if (a < 0) continue;
                    int b = line.indexOf('"', a + 5);
                    if (b < 0) continue;
                    String url;
                    try { url = java.net.URI.create(base).resolve(line.substring(a + 5, b)).toString(); }
                    catch (Exception e) { continue; }
                    Matcher br = MAP_BYTERANGE.matcher(line);
                    String off = br.find() ? (br.group(2) != null ? br.group(2) : "0") : null;
                    for (String u : new String[] { url, noQuery(url) }) {
                        initKids.put(off != null ? u + "@" + off : u, cur);
                        if (off == null) initKids.put(u + "@0", cur);
                    }
                    n++;
                    last = cur;
                }
            }
            if (n > 0 && last != null && diagLog != null) diagLog.log("INIT_KID", n + " init -> kid=" + bytesToHex(last).substring(0, 12));
        }

        @Nullable
        private byte[] initKidFor(DataSpec ds) {
            if (initKids.isEmpty() || ds.uri == null) return null;
            String u = ds.uri.toString();
            byte[] k = initKids.get(u + "@" + ds.position);
            if (k == null) k = initKids.get(noQuery(u) + "@" + ds.position);
            if (k == null && ds.position == 0) { k = initKids.get(u); if (k == null) k = initKids.get(noQuery(u)); }
            return k;
        }

        /** Apple's init segments carry an all-zero default KID in 'tenc'; the CDM then asks for key 000…0,
         *  which no license holds ("Provided content key is not in license"). The real one goes in its place. */
        private byte[] patchZeroTenc(byte[] data, byte[] kid) {
            byte[] out = null;
            int fixed = 0;
            for (int i = 0; i + 28 <= data.length; i++) {
                if (data[i] != 't' || data[i + 1] != 'e' || data[i + 2] != 'n' || data[i + 3] != 'c') continue;
                boolean zero = true;
                for (int j = i + 12; j < i + 28; j++) if (data[j] != 0) { zero = false; break; }
                if (zero) {
                    if (out == null) out = data.clone();
                    System.arraycopy(kid, 0, out, i + 12, 16);
                    fixed++;
                }
                i += 27;
            }
            if (fixed > 0 && diagLog != null) diagLog.log("TENC_FIX", fixed + "x 000…0 -> " + bytesToHex(kid).substring(0, 12));
            return out != null ? out : data;
        }

        @Override public void addTransferListener(TransferListener l) { upstream.addTransferListener(l); }

        private static boolean isPlaylist(String url, Map<String, List<String>> headers) {
            if (url.contains(".m3u8")) return true;
            for (Map.Entry<String, List<String>> e : headers.entrySet()) {
                if (e.getKey() == null || !"content-type".equalsIgnoreCase(e.getKey())) continue;
                for (String v : e.getValue()) if (v != null && v.toLowerCase().contains("mpegurl")) return true;
            }
            return false;
        }

        @Override
        public long open(DataSpec dataSpec) throws IOException {
            buffer = null;
            readPos = 0;
            long len = upstream.open(dataSpec);
            String url = dataSpec.uri != null ? dataSpec.uri.toString() : "";
            if (!isPlaylist(url, upstream.getResponseHeaders())) {
                byte[] kid = initKidFor(dataSpec);
                if (kid == null) return len;
                // An init segment of an encrypted stream: read it whole and give 'tenc' the real key ID.
                uri = upstream.getUri();
                headers = upstream.getResponseHeaders();
                try {
                    ByteArrayOutputStream baos = new ByteArrayOutputStream();
                    byte[] tmp = new byte[16384];
                    int n;
                    while ((n = upstream.read(tmp, 0, tmp.length)) != C.RESULT_END_OF_INPUT) if (n > 0) baos.write(tmp, 0, n);
                    buffer = patchZeroTenc(baos.toByteArray(), kid);
                } finally {
                    upstream.close();
                }
                return buffer.length;
            }
            uri = upstream.getUri();
            headers = upstream.getResponseHeaders();
            try {
                ByteArrayOutputStream baos = new ByteArrayOutputStream();
                byte[] tmp = new byte[16384];
                int n;
                while ((n = upstream.read(tmp, 0, tmp.length)) != C.RESULT_END_OF_INPUT) if (n > 0) baos.write(tmp, 0, n);
                String text = new String(baos.toByteArray(), StandardCharsets.UTF_8);
                if (text.contains("#EXT-X-MAP:")) recordInitKids(text, url);
                buffer = rewritePlaylist(text, filterVideoToAvc, diagLog).getBytes(StandardCharsets.UTF_8);
            } finally {
                upstream.close();
            }
            return buffer.length;
        }

        @Override
        public int read(byte[] out, int offset, int length) throws IOException {
            if (buffer == null) return upstream.read(out, offset, length);
            if (length == 0) return 0;
            if (readPos >= buffer.length) return C.RESULT_END_OF_INPUT;
            int n = Math.min(length, buffer.length - readPos);
            System.arraycopy(buffer, readPos, out, offset, n);
            readPos += n;
            return n;
        }

        @Override @Nullable public Uri getUri() { return buffer != null ? uri : upstream.getUri(); }
        @Override public Map<String, List<String>> getResponseHeaders() { return buffer != null ? headers : upstream.getResponseHeaders(); }

        @Override
        public void close() throws IOException {
            if (buffer != null) { buffer = null; readPos = 0; } else upstream.close();
        }
    }

    // ---- In-process port of FocalSonic StreamingProxy + StreamingCDM.FixAtmosKeyId ----

    // An init segment with a single tenc box gets the KID of the #EXT-X-KEY that precedes its #EXT-X-MAP
    // (singleMappedKid); otherwise tenc boxes take keyMap's KIDs in order, as before.
    interface DiagLogger {
        void log(String tag, String msg);
    }

    static byte[] fixAtmosKeyId(byte[] data, List<byte[]> keyMap, @Nullable byte[] singleMappedKid,
                                @Nullable DiagLogger diagLog) {
        if (data == null || data.length < 28) return data;
        int tencCount = 0;
        for (int i = 0; i <= data.length - 28; i++) {
            if (data[i] == 't' && data[i + 1] == 'e' && data[i + 2] == 'n' && data[i + 3] == 'c') {
                tencCount++;
                i += 27;
            }
        }
        if (tencCount == 0) return data;

        byte[] out = data.clone();
        int keyIndex = 0;
        for (int i = 0; i <= out.length - 28; i++) {
            if (out[i] == 't' && out[i + 1] == 'e' && out[i + 2] == 'n' && out[i + 3] == 'c') {
                byte[] replacement;
                if (tencCount == 1 && singleMappedKid != null) {
                    replacement = singleMappedKid;
                } else {
                    replacement = keyIndex < keyMap.size() ? keyMap.get(keyIndex) : DEFAULT_ATMOS_KID;
                }
                if (diagLog != null) {
                    byte[] origKid = Arrays.copyOfRange(out, i + 12, i + 28);
                    diagLog.log("TENC", "#" + keyIndex + "/" + tencCount + " "
                            + bytesToHex(origKid).substring(0, 12) + "->" + bytesToHex(replacement).substring(0, 12)
                            + (singleMappedKid != null ? " (mapped)" : " (seq)"));
                }
                keyIndex++;
                System.arraycopy(replacement, 0, out, i + 12, 16);
                i += 27;
            }
        }
        return out;
    }

    private static final class AtmosPatchingDataSource implements DataSource {
        static final class Factory implements DataSource.Factory {
            private final DataSource.Factory upstreamFactory;
            private final List<byte[]> keyMap;
            private final Map<String, byte[]> mapUrlToKid;
            @Nullable private final DiagLogger diagLog;

            Factory(DataSource.Factory upstreamFactory, List<byte[]> keyMap, Map<String, byte[]> mapUrlToKid,
                    @Nullable DiagLogger diagLog) {
                this.upstreamFactory = upstreamFactory;
                this.keyMap = keyMap;
                this.mapUrlToKid = mapUrlToKid;
                this.diagLog = diagLog;
            }

            @Override
            public DataSource createDataSource() {
                return new AtmosPatchingDataSource(upstreamFactory.createDataSource(), keyMap, mapUrlToKid, diagLog);
            }
        }

        private final DataSource upstream;
        private final List<byte[]> keyMap;
        private final Map<String, byte[]> mapUrlToKid;
        @Nullable private final DiagLogger diagLog;
        private byte[] patchedBuffer;
        private int readPos;
        private Uri lastUri;
        private Map<String, List<String>> lastHeaders = Collections.emptyMap();

        AtmosPatchingDataSource(DataSource upstream, List<byte[]> keyMap, Map<String, byte[]> mapUrlToKid,
                                @Nullable DiagLogger diagLog) {
            this.upstream = upstream;
            this.keyMap = keyMap;
            this.mapUrlToKid = mapUrlToKid;
            this.diagLog = diagLog;
        }

        @Override
        public void addTransferListener(TransferListener transferListener) {
            upstream.addTransferListener(transferListener);
        }

        @Override
        public long open(DataSpec dataSpec) throws IOException {
            patchedBuffer = null;
            readPos = 0;
            String url = dataSpec.uri != null ? dataSpec.uri.toString() : "";
            if (!url.contains(".mp4") && !url.contains(".m4a") && !url.contains(".m4s")) {
                return upstream.open(dataSpec);
            }
            try {
                upstream.open(dataSpec);
                lastUri = upstream.getUri();
                lastHeaders = upstream.getResponseHeaders();
                ByteArrayOutputStream baos = new ByteArrayOutputStream();
                byte[] tmp = new byte[16384];
                int n;
                while ((n = upstream.read(tmp, 0, tmp.length)) != C.RESULT_END_OF_INPUT) {
                    if (n > 0) baos.write(tmp, 0, n);
                }
                byte[] mappedKid = null;
                if (mapUrlToKid != null) {
                    mappedKid = mapUrlToKid.get(url + "@" + dataSpec.position);   // BYTERANGE init segment
                    if (mappedKid == null) mappedKid = mapUrlToKid.get(url);
                }
                patchedBuffer = fixAtmosKeyId(baos.toByteArray(), keyMap, mappedKid, diagLog);
                return patchedBuffer.length;
            } finally {
                upstream.close();
            }
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            if (patchedBuffer == null) {
                return upstream.read(buffer, offset, length);
            }
            if (readPos >= patchedBuffer.length) return C.RESULT_END_OF_INPUT;
            int toCopy = Math.min(length, patchedBuffer.length - readPos);
            System.arraycopy(patchedBuffer, readPos, buffer, offset, toCopy);
            readPos += toCopy;
            return toCopy;
        }

        @Override
        @Nullable
        public Uri getUri() {
            return patchedBuffer != null ? lastUri : upstream.getUri();
        }

        @Override
        public Map<String, List<String>> getResponseHeaders() {
            return patchedBuffer != null ? lastHeaders : upstream.getResponseHeaders();
        }

        @Override
        public void close() throws IOException {
            if (patchedBuffer != null) {
                patchedBuffer = null;
                readPos = 0;
            } else {
                upstream.close();
            }
        }
    }

    // ---- MultiKeyExoMediaDrm: every key of the stream into each Widevine session ----

    private static String bytesToHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) sb.append(String.format("%02x", b & 0xff));
        return sb.toString();
    }

    /**
     * Every 16-byte key ID in a Widevine PSSH: a full 'pssh' box (v1: the KID list in the box header; v0, or v1
     * with no list: field 2 of the WidevinePsshData protobuf, with or without field 1 = algorithm before it),
     * bare WidevinePsshData, or a bare 16-byte KID. Empty when none is found.
     */
    static List<byte[]> extractKidsFromPssh(@Nullable byte[] raw) {
        List<byte[]> kids = new ArrayList<>();
        if (raw == null) return kids;
        if (raw.length == 16) { kids.add(raw); return kids; }
        int dataStart = 0, dataEnd = raw.length;
        if (raw.length >= 32 && raw[4] == 'p' && raw[5] == 's' && raw[6] == 's' && raw[7] == 'h') {
            int pos = 28;
            if ((raw[8] & 0xff) >= 1) {
                long kidCount = u32(raw, 28) & 0xffffffffL;
                pos = 32;
                for (long i = 0; i < kidCount && pos + 16 <= raw.length; i++, pos += 16) kids.add(Arrays.copyOfRange(raw, pos, pos + 16));
                if (!kids.isEmpty()) return kids;
            }
            if (pos + 4 > raw.length) return kids;
            dataStart = pos + 4;
            dataEnd = (int) Math.min(raw.length, dataStart + (u32(raw, pos) & 0xffffffffL));
        }
        // WidevinePsshData, protobuf wire format: key_id is field 2 (length-delimited)
        int p = dataStart;
        parse:
        while (p < dataEnd) {
            long tag = 0;
            for (int shift = 0; ; shift += 7) {                 // tags are varints too
                if (p >= dataEnd || shift > 28) break parse;
                int b = raw[p++] & 0xff;
                tag |= (long) (b & 0x7f) << shift;
                if ((b & 0x80) == 0) break;
            }
            int field = (int) (tag >>> 3), wire = (int) (tag & 7);
            if (wire == 0) {
                while (p < dataEnd && (raw[p++] & 0x80) != 0) { }
            } else if (wire == 2) {
                long len = 0;
                for (int shift = 0; ; shift += 7) {
                    if (p >= dataEnd || shift > 28) break parse;
                    int b = raw[p++] & 0xff;
                    len |= (long) (b & 0x7f) << shift;
                    if ((b & 0x80) == 0) break;
                }
                if (p + len > dataEnd) break;
                if (field == 2 && len == 16) kids.add(Arrays.copyOfRange(raw, p, p + 16));
                p += (int) len;
            } else if (wire == 1) {
                p += 8;
            } else if (wire == 5) {
                p += 4;
            } else {
                break;
            }
        }
        // Unexpected layout: the first 0x12 0x10 <16 bytes> run
        if (kids.isEmpty()) {
            for (int i = dataStart; i + 18 <= dataEnd; i++) {
                if (raw[i] == 0x12 && raw[i + 1] == 0x10) { kids.add(Arrays.copyOfRange(raw, i + 2, i + 18)); break; }
            }
        }
        return kids;
    }

    private static int u32(byte[] b, int at) {
        return ((b[at] & 0xff) << 24) | ((b[at + 1] & 0xff) << 16) | ((b[at + 2] & 0xff) << 8) | (b[at + 3] & 0xff);
    }

    @Nullable
    static byte[] kidOfPssh(@Nullable byte[] pssh) {
        List<byte[]> kids = extractKidsFromPssh(pssh);
        return kids.isEmpty() ? null : kids.get(0);
    }

    /**
     * Wraps FrameworkMediaDrm: once a session has its own license (provideKeyResponse), the licenses of every
     * other key of the stream are requested and loaded into that same session, so one decoder can decrypt
     * samples under any of them (Atmos: default + track key; music videos: audio, each tier, rotation).
     * Requests for keys ExoPlayer asks for itself are not repeated. A key that fails is skipped.
     */
    private static final class MultiKeyExoMediaDrm implements ExoMediaDrm {
        private static final long EXTRA_KEYS_BUDGET_MS = 8000;    // runs on the playback thread: keep it short

        private final ExoMediaDrm delegate;
        private final AppleWidevineCallback callback;
        private final ExecutorService drmIo;
        @Nullable private final DiagLogger diagLog;
        private final ConcurrentHashMap<String, Set<String>> loadedPerSession = new ConcurrentHashMap<>();

        MultiKeyExoMediaDrm(ExoMediaDrm delegate, AppleWidevineCallback callback, ExecutorService drmIo,
                            @Nullable DiagLogger diagLog) {
            this.delegate = delegate;
            this.callback = callback;
            this.drmIo = drmIo;
            this.diagLog = diagLog;
        }

        private static String sidKey(byte[] sessionId) { return Base64.encodeToString(sessionId, Base64.NO_WRAP); }

        private Set<String> loaded(byte[] sessionId) {
            return loadedPerSession.computeIfAbsent(sidKey(sessionId), k -> Collections.newSetFromMap(new ConcurrentHashMap<>()));
        }

        @Override
        public byte[] openSession() throws MediaDrmException {
            byte[] sid = delegate.openSession();
            loaded(sid);
            return sid;
        }

        @Override
        public void closeSession(byte[] sessionId) {
            loadedPerSession.remove(sidKey(sessionId));
            delegate.closeSession(sessionId);
        }

        @Override
        public KeyRequest getKeyRequest(byte[] scope, @Nullable List<DrmInitData.SchemeData> schemeDatas, int keyType,
                                        @Nullable HashMap<String, String> optionalParameters) throws NotProvisionedException {
            // The key(s) ExoPlayer asks for itself: not to be requested again as extras
            if (schemeDatas != null) {
                Set<String> l = loaded(scope);
                for (DrmInitData.SchemeData sd : schemeDatas) {
                    for (byte[] kid : extractKidsFromPssh(sd.data)) l.add(bytesToHex(kid));
                }
            }
            return delegate.getKeyRequest(scope, schemeDatas, keyType, optionalParameters);
        }

        @Override
        @Nullable
        public byte[] provideKeyResponse(byte[] scope, byte[] response) throws NotProvisionedException, DeniedByServerException {
            byte[] keySetId = delegate.provideKeyResponse(scope, response);
            Set<String> l = loaded(scope);
            long deadline = System.currentTimeMillis() + EXTRA_KEYS_BUDGET_MS;
            for (Map.Entry<String, byte[]> e : callback.psshByKid().entrySet()) {
                String kidHex = e.getKey();
                if (!l.add(kidHex)) continue;
                long left = deadline - System.currentTimeMillis();
                if (left <= 0) { Log.w(TAG, "multi-key: time budget used up; kid=" + kidHex + " left out"); continue; }
                try {
                    DrmInitData.SchemeData sd = new DrmInitData.SchemeData(C.WIDEVINE_UUID, MimeTypes.VIDEO_MP4, e.getValue());
                    KeyRequest extra = delegate.getKeyRequest(scope, Collections.singletonList(sd), KEY_TYPE_STREAMING, null);
                    Future<byte[]> f = drmIo.submit(() -> callback.executeKeyRequest(C.WIDEVINE_UUID, extra));
                    byte[] lic;
                    try {
                        lic = f.get(left, TimeUnit.MILLISECONDS);
                    } catch (TimeoutException te) {
                        f.cancel(true);
                        throw te;
                    }
                    if (lic != null && lic.length > 0) {
                        delegate.provideKeyResponse(scope, lic);
                        Log.i(TAG, "multi-key: loaded kid=" + kidHex + " into the session");
                        if (diagLog != null) diagLog.log("DRM_INJECT", "OK kid=" + kidHex.substring(0, 12) + " (" + lic.length + "B)");
                    }
                } catch (Exception ex) {
                    Log.w(TAG, "multi-key: kid=" + kidHex + " skipped: " + ex);
                    if (diagLog != null) diagLog.log("DRM_INJECT_ERR", "kid=" + kidHex.substring(0, 12) + " -> " + ex.getMessage());
                }
            }
            return keySetId;
        }

        @Override public void setOnEventListener(@Nullable OnEventListener listener) { delegate.setOnEventListener(listener); }
        @Override public void setOnKeyStatusChangeListener(@Nullable OnKeyStatusChangeListener listener) { delegate.setOnKeyStatusChangeListener(listener); }
        @Override public void setOnExpirationUpdateListener(@Nullable OnExpirationUpdateListener listener) { delegate.setOnExpirationUpdateListener(listener); }
        @Override public ProvisionRequest getProvisionRequest() { return delegate.getProvisionRequest(); }
        @Override public void provideProvisionResponse(byte[] response) throws DeniedByServerException { delegate.provideProvisionResponse(response); }
        @Override public Map<String, String> queryKeyStatus(byte[] sessionId) { return delegate.queryKeyStatus(sessionId); }
        @Override public boolean requiresSecureDecoder(byte[] sessionId, String mimeType) { return delegate.requiresSecureDecoder(sessionId, mimeType); }
        @Override public void acquire() { delegate.acquire(); }
        @Override public void release() { delegate.release(); }
        @Override public void restoreKeys(byte[] sessionId, byte[] keySetId) { delegate.restoreKeys(sessionId, keySetId); }
        @Override @Nullable public PersistableBundle getMetrics() { return delegate.getMetrics(); }
        @Override public String getPropertyString(String name) { return delegate.getPropertyString(name); }
        @Override public byte[] getPropertyByteArray(String name) { return delegate.getPropertyByteArray(name); }
        @Override public void setPropertyString(String name, String value) { delegate.setPropertyString(name, value); }
        @Override public void setPropertyByteArray(String name, byte[] value) { delegate.setPropertyByteArray(name, value); }
        @Override public CryptoConfig createCryptoConfig(byte[] sessionId) throws MediaCryptoException { return delegate.createCryptoConfig(sessionId); }
        @Override public int getCryptoType() { return delegate.getCryptoType(); }
        // Default methods in newer Media3 versions: forwarded, without @Override so older ones still compile.
        public void setPlayerIdForSession(byte[] sessionId, PlayerId playerId) { delegate.setPlayerIdForSession(sessionId, playerId); }
        public List<byte[]> getOfflineLicenseKeySetIds() { return delegate.getOfflineLicenseKeySetIds(); }
        public void removeOfflineLicense(byte[] keySetId) { delegate.removeOfflineLicense(keySetId); }
    }

    // ---- Apple Widevine license callback (routes default Atmos vs per-track license) ----

    private static boolean containsBytes(byte[] haystack, byte[] needle) {
        if (haystack == null || needle == null || needle.length == 0 || haystack.length < needle.length) return false;
        outer:
        for (int i = 0; i <= haystack.length - needle.length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (haystack[i + j] != needle[j]) continue outer;
            }
            return true;
        }
        return false;
    }

    private static final class AppleWidevineCallback implements MediaDrmCallback {
        private final String masterUrl, adamId, fallbackUri, devToken, userToken;
        private final boolean isLibrary;
        private List<String> allKeyUris;                    // every Widevine key URI in the stream, read once
        @Nullable private final AtmosContext atmosCtx;
        @Nullable private final DiagLogger diagLog;

        AppleWidevineCallback(String masterUrl, String adamId, boolean isLibrary, String fallbackUri,
                              @Nullable AtmosContext atmosCtx, @Nullable List<String> knownKeyUris,
                              String devToken, String userToken, @Nullable DiagLogger diagLog) {
            this.diagLog = diagLog;
            this.masterUrl = masterUrl;
            this.allKeyUris = knownKeyUris;                 // collected before playback; else read on first use
            this.atmosCtx = atmosCtx;
            this.adamId = adamId;
            this.isLibrary = isLibrary;
            this.fallbackUri = fallbackUri;
            this.devToken = devToken;
            this.userToken = userToken;
        }

        @Override
        public byte[] executeProvisionRequest(UUID uuid, ExoMediaDrm.ProvisionRequest req) throws MediaDrmCallbackException {
            String url = req.getDefaultUrl() + "&signedRequest=" + new String(req.getData(), StandardCharsets.UTF_8);
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                try {
                    c.setRequestMethod("POST");
                    InputStream in = c.getInputStream();
                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                    byte[] buf = new byte[4096];
                    for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
                    return out.toByteArray();
                } finally {
                    c.disconnect();
                }
            } catch (Exception e) {
                throw drmError(url, e);
            }
        }

        @Override
        public byte[] executeKeyRequest(UUID uuid, ExoMediaDrm.KeyRequest req) throws MediaDrmCallbackException {
            String keyUri;
            String matchedKid;
            if (atmosCtx != null) {
                // Atmos: the default Atmos KID's license, or the track's own (FocalSonic's licenseForAtmos)
                boolean isDefault = containsBytes(req.getData(), DEFAULT_ATMOS_KID);
                keyUri = isDefault ? DEFAULT_ATMOS_KEY_URI : atmosCtx.trackKeyUri;
                matchedKid = isDefault ? "DEF_ATMOS" : "TRACK_ATMOS";
            } else {
                matchedKid = "webPlayback";
                keyUri = req.getLicenseServerUrl();
                if (keyUri == null || !keyUri.startsWith("data:")) keyUri = keyUriFor(req.getData());
            }
            Log.i(TAG, "Widevine license request adamId=" + adamId + " isLib=" + isLibrary
                    + " knownKeys=" + (atmosCtx != null ? 2 : allKeyUris != null ? allKeyUris.size() : -1)
                    + " uriPrefix=" + (keyUri != null && keyUri.length() > 38 ? keyUri.substring(0, 38) : keyUri));
            if (diagLog != null) diagLog.log("DRM_REQ", "adam=" + adamId + " lib=" + isLibrary + " match=" + matchedKid);
            try {
                JSONObject body = new JSONObject();
                body.put("adamId", adamId);
                body.put("challenge", Base64.encodeToString(req.getData(), Base64.NO_WRAP));
                body.put("isLibrary", isLibrary);
                body.put("key-system", "com.widevine.alpha");
                body.put("uri", keyUri);
                body.put("user-initiated", true);

                JSONObject resp = postJson(WIDEVINE_LICENSE_URL, body, devToken, userToken);
                String lic = resp.optString("license", "");
                if (lic.isEmpty()) {
                    int status = resp.optInt("status", -1);
                    int errCode = resp.optInt("errorCode", 0);
                    if (diagLog != null) diagLog.log("DRM_REFUSED", "status=" + status + " err=" + errCode + " match=" + matchedKid);
                    throw new IOException("Apple Widevine license refused: status=" + status + " errorCode=" + errCode);
                }
                byte[] decoded = Base64.decode(lic, Base64.DEFAULT);
                if (diagLog != null) diagLog.log("DRM_OK", "match=" + matchedKid + " lic=" + decoded.length + "B");
                return decoded;
            } catch (Exception e) {
                throw drmError(WIDEVINE_LICENSE_URL, e);
            }
        }

        // Apple's music videos (and some songs) use different keys for audio, video and each quality tier, and
        // Apple's license server needs the exact key URI of the one being asked for. ExoPlayer does not pass it
        // on (Widevine HLS keys carry no license URL), but the CDM's challenge carries the key's PSSH data
        // verbatim: the URI whose PSSH data (or key ID) appears in the challenge is the one.
        // KID hex -> Widevine PSSH box of every key of the stream (Atmos: the default and the track key).
        private Map<String, byte[]> psshByKid;

        synchronized Map<String, byte[]> psshByKid() {
            if (psshByKid != null) return psshByKid;
            Map<String, byte[]> out = new HashMap<>();
            if (atmosCtx != null) {
                out.put(bytesToHex(DEFAULT_ATMOS_KID), DEFAULT_ATMOS_PSSH_BYTES);
                out.put(bytesToHex(atmosCtx.trackKeyId), atmosCtx.trackPsshBytes);
            } else {
                if (allKeyUris == null) allKeyUris = collectWidevineKeyUris(masterUrl, devToken, userToken);
                List<String> uris = new ArrayList<>(allKeyUris);
                if (fallbackUri != null && !uris.contains(fallbackUri)) uris.add(fallbackUri);
                for (String u : uris) {
                    int i = u.indexOf("base64,");
                    if (i < 0) continue;
                    try {
                        byte[] raw = Base64.decode(u.substring(i + 7).trim(), Base64.DEFAULT);
                        byte[] pssh = raw.length == 16 ? widevinePssh(raw) : raw;   // bare KID: box it, as the playlist rewrite does
                        for (byte[] kid : extractKidsFromPssh(pssh)) out.put(bytesToHex(kid), pssh);
                    } catch (Exception ignored) {}
                }
            }
            psshByKid = out;
            Log.i(TAG, "multi-key: " + out.size() + " key(s) known for this stream");
            return out;
        }

        private synchronized String keyUriFor(byte[] challenge) {
            if (fallbackUri != null && matches(challenge, fallbackUri)) return fallbackUri;
            if (allKeyUris == null) allKeyUris = collectWidevineKeyUris(masterUrl, devToken, userToken);
            for (String u : allKeyUris) if (matches(challenge, u)) { Log.i(TAG, "license: key URI matched among " + allKeyUris.size()); return u; }
            Log.w(TAG, "license: no key URI matched the challenge (" + allKeyUris.size() + " known); using the first one");
            if (fallbackUri != null) return fallbackUri;
            return allKeyUris.isEmpty() ? "" : allKeyUris.get(0);
        }

        // Media3 only lets a DRM callback throw MediaDrmCallbackException.
        private static MediaDrmCallbackException drmError(String url, Throwable cause) {
            Uri u = Uri.parse(url);
            return new MediaDrmCallbackException(new DataSpec(u), u, Collections.<String, List<String>>emptyMap(), 0, cause);
        }
    }
}

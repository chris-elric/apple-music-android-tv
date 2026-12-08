package com.megarohas.amtv;

import android.app.Activity;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.util.Log;
import android.view.SurfaceView;

import androidx.media3.common.AudioAttributes;
import androidx.media3.common.ColorInfo;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.Tracks;
import androidx.media3.common.text.Cue;
import androidx.media3.common.text.CueGroup;
import androidx.media3.datasource.DataSpec;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.analytics.AnalyticsListener;
import androidx.media3.exoplayer.audio.AudioSink;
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
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Self-contained Media3 (ExoPlayer) engine running directly on Android TV (no external server).
 * Matches the real Apple Music web playback + Widevine license exchange protocol:
 *   - POST /WebObjects/MZPlay.woa/wa/webPlayback
 *   - GET  /v1/catalog/{sf}/songs/{id}?extend=extendedAssetUrls (enhancedHls for Widevine Atmos/ALAC)
 *   - POST /WebObjects/MZPlay.woa/wa/acquireWebPlaybackLicense (with uri, user-initiated, adamId, isLibrary)
 */
public class NativePlayer {
    private static final String TAG = "amtv.player";
    private static final String AMP_API_BASE = "https://amp-api.music.apple.com/v1/catalog/";
    private static final String WEB_PLAYBACK_URL = "https://play.itunes.apple.com/WebObjects/MZPlay.woa/wa/webPlayback";
    private static final String WIDEVINE_LICENSE_URL = "https://play.itunes.apple.com/WebObjects/MZPlay.woa/wa/acquireWebPlaybackLicense";
    private static final Pattern WV_KEY_URI = Pattern.compile(
            "KEYFORMAT=\"urn:uuid:edef8ba9-79d6-4ace-a3c8-27dcd51d21ed\"[^\r\n]*?URI=\"(data:[^\"]+)\""
                    + "|URI=\"(data:[^\"]+)\"[^\r\n]*?KEYFORMAT=\"urn:uuid:edef8ba9-79d6-4ace-a3c8-27dcd51d21ed\"",
            Pattern.CASE_INSENSITIVE
    );

    public interface EventSink {
        void onEvent(String jsObject);
        void onVideoMode(boolean active);
    }

    private final EventSink sink;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final DefaultTrackSelector trackSelector;
    private final ExoPlayer player;

    private boolean videoActive = false;
    private boolean audioActive = false;
    private boolean atmosEnabled = false;
    private String audioQuality = "aac_256";

    // Fallback context if an enhancedHls track lacks a Widevine key (e.g., FairPlay-only ALAC/Atmos)
    private String fallbackHlsUrl = null;
    private String fallbackKeyUri = null;
    private String lastAdamId, lastDevToken, lastUserToken;
    private boolean lastIsLibrary = false;
    private boolean triedFallback = false;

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

        // EXTENSION_RENDERER_MODE_ON enables FFmpegAudioRenderer (ALAC) when decoder-ffmpeg.aar is bundled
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
        this.player.addListener(new Player.Listener() {
            @Override
            public void onIsPlayingChanged(boolean isPlaying) {
                sink.onEvent("{\"type\":\"state\",\"playing\":" + isPlaying + "}");
            }

            @Override
            public void onTracksChanged(Tracks tracks) {
                emitTracks(tracks);
                emitStats();
            }

            @Override
            public void onPlayerError(PlaybackException error) {
                Log.w(TAG, "Playback error: " + error.getErrorCodeName() + " / " + error.getMessage(), error);
                lastError = describe(error);
                emitError(lastError);
                if (audioActive && !triedFallback && fallbackHlsUrl != null) {
                    triedFallback = true;
                    Log.i(TAG, "Falling back to standard Widevine webPlayback HLS stream");
                    applyAudioTrackPrefs(false, "aac_256");
                    resetStats("webPlayback (" + error.getErrorCodeName() + " → fallback)");
                    startHls(fallbackHlsUrl, fallbackKeyUri, lastAdamId, lastIsLibrary, lastDevToken, lastUserToken);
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
    public boolean isPlaying() { return player.isPlaying(); }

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

                String hlsUrl = resolveWebPlayback(id, isLibrary, devToken, userToken, true, "highest");
                if (hlsUrl == null) {
                    Log.w(TAG, "No HLS URL for video " + id);
                    main.post(() -> emitError("webPlayback: no hls-playlist-url for video " + id));
                    return;
                }
                String keyUri = probeWidevineKeyUri(hlsUrl, devToken, userToken);
                main.post(() -> {
                    resetStats("webPlayback (hls-playlist-url)");
                    videoActive = true;
                    audioActive = false;
                    triedFallback = true;
                    fallbackHlsUrl = null;
                    fallbackKeyUri = null;
                    sink.onVideoMode(true);
                    applyAudioTrackPrefs(atmosEnabled, audioQuality);
                    startHls(hlsUrl, keyUri, id, isLibrary, devToken, userToken);
                });
            } catch (Exception e) {
                Log.e(TAG, "playVideo failed", e);
                main.post(() -> emitError("playVideo: " + e.getClass().getSimpleName() + ": " + e.getMessage()));
            }
        });
    }

    public void playAudio(String jsonPayload) {
        io.execute(() -> {
            try {
                JSONObject req = new JSONObject(jsonPayload);
                String id = req.getString("id");
                String sf = req.optString("storefront", "us");
                String devToken = req.getString("devToken");
                String userToken = req.getString("userToken");
                boolean atmos = req.optBoolean("dolbyAtmos", false);
                String quality = req.optString("audioQuality", "aac_256");
                boolean isLibrary = id.startsWith("i.") || "library-songs".equals(req.optString("type"));

                this.atmosEnabled = atmos;
                this.audioQuality = quality;

                // 1) Resolve standard Widevine HLS stream from webPlayback (also serves as safe fallback)
                String standardUrl = resolveWebPlayback(id, isLibrary, devToken, userToken, false, quality);
                String standardKeyUri = standardUrl != null ? probeWidevineKeyUri(standardUrl, devToken, userToken) : null;

                // 2) For Dolby Atmos or ALAC, query extendedAssetUrls.enhancedHls (like FocalSonic for Widevine Atmos)
                String primaryUrl = standardUrl;
                String primaryKeyUri = standardKeyUri;
                boolean wantsEnhanced = !isLibrary && (atmos || quality.startsWith("alac") || "highest".equals(quality));
                if (wantsEnhanced) {
                    String enhanced = resolveEnhancedHls(sf, id, devToken, userToken);
                    if (enhanced != null && !enhanced.isEmpty()) {
                        String enhancedKey = probeWidevineKeyUri(enhanced, devToken, userToken);
                        if (enhancedKey != null) {
                            primaryUrl = enhanced;
                            primaryKeyUri = enhancedKey;
                        } else {
                            Log.i(TAG, "enhancedHls for " + id + " has no Widevine key (FairPlay-only); using webPlayback");
                        }
                    }
                }
                if (primaryUrl == null) {
                    Log.w(TAG, "No playable HLS stream for song " + id);
                    return;
                }

                final String finalPrimary = primaryUrl;
                final String finalPrimaryKey = primaryKeyUri;
                final String finalFallback = (standardUrl != null && !standardUrl.equals(primaryUrl)) ? standardUrl : null;
                final String finalFallbackKey = standardKeyUri;
                final String source = finalPrimary.equals(standardUrl) ? "webPlayback" : "enhancedHls";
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
                    applyAudioTrackPrefs(atmos, quality);
                    startHls(finalPrimary, finalPrimaryKey, id, isLibrary, devToken, userToken);
                });
            } catch (Exception e) {
                Log.e(TAG, "playAudio failed", e);
            }
        });
    }

    private void startHls(String hlsUrl, String fallbackUri, String adamId, boolean isLibrary, String devToken, String userToken) {
        Map<String, String> headers = new HashMap<>();
        headers.put("Authorization", "Bearer " + devToken);
        headers.put("Media-User-Token", userToken);
        headers.put("X-Apple-Music-User-Token", userToken);
        headers.put("Origin", "https://music.apple.com");
        headers.put("Referer", "https://music.apple.com/");

        DefaultHttpDataSource.Factory dsFactory = new DefaultHttpDataSource.Factory()
                .setDefaultRequestProperties(headers)
                .setAllowCrossProtocolRedirects(true);

        DefaultDrmSessionManager drm = new DefaultDrmSessionManager.Builder()
                .setUuidAndExoMediaDrmProvider(C.WIDEVINE_UUID, FrameworkMediaDrm.DEFAULT_PROVIDER)
                .build(new AppleWidevineCallback(hlsUrl, adamId, isLibrary, fallbackUri, devToken, userToken));

        HlsMediaSource.Factory hlsFactory = new HlsMediaSource.Factory(dsFactory)
                .setDrmSessionManagerProvider(mediaItem -> drm);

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
        main.post(player::release);
    }

    public void setVideoQuality(int maxHeight) {
        main.post(() -> {
            DefaultTrackSelector.Parameters.Builder b = trackSelector.buildUponParameters();
            if (maxHeight <= 0) {
                b.clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                 .setMaxVideoSize(Integer.MAX_VALUE, Integer.MAX_VALUE);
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

    private String resolveEnhancedHls(String storefront, String adamId, String devToken, String userToken) {
        try {
            String url = AMP_API_BASE + storefront + "/songs/" + adamId + "?extend=extendedAssetUrls";
            JSONObject resp = new JSONObject(getText(url, devToken, userToken));
            JSONArray data = resp.optJSONArray("data");
            if (data == null || data.length() == 0) return null;
            JSONObject attrs = data.getJSONObject(0).optJSONObject("attributes");
            if (attrs == null) return null;
            JSONObject ext = attrs.optJSONObject("extendedAssetUrls");
            if (ext == null) return null;
            String enhanced = ext.optString("enhancedHls", "");
            return enhanced.contains(".m3u8") ? enhanced : null;
        } catch (Exception e) {
            Log.w(TAG, "enhancedHls lookup skipped: " + e.getMessage());
            return null;
        }
    }

    private String resolveWebPlayback(String adamId, boolean isLibrary, String devToken, String userToken, boolean isVideo, String quality) throws Exception {
        JSONObject body = new JSONObject();
        if (isLibrary) body.put("universalLibraryId", adamId);
        else body.put("salableAdamId", adamId);

        JSONObject resp = postJson(WEB_PLAYBACK_URL, body, devToken, userToken);
        JSONArray songList = resp.optJSONArray("songList");
        if (songList == null || songList.length() == 0) return null;
        JSONObject entry = songList.getJSONObject(0);

        if (isVideo) {
            String direct = entry.optString("hls-playlist-url", "");
            if (!direct.isEmpty()) return direct;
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

    /**
     * Inspects the HLS master/media playlist to extract the Widevine data:text/plain;base64,... URI
     * required by Apple's acquireWebPlaybackLicense endpoint.
     */
    private String probeWidevineKeyUri(String playlistUrl, String devToken, String userToken) {
        try {
            String text = getText(playlistUrl, devToken, userToken);
            String direct = extractWidevineUri(text);
            if (direct != null) return direct;

            // Master playlist: follow first audio/video variant to inspect its #EXT-X-KEY
            String base = playlistUrl.substring(0, playlistUrl.lastIndexOf('/') + 1);
            for (String rawLine : text.split("\r?\n")) {
                String line = rawLine.trim();
                String child = null;
                if (line.startsWith("#EXT-X-MEDIA:") && line.contains("URI=\"")) {
                    int s = line.indexOf("URI=\"") + 5;
                    int e = line.indexOf('"', s);
                    if (e > s) child = line.substring(s, e);
                } else if (!line.isEmpty() && !line.startsWith("#") && line.contains(".m3u8")) {
                    child = line;
                }
                if (child != null) {
                    String childUrl = child.startsWith("http") ? child : base + child;
                    String childText = getText(childUrl, devToken, userToken);
                    String found = extractWidevineUri(childText);
                    if (found != null) return found;
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "probeWidevineKeyUri failed: " + e.getMessage());
        }
        return null;
    }

    private static List<String> extractAllWidevineUris(String m3u8) {
        List<String> out = new ArrayList<>();
        if (m3u8 == null) return out;
        Matcher m = WV_KEY_URI.matcher(m3u8);
        while (m.find()) {
            String u = m.group(1) != null ? m.group(1) : m.group(2);
            if (!out.contains(u)) out.add(u);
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

    private static String extractWidevineUri(String m3u8) {
        if (m3u8 == null) return null;
        Matcher m = WV_KEY_URI.matcher(m3u8);
        if (!m.find()) return null;
        return m.group(1) != null ? m.group(1) : m.group(2);
    }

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

    private static final class AppleWidevineCallback implements MediaDrmCallback {
        private final String masterUrl, adamId, fallbackUri, devToken, userToken;
        private final boolean isLibrary;
        private List<String> allKeyUris;                    // every Widevine key URI in the stream, read once

        AppleWidevineCallback(String masterUrl, String adamId, boolean isLibrary, String fallbackUri, String devToken, String userToken) {
            this.masterUrl = masterUrl;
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
            String keyUri = req.getLicenseServerUrl();
            if (keyUri == null || !keyUri.startsWith("data:")) keyUri = keyUriFor(req.getData());
            try {
                JSONObject body = new JSONObject();
                body.put("adamId", adamId);
                body.put("challenge", Base64.encodeToString(req.getData(), Base64.NO_WRAP));
                body.put("isLibrary", isLibrary);
                body.put("key-system", "com.widevine.alpha");
                body.put("uri", keyUri);
                body.put("user-initiated", true);
                body.put("streaming-request-type", 1);

                JSONObject resp = postJson(WIDEVINE_LICENSE_URL, body, devToken, userToken);
                String lic = resp.optString("license", "");
                if (lic.isEmpty()) {
                    int status = resp.optInt("status", -1);
                    int errCode = resp.optInt("errorCode", 0);
                    throw new IOException("Apple Widevine license refused: status=" + status + " errorCode=" + errCode);
                }
                return Base64.decode(lic, Base64.DEFAULT);
            } catch (Exception e) {
                throw drmError(WIDEVINE_LICENSE_URL, e);
            }
        }

        // Apple's music videos (and some songs) use different keys for audio, video and each quality tier, and
        // Apple's license server needs the exact key URI of the one being asked for. ExoPlayer does not pass it
        // on (Widevine HLS keys carry no license URL), but the CDM's challenge carries the key's PSSH data
        // verbatim: the URI whose PSSH data (or key ID) appears in the challenge is the one.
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

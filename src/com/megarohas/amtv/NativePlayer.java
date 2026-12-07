package com.megarohas.amtv;

import android.app.Activity;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.util.Log;
import android.view.SurfaceView;

import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.Player;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.Tracks;
import androidx.media3.common.text.Cue;
import androidx.media3.common.text.CueGroup;
import androidx.media3.datasource.DataSpec;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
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

/**
 * Internal Media3 (ExoPlayer) engine for Apple Music videos (Widevine + HLS),
 * Dolby Atmos (E-AC-3 JOC), and ALAC Lossless / Hi-Res (via FFmpeg extension + wrapper-lite).
 */
public class NativePlayer {
    private static final String TAG = "amtv.player";
    private static final String WEB_PLAYBACK_URL = "https://play.itunes.apple.com/WebObjects/MZPlay.woa/wa/webPlayback";
    private static final String WIDEVINE_LICENSE_URL = "https://play.itunes.apple.com/WebObjects/MZPlay.woa/wa/acquireWebPlayLicense";

    public interface EventSink {
        void onEvent(String jsObject);
        void onVideoMode(boolean active);
    }

    private final EventSink sink;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final DefaultTrackSelector trackSelector;
    private final ExoPlayer player;

    private String wrapperBaseUrl = "";
    private boolean videoActive = false;
    private boolean audioActive = false;
    private boolean atmosEnabled = false;
    private String audioQuality = "aac_256";

    private final Runnable progressTick = new Runnable() {
        @Override
        public void run() {
            if (!videoActive && !audioActive) return;
            long pos = Math.max(0, player.getCurrentPosition());
            long dur = Math.max(0, player.getDuration());
            sink.onEvent("{\"type\":\"progress\",\"pos\":" + pos + ",\"dur\":" + dur + "}");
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
        this.player.addListener(new Player.Listener() {
            @Override
            public void onIsPlayingChanged(boolean isPlaying) {
                sink.onEvent("{\"type\":\"state\",\"playing\":" + isPlaying + "}");
            }

            @Override
            public void onTracksChanged(Tracks tracks) {
                emitTracks(tracks);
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
    }

    public boolean isActive() { return videoActive || audioActive; }
    public boolean isPlaying() { return player.isPlaying(); }

    public void setWrapperUrl(String url) {
        this.wrapperBaseUrl = url == null ? "" : url.trim().replaceAll("/+$", "");
    }

    public void updateAudioSettings(boolean atmos, String quality) {
        this.atmosEnabled = atmos;
        this.audioQuality = quality == null ? "aac_256" : quality;
        main.post(this::applyAudioTrackPrefs);
    }

    private void applyAudioTrackPrefs() {
        DefaultTrackSelector.Parameters.Builder b = trackSelector.buildUponParameters();
        if (atmosEnabled) {
            b.setPreferredAudioMimeTypes(
                    MimeTypes.AUDIO_E_AC3_JOC,
                    MimeTypes.AUDIO_E_AC3,
                    MimeTypes.AUDIO_AC3,
                    MimeTypes.AUDIO_ALAC,
                    MimeTypes.AUDIO_AAC
            );
        } else {
            b.setPreferredAudioMimeTypes(MimeTypes.AUDIO_ALAC, MimeTypes.AUDIO_AAC);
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

                String hlsUrl = resolveWebPlaybackHls(id, devToken, userToken, true);
                if (hlsUrl == null) {
                    Log.w(TAG, "No HLS URL for video " + id);
                    return;
                }
                main.post(() -> {
                    videoActive = true;
                    audioActive = false;
                    sink.onVideoMode(true);
                    startHls(hlsUrl, id, devToken, userToken, true);
                });
            } catch (Exception e) {
                Log.e(TAG, "playVideo failed", e);
            }
        });
    }

    public void playAudio(String jsonPayload) {
        io.execute(() -> {
            try {
                JSONObject req = new JSONObject(jsonPayload);
                String id = req.getString("id");
                String devToken = req.getString("devToken");
                String userToken = req.getString("userToken");
                boolean atmos = req.optBoolean("dolbyAtmos", false);
                String quality = req.optString("audioQuality", "aac_256");

                this.atmosEnabled = atmos;
                this.audioQuality = quality;

                String hlsUrl = null;
                boolean useWidevine = true;
                boolean wantsHiRes = atmos || quality.startsWith("alac") || "highest".equals(quality);

                if (wantsHiRes && !wrapperBaseUrl.isEmpty()) {
                    hlsUrl = resolveWrapperStream(id, atmos, quality);
                    useWidevine = false;
                }
                if (hlsUrl == null) {
                    hlsUrl = resolveWebPlaybackHls(id, devToken, userToken, false);
                    useWidevine = true;
                }
                if (hlsUrl == null) return;

                final String finalUrl = hlsUrl;
                final boolean drm = useWidevine;
                main.post(() -> {
                    videoActive = false;
                    audioActive = true;
                    sink.onVideoMode(false);
                    startHls(finalUrl, id, devToken, userToken, drm);
                });
            } catch (Exception e) {
                Log.e(TAG, "playAudio failed", e);
            }
        });
    }

    private void startHls(String hlsUrl, String adamId, String devToken, String userToken, boolean withWidevine) {
        Map<String, String> headers = new HashMap<>();
        headers.put("Authorization", "Bearer " + devToken);
        headers.put("Media-User-Token", userToken);
        headers.put("Origin", "https://music.apple.com");

        DefaultHttpDataSource.Factory dsFactory = new DefaultHttpDataSource.Factory()
                .setDefaultRequestProperties(headers)
                .setAllowCrossProtocolRedirects(true);

        HlsMediaSource.Factory hlsFactory = new HlsMediaSource.Factory(dsFactory);
        if (withWidevine) {
            DefaultDrmSessionManager drm = new DefaultDrmSessionManager.Builder()
                    .setUuidAndExoMediaDrmProvider(C.WIDEVINE_UUID, FrameworkMediaDrm.DEFAULT_PROVIDER)
                    .build(new AppleWidevineCallback(adamId, devToken, userToken));
            hlsFactory.setDrmSessionManagerProvider(mediaItem -> drm);
        }

        applyAudioTrackPrefs();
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

    private String resolveWebPlaybackHls(String adamId, String devToken, String userToken, boolean isVideo) throws Exception {
        JSONObject body = new JSONObject();
        body.put("salableAdamId", adamId);
        JSONObject resp = postJson(WEB_PLAYBACK_URL, body, devToken, userToken);
        JSONArray songList = resp.optJSONArray("songList");
        if (songList == null || songList.length() == 0) return null;
        JSONObject entry = songList.getJSONObject(0);
        if (isVideo) {
            String direct = entry.optString("hls-playlist-url", "");
            if (!direct.isEmpty()) return direct;
        }
        JSONArray assets = entry.optJSONArray("assets");
        if (assets != null) {
            for (int i = 0; i < assets.length(); i++) {
                JSONObject a = assets.getJSONObject(i);
                String u = a.optString("URL", "");
                if (u.contains(".m3u8")) return u;
            }
        }
        return entry.optString("hls-playlist-url", null);
    }

    private String resolveWrapperStream(String adamId, boolean atmos, String quality) {
        try {
            String q = atmos ? "atmos" : quality;
            return wrapperBaseUrl + "/stream/" + adamId + ".m3u8?quality=" + Uri.encode(q);
        } catch (Exception e) {
            return null;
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
            c.setRequestProperty("Origin", "https://music.apple.com");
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
        private final String adamId, devToken, userToken;

        AppleWidevineCallback(String adamId, String devToken, String userToken) {
            this.adamId = adamId;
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
            try {
                JSONObject body = new JSONObject();
                body.put("adamId", adamId);
                body.put("challenge", Base64.encodeToString(req.getData(), Base64.NO_WRAP));
                body.put("isLibrary", false);
                body.put("key-system", "com.widevine.alpha");
                body.put("streaming-request-type", 1);
                JSONObject resp = postJson(WIDEVINE_LICENSE_URL, body, devToken, userToken);
                String lic = resp.optString("license", "");
                return Base64.decode(lic, Base64.DEFAULT);
            } catch (Exception e) {
                throw drmError(WIDEVINE_LICENSE_URL, e);
            }
        }

        // Media3 only lets a DRM callback throw MediaDrmCallbackException.
        private static MediaDrmCallbackException drmError(String url, Throwable cause) {
            Uri u = Uri.parse(url);
            return new MediaDrmCallbackException(new DataSpec(u), u, Collections.<String, List<String>>emptyMap(), 0, cause);
        }
    }
}

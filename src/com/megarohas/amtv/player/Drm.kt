package com.megarohas.amtv.player

import android.net.Uri
import android.util.Base64
import android.util.Log
import com.megarohas.amtv.Core
import com.megarohas.amtv.hex
import androidx.media3.common.C
import androidx.media3.common.DrmInitData
import androidx.media3.common.MimeTypes
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.drm.ExoMediaDrm
import androidx.media3.exoplayer.drm.MediaDrmCallback
import androidx.media3.exoplayer.drm.MediaDrmCallbackException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Collections
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

private const val TAG = "amtv.player"
private const val WIDEVINE_LICENSE_URL = "https://play.itunes.apple.com/WebObjects/MZPlay.woa/wa/acquireWebPlaybackLicense"

/** FocalSonic's Atmos context: the ec-3 variant, its track key, and the key ID of each init segment. */
internal class AtmosContext(
    val playlistUrl: String,
    val trackKeyUri: String,
    val trackPssh: ByteArray,
    val trackKeyId: ByteArray,
    /** Init segment URL (or URL@offset) -> the key ID of the #EXT-X-KEY above its #EXT-X-MAP. */
    val mapUrlToKid: Map<String, ByteArray>,
) {
    val keyMap: List<ByteArray> = listOf(Keys.DEFAULT_ATMOS_KID, trackKeyId)
}

/**
 * Wraps the framework's ExoMediaDrm: once a session has its own license (provideKeyResponse), the licenses of every
 * other key of the stream are requested and loaded into that same session, so one decoder can decrypt samples under
 * any of them (Atmos: default + track key; music videos: audio, each tier, rotation). Keys ExoPlayer asks for itself
 * are not requested again; a key that fails is skipped. Everything else goes straight to [delegate].
 */
internal class MultiKeyExoMediaDrm(
    private val delegate: ExoMediaDrm,
    private val callback: AppleWidevineCallback,
    private val drmIo: ExecutorService,
    private val diag: DiagLogger?,
) : ExoMediaDrm by delegate {
    private val loadedPerSession = ConcurrentHashMap<String, MutableSet<String>>()

    private fun sid(sessionId: ByteArray) = Base64.encodeToString(sessionId, Base64.NO_WRAP)

    private fun loaded(sessionId: ByteArray): MutableSet<String> =
        loadedPerSession.getOrPut(sid(sessionId)) { Collections.newSetFromMap(ConcurrentHashMap()) }

    override fun openSession(): ByteArray = delegate.openSession().also { loaded(it) }

    override fun closeSession(sessionId: ByteArray) {
        loadedPerSession.remove(sid(sessionId))
        delegate.closeSession(sessionId)
    }

    override fun getKeyRequest(
        scope: ByteArray,
        schemeDatas: List<DrmInitData.SchemeData>?,
        keyType: Int,
        optionalParameters: HashMap<String, String>?,
    ): ExoMediaDrm.KeyRequest {
        // The key(s) ExoPlayer asks for itself: not to be requested again as extras
        if (schemeDatas != null) {
            val l = loaded(scope)
            for (sd in schemeDatas) for (kid in Core.kids(sd.data)) l.add(kid.hex())
        }
        return delegate.getKeyRequest(scope, schemeDatas, keyType, optionalParameters)
    }

    override fun provideKeyResponse(scope: ByteArray, response: ByteArray): ByteArray? {
        val keySetId = delegate.provideKeyResponse(scope, response)
        val l = loaded(scope)
        val deadline = System.currentTimeMillis() + EXTRA_KEYS_BUDGET_MS
        for ((kidHex, pssh) in callback.psshByKid()) {
            if (!l.add(kidHex)) continue
            val left = deadline - System.currentTimeMillis()
            if (left <= 0) { Log.w(TAG, "multi-key: time budget used up; kid=$kidHex left out"); continue }
            try {
                val sd = DrmInitData.SchemeData(C.WIDEVINE_UUID, MimeTypes.VIDEO_MP4, pssh)
                val extra = delegate.getKeyRequest(scope, listOf(sd), ExoMediaDrm.KEY_TYPE_STREAMING, null)
                val f = drmIo.submit<ByteArray> { callback.executeKeyRequest(C.WIDEVINE_UUID, extra) }
                val lic = try {
                    f.get(left, TimeUnit.MILLISECONDS)
                } catch (te: TimeoutException) {
                    f.cancel(true)
                    throw te
                }
                if (lic != null && lic.isNotEmpty()) {
                    delegate.provideKeyResponse(scope, lic)
                    Log.i(TAG, "multi-key: loaded kid=$kidHex into the session")
                    diag?.invoke("DRM_INJECT", "OK kid=${kidHex.take(12)} (${lic.size}B)")
                }
            } catch (ex: Exception) {
                Log.w(TAG, "multi-key: kid=$kidHex skipped: $ex")
                diag?.invoke("DRM_INJECT_ERR", "kid=${kidHex.take(12)} -> ${ex.message}")
            }
        }
        return keySetId
    }

    private companion object {
        const val EXTRA_KEYS_BUDGET_MS = 8000L    // runs on the playback thread: keep it short
    }
}

/**
 * Apple's Widevine license service. Atmos: the default Atmos key's license or the track's own (FocalSonic's
 * licenseForAtmos). Otherwise the key URI is found from the challenge: Apple's music videos (and some songs) use
 * different keys for audio, video and each quality tier, its server needs the exact key URI asked for, and the CDM's
 * challenge carries that key's PSSH data verbatim.
 */
internal class AppleWidevineCallback(
    private val masterUrl: String,
    private val adamId: String,
    private val isLibrary: Boolean,
    private val fallbackUri: String?,
    private val atmos: AtmosContext?,
    knownKeyUris: List<String>?,
    private val devToken: String,
    private val userToken: String,
    private val diag: DiagLogger?,
) : MediaDrmCallback {
    private var allKeyUris: List<String>? = knownKeyUris      // collected before playback; else read on first use
    private var psshByKid: Map<String, ByteArray>? = null

    override fun executeProvisionRequest(uuid: UUID, request: ExoMediaDrm.ProvisionRequest): ByteArray {
        val url = request.defaultUrl + "&signedRequest=" + String(request.data, Charsets.UTF_8)
        try {
            val c = URL(url).openConnection() as HttpURLConnection
            try {
                c.requestMethod = "POST"
                return c.inputStream.use { it.readBytes() }
            } finally {
                c.disconnect()
            }
        } catch (e: Exception) {
            throw drmError(url, e)
        }
    }

    override fun executeKeyRequest(uuid: UUID, request: ExoMediaDrm.KeyRequest): ByteArray {
        val keyUri: String
        val matched: String
        if (atmos != null) {
            val isDefault = Core.loaded && Core.challengeMatches(request.data, Keys.DEFAULT_ATMOS_KID)
            keyUri = if (isDefault) Keys.DEFAULT_ATMOS_KEY_URI else atmos.trackKeyUri
            matched = if (isDefault) "DEF_ATMOS" else "TRACK_ATMOS"
        } else {
            matched = "webPlayback"
            val server: String = request.licenseServerUrl ?: ""
            keyUri = if (server.startsWith("data:")) server else keyUriFor(request.data)
        }
        Log.i(TAG, "Widevine license request adamId=$adamId isLib=$isLibrary knownKeys=" +
            (if (atmos != null) 2 else allKeyUris?.size ?: -1) + " uriPrefix=" + keyUri.take(38))
        diag?.invoke("DRM_REQ", "adam=$adamId lib=$isLibrary match=$matched")
        try {
            val body = JSONObject()
                .put("adamId", adamId)
                .put("challenge", Base64.encodeToString(request.data, Base64.NO_WRAP))
                .put("isLibrary", isLibrary)
                .put("key-system", "com.widevine.alpha")
                .put("uri", keyUri)
                .put("user-initiated", true)
            var resp = AppleHttp.postJson(WIDEVINE_LICENSE_URL, body, devToken, userToken)
            if (resp.optString("license", "").isEmpty()) {
                // refused: often a session that went stale while the app stayed open — fresh tokens, asked once more
                diag?.invoke("DRM_REFUSED", "status=${resp.optInt("status", -1)} err=${resp.optInt("errorCode", 0)} → sesión nueva y otro intento")
                try { com.megarohas.amtv.data.Session.refresh().await() } catch (ignored: Throwable) {}
                resp = AppleHttp.postJson(WIDEVINE_LICENSE_URL, body, com.megarohas.amtv.data.Session.dev, com.megarohas.amtv.data.Session.user)
            }
            val lic = resp.optString("license", "")
            if (lic.isEmpty()) {
                val status = resp.optInt("status", -1)
                val errCode = resp.optInt("errorCode", 0)
                diag?.invoke("DRM_REFUSED", "status=$status err=$errCode match=$matched")
                throw IOException("Apple Widevine license refused: status=$status errorCode=$errCode")
            }
            val decoded = Base64.decode(lic, Base64.DEFAULT)
            diag?.invoke("DRM_OK", "match=$matched lic=${decoded.size}B")
            return decoded
        } catch (e: Exception) {
            throw drmError(WIDEVINE_LICENSE_URL, e)
        }
    }

    /** KID hex -> Widevine PSSH box of every key of the stream (Atmos: the default and the track key). */
    @Synchronized
    fun psshByKid(): Map<String, ByteArray> {
        psshByKid?.let { return it }
        val out = HashMap<String, ByteArray>()
        if (atmos != null) {
            out[Keys.DEFAULT_ATMOS_KID.hex()] = Keys.DEFAULT_ATMOS_PSSH
            out[atmos.trackKeyId.hex()] = atmos.trackPssh
        } else {
            val uris = ArrayList(keyUris())
            if (fallbackUri != null && fallbackUri !in uris) uris.add(fallbackUri)
            for (u in uris) {
                val pssh = Keys.psshOfUri(u) ?: continue
                for (kid in Core.kids(pssh)) out[kid.hex()] = pssh
            }
        }
        psshByKid = out
        Log.i(TAG, "multi-key: ${out.size} key(s) known for this stream")
        return out
    }

    private fun keyUris(): List<String> =
        allKeyUris ?: Keys.collectWidevineKeyUris(masterUrl, devToken, userToken).also { allKeyUris = it }

    @Synchronized
    private fun keyUriFor(challenge: ByteArray): String {
        if (fallbackUri != null && Keys.matches(challenge, fallbackUri)) return fallbackUri
        val all = keyUris()
        all.firstOrNull { Keys.matches(challenge, it) }?.let {
            Log.i(TAG, "license: key URI matched among ${all.size}")
            return it
        }
        Log.w(TAG, "license: no key URI matched the challenge (${all.size} known); using the first one")
        return fallbackUri ?: all.firstOrNull() ?: ""
    }

    private companion object {
        // Media3 only lets a DRM callback throw MediaDrmCallbackException.
        fun drmError(url: String, cause: Throwable): MediaDrmCallbackException {
            val u = Uri.parse(url)
            return MediaDrmCallbackException(DataSpec(u), u, emptyMap(), 0, cause)
        }
    }
}

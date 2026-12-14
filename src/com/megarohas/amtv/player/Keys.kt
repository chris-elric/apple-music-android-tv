package com.megarohas.amtv.player

import android.util.Base64
import android.util.Log
import com.megarohas.amtv.Core
import org.json.JSONObject
import java.net.URI

/** Where Widevine keys sit in Apple's playlists: key lines, session data, Atmos variants. */
internal object Keys {
    private const val TAG = "amtv.player"
    const val WIDEVINE_KEYFORMAT = "urn:uuid:edef8ba9-79d6-4ace-a3c8-27dcd51d21ed"

    // Hardcoded default Dolby Atmos PSSH & 16-byte KID ("000000000000000073312f6531202020" / "\0...s1/e1   ")
    const val DEFAULT_ATMOS_PSSH_B64 = "AAAAOHBzc2gAAAAA7e+LqXnWSs6jyCfc1R0h7QAAABgSEAAAAAAAAAAAczEvZTEgICBI88aJmwY="
    const val DEFAULT_ATMOS_KEY_URI = "data:text/plain;base64,$DEFAULT_ATMOS_PSSH_B64"
    val DEFAULT_ATMOS_PSSH: ByteArray = Base64.decode(DEFAULT_ATMOS_PSSH_B64, Base64.DEFAULT)
    val DEFAULT_ATMOS_KID: ByteArray = DEFAULT_ATMOS_PSSH.copyOfRange(34, 50)

    private val WV_KEY_URI = Regex(
        "KEYFORMAT=\"urn:uuid:edef8ba9-79d6-4ace-a3c8-27dcd51d21ed\"[^\r\n]*?URI=\"(data:[^\"]+)\"" +
            "|URI=\"(data:[^\"]+)\"[^\r\n]*?KEYFORMAT=\"urn:uuid:edef8ba9-79d6-4ace-a3c8-27dcd51d21ed\"",
        RegexOption.IGNORE_CASE,
    )

    /** #EXT-X-MAP:...,BYTERANGE="<length>[@<offset>]" */
    val MAP_BYTERANGE = Regex("BYTERANGE=\"(\\d+)(?:@(\\d+))?\"")
    private val SESSION_KEY_INFO = Regex(
        "#EXT-X-SESSION-DATA:[^\r\n]*DATA-ID=\"com\\.apple\\.hls\\.AudioSessionKeyInfo\"[^\r\n]*VALUE=\"([^\"]+)\"",
        RegexOption.IGNORE_CASE,
    )
    private val MEDIA_AUDIO_LINE = Regex(
        "#EXT-X-MEDIA:TYPE=AUDIO[^\r\n]*GROUP-ID=\"([^\"]+)\"[^\r\n]*URI=\"([^\"]+)\"",
        RegexOption.IGNORE_CASE,
    )
    private val KEY_LINE = Regex("^#EXT-X-(?:SESSION-)?KEY:.*$", RegexOption.MULTILINE)
    val KEY_URI_ATTR = Regex("URI=\"data:([^,\"]*),([^\"]+)\"")
    private val LINES = Regex("\r?\n")

    fun lines(text: String): List<String> = text.split(LINES).dropLastWhile { it.isEmpty() }

    /** The key ID an #EXT-X-KEY line's data: URI carries: a bare 16-byte KID, or one inside a Widevine PSSH. */
    fun keyIdOfKeyLine(line: String): ByteArray? {
        val u = KEY_URI_ATTR.find(line) ?: return null
        if (!u.groupValues[1].contains("base64")) return null
        return try {
            Core.kid(Base64.decode(u.groupValues[2], Base64.DEFAULT))
        } catch (e: Exception) {
            null
        }
    }

    fun isDefaultAtmosKey(kid: ByteArray?): Boolean = kid != null && kid.contentEquals(DEFAULT_ATMOS_KID)

    /** The PSSH bytes of a data: key URI (a bare key ID boxed, as the playlist rewrite does), or null. */
    fun psshOfUri(uri: String): ByteArray? {
        val i = uri.indexOf("base64,")
        if (i < 0) return null
        return try {
            val raw = Base64.decode(uri.substring(i + 7).trim(), Base64.DEFAULT)
            if (raw.size == 16) Core.pssh(raw) else raw
        } catch (e: Exception) {
            null
        }
    }

    /** Does this data: key URI's PSSH (its data, or one of its key IDs) appear in the license challenge? */
    fun matches(challenge: ByteArray?, keyUri: String): Boolean {
        if (challenge == null || !Core.loaded) return false
        val i = keyUri.indexOf("base64,")
        if (i < 0) return false
        return try {
            Core.challengeMatches(challenge, Base64.decode(keyUri.substring(i + 7), Base64.DEFAULT))
        } catch (e: Exception) {
            false
        }
    }

    /**
     * A key line Widevine can use: KEYFORMAT Widevine, or Apple's ISO-23001-7 key with no KEYFORMAT at all
     * (a bare 16-byte key ID). FairPlay (skd://) and PlayReady lines are not.
     */
    private fun widevineKeyLine(line: String): Boolean {
        val l = line.lowercase()
        if (l.contains("method=none")) return false
        val kf = l.indexOf("keyformat=\"")
        if (kf < 0) return l.contains("method=iso-23001-7") || l.contains("method=sample-aes-ctr")
        return l.startsWith(WIDEVINE_KEYFORMAT, kf + 11)
    }

    /** Mode 1: #EXT-X-SESSION-DATA "com.apple.hls.AudioSessionKeyInfo" of the master, its Widevine track key. */
    fun extractMode1KeyUri(masterText: String): String? {
        try {
            val m = SESSION_KEY_INFO.find(masterText) ?: return null
            val obj = JSONObject(String(Base64.decode(m.groupValues[1], Base64.DEFAULT), Charsets.UTF_8))
            var selected: String? = null
            for (k in obj.keys()) {
                if (k == "1") continue
                val entry = obj.optJSONObject(k) ?: continue
                var wv = entry.optJSONObject(WIDEVINE_KEYFORMAT)
                if (wv == null) {
                    for (name in entry.keys()) {
                        val low = name.lowercase()
                        if (low.contains("edef8ba9") || low.contains("widevine")) { wv = entry.optJSONObject(name); break }
                    }
                }
                val uri = wv?.optString("URI", "") ?: continue
                if (uri.startsWith("data:") && !uri.contains(DEFAULT_ATMOS_PSSH_B64) &&
                    !isDefaultAtmosKey(keyIdOfKeyLine("URI=\"$uri\""))
                ) selected = uri
            }
            return selected
        } catch (e: Exception) {
            Log.w(TAG, "Mode 1 AudioSessionKeyInfo parse failed: ${e.message}")
        }
        return null
    }

    /**
     * Mode 2: the Atmos variant's own #EXT-X-KEY for the track (not the shared default Atmos key). Some tracks
     * give it with KEYFORMAT Widevine and a PSSH, others as METHOD=ISO-23001-7 with only a bare key ID and no
     * KEYFORMAT.
     */
    fun extractMode2KeyUri(variantText: String?): String? {
        if (variantText == null) return null
        for (raw in lines(variantText)) {
            val line = raw.trim()
            if (!line.startsWith("#EXT-X-KEY:") || !widevineKeyLine(line)) continue
            val kid = keyIdOfKeyLine(line)
            if (kid == null || isDefaultAtmosKey(kid) || line.contains(DEFAULT_ATMOS_PSSH_B64)) continue
            val u = KEY_URI_ATTR.find(line) ?: continue
            return "data:${u.groupValues[1]},${u.groupValues[2]}"
        }
        return null
    }

    /** What key lines the variant has, for the log when no track key was found (no key data). */
    fun describeKeyLines(text: String?): String {
        if (text == null) return "variant vacío"
        val kinds = LinkedHashMap<String, Int>()
        val method = Regex("METHOD=([^,]+)")
        val format = Regex("KEYFORMAT=\"([^\"]+)\"")
        for (raw in lines(text)) {
            val line = raw.trim()
            if (!line.startsWith("#EXT-X-KEY:") && !line.startsWith("#EXT-X-SESSION-KEY:")) continue
            var k = (method.find(line)?.groupValues?.get(1) ?: "?") + "/" +
                (format.find(line)?.groupValues?.get(1)?.replace("urn:uuid:", "")?.take(8) ?: "-")
            if (isDefaultAtmosKey(keyIdOfKeyLine(line))) k += "(def)"
            kinds[k] = (kinds[k] ?: 0) + 1
        }
        return if (kinds.isEmpty()) "sin #EXT-X-KEY" else kinds.toString()
    }

    /**
     * Every Atmos (ec-3) variant of the master: audio-atmos-2768 first, then the other Atmos groups, then ec-3
     * #EXT-X-STREAM-INF entries. Tracks differ in which of them carry a Widevine key.
     */
    fun findAtmosVariantUrls(masterUrl: String, masterText: String): List<String> {
        val base = masterUrl.substring(0, masterUrl.lastIndexOf('/') + 1)
        val first = ArrayList<String>()
        val rest = ArrayList<String>()
        for (m in MEDIA_AUDIO_LINE.findAll(masterText)) {
            val groupId = m.groupValues[1]
            val uri = m.groupValues[2]
            val resolved = if (uri.startsWith("http")) uri else base + uri
            val g = groupId.lowercase()
            if (g == "audio-atmos-2768") { if (resolved !in first) first.add(resolved) }
            else if (g.contains("atmos") && resolved !in rest) rest.add(resolved)
        }
        val ls = masterText.split(LINES)
        for (i in 0 until ls.size - 1) {
            val line = ls[i].trim()
            if (line.startsWith("#EXT-X-STREAM-INF:") && line.lowercase().contains("ec-3")) {
                val next = ls[i + 1].trim()
                if (next.isNotEmpty() && !next.startsWith("#")) {
                    val u = if (next.startsWith("http")) next else base + next
                    if (u !in first && u !in rest) rest.add(u)
                }
            }
        }
        return first + rest
    }

    private fun extractAllWidevineUris(m3u8: String?): List<String> {
        val out = ArrayList<String>()
        if (m3u8 == null) return out
        for (m in WV_KEY_URI.findAll(m3u8)) {
            val u = m.groups[1]?.value ?: m.groups[2]?.value ?: continue
            if (u !in out) out.add(u)
        }
        // CENC keys without a KEYFORMAT (Apple's Widevine keys, see the playlist rewrite)
        for (k in KEY_LINE.findAll(m3u8)) {
            val line = k.value
            if (!line.contains("METHOD=ISO-23001-7") || line.contains("KEYFORMAT=")) continue
            val u = KEY_URI_ATTR.find(line) ?: continue
            val uri = "data:${u.groupValues[1]},${u.groupValues[2]}"
            if (uri !in out) out.add(uri)
        }
        return out
    }

    /** Every Widevine key URI in a master playlist and the media playlists it points to (variants, renditions). */
    fun collectWidevineKeyUris(masterUrl: String, devToken: String, userToken: String): List<String> {
        val out = ArrayList<String>()
        try {
            val master = AppleHttp.getText(masterUrl, devToken, userToken)
            for (u in extractAllWidevineUris(master)) if (u !in out) out.add(u)
            val base = URI(masterUrl)
            val seen = HashSet<String>()
            for (rawLine in master.split(LINES)) {
                val line = rawLine.trim()
                var child: String? = null
                if (line.startsWith("#EXT-X-MEDIA:") || line.startsWith("#EXT-X-I-FRAME-STREAM-INF:")) {
                    val s = line.indexOf("URI=\"")
                    if (s >= 0) {
                        val e = line.indexOf('"', s + 5)
                        if (e > s + 5) child = line.substring(s + 5, e)
                    }
                } else if (line.isNotEmpty() && !line.startsWith("#")) {
                    child = line
                }
                if (child == null) continue
                val childUrl = base.resolve(child).toString()
                if (!seen.add(childUrl) || seen.size > 60) continue
                try {
                    for (u in extractAllWidevineUris(AppleHttp.getText(childUrl, devToken, userToken))) if (u !in out) out.add(u)
                } catch (e: Exception) {
                    Log.w(TAG, "key scan: $childUrl: ${e.message}")
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "key scan failed: ${e.message}")
        }
        Log.i(TAG, "key scan: ${out.size} Widevine key URI(s)")
        return out
    }
}

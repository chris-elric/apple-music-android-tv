package com.megarohas.amtv

import android.util.Log

/**
 * libencore.so (rust/): the byte and text work. CENC key IDs and `tenc` boxes, Apple's playlists rewritten for
 * Media3, the requests that rebuild an animated cover as one MP4, and the transparency of artist logos.
 * Every call answers null / 0 / false / "" instead of throwing when the native side could not do it.
 */
object Core {
    private const val TAG = "amtv.core"

    /** Whether the library is in this build and loaded; [version] says which. */
    @JvmField
    val loaded: Boolean = try {
        System.loadLibrary("encore")
        true
    } catch (t: Throwable) {
        Log.e(TAG, "libencore.so did not load", t)
        false
    }

    @JvmStatic external fun version(): String?

    /** Every `tenc` key ID of [data] rewritten in place; [keyMap] is n×16 bytes, [mapped] 16 bytes or null. A short log. */
    @JvmStatic external fun fixTenc(data: ByteArray, keyMap: ByteArray, mapped: ByteArray?, def: ByteArray): String?

    /** All-zero `tenc` key IDs of an init segment get [kid], in place. How many were fixed. */
    @JvmStatic external fun patchZeroTenc(data: ByteArray, kid: ByteArray): Int

    /** Every key ID of a PSSH box, bare PSSH data or bare key ID, n×16 bytes. */
    @JvmStatic external fun kidsFromPssh(raw: ByteArray): ByteArray?

    /** A version-0 Widevine `pssh` box around a bare key ID. */
    @JvmStatic external fun widevinePssh(kid: ByteArray): ByteArray?

    /** Whether a key (PSSH box, data or key ID) appears in a Widevine license challenge. */
    @JvmStatic external fun challengeMatches(challenge: ByteArray, key: ByteArray): Boolean

    /** "<kept> <dropped>\n<playlist>": Apple's HLS playlist rewritten for Media3. */
    @JvmStatic external fun rewritePlaylist(text: String, filterAvc: Boolean): String?

    /** "<size>\t<uri>\t<sizes>" of an animated cover's rung, or "" when it has no H.264 one. */
    @JvmStatic external fun clipPick(master: String, base: String, need: Int, forced: Boolean, cap: Int): String?

    /** "<url>\t<start>\t<end>" per line (-1 -1: the whole file), or "!encrypted" / "!noinit". */
    @JvmStatic external fun clipPlan(media: String, url: String): String?

    /** The share of see-through pixels of RGBA data (-1 on failure). */
    @JvmStatic external fun logoClearRatio(rgba: ByteArray): Float

    /** [0, w, h (big-endian ints), premultiplied RGBA…], [1] nothing left, [2] a photo; null on failure. */
    @JvmStatic external fun logoUnflatten(rgba: ByteArray, w: Int, h: Int): ByteArray?

    /** Now Playing's colour field: the cover drawn [w]×[h] (192 wide) in, 576×324 RGBA out (null on failure). */
    @JvmStatic external fun softField(rgba: ByteArray, w: Int, h: Int, classic: Boolean, seed: Int): ByteArray?

    /** [softField] read from and written into bitmaps in place ([src] RGBA_8888, [dst] 576×324): no array copies. */
    @JvmStatic external fun softFieldInto(src: android.graphics.Bitmap, dst: android.graphics.Bitmap, classic: Boolean, seed: Int): Boolean

    // ---- conveniences

    fun kids(raw: ByteArray?): List<ByteArray> {
        if (raw == null || !loaded) return emptyList()
        val flat = kidsFromPssh(raw) ?: return emptyList()
        return (0 until flat.size / 16).map { flat.copyOfRange(it * 16, it * 16 + 16) }
    }

    fun kid(raw: ByteArray?): ByteArray? = kids(raw).firstOrNull()

    fun pssh(kid: ByteArray): ByteArray = (if (loaded) widevinePssh(kid) else null) ?: kid
}

fun ByteArray.hex(): String {
    val sb = StringBuilder(size * 2)
    for (b in this) {
        val v = b.toInt() and 0xff
        sb.append("0123456789abcdef"[v ushr 4]).append("0123456789abcdef"[v and 15])
    }
    return sb.toString()
}

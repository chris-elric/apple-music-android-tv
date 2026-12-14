package com.megarohas.amtv.player

import android.net.Uri
import com.megarohas.amtv.Core
import com.megarohas.amtv.hex
import androidx.media3.common.C
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import java.io.ByteArrayOutputStream
import java.net.URI
import java.util.concurrent.ConcurrentHashMap

internal typealias DiagLogger = (tag: String, msg: String) -> Unit

/** Reads an opened source to its end. */
private fun DataSource.readAll(): ByteArray {
    val out = ByteArrayOutputStream()
    val tmp = ByteArray(16384)
    while (true) {
        val n = read(tmp, 0, tmp.size)
        if (n == C.RESULT_END_OF_INPUT) break
        if (n > 0) out.write(tmp, 0, n)
    }
    return out.toByteArray()
}

/** A source that hands out a buffer it has already read (and changed) whole, else passes through. */
internal abstract class BufferingDataSource(protected val upstream: DataSource) : DataSource {
    private var buffer: ByteArray? = null
    private var readPos = 0
    private var bufferedUri: Uri? = null
    private var bufferedHeaders: Map<String, List<String>> = emptyMap()

    /** Reads the opened upstream whole, hands [transform]'s answer out instead, and closes upstream. */
    protected fun hold(transform: (ByteArray) -> ByteArray): Long {
        bufferedUri = upstream.uri
        bufferedHeaders = upstream.responseHeaders
        try {
            val b = transform(upstream.readAll())
            buffer = b
            readPos = 0
            return b.size.toLong()
        } finally {
            upstream.close()
        }
    }

    protected fun reset() { buffer = null; readPos = 0 }

    override fun addTransferListener(transferListener: TransferListener) = upstream.addTransferListener(transferListener)

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val b = this.buffer ?: return upstream.read(buffer, offset, length)
        if (length == 0) return 0
        if (readPos >= b.size) return C.RESULT_END_OF_INPUT
        val n = minOf(length, b.size - readPos)
        System.arraycopy(b, readPos, buffer, offset, n)
        readPos += n
        return n
    }

    override fun getUri(): Uri? = if (buffer != null) bufferedUri else upstream.uri

    override fun getResponseHeaders(): Map<String, List<String>> = if (buffer != null) bufferedHeaders else upstream.responseHeaders

    override fun close() {
        if (buffer != null) reset() else upstream.close()
    }
}

/**
 * Playlists rewritten for Media3 (Core.rewritePlaylist), and init segments whose `tenc` carries Apple's all-zero
 * default key ID given the real one: the key ID of the #EXT-X-KEY above their #EXT-X-MAP.
 */
internal class PlaylistRewritingDataSource(
    upstream: DataSource,
    private val filterVideoToAvc: Boolean,
    private val diag: DiagLogger?,
    // Init segment URL (or URL@offset for BYTERANGE) -> its key ID, shared by every source of one stream
    // (playlists are always read before their segments).
    private val initKids: ConcurrentHashMap<String, ByteArray>,
) : BufferingDataSource(upstream) {

    class Factory(
        private val upstream: DataSource.Factory,
        private val filterVideoToAvc: Boolean,
        private val diag: DiagLogger?,
        private val initKids: ConcurrentHashMap<String, ByteArray>,
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource =
            PlaylistRewritingDataSource(upstream.createDataSource(), filterVideoToAvc, diag, initKids)
    }

    private fun noQuery(u: String): String = u.substringBefore('?')

    /** Each #EXT-X-MAP of a media playlist, with the key ID of the #EXT-X-KEY in force there. */
    private fun recordInitKids(text: String, base: String) {
        var cur: ByteArray? = null
        var last: ByteArray? = null
        var n = 0
        for (raw in Keys.lines(text)) {
            val line = raw.trim()
            if (line.startsWith("#EXT-X-KEY:")) {
                if (line.contains("METHOD=NONE")) { cur = null; continue }
                Keys.keyIdOfKeyLine(line)?.let { cur = it }
            } else if (line.startsWith("#EXT-X-MAP:") && cur != null) {
                val a = line.indexOf("URI=\"")
                if (a < 0) continue
                val b = line.indexOf('"', a + 5)
                if (b < 0) continue
                val url = try { URI.create(base).resolve(line.substring(a + 5, b)).toString() } catch (e: Exception) { continue }
                val br = Keys.MAP_BYTERANGE.find(line)
                val off = br?.let { it.groups[2]?.value ?: "0" }
                for (u in arrayOf(url, noQuery(url))) {
                    initKids[if (off != null) "$u@$off" else u] = cur!!
                    if (off == null) initKids["$u@0"] = cur!!
                }
                n++
                last = cur
            }
        }
        if (n > 0 && last != null) diag?.invoke("INIT_KID", "$n init -> kid=${last!!.hex().take(12)}")
    }

    private fun initKidFor(ds: DataSpec): ByteArray? {
        if (initKids.isEmpty()) return null
        val u = ds.uri.toString()
        return initKids["$u@${ds.position}"] ?: initKids["${noQuery(u)}@${ds.position}"]
            ?: if (ds.position == 0L) initKids[u] ?: initKids[noQuery(u)] else null
    }

    private fun isPlaylist(url: String, headers: Map<String, List<String>>): Boolean {
        if (url.contains(".m3u8")) return true
        for ((k, v) in headers) {
            if (k == null || !k.equals("content-type", ignoreCase = true)) continue
            if (v.any { it != null && it.lowercase().contains("mpegurl") }) return true
        }
        return false
    }

    override fun open(dataSpec: DataSpec): Long {
        reset()
        val len = upstream.open(dataSpec)
        val url = dataSpec.uri.toString()
        if (!isPlaylist(url, upstream.responseHeaders)) {
            // An init segment of an encrypted stream: read it whole and give 'tenc' the real key ID.
            val kid = initKidFor(dataSpec) ?: return len
            return hold { data ->
                val fixed = if (Core.loaded) Core.patchZeroTenc(data, kid) else 0
                if (fixed > 0) diag?.invoke("TENC_FIX", "${fixed}x 000…0 -> ${kid.hex().take(12)}")
                data
            }
        }
        return hold { data ->
            val text = String(data, Charsets.UTF_8)
            if (text.contains("#EXT-X-MAP:")) recordInitKids(text, url)
            val out = if (Core.loaded) Core.rewritePlaylist(text, filterVideoToAvc) else null
            if (out == null) {
                diag?.invoke("M3U8", "sin reescritura (núcleo nativo no disponible)")
                data
            } else {
                val nl = out.indexOf('\n')
                val counts = out.substring(0, nl).split(' ')
                if (counts.size == 2 && counts[1] != "0") diag?.invoke("VID_M3U8", "Filtrado master: avc1=${counts[0]} dropped_hevc=${counts[1]}")
                out.substring(nl + 1).toByteArray(Charsets.UTF_8)
            }
        }
    }
}

/**
 * In-process port of FocalSonic's StreamingProxy + StreamingCDM.FixAtmosKeyId: every MP4 part of an Atmos stream
 * is read whole and its `tenc` key IDs set (Core.fixTenc): an init segment with a single tenc box gets the key ID
 * of the #EXT-X-KEY above its #EXT-X-MAP, otherwise the boxes take [keyMap]'s IDs in order.
 */
internal class AtmosPatchingDataSource(
    upstream: DataSource,
    private val keyMap: ByteArray,
    private val mapUrlToKid: Map<String, ByteArray>,
    private val diag: DiagLogger?,
) : BufferingDataSource(upstream) {

    class Factory(
        private val upstream: DataSource.Factory,
        keyMap: List<ByteArray>,
        private val mapUrlToKid: Map<String, ByteArray>,
        private val diag: DiagLogger?,
    ) : DataSource.Factory {
        private val flat = keyMap.fold(ByteArray(0)) { a, k -> a + k }
        override fun createDataSource(): DataSource = AtmosPatchingDataSource(upstream.createDataSource(), flat, mapUrlToKid, diag)
    }

    override fun open(dataSpec: DataSpec): Long {
        reset()
        val url = dataSpec.uri.toString()
        if (!url.contains(".mp4") && !url.contains(".m4a") && !url.contains(".m4s")) return upstream.open(dataSpec)
        upstream.open(dataSpec)
        return hold { data ->
            val mapped = mapUrlToKid["$url@${dataSpec.position}"] ?: mapUrlToKid[url]   // BYTERANGE init segment, else the URL
            if (Core.loaded) {
                val log = Core.fixTenc(data, keyMap, mapped, Keys.DEFAULT_ATMOS_KID)
                if (!log.isNullOrEmpty()) diag?.invoke("TENC", log)
            }
            data
        }
    }
}

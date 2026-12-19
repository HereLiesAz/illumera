package com.hereliesaz.illumera.data.auth

import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.Deflater
import java.util.zip.Inflater

/**
 * UNVERIFIED: when true, Lumera writes (and reads) the per-episode watched bitfield in a
 * Stremio library item's `state.watched`. The wire format below is reconstructed from memory
 * of stremio-core's `WatchedBitField` and could not be checked against its source or a live
 * account from this environment. Keep false until verified against a real account; with it
 * off, the account's own `watched` string is preserved untouched on push and ignored on pull.
 */
internal const val STREMIO_WATCHED_BITFIELD_UNVERIFIED_ENABLED = false

/**
 * stremio-core `WatchedBitField` codec (UNVERIFIED, see [STREMIO_WATCHED_BITFIELD_UNVERIFIED_ENABLED]).
 *
 * Serialized form: `<anchorVideoId>:<anchorLength>:<base64(zlib(bytes))>` where bit `i` of the
 * field (byte `i / 8`, mask `1 shl (i % 8)`) says whether the `i`-th video of the title's
 * ordered video list was watched. `anchorVideoId` is the last watched video and
 * `anchorLength` its 1-based position, so a reader whose video list has since grown or
 * shifted can realign the field. Video ids contain ':' so the string is split from the right.
 */
internal object StremioWatchedBitField {

    /** Null when nothing is watched (no anchor to write). */
    fun encode(videoIds: List<String>, watched: Set<String>): String? {
        val last = videoIds.indexOfLast { it in watched }
        if (last < 0) return null
        val bytes = ByteArray(last / 8 + 1)
        for (i in 0..last) if (videoIds[i] in watched) bytes[i / 8] = (bytes[i / 8].toInt() or (1 shl (i % 8))).toByte()
        return "${videoIds[last]}:${last + 1}:${Base64.getEncoder().encodeToString(zlib(bytes))}"
    }

    /**
     * Watched ids among [videoIds], realigned on the anchor. Null when the string is malformed
     * or its anchor isn't in [videoIds] (cannot be mapped safely; callers skip it).
     */
    fun decode(encoded: String, videoIds: List<String>): Set<String>? = try {
        val dataAt = encoded.lastIndexOf(':')
        val lenAt = encoded.lastIndexOf(':', dataAt - 1)
        if (dataAt < 0 || lenAt < 0) null else {
            val anchorId = encoded.substring(0, lenAt)
            val anchorLength = encoded.substring(lenAt + 1, dataAt).toInt()
            val bytes = unzlib(Base64.getDecoder().decode(encoded.substring(dataAt + 1)))
            val anchorIndex = videoIds.indexOf(anchorId)
            if (anchorIndex < 0 || anchorLength < 1) null else {
                // Field index i maps to videoIds[i + shift] after realigning the anchor.
                val shift = anchorIndex - (anchorLength - 1)
                buildSet {
                    for (i in 0 until bytes.size * 8) {
                        if (bytes[i / 8].toInt() and (1 shl (i % 8)) == 0) continue
                        videoIds.getOrNull(i + shift)?.let { add(it) }
                    }
                }
            }
        }
    } catch (_: Exception) {
        null
    }

    private fun zlib(data: ByteArray): ByteArray {
        val deflater = Deflater()
        deflater.setInput(data)
        deflater.finish()
        val out = ByteArrayOutputStream()
        val buf = ByteArray(256)
        while (!deflater.finished()) out.write(buf, 0, deflater.deflate(buf))
        deflater.end()
        return out.toByteArray()
    }

    private fun unzlib(data: ByteArray): ByteArray {
        val inflater = Inflater()
        inflater.setInput(data)
        val out = ByteArrayOutputStream()
        val buf = ByteArray(256)
        while (!inflater.finished()) {
            val n = inflater.inflate(buf)
            if (n == 0 && (inflater.needsInput() || inflater.needsDictionary())) break
            out.write(buf, 0, n)
        }
        inflater.end()
        return out.toByteArray()
    }
}

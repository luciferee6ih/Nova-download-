package app.nova.downloader.download

import java.net.URI
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/** HLS (RFC 8216) playlist model and parser: master playlists, media playlists, AES-128 keys, fMP4 init maps. */
object Hls {
    data class Variant(val url: String, val bandwidth: Long, val width: Int, val height: Int, val codecs: String?) {
        val label: String get() = if (height > 0) "${height}p" else if (bandwidth > 0) "${bandwidth / 1000} kbps" else "auto"
    }

    data class Key(val method: String, val uri: String?, val iv: ByteArray?) {
        val isAes128 get() = method.equals("AES-128", true)
        val isNone get() = method.equals("NONE", true)
    }

    data class ByteRange(val length: Long, val offset: Long)

    data class Segment(val url: String, val duration: Double, val sequence: Long, val key: Key?, val range: ByteRange? = null)

    data class Media(
        val segments: List<Segment>,
        val initUrl: String?,
        val initRange: ByteRange?,
        val initKey: Key?,
        val targetDuration: Double,
        val endList: Boolean,
    ) {
        val duration get() = segments.sumOf { it.duration }
        val isFmp4 get() = initUrl != null
    }

    sealed interface Playlist
    data class Master(val variants: List<Variant>) : Playlist {
        fun best(): Variant? = variants.maxWithOrNull(compareBy<Variant>({ it.height }, { it.bandwidth }))
    }
    data class MediaPl(val media: Media) : Playlist

    fun resolve(base: String, ref: String): String =
        runCatching { URI(base).resolve(URI(ref.replace(" ", "%20"))).toString() }.getOrElse { ref }

    /** Attribute list parser: KEY=VALUE,KEY="quoted, value". */
    fun attrs(s: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        var i = 0
        while (i < s.length) {
            val eq = s.indexOf('=', i)
            if (eq < 0) break
            val key = s.substring(i, eq).trim().trimStart(',')
            var j = eq + 1
            val value: String
            if (j < s.length && s[j] == '"') {
                val end = s.indexOf('"', j + 1).let { if (it < 0) s.length else it }
                value = s.substring(j + 1, end)
                j = end + 1
            } else {
                val end = s.indexOf(',', j).let { if (it < 0) s.length else it }
                value = s.substring(j, end).trim()
                j = end
            }
            out[key.uppercase()] = value
            i = if (j < s.length && s[j] == ',') j + 1 else j
        }
        return out
    }

    fun parseIv(hex: String?): ByteArray? {
        if (hex.isNullOrBlank()) return null
        val h = hex.removePrefix("0x").removePrefix("0X")
        if (h.length % 2 != 0) return null
        val raw = ByteArray(h.length / 2) { h.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        return if (raw.size >= 16) raw.copyOfRange(raw.size - 16, raw.size) else ByteArray(16 - raw.size) + raw
    }

    private fun parseRange(v: String, prevEnd: Long): ByteRange {
        val len = v.substringBefore('@').trim().toLong()
        val off = if (v.contains('@')) v.substringAfter('@').trim().toLong() else prevEnd
        return ByteRange(len, off)
    }

    fun parse(text: String, baseUrl: String): Playlist {
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        require(lines.firstOrNull()?.startsWith("#EXTM3U") == true) { "Not an M3U8 playlist" }
        if (lines.any { it.startsWith("#EXT-X-STREAM-INF") }) {
            val vs = ArrayList<Variant>()
            var pending: Map<String, String>? = null
            for (l in lines) {
                when {
                    l.startsWith("#EXT-X-STREAM-INF:") -> pending = attrs(l.substringAfter(':'))
                    l.startsWith("#") -> Unit
                    pending != null -> {
                        val a = pending!!
                        val res = a["RESOLUTION"]?.split('x', 'X')
                        vs += Variant(
                            url = resolve(baseUrl, l),
                            bandwidth = a["BANDWIDTH"]?.toLongOrNull() ?: a["AVERAGE-BANDWIDTH"]?.toLongOrNull() ?: 0,
                            width = res?.getOrNull(0)?.toIntOrNull() ?: 0,
                            height = res?.getOrNull(1)?.toIntOrNull() ?: 0,
                            codecs = a["CODECS"],
                        )
                        pending = null
                    }
                }
            }
            return Master(vs)
        }
        var seq = 0L
        var target = 0.0
        var dur = 0.0
        var key: Key? = null
        var range: ByteRange? = null
        var prevEnd = 0L
        var initUrl: String? = null
        var initRange: ByteRange? = null
        var initKey: Key? = null
        var end = false
        val segs = ArrayList<Segment>()
        for (l in lines) {
            when {
                l.startsWith("#EXT-X-MEDIA-SEQUENCE:") -> seq = l.substringAfter(':').trim().toLongOrNull() ?: 0
                l.startsWith("#EXT-X-TARGETDURATION:") -> target = l.substringAfter(':').trim().toDoubleOrNull() ?: 0.0
                l.startsWith("#EXTINF:") -> dur = l.substringAfter(':').substringBefore(',').trim().toDoubleOrNull() ?: 0.0
                l.startsWith("#EXT-X-KEY:") -> {
                    val a = attrs(l.substringAfter(':'))
                    val m = a["METHOD"] ?: "NONE"
                    key = if (m.equals("NONE", true)) null else Key(m, a["URI"]?.let { resolve(baseUrl, it) }, parseIv(a["IV"]))
                }
                l.startsWith("#EXT-X-MAP:") -> {
                    val a = attrs(l.substringAfter(':'))
                    initUrl = a["URI"]?.let { resolve(baseUrl, it) }
                    initRange = a["BYTERANGE"]?.let { parseRange(it, 0) }
                    initKey = key
                }
                l.startsWith("#EXT-X-BYTERANGE:") -> range = parseRange(l.substringAfter(':'), prevEnd)
                l.startsWith("#EXT-X-ENDLIST") -> end = true
                l.startsWith("#") -> Unit
                else -> {
                    segs += Segment(resolve(baseUrl, l), dur, seq, key, range)
                    range?.let { prevEnd = it.offset + it.length }
                    range = null
                    seq++
                    dur = 0.0
                }
            }
        }
        return MediaPl(Media(segs, initUrl, initRange, initKey, target, end))
    }

    /** IV for a segment: the explicit IV, else the media sequence number as a 128-bit big-endian integer. */
    fun ivFor(key: Key, sequence: Long): ByteArray =
        key.iv ?: ByteArray(16).also { b -> for (i in 0 until 8) b[15 - i] = (sequence ushr (8 * i)).toByte() }

    fun decryptAes128(data: ByteArray, key: ByteArray, iv: ByteArray): ByteArray {
        require(key.size == 16) { "AES-128 key must be 16 bytes, got ${key.size}" }
        val c = Cipher.getInstance("AES/CBC/PKCS5Padding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        return c.doFinal(data)
    }

    fun encryptAes128(data: ByteArray, key: ByteArray, iv: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/CBC/PKCS5Padding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        return c.doFinal(data)
    }
}

package app.nova.downloader.browser

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import java.text.Normalizer
import kotlin.math.abs

/**
 * Spotify links (foss flavor only). Spotify audio is DRM-protected and is never downloaded. Nova
 * reads the PUBLIC metadata of the track/album/playlist (embed page, no login), finds the same
 * recording on YouTube Music through yt-dlp, downloads that audio and tags it with Spotify's
 * title/artist/album/cover — the approach spotDL uses. Pure parsing + matching, unit tested.
 */
object Spotify {
    enum class Type { TRACK, ALBUM, PLAYLIST }

    data class Ref(val type: Type, val id: String) {
        val openUrl: String get() = "https://open.spotify.com/${type.name.lowercase()}/$id"
        val embedUrl: String get() = "https://open.spotify.com/embed/${type.name.lowercase()}/$id"
    }

    data class Track(
        val id: String?,
        val title: String,
        val artists: List<String>,
        val album: String? = null,
        val durationMs: Long = 0,
        val cover: String? = null,
    ) {
        val artist: String get() = artists.joinToString(", ")
        val durationSec: Long get() = durationMs / 1000
    }

    data class Collection(val ref: Ref, val name: String, val owner: String?, val cover: String?, val tracks: List<Track>)

    /** A search hit from yt-dlp (`--flat-playlist -J` on a YouTube Music / YouTube search). */
    data class Candidate(val id: String, val title: String, val uploader: String?, val durationSec: Long, val url: String)

    private val json = Json { isLenient = true; ignoreUnknownKeys = true }
    private val ID = "[A-Za-z0-9]{22}"
    private val urlRe = Regex("""^https?://(?:open|play)\.spotify\.com/(?:intl-[a-z]{2}(?:-[a-z]{2})?/)?(?:embed/)?(track|album|playlist)/($ID)""", RegexOption.IGNORE_CASE)
    private val uriRe = Regex("""^spotify:(track|album|playlist):($ID)$""", RegexOption.IGNORE_CASE)

    fun parse(url: String): Ref? {
        val u = url.trim()
        val m = urlRe.find(u) ?: uriRe.find(u) ?: return null
        return Ref(Type.valueOf(m.groupValues[1].uppercase()), m.groupValues[2])
    }

    /** spotify.link / spoti.fi short links: resolved by following the redirect first. */
    fun isShortLink(url: String): Boolean {
        val h = LinkResolver.host(url)
        return h == "spotify.link" || h == "spoti.fi" || h.endsWith(".app.link") && url.contains("spotify", true)
    }

    fun isSpotify(url: String): Boolean = parse(url) != null || isShortLink(url)

    // ------------------------------------------------------------------ metadata

    private fun JsonObject.str(k: String): String? = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull?.takeIf { it.isNotBlank() }
    private fun JsonObject.obj(k: String): JsonObject? = this[k] as? JsonObject
    private fun JsonObject.arr(k: String): JsonArray? = this[k] as? JsonArray
    private fun JsonObject.num(k: String): Double? = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.doubleOrNull

    private fun idFromUri(uri: String?): String? = uri?.substringAfterLast(':')?.takeIf { it.length == 22 }

    /** Largest image of an entity (visualIdentity.image[] or coverArt.sources[]). */
    private fun cover(e: JsonObject): String? {
        val imgs = e.obj("visualIdentity")?.arr("image") ?: e.obj("coverArt")?.arr("sources") ?: e.arr("images")
        return imgs?.mapNotNull { it as? JsonObject }
            ?.maxByOrNull { (it.num("maxWidth") ?: it.num("width") ?: 0.0) }
            ?.str("url")
    }

    /** `open.spotify.com/embed/<type>/<id>` page → its `__NEXT_DATA__` entity. */
    fun parseEmbed(html: String, ref: Ref): Collection? = runCatching {
        val m = Regex("""<script id="__NEXT_DATA__" type="application/json">(.*?)</script>""", RegexOption.DOT_MATCHES_ALL).find(html) ?: return null
        val root = json.parseToJsonElement(m.groupValues[1]).jsonObject
        val e = root.obj("props")?.obj("pageProps")?.obj("state")?.obj("data")?.obj("entity") ?: return null
        val name = e.str("name") ?: e.str("title") ?: return null
        val cover = cover(e)
        when (ref.type) {
            Type.TRACK -> {
                val artists = e.arr("artists")?.mapNotNull { (it as? JsonObject)?.str("name") }.orEmpty()
                    .ifEmpty { listOfNotNull(e.str("subtitle")) }
                val t = Track(e.str("id") ?: ref.id, name, artists, null, e.num("duration")?.toLong() ?: 0, cover)
                Collection(ref, name, t.artist, cover, listOf(t))
            }
            Type.ALBUM, Type.PLAYLIST -> {
                val tracks = e.arr("trackList")?.mapNotNull { it as? JsonObject }?.filter { (it.str("entityType") ?: "track") == "track" }?.mapNotNull { t ->
                    val title = t.str("title") ?: return@mapNotNull null
                    val artists = t.str("subtitle")?.split(',')?.map { it.trim().replace('\u00a0', ' ') }?.filter { it.isNotEmpty() }.orEmpty()
                    Track(idFromUri(t.str("uri")), title, artists, if (ref.type == Type.ALBUM) name else null, t.num("duration")?.toLong() ?: 0, if (ref.type == Type.ALBUM) cover else null)
                }.orEmpty()
                if (tracks.isEmpty()) return null
                Collection(ref, name, e.str("subtitle") ?: e.obj("authors")?.str("name"), cover, tracks)
            }
        }
    }.getOrNull()

    /** og:description of a track page ("Artist · Album · Song · 1987") → album name. */
    fun albumFromTrackPage(html: String): String? {
        val desc = Regex("""<meta[^>]+property="og:description"[^>]+content="([^"]*)"""", RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1) ?: return null
        val parts = desc.split(" · ").map { it.trim() }
        // Artist · Album · Song · Year
        return parts.getOrNull(1)?.takeIf { parts.size >= 3 && it.isNotBlank() }?.let { unescapeHtml(it) }
    }

    /** og:image of a track page: the album cover when the embed of a playlist did not carry one. */
    fun coverFromTrackPage(html: String): String? =
        Regex("""<meta[^>]+property="og:image"[^>]+content="([^"]+)"""", RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1)

    private fun unescapeHtml(s: String) = s.replace("&amp;", "&").replace("&#x27;", "'").replace("&#39;", "'").replace("&quot;", "\"").replace("&lt;", "<").replace("&gt;", ">")

    // ------------------------------------------------------------------ YouTube Music matching

    /** YouTube Music "Songs" search (yt-dlp YoutubeMusicSearchURL), then plain YouTube as fallback. */
    fun musicSearchUrl(t: Track): String = "https://music.youtube.com/search?q=" + java.net.URLEncoder.encode(query(t), "UTF-8") + "#songs"
    fun youtubeSearch(t: Track, n: Int = 6): String = "ytsearch$n:" + query(t) + " audio"
    fun query(t: Track): String = (t.artists.firstOrNull()?.let { "$it - " } ?: "") + t.title

    fun parseSearch(body: String): List<Candidate> = runCatching {
        val start = body.indexOf('{')
        if (start < 0) return emptyList()
        val root = json.parseToJsonElement(body.substring(start)).jsonObject
        root.arr("entries").orEmpty().mapNotNull { it as? JsonObject }.mapNotNull { o ->
            val id = o.str("id") ?: return@mapNotNull null
            val title = o.str("title") ?: return@mapNotNull null
            val url = o.str("url")?.takeIf { it.startsWith("http") } ?: "https://music.youtube.com/watch?v=$id"
            Candidate(id, title, o.str("channel") ?: o.str("uploader") ?: o.str("artist"), o.num("duration")?.toLong() ?: 0, url)
        }
    }.getOrDefault(emptyList())

    private val junkWords = listOf("live", "cover", "remix", "karaoke", "instrumental", "8d", "slowed", "sped up", "nightcore", "reverb", "acapella", "lyrics video", "reaction", "1 hour", "bass boosted")

    fun normalize(s: String): String = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "")
        .replace(Regex("""\((?:official|lyric|lyrics|audio|video|hd|hq|4k|visualizer|music video)[^)]*\)|\[(?:official|lyric|lyrics|audio|video|hd|hq|4k|visualizer|music video)[^]]*]"""), " ")
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

    private fun tokens(s: String): Set<String> = normalize(s).split(' ').filter { it.isNotBlank() && it !in setOf("the", "a", "feat", "ft", "official", "video", "audio", "lyrics", "topic") }.toSet()

    /** Share of the Spotify title's words found in the candidate's title. */
    fun titleOverlap(t: Track, c: Candidate): Double {
        val title = tokens(t.title)
        val cand = tokens(c.title)
        return if (title.isEmpty()) 0.0 else title.count { it in cand }.toDouble() / title.size
    }

    /** 0..1, higher is a better match. Duration dominates (it tells versions apart), then title and artist. */
    fun score(t: Track, c: Candidate): Double {
        val title = tokens(t.title)
        val cand = tokens(c.title)
        val titleScore = if (title.isEmpty()) 0.0 else title.count { it in cand }.toDouble() / title.size
        val artistTokens = t.artists.flatMap { tokens(it) }.toSet()
        val where = cand + tokens(c.uploader.orEmpty())
        val artistScore = if (artistTokens.isEmpty()) 0.5 else artistTokens.count { it in where }.toDouble() / artistTokens.size
        val durScore = when {
            t.durationSec <= 0 || c.durationSec <= 0 -> 0.4
            else -> (1.0 - abs(t.durationSec - c.durationSec) / 20.0).coerceIn(0.0, 1.0)
        }
        var s = 0.45 * durScore + 0.35 * titleScore + 0.20 * artistScore
        val tn = normalize(t.title)
        val cn = normalize(c.title)
        junkWords.forEach { w -> if (Regex("\\b$w\\b").containsMatchIn(cn) && !Regex("\\b$w\\b").containsMatchIn(tn)) s -= 0.25 }
        if (c.uploader?.endsWith(" - Topic") == true) s += 0.08
        return s.coerceIn(0.0, 1.0)
    }

    /** Best candidate, or null when nothing is close enough (wrong song is worse than no song). */
    fun best(t: Track, candidates: List<Candidate>): Candidate? {
        // A same-length song by the same artist is still the wrong song: most title words must match.
        val scored = candidates.filter { titleOverlap(t, it) >= 0.5 }.map { it to score(t, it) }.sortedByDescending { it.second }
        val top = scored.firstOrNull() ?: return null
        val dOk = t.durationSec <= 0 || top.first.durationSec <= 0 || abs(t.durationSec - top.first.durationSec) <= 30
        return top.first.takeIf { top.second >= 0.5 && dOk }
    }

    fun fileName(t: Track, ext: String): String = "${t.artist.ifBlank { "Unknown" }} - ${t.title}".take(120) + ".$ext"

    /** ffmpeg arguments that copy the audio and write tags + embedded cover. */
    fun tagArgs(input: String, cover: String?, output: String, t: Track, ext: String, source: String?): List<String> {
        val a = arrayListOf("-y", "-hide_banner", "-loglevel", "error", "-i", input)
        if (cover != null) a += listOf("-i", cover, "-map", "0:a", "-map", "1:v", "-disposition:v:0", "attached_pic")
        else a += listOf("-map", "0:a")
        a += listOf("-c", "copy", "-map_metadata", "-1")
        a += listOf("-metadata", "title=${t.title}", "-metadata", "artist=${t.artist}")
        t.artists.firstOrNull()?.let { a += listOf("-metadata", "album_artist=$it") }
        t.album?.let { a += listOf("-metadata", "album=$it") }
        source?.let { a += listOf("-metadata", "comment=Audio: $it (matched from Spotify metadata)") }
        if (ext == "mp3") {
            a += listOf("-id3v2_version", "3", "-write_id3v1", "1")
            if (cover != null) a += listOf("-metadata:s:v", "title=Album cover", "-metadata:s:v", "comment=Cover (front)")
        }
        a += output
        return a
    }

    // ------------------------------------------------------------------ ID3v2.3 (MP3 fallback when ffmpeg tagging fails)

    /** A complete ID3v2.3 tag: TIT2/TPE1/TALB/TPE2/COMM and an APIC front cover. */
    fun id3v23(t: Track, cover: ByteArray?, coverMime: String = "image/jpeg", comment: String? = null): ByteArray {
        val frames = java.io.ByteArrayOutputStream()
        fun frame(id: String, body: ByteArray) {
            frames.write(id.toByteArray(Charsets.ISO_8859_1))
            val n = body.size
            frames.write(byteArrayOf((n ushr 24).toByte(), (n ushr 16).toByte(), (n ushr 8).toByte(), n.toByte()))
            frames.write(byteArrayOf(0, 0))
            frames.write(body)
        }
        // encoding 1 = UTF-16 with BOM
        fun text(s: String): ByteArray = byteArrayOf(1) + s.toByteArray(Charsets.UTF_16) + byteArrayOf(0, 0)
        frame("TIT2", text(t.title))
        if (t.artist.isNotBlank()) frame("TPE1", text(t.artist))
        t.artists.firstOrNull()?.let { frame("TPE2", text(it)) }
        t.album?.let { frame("TALB", text(it)) }
        comment?.let { frame("COMM", byteArrayOf(1) + "eng".toByteArray() + byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 0, 0) + it.toByteArray(Charsets.UTF_16) + byteArrayOf(0, 0)) }
        if (cover != null && cover.isNotEmpty()) {
            frame("APIC", byteArrayOf(0) + coverMime.toByteArray(Charsets.ISO_8859_1) + byteArrayOf(0, 3, 0) + cover)
        }
        val body = frames.toByteArray()
        val n = body.size
        val size = byteArrayOf(((n ushr 21) and 0x7F).toByte(), ((n ushr 14) and 0x7F).toByte(), ((n ushr 7) and 0x7F).toByte(), (n and 0x7F).toByte())
        return "ID3".toByteArray() + byteArrayOf(3, 0, 0) + size + body
    }

    /** Length of an ID3v2 tag at the start of [head] (0 when there is none). */
    fun id3Length(head: ByteArray): Int {
        if (head.size < 10 || head[0] != 'I'.code.toByte() || head[1] != 'D'.code.toByte() || head[2] != '3'.code.toByte()) return 0
        val s = ((head[6].toInt() and 0x7F) shl 21) or ((head[7].toInt() and 0x7F) shl 14) or ((head[8].toInt() and 0x7F) shl 7) or (head[9].toInt() and 0x7F)
        val footer = if (head[5].toInt() and 0x10 != 0) 10 else 0
        return 10 + s + footer
    }
}

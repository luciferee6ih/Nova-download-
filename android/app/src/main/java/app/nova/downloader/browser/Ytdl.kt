package app.nova.downloader.browser

import app.nova.downloader.download.MediaKind
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull

/**
 * One thing the owner can pick in the format sheet. [format] is a yt-dlp `-f` selector;
 * [directUrl] is set instead when the choice is a plain file Nova's own engine can fetch
 * (NewPipe fast path for YouTube).
 */
data class FormatChoice(
    val id: String,
    val kind: MediaKind,
    val label: String,
    val ext: String,
    val sizeBytes: Long = -1,
    val height: Int = 0,
    val note: String? = null,
    val format: String? = null,
    /** "mp3" / "m4a": extract + convert the audio with the bundled ffmpeg. */
    val audioConvert: String? = null,
    val directUrl: String? = null,
    val mime: String? = null,
    val best: Boolean = false,
)

data class YtdlEntry(val url: String, val title: String?, val durationSec: Long)

data class YtdlInfo(
    val title: String,
    val pageUrl: String,
    val thumb: String?,
    val durationSec: Long,
    val uploader: String?,
    val extractor: String?,
    val choices: List<FormatChoice>,
    val entries: List<YtdlEntry> = emptyList(),
) {
    val isPlaylist: Boolean get() = entries.isNotEmpty()
}

/** What a running yt-dlp process reported on one output line. */
data class YtdlProgress(val fraction: Float, val downloaded: Long, val total: Long, val speed: Long, val etaSec: Long)

/** Why yt-dlp could not handle a link, mapped to a message the owner understands. */
enum class YtdlError { LOGIN, PRIVATE, GEO, UNSUPPORTED, NO_MEDIA, NETWORK, DRM, NO_MATCH, NOT_READY, OTHER;
    /** Errors that will not go away by retrying the same request. */
    val permanent: Boolean get() = this != NETWORK && this != OTHER
}

/** Thrown by the yt-dlp backend; the engine stores [message] (already localized) on the task. */
class ExternalFailure(val kind: YtdlError, message: String) : Exception(message)

/**
 * Pure helpers around yt-dlp's JSON and console output. No Android, no process: unit tested on the
 * JVM. The foss flavor's backend runs the actual yt-dlp process and feeds its output here.
 */
object Ytdl {
    private val json = Json { isLenient = true; ignoreUnknownKeys = true }

    /** `--progress-template` the backend passes, so progress lines are machine-readable. */
    const val PROGRESS_TEMPLATE = "download:NOVA %(progress.downloaded_bytes)s %(progress.total_bytes)s %(progress.total_bytes_estimate)s %(progress.speed)s %(progress.eta)s"

    private fun JsonObject.str(k: String): String? = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull?.takeIf { it.isNotBlank() && it != "none" }
    private fun JsonObject.num(k: String): Double? = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.doubleOrNull
    private fun JsonObject.long(k: String): Long? = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.let { it.longOrNull ?: it.doubleOrNull?.toLong() }

    // ------------------------------------------------------------------ info JSON → choices

    fun parseInfo(body: String): YtdlInfo? = runCatching {
        // yt-dlp can print warnings before the JSON on stdout in rare cases; find the object.
        val start = body.indexOf('{')
        if (start < 0) return null
        val root = json.parseToJsonElement(body.substring(start)).jsonObject
        val title = root.str("title") ?: root.str("fulltitle") ?: root.str("id") ?: "Media"
        val page = root.str("webpage_url") ?: root.str("original_url") ?: root.str("url") ?: ""
        val thumb = root.str("thumbnail") ?: (root["thumbnails"] as? JsonArray)?.lastOrNull()?.let { (it as? JsonObject)?.str("url") }
        val duration = root.num("duration")?.toLong() ?: 0
        val uploader = root.str("uploader") ?: root.str("channel") ?: root.str("artist")
        val extractor = root.str("extractor_key") ?: root.str("extractor")
        val type = root.str("_type")
        if (type == "playlist" || type == "multi_video") {
            val entries = (root["entries"] as? JsonArray).orEmpty().mapNotNull { e ->
                val o = e as? JsonObject ?: return@mapNotNull null
                val u = o.str("webpage_url") ?: o.str("url") ?: return@mapNotNull null
                val full = if (u.startsWith("http")) u else if (o.str("ie_key") == "Youtube") "https://www.youtube.com/watch?v=$u" else return@mapNotNull null
                YtdlEntry(full, o.str("title"), o.num("duration")?.toLong() ?: 0)
            }
            if (entries.isEmpty()) return null
            return YtdlInfo(title, page, thumb, duration, uploader, extractor, playlistChoices(), entries)
        }
        val formats = (root["formats"] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
        val choices = if (formats.isNotEmpty()) choices(formats, duration) else singleChoice(root)
        if (choices.isEmpty()) return null
        YtdlInfo(title, page, thumb, duration, uploader, extractor, choices)
    }.getOrNull()

    private fun singleChoice(root: JsonObject): List<FormatChoice> {
        // Extractors that return one file without a formats list (direct url on the root).
        root.str("url") ?: return emptyList()
        val ext = root.str("ext") ?: "mp4"
        val audioOnly = root.str("vcodec") == null && root.str("acodec") != null || ext in AUDIO_EXTS
        val h = root.long("height")?.toInt() ?: 0
        val kind = if (audioOnly) MediaKind.AUDIO else MediaKind.VIDEO
        val label = if (kind == MediaKind.AUDIO) "Audio · ${ext.uppercase()}" else (if (h > 0) "${h}p · " else "") + ext.uppercase()
        val out = mutableListOf(FormatChoice("best", kind, label, ext, root.long("filesize") ?: root.long("filesize_approx") ?: -1, h, format = "best", best = true))
        if (kind == MediaKind.VIDEO) out += audioChoices(-1)
        return out
    }

    private val AUDIO_EXTS = setOf("m4a", "mp3", "opus", "ogg", "aac", "flac", "wav", "weba")

    private fun isVideo(f: JsonObject): Boolean {
        if (f.str("vcodec") != null) return true
        if (f["vcodec"] != null) return false   // explicit "none"
        // Some extractors leave the codecs unset: dimensions, a video container or HLS give it away.
        val ext = f.str("ext").orEmpty()
        return f.str("acodec") == null && ((f.long("height") ?: 0L) > 0L || ext in VIDEO_EXTS || f.str("protocol").orEmpty().startsWith("m3u8"))
    }

    private val VIDEO_EXTS = setOf("mp4", "webm", "mov", "mkv", "m4v", "flv", "3gp")

    private fun isAudioOnly(f: JsonObject): Boolean = f.str("vcodec") == null && (f.str("acodec") != null || (f.str("ext") in AUDIO_EXTS && (f.long("height") ?: 0L) == 0L))

    /** Explicit audio codec, or no codec info at all (assume a muxed file). */
    private fun hasAudio(f: JsonObject): Boolean = f.str("acodec") != null || f["acodec"] == null

    private fun sizeOf(f: JsonObject, duration: Long): Long =
        f.long("filesize") ?: f.long("filesize_approx") ?: f.num("tbr")?.takeIf { duration > 0 }?.let { (it * 1000 / 8 * duration).toLong() } ?: -1

    /** Every distinct video height (best rendition for each), then audio-only options. */
    fun choices(formats: List<JsonObject>, duration: Long): List<FormatChoice> {
        val usable = formats.filter { f ->
            val proto = f.str("protocol").orEmpty()
            val note = f.str("format_note").orEmpty().lowercase()
            // storyboards / thumbnails / DRM'd formats are useless as downloads
            f.str("ext") != "mhtml" && !note.contains("storyboard") && f["has_drm"]?.let { (it as? JsonPrimitive)?.booleanOrNull } != true && !proto.startsWith("mhtml")
        }
        val bestAudio = usable.filter { isAudioOnly(it) }.maxWithOrNull(compareBy<JsonObject>({ if (it.str("ext") == "m4a") 1 else 0 }, { it.num("abr") ?: it.num("tbr") ?: 0.0 }))
        val audioSize = bestAudio?.let { sizeOf(it, duration) } ?: -1
        val videos = usable.filter { isVideo(it) }
        val byHeight = videos.groupBy { (it.long("height") ?: 0).toInt() }
        val out = ArrayList<FormatChoice>()
        byHeight.keys.sortedDescending().forEach { h ->
            val group = byHeight.getValue(h)
            // Prefer: already has audio, then H.264/MP4 (plays everywhere), then bitrate.
            val f = group.maxWithOrNull(compareBy<JsonObject>(
                { if (hasAudio(it)) 1 else 0 },
                { val v = it.str("vcodec").orEmpty(); if (v.startsWith("avc") || v.startsWith("h264")) 2 else if (it.str("ext") == "mp4") 1 else 0 },
                { it.num("tbr") ?: 0.0 },
            )) ?: return@forEach
            val id = f.str("format_id") ?: return@forEach
            val muxed = hasAudio(f) || bestAudio == null
            val ext = if (muxed) (f.str("ext") ?: "mp4") else "mp4"
            val fps = f.num("fps")?.toInt() ?: 0
            val size = sizeOf(f, duration).let { s -> if (!muxed && s > 0 && audioSize > 0) s + audioSize else s }
            val heightLabel = if (h > 0) "${h}p" + (if (fps > 30) fps.toString() else "") else (f.str("format_note") ?: f.str("resolution") ?: "Video")
            val spec = if (muxed) id else "$id+bestaudio[ext=m4a]/$id+bestaudio/$id"
            out += FormatChoice(
                id = "v$h-$id", kind = MediaKind.VIDEO, label = "$heightLabel · ${ext.uppercase()}", ext = ext, sizeBytes = size, height = h,
                note = f.str("vcodec")?.substringBefore('.')?.let { codecName(it) }, format = spec,
            )
        }
        if (out.isNotEmpty()) out[0] = out[0].copy(best = true)
        if (bestAudio != null) {
            val ext = bestAudio.str("ext") ?: "m4a"
            val abr = (bestAudio.num("abr") ?: bestAudio.num("tbr"))?.toInt()
            out += FormatChoice("a-orig", MediaKind.AUDIO, "Audio · ${ext.uppercase()}" + (abr?.let { " · ${it}k" } ?: ""), ext, audioSize,
                format = "bestaudio[ext=m4a]/bestaudio", best = out.isEmpty())
            out += audioChoices(audioSize).filter { it.audioConvert != ext }
        } else if (out.isNotEmpty()) {
            out += audioChoices(-1)
        }
        return out
    }

    private fun audioChoices(size: Long) = listOf(
        FormatChoice("a-m4a", MediaKind.AUDIO, "Audio · M4A", "m4a", size, format = "bestaudio[ext=m4a]/bestaudio/best", audioConvert = "m4a"),
        FormatChoice("a-mp3", MediaKind.AUDIO, "Audio · MP3 320k", "mp3", size, format = "bestaudio/best", audioConvert = "mp3"),
    )

    /** Choices offered for a whole playlist: the same rule applied to every entry. */
    fun playlistChoices(): List<FormatChoice> = listOf(
        FormatChoice("p-best", MediaKind.VIDEO, "Best · MP4", "mp4", format = "bv*[ext=mp4]+ba[ext=m4a]/bv*+ba/b", best = true),
        FormatChoice("p-720", MediaKind.VIDEO, "720p · MP4", "mp4", height = 720, format = "bv*[height<=720][ext=mp4]+ba[ext=m4a]/bv*[height<=720]+ba/b[height<=720]/b"),
        FormatChoice("p-480", MediaKind.VIDEO, "480p · MP4", "mp4", height = 480, format = "bv*[height<=480][ext=mp4]+ba[ext=m4a]/bv*[height<=480]+ba/b[height<=480]/b"),
    ) + audioChoices(-1)

    private fun codecName(v: String): String = when {
        v.startsWith("avc") || v.startsWith("h264") -> "H.264"
        v.startsWith("hev") || v.startsWith("hvc") || v.startsWith("h265") -> "H.265"
        v.startsWith("vp09") || v.startsWith("vp9") -> "VP9"
        v.startsWith("av01") -> "AV1"
        else -> v.uppercase()
    }

    // ------------------------------------------------------------------ yt-dlp command line

    /** Arguments (after the URL) for one download into [dir] with the chosen format. */
    fun downloadArgs(choice: FormatChoice, dir: String, cookiesFile: String?): List<String> {
        val a = ArrayList<String>()
        a += listOf("--no-playlist", "--no-mtime", "--newline", "--progress-template", PROGRESS_TEMPLATE)
        a += listOf("-o", "$dir/out.%(ext)s")
        a += listOf("-f", choice.format ?: "bv*+ba/b")
        if (choice.audioConvert != null) {
            a += listOf("-x", "--audio-format", choice.audioConvert, "--audio-quality", "0", "--embed-metadata")
        } else if (choice.kind == MediaKind.VIDEO) {
            // Separate video + audio streams are merged by the bundled ffmpeg into one playable file.
            a += listOf("--merge-output-format", "mp4/mkv")
        }
        if (cookiesFile != null) a += listOf("--cookies", cookiesFile)
        return a
    }

    /** Netscape cookies.txt for the browser session's cookies on [host]. */
    fun netscapeCookies(host: String, cookieHeader: String?, nowSec: Long): String? {
        if (cookieHeader.isNullOrBlank() || host.isBlank()) return null
        val domain = "." + host.removePrefix("www.").removePrefix(".")
        val expiry = nowSec + 365L * 24 * 3600
        val lines = cookieHeader.split(';').mapNotNull { part ->
            val p = part.trim()
            val i = p.indexOf('=')
            if (i <= 0) null else "$domain\tTRUE\t/\tTRUE\t$expiry\t${p.substring(0, i).trim()}\t${p.substring(i + 1).trim()}"
        }
        if (lines.isEmpty()) return null
        return "# Netscape HTTP Cookie File\n" + lines.joinToString("\n") + "\n"
    }

    // ------------------------------------------------------------------ progress

    private val defaultRe = Regex("""\[download]\s+([\d.]+)%\s+of\s+~?\s*([\d.]+)\s*([KMGT]?i?B)(?:\s+at\s+([\d.]+)\s*([KMGT]?i?B)/s)?(?:\s+ETA\s+(\d+):(\d+)(?::(\d+))?)?""")

    fun parseProgress(line: String): YtdlProgress? {
        val l = line.trim()
        if (l.startsWith("NOVA ")) {
            val p = l.removePrefix("NOVA ").split(' ')
            if (p.size < 5) return null
            fun n(s: String) = s.toDoubleOrNull()
            val done = n(p[0])?.toLong() ?: return null
            val total = (n(p[1]) ?: n(p[2]))?.toLong() ?: -1
            val speed = n(p[3])?.toLong() ?: 0
            val eta = n(p[4])?.toLong() ?: -1
            val f = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else -1f
            return YtdlProgress(f, done, total, speed, eta)
        }
        val m = defaultRe.find(l) ?: return null
        val pct = m.groupValues[1].toFloatOrNull() ?: return null
        val total = sizeToBytes(m.groupValues[2], m.groupValues[3])
        val speed = if (m.groupValues[4].isNotEmpty()) sizeToBytes(m.groupValues[4], m.groupValues[5]) else 0
        val eta = if (m.groupValues[6].isEmpty()) -1 else {
            val g = m.groupValues
            if (g[8].isNotEmpty()) g[6].toLong() * 3600 + g[7].toLong() * 60 + g[8].toLong() else g[6].toLong() * 60 + g[7].toLong()
        }
        return YtdlProgress(pct / 100f, (total * pct / 100).toLong(), total, speed, eta)
    }

    fun sizeToBytes(num: String, unit: String): Long {
        val n = num.toDoubleOrNull() ?: return -1
        val mul = when (unit.uppercase()) {
            "B" -> 1.0
            "KIB" -> 1024.0; "KB" -> 1000.0
            "MIB" -> 1024.0 * 1024; "MB" -> 1e6
            "GIB" -> 1024.0 * 1024 * 1024; "GB" -> 1e9
            "TIB" -> 1024.0 * 1024 * 1024 * 1024; "TB" -> 1e12
            else -> 1.0
        }
        return (n * mul).toLong()
    }

    // ------------------------------------------------------------------ errors

    fun classifyError(stderr: String?): YtdlError {
        val e = stderr.orEmpty().lowercase()
        return when {
            e.isBlank() -> YtdlError.OTHER
            e.contains("drm") -> YtdlError.DRM
            e.contains("private video") || e.contains("this video is private") || e.contains("private account") ||
                e.contains("is private") || e.contains("content isn't available") && e.contains("private") -> YtdlError.PRIVATE
            e.contains("sign in") || e.contains("login") || e.contains("log in") || e.contains("logged-in") ||
                e.contains("cookies") && (e.contains("use --cookies") || e.contains("authentication")) || e.contains("age-restricted") ||
                e.contains("confirm your age") || e.contains("rate-limit reached or login required") -> YtdlError.LOGIN
            e.contains("geo") || e.contains("available in your country") || e.contains("not available from your location") ||
                e.contains("blocked it in your country") -> YtdlError.GEO
            e.contains("unsupported url") || e.contains("no suitable extractor") -> YtdlError.UNSUPPORTED
            e.contains("no video formats") || e.contains("no video could be found") || e.contains("there's no video") ||
                e.contains("requested format is not available") || e.contains("no media found") -> YtdlError.NO_MEDIA
            e.contains("unable to download webpage") || e.contains("timed out") || e.contains("connection") ||
                e.contains("network is unreachable") || e.contains("temporary failure in name resolution") || e.contains("http error 5") -> YtdlError.NETWORK
            else -> YtdlError.OTHER
        }
    }

    /** The last "ERROR: ..." line of yt-dlp's stderr, for the task's detail view. */
    fun lastError(stderr: String?): String? = stderr.orEmpty().lines().lastOrNull { it.startsWith("ERROR:") }?.removePrefix("ERROR:")?.trim()?.take(200)
}


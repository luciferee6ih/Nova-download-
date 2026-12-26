package app.nova.downloader.download

import kotlinx.serialization.Serializable

@Serializable
enum class DStatus { SCHEDULED, QUEUED, CONNECTING, RUNNING, PAUSED, DONE, FAILED;
    val isActive get() = this == QUEUED || this == CONNECTING || this == RUNNING
}

@Serializable
enum class MediaKind { VIDEO, AUDIO, IMAGE, OTHER }

/** A byte range [start, end] (inclusive) of which [done] bytes are already on disk. */
@Serializable
data class Seg(val start: Long, val end: Long, val done: Long = 0) {
    val length get() = end - start + 1
    val complete get() = done >= length
    /** First byte still missing. */
    val next get() = start + done
}

@Serializable
data class DTask(
    val id: String,
    val url: String,
    val fileName: String,
    val kind: MediaKind = MediaKind.OTHER,
    val isHls: Boolean = false,
    val isDash: Boolean = false,
    val mime: String? = null,
    val referer: String? = null,
    val userAgent: String? = null,
    val cookies: String? = null,
    val thumb: String? = null,
    val quality: String? = null,
    val total: Long = -1,
    val downloaded: Long = 0,
    val status: DStatus = DStatus.QUEUED,
    val error: String? = null,
    val resumable: Boolean = false,
    val etag: String? = null,
    val segments: List<Seg> = emptyList(),
    val connections: Int = 0,
    val hlsDone: Int = 0,
    val hlsTotal: Int = 0,
    val retries: Int = 0,
    val wifiOnly: Boolean = false,
    val toVault: Boolean = false,
    val scheduledAt: Long = 0,
    /** Extra request headers (auth tokens, custom Referer policies, ...). */
    val headers: Map<String, String> = emptyMap(),
    /** Alternative URLs for the same file; tried in order when one keeps failing. */
    val mirrors: List<String> = emptyList(),
    /** "user:password" for HTTP Basic/Digest-protected files. */
    val auth: String? = null,
    /** URL the server finally served after redirects; ranged requests go here. */
    val resolvedUrl: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val finishedAt: Long = 0,
    val outputUri: String? = null,
    /** True when stream segments were muxed into one ordinary video file. */
    val remuxed: Boolean = false,
    /** Null = Nova's own engine; "ytdlp" / "spotify" = run by the foss flavor's yt-dlp toolkit. */
    val backend: String? = null,
    /** yt-dlp `-f` selector picked in the format sheet. */
    val format: String? = null,
    /** Backend parameters (audio conversion, Spotify metadata, matched source note). */
    val extra: Map<String, String> = emptyMap(),
) {
    /** DASH tasks that fetch segments share the HLS working directory and progress fields. */
    val segmented: Boolean get() = isHls || isDash

    val progress: Float
        get() = when {
            status == DStatus.DONE -> 1f
            segmented && hlsTotal > 0 -> hlsDone.toFloat() / hlsTotal
            total > 0 -> (downloaded.toFloat() / total).coerceIn(0f, 1f)
            else -> -1f
        }
}

/** What a caller asks the engine to fetch. */
data class NewDownload(
    val url: String,
    val fileName: String? = null,
    val mime: String? = null,
    val referer: String? = null,
    val userAgent: String? = null,
    val cookies: String? = null,
    val thumb: String? = null,
    val quality: String? = null,
    val kind: MediaKind? = null,
    val isHls: Boolean? = null,
    val isDash: Boolean? = null,
    val wifiOnly: Boolean = false,
    val toVault: Boolean = false,
    val scheduledAt: Long = 0,
    val connections: Int = 0,
    val headers: Map<String, String> = emptyMap(),
    val mirrors: List<String> = emptyList(),
    val auth: String? = null,
    val backend: String? = null,
    val format: String? = null,
    val extra: Map<String, String> = emptyMap(),
)

fun kindFromMime(mime: String?, url: String): MediaKind {
    val m = mime?.lowercase().orEmpty()
    val u = url.substringBefore('?').substringBefore('#').lowercase()
    return when {
        m.startsWith("video/") || m.contains("mpegurl") || m.contains("dash+xml") || VIDEO_EXT.any { u.endsWith(it) } -> MediaKind.VIDEO
        m.startsWith("audio/") || AUDIO_EXT.any { u.endsWith(it) } -> MediaKind.AUDIO
        m.startsWith("image/") || IMAGE_EXT.any { u.endsWith(it) } -> MediaKind.IMAGE
        else -> MediaKind.OTHER
    }
}

fun isHlsUrl(url: String, mime: String?): Boolean {
    val m = mime?.lowercase().orEmpty()
    return m.contains("mpegurl") || url.substringBefore('?').substringBefore('#').lowercase().endsWith(".m3u8")
}

val VIDEO_EXT = listOf(".mp4", ".webm", ".mkv", ".mov", ".m4v", ".3gp", ".avi", ".flv", ".m3u8")
val AUDIO_EXT = listOf(".mp3", ".m4a", ".aac", ".ogg", ".oga", ".opus", ".wav", ".flac", ".weba")
val IMAGE_EXT = listOf(".jpg", ".jpeg", ".png", ".webp", ".gif", ".avif", ".bmp", ".svg")

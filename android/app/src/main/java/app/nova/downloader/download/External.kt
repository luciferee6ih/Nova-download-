package app.nova.downloader.download

import app.nova.downloader.browser.YtdlInfo
import java.io.File

/** Progress of a download that an external tool (yt-dlp) runs. */
data class ExtProgress(
    val fraction: Float,
    val downloaded: Long,
    val total: Long,
    val speed: Long,
    /** Shown on the task: e.g. which YouTube Music recording a Spotify track was matched to. */
    val note: String? = null,
)

/**
 * The yt-dlp + ffmpeg toolkit. Only the foss flavor implements it (see `foss/.../YtdlToolkit.kt`);
 * the play flavor's [app.nova.downloader.Flavor] returns null, so none of this runs there.
 */
interface MediaToolkit {
    /** Unpacks Python/ffmpeg on first run. Blocking; call off the main thread. */
    fun init(): Boolean
    val ready: Boolean

    /** yt-dlp `-J` for [url]; throws [app.nova.downloader.browser.ExternalFailure]. Blocking. */
    fun info(url: String, cookies: String?): YtdlInfo

    /** Public Spotify metadata (embed page + track page, no login) for a track/album/playlist link. Blocking. */
    fun spotify(url: String): app.nova.downloader.browser.Spotify.Collection

    /** Runs one queued task ([DTask.backend] = "ytdlp" | "spotify") into [dir]; returns the finished file. */
    suspend fun run(t: DTask, dir: File, progress: (ExtProgress) -> Unit): File

    /** Kills the process of a paused/removed task. */
    fun cancel(id: String)

    fun version(): String?
    /** yt-dlp self-update from its GitHub releases. Returns the new version, or null when already current. */
    fun update(): String?
    fun lastUpdateCheck(): Long
    var autoUpdate: Boolean
    /** "m4a" or "mp3" for Spotify downloads. */
    var spotifyFormat: String
}

object Backends {
    const val YTDLP = "ytdlp"
    const val SPOTIFY = "spotify"
}

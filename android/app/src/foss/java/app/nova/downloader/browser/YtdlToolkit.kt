package app.nova.downloader.browser

import android.content.Context
import android.util.Log
import app.nova.downloader.R
import app.nova.downloader.download.Backends
import app.nova.downloader.download.DTask
import app.nova.downloader.download.ExtProgress
import app.nova.downloader.download.MediaKind
import app.nova.downloader.download.MediaToolkit
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLException
import com.yausername.youtubedl_android.YoutubeDLRequest
import com.yausername.youtubedl_android.YoutubeDLResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * foss flavor only: yt-dlp (Python, via io.github.junkfood02.youtubedl-android) + the bundled
 * ffmpeg. Lists formats for any of yt-dlp's 1000+ sites, downloads the chosen one (merging separate
 * video/audio into one file), and implements the Spotify → YouTube Music matched-audio download.
 */
class YtdlToolkit private constructor(private val ctx: Context) : MediaToolkit {

    companion object {
        private const val TAG = "NovaYtdl"
        private const val WEEK = 7L * 24 * 3600 * 1000
        @Volatile private var inst: YtdlToolkit? = null
        fun get(ctx: Context): YtdlToolkit = inst ?: synchronized(this) { inst ?: YtdlToolkit(ctx.applicationContext).also { inst = it } }
        private const val UA_DESKTOP = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    }

    private val prefs = ctx.getSharedPreferences("nova_ytdl", Context.MODE_PRIVATE)
    private val http = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(25, TimeUnit.SECONDS)
        .callTimeout(40, TimeUnit.SECONDS).followRedirects(true).followSslRedirects(true).build()

    @Volatile private var ok = false
    override val ready: Boolean get() = ok

    @Synchronized
    override fun init(): Boolean {
        if (ok) return true
        return try {
            YoutubeDL.getInstance().init(ctx)
            FFmpeg.getInstance().init(ctx)
            ok = true
            // Weekly self-update, outside this lock so link resolving never waits on GitHub.
            if (autoUpdate && System.currentTimeMillis() - lastUpdateCheck() > WEEK) {
                Thread({ runCatching { update() }.onFailure { Log.w(TAG, "yt-dlp auto-update failed", it) } }, "nova-ytdl-update").start()
            }
            true
        } catch (e: Throwable) {
            Log.e(TAG, "yt-dlp init failed", e)
            false
        }
    }

    private fun ensure() {
        if (!init()) throw ExternalFailure(YtdlError.NOT_READY, msg(YtdlError.NOT_READY))
    }

    fun msg(k: YtdlError): String = ctx.getString(
        when (k) {
            YtdlError.LOGIN -> R.string.ytdl_err_login
            YtdlError.PRIVATE -> R.string.ytdl_err_private
            YtdlError.GEO -> R.string.ytdl_err_geo
            YtdlError.UNSUPPORTED -> R.string.ytdl_err_unsupported
            YtdlError.NO_MEDIA -> R.string.ytdl_err_no_media
            YtdlError.NETWORK -> R.string.ytdl_err_network
            YtdlError.DRM -> R.string.ytdl_err_drm
            YtdlError.NO_MATCH -> R.string.ytdl_err_no_match
            YtdlError.NOT_READY -> R.string.ytdl_err_not_ready
            YtdlError.OTHER -> R.string.ytdl_err_other
        },
    )

    private fun failure(stderr: String?): ExternalFailure {
        val k = Ytdl.classifyError(stderr)
        val detail = Ytdl.lastError(stderr)
        return ExternalFailure(k, if (k == YtdlError.OTHER && detail != null) msg(k) + " · " + detail else msg(k))
    }

    private fun exec(req: YoutubeDLRequest, pid: String? = null, cb: ((Float, Long, String) -> Unit)? = null): YoutubeDLResponse = try {
        YoutubeDL.getInstance().execute(req, pid, cb)
    } catch (e: YoutubeDL.CanceledException) {
        throw kotlinx.coroutines.CancellationException("cancelled")
    } catch (e: YoutubeDLException) {
        throw failure(e.message)
    }

    private fun cookiesFile(dir: File, url: String, cookies: String?): String? {
        val txt = Ytdl.netscapeCookies(LinkResolver.host(url), cookies, System.currentTimeMillis() / 1000) ?: return null
        return File(dir, "cookies.txt").apply { writeText(txt) }.absolutePath
    }

    // ------------------------------------------------------------------ info (format list)

    override fun info(url: String, cookies: String?): YtdlInfo {
        ensure()
        val tmp = File(ctx.cacheDir, "ytdl-info-${System.nanoTime()}").apply { mkdirs() }
        try {
            val req = YoutubeDLRequest(url)
                .addOption("-J").addOption("--flat-playlist").addOption("--no-playlist")
                .addOption("--no-warnings").addOption("--playlist-end", "300")
            cookiesFile(tmp, url, cookies)?.let { req.addOption("--cookies", it) }
            val out = exec(req).out
            return Ytdl.parseInfo(out) ?: throw ExternalFailure(YtdlError.NO_MEDIA, msg(YtdlError.NO_MEDIA))
        } finally {
            tmp.deleteRecursively()
        }
    }

    // ------------------------------------------------------------------ Spotify metadata

    private fun get(url: String, ua: String = UA_DESKTOP): String? = runCatching {
        http.newCall(Request.Builder().url(url).header("User-Agent", ua).header("Accept-Language", "en-US,en;q=0.9").build()).execute()
            .use { r -> if (r.isSuccessful) r.body?.string() else null }
    }.getOrNull()

    override fun spotify(url: String): Spotify.Collection {
        var u = url.trim()
        if (Spotify.isShortLink(u)) {
            u = runCatching {
                http.newCall(Request.Builder().url(u).header("User-Agent", UA_DESKTOP).build()).execute().use { it.request.url.toString() }
            }.getOrNull() ?: u
        }
        val ref = Spotify.parse(u) ?: throw ExternalFailure(YtdlError.UNSUPPORTED, msg(YtdlError.UNSUPPORTED))
        val html = get(ref.embedUrl) ?: throw ExternalFailure(YtdlError.NETWORK, msg(YtdlError.NETWORK))
        var col = Spotify.parseEmbed(html, ref) ?: throw ExternalFailure(YtdlError.NO_MEDIA, msg(YtdlError.NO_MEDIA))
        if (ref.type == Spotify.Type.TRACK) {
            // The embed has no album name; the track page's og:description does (non-browser UA gets SSR meta).
            val page = get(ref.openUrl, "curl/8.5")
            val album = page?.let { Spotify.albumFromTrackPage(it) }
            if (album != null) col = col.copy(tracks = col.tracks.map { it.copy(album = album) })
        }
        return col
    }

    // ------------------------------------------------------------------ downloads

    override suspend fun run(t: DTask, dir: File, progress: (ExtProgress) -> Unit): File {
        ensure()
        return when (t.backend) {
            Backends.SPOTIFY -> runSpotify(t, dir, progress)
            else -> runYtdlp(t, dir, progress)
        }
    }

    override fun cancel(id: String) {
        runCatching { YoutubeDL.getInstance().destroyProcessById(id) }
        runCatching { YoutubeDL.getInstance().destroyProcessById("$id-search") }
    }

    private fun finished(dir: File, prefix: String): File? = dir.listFiles()?.filter {
        it.isFile && it.name.startsWith("$prefix.") && !it.name.endsWith(".part") && !it.name.endsWith(".ytdl") &&
            !it.name.contains(".part-") && !it.name.endsWith(".temp") && !Regex("\\.f\\d+\\.").containsMatchIn(it.name)
    }?.maxByOrNull { it.length() }

    private suspend fun download(t: DTask, url: String, choice: FormatChoice, dir: File, prefix: String, progress: (ExtProgress) -> Unit, note: String? = null): File {
        val cookies = cookiesFile(dir, url, t.cookies)
        val args = Ytdl.downloadArgs(choice, dir.absolutePath, cookies).map { if (it == "${dir.absolutePath}/out.%(ext)s") "${dir.absolutePath}/$prefix.%(ext)s" else it }
        val req = YoutubeDLRequest(url).addCommands(args)
        runInterruptible(Dispatchers.IO) {
            exec(req, t.id) { _, _, line ->
                Ytdl.parseProgress(line)?.let { p -> progress(ExtProgress(p.fraction, p.downloaded, p.total, p.speed, note)) }
            }
        }
        File(dir, "cookies.txt").delete()
        return finished(dir, prefix) ?: throw ExternalFailure(YtdlError.NO_MEDIA, msg(YtdlError.NO_MEDIA))
    }

    private suspend fun runYtdlp(t: DTask, dir: File, progress: (ExtProgress) -> Unit): File {
        val choice = FormatChoice("task", t.kind, t.quality.orEmpty(), t.fileName.substringAfterLast('.', "mp4"), format = t.format, audioConvert = t.extra["audio"])
        return download(t, t.url, choice, dir, "out", progress)
    }

    private suspend fun runSpotify(t: DTask, dir: File, progress: (ExtProgress) -> Unit): File {
        val e = t.extra
        var track = Spotify.Track(
            e["sp_id"], e["sp_title"] ?: t.fileName.substringBeforeLast('.'),
            e["sp_artists"]?.split('\u001F')?.filter { it.isNotBlank() }.orEmpty(), e["sp_album"],
            e["sp_duration"]?.toLongOrNull() ?: 0, e["sp_cover"],
        )
        val fmt = e["audio"]?.takeIf { it == "mp3" || it == "m4a" } ?: "m4a"
        // Playlist entries carry no album/cover: read the track's own page (public, no login).
        if ((track.album == null || track.cover == null) && track.id != null) {
            runInterruptible(Dispatchers.IO) { get("https://open.spotify.com/track/${track.id}", "curl/8.5") }?.let { page ->
                track = track.copy(album = track.album ?: Spotify.albumFromTrackPage(page), cover = track.cover ?: Spotify.coverFromTrackPage(page))
            }
        }
        progress(ExtProgress(-1f, 0, -1, 0))
        // 1) find the recording: YouTube Music songs first, plain YouTube search as fallback.
        val match = runInterruptible(Dispatchers.IO) {
            fun search(q: String): List<Spotify.Candidate> = runCatching {
                val r = YoutubeDLRequest(q).addOption("-J").addOption("--flat-playlist").addOption("--playlist-end", "8").addOption("--no-warnings")
                Spotify.parseSearch(exec(r, "${t.id}-search").out)
            }.getOrElse { if (it is kotlinx.coroutines.CancellationException) throw it; emptyList() }
            Spotify.best(track, search(Spotify.musicSearchUrl(track))) ?: Spotify.best(track, search(Spotify.youtubeSearch(track)))
        } ?: throw ExternalFailure(YtdlError.NO_MATCH, msg(YtdlError.NO_MATCH))
        val source = "YouTube Music · ${match.title}" + (match.uploader?.let { " — ${it.removeSuffix(" - Topic")}" } ?: "")
        // 2) audio
        val choice = FormatChoice("sp", MediaKind.AUDIO, "", fmt, format = "bestaudio[ext=m4a]/bestaudio/best", audioConvert = fmt)
        val audio = download(t, match.url, choice, dir, "audio", progress, note = source)
        // 3) cover + tags
        val cover = track.cover?.let { c ->
            runCatching {
                http.newCall(Request.Builder().url(c).header("User-Agent", UA_DESKTOP).build()).execute().use { r ->
                    if (!r.isSuccessful) null else File(dir, "cover.jpg").apply { writeBytes(r.body!!.bytes()) }
                }
            }.getOrNull()
        }
        val out = File(dir, "out.$fmt")
        val tagged = runInterruptible(Dispatchers.IO) { ffmpeg(Spotify.tagArgs(audio.absolutePath, cover?.absolutePath, out.absolutePath, track, fmt, match.url)) } &&
            out.length() > 0
        if (!tagged) {
            out.delete()
            if (fmt == "mp3") {
                // Fallback: write the ID3v2.3 tag ourselves in front of the audio frames.
                val bytes = audio.readBytes()
                val skip = Spotify.id3Length(bytes.copyOf(minOf(bytes.size, 10)))
                out.outputStream().use { o ->
                    o.write(Spotify.id3v23(track, cover?.readBytes(), comment = "Audio: ${match.url}"))
                    o.write(bytes, skip, bytes.size - skip)
                }
            } else {
                audio.renameTo(out)
            }
        }
        audio.delete(); cover?.delete()
        progress(ExtProgress(1f, out.length(), out.length(), 0, source))
        return out
    }

    /** Runs the bundled ffmpeg binary directly (tagging), with the same library path yt-dlp uses. */
    private fun ffmpeg(args: List<String>): Boolean = runCatching {
        val bin = File(ctx.applicationInfo.nativeLibraryDir, "libffmpeg.so")
        val pkgs = File(ctx.noBackupFilesDir, "youtubedl-android/packages")
        val pb = ProcessBuilder(listOf(bin.absolutePath) + args).redirectErrorStream(true)
        pb.environment()["LD_LIBRARY_PATH"] = "${pkgs.absolutePath}/python/usr/lib:${pkgs.absolutePath}/ffmpeg/usr/lib"
        pb.environment()["TMPDIR"] = ctx.cacheDir.absolutePath
        val p = pb.start()
        val log = p.inputStream.bufferedReader().readText()
        val code = p.waitFor()
        if (code != 0) Log.w(TAG, "ffmpeg tag failed ($code): ${log.take(400)}")
        code == 0
    }.getOrDefault(false)

    // ------------------------------------------------------------------ updates / settings

    override fun version(): String? = runCatching { YoutubeDL.getInstance().versionName(ctx) ?: YoutubeDL.getInstance().version(ctx) }.getOrNull()

    override fun update(): String? {
        ensure()
        val st = try {
            YoutubeDL.getInstance().updateYoutubeDL(ctx, YoutubeDL.UpdateChannel.STABLE)
        } finally {
            prefs.edit().putLong("last_check", System.currentTimeMillis()).apply()
        }
        return if (st == YoutubeDL.UpdateStatus.DONE) version() ?: "" else null
    }

    override fun lastUpdateCheck(): Long = prefs.getLong("last_check", 0)

    override var autoUpdate: Boolean
        get() = prefs.getBoolean("auto_update", true)
        set(v) { prefs.edit().putBoolean("auto_update", v).apply() }

    override var spotifyFormat: String
        get() = prefs.getString("spotify_format", "m4a") ?: "m4a"
        set(v) { prefs.edit().putString("spotify_format", if (v == "mp3") "mp3" else "m4a").apply() }
}

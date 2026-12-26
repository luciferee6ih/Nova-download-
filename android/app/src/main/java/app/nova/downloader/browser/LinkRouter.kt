package app.nova.downloader.browser

/**
 * Decides, for a pasted or shared link, which backends try it and in what order.
 * Pure: the flavor only says what it has (NewPipe for YouTube, yt-dlp + ffmpeg).
 */
object LinkRouter {
    enum class Step {
        /** The link is a file: Nova's own engine downloads it as-is. */
        DIRECT,
        /** Spotify metadata → YouTube Music match → tagged audio (needs yt-dlp). */
        SPOTIFY,
        /** NewPipeExtractor fast path (YouTube, foss). */
        NEWPIPE,
        /** yt-dlp: list formats, owner picks, yt-dlp downloads (+ ffmpeg merge). */
        YTDLP,
        /** Nova's built-in extractors (X, TikTok, Instagram, Reddit, ..., Open Graph). */
        BUILTIN,
        /** Nothing worked: open the page so the browser's media sniffer can try. */
        BROWSER,
    }

    data class Caps(val youtube: Boolean, val ytdl: Boolean)

    sealed interface Plan {
        data class Try(val steps: List<Step>) : Plan
        /** YouTube in a build that has no YouTube backend (play flavor). */
        data object BlockedYouTube : Plan
        data object Invalid : Plan
    }

    fun plan(url: String, caps: Caps): Plan {
        val u = url.trim()
        val http = u.startsWith("http://", true) || u.startsWith("https://", true)
        val spotifyUri = u.startsWith("spotify:", true)
        if (!http && !spotifyUri) return Plan.Invalid
        if (http && LinkResolver.host(u).isBlank()) return Plan.Invalid
        if (Spotify.isSpotify(u)) {
            return if (caps.ytdl) Plan.Try(listOf(Step.SPOTIFY)) else if (spotifyUri) Plan.Invalid else Plan.Try(listOf(Step.BUILTIN, Step.BROWSER))
        }
        if (!LinkResolver.isPage(u)) return Plan.Try(listOf(Step.DIRECT))
        return when (LinkResolver.platform(u)) {
            LinkResolver.Platform.YOUTUBE -> when {
                caps.youtube && caps.ytdl -> Plan.Try(listOf(Step.NEWPIPE, Step.YTDLP))
                caps.youtube -> Plan.Try(listOf(Step.NEWPIPE, Step.BROWSER))
                caps.ytdl -> Plan.Try(listOf(Step.YTDLP))
                else -> Plan.BlockedYouTube
            }
            LinkResolver.Platform.OTHER ->
                if (caps.ytdl) Plan.Try(listOf(Step.YTDLP, Step.BUILTIN, Step.BROWSER)) else Plan.Try(listOf(Step.BUILTIN, Step.BROWSER))
            // Known platforms: yt-dlp gives every quality; built-in extractors still cover photo posts.
            else -> if (caps.ytdl) Plan.Try(listOf(Step.YTDLP, Step.BUILTIN, Step.BROWSER)) else Plan.Try(listOf(Step.BUILTIN, Step.BROWSER))
        }
    }

    /** Errors after which trying the next backend is pointless (the post itself is the problem). */
    fun stopsChain(e: YtdlError): Boolean = e == YtdlError.PRIVATE || e == YtdlError.GEO || e == YtdlError.DRM
}

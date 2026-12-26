package app.nova.downloader.browser

import app.nova.downloader.browser.LinkRouter.Plan
import app.nova.downloader.browser.LinkRouter.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkRouterTest {
    private val foss = LinkRouter.Caps(youtube = true, ytdl = true)
    private val play = LinkRouter.Caps(youtube = false, ytdl = false)

    private fun steps(url: String, caps: LinkRouter.Caps) = (LinkRouter.plan(url, caps) as Plan.Try).steps

    @Test fun directFilesSkipEveryExtractor() {
        assertEquals(listOf(Step.DIRECT), steps("https://cdn.example.com/movie.mp4", foss))
        assertEquals(listOf(Step.DIRECT), steps("https://cdn.example.com/movie.mp4", play))
        assertEquals(listOf(Step.DIRECT), steps("https://cdn.example.com/live/index.m3u8?token=1", foss))
    }

    @Test fun youtubeNewPipeFirstThenYtdlp() {
        assertEquals(listOf(Step.NEWPIPE, Step.YTDLP), steps("https://youtu.be/dQw4w9WgXcQ", foss))
        assertEquals(listOf(Step.NEWPIPE, Step.YTDLP), steps("https://music.youtube.com/watch?v=dQw4w9WgXcQ", foss))
        assertEquals(Plan.BlockedYouTube, LinkRouter.plan("https://www.youtube.com/watch?v=dQw4w9WgXcQ", play))
        assertEquals(listOf(Step.NEWPIPE, Step.BROWSER), steps("https://youtu.be/x", LinkRouter.Caps(youtube = true, ytdl = false)))
    }

    @Test fun platformsTryYtdlpThenBuiltIn() {
        listOf(
            "https://www.instagram.com/reel/Cxyz123/", "https://www.tiktok.com/@a/video/123", "https://x.com/a/status/1",
            "https://www.facebook.com/watch/?v=1", "https://www.reddit.com/r/a/comments/b/c/", "https://vimeo.com/76979871",
            "https://soundcloud.com/artist/track",
        ).forEach { assertEquals(it, listOf(Step.YTDLP, Step.BUILTIN, Step.BROWSER), steps(it, foss)) }
        assertEquals(listOf(Step.BUILTIN, Step.BROWSER), steps("https://www.instagram.com/reel/Cxyz123/", play))
    }

    @Test fun genericPagesTooInFoss() {
        assertEquals(listOf(Step.YTDLP, Step.BUILTIN, Step.BROWSER), steps("https://example.com/post/1", foss))
        assertEquals(listOf(Step.BUILTIN, Step.BROWSER), steps("https://example.com/post/1", play))
    }

    @Test fun spotifyOnlyInFoss() {
        assertEquals(listOf(Step.SPOTIFY), steps("https://open.spotify.com/track/4cOdK2wGLETKBW3PvgPWqT", foss))
        assertEquals(listOf(Step.SPOTIFY), steps("https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M?si=1", foss))
        assertEquals(listOf(Step.SPOTIFY), steps("spotify:album:6eUW0wxWtzkFdaEFsTJto6", foss))
        assertEquals(listOf(Step.SPOTIFY), steps("https://spotify.link/abcdEF", foss))
        // play: no Spotify feature at all — the page is treated like any other page
        assertTrue(Step.SPOTIFY !in steps("https://open.spotify.com/track/4cOdK2wGLETKBW3PvgPWqT", play))
        assertEquals(Plan.Invalid, LinkRouter.plan("spotify:track:4cOdK2wGLETKBW3PvgPWqT", play))
        // artist pages are not tracks: plain page routing
        assertEquals(Step.YTDLP, steps("https://open.spotify.com/artist/0gxyHStUsqpMadRV0Di1Qt", foss).first())
    }

    @Test fun invalidInput() {
        assertEquals(Plan.Invalid, LinkRouter.plan("not a link", foss))
        assertEquals(Plan.Invalid, LinkRouter.plan("ftp://example.com/a.mp4", foss))
    }

    @Test fun chainStopsOnPostProblems() {
        assertTrue(LinkRouter.stopsChain(YtdlError.PRIVATE))
        assertTrue(LinkRouter.stopsChain(YtdlError.GEO))
        assertTrue(!LinkRouter.stopsChain(YtdlError.LOGIN))     // built-in extractors may still get public embeds
        assertTrue(!LinkRouter.stopsChain(YtdlError.UNSUPPORTED))
    }
}

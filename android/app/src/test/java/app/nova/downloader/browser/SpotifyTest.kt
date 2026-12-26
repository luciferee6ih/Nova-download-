package app.nova.downloader.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpotifyTest {
    private fun res(name: String) = javaClass.classLoader!!.getResourceAsStream("spotify/$name")!!.bufferedReader().readText()

    // ------------------------------------------------------------------ URL parser

    @Test fun parsesTrackAlbumPlaylistUrls() {
        assertEquals(Spotify.Ref(Spotify.Type.TRACK, "4cOdK2wGLETKBW3PvgPWqT"), Spotify.parse("https://open.spotify.com/track/4cOdK2wGLETKBW3PvgPWqT?si=abc123"))
        assertEquals(Spotify.Ref(Spotify.Type.ALBUM, "6eUW0wxWtzkFdaEFsTJto6"), Spotify.parse("https://open.spotify.com/album/6eUW0wxWtzkFdaEFsTJto6"))
        assertEquals(Spotify.Ref(Spotify.Type.PLAYLIST, "37i9dQZF1DXcBWIGoYBM5M"), Spotify.parse("https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M?si=x&pt=y"))
    }

    @Test fun parsesIntlEmbedAndUriForms() {
        assertEquals(Spotify.Type.TRACK, Spotify.parse("https://open.spotify.com/intl-fa/track/4cOdK2wGLETKBW3PvgPWqT")?.type)
        assertEquals(Spotify.Type.TRACK, Spotify.parse("https://open.spotify.com/intl-pt-br/track/4cOdK2wGLETKBW3PvgPWqT")?.type)
        assertEquals(Spotify.Type.ALBUM, Spotify.parse("https://open.spotify.com/embed/album/6eUW0wxWtzkFdaEFsTJto6")?.type)
        assertEquals("4cOdK2wGLETKBW3PvgPWqT", Spotify.parse("spotify:track:4cOdK2wGLETKBW3PvgPWqT")?.id)
        assertEquals(Spotify.Type.PLAYLIST, Spotify.parse("  https://play.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M ")?.type)
    }

    @Test fun rejectsNonContentLinks() {
        assertNull(Spotify.parse("https://open.spotify.com/artist/0gxyHStUsqpMadRV0Di1Qt"))
        assertNull(Spotify.parse("https://open.spotify.com/episode/4cOdK2wGLETKBW3PvgPWqT"))
        assertNull(Spotify.parse("https://open.spotify.com/track/short"))
        assertNull(Spotify.parse("https://example.com/track/4cOdK2wGLETKBW3PvgPWqT"))
    }

    @Test fun shortLinksAreRecognised() {
        assertTrue(Spotify.isShortLink("https://spotify.link/AbCdEf"))
        assertTrue(Spotify.isShortLink("https://spoti.fi/3xYz"))
        assertTrue(Spotify.isSpotify("https://spotify.link/AbCdEf"))
        assertTrue(!Spotify.isSpotify("https://open.spotify.com/artist/0gxyHStUsqpMadRV0Di1Qt"))
    }

    @Test fun refUrls() {
        val r = Spotify.Ref(Spotify.Type.ALBUM, "6eUW0wxWtzkFdaEFsTJto6")
        assertEquals("https://open.spotify.com/album/6eUW0wxWtzkFdaEFsTJto6", r.openUrl)
        assertEquals("https://open.spotify.com/embed/album/6eUW0wxWtzkFdaEFsTJto6", r.embedUrl)
    }

    // ------------------------------------------------------------------ metadata

    @Test fun trackEmbedGivesTitleArtistDurationCover() {
        val c = Spotify.parseEmbed(res("embed-track.html"), Spotify.Ref(Spotify.Type.TRACK, "4cOdK2wGLETKBW3PvgPWqT"))
        assertNotNull(c)
        val t = c!!.tracks.single()
        assertEquals("Never Gonna Give You Up", t.title)
        assertEquals(listOf("Rick Astley"), t.artists)
        assertEquals(213560L, t.durationMs)
        assertEquals(213L, t.durationSec)
        // largest image (640px)
        assertEquals("https://image-cdn-fa.spotifycdn.com/image/ab67616d0000b273baf89eb11ec7c657805d2da0", t.cover)
    }

    @Test fun albumFromTrackPageMeta() {
        assertEquals("Whenever You Need Somebody", Spotify.albumFromTrackPage(res("track-page-meta.html")))
        assertNull(Spotify.albumFromTrackPage("<meta property=\"og:description\" content=\"Listen on Spotify\"/>"))
        assertEquals("https://i.scdn.co/image/ab67616d0000b273baf89eb11ec7c657805d2da0", Spotify.coverFromTrackPage(res("track-page-meta.html")))
    }

    @Test fun albumEmbedListsTracksWithAlbumAndCover() {
        val c = Spotify.parseEmbed(res("embed-album.html"), Spotify.Ref(Spotify.Type.ALBUM, "6eUW0wxWtzkFdaEFsTJto6"))!!
        assertEquals("Whenever You Need Somebody", c.name)
        assertEquals(4, c.tracks.size)
        assertTrue(c.tracks.all { it.album == "Whenever You Need Somebody" && it.cover != null })
        assertEquals("4PTG3Z6ehGkBFwjybzWkR8", c.tracks[0].id)
        assertEquals(listOf("Rick Astley"), c.tracks[0].artists)
        assertEquals(213573L, c.tracks[0].durationMs)
    }

    @Test fun playlistEmbedTracksHaveNoAlbumYet() {
        val c = Spotify.parseEmbed(res("embed-playlist.html"), Spotify.Ref(Spotify.Type.PLAYLIST, "37i9dQZF1DXcBWIGoYBM5M"))!!
        assertEquals(3, c.tracks.size)
        assertTrue(c.tracks.all { it.album == null && it.id != null && it.durationMs > 0 && it.artists.isNotEmpty() })
        assertNotNull(c.cover)
    }

    @Test fun brokenEmbedIsNull() {
        assertNull(Spotify.parseEmbed("<html>nothing</html>", Spotify.Ref(Spotify.Type.TRACK, "4cOdK2wGLETKBW3PvgPWqT")))
        assertNull(Spotify.parseEmbed("<script id=\"__NEXT_DATA__\" type=\"application/json\">{bad</script>", Spotify.Ref(Spotify.Type.TRACK, "4cOdK2wGLETKBW3PvgPWqT")))
    }

    // ------------------------------------------------------------------ matcher

    private val rick = Spotify.Track("4cOdK2wGLETKBW3PvgPWqT", "Never Gonna Give You Up", listOf("Rick Astley"), "Whenever You Need Somebody", 213_560)

    @Test fun matcherPicksStudioRecordingByDuration() {
        val cands = Spotify.parseSearch(javaClass.classLoader!!.getResourceAsStream("ytdl/ytmusic-search.json")!!.bufferedReader().readText())
        assertEquals(4, cands.size)
        val best = Spotify.best(rick, cands)
        assertEquals("lQ1", best?.id)
    }

    @Test fun matcherPenalisesLiveCoverAndWrongSong() {
        val studio = Spotify.Candidate("a", "Never Gonna Give You Up", "Rick Astley - Topic", 214, "u")
        val live = Spotify.Candidate("b", "Never Gonna Give You Up (Live)", "Rick Astley", 214, "u")
        val cover = Spotify.Candidate("c", "Never Gonna Give You Up - Piano Cover", "X", 213, "u")
        val wrong = Spotify.Candidate("d", "Together Forever", "Rick Astley - Topic", 213, "u")
        val s = Spotify.score(rick, studio)
        assertTrue(s > Spotify.score(rick, live))
        assertTrue(s > Spotify.score(rick, cover))
        assertTrue(s > Spotify.score(rick, wrong))
    }

    @Test fun liveTrackKeepsLiveVersions() {
        val liveTrack = rick.copy(title = "Never Gonna Give You Up - Live")
        val live = Spotify.Candidate("b", "Never Gonna Give You Up (Live)", "Rick Astley", 214, "u")
        assertNotNull(Spotify.best(liveTrack, listOf(live)))
    }

    @Test fun noMatchWhenDurationFarOff() {
        val longEdit = Spotify.Candidate("x", "Never Gonna Give You Up", "Rick Astley", 600, "u")
        assertNull(Spotify.best(rick, listOf(longEdit)))
        assertNull(Spotify.best(rick, emptyList()))
    }

    @Test fun normalizeStripsAccentsAndOfficialTags() {
        assertEquals("beyonce halo", Spotify.normalize("Beyoncé - Halo (Official Video)"))
        assertEquals("sia chandelier", Spotify.normalize("Sia — Chandelier [Official Audio]"))
    }

    @Test fun searchQueriesAndFileName() {
        assertEquals("Rick Astley - Never Gonna Give You Up", Spotify.query(rick))
        assertTrue(Spotify.musicSearchUrl(rick).startsWith("https://music.youtube.com/search?q=Rick+Astley+-+Never+Gonna"))
        assertTrue(Spotify.musicSearchUrl(rick).endsWith("#songs"))
        assertEquals("ytsearch6:Rick Astley - Never Gonna Give You Up audio", Spotify.youtubeSearch(rick))
        assertEquals("Rick Astley - Never Gonna Give You Up.m4a", Spotify.fileName(rick, "m4a"))
    }

    @Test fun ffmpegTagArgsCarryMetadataAndCover() {
        val a = Spotify.tagArgs("/d/audio.mp3", "/d/cover.jpg", "/d/out.mp3", rick, "mp3", "https://music.youtube.com/watch?v=lQ1")
        assertTrue(a.containsAll(listOf("-i", "/d/cover.jpg", "attached_pic", "title=Never Gonna Give You Up", "artist=Rick Astley", "album=Whenever You Need Somebody", "-id3v2_version")))
        assertEquals("/d/out.mp3", a.last())
        val m4a = Spotify.tagArgs("/d/a.m4a", null, "/d/out.m4a", rick.copy(album = null), "m4a", null)
        assertTrue("-id3v2_version" !in m4a && m4a.none { it.startsWith("album=") } && "1:v" !in m4a)
    }

    @Test fun id3TagRoundTrip() {
        val tag = Spotify.id3v23(rick, byteArrayOf(1, 2, 3, 4), comment = "src")
        assertEquals('I'.code.toByte(), tag[0])
        assertEquals(3.toByte(), tag[3])
        assertEquals(tag.size, Spotify.id3Length(tag))
        val text = String(tag, Charsets.ISO_8859_1)
        assertTrue(text.contains("TIT2") && text.contains("TPE1") && text.contains("TALB") && text.contains("APIC") && text.contains("image/jpeg"))
        assertEquals(0, Spotify.id3Length(byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0, 0, 0, 0, 0, 0, 0, 0)))
    }
}

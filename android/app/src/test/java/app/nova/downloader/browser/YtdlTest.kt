package app.nova.downloader.browser

import app.nova.downloader.download.MediaKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YtdlTest {
    private fun res(name: String) = javaClass.classLoader!!.getResourceAsStream("ytdl/$name")!!.bufferedReader().readText()

    @Test fun videoInfoBecomesQualityList() {
        val info = Ytdl.parseInfo(res("youtube-video.json"))!!
        assertEquals("Rick Astley - Never Gonna Give You Up (Official Video)", info.title)
        assertEquals(213L, info.durationSec)
        assertEquals("Youtube", info.extractor)
        assertFalse(info.isPlaylist)
        val video = info.choices.filter { it.kind == MediaKind.VIDEO }
        assertEquals(listOf(2160, 1080, 720, 360), video.map { it.height })
        assertTrue(video.first().best)
        assertTrue(video.first().label.startsWith("2160p60"))
        // 720p: H.264/MP4 preferred over VP9 at the same height
        val v720 = video.first { it.height == 720 }
        assertTrue(v720.format!!.startsWith("136+bestaudio"))
        assertEquals("H.264", v720.note)
        // video-only size includes the audio that gets merged in
        assertEquals(32_000_000L + 3_449_000L, v720.sizeBytes)
        // 360p: the muxed format (has audio) wins and needs no merge
        assertEquals("18", video.first { it.height == 360 }.format)
        // no storyboard entries
        assertTrue(info.choices.none { it.label.contains("storyboard", true) })
    }

    @Test fun audioOnlyChoicesIncludeConversions() {
        val info = Ytdl.parseInfo(res("youtube-video.json"))!!
        val audio = info.choices.filter { it.kind == MediaKind.AUDIO }
        assertEquals(listOf("a-orig", "a-mp3"), audio.map { it.id })   // original is already m4a: no duplicate M4A conversion
        assertTrue(audio[0].label.contains("M4A") && audio[0].label.contains("129k"))
        assertEquals("mp3", audio[1].audioConvert)
    }

    @Test fun playlistFlatGivesEntries() {
        val info = Ytdl.parseInfo(res("playlist-flat.json"))!!
        assertTrue(info.isPlaylist)
        assertEquals(3, info.entries.size)
        assertEquals("https://www.youtube.com/watch?v=bbb", info.entries[1].url)
        assertEquals(200L, info.entries[0].durationSec)
        assertTrue(info.choices.any { it.id == "p-720" } && info.choices.any { it.audioConvert == "mp3" })
    }

    @Test fun singleFileInfoWithoutFormats() {
        val json = """{"id":"x","title":"Clip","url":"https://cdn.example.com/c.mp4","ext":"mp4","height":720,"vcodec":"h264","acodec":"aac","extractor_key":"Generic","webpage_url":"https://example.com/p"}"""
        val info = Ytdl.parseInfo(json)!!
        assertEquals("best", info.choices[0].format)
        assertEquals(MediaKind.VIDEO, info.choices[0].kind)
        assertTrue(info.choices.any { it.audioConvert == "m4a" })
    }

    @Test fun audioOnlySiteLikeSoundCloud() {
        val json = """{"id":"1","title":"Track","duration":180,"extractor_key":"Soundcloud","webpage_url":"https://soundcloud.com/a/b","formats":[{"format_id":"http_mp3_128","ext":"mp3","acodec":"mp3","vcodec":"none","abr":128},{"format_id":"hls_opus_64","ext":"opus","acodec":"opus","vcodec":"none","abr":64,"protocol":"m3u8_native"}]}"""
        val info = Ytdl.parseInfo(json)!!
        assertTrue(info.choices.all { it.kind == MediaKind.AUDIO })
        assertTrue(info.choices.first().best)
    }

    @Test fun warningsBeforeJsonAndGarbage() {
        assertNotNull(Ytdl.parseInfo("WARNING: something\n" + res("youtube-video.json")))
        assertNull(Ytdl.parseInfo("ERROR: nope"))
        assertNull(Ytdl.parseInfo("""{"id":"x","title":"no formats"}"""))
    }

    @Test fun downloadArgsMergeOrConvert() {
        val v = FormatChoice("v", MediaKind.VIDEO, "720p", "mp4", format = "136+bestaudio")
        val a = Ytdl.downloadArgs(v, "/w/t1", "/w/t1/cookies.txt")
        assertTrue(a.containsAll(listOf("-f", "136+bestaudio", "--merge-output-format", "mp4/mkv", "--cookies", "/w/t1/cookies.txt", "--no-playlist")))
        assertEquals("/w/t1/out.%(ext)s", a[a.indexOf("-o") + 1])
        assertTrue("-x" !in a)
        val mp3 = Ytdl.downloadArgs(FormatChoice("a", MediaKind.AUDIO, "MP3", "mp3", format = "bestaudio", audioConvert = "mp3"), "/w", null)
        assertTrue(mp3.containsAll(listOf("-x", "--audio-format", "mp3", "--audio-quality", "0")))
        assertTrue("--cookies" !in mp3 && "--merge-output-format" !in mp3)
        assertTrue(a.contains(Ytdl.PROGRESS_TEMPLATE))
    }

    @Test fun progressTemplateAndDefaultLines() {
        val p = Ytdl.parseProgress("NOVA 5242880 10485760 NA 1048576.5 5")!!
        assertEquals(0.5f, p.fraction, 0.001f)
        assertEquals(10_485_760L, p.total)
        assertEquals(1_048_576L, p.speed)
        assertEquals(5L, p.etaSec)
        val est = Ytdl.parseProgress("NOVA 100 NA 400.0 NA NA")!!
        assertEquals(400L, est.total)
        assertEquals(0L, est.speed)
        val d = Ytdl.parseProgress("[download]  45.3% of ~ 12.34MiB at  1.20MiB/s ETA 00:10 (frag 3/9)")!!
        assertEquals(0.453f, d.fraction, 0.001f)
        assertEquals((12.34 * 1024 * 1024).toLong(), d.total)
        assertEquals(10L, d.etaSec)
        assertNull(Ytdl.parseProgress("[Merger] Merging formats into \"out.mp4\""))
        assertEquals(1500L, Ytdl.sizeToBytes("1.5", "KB"))
    }

    @Test fun errorClassification() {
        assertEquals(YtdlError.LOGIN, Ytdl.classifyError("ERROR: [Instagram] abc: Requested content is not available, rate-limit reached or login required. Use --cookies"))
        assertEquals(YtdlError.LOGIN, Ytdl.classifyError("ERROR: [youtube] x: Sign in to confirm your age. This video may be inappropriate for some users."))
        assertEquals(YtdlError.PRIVATE, Ytdl.classifyError("ERROR: [youtube] x: Private video. Sign in if you've been granted access to this video"))
        assertEquals(YtdlError.GEO, Ytdl.classifyError("ERROR: [Vimeo] 1: The uploader has not made this video available in your country"))
        assertEquals(YtdlError.UNSUPPORTED, Ytdl.classifyError("ERROR: Unsupported URL: https://example.com/"))
        assertEquals(YtdlError.NO_MEDIA, Ytdl.classifyError("ERROR: [twitter] 1: No video could be found in this tweet"))
        assertEquals(YtdlError.NETWORK, Ytdl.classifyError("ERROR: Unable to download webpage: <urlopen error [Errno 7] No address associated with hostname>"))
        assertEquals(YtdlError.DRM, Ytdl.classifyError("ERROR: [x] This video is DRM protected"))
        assertEquals(YtdlError.OTHER, Ytdl.classifyError(""))
        assertTrue(YtdlError.LOGIN.permanent && !YtdlError.NETWORK.permanent)
        assertEquals("Unsupported URL: https://example.com/", Ytdl.lastError("WARNING: a\nERROR: Unsupported URL: https://example.com/"))
    }

    @Test fun netscapeCookieFile() {
        val txt = Ytdl.netscapeCookies("www.instagram.com", "sessionid=abc; csrftoken=x=y; bad", 1_000)!!
        val lines = txt.lines().filter { it.isNotBlank() }
        assertEquals("# Netscape HTTP Cookie File", lines[0])
        assertEquals(".instagram.com\tTRUE\t/\tTRUE\t${1_000 + 365L * 24 * 3600}\tsessionid\tabc", lines[1])
        assertEquals("csrftoken\tx=y", lines[2].split('\t').takeLast(2).joinToString("\t"))
        assertEquals(3, lines.size)
        assertNull(Ytdl.netscapeCookies("x.com", null, 0))
    }

    @Test fun formatsWithoutCodecInfoStillCount() {
        // e.g. Reddit/X http formats: only ext + url (+ maybe height), no vcodec/acodec keys
        val json = """{"id":"r","title":"Clip","extractor_key":"Reddit","webpage_url":"https://reddit.com/x","formats":[{"format_id":"hls-540","ext":"mp4","protocol":"m3u8_native","url":"u1"},{"format_id":"http-720","ext":"mp4","height":720,"url":"u2"}]}"""
        val info = Ytdl.parseInfo(json)!!
        val v = info.choices.filter { it.kind == MediaKind.VIDEO }
        assertEquals(2, v.size)
        assertEquals("http-720", v.first().format)     // muxed (no audio info) → used as-is, no +bestaudio
        assertTrue(info.choices.any { it.audioConvert == "mp3" })
    }
}
